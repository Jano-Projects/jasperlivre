package jano.jasperlivre;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import org.w3c.dom.Element;

/**
 * Fórmulas em português, no espírito do Crystal Reports, traduzidas para a expressão Java que o JasperReports entende:
 *
 *   se {VALOR} &gt; 1000 então "Alto" senão "Normal"
 *   {QUANTIDADE} * {PRECO}
 *   {CLIENTE} contém "Ltda" e {DATA} entre #01/01/2026# e #31/12/2026#
 *
 * {CAMPO} é um campo, {?PARAMETRO} um parâmetro e {@FORMULA} uma fórmula, um total ou uma variável.
 *
 * A tradução cuida do que mais dá erro em Java: contas com BigDecimal, comparação de textos e valores vazios
 * (vazio vale zero nas contas e texto vazio nas junções; numa comparação, vazio só é igual a vazio). Só usa classes
 * do próprio Java 8, para o .jasper rodar no sistema sem bibliotecas a mais.
 *
 * O texto em português fica guardado num comentário no começo da expressão ({@link #MARCA}), que o JasperReports
 * ignora: é assim que a fórmula volta a abrir em português, mesmo que o arquivo passe por outro editor.
 */
public final class FormulaSimples {

    /** O que não deu para entender, em português, e onde (posição no texto). */
    public static final class Erro extends Exception {
        public final int posicao;
        Erro(String m, int posicao) { super(m, null, false, false); this.posicao = posicao; }
    }

    public enum Tipo { TEXTO("texto"), NUMERO("número"), DATA("data"), LOGICO("sim ou não");
        public final String nome; Tipo(String n) { nome = n; } }

    /** A expressão Java, o tipo do resultado e a classe Java certa para uma variável com ela. */
    public record Traducao(String java, Tipo tipo, String classe) { }

    static final String MARCA = "/*=";

    /**
     * Um pedaço traduzido. java só vale quando todas as condições são verdadeiras (ex.: "$F{X} != null");
     * podeSerNulo: o próprio java pode dar nulo.
     */
    private record No(String java, Tipo tipo, List<String> condicoes, boolean podeSerNulo, String diaSeguinte, boolean inteiro, int pos) {
        No(String java, Tipo tipo, int pos) { this(java, tipo, List.of(), false, null, false, pos); }
        /** As condições para o valor existir. */
        List<String> existe() {
            if (!podeSerNulo) return condicoes;
            List<String> l = new ArrayList<>(condicoes);
            l.add(java + " != null");
            return l;
        }
        String ou(String vazio) { List<String> c = existe(); return c.isEmpty() ? java : "(" + String.join(" && ", c) + " ? " + java + " : " + vazio + ")"; }
        /** O valor, ou nulo quando não existe. */
        String fim() { return condicoes.isEmpty() ? java : "(" + String.join(" && ", condicoes) + " ? " + java + " : null)"; }
        String se(String condicao) { List<String> l = new ArrayList<>(existe()); l.add(condicao); return l.size() == 1 ? condicao : "(" + String.join(" && ", l) + ")"; }
    }

    private enum T { NUMERO, TEXTO, DATA, REF, PALAVRA, SIMBOLO, FIM }
    private record Simbolo(T t, String v, int pos) { }

    private static final int LIMITE = 20_000;
    private static final Set<String> RESERVADAS = Set.of("se", "entao", "senao", "e", "ou", "nao", "contem", "comeca", "termina", "com", "esta", "vazio", "vazia", "entre", "em");

    private final Element conjunto;
    private final boolean filtro;
    private final List<Simbolo> simbolos = new ArrayList<>();
    private int p;
    /** Traduz como antes da 1.0.0, para reconhecer as fórmulas gravadas por versões anteriores. */
    private boolean antiga;

    private FormulaSimples(Element conjunto, boolean filtro) { this.conjunto = conjunto; this.filtro = filtro; }

    // ------------------------------------------------------------------ para quem usa

    /** Traduz. conjunto: a raiz do relatório ou um subDataset; filtro: a fórmula decide quais linhas entram. */
    public static Traducao traduzir(String texto, Element conjunto, boolean filtro) throws Erro { return traduzir(texto, conjunto, filtro, false); }

    private static Traducao traduzir(String texto, Element conjunto, boolean filtro, boolean antiga) throws Erro {
        if (texto == null || texto.isBlank()) throw new Erro("A fórmula está vazia.", 0);
        FormulaSimples f = new FormulaSimples(conjunto, filtro);
        f.antiga = antiga;
        f.ler(texto);
        No n = f.expressao();
        Simbolo s = f.ver();
        if (s.t != T.FIM) throw new Erro("Não entendi a partir de \"" + s.v + "\". Falta um operador (+, =, e, ou…)?", s.pos);
        if (filtro && n.tipo != Tipo.LOGICO)
            throw new Erro("Um filtro precisa ser uma condição (sim ou não), e o resultado aqui é " + n.tipo.nome + ". Compare com alguma coisa, ex.: {CAMPO} > 100.", 0);
        String java = n.fim();
        if (java.length() > LIMITE) throw new Erro("A fórmula ficou grande demais. Divida em duas: crie uma para a primeira parte e use {@NOME} aqui.", 0);
        String classe = n.tipo == Tipo.TEXTO ? "java.lang.String" : n.tipo == Tipo.LOGICO ? "java.lang.Boolean" : n.tipo == Tipo.DATA ? "java.util.Date" : "java.math.BigDecimal";
        return new Traducao(java, n.tipo, classe);
    }

