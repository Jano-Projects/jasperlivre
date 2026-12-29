package jano.jasperlivre;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * O WHERE da consulta como uma árvore: grupos em que TODAS as condições precisam valer (AND), grupos em que QUALQUER
 * UMA basta (OR) e as comparações. Cada mudança troca só o trecho dela no texto do SQL, como em {@link ConsultaSql}.
 *
 * O que não é uma comparação conhecida (EXISTS, CASE, funções sem comparação) fica como TEXTO: aparece inteiro e só
 * muda no SQL.
 */
public final class CondicoesSql {

    public enum Tipo { TODAS, QUALQUER, NAO, COMPARACAO, TEXTO }

    /** As comparações, na ordem em que a tela mostra. */
    public enum Op {
        IGUAL("é igual a"), DIFERENTE("é diferente de"), MAIOR("é maior que"), MAIOR_IGUAL("é maior ou igual a"), MENOR("é menor que"), MENOR_IGUAL("é menor ou igual a"),
        INICIO_DO_DIA("vem a partir do dia"), FIM_DO_DIA("vai até o fim do dia"), PERIODO("está no período (duas datas)"), NA_LISTA("está na lista"), FORA_DA_LISTA("não está na lista"),
        PARECE("parece com"), NAO_PARECE("não parece com"), VAZIO("está vazio"), PREENCHIDO("está preenchido"), ENTRE("está entre"), FORA_DO_INTERVALO("não está entre");
        public final String nome;
        Op(String n) { nome = n; }
        public boolean semValor() { return this == VAZIO || this == PREENCHIDO; }
    }

    /** Um grupo ou uma comparação. [ini, fim) é o trecho no SQL, com os parênteses de fora, se houver. */
    public static final class No {
        public final Tipo tipo;
        public final int ini, fim;
        public final List<No> filhos = new ArrayList<>();
        public No pai;
        /** Só nas comparações: o lado esquerdo, a comparação e os valores, como estão no SQL. */
        public String coluna = "";
        public Op op;
        public final List<String> valores = new ArrayList<>();
        /** Onde estão os AND ou OR que juntam os filhos. */
        private final List<int[]> juntas = new ArrayList<>();
        public String texto = "";
        No(Tipo t, int i, int f) { tipo = t; ini = i; fim = f; }
        public boolean grupo() { return tipo == Tipo.TODAS || tipo == Tipo.QUALQUER; }
    }

    public final ConsultaSql consulta;
    /** null quando a consulta não tem WHERE (ou não dá para editar por partes). */
    public final No raiz;
    private final String sql;
    private final List<ConsultaSql.Token> tk;

    public CondicoesSql(ConsultaSql q) {
        consulta = q;
        sql = q.sql;
        tk = q.tokensDoWhere();
        raiz = tk.isEmpty() ? null : ler(0, tk.size());
    }

    /** Uma condição solta (como as do mapa de dependências), para descrever. */
    public static CondicoesSql de(String condicao) { return new CondicoesSql(new ConsultaSql("SELECT 1 a FROM t WHERE " + condicao)); }

    // ------------------------------------------------------------------ leitura

    private No ler(int a, int b) {
        int ini = tk.get(a).ini(), fim = tk.get(b - 1).fim();
        while (b - a > 2 && tk.get(a).simbolo("(") && fecha(a) == b - 1 && !tk.get(a + 1).eh("SELECT") && !tk.get(a + 1).eh("WITH")) { a++; b--; }
        for (String j : new String[]{"OR", "AND"}) {
            List<Integer> cortes = cortes(a, b, j);
            if (cortes.isEmpty()) continue;
            No n = new No(j.equals("OR") ? Tipo.QUALQUER : Tipo.TODAS, ini, fim);
            int de = a;
            cortes.add(b);
            for (int c : cortes) {
                if (c <= de) return texto(ini, fim);   // "AND" solto: não arrisca
                n.filhos.add(ler(de, c));
                if (c < b) n.juntas.add(new int[]{tk.get(c).ini(), tk.get(c).fim()});
                de = c + 1;
            }
            for (No f : n.filhos) f.pai = n;
            n.texto = sql.substring(ini, fim);
            return n;
        }
        if (tk.get(a).eh("NOT") && b - a > 1 && !tk.get(a + 1).eh("EXISTS")) {
            No n = new No(Tipo.NAO, ini, fim), f = ler(a + 1, b);
            f.pai = n;
            n.filhos.add(f);
            n.texto = sql.substring(ini, fim);
            return n;
        }
        return comparacao(a, b, ini, fim);
    }

