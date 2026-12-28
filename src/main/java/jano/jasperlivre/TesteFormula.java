package jano.jasperlivre;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Testa uma fórmula antes de gravar: monta um relatório mínimo com os campos, parâmetros, variáveis e o filtro do
 * conjunto de dados, e o próprio JasperReports (na versão escolhida, em outra JVM, como na prévia real) calcula a
 * fórmula em cada linha dos dados de exemplo ou do CSV. O que aparece aqui é o que sai impresso.
 */
public final class TesteFormula {

    private TesteFormula() { }

    /** O que testar. nome: a variável sendo editada (ou null); calculo e grupo só valem para totais. */
    public record Pedido(Formulas.Tipo tipo, String nome, String texto, String classe, String calculo, String grupo) { }

    /** Uma linha: o número dela, os campos que a fórmula usa e os valores calculados (null = vazio). */
    public record Linha(int numero, List<String> valores) { }

    public static final class Resultado {
        /** Títulos das colunas: os campos usados e, por último, os resultados. */
        public final List<String> colunas = new ArrayList<>();
        public final List<Linha> linhas = new ArrayList<>();
        public final List<String> avisos = new ArrayList<>();
        public String erro;
        public boolean ok() { return erro == null; }
        /** Num filtro: quantas linhas passaram. */
        public long passaram() { return linhas.stream().filter(l -> "true".equals(l.valores.get(l.valores.size() - 1))).count(); }
    }

    /** O nome da variável usada só no teste de um total. */
    private static final String VAR_TESTE = "TESTE_JASPERLIVRE";

    /** O relatório mínimo que calcula a fórmula em cada linha. Preenche as colunas de r. */
    static String montar(Relatorio rel, Element conjunto, Pedido p, Resultado r, boolean formato7) throws Exception {
        Relatorio t = new Relatorio("<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" name=\"teste\" pageWidth=\"595\" pageHeight=\"842\" "
            + "columnWidth=\"555\" leftMargin=\"20\" rightMargin=\"20\" topMargin=\"20\" bottomMargin=\"20\" whenNoDataType=\"NoPages\" isIgnorePagination=\"true\"/>");
        Element raiz = t.raiz();
        org.w3c.dom.Document doc = raiz.getOwnerDocument();
        for (Element i : filhos(rel.raiz(), "import")) raiz.appendChild(doc.importNode(i, true));
        for (String tag : new String[]{"parameter", "field", "sortField", "variable", "filterExpression", "group"})
            for (Element e : filhos(conjunto, tag)) {
                // o filtro em teste não pode esconder as linhas que ele mesmo tira
                if (tag.equals("filterExpression") && p.tipo == Formulas.Tipo.FILTRO) continue;
                Element c = (Element) doc.importNode(e, true);
                if (tag.equals("group")) for (String s : new String[]{"groupHeader", "groupFooter"}) for (Element h : filhos(c, s)) c.removeChild(h);
                raiz.appendChild(c);
            }
        // valores devolvidos por sub-relatórios e listas não existem aqui; a variável só fica sem valor
        boolean total = p.tipo == Formulas.Tipo.TOTAL;
        String nome = p.nome != null && existe(raiz, "variable", p.nome) ? p.nome : null;
        String resultado = p.texto;
        if (total) {
            Element v = null;
            for (Element x : filhos(raiz, "variable")) if (x.getAttribute("name").equals(nome)) v = x;
            if (nome == null) nome = VAR_TESTE;
            Formulas.salvarTotal(t, raiz, v, nome, p.classe, p.calculo, p.grupo, p.texto);
            resultado = "$V{" + nome + "}";
        } else if (p.tipo == Formulas.Tipo.VALOR && nome != null) {
            for (Element x : filhos(raiz, "variable")) if (x.getAttribute("name").equals(nome)) Formulas.salvarValor(t, raiz, x, nome, p.classe, p.texto);
        }
        Set<String> usados = new LinkedHashSet<>();
        coletar(raiz, p.texto, usados, new HashSet<>());
        StringBuilder ex = new StringBuilder("jano.jasperlivre.TesteFormula.anotar($V{REPORT_COUNT}");
        int n = 0;
        if (total && p.grupo != null) for (Element g : filhos(raiz, "group")) if (g.getAttribute("name").equals(p.grupo)) {
            ex.append(", (Object) (").append(expressao(g, "groupExpression")).append(")");
            r.colunas.add("Grupo " + p.grupo);
        }
        for (String u : usados) {
            if (n++ == 6) break;
            ex.append(", (Object) ").append(u);
            r.colunas.add(FormulaSimples.legivel(u).replaceAll("^\\$F\\{(.*)}$", "$1").replaceAll("^\\$P\\{(.*)}$", "?$1").replaceAll("^\\$V\\{(.*)}$", "@$1"));
        }
        ex.append(", (Object) (").append(resultado).append("))");
        r.colunas.add(p.tipo == Formulas.Tipo.FILTRO ? "Entra no relatório?" : p.tipo == Formulas.Tipo.QUANDO ? "Imprime?" : total ? "Total até aqui" : "Resultado");
        t.criarSecao("detail", 20);
        t.novoElemento(t.bandaDaSecao("detail"), "textField", 0, 0, 100, 20, ex.toString());
        return formato7 ? RelatorioBase.serializar(Formato7.para7(t.doc)) : t.xml();
    }

