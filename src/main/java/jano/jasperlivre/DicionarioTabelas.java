package jano.jasperlivre;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * As tabelas do banco e as colunas delas, para escolher na lista em vez de digitar. O editor não se conecta ao banco:
 * a pessoa importa um CSV (com a consulta pronta de {@link #CONSULTAS}) ou um arquivo com os CREATE TABLE.
 * Guarda só nomes e tipos, nunca dados, num arquivo da pasta do usuário.
 */
public final class DicionarioTabelas {

    /** Uma coluna: nome, o tipo no banco e a chave estrangeira ("tabela.coluna"), se conhecida. */
    public record Coluna(String nome, String tipo, String referencia) { }

    /** Tabela (como foi escrita) → colunas. */
    public final Map<String, List<Coluna>> tabelas = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    /** {banco, consulta que gera o CSV}. */
    static final String[][] CONSULTAS = {
        {"Oracle", "SELECT table_name AS TABELA, column_name AS COLUNA, data_type || CASE WHEN data_type = 'NUMBER' AND data_precision IS NOT NULL\n       THEN '(' || data_precision || ',' || data_scale || ')' END AS TIPO\n  FROM user_tab_columns\n ORDER BY table_name, column_id"},
        {"PostgreSQL", "SELECT table_name AS tabela, column_name AS coluna, data_type AS tipo\n  FROM information_schema.columns\n WHERE table_schema NOT IN ('pg_catalog', 'information_schema')\n ORDER BY table_name, ordinal_position"},
        {"MySQL / MariaDB", "SELECT table_name AS tabela, column_name AS coluna, data_type AS tipo\n  FROM information_schema.columns\n WHERE table_schema = DATABASE()\n ORDER BY table_name, ordinal_position"},
        {"SQL Server", "SELECT table_name AS tabela, column_name AS coluna, data_type AS tipo\n  FROM information_schema.columns\n ORDER BY table_name, ordinal_position"},
        {"Firebird", "SELECT TRIM(rf.rdb$relation_name) AS tabela, TRIM(rf.rdb$field_name) AS coluna,\n       CASE f.rdb$field_type WHEN 7 THEN 'SMALLINT' WHEN 8 THEN IIF(f.rdb$field_scale < 0, 'NUMERIC', 'INTEGER') WHEN 16 THEN IIF(f.rdb$field_scale < 0, 'NUMERIC', 'BIGINT')\n            WHEN 27 THEN 'DOUBLE' WHEN 12 THEN 'DATE' WHEN 35 THEN 'TIMESTAMP' WHEN 261 THEN 'BLOB' ELSE 'VARCHAR' END AS tipo\n  FROM rdb$relation_fields rf JOIN rdb$fields f ON f.rdb$field_name = rf.rdb$field_source\n WHERE rf.rdb$system_flag = 0\n ORDER BY 1, rf.rdb$field_position"},
    };

    static Path arquivo() { return Path.of(System.getProperty("jasperlivre.dicionario", Compilador.pastaDoUsuario().resolve("dicionario-tabelas.csv").toString())); }

    public static DicionarioTabelas carregar() {
        DicionarioTabelas d = new DicionarioTabelas();
        try { if (Files.isRegularFile(arquivo())) d.lerCsv(Files.readString(arquivo(), StandardCharsets.UTF_8)); }
        catch (IOException | IllegalArgumentException e) { System.err.println("Dicionário de tabelas não lido: " + e.getMessage()); }
        return d;
    }

    public void gravar() throws IOException {
        StringBuilder b = new StringBuilder("tabela;coluna;tipo;referencia\n");
        tabelas.forEach((t, l) -> { for (Coluna c : l) b.append(String.join(";", csv(t), csv(c.nome), csv(c.tipo), csv(c.referencia))).append('\n'); });
        Files.createDirectories(arquivo().toAbsolutePath().getParent());
        RelatorioBase.gravarArquivo(arquivo(), b.toString());
    }

    private static String csv(String s) { return s.matches("(?s).*[;\"\\r\\n].*") ? "\"" + s.replace("\"", "\"\"") + "\"" : s; }

    /** Lê um arquivo .sql ou .csv e junta ao que já havia. Devolve quantas tabelas vieram nele. */
    public int importar(Path p) throws IOException {
        String t = RelatorioBase.lerArquivo(p);
        DicionarioTabelas novo = new DicionarioTabelas();
        if (Pattern.compile("(?i)\\bcreate\\s+(\\w+\\s+){0,3}table\\b").matcher(t).find()) novo.lerSql(t); else novo.lerCsv(t);
        if (novo.tabelas.isEmpty()) throw new IllegalArgumentException("Não achei nenhuma tabela no arquivo. Ele precisa ter os CREATE TABLE, ou ser um CSV com as colunas tabela, coluna e tipo.");
        tabelas.putAll(novo.tabelas);
        return novo.tabelas.size();
    }

    void lerCsv(String t) {
        String primeira = t.split("\r?\n", 2)[0];
        char sep = primeira.contains(";") ? ';' : primeira.contains("\t") ? '\t' : ',';
        List<List<String>> r = Previa.registros(t, sep);
        if (r.isEmpty()) return;
        List<String> cab = r.get(0).stream().map(s -> FormulaSimples.semAcento(s.trim())).toList();
        int iT = indice(cab, "tabela", "table_name", "table"), iC = indice(cab, "coluna", "column_name", "column", "campo"), iP = indice(cab, "tipo", "data_type", "type"), iR = indice(cab, "referencia");
        if (iT < 0 || iC < 0) throw new IllegalArgumentException("O CSV precisa ter, na primeira linha, os títulos tabela, coluna e tipo.");
        for (List<String> l : r.subList(1, r.size())) {
            if (l.size() <= Math.max(iT, iC) || l.get(iT).isBlank() || l.get(iC).isBlank()) continue;
            tabelas.computeIfAbsent(l.get(iT).trim(), k -> new ArrayList<>()).add(new Coluna(l.get(iC).trim(), valor(l, iP), valor(l, iR)));
        }
    }

    private static String valor(List<String> l, int i) { return i < 0 || i >= l.size() ? "" : l.get(i).trim(); }

    private static int indice(List<String> cab, String... nomes) {
        for (String n : nomes) if (cab.contains(n)) return cab.indexOf(n);
        return -1;
    }

    private static final String NOME = "[\\w$#\"`\\[\\]]+(?:\\s*\\.\\s*[\\w$#\"`\\[\\]]+)*";

    void lerSql(String t) {
        t = t.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("--[^\\n]*", " ");
        Matcher m = Pattern.compile("(?i)\\bcreate\\s+(?:\\w+\\s+){0,3}?table\\s+(?:if\\s+not\\s+exists\\s+)?(" + NOME + ")\\s*\\(").matcher(t);
        while (m.find()) {
            String nome = nome(m.group(1));
            List<Coluna> cols = new ArrayList<>();
            Map<String, String> fks = new HashMap<>();
            int nivel = 1, ini = m.end(), i = ini;
            List<String> partes = new ArrayList<>();
            for (; i < t.length() && nivel > 0; i++) {
                char c = t.charAt(i);
                if (c == '\'') { i = t.indexOf('\'', i + 1); if (i < 0) return; continue; }
                if (c == '(') nivel++;
                if (c == ')') nivel--;
                if (nivel == 0 || c == ',' && nivel == 1) { partes.add(t.substring(ini, i).trim()); ini = i + 1; }
            }
            for (String p : partes) {
                Matcher fk = Pattern.compile("(?is)foreign\\s+key\\s*\\(\\s*([\\w\"`\\[\\]]+)\\s*\\)\\s*references\\s+(" + NOME + ")\\s*(?:\\(\\s*([\\w\"`\\[\\]]+)\\s*\\))?").matcher(p);
                if (fk.find()) { fks.put(nome(fk.group(1)).toUpperCase(Locale.ROOT), nome(fk.group(2)) + "." + (fk.group(3) == null ? "id" : nome(fk.group(3)))); continue; }
                if (p.matches("(?is)(constraint|primary|unique|foreign|check|key|index|exclude|fulltext|like)\\b.*")) continue;
                Matcher c = Pattern.compile("(?is)([\\w$#]+|\"[^\"]+\"|`[^`]+`|\\[[^\\]]+\\])\\s+([\\w]+(?:\\s+(?:precision|varying))?(?:\\s*\\([^)]*\\))?)(.*)").matcher(p);
                if (!c.matches()) continue;
                Matcher ref = Pattern.compile("(?is)\\breferences\\s+(" + NOME + ")\\s*(?:\\(\\s*([\\w\"`\\[\\]]+)\\s*\\))?").matcher(c.group(3));
                cols.add(new Coluna(nome(c.group(1)), c.group(2).replaceAll("\\s+", " "), ref.find() ? nome(ref.group(1)) + "." + (ref.group(2) == null ? "id" : nome(ref.group(2))) : ""));
            }
            cols.replaceAll(c -> c.referencia.isEmpty() && fks.containsKey(c.nome.toUpperCase(Locale.ROOT)) ? new Coluna(c.nome, c.tipo, fks.get(c.nome.toUpperCase(Locale.ROOT))) : c);
            if (!cols.isEmpty()) tabelas.put(nome, cols);
        }
    }

    private static String nome(String s) { return s.replaceAll("[\"`\\[\\]\\s]", ""); }

    /** As colunas de uma tabela, com ou sem o esquema na frente. */
    public List<Coluna> colunas(String tabela) {
        List<Coluna> l = tabelas.get(tabela);
        if (l != null) return l;
        String curto = curto(tabela);
        for (Map.Entry<String, List<Coluna>> e : tabelas.entrySet()) if (curto(e.getKey()).equalsIgnoreCase(curto)) return e.getValue();
        return List.of();
    }

    private static String curto(String t) { return nome(t.substring(t.lastIndexOf('.') + 1)); }

    /** Como ligar uma tabela nova às que já estão na consulta, pelas chaves estrangeiras ou pelos nomes das colunas; "" se não souber. */
    public String sugerirLigacao(String tabela, String apelido, List<ConsultaSql.Tabela> atuais) {
        for (ConsultaSql.Tabela t : atuais) {
            for (Coluna c : colunas(t.nome())) if (aponta(c, tabela)) return apelido + "." + c.referencia.substring(c.referencia.lastIndexOf('.') + 1) + " = " + t.chave() + "." + c.nome;
            for (Coluna c : colunas(tabela)) if (aponta(c, t.nome())) return apelido + "." + c.nome + " = " + t.chave() + "." + c.referencia.substring(c.referencia.lastIndexOf('.') + 1);
        }
        // sem as chaves: id da tabela nova com id_tabela, tabela_id… de uma que já está
        String um = curto(tabela).toLowerCase(Locale.ROOT), raiz = um.endsWith("s") ? um.substring(0, um.length() - 1) : um;
        for (ConsultaSql.Tabela t : atuais) for (Coluna c : colunas(t.nome())) {
            String n = c.nome.toLowerCase(Locale.ROOT);
            if (!n.matches("(id|cod|codigo|cd)_?" + Pattern.quote(raiz) + "s?|" + Pattern.quote(raiz) + "s?_?(id|cod|codigo)")) continue;
            for (Coluna k : colunas(tabela)) if (k.nome.equalsIgnoreCase("id") || k.nome.equalsIgnoreCase(c.nome) || k.nome.equalsIgnoreCase("codigo")) return apelido + "." + k.nome + " = " + t.chave() + "." + c.nome;
        }
        return "";
    }

    private static boolean aponta(Coluna c, String tabela) {
        int p = c.referencia.lastIndexOf('.');
        return p > 0 && curto(c.referencia.substring(0, p)).equalsIgnoreCase(curto(tabela));
    }

    /** O tipo Java do campo para um tipo do banco. */
    public static String tipoJava(String sql) {
        String s = sql.toLowerCase(Locale.ROOT).trim();
        Matcher m = Pattern.compile("(number|numeric|decimal|dec)\\s*\\(\\s*(\\d+)\\s*(?:,\\s*(-?\\d+)\\s*)?\\)").matcher(s);
        if (m.find()) return m.group(3) != null && Integer.parseInt(m.group(3)) > 0 ? "java.math.BigDecimal" : Integer.parseInt(m.group(2)) <= 9 ? "java.lang.Integer" : Integer.parseInt(m.group(2)) <= 18 ? "java.lang.Long" : "java.math.BigDecimal";
        if (s.matches("(number|numeric|decimal|dec|money|smallmoney)\\b.*")) return "java.math.BigDecimal";
        if (s.matches("(bigint|int8|bigserial)\\b.*")) return "java.lang.Long";
        if (s.matches("(int|integer|smallint|tinyint|mediumint|int2|int4|serial)\\b.*")) return "java.lang.Integer";
        if (s.matches("(float|double|real|binary_)\\b?.*")) return "java.lang.Double";
        if (s.matches("(timestamp|datetime|smalldatetime)\\w*.*")) return "java.sql.Timestamp";
        if (s.matches("date\\b.*")) return "java.util.Date";
        if (s.matches("(bool|boolean|bit)\\b.*")) return "java.lang.Boolean";
        return "java.lang.String";
    }
}