    private No texto(int ini, int fim) { No n = new No(Tipo.TEXTO, ini, fim); n.texto = sql.substring(ini, fim); return n; }

    private int fecha(int a) {
        for (int k = a + 1; k < tk.size(); k++) if (tk.get(k).simbolo(")") && tk.get(k).nivel() == tk.get(a).nivel()) return k;
        return -1;
    }

    private List<Integer> cortes(int a, int b, String junta) {
        List<Integer> l = new ArrayList<>();
        int nivel = tk.get(a).nivel(), casos = 0;
        boolean entre = false;
        for (int k = a; k < b; k++) {
            ConsultaSql.Token t = tk.get(k);
            if (t.nivel() != nivel) continue;
            if (t.eh("CASE")) casos++;
            if (t.eh("END") && casos > 0) casos--;
            if (casos > 0) continue;
            if (t.eh("BETWEEN")) entre = true;
            if (entre && t.eh("AND")) { entre = false; continue; }
            if (t.eh(junta)) l.add(k);
        }
        return l;
    }

    private String trecho(int a, int b) { return a >= b ? "" : sql.substring(tk.get(a).ini(), tk.get(b - 1).fim()); }

    private static final Pattern LISTA = Pattern.compile("\\$X\\{\\s*(IN|NOTIN)\\s*,\\s*([^,}]+?)\\s*,\\s*([^,}]+?)\\s*}");
    private static final String PARAMETRO = "\\$P\\{[^}]*}", VALOR_DE_DATA = "(" + PARAMETRO + "|(?i:DATE)\\s*'[^']*'|'[^']*')";
    /** O parâmetro de texto (31/12/2026) convertido em data, como {@link #textoEmData} escreve em cada banco; e o TO_DATE simples, de quem escreveu à mão. */
    private static final String APARADO = "(?:SUBSTR(?:ING)?\\s*\\(\\s*)?(?:L?TRIM\\s*\\(\\s*)?(" + PARAMETRO + ")\\s*\\)?\\s*(?:,\\s*1\\s*,\\s*10\\s*\\))?",
        PEDACO = "SUBSTRING\\s*\\(\\s*CAST\\s*\\(\\s*%s\\s+AS\\s+VARCHAR\\s*\\(\\s*\\d+\\s*\\)\\s*\\)\\s+FROM\\s+%d\\s+FOR\\s+%d\\s*\\)",
        DE_TEXTO = "TO_DATE\\s*\\(\\s*" + APARADO + "\\s*,\\s*'DD/MM/YYYY'\\s*\\)"
            + "|STR_TO_DATE\\s*\\(\\s*" + APARADO + "\\s*,\\s*'%d/%m/%Y'\\s*\\)"
            + "|CONVERT\\s*\\(\\s*DATE\\s*,\\s*" + APARADO + "\\s*,\\s*103\\s*\\)"
            + "|CAST\\s*\\(\\s*" + PEDACO.formatted("(" + PARAMETRO + ")", 7, 4) + "\\s*\\|\\|\\s*'-'\\s*\\|\\|\\s*" + PEDACO.formatted(PARAMETRO, 4, 2)
            + "\\s*\\|\\|\\s*'-'\\s*\\|\\|\\s*" + PEDACO.formatted(PARAMETRO, 1, 2) + "\\s+AS\\s+DATE\\s*\\)";
    private static final Pattern TEXTO_EM_DATA = Pattern.compile("(?is)" + DE_TEXTO);
    /** O dia, sem a hora que o sistema tenha mandado junto. */
    private static final Pattern SO_O_DIA = Pattern.compile("(?is)(?:" + DE_TEXTO + "|CAST\\s*\\(\\s*" + VALOR_DE_DATA + "\\s+AS\\s+DATE\\s*\\)|TRUNC\\s*\\(\\s*" + VALOR_DE_DATA + "\\s*\\))");
    private static final String DIA = "(?:" + SO_O_DIA.pattern().substring(5) + "|" + VALOR_DE_DATA + ")";
    /** As formas de somar um dia: Oracle, PostgreSQL e Firebird; MySQL; SQL Server. */
    private static final Pattern[] MAIS_UM_DIA = {
        Pattern.compile("(?is)" + DIA + "\\s*\\+\\s*1"),
        Pattern.compile("(?is)DATE_ADD\\s*\\(\\s*" + DIA + "\\s*,\\s*INTERVAL\\s+1\\s+DAY\\s*\\)"),
        Pattern.compile("(?is)DATEADD\\s*\\(\\s*DAY\\s*,\\s*1\\s*,\\s*" + DIA + "\\s*\\)")};