    /** Os campos e parâmetros que a fórmula usa, também por dentro de outras fórmulas. */
    private static void coletar(Element conjunto, String texto, Set<String> usados, Set<String> vistas) {
        Matcher m = Formulas.REF.matcher(texto);
        while (m.find()) {
            String nome = m.group(2);
            if (m.group(1).equals("F")) { if (existe(conjunto, "field", nome)) usados.add("$F{" + nome + "}"); }
            else if (m.group(1).equals("P")) { if (existe(conjunto, "parameter", nome)) usados.add("$P{" + nome + "}"); }
            else if (vistas.add(nome)) for (Element v : filhos(conjunto, "variable")) if (v.getAttribute("name").equals(nome)) {
                if (Formulas.ehFormula(v)) coletar(conjunto, expressao(v, "variableExpression"), usados, vistas);
                else usados.add("$V{" + nome + "}");
            }
        }
    }

    /** Roda o teste. dados: um CSV ou "exemplo:N". pasta: a do relatório. */
    public static Resultado testar(Compilador.Versao v, Relatorio rel, Element conjunto, Pedido p, String dados, Map<String, String> parametros, Path pasta) {
        Resultado r = new Resultado();
        Path tmp = null;
        try {
            tmp = Files.createTempDirectory("jasperlivre-formula-");
            Path jrxml = tmp.resolve("teste.jrxml"), props = tmp.resolve("parametros.properties");
            Files.writeString(jrxml, montar(rel, conjunto, p, r, v.nome.startsWith("7")), StandardCharsets.UTF_8);
            Properties pr = new Properties();
            pr.putAll(parametros);
            try (Writer w = Files.newBufferedWriter(props, StandardCharsets.UTF_8)) { pr.store(w, "JasperLivre: teste de formula"); }
            Process proc = Previa.processo(v, pasta, "--testar-formula", jrxml.toString(), dados, props.toString());
            Previa.atual = proc;
            // uma fórmula que não termina não pode prender a janela
            Thread vigia = new Thread(() -> { try { if (!proc.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) proc.destroyForcibly(); } catch (InterruptedException fim) { /* terminou antes */ } }, "teste-formula-vigia");
            vigia.setDaemon(true);
            vigia.start();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String s;
                while ((s = in.readLine()) != null) {
                    if (s.startsWith("LINHA: ")) r.linhas.add(ler(s.substring(7)));
                    else if (s.startsWith("ERRO: ")) r.erro = s.substring(6);
                    else if (s.startsWith("AVISO: ")) r.avisos.add(s.substring(7));
                }
            } finally { Previa.atual = null; vigia.interrupt(); }
            int rc = proc.waitFor();
            if (rc != 0 && r.erro == null) r.erro = "O teste foi interrompido.";
            if (r.erro != null && !r.linhas.isEmpty() || r.erro != null && r.erro.contains("Exception")) r.erro = "Na linha " + (r.linhas.size() + 1) + ": " + r.erro;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            r.erro = "Não foi possível testar: " + e.getMessage();
        } finally {
            if (tmp != null) Previa.apagar(tmp);
        }
        return r;
    }

    private static Linha ler(String s) {
        String[] c = s.split("\t", -1);
        List<String> l = new ArrayList<>();
        for (int i = 1; i < c.length; i++) l.add(c[i].isEmpty() ? null : URLDecoder.decode(c[i].substring(1), StandardCharsets.UTF_8));
        return new Linha(Integer.parseInt(c[0]), l);
    }

    // ================================================================== dentro da JVM do teste

    /** Chamado pelo JasperReports em cada linha do teste. */
    public static Object anotar(Object numero, Object... valores) {
        StringBuilder b = new StringBuilder("LINHA: ").append(numero);
        for (Object v : valores == null ? new Object[]{null} : valores) {
            b.append('\t');
            if (v != null) b.append('=').append(URLEncoder.encode(v instanceof Boolean ? v.toString() : v instanceof java.math.BigDecimal d ? numero(d) : Avaliador.formatar(v, ""), StandardCharsets.UTF_8));
        }
        System.out.println(b);
        return "";
    }

    /** Como o JasperReports escreveria sem formato, mas sem os zeros à direita das divisões. */
    private static String numero(java.math.BigDecimal d) {
        java.math.BigDecimal s = d.scale() > 2 ? d.stripTrailingZeros() : d;
        return (s.scale() < 0 ? s.setScale(0) : s).toPlainString().replace('.', ',');
    }

    /** Argumentos: jrxml dados parametros. */
    static void testarAqui(String[] args) {
        try {
            Object relatorio = Class.forName("net.sf.jasperreports.engine.JasperCompileManager").getMethod("compileReport", InputStream.class)
                .invoke(null, new ByteArrayInputStream(Files.readAllBytes(Paths.get(args[0]))));
            Class.forName("net.sf.jasperreports.engine.JasperFillManager")
                .getMethod("fillReport", Class.forName("net.sf.jasperreports.engine.JasperReport"), Map.class, Class.forName("net.sf.jasperreports.engine.JRDataSource"))
                .invoke(null, relatorio, Previa.parametrosDe(relatorio, args[2]), Previa.fonteDe(relatorio, args[1]));
        } catch (Throwable e) {
            Throwable t = e;
            while ((t instanceof InvocationTargetException || t.getClass().getName().startsWith("net.sf.jasperreports")) && t.getCause() != null && t.getCause() != t) t = t.getCause();
            System.out.println("ERRO: " + explicar(t));
            System.exit(1);
        }
    }

    private static String explicar(Throwable t) {
        String m = String.valueOf(t.getMessage());
        if (t instanceof ArithmeticException && m.contains("Non-terminating")) return "a divisão dá uma dízima (1 / 3 = 0,333…) e falta dizer as casas: use .divide(valor, 2, RoundingMode.HALF_UP).";
        if (t instanceof ArithmeticException) return "divisão por zero.";
        if (t instanceof ClassCastException) return "o resultado não é do tipo escolhido (" + m.replaceAll("class (\\S+) cannot be cast to class (\\S+).*", "é $1, e devia ser $2").replaceAll("java\\.(lang|math|util|sql)\\.", "") + ").";
        if (t instanceof NumberFormatException) return "um texto que não é número foi usado numa conta (" + m + ").";
        return Previa.explicar(t);
    }
}