    /** A expressão a gravar: o Java com o texto em português guardado no começo. */
    public static String guardar(String texto, Traducao t) {
        String s = texto.trim();
        // dentro de um comentário Java, estes dois quebrariam a compilação: nesse caso fica só o Java
        if (s.contains("*/") || s.contains("\\u") || s.contains("$")) return t.java;
        return MARCA + " " + s + " */\n" + t.java;
    }

    /**
     * O texto em português de uma expressão guardada, ou null. Só vale se ainda der o mesmo Java:
     * se alguém mexeu no Java depois (aqui ou em outro editor), é o Java que manda.
     */
    public static String emPortugues(String expressao, Element conjunto, boolean filtro) {
        String[] partes = separar(expressao);
        if (partes == null) return null;
        for (boolean antiga : new boolean[]{false, true})
            try { if (semEspacos(traduzir(partes[0], conjunto, filtro, antiga).java).equals(semEspacos(partes[1]))) return partes[0]; }
            catch (Erro e) { return null; }
        return null;
    }

    private static String semEspacos(String s) { return s.replaceAll("\\s+", " ").trim(); }

    /** {texto em português, Java}, ou null se a expressão não tem a marca. */
    static String[] separar(String expressao) {
        if (expressao == null || !expressao.stripLeading().startsWith(MARCA)) return null;
        String s = expressao.strip();
        int f = s.indexOf("*/");
        return f < 0 ? null : new String[]{s.substring(MARCA.length(), f).trim(), s.substring(f + 2).trim()};
    }

    /** A expressão sem o comentário com o texto em português. */
    public static String soJava(String expressao) {
        String[] p = separar(expressao);
        return p == null ? expressao : p[1];
    }

    /** Como mostrar a expressão numa lista ou no desenho: em português, se ela foi escrita assim. */
    public static String legivel(String expressao) {
        String[] p = separar(expressao);
        return p == null ? expressao : p[0];
    }

    /** O texto guardado acompanha o novo nome de um campo ($F), parâmetro ($P) ou variável ($V). */
    static String renomearNoTexto(String expressao, Map<String, String> trocas) {
        String[] partes = separar(expressao);
        if (partes == null) return expressao;
        String t = partes[0];
        for (Map.Entry<String, String> e : trocas.entrySet()) t = t.replace(referencia(e.getKey()), referencia(e.getValue()));
        return MARCA + " " + t + " */\n" + partes[1];
    }

    private static String referencia(String java) {
        return java.replaceFirst("^\\$F!?\\{", "{").replaceFirst("^\\$P!?\\{", "{?").replaceFirst("^\\$V!?\\{", "{@");
    }

    // ------------------------------------------------------------------ leitura

    /** O nome mais próximo do digitado, com até duas letras trocadas, faltando ou sobrando. */
    private static Element parecido(Element conjunto, String tag, String nome) {
        Element melhor = null;
        int menor = nome.length() < 4 ? 2 : 3;
        for (Element e : Relatorio.filhos(conjunto, tag)) {
            int d = distancia(semAcento(nome), semAcento(e.getAttribute("name")));
            if (d < menor) { menor = d; melhor = e; }
        }
        return melhor;
    }

    private static int distancia(String a, String b) {
        int[] ant = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) ant[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] at = new int[b.length() + 1];
            at[0] = i;
            for (int j = 1; j <= b.length(); j++) at[j] = Math.min(Math.min(at[j - 1], ant[j]) + 1, ant[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            ant = at;
        }
        return ant[b.length()];
    }