    private No comparacao(int a, int b, int ini, int fim) {
        No n = new No(Tipo.COMPARACAO, ini, fim);
        n.texto = sql.substring(ini, fim);
        if (b - a == 1) {
            Matcher m = LISTA.matcher(tk.get(a).v());
            if (!m.matches()) return texto(ini, fim);
            n.coluna = m.group(2); n.op = m.group(1).equals("IN") ? Op.NA_LISTA : Op.FORA_DA_LISTA; n.valores.add("$P{" + m.group(3) + "}");
            return n;
        }
        int nivel = tk.get(a).nivel(), casos = 0;
        for (int k = a; k < b; k++) {
            ConsultaSql.Token t = tk.get(k);
            if (t.eh("CASE")) casos++;
            if (t.eh("END") && casos > 0) { casos--; continue; }
            if (casos > 0 || t.nivel() != nivel || k == a) continue;
            boolean nao = t.eh("NOT") && k + 1 < b;
            ConsultaSql.Token p = nao ? tk.get(k + 1) : t;
            int de = nao ? k + 2 : k + 1;
            n.coluna = trecho(a, k);
            if (t.eh("IS")) {
                n.op = k + 2 == b && tk.get(k + 1).eh("NULL") ? Op.VAZIO : k + 3 == b && tk.get(k + 1).eh("NOT") && tk.get(k + 2).eh("NULL") ? Op.PREENCHIDO : null;
                return n.op == null ? texto(ini, fim) : n;
            }
            if (p.eh("LIKE") && de < b) { n.op = nao ? Op.NAO_PARECE : Op.PARECE; n.valores.add(trecho(de, b)); return n; }
            if (p.eh("IN") && de < b && tk.get(de).simbolo("(") && fecha(de) == b - 1 && !tk.get(de + 1).eh("SELECT")) {
                n.op = nao ? Op.FORA_DA_LISTA : Op.NA_LISTA;
                int i = de + 1;
                for (int v = de + 1; v < b; v++) if (v == b - 1 || tk.get(v).simbolo(",") && tk.get(v).nivel() == nivel + 1) { if (v > i) n.valores.add(trecho(i, v)); i = v + 1; }
                return n;
            }
            if (p.eh("BETWEEN")) {
                for (int e = de; e < b; e++) if (tk.get(e).nivel() == nivel && tk.get(e).eh("AND") && e > de && e + 1 < b) {
                    n.op = nao ? Op.FORA_DO_INTERVALO : Op.ENTRE;
                    n.valores.add(trecho(de, e)); n.valores.add(trecho(e + 1, b));
                    return n;
                }
                return texto(ini, fim);
            }
            if (t.t() == ConsultaSql.T.SIMBOLO && "=<>!".contains(t.v())) {
                StringBuilder o = new StringBuilder(t.v());
                int v = k + 1;
                while (v < b && tk.get(v).t() == ConsultaSql.T.SIMBOLO && "=<>".contains(tk.get(v).v())) o.append(tk.get(v++).v());
                n.op = switch (o.toString()) { case "=" -> Op.IGUAL; case "<>", "!=" -> Op.DIFERENTE; case ">" -> Op.MAIOR; case ">=" -> Op.MAIOR_IGUAL; case "<" -> Op.MENOR; case "<=" -> Op.MENOR_IGUAL; default -> null; };
                if (n.op == null || v >= b) return texto(ini, fim);
                String d = trecho(v, b), dia = n.op == Op.MENOR ? semMaisUmDia(d) : n.op == Op.MAIOR_IGUAL ? casa(SO_O_DIA, d) : null;
                if (dia != null) n.op = n.op == Op.MENOR ? Op.FIM_DO_DIA : Op.INICIO_DO_DIA;
                n.valores.add(dia != null ? dia : d);
                return n;
            }
        }
        return texto(ini, fim);
    }

