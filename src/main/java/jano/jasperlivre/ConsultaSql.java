package jano.jasperlivre;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * O SELECT do relatório em partes: colunas, tabelas com as junções, condições, agrupamento e ordem. Cada mudança
 * mexe só no trecho dela: o resto da consulta, com os comentários e a formatação de quem escreveu, fica igual.
 *
 * Não valida o SQL nem conhece o banco. O que não dá para editar com segurança (UNION, procedimento, consulta montada
 * por parâmetro) é reconhecido, e {@link #motivo} diz o porquê.
 */
public final class ConsultaSql {

    /** nome: como a coluna sai (o apelido ou o nome dela); expressao: o que vem antes do AS; tabelas: os apelidos das tabelas que ela usa. */
    public record Coluna(String nome, String expressao, Set<String> tabelas, boolean semTabela, int ini, int fim) { }

    /** juncao: "" (a primeira ou separada por vírgula), "JOIN", "LEFT JOIN"…; ligacao: o texto do ON; usa: as outras tabelas citadas nele. */
    public record Tabela(String nome, String apelido, String juncao, String ligacao, Set<String> usa, boolean virgula, boolean subconsulta, int ini, int fim) {
        /** Como as colunas dela são escritas: apelido.coluna. */
        public String chave() { return apelido.isEmpty() ? nome.substring(nome.lastIndexOf('.') + 1).replaceAll("[\"`\\[\\]]", "") : apelido; }
    }

    /** Uma condição do WHERE (separadas por AND), ou um item do GROUP BY ou do ORDER BY. */
    public record Parte(String texto, Set<String> tabelas, int ini, int fim) { }

    enum T { PALAVRA, TEXTO, NUMERO, PARAMETRO, SIMBOLO }
    record Token(T t, String v, int ini, int fim, int nivel) {
        boolean eh(String p) { return t == T.PALAVRA && v.equalsIgnoreCase(p); }
        boolean simbolo(String s) { return t == T.SIMBOLO && v.equals(s); }
    }

    /** O que uma mudança não consegue fazer, em português. */
    public static final class NaoDa extends Exception { NaoDa(String m) { super(m); } }

    public final String sql;
    public final List<Coluna> colunas = new ArrayList<>();
    public final List<Tabela> tabelas = new ArrayList<>();
    public final List<Parte> condicoes = new ArrayList<>(), agrupamento = new ArrayList<>(), ordem = new ArrayList<>();
    /** Por que não dá para editar por partes, ou null. */
    public final String motivo;
    private final List<Token> tokens;
    private int fimFrom = -1, iniWhere = -1, fimWhere = -1, iniGrupo = -1, fimGrupo = -1, iniOrdem = -1, fimOrdem = -1, nivel;
    private boolean temOu;

    public ConsultaSql(String sql) {
        this.sql = sql == null ? "" : sql;
        String m = null;
        List<Token> l = List.of();
        try { l = separar(this.sql); } catch (NaoDa e) { m = e.getMessage(); }
        tokens = l;
        motivo = m != null ? m : analisar();
        if (motivo != null) { colunas.clear(); tabelas.clear(); condicoes.clear(); agrupamento.clear(); ordem.clear(); }
    }

    public boolean editavel() { return motivo == null; }

    // ------------------------------------------------------------------ leitura

    private static List<Token> separar(String s) throws NaoDa {
        List<Token> l = new ArrayList<>();
        int i = 0, n = s.length(), nivel = 0;
        while (i < n) {
            char c = s.charAt(i);
            int ini = i;
            if (Character.isWhitespace(c)) { i++; continue; }
            if (s.startsWith("--", i)) { while (i < n && s.charAt(i) != '\n') i++; continue; }
            if (s.startsWith("/*", i)) { int f = s.indexOf("*/", i + 2); if (f < 0) throw new NaoDa("Há um comentário /* sem o */ do fim."); i = f + 2; continue; }
            if (c == '$' && i + 2 < n && "PXFV".indexOf(s.charAt(i + 1)) >= 0 && (s.charAt(i + 2) == '{' || s.startsWith("!{", i + 2))) {
                int f = s.indexOf('}', i);
                if (f < 0) throw new NaoDa("Há um parâmetro $P{ sem a chave } do fim.");
                l.add(new Token(T.PARAMETRO, s.substring(i, f + 1), i, f + 1, nivel));
                i = f + 1;
                continue;
            }
            if (c == '\'') {
                i++;
                while (true) {
                    if (i >= n) throw new NaoDa("Há um texto entre aspas simples que não foi fechado.");
                    if (s.charAt(i) != '\'') { i++; continue; }
                    if (i + 1 < n && s.charAt(i + 1) == '\'') { i += 2; continue; }
                    i++; break;
                }
                l.add(new Token(T.TEXTO, s.substring(ini, i), ini, i, nivel));
                continue;
            }
            if ((c == 'q' || c == 'Q') && i + 2 < n && s.charAt(i + 1) == '\'' && !Character.isWhitespace(s.charAt(i + 2))) {   // Oracle: q'[it's]'
                char a = s.charAt(i + 2), z = a == '[' ? ']' : a == '(' ? ')' : a == '{' ? '}' : a == '<' ? '>' : a;
                int f = s.indexOf(z + "'", i + 3);
                if (f < 0) throw new NaoDa("Há um texto q'" + a + " que não foi fechado.");
                i = f + 2;
                l.add(new Token(T.TEXTO, s.substring(ini, i), ini, i, nivel));
                continue;
            }
            if (c == '"' || c == '`' || c == '[') {
                int f = s.indexOf(c == '[' ? ']' : c, i + 1);
                if (f < 0) throw new NaoDa("Há um nome entre " + c + " que não foi fechado.");
                l.add(new Token(T.PALAVRA, s.substring(i, f + 1), i, f + 1, nivel));
                i = f + 1;
                continue;
            }
            if (s.startsWith("::", i)) { i += 2; l.add(new Token(T.SIMBOLO, "::", ini, i, nivel)); continue; }   // PostgreSQL: a::text
            if (Character.isLetter(c) || c == '_' || c == '#' || c == '@' || c == ':' && i + 1 < n && Character.isLetter(s.charAt(i + 1))) {
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || "_$#".indexOf(s.charAt(i)) >= 0)) i++;
                l.add(new Token(T.PALAVRA, s.substring(ini, i), ini, i, nivel));
                continue;
            }
            if (Character.isDigit(c)) {
                while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                l.add(new Token(T.NUMERO, s.substring(ini, i), ini, i, nivel));
                continue;
            }
            if (c == ')') { if (--nivel < 0) throw new NaoDa("Há um ) sem o ( correspondente."); }
            i++;
            l.add(new Token(T.SIMBOLO, String.valueOf(c), ini, i, nivel));
            if (c == '(') nivel++;
        }
        if (nivel > 0) throw new NaoDa("Falta fechar " + nivel + " parêntese(s).");
        return l;
    }

    private static final Set<String> FIM_DE_CLAUSULA = Set.of("WHERE", "GROUP", "HAVING", "ORDER", "LIMIT", "OFFSET", "FETCH", "FOR", "CONNECT", "START", "WINDOW", "QUALIFY", "OPTION");
    private static final Set<String> JUNCAO = Set.of("JOIN", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "NATURAL", "STRAIGHT_JOIN");

    private String analisar() {
        if (tokens.isEmpty()) return "A consulta está vazia.";
        Token primeiro = tokens.get(0);
        if (!primeiro.eh("SELECT") && !primeiro.eh("WITH"))
            return primeiro.t == T.PARAMETRO ? "A consulta inteira vem de um parâmetro: só dá para mudar no sistema que a monta." : "Não é um SELECT.";
        int i = 0;
        while (i < tokens.size() && !(tokens.get(i).nivel == 0 && tokens.get(i).eh("SELECT"))) i++;
        if (i == tokens.size()) return "Não achei o SELECT principal.";
        int fim = tokens.size();
        for (int k = i; k < tokens.size(); k++) {
            Token t = tokens.get(k);
            if (t.nivel != 0) continue;
            if (t.eh("UNION") || t.eh("INTERSECT") || t.eh("EXCEPT") || t.eh("MINUS"))
                return "A consulta junta vários SELECT com " + t.v.toUpperCase(Locale.ROOT) + ": uma coluna nova precisaria entrar em todos. Edite no SQL.";
            if (t.simbolo(";")) { if (k < tokens.size() - 1) return "Há mais de um comando na consulta."; fim = k; }
        }
        int k = i + 1;
        if (k < fim && (tokens.get(k).eh("DISTINCT") || tokens.get(k).eh("ALL"))) k++;
        if (k < fim && tokens.get(k).eh("TOP")) { k++; if (k < fim && tokens.get(k).simbolo("(")) while (k < fim && !tokens.get(k).simbolo(")")) k++; k++; }
        int from = procurar(k, fim, "FROM");
        if (from < 0) return "O SELECT não tem FROM.";
        for (int[] f : dividir(k, from, ",")) colunas.add(coluna(f[0], f[1]));
        if (colunas.isEmpty()) return "O SELECT não tem colunas.";

        int f = from + 1;
        while (f < fim && !clausula(f)) f++;
        String erro = tabelas(from + 1, f);
        if (erro != null) return erro;
        fimFrom = tokens.get(f - 1).fim;

        int w = procurar(f, fim, "WHERE");
        if (w >= 0) {
            int g = w + 1;
            while (g < fim && !clausula(g)) g++;
            iniWhere = tokens.get(w).ini;
            fimWhere = tokens.get(g - 1).fim;
            condicoes(w + 1, g);
        }
        int[] r = itens(f, fim, "GROUP", agrupamento);
        if (r != null) { iniGrupo = r[0]; fimGrupo = r[1]; }
        r = itens(f, fim, "ORDER", ordem);
        if (r != null) { iniOrdem = r[0]; fimOrdem = r[1]; }
        return null;
    }

    private boolean clausula(int k) {
        Token t = tokens.get(k);
        return t.nivel == 0 && t.t == T.PALAVRA && FIM_DE_CLAUSULA.contains(t.v.toUpperCase(Locale.ROOT)) && !(k > 0 && tokens.get(k - 1).simbolo("."));
    }

    private static final Set<String> DICAS = Set.of("NOLOCK", "READPAST", "READUNCOMMITTED", "READCOMMITTED", "ROWLOCK", "UPDLOCK", "HOLDLOCK", "NOWAIT", "INDEX", "TABLOCK", "PAGLOCK", "NOEXPAND", "FORCESEEK");

    /** (NOLOCK) sem o WITH, do SQL Server: o parêntese é uma dica, e não os argumentos de uma função. */
    private boolean dica(int k) { return k + 1 < tokens.size() && tokens.get(k).simbolo("(") && DICAS.contains(tokens.get(k + 1).v.toUpperCase(Locale.ROOT)); }

    private int procurar(int de, int ate, String palavra) {
        for (int k = de; k < ate; k++) if (tokens.get(k).nivel == 0 && tokens.get(k).eh(palavra) && !tokens.get(Math.max(0, k - 1)).simbolo(".")) return k;
        return -1;
    }

    /** Divide os tokens [de, ate) pelo separador, fora de parênteses. */
    private List<int[]> dividir(int de, int ate, String sep) {
        List<int[]> l = new ArrayList<>();
        int ini = de;
        for (int k = de; k < ate; k++) if (tokens.get(k).nivel == 0 && tokens.get(k).simbolo(sep)) { if (k > ini) l.add(new int[]{ini, k}); ini = k + 1; }
        if (ate > ini) l.add(new int[]{ini, ate});
        return l;
    }

    private int[] itens(int de, int ate, String palavra, List<Parte> destino) {
        int g = procurar(de, ate, palavra);
        if (g < 0 || g + 1 >= ate || !tokens.get(g + 1).eh("BY")) return null;
        int f = g + 2;
        while (f < ate && !clausula(f)) f++;
        for (int[] p : dividir(g + 2, f, ",")) destino.add(parte(p[0], p[1]));
        return new int[]{tokens.get(g).ini, tokens.get(f - 1).fim};
    }

    private Parte parte(int de, int ate) {
        int a = tokens.get(de).ini, b = tokens.get(ate - 1).fim;
        return new Parte(sql.substring(a, b), donos(de, ate), a, b);
    }

    /** As tabelas citadas como apelido.coluna (em maiúsculas), também dentro de $X{IN, a.coluna, P}. */
    private Set<String> donos(int de, int ate) {
        Set<String> s = new LinkedHashSet<>();
        for (int k = de; k < ate; k++) {
            Token t = tokens.get(k);
            if (t.t == T.PARAMETRO) {
                Matcher m = Pattern.compile("\\$X\\{[^,]*,\\s*([\\w\"]+)\\.").matcher(t.v);
                if (m.find()) s.add(limpo(m.group(1)));
            }
            // em esquema.tabela.coluna, quem manda é a tabela
            if (t.t == T.PALAVRA && k + 2 < ate && tokens.get(k + 1).simbolo(".") && !(k + 4 < ate && tokens.get(k + 3).simbolo(".") && !tokens.get(k + 4).simbolo("*"))) s.add(limpo(t.v));
        }
        return s;
    }

    private static String limpo(String nome) { return nome.replaceAll("[\"`\\[\\]]", "").toUpperCase(Locale.ROOT); }

    private Coluna coluna(int de, int ate) {
        int a = tokens.get(de).ini, b = tokens.get(ate - 1).fim, fimExpr = ate;
        Token u = tokens.get(ate - 1);
        String nome = "";
        if (ate - de >= 2 && u.t == T.PALAVRA && u.nivel == 0) {
            Token p = tokens.get(ate - 2);
            if (p.eh("AS")) { nome = u.v; fimExpr = ate - 2; }
            else if (!p.simbolo(".") && !(p.t == T.SIMBOLO && !p.v.equals(")")) && !u.eh("END") && !u.eh("NULL")) { nome = u.v; fimExpr = ate - 1; }
            else if (p.simbolo(".")) nome = u.v;
        } else if (ate - de == 1 && u.t == T.PALAVRA) nome = u.v;
        // PostgreSQL: a.nome::text continua se chamando nome
        if (nome.isEmpty()) for (int k = de + 1; k + 1 < ate; k++)
            if (tokens.get(k).nivel == 0 && tokens.get(k).simbolo("::") && tokens.get(k - 1).t == T.PALAVRA && (k - 1 == de || k - 3 == de && tokens.get(k - 2).simbolo("."))) { nome = tokens.get(k - 1).v; break; }
        nome = nome.replaceAll("[\"`\\[\\]]", "");
        if (u.simbolo("*")) nome = "*";
        Set<String> d = donos(de, fimExpr);
        // nome de coluna sem dizer a tabela: não dá para saber de qual ela vem quando há mais de uma
        boolean solta = d.isEmpty() && fimExpr - de == 1 && tokens.get(de).t == T.PALAVRA;
        return new Coluna(nome, sql.substring(a, tokens.get(fimExpr - 1).fim), d, solta, a, b);
    }

    private String tabelas(int de, int ate) {
        int k = de;
        boolean virgula = false;
        while (k < ate) {
            int ini = tokens.get(k).ini;
            StringBuilder j = new StringBuilder();
            while (k < ate && tokens.get(k).nivel == 0 && (JUNCAO.contains(tokens.get(k).v.toUpperCase(Locale.ROOT)) || tokens.get(k).eh("OUTER"))) { if (j.length() > 0) j.append(' '); j.append(tokens.get(k++).v.toUpperCase(Locale.ROOT)); }
            if (k >= ate) return "Falta a tabela depois do JOIN.";
            if (tokens.get(k).eh("LATERAL")) k++;
            int iniNome = tokens.get(k).ini, fimNome;
            boolean sub = tokens.get(k).simbolo("(");
            if (sub) { k++; while (k < ate && tokens.get(k).nivel > 0) k++; k++; fimNome = tokens.get(k - 1).fim; }
            else {
                if (tokens.get(k).t != T.PALAVRA) return tokens.get(k).t == T.PARAMETRO ? "A tabela vem de um parâmetro (" + tokens.get(k).v + ")." : "Não entendi o FROM perto de \"" + tokens.get(k).v + "\".";
                k++;
                while (k + 1 < ate && tokens.get(k).simbolo(".")) k += 2;
                if (k < ate && tokens.get(k).v.startsWith("@") && tokens.get(k).ini == tokens.get(k - 1).fim) {   // Oracle: tabela@link
                    k++;
                    while (k + 1 < ate && tokens.get(k).simbolo(".")) k += 2;
                }
                fimNome = tokens.get(k - 1).fim;
                if (k < ate && tokens.get(k).simbolo("(") && !dica(k)) { k++; while (k < ate && tokens.get(k).nivel > 0) k++; k++; fimNome = tokens.get(k - 1).fim; }
            }
            String apelido = "";
            if (k < ate && tokens.get(k).eh("AS")) k++;
            if (k < ate && tokens.get(k).t == T.PALAVRA && !tokens.get(k).eh("ON") && !tokens.get(k).eh("USING") && !tokens.get(k).eh("OUTER") && !(tokens.get(k).eh("WITH") && k + 1 < ate && tokens.get(k + 1).simbolo("(")) && !JUNCAO.contains(tokens.get(k).v.toUpperCase(Locale.ROOT)))
                apelido = tokens.get(k++).v.replaceAll("[\"`\\[\\]]", "");
            // SQL Server: WITH (NOLOCK) ou (NOLOCK) depois da tabela
            boolean com = k + 1 < ate && tokens.get(k).eh("WITH") && tokens.get(k + 1).simbolo("(");
            if (com) k++;
            if (com || k < ate && dica(k)) { k++; while (k < ate && tokens.get(k).nivel > 0) k++; k++; }
            int on = k;
            while (k < ate && !(tokens.get(k).nivel == 0 && (tokens.get(k).simbolo(",") || tokens.get(k).t == T.PALAVRA && JUNCAO.contains(tokens.get(k).v.toUpperCase(Locale.ROOT))
                && !(k + 1 < ate && tokens.get(k + 1).simbolo("("))))) k++;
            String ligacao = "";
            if (k > on) {
                if (!tokens.get(on).eh("ON") && !tokens.get(on).eh("USING")) return "Não entendi o FROM perto de \"" + tokens.get(on).v + "\".";
                if (on + 1 < k) ligacao = tokens.get(on).eh("USING") ? sql.substring(tokens.get(on).ini, tokens.get(k - 1).fim) : sql.substring(tokens.get(on + 1).ini, tokens.get(k - 1).fim);
            }
            Tabela t = new Tabela(sql.substring(iniNome, fimNome), apelido, j.toString(), ligacao, donos(on, k), virgula, sub, ini, tokens.get(k - 1).fim);
            t.usa.remove(t.chave().toUpperCase(Locale.ROOT));
            tabelas.add(t);
            virgula = k < ate && tokens.get(k).simbolo(",");
            if (virgula) k++;
        }
        return tabelas.isEmpty() ? "O FROM está vazio." : null;
    }

    private void condicoes(int de, int ate) {
        for (int k = de; k < ate; k++) if (tokens.get(k).nivel == 0 && tokens.get(k).eh("OR")) temOu = true;
        if (temOu) { condicoes.add(parte(de, ate)); return; }   // com OR solto, separar pelos AND mudaria o sentido
        int ini = de, casos = 0;
        boolean entre = false;
        for (int k = de; k < ate; k++) {
            Token t = tokens.get(k);
            if (t.nivel != 0) continue;
            if (t.eh("CASE")) casos++;
            if (t.eh("END")) casos--;
            if (t.eh("BETWEEN")) entre = true;
            if (t.eh("AND") && casos == 0) {
                if (entre) { entre = false; continue; }   // BETWEEN 1 AND 2
                if (k > ini) condicoes.add(parte(ini, k));
                ini = k + 1;
            }
        }
        if (ate > ini) condicoes.add(parte(ini, ate));
    }

    // ------------------------------------------------------------------ consultas sobre a consulta

    public Tabela tabela(String chave) {
        for (Tabela t : tabelas) if (t.chave().equalsIgnoreCase(chave)) return t;
        return null;
    }

    /** As tabelas de uma coluna; sem dizer a tabela, só há certeza quando existe uma só. */
    public Set<String> tabelasDe(Coluna c) {
        return c.semTabela && tabelas.size() == 1 ? Set.of(tabelas.get(0).chave().toUpperCase(Locale.ROOT)) : c.tabelas;
    }

    /** Colunas em que não dá para saber a tabela (nome solto com mais de uma tabela, ou o *). */
    public List<Coluna> colunasIncertas() {
        List<Coluna> l = new ArrayList<>();
        for (Coluna c : colunas) if (c.nome.equals("*") || c.semTabela && tabelas.size() > 1) l.add(c);
        return l;
    }

    public Coluna coluna(String nome) {
        for (Coluna c : colunas) if (c.nome.equalsIgnoreCase(nome)) return c;
        return null;
    }

    /** Os parâmetros citados na consulta. */
    public static Set<String> parametros(String texto) {
        Set<String> s = new LinkedHashSet<>();
        Matcher m = Pattern.compile("\\$P!?\\{([^}]*)}").matcher(texto);
        while (m.find()) s.add(m.group(1));
        m = Pattern.compile("\\$X\\{([^}]*)}").matcher(texto);
        while (m.find()) { String[] p = m.group(1).split(","); for (int i = 2; i < p.length; i++) s.add(p[i].trim()); }
        return s;
    }

    /** A tabela e as que se ligam por ela, direta ou indiretamente (precisam sair juntas). */
    public List<Tabela> dependentes(Tabela t) {
        List<Tabela> l = new ArrayList<>(List.of(t));
        for (boolean mudou = true; mudou; ) {
            mudou = false;
            for (Tabela o : tabelas) if (!l.contains(o) && l.stream().anyMatch(x -> o.usa.contains(x.chave().toUpperCase(Locale.ROOT)))) { l.add(o); mudou = true; }
        }
        return l;
    }

    // ------------------------------------------------------------------ mudanças (cada uma devolve o SQL novo)

    private String trocar(int de, int ate, String por) { return sql.substring(0, de) + por + sql.substring(ate); }

    String quebra(int pos) {
        int l = sql.lastIndexOf('\n', pos - 1);
        if (l < 0) return " ";
        int f = l + 1;
        while (f < sql.length() && (sql.charAt(f) == ' ' || sql.charAt(f) == '\t')) f++;
        return "\n" + sql.substring(l + 1, f);
    }

    private void exigir() throws NaoDa { if (motivo != null) throw new NaoDa(motivo); }

    public static final Pattern NOME_TABELA = Pattern.compile("[\\w$#\"`\\[\\]]+(\\.[\\w$#\"`\\[\\]]+){0,3}", Pattern.UNICODE_CHARACTER_CLASS);

    /** Acrescenta uma tabela. juncao: "JOIN" ou "LEFT JOIN"; ligacao: a condição do ON. */
    public String adicionarTabela(String nome, String apelido, String juncao, String ligacao) throws NaoDa {
        exigir();
        if (!NOME_TABELA.matcher(nome).matches()) throw new NaoDa("O nome da tabela só pode ter letras, números, _ e pontos.");
        if (!apelido.isEmpty() && !apelido.matches("[A-Za-z_]\\w*")) throw new NaoDa("O apelido só pode ter letras, números e _.");
        String chave = apelido.isEmpty() ? nome.substring(nome.lastIndexOf('.') + 1) : apelido;
        if (tabela(chave) != null) throw new NaoDa("Já existe uma tabela com o apelido " + chave + ". Escolha outro.");
        if (ligacao.isBlank()) throw new NaoDa("Diga como a tabela se liga às outras, ex.: " + chave + ".id = " + tabelas.get(0).chave() + ".id_" + chave + ". Sem isso, cada linha se repete para todas as linhas dela.");
        conferirTrecho(ligacao, "a ligação");
        String t = nome + (apelido.isEmpty() ? "" : " " + apelido);
        // o FROM antigo, com vírgulas: um JOIN no fim só enxerga a última tabela em alguns bancos
        if (juncao.equals("JOIN") && tabelas.stream().anyMatch(Tabela::virgula)) return new ConsultaSql(trocar(fimFrom, fimFrom, ", " + t)).adicionarCondicao(ligacao.trim());
        String q = tabelas.size() > 1 && !tabelas.get(tabelas.size() - 1).virgula ? quebra(tabelas.get(tabelas.size() - 1).ini) : sql.contains("\n") ? quebra(fimFrom) : " ";
        return conferido(trocar(fimFrom, fimFrom, q + juncao + " " + t + " ON " + ligacao.trim()));
    }

    public String adicionarColuna(String expressao, String nome) throws NaoDa {
        exigir();
        conferirTrecho(expressao, "a coluna");
        if (!nome.matches("[A-Za-z_]\\w*")) throw new NaoDa("O nome da coluna só pode ter letras, números e _, começando por letra.");
        if (coluna(nome) != null) throw new NaoDa("Já existe uma coluna com o nome " + nome + ".");
        String e = expressao.trim();
        boolean mesmoNome = e.replaceAll(".*\\.", "").equalsIgnoreCase(nome);
        Coluna u = colunas.get(colunas.size() - 1);
        boolean emLinhas = colunas.size() > 1 && sql.substring(colunas.get(colunas.size() - 2).fim, u.ini).contains("\n");
        String s = trocar(u.fim, u.fim, "," + (emLinhas ? quebra(u.ini) : " ") + e + (mesmoNome ? "" : " AS " + nome));
        ConsultaSql c = new ConsultaSql(s);
        // com GROUP BY, uma coluna comum também precisa estar nele
        if (iniGrupo >= 0 && !e.matches("(?is).*\\b(sum|count|avg|min|max|listagg|string_agg|group_concat)\\s*\\(.*")) s = c.trocar(c.fimGrupo, c.fimGrupo, ", " + e);
        return conferido(s);
    }

    public String removerColuna(Coluna c) throws NaoDa {
        exigir();
        if (colunas.size() == 1) throw new NaoDa("É a única coluna da consulta: acrescente outra antes de tirar esta.");
        int i = colunas.indexOf(c);
        // até a coluna seguinte: o comentário ao lado da anterior continua com ela
        String s = i < colunas.size() - 1 ? trocar(c.ini, colunas.get(i + 1).ini, "") : trocar(colunas.get(i - 1).fim, c.fim, "");
        ConsultaSql n = new ConsultaSql(s);
        // GROUP BY 1: a posição muda, e a da coluna que saiu vira a expressão dela, para o agrupamento ser o mesmo
        if (n.agrupamento.stream().anyMatch(p -> p.texto.trim().matches("\\d+"))) {
            List<String> g = new ArrayList<>();
            for (Parte p : n.agrupamento) {
                String t = p.texto.trim();
                int k = t.matches("\\d+") ? Integer.parseInt(t) : 0;
                g.add(k == i + 1 ? c.expressao : k > i + 1 ? String.valueOf(k - 1) : t);
            }
            s = n.trocar(n.agrupamento.get(0).ini, n.fimGrupo, String.join(", ", g));
            n = new ConsultaSql(s);
        }
        // o ORDER BY pode citar a coluna pelo nome dela ou pela posição (ORDER BY 2)
        List<String> itens = new ArrayList<>();
        boolean mudou = false;
        for (Parte p : n.ordem) {
            String t = p.texto.trim(), base = t.replaceAll("(?is)\\s+(asc|desc)\\b.*$|\\s+nulls\\s+\\w+$", "");
            if (base.matches("\\d+")) {
                int k = Integer.parseInt(base);
                if (k == i + 1) { mudou = true; continue; }
                if (k > i + 1) { t = (k - 1) + t.substring(base.length()); mudou = true; }
            } else if (base.replaceAll("[\"`\\[\\]]", "").equalsIgnoreCase(c.nome) && !c.expressao.equalsIgnoreCase(base)) { mudou = true; continue; }
            itens.add(t);
        }
        if (mudou) s = n.comOrdem(itens);
        return conferido(s);
    }

    private String comOrdem(List<String> itens) {
        return itens.isEmpty() ? semEspacoAntes(iniOrdem, fimOrdem) : trocar(ordem.get(0).ini, fimOrdem, String.join(", ", itens));
    }

    /** Tira o trecho e o espaço que o separava do anterior. */
    private String semEspacoAntes(int ini, int fim) {
        int i = ini;
        while (i > 0 && Character.isWhitespace(sql.charAt(i - 1))) i--;
        // se antes há um comentário de linha, a quebra que o encerra fica
        String antes = sql.substring(sql.lastIndexOf('\n', Math.max(0, i - 1)) + 1, i);
        if (antes.contains("--")) i = Math.min(ini, i + 1);
        return sql.substring(0, i) + sql.substring(fim);
    }

    public String adicionarCondicao(String condicao) throws NaoDa {
        exigir();
        conferirTrecho(condicao, "a condição");
        String c = condicao.trim();
        if (new ConsultaSql("SELECT 1 a FROM t WHERE " + c).temOu) c = "(" + c + ")";
        if (iniWhere < 0) return conferido(trocar(fimFrom, fimFrom, (sql.contains("\n") ? quebra(fimFrom) : " ") + "WHERE " + c));
        String s = temOu ? trocar(condicoes.get(0).ini, condicoes.get(0).fim, "(" + condicoes.get(0).texto + ")") : sql;
        int fim = temOu ? fimWhere + 2 : fimWhere;
        // a linha da última condição (ela pode ocupar várias); se é a do WHERE, o AND fica alinhado pelo fim com ele
        String linha = quebra(condicoes.get(condicoes.size() - 1).ini), q = sql.contains("\n") ? linha + (condicoes.size() == 1 && linha.equals(quebra(iniWhere)) ? "  " : "") : " ";
        return conferido(s.substring(0, fim) + q + "AND " + c + s.substring(fim));
    }

    public String removerCondicao(Parte p) throws NaoDa {
        exigir();
        int i = condicoes.indexOf(p);
        if (condicoes.size() == 1) return conferido(semEspacoAntes(iniWhere, fimWhere));
        return conferido(i < condicoes.size() - 1 ? trocar(p.ini, condicoes.get(i + 1).ini, "") : trocar(condicoes.get(i - 1).fim, p.fim, ""));
    }

    /** A consulta sem o WHERE: vêm todas as linhas. */
    String semWhere() throws NaoDa { exigir(); return conferido(semEspacoAntes(iniWhere, fimWhere)); }

    /** O que está depois do WHERE, para {@link CondicoesSql}. */
    List<Token> tokensDoWhere() { return motivo != null || iniWhere < 0 ? List.of() : tokens.stream().filter(t -> t.ini > iniWhere && t.fim <= fimWhere).toList(); }

    /** Por que a tabela não pode sair, ou null. */
    public String impedimento(Tabela t) {
        List<Tabela> saem = dependentes(t);
        if (saem.size() == tabelas.size()) return tabelas.size() == 1 ? "É a única tabela da consulta."
            : "Todas as outras tabelas se ligam por " + t.chave() + ": sem ela não sobra nenhuma. Para trocar a tabela principal, edite o SQL.";
        long ficam = colunas.stream().filter(c -> saem.stream().noneMatch(x -> tabelasDe(c).contains(x.chave().toUpperCase(Locale.ROOT)))).count();
        if (ficam == 0) return "Todas as colunas da consulta usam essa tabela: acrescente uma coluna de outra tabela antes.";
        return null;
    }

    /** Tira a tabela, as que dependem dela e tudo que as cita no SELECT, WHERE, GROUP BY e ORDER BY. */
    public String removerTabela(Tabela t) throws NaoDa {
        exigir();
        String nao = impedimento(t);
        if (nao != null) throw new NaoDa(nao);
        Set<String> chaves = new LinkedHashSet<>();
        for (Tabela x : dependentes(t)) chaves.add(x.chave().toUpperCase(Locale.ROOT));
        ConsultaSql c = this;
        for (boolean achou = true; achou; ) {
            achou = false;
            for (Coluna k : c.colunas) if (!Collections.disjoint(c.tabelasDe(k), chaves)) { c = new ConsultaSql(c.removerColuna(k)); achou = true; break; }
        }
        for (boolean achou = true; achou; ) {
            achou = false;
            for (Parte k : c.condicoes) if (!Collections.disjoint(k.tabelas, chaves)) {
                if (c.temOu) throw new NaoDa("O WHERE junta condições com OR e cita a tabela: \"" + k.texto.trim() + "\". Ajuste essa parte no SQL antes.");
                c = new ConsultaSql(c.removerCondicao(k)); achou = true; break;
            }
        }
        for (Token k : c.tokens) if (k.nivel == 0 && k.eh("HAVING")) {
            int h = c.tokens.indexOf(k), f = h + 1;
            while (f < c.tokens.size() && !c.clausula(f)) f++;
            if (!Collections.disjoint(c.donos(h, f), chaves)) throw new NaoDa("O HAVING cita a tabela: ajuste essa parte no SQL antes.");
        }
        final Set<String> fora = chaves;
        if (c.ordem.stream().anyMatch(p -> !Collections.disjoint(p.tabelas, fora)))
            c = new ConsultaSql(c.comOrdem(c.ordem.stream().filter(p -> Collections.disjoint(p.tabelas, fora)).map(p -> p.texto.trim()).toList()));
        if (c.agrupamento.stream().anyMatch(p -> !Collections.disjoint(p.tabelas, fora))) {
            List<String> l = c.agrupamento.stream().filter(p -> Collections.disjoint(p.tabelas, fora)).map(p -> p.texto.trim()).toList();
            c = new ConsultaSql(l.isEmpty() ? c.semEspacoAntes(c.iniGrupo, c.fimGrupo) : c.trocar(c.agrupamento.get(0).ini, c.fimGrupo, String.join(", ", l)));
        }
        for (boolean achou = true; achou; ) {
            achou = false;
            for (int i = 0; i < c.tabelas.size(); i++) {
                Tabela x = c.tabelas.get(i);
                if (!chaves.contains(x.chave().toUpperCase(Locale.ROOT))) continue;
                String s;
                if (i > 0) s = x.virgula ? c.trocar(c.tabelas.get(i - 1).fim, x.fim, "") : c.semEspacoAntes(x.ini, x.fim);
                else {
                    Tabela d = c.tabelas.get(1);
                    if (!d.virgula && !d.ligacao.isEmpty()) throw new NaoDa("Ela é a tabela principal e a próxima (" + d.chave() + ") tem uma ligação própria: troque a principal no SQL.");
                    s = d.virgula ? c.trocar(x.ini, d.ini, "") : c.trocar(x.ini, c.sql.indexOf(d.nome, d.ini), "");
                }
                c = new ConsultaSql(s);
                if (c.motivo != null) throw new NaoDa(c.motivo);
                achou = true;
                break;
            }
        }
        return conferido(c.sql);
    }

    /** Um trecho digitado não pode fechar parênteses de fora, abrir comentário nem juntar outro comando. */
    static void conferirTrecho(String s, String oque) throws NaoDa {
        if (s.isBlank()) throw new NaoDa("Escreva " + oque + ".");
        if (s.contains("--") || s.contains("/*")) throw new NaoDa("Tire os comentários: aqui vai só " + oque + ".");
        for (Token t : separar(s)) if (t.nivel == 0 && (t.simbolo(";") || t.eh("WHERE") || t.eh("FROM") || t.eh("SELECT"))) throw new NaoDa("Aqui vai só " + oque + ", sem \"" + t.v + "\".");
    }

    static String conferido(String s) throws NaoDa {
        ConsultaSql c = new ConsultaSql(s);
        if (c.motivo != null) throw new NaoDa("A mudança deixaria a consulta com um erro: " + c.motivo);
        return s;
    }
}