    static String semAcento(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private void ler(String s) throws Erro {
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            int ini = i;
            if (Character.isWhitespace(c) || c == '\u00A0') { i++; continue; }
            if (s.startsWith("//", i)) { while (i < n && s.charAt(i) != '\n') i++; continue; }
            if (c == '{') {
                int f = s.indexOf('}', i);
                if (f < 0) throw new Erro("Falta fechar a chave } do campo.", ini);
                simbolos.add(new Simbolo(T.REF, s.substring(i + 1, f).trim(), ini));
                i = f + 1;
            } else if (c == '"' || c == '\'' || c == '“') {
                char fecha = c == '“' ? '”' : c;
                int f = s.indexOf(fecha, i + 1);
                if (f < 0) throw new Erro("Falta fechar as aspas do texto.", ini);
                simbolos.add(new Simbolo(T.TEXTO, s.substring(i + 1, f), ini));
                i = f + 1;
            } else if (c == '#') {
                int f = s.indexOf('#', i + 1);
                if (f < 0) throw new Erro("Falta o # do fim da data. Escreva como #31/12/2026#.", ini);
                simbolos.add(new Simbolo(T.DATA, s.substring(i + 1, f).trim(), ini));
                i = f + 1;
            } else if (Character.isDigit(c)) {
                while (i < n && Character.isDigit(s.charAt(i))) i++;
                // vírgula ou ponto só é decimal com dígito dos dois lados: em arredondar({X}, 2) ela separa
                if (i + 1 < n && (s.charAt(i) == ',' || s.charAt(i) == '.') && Character.isDigit(s.charAt(i + 1))) {
                    i++;
                    while (i < n && Character.isDigit(s.charAt(i))) i++;
                    if (i + 1 < n && (s.charAt(i) == ',' || s.charAt(i) == '.') && Character.isDigit(s.charAt(i + 1)))
                        throw new Erro("Escreva o número sem separador de milhar, ex.: 1234,56.", ini);
                }
                simbolos.add(new Simbolo(T.NUMERO, s.substring(ini, i).replace(',', '.'), ini));
            } else if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
                simbolos.add(new Simbolo(T.PALAVRA, s.substring(ini, i), ini));
            } else {
                String dois = i + 1 < n ? s.substring(i, i + 2) : "";
                String v = Set.of("<=", ">=", "<>", "!=", "==").contains(dois) ? dois : String.valueOf(c);
                if (v.length() == 1 && "+-*/&=<>();,≤≥≠".indexOf(c) < 0) throw new Erro("Não conheço o símbolo \"" + c + "\".", ini);
                i += v.length();
                v = switch (v) { case "≤" -> "<="; case "≥" -> ">="; case "≠", "!=" -> "<>"; case "==" -> "="; default -> v; };
                simbolos.add(new Simbolo(T.SIMBOLO, v, ini));
            }
        }
        simbolos.add(new Simbolo(T.FIM, "", n));
    }

    private Simbolo ver() { return simbolos.get(p); }
    private Simbolo ver(int k) { return simbolos.get(Math.min(p + k, simbolos.size() - 1)); }
    private Simbolo pegar() { return simbolos.get(p < simbolos.size() - 1 ? p++ : p); }
    private static boolean eh(Simbolo s, String palavra) { return s.t == T.PALAVRA && semAcento(s.v).equals(palavra); }
    private boolean come(String palavra) { if (!eh(ver(), palavra)) return false; p++; return true; }
    private boolean simbolo(String v) { if (ver().t != T.SIMBOLO || !ver().v.equals(v)) return false; p++; return true; }

    private void exige(String v, String porque) throws Erro {
        if (!simbolo(v)) throw new Erro("Falta \"" + v + "\" " + porque + ".", ver().pos);
    }

    // ------------------------------------------------------------------ gramática

    private No expressao() throws Erro {
        if (!eh(ver(), "se")) return ou();
        int pos = pegar().pos;
        No c = logico(ou(), "Depois do \"se\"");
        if (!come("entao")) throw new Erro("Falta o \"então\" depois da condição do \"se\".", ver().pos);
        No a = expressao(), b = null;
        if (come("senao")) b = expressao();
        if (b != null && a.tipo != b.tipo)
            throw new Erro("O \"então\" dá " + a.tipo.nome + " e o \"senão\" dá " + b.tipo.nome + ": os dois precisam ser do mesmo tipo. Use texto(…) para transformar em texto.", b.pos);
        String senao = b != null ? b.fim() : a.tipo == Tipo.LOGICO ? "false" : "null";
        boolean nulo = a.podeSerNulo || !a.condicoes.isEmpty() || senao.equals("null") || b != null && (b.podeSerNulo || !b.condicoes.isEmpty());
        return new No("(" + c.java + " ? " + a.fim() + " : " + senao + ")", a.tipo, List.of(), nulo, null, a.inteiro && (b == null || b.inteiro), pos);
    }

    private No logico(No n, String onde) throws Erro {
        if (n.tipo == Tipo.LOGICO) return n;
        throw new Erro(onde + " vai uma condição (sim ou não), e isto é " + n.tipo.nome + ".", n.pos);
    }

    private No ou() throws Erro {
        No a = e();
        while (eh(ver(), "ou")) {
            pegar();
            No b = e();
            a = new No("(" + logico(a, "Antes do \"ou\"").java + " || " + logico(b, "Depois do \"ou\"").java + ")", Tipo.LOGICO, a.pos);
        }
        return a;
    }

    private No e() throws Erro {
        No a = nao();
        while (eh(ver(), "e")) {
            pegar();
            No b = nao();
            a = new No("(" + logico(a, "Antes do \"e\"").java + " && " + logico(b, "Depois do \"e\"").java + ")", Tipo.LOGICO, a.pos);
        }
        return a;
    }

    private No nao() throws Erro {
        if (!eh(ver(), "nao")) return comparacao();
        int pos = pegar().pos;
        return new No("!" + logico(nao(), "Depois do \"não\"").java, Tipo.LOGICO, pos);
    }

    private No comparacao() throws Erro {
        No a = soma();
        Simbolo s = ver();
        if (s.t == T.SIMBOLO && Set.of("=", "<>", "<", ">", "<=", ">=").contains(s.v)) { pegar(); return comparar(a, s.v, soma(), s.pos); }
        boolean negar = eh(s, "nao") && ver(1).t == T.PALAVRA && Set.of("contem", "comeca", "termina", "esta", "entre", "em").contains(semAcento(ver(1).v));
        if (negar) pegar();
        No r;
        s = ver();
        if (come("contem")) r = texto2(a, "contains", soma(), s.pos);
        else if (eh(s, "comeca") || eh(s, "termina")) {
            boolean comeca = eh(pegar(), "comeca");
            if (!come("com")) throw new Erro("Falta o \"com\": escreva " + (comeca ? "começa com" : "termina com") + " \"texto\".", ver().pos);
            r = texto2(a, comeca ? "startsWith" : "endsWith", soma(), s.pos);
        } else if (come("esta")) {
            if (!come("vazio") && !come("vazia")) throw new Erro("Depois de \"está\" vai \"vazio\".", ver().pos);
            r = vazio(a, s.pos);
        } else if (come("entre")) {
            No de = soma();
            if (!come("e")) throw new Erro("Falta o \"e\": escreva entre 10 e 20.", ver().pos);
            No ate = soma();
            r = new No("(" + comparar(a, ">=", de, s.pos).java + " && " + comparar(a, "<=", ate, s.pos).java + ")", Tipo.LOGICO, s.pos);
        } else if (come("em")) {
            exige("(", "depois de \"em\", ex.: em (\"SP\"; \"RJ\")");
            List<String> l = new ArrayList<>();
            do l.add(comparar(a, "=", soma(), s.pos).java); while (simbolo(";") || simbolo(","));
            exige(")", "para fechar a lista do \"em\"");
            r = new No("(" + String.join(" || ", l) + ")", Tipo.LOGICO, s.pos);
        } else if (negar) throw new Erro("Não entendi o que vem depois do \"não\".", s.pos);
        else return a;
        return negar ? new No("!" + r.java, Tipo.LOGICO, r.pos) : r;
    }

    private No soma() throws Erro {
        No a = produto();
        while (true) {
            Simbolo s = ver();
            if (!simbolo("+") && !simbolo("-") && !simbolo("&")) return a;
            No b = produto();
            if (s.v.equals("&") || s.v.equals("+") && (a.tipo == Tipo.TEXTO || b.tipo == Tipo.TEXTO))
                a = new No("(" + emTexto(a) + " + " + emTexto(b) + ")", Tipo.TEXTO, a.pos);
            else a = conta(s.v.equals("+") ? "add" : "subtract", a, b, s);
        }
    }

    private No produto() throws Erro {
        No a = unario();
        while (true) {
            Simbolo s = ver();
            if (simbolo("*")) a = conta("multiply", a, unario(), s);
            else if (simbolo("/")) {
                No b = unario();
                exigeNumeros(a, b, s);
                // divisão por zero não interrompe o relatório: o resultado fica vazio
                boolean fixo = b.java.matches("new BigDecimal\\(\"[\\d.]+\"\\)") && b.java.matches(".*[1-9].*");
                a = new No(valor(a) + ".divide(" + valor(b) + ", 10, RoundingMode.HALF_UP)", Tipo.NUMERO,
                    fixo ? List.of() : List.of(valor(b) + ".signum() != 0"), false, null, false, a.pos);
            } else return a;
        }
    }

    private static String valor(No n) { return n.ou("BigDecimal.ZERO"); }

    private static void exigeNumeros(No a, No b, Simbolo s) throws Erro {
        for (No n : List.of(a, b)) if (n.tipo != Tipo.NUMERO)
            throw new Erro("A conta com \"" + s.v + "\" precisa de números, e um dos lados é " + n.tipo.nome + "."
                + (n.tipo == Tipo.TEXTO ? " Use numero(…) para transformar o texto em número." : n.tipo == Tipo.DATA ? " Para datas, use dias_entre(…) ou somar_dias(…)." : ""), n.pos);
    }

    private static No conta(String metodo, No a, No b, Simbolo s) throws Erro {
        exigeNumeros(a, b, s);
        return new No(valor(a) + "." + metodo + "(" + valor(b) + ")", Tipo.NUMERO, List.of(), false, null, a.inteiro && b.inteiro, a.pos);
    }

    private No unario() throws Erro {
        Simbolo s = ver();
        if (!simbolo("-")) return primario();
        No n = unario();
        if (n.tipo != Tipo.NUMERO) throw new Erro("O sinal de menos só vale para números.", s.pos);
        return new No(valor(n) + ".negate()", Tipo.NUMERO, List.of(), false, null, n.inteiro, s.pos);
    }

    private No primario() throws Erro {
        Simbolo s = pegar();
        switch (s.t) {
            case NUMERO: return new No("new BigDecimal(\"" + s.v + "\")", Tipo.NUMERO, List.of(), false, null, !s.v.contains("."), s.pos);
            case TEXTO: return new No(literal(s.v), Tipo.TEXTO, s.pos);
            case DATA: return data(s);
            case REF: return referencia(s);
            case SIMBOLO:
                if (s.v.equals("(")) { No n = expressao(); exige(")", "para fechar o parêntese"); return n; }
                throw new Erro("Não esperava \"" + s.v + "\" aqui: falta um campo ou valor.", s.pos);
            case FIM: throw new Erro("A fórmula termina no meio: falta um campo ou valor.", s.pos);
            default:
        }
        String f = semAcento(s.v);
        if (f.equals("verdadeiro") || f.equals("sim")) return new No("true", Tipo.LOGICO, s.pos);
        if (f.equals("falso")) return new No("false", Tipo.LOGICO, s.pos);
        if (simbolo("(")) return funcao(s, f, argumentos());
        if (f.equals("hoje") || f.equals("agora")) return funcao(s, f, List.of());
        if (RESERVADAS.contains(f)) throw new Erro("Não esperava \"" + s.v + "\" aqui: falta um campo ou valor antes.", s.pos);
        String dica = existente(s.v) != null ? " Para usar o campo, escreva {" + existente(s.v) + "}." : " Campos vão entre chaves, {CAMPO}, e textos entre aspas, \"texto\".";
        throw new Erro("Não conheço \"" + s.v + "\"." + dica, s.pos);
    }

    private String existente(String nome) {
        for (Element e : Relatorio.filhos(conjunto, "field")) if (e.getAttribute("name").equalsIgnoreCase(nome)) return e.getAttribute("name");
        return null;
    }

    private List<No> argumentos() throws Erro {
        List<No> l = new ArrayList<>();
        if (simbolo(")")) return l;
        do l.add(expressao()); while (simbolo(";") || simbolo(","));
        exige(")", "para fechar a função");
        return l;
    }

    // ------------------------------------------------------------------ valores

    static String literal(String s) {
        // "$F{" num texto fixo: o JasperReports tomaria por um campo; o cifrão escrito pelo código passa
        return "\"" + s.replace("\\", "\\\\").replaceAll("\\$(?=[FPVRX]!?\\{)", "\\\\u0024").replace("\"", "\\\"").replace("\r", "").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static No data(Simbolo s) throws Erro {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})").matcher(s.v);
        try {
            if (m.matches()) {
                LocalDate d = LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
                return new No("java.sql.Date.valueOf(\"" + d + "\")", Tipo.DATA, List.of(), false, "java.sql.Date.valueOf(\"" + d.plusDays(1) + "\")", false, s.pos);
            }
        } catch (java.time.DateTimeException naoExiste) { throw new Erro("A data " + s.v + " não existe.", s.pos); }
        throw new Erro("Escreva a data como #31/12/2026# (dia, mês e ano com 4 dígitos).", s.pos);
    }

    static Tipo tipoDaClasse(String classe) {
        String c = classe.isEmpty() ? "String" : classe.substring(classe.lastIndexOf('.') + 1);
        switch (c) {
            case "String": return Tipo.TEXTO;
            case "Boolean": return Tipo.LOGICO;
            case "Date": case "Timestamp": return Tipo.DATA;
            case "BigDecimal": case "Integer": case "Long": case "Short": case "Double": case "Float": case "BigInteger": case "Number": return Tipo.NUMERO;
            default: return null;
        }
    }

    private No referencia(Simbolo s) throws Erro {
        char t = s.v.isEmpty() ? ' ' : s.v.charAt(0);
        String nome = t == '?' || t == '@' ? s.v.substring(1).trim() : s.v;
        String tag = t == '?' ? "parameter" : t == '@' ? "variable" : "field", letra = t == '?' ? "P" : t == '@' ? "V" : "F";
        Element achado = null, parecido = null;
        for (Element e : Relatorio.filhos(conjunto, tag)) {
            if (e.getAttribute("name").equals(nome)) achado = e;
            else if (e.getAttribute("name").equalsIgnoreCase(nome)) parecido = e;
        }
        String classe;
        if (achado != null) classe = achado.getAttribute("class");
        else if (t == '@' && (RelatorioDados.VARIAVEIS_PADRAO.contains(nome) || nome.endsWith("_COUNT") && Relatorio.existe(conjunto, "group", nome.substring(0, nome.length() - 6)))) classe = "java.lang.Integer";
        else {
            String oque = t == '?' ? "o parâmetro {?" : t == '@' ? "a fórmula ou o total {@" : "o campo {";
            String sinal = t == '?' ? "{?" : t == '@' ? "{@" : "{";
            String onde = "";
            if (parecido == null) parecido = parecido(conjunto, t == '?' ? "parameter" : t == '@' ? "variable" : "field", nome);
            if (parecido != null) onde = " Você quis dizer " + sinal + parecido.getAttribute("name") + "}?";
            else if (t != '?' && Relatorio.existe(conjunto, "parameter", nome)) onde = " Existe um parâmetro com esse nome: escreva {?" + nome + "}.";
            else if (t != '@' && Relatorio.existe(conjunto, "variable", nome)) onde = " Existe uma fórmula com esse nome: escreva {@" + nome + "}.";
            else if (t != ' ' && t != '{' && Relatorio.existe(conjunto, "field", nome)) onde = " Existe um campo com esse nome: escreva {" + nome + "}.";
            throw new Erro("Não achei " + oque + nome + "}." + onde, s.pos);
        }
        if (filtro && t == '@' && (achado == null || !Formulas.ehFormula(achado)))
            throw new Erro("O filtro não pode usar {@" + nome + "}: totais e contadores só existem depois que as linhas foram escolhidas.", s.pos);
        Tipo tipo = tipoDaClasse(classe);
        if (tipo == null) throw new Erro("{" + s.v + "} é do tipo " + classe + ", que só dá para usar no modo Java.", s.pos);
        String java = "$" + letra + "{" + nome + "}";
        if (tipo == Tipo.LOGICO) return new No("Boolean.TRUE.equals(" + java + ")", tipo, s.pos);
        if (tipo != Tipo.NUMERO || classe.endsWith("BigDecimal")) return new No(java, tipo, List.of(), true, null, false, s.pos);
        return new No("new BigDecimal(String.valueOf(" + java + "))", tipo, List.of(java + " != null"), false, null, !classe.matches(".*(Double|Float|Number)"), s.pos);
    }

    private static final String SIMBOLOS_BR = "new DecimalFormatSymbols(new Locale(\"pt\", \"BR\"))";

    private static String emTexto(No n) {
        if (n.tipo == Tipo.TEXTO) return n.ou("\"\"");
        String j = n.tipo == Tipo.LOGICO ? "(" + n.java + " ? \"Sim\" : \"Não\")"
            : n.tipo == Tipo.DATA ? "new SimpleDateFormat(\"dd/MM/yyyy\").format(" + n.java + ")"
            : "new DecimalFormat(\"" + (n.inteiro ? "0" : "#,##0.00") + "\", " + SIMBOLOS_BR + ").format(" + n.java + ")";
        return new No(j, Tipo.TEXTO, n.existe(), false, null, false, n.pos).ou("\"\"");
    }

    private static No comparar(No a, String op, No b, int pos) throws Erro {
        if (a.tipo != b.tipo) throw new Erro("Não dá para comparar " + a.tipo.nome + " com " + b.tipo.nome + "."
            + (a.tipo == Tipo.DATA || b.tipo == Tipo.DATA ? " Datas são escritas entre #, ex.: #31/12/2026#." : a.tipo == Tipo.NUMERO ? " Escreva o número sem aspas." : b.tipo == Tipo.NUMERO ? " O campo é texto: ponha o valor entre aspas." : ""), pos);
        if (op.equals("<>")) return new No("!" + comparar(a, "=", b, pos).java, Tipo.LOGICO, pos);
        List<String> c = new ArrayList<>(a.existe());
        for (String x : b.existe()) if (!c.contains(x)) c.add(x);
        String j;
        if (a.tipo == Tipo.LOGICO) {
            if (!op.equals("=")) throw new Erro("Condições só podem ser comparadas com = ou <>.", pos);
            j = "(" + a.java + " == " + b.java + ")";
        } else if (a.tipo == Tipo.TEXTO && op.equals("=")) {
            // "A".equals(campo) já responde falso quando o campo está vazio
            if (b.existe().isEmpty() && b.java.startsWith("\"")) { j = b.java + ".equals(" + a.java + ")"; c = new ArrayList<>(a.condicoes); }
            else j = a.java + ".equals(" + b.java + ")";
        } else if (a.tipo == Tipo.DATA && (a.diaSeguinte != null) != (b.diaSeguinte != null)) {
            // uma data sem hora vale o dia inteiro: "até 31/12" inclui 31/12 às 15h
            if (a.diaSeguinte != null) return comparar(b, switch (op) { case "<" -> ">"; case ">" -> "<"; case "<=" -> ">="; case ">=" -> "<="; default -> op; }, a, pos);
            String x = a.java + ".compareTo(";
            j = switch (op) {
                case "=" -> x + b.java + ") >= 0 && " + x + b.diaSeguinte + ") < 0";
                case ">" -> x + b.diaSeguinte + ") >= 0";
                case "<=" -> x + b.diaSeguinte + ") < 0";
                default -> x + b.java + ") " + op + " 0";
            };
        } else j = a.java + ".compareTo(" + b.java + ") " + (op.equals("=") ? "==" : op) + " 0";
        c.add(j);
        return new No("(" + String.join(" && ", c) + ")", Tipo.LOGICO, pos);
    }

    private static No texto2(No a, String metodo, No b, int pos) throws Erro {
        for (No n : List.of(a, b)) if (n.tipo != Tipo.TEXTO)
            throw new Erro("\"contém\", \"começa com\" e \"termina com\" valem para textos, e isto é " + n.tipo.nome + ". Use texto(…).", n.pos);
        List<String> c = new ArrayList<>(a.existe());
        for (String x : b.existe()) if (!c.contains(x)) c.add(x);
        c.add(a.java + "." + metodo + "(" + b.java + ")");
        return new No("(" + String.join(" && ", c) + ")", Tipo.LOGICO, pos);
    }

    private static No vazio(No a, int pos) {
        List<String> c = new ArrayList<>(a.existe());
        if (a.tipo == Tipo.TEXTO) c.add("!" + a.java + ".trim().isEmpty()");
        return new No(c.isEmpty() ? "false" : "!(" + String.join(" && ", c) + ")", Tipo.LOGICO, pos);
    }

    // ------------------------------------------------------------------ funções

    /** {grupo, como se escreve, texto inserido ("|" é o cursor), explicação}. */
    static final String[][] FUNCOES = {
        {"Texto", "maiusculas(texto)", "maiusculas(|)", "Tudo em maiúsculas."},
        {"Texto", "minusculas(texto)", "minusculas(|)", "Tudo em minúsculas."},
        {"Texto", "aparar(texto)", "aparar(|)", "Tira os espaços do início e do fim."},
        {"Texto", "tamanho(texto)", "tamanho(|)", "Quantidade de caracteres."},
        {"Texto", "esquerda(texto; n)", "esquerda(|; 10)", "Os n primeiros caracteres."},
        {"Texto", "direita(texto; n)", "direita(|; 4)", "Os n últimos caracteres."},
        {"Texto", "parte(texto; início; n)", "parte(|; 1; 5)", "n caracteres a partir da posição (a primeira é 1)."},
        {"Texto", "substituir(texto; antigo; novo)", "substituir(|; \".\"; \"\")", "Troca um trecho por outro em todo o texto."},
        {"Texto", "texto(valor; formato)", "texto(|; \"#,##0.00\")", "Número ou data como texto. O formato é opcional."},
        {"Texto", "digitos(texto)", "digitos(|)", "Só os números do texto, sem pontos nem traços."},
        {"Números", "numero(texto)", "numero(|)", "Transforma um texto como 1234,56 ou 1.234,56 em número. Texto que não é número fica vazio."},
        {"Números", "arredondar(número; casas)", "arredondar(|; 2)", "Arredonda para o número de casas."},
        {"Números", "absoluto(número)", "absoluto(|)", "O valor sem o sinal."},
        {"Números", "porcentagem(parte; total)", "porcentagem(|; )", "Quanto a parte representa do total, de 0 a 100."},
        {"Datas", "hoje()", "hoje()|", "A data de hoje."},
        {"Datas", "agora()", "agora()|", "A data e a hora de agora."},
        {"Datas", "dia(data)", "dia(|)", "O dia do mês."},
        {"Datas", "mes(data)", "mes(|)", "O mês, de 1 a 12."},
        {"Datas", "ano(data)", "ano(|)", "O ano."},
        {"Datas", "dias_entre(início; fim)", "dias_entre(|; hoje())", "Quantos dias vão de uma data à outra."},
        {"Datas", "somar_dias(data; n)", "somar_dias(|; 30)", "A data n dias depois (ou antes, com n negativo)."},
        {"Documentos", "cnpj(texto)", "cnpj(|)", "14 dígitos no formato 00.000.000/0000-00."},
        {"Documentos", "cpf(texto)", "cpf(|)", "11 dígitos no formato 000.000.000-00."},
        {"Documentos", "cep(texto)", "cep(|)", "8 dígitos no formato 00000-000."},
        {"Documentos", "telefone(texto)", "telefone(|)", "10 ou 11 dígitos, com o DDD, no formato (00) 0000-0000 ou (00) 00000-0000."},
        {"Documentos", "chave_nfe(texto)", "chave_nfe(|)", "Os 44 dígitos da chave de acesso, de quatro em quatro."},
    };

    private No funcao(Simbolo s, String f, List<No> a) throws Erro {
        switch (f) {
            case "maiusculas": case "maiuscula": args(s, a, 1, Tipo.TEXTO); return texto(s, a, x -> x[0] + ".toUpperCase()");
            case "minusculas": case "minuscula": args(s, a, 1, Tipo.TEXTO); return texto(s, a, x -> x[0] + ".toLowerCase()");
            case "aparar": args(s, a, 1, Tipo.TEXTO); return texto(s, a, x -> x[0] + ".trim()");
            case "digitos": args(s, a, 1, Tipo.TEXTO); return texto(s, a, x -> x[0] + ".replaceAll(\"\\\\D\", \"\")");
            case "tamanho": args(s, a, 1, Tipo.TEXTO); return numero(s, "new BigDecimal(" + a.get(0).ou("\"\"") + ".length())", List.of(), true);
            case "esquerda": args(s, a, 2, Tipo.TEXTO, Tipo.NUMERO); return texto(s, a.subList(0, 1), x -> x[0] + ".substring(0, Math.min(" + x[0] + ".length(), " + quantidade(a.get(1)) + "))");
            case "direita": args(s, a, 2, Tipo.TEXTO, Tipo.NUMERO); return texto(s, a.subList(0, 1), x -> x[0] + ".substring(Math.max(0, " + x[0] + ".length() - " + quantidade(a.get(1)) + "))");
            case "parte": {
                args(s, a, 3, Tipo.TEXTO, Tipo.NUMERO, Tipo.NUMERO);
                String ini = "Math.max(0, " + valor(a.get(1)) + ".intValue() - 1)";
                return texto(s, a.subList(0, 1), x -> x[0] + ".substring(Math.min(" + x[0] + ".length(), " + ini + "), Math.min(" + x[0] + ".length(), " + ini + " + " + quantidade(a.get(2)) + "))");
            }
            case "substituir": args(s, a, 3, Tipo.TEXTO, Tipo.TEXTO, Tipo.TEXTO);
                return texto(s, a.subList(0, 1), x -> x[0] + ".replace(" + a.get(1).ou("\"\"") + ", " + a.get(2).ou("\"\"") + ")");
            case "texto": {
                if (a.size() == 1) return new No(emTexto(a.get(0)), Tipo.TEXTO, s.pos);
                if (a.size() != 2) args(s, a, 2);
                No v = a.get(0), fmt = a.get(1);
                if (fmt.tipo != Tipo.TEXTO || !fmt.java.startsWith("\"")) throw new Erro("O formato vai entre aspas, ex.: texto({VALOR}; \"#,##0.00\").", fmt.pos);
                if (v.tipo != Tipo.NUMERO && v.tipo != Tipo.DATA) throw new Erro("O formato só vale para números e datas, e isto é " + v.tipo.nome + ".", v.pos);
                conferirFormato(v.tipo, simbolos.stream().filter(k -> k.pos == fmt.pos).findFirst().map(k -> k.v).orElse(""), fmt.pos);
                return new No(new No(v.tipo == Tipo.DATA ? "new SimpleDateFormat(" + fmt.java + ", new Locale(\"pt\", \"BR\")).format(" + v.java + ")"
                    : "new DecimalFormat(" + fmt.java + ", " + SIMBOLOS_BR + ").format(" + v.java + ")", Tipo.TEXTO, v.existe(), false, null, false, s.pos).ou("\"\""), Tipo.TEXTO, s.pos);
            }
            case "numero": {
                args(s, a, 1);
                No v = a.get(0);
                if (v.tipo == Tipo.NUMERO) return v;
                if (v.tipo != Tipo.TEXTO) throw new Erro("numero(…) transforma texto em número, e isto é " + v.tipo.nome + ".", v.pos);
                List<String> c = new ArrayList<>(v.existe());
                // 1234,56 ou 1234.56; com vírgula, os pontos são de milhar: 1.234,56
                if (!antiga) {
                    c.add(v.java + ".trim().matches(\"-?(\\\\d+([.,]\\\\d+)?|\\\\d{1,3}(\\\\.\\\\d{3})+,\\\\d+)\")");
                    return numero(s, "new BigDecimal(" + v.java + ".trim().replaceAll(\"\\\\.(?=.*,)\", \"\").replace(\",\", \".\"))", c, false);
                }
                c.add(v.java + ".trim().matches(\"-?\\\\d+([.,]\\\\d+)?\")");
                return numero(s, "new BigDecimal(" + v.java + ".trim().replace(\",\", \".\"))", c, false);
            }
            case "arredondar": {
                if (a.size() == 1) return numero(s, valor(a.get(0)) + ".setScale(0, RoundingMode.HALF_UP)", List.of(), true);
                args(s, a, 2, Tipo.NUMERO, Tipo.NUMERO);
                No v = a.get(0);
                return numero(s, v.java + ".setScale(" + valor(a.get(1)) + ".intValue(), RoundingMode.HALF_UP)", v.existe(), false);
            }
            case "absoluto": case "abs": args(s, a, 1, Tipo.NUMERO); return numero(s, a.get(0).java + ".abs()", a.get(0).existe(), a.get(0).inteiro);
            case "porcentagem": args(s, a, 2, Tipo.NUMERO, Tipo.NUMERO);
                return numero(s, valor(a.get(0)) + ".multiply(new BigDecimal(\"100\")).divide(" + valor(a.get(1)) + ", 10, RoundingMode.HALF_UP)", List.of(valor(a.get(1)) + ".signum() != 0"), false);
            case "hoje": {
                args(s, a, 0);
                String h = "java.sql.Date.valueOf(new SimpleDateFormat(\"yyyy-MM-dd\").format(new java.util.Date()))";
                return new No(h, Tipo.DATA, List.of(), false, "new java.util.Date(" + h + ".getTime() + 86400000L)", false, s.pos);
            }
            case "agora": args(s, a, 0); return new No("new java.util.Date()", Tipo.DATA, s.pos);
            case "dia": args(s, a, 1, Tipo.DATA); return numero(s, "new BigDecimal(new SimpleDateFormat(\"d\").format(" + a.get(0).java + "))", a.get(0).existe(), true);
            case "mes": args(s, a, 1, Tipo.DATA); return numero(s, "new BigDecimal(new SimpleDateFormat(\"M\").format(" + a.get(0).java + "))", a.get(0).existe(), true);
            case "ano": args(s, a, 1, Tipo.DATA); return numero(s, "new BigDecimal(new SimpleDateFormat(\"yyyy\").format(" + a.get(0).java + "))", a.get(0).existe(), true);
            case "dias_entre": {
                args(s, a, 2, Tipo.DATA, Tipo.DATA);
                List<String> c = new ArrayList<>(a.get(0).existe());
                for (String x : a.get(1).existe()) if (!c.contains(x)) c.add(x);
                // conta dias do calendário: as horas não entram
                return numero(s, "new BigDecimal(Math.round((" + meiaNoite(a.get(1)) + ".getTime() - " + meiaNoite(a.get(0)) + ".getTime()) / 86400000.0))", c, true);
            }
            case "somar_dias": args(s, a, 2, Tipo.DATA, Tipo.NUMERO);
                // dias do calendário, e não 24 horas: na virada do horário de verão, sairia o dia anterior
                if (!antiga) return new No("java.sql.Timestamp.valueOf(new java.sql.Timestamp(" + a.get(0).java + ".getTime()).toLocalDateTime().plusDays(" + valor(a.get(1)) + ".longValue()))", Tipo.DATA, a.get(0).existe(), false, null, false, s.pos);
                return new No("new java.util.Date(" + a.get(0).java + ".getTime() + " + valor(a.get(1)) + ".longValue() * 86400000L)", Tipo.DATA, a.get(0).existe(), false, null, false, s.pos);
            case "cnpj": args(s, a, 1, Tipo.TEXTO); return mascara(s, a, "(\\\\d{2})(\\\\d{3})(\\\\d{3})(\\\\d{4})(\\\\d{2})", "$1.$2.$3/$4-$5");
            case "cpf": args(s, a, 1, Tipo.TEXTO); return mascara(s, a, "(\\\\d{3})(\\\\d{3})(\\\\d{3})(\\\\d{2})", "$1.$2.$3-$4");
            case "cep": args(s, a, 1, Tipo.TEXTO); return mascara(s, a, "(\\\\d{5})(\\\\d{3})", "$1-$2");
            case "telefone": args(s, a, 1, Tipo.TEXTO); return mascara(s, a, "(\\\\d{2})(\\\\d{4,5})(\\\\d{4})", "($1) $2-$3");
            // só os espaços do meio: um grupo de quatro que ainda tenha dígitos depois
            case "chave_nfe": args(s, a, 1, Tipo.TEXTO); return texto(s, a, x -> x[0] + ".replaceAll(\"\\\\D\", \"\").replaceAll(\"(\\\\d{4})(?=\\\\d)\", \"$1 \")");
            case "soma": case "somar": case "media": case "contar": case "total":
                throw new Erro("Somas, médias e contagens das linhas são criadas como Total (botão Nova fórmula). Depois, use o total aqui com {@NOME}.", s.pos);
            default:
        }
        throw new Erro("Não conheço a função " + s.v + "(…). Veja a lista ao lado.", s.pos);
    }

    private static String meiaNoite(No d) {
        return d.diaSeguinte != null ? d.java : "java.sql.Date.valueOf(new SimpleDateFormat(\"yyyy-MM-dd\").format(" + d.java + "))";
    }

    private static String quantidade(No n) { return "Math.max(0, " + valor(n) + ".intValue())"; }

    private static No numero(Simbolo s, String java, List<String> condicoes, boolean inteiro) {
        return new No(java, Tipo.NUMERO, condicoes, false, null, inteiro, s.pos);
    }

    private static No texto(Simbolo s, List<No> a, java.util.function.Function<String[], String> java) {
        return new No(java.apply(new String[]{a.get(0).java}), Tipo.TEXTO, a.get(0).existe(), false, null, false, s.pos);
    }

    private static No mascara(Simbolo s, List<No> a, String de, String para) {
        return texto(s, a, x -> x[0] + ".replaceAll(\"\\\\D\", \"\").replaceAll(\"^" + de + "$\", \"" + para + "\")");
    }

    private static void conferirFormato(Tipo tipo, String f, int pos) throws Erro {
        try { if (tipo == Tipo.DATA) new java.text.SimpleDateFormat(f); else new java.text.DecimalFormat(f); }
        catch (IllegalArgumentException e) {
            throw new Erro("O formato \"" + f + "\" não vale para " + (tipo == Tipo.DATA ? "datas. Ex.: \"dd/MM/yyyy\"." : "números. Ex.: \"#,##0.00\" (vírgula no milhar e ponto no decimal; na impressão sai 1.234,56)."), pos);
        }
    }

    private static void args(Simbolo s, List<No> a, int n, Tipo... tipos) throws Erro {
        if (a.size() != n) throw new Erro(s.v + "(…) precisa de " + n + (n == 1 ? " valor" : " valores") + " e recebeu " + a.size() + ". Separe com ponto e vírgula.", s.pos);
        for (int i = 0; i < tipos.length; i++) if (a.get(i).tipo != tipos[i])
            throw new Erro("Em " + s.v + "(…), o " + (i + 1) + "º valor precisa ser " + tipos[i].nome + ", e é " + a.get(i).tipo.nome + ".", a.get(i).pos);
    }
}