    private static String semMaisUmDia(String s) {
        for (Pattern p : MAIS_UM_DIA) if (casa(p, s) != null) return casa(p, s);
        return null;
    }

    private static String casa(Pattern p, String s) {
        Matcher m = p.matcher(s.trim());
        if (m.matches()) for (int g = 1; g <= m.groupCount(); g++) if (m.group(g) != null) return m.group(g);
        return null;
    }

    // ------------------------------------------------------------------ em português

    /** O nome do parâmetro, se o valor é só ele; senão null. */
    public static String parametro(String valor) { return valor.trim().matches(PARAMETRO) ? valor.trim().substring(3, valor.trim().length() - 1) : null; }

    static String valorEmPortugues(String v) {
        String s = v.trim().replaceAll("\\s+", " "), p = parametro(s);
        if (p != null) return "o parâmetro " + p;
        Matcher m = Pattern.compile("(?i)(?:DATE\\s*)?'(\\d{4})-(\\d\\d)-(\\d\\d)'").matcher(s);
        if (m.matches()) return m.group(3) + "/" + m.group(2) + "/" + m.group(1);
        return s.matches("'([^']|'')*'") ? "\"" + s.substring(1, s.length() - 1).replace("''", "'") + "\"" : s;
    }

    /** "NUMERO" em PEDIDOS.NUMERO; um cálculo ou um parâmetro ficam como estão. */
    static String nomeDaColuna(String c) {
        String s = c.trim().replaceAll("\\s+", " "), p = parametro(s);
        return p != null ? "o parâmetro " + p : s.matches("[\\w$#\"`.\\[\\]]+") ? s.substring(s.lastIndexOf('.') + 1) : s;
    }

    /** Uma comparação em português: "NUMERO é igual a o parâmetro…" já com a contração certa. */
    public static String frase(No n) {
        switch (n.tipo) {
            case TODAS: return "TODAS estas precisam valer";
            case QUALQUER: return "QUALQUER UMA destas basta";
            case NAO: return "NÃO pode valer";
            case TEXTO: return n.texto.trim().replaceAll("\\s+", " ");
            default: return nomeDaColuna(n.coluna) + " " + comValor(n);
        }
    }

    static String comValor(No n) {
        if (n.op.semValor()) return n.op.nome;
        List<String> l = n.valores.stream().map(CondicoesSql::valorEmPortugues).toList();
        boolean param = l.size() == 1 && l.get(0).startsWith("o parâmetro ");
        String v = l.get(0);
        return switch (n.op) {
            case NA_LISTA, FORA_DA_LISTA -> n.op.nome + (param ? " d" + v : ": " + String.join("; ", l));
            case ENTRE, FORA_DO_INTERVALO -> n.op.nome + " " + v + " e " + l.get(1);
            case INICIO_DO_DIA -> n.op.nome + " " + (param ? "d" + v : v);
            case FIM_DO_DIA -> "vai até o fim do dia " + (param ? "d" + v : "de " + v);
            case PARECE, NAO_PARECE, MAIOR, MENOR -> n.op.nome + " " + v;
            case DIFERENTE -> param ? "é diferente d" + v : n.op.nome + " " + v;
            default -> param ? n.op.nome.replaceAll(" a$", " ao") + v.substring(1) : n.op.nome + " " + v;
        };
    }

    /** A árvore inteira em linhas, com recuo: para dicas e para o mapa. */
    public String emPortugues() {
        if (raiz == null) return "Sem condições: vêm todas as linhas das tabelas.";
        StringBuilder s = new StringBuilder();
        linhas(raiz, 0, "", s);
        return s.toString().stripTrailing();
    }

    private static void linhas(No n, int recuo, String antes, StringBuilder s) {
        s.append("    ".repeat(recuo)).append(antes).append(frase(n)).append(n.filhos.isEmpty() ? "" : ":").append('\n');
        for (int i = 0; i < n.filhos.size(); i++) linhas(n.filhos.get(i), recuo + 1, n.tipo == Tipo.QUALQUER ? "Opção " + (i + 1) + ": " : "", s);
    }

    /** Só as comparações (e os textos), sem os grupos. */
    public List<No> folhas() { List<No> l = new ArrayList<>(); if (raiz != null) folhas(raiz, l); return l; }
    private static void folhas(No n, List<No> l) { if (n.filhos.isEmpty()) l.add(n); else for (No f : n.filhos) folhas(f, l); }

    // ------------------------------------------------------------------ simular

    public enum Efeito { FILTRA, VALE_SEMPRE, NUNCA_VALE }

    /** O que cada parte faz quando só os parâmetros de "preenchidos" têm valor. Não consulta o banco: não diz quais linhas vêm. */
    public static Efeito efeito(No n, Set<String> preenchidos) {
        switch (n.tipo) {
            case TODAS: case QUALQUER: {
                // numa conjunção, uma parte que nunca vale derruba tudo; numa disjunção, a que vale sempre libera tudo
                Efeito forte = n.tipo == Tipo.TODAS ? Efeito.NUNCA_VALE : Efeito.VALE_SEMPRE, neutro = n.tipo == Tipo.TODAS ? Efeito.VALE_SEMPRE : Efeito.NUNCA_VALE;
                Efeito r = neutro;
                for (No f : n.filhos) { Efeito e = efeito(f, preenchidos); if (e == forte) return forte; if (e == Efeito.FILTRA) r = e; }
                return r;
            }
            case NAO: {
                No f = n.filhos.get(0);
                if (f.op != null && f.op.semValor() && parametro(f.coluna) != null) return efeito(f, preenchidos) == Efeito.NUNCA_VALE ? Efeito.VALE_SEMPRE : Efeito.NUNCA_VALE;
                return efeito(f, preenchidos) == Efeito.NUNCA_VALE && f.tipo != Tipo.COMPARACAO ? Efeito.FILTRA : efeito(f, preenchidos);
            }
            case TEXTO: return Efeito.FILTRA;
            default:
        }
        String p = parametro(n.coluna);
        if (n.op.semValor()) return p == null ? Efeito.FILTRA : preenchidos.contains(p) == (n.op == Op.PREENCHIDO) ? Efeito.VALE_SEMPRE : Efeito.NUNCA_VALE;
        // $X{IN, coluna, LISTA} sem a lista vira 0 = 0: não filtra
        if (n.texto.trim().startsWith("$X{")) return preenchidos.contains(parametro(n.valores.get(0))) ? Efeito.FILTRA : Efeito.VALE_SEMPRE;
        return vazios(n, preenchidos).isEmpty() ? Efeito.FILTRA : Efeito.NUNCA_VALE;
    }

    /** Os parâmetros sem valor que fazem a comparação nunca valer (comparar com vazio não dá verdadeiro no SQL). */
    public static Set<String> vazios(No n, Set<String> preenchidos) {
        Set<String> s = new LinkedHashSet<>();
        if (n.tipo == Tipo.COMPARACAO && !n.op.semValor() && !n.texto.trim().startsWith("$X{")) {
            List<String> l = new ArrayList<>(n.valores);
            // numa lista escrita à mão, um valor vazio não impede os outros
            if (n.op == Op.NA_LISTA && l.stream().anyMatch(v -> parametro(v) == null || preenchidos.contains(parametro(v)))) l.clear();
            l.add(n.coluna);
            for (String v : l) { String p = parametro(v); if (p != null && !preenchidos.contains(p)) s.add(p); }
        }
        for (No f : n.filhos) s.addAll(vazios(f, preenchidos));
        return s;
    }

    /** O que preencher para a condição passar a valer: entre alternativas, a que já foi começada; nenhuma começada, "uma das opções". */
    public static String falta(No n, Set<String> preenchidos) {
        if (efeito(n, preenchidos) != Efeito.NUNCA_VALE) return "";
        if (n.tipo == Tipo.TODAS) {
            Set<String> s = new LinkedHashSet<>();
            for (No f : n.filhos) if (!falta(f, preenchidos).isEmpty()) s.add(falta(f, preenchidos));
            List<String> l = new ArrayList<>(s);
            return l.size() < 3 ? String.join(" e ", l) : String.join(", ", l.subList(0, l.size() - 1)) + " e " + l.get(l.size() - 1);
        }
        if (n.tipo == Tipo.QUALQUER) {
            No perto = null;
            for (No f : n.filhos) if (!vazios(f, preenchidos).isEmpty() && !Collections.disjoint(ConsultaSql.parametros(f.texto), preenchidos)
                && (perto == null || vazios(f, preenchidos).size() < vazios(perto, preenchidos).size())) perto = f;
            if (perto != null) return falta(perto, preenchidos);
            List<String> l = n.filhos.stream().filter(f -> !vazios(f, preenchidos).isEmpty()).map(f -> falta(f, preenchidos)).toList();
            return l.isEmpty() ? "" : l.size() == 1 ? l.get(0) : "uma das opções (" + String.join("; ou ", l) + ")";
        }
        return String.join(" e ", vazios(n, preenchidos));
    }

    // ------------------------------------------------------------------ escrever uma comparação

    public enum Banco {
        ORACLE("Oracle"), PADRAO("PostgreSQL ou Firebird"), MYSQL("MySQL ou MariaDB"), SQLSERVER("SQL Server");
        public final String nome;
        Banco(String n) { nome = n; }

        /** "SQL Server" → SQLSERVER; "mariadb" → MYSQL; null se não for o nome de um destes. */
        public static Banco chamado(String s) {
            String t = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            return t.isEmpty() ? null : t.startsWith("oracle") ? ORACLE : t.startsWith("postgre") || t.equals("firebird") ? PADRAO : t.equals("mysql") || t.equals("mariadb") ? MYSQL : t.equals("sqlserver") ? SQLSERVER : null;
        }

        /** O banco que o SQL entrega por usar o que só ele tem; null se a consulta serve em qualquer um. */
        public static Banco peloSql(String sql) {
            String s = sql.replaceAll("(?s)'[^']*'|/\\*.*?\\*/", " ").replaceAll("--[^\\n]*", " ");
            if (Pattern.compile("(?i)\\bNVL2?\\s*\\(|\\bSYSDATE\\b(?!\\s*\\()|\\bROWNUM\\b|\\(\\+\\)|\\bLISTAGG\\s*\\(|\\bTRUNC\\s*\\(\\s*\\$P").matcher(s).find()) return ORACLE;
            if (Pattern.compile("(?i)\\bISNULL\\s*\\([^()]*,|\\bGETDATE\\s*\\(|\\bDATEADD\\s*\\(\\s*DAY\\b|\\bSELECT\\s+TOP\\b").matcher(s).find()) return SQLSERVER;
            if (Pattern.compile("(?i)`|\\bIFNULL\\s*\\(|\\bDATE_ADD\\s*\\(|\\bDATE_FORMAT\\s*\\(|\\bGROUP_CONCAT\\s*\\(").matcher(s).find()) return MYSQL;
            return Pattern.compile("(?i)::\\w|\\bILIKE\\b|\\bSTRING_AGG\\s*\\(|\\bSELECT\\s+FIRST\\s+\\d").matcher(s).find() ? PADRAO : null;
        }
    }

    private static boolean literal(String v) { return v.trim().matches("(?is)(DATE\\s*)?'[^']*'"); }

    /** Sem a hora: o sistema pode mandar a data com ela, e o Oracle e o Firebird a usariam. */
    static String soODia(String v, Banco b) { return literal(v) || TEXTO_EM_DATA.matcher(v.trim()).matches() ? v : b == Banco.ORACLE ? "TRUNC(" + v + ")" : "CAST(" + v + " AS DATE)"; }

    /**
     * O parâmetro que o sistema envia como texto (31/12/2026, com ou sem a hora) virando data no próprio SQL.
     * Serve para os sistemas que não sabem enviar uma data de verdade, como os que montam os parâmetros a partir de um menu.
     */
    public static String textoEmData(String v, Banco b) {
        String t = "CAST(" + v + " AS VARCHAR(30))";
        return switch (b) {
            case ORACLE -> "TO_DATE(SUBSTR(TRIM(" + v + "), 1, 10), 'DD/MM/YYYY')";
            case MYSQL -> "STR_TO_DATE(SUBSTRING(TRIM(" + v + "), 1, 10), '%d/%m/%Y')";
            case SQLSERVER -> "CONVERT(DATE, SUBSTRING(LTRIM(" + v + "), 1, 10), 103)";
            // o Firebird não tem TO_DATE: aaaa-mm-dd montado aos pedaços serve nele e no PostgreSQL
            case PADRAO -> "CAST(SUBSTRING(" + t + " FROM 7 FOR 4) || '-' || SUBSTRING(" + t + " FROM 4 FOR 2) || '-' || SUBSTRING(" + t + " FROM 1 FOR 2) AS DATE)";
        };
    }

    /** O trecho converte em data um parâmetro que chega como texto? */
    public static boolean dataComoTexto(String sql) { return TEXTO_EM_DATA.matcher(sql).find(); }

    static String maisUmDia(String v, Banco b) {
        return switch (b) { case ORACLE -> soODia(v, b) + " + 1"; case PADRAO -> (TEXTO_EM_DATA.matcher(v.trim()).matches() ? v : "CAST(" + v + " AS DATE)") + " + 1"; case MYSQL -> "DATE_ADD(" + soODia(v, b) + ", INTERVAL 1 DAY)"; case SQLSERVER -> "DATEADD(DAY, 1, " + soODia(v, b) + ")"; };
    }

    /** A comparação em SQL. valores já vêm em SQL ($P{X}, 'texto', 10); PERIODO recebe os dois. */
    public static String escrever(String coluna, Op op, List<String> valores, Banco banco) {
        String c = coluna.trim(), v = valores.isEmpty() ? "" : valores.get(0);
        return switch (op) {
            case IGUAL -> c + " = " + v; case DIFERENTE -> c + " <> " + v; case MAIOR -> c + " > " + v; case MAIOR_IGUAL -> c + " >= " + v;
            case MENOR -> c + " < " + v; case MENOR_IGUAL -> c + " <= " + v;
            case INICIO_DO_DIA -> c + " >= " + soODia(v, banco);
            case FIM_DO_DIA -> c + " < " + maisUmDia(v, banco);
            case PERIODO -> c + " >= " + soODia(v, banco) + " AND " + c + " < " + maisUmDia(valores.get(1), banco);
            case PARECE -> c + " LIKE " + v; case NAO_PARECE -> c + " NOT LIKE " + v;
            case VAZIO -> c + " IS NULL"; case PREENCHIDO -> c + " IS NOT NULL";
            case ENTRE -> c + " BETWEEN " + v + " AND " + valores.get(1); case FORA_DO_INTERVALO -> c + " NOT BETWEEN " + v + " AND " + valores.get(1);
            case NA_LISTA, FORA_DA_LISTA -> valores.size() == 1 && parametro(v) != null ? "$X{" + (op == Op.NA_LISTA ? "IN" : "NOTIN") + ", " + c + ", " + parametro(v) + "}"
                : c + (op == Op.NA_LISTA ? " IN (" : " NOT IN (") + String.join(", ", valores) + ")";
        };
    }

    // ------------------------------------------------------------------ mudanças (cada uma devolve o SQL novo)

    private static String protegido(String condicao, boolean dentroDeTodas) {
        No r = de(condicao).raiz;
        boolean precisa = r != null && (dentroDeTodas ? r.tipo == Tipo.QUALQUER : r.tipo == Tipo.TODAS || r.tipo == Tipo.QUALQUER);
        return precisa && !cercado(r, condicao) ? "(" + condicao.trim() + ")" : condicao.trim();
    }

    /** O grupo já está entre parênteses? */
    private static boolean cercado(No n, String texto) { return n.grupo() && texto.trim().startsWith("(") && n.filhos.get(0).ini > n.ini && fechaNoFim(texto.trim()); }

    private static boolean fechaNoFim(String s) {
        CondicoesSql c = de(s);
        return !c.tk.isEmpty() && c.tk.get(0).simbolo("(") && c.fecha(0) == c.tk.size() - 1;
    }

    public String trocar(No n, String condicao) throws ConsultaSql.NaoDa {
        ConsultaSql.conferirTrecho(condicao, "a condição");
        String c = n.pai == null ? condicao.trim() : protegido(condicao, n.pai.tipo != Tipo.QUALQUER);
        if (n.pai != null && n.pai.tipo == Tipo.NAO && !fechaNoFim(c)) c = "(" + c + ")";
        return ConsultaSql.conferido(sql.substring(0, n.ini) + c + sql.substring(n.fim));
    }

    /**
     * Junta uma condição a um grupo ou a uma comparação. todas: a nova TAMBÉM precisa valer (AND); senão, ela é uma
     * alternativa (OR). alvo null: a consulta inteira.
     */
    public String acrescentar(No alvo, boolean todas, String condicao) throws ConsultaSql.NaoDa {
        ConsultaSql.conferirTrecho(condicao, "a condição");
        if (raiz == null) return consulta.adicionarCondicao(condicao);
        No a = alvo == null ? raiz : alvo;
        Tipo quer = todas ? Tipo.TODAS : Tipo.QUALQUER;
        String junta = todas ? "AND " : "OR ", c = protegido(condicao, todas);
        if (a.tipo != quer && a.pai != null && a.pai.tipo == quer) return junto(a.pai, a, junta + c);
        if (a.tipo == quer) return junto(a, a.filhos.get(a.filhos.size() - 1), junta + c);
        if (a == raiz && todas) return consulta.adicionarCondicao(condicao);
        String atual = sql.substring(a.ini, a.fim), novo = protegido(atual, todas) + (a == raiz && sql.contains("\n") ? consulta.quebra(a.ini) + "   " : " ") + junta + c;
        return ConsultaSql.conferido(sql.substring(0, a.ini) + (a == raiz ? novo : "(" + novo + ")") + sql.substring(a.fim));
    }

    private String junto(No grupo, No depoisDe, String texto) throws ConsultaSql.NaoDa {
        int i = grupo.filhos.indexOf(depoisDe);
        No x = i > 0 ? depoisDe : grupo.filhos.get(1);
        // se os vizinhos estão um por linha, a nova também fica
        boolean linhas = sql.substring(grupo.filhos.get(grupo.filhos.indexOf(x) - 1).fim, x.ini).contains("\n");
        return ConsultaSql.conferido(sql.substring(0, depoisDe.fim) + (linhas ? consulta.quebra(x.ini) : " ") + texto + sql.substring(depoisDe.fim));
    }

    public String remover(No n) throws ConsultaSql.NaoDa {
        while (n.pai != null && n.pai.tipo == Tipo.NAO) n = n.pai;
        if (n.pai == null) return consulta.semWhere();
        List<No> l = n.pai.filhos;
        int i = l.indexOf(n);
        return ConsultaSql.conferido(i < l.size() - 1 ? sql.substring(0, n.ini) + sql.substring(l.get(i + 1).ini) : sql.substring(0, l.get(i - 1).fim) + sql.substring(n.fim));
    }

    /** Troca "todas precisam valer" por "qualquer uma basta", e vice-versa. */
    public String inverter(No n) throws ConsultaSql.NaoDa {
        if (!n.grupo()) throw new ConsultaSql.NaoDa("Escolha um grupo.");
        StringBuilder s = new StringBuilder(sql);
        for (int i = n.juntas.size() - 1; i >= 0; i--) s.replace(n.juntas.get(i)[0], n.juntas.get(i)[1], n.tipo == Tipo.TODAS ? "OR" : "AND");
        // um grupo dentro de outro do mesmo tipo só existe entre parênteses: trocar as junções não muda quem se junta com quem
        return ConsultaSql.conferido(s.toString());
    }
}
