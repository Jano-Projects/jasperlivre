package jano.jasperlivre;

import com.sun.source.tree.*;
import com.sun.source.util.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Confere as expressões (fórmulas) do relatório antes de compilar: monta uma classe Java com
 * cada expressão, com os campos, parâmetros e variáveis nos tipos declarados, e a compila com o
 * compilador Java embutido, como o JasperReports faz. Assim aparecem os erros de tipo (texto
 * somado com número, BigDecimal com *, condição que não é verdadeiro/falso…) apontando o
 * elemento e o trecho. Também procura armadilhas que compilam mas saem erradas na impressão.
 */
public final class Conferencia {

    public enum Nivel { ERRO("Erro"), AVISO("Atenção"), DICA("Dica");
        public final String rotulo; Nivel(String r) { rotulo = r; } }

    /** Um problema encontrado: onde, o quê e o elemento a selecionar. */
    public static final class Problema {
        public final Nivel nivel; public final String onde, mensagem; public final Element alvo;
        Problema(Nivel nivel, String onde, String mensagem, Element alvo) { this.nivel = nivel; this.onde = onde; this.mensagem = mensagem; this.alvo = alvo; }
        @Override public String toString() { return nivel.rotulo + " · " + onde + ": " + mensagem; }
    }

    /** Resultado de uma conferência. tipos: o tipo de cada expressão conferida (nome curto), na mesma ordem. */
    public static final class Resultado {
        public final List<Problema> problemas = new ArrayList<>();
        public final List<String> tipos = new ArrayList<>();
        public boolean tiposConferidos, funcoesConferidas;
        public long erros() { return problemas.stream().filter(p -> p.nivel == Nivel.ERRO).count(); }
        public long avisos() { return problemas.stream().filter(p -> p.nivel == Nivel.AVISO).count(); }
    }

    private Conferencia() {}

    /** Jars da versão do JasperReports escolhida na janela ativa (a janela atualiza ao trocar a versão). */
    public static volatile java.util.function.Supplier<List<Path>> classpathPadrao = List::of;

    /** Classpath para os tipos do JasperReports e as funções (TRIM, IF…): os jars da versão escolhida, se houver. */
    public static List<Path> classpath(Compilador.Versao v) {
        List<Path> l = new ArrayList<>();
        if (v == null) return l;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(v.pasta, "*.jar")) { for (Path p : ds) l.add(p); }
        catch (IOException ignorado) { }
        return l;
    }

    // ------------------------------------------------------------------ o relatório inteiro

    public static Resultado conferir(Relatorio rel, List<Path> cp) {
        List<Expressao> exprs = rel.expressoes();
        Resultado r = new Resultado();
        String[] tipos = new String[exprs.size()];
        // cada conjunto de dados (consulta principal e subDatasets) tem seus próprios campos e variáveis
        Map<Element, List<Integer>> porDataset = new LinkedHashMap<>();
        for (int i = 0; i < exprs.size(); i++) porDataset.computeIfAbsent(exprs.get(i).dataset, k -> new ArrayList<>()).add(i);
        for (Map.Entry<Element, List<Integer>> grupo : porDataset.entrySet()) {
            List<String[]> itens = new ArrayList<>();
            for (int i : grupo.getValue()) itens.add(new String[]{exprs.get(i).java(), exprs.get(i).tipoEsperado});
            Resultado parcial = new Resultado();
            List<List<String[]>> porExpressao = analisar(rel, escopo(grupo.getKey()), itens, cp, parcial);
            r.tiposConferidos |= parcial.tiposConferidos;
            r.funcoesConferidas |= parcial.funcoesConferidas;
            for (int k = 0; k < grupo.getValue().size(); k++) {
                int i = grupo.getValue().get(k);
                tipos[i] = parcial.tipos.get(k);
                String onde = exprs.get(i).onde + (grupo.getKey() == rel.raiz() || grupo.getKey().getTagName().equals("crosstab") ? ""
                    : " (conjunto " + grupo.getKey().getAttribute("name") + ")");
                boolean condicaoDeEstilo = exprs.get(i).no.getTagName().equals("conditionExpression") && grupo.getKey() == rel.raiz();
                for (String[] m : porExpressao.get(k)) if (!condicaoDeEstilo || !soExisteOndeOEstiloEUsado(rel, m[1])) r.problemas.add(new Problema(condicaoDeEstilo && !estiloUsado(rel, exprs.get(i).no) ? Nivel.AVISO : Nivel.valueOf(m[0]), onde, m[1], exprs.get(i).dono));
            }
        }
        r.tipos.addAll(Arrays.asList(tipos));
        // "a função TRIM não pôde ser conferida" uma vez só, não em cada uso
        Set<String> funcoesAvisadas = new HashSet<>();
        r.problemas.removeIf(p -> p.nivel == Nivel.DICA && (p.mensagem.startsWith("A função ") || p.mensagem.startsWith("Usa classes do JasperReports"))
            && !funcoesAvisadas.add(p.mensagem));
        regrasDoRelatorio(rel, exprs, r);
        Layout.regras(rel, r, cp);
        Formulas.regras(rel, r);
        regrasDosSubrelatorios(rel, r);
        r.problemas.sort(Comparator.comparing((Problema p) -> p.nivel));
        return r;
    }

    /**
     * A condição de um estilo é calculada onde o estilo é usado: numa tabela cruzada ou num conjunto de dados, ela pode
     * citar variáveis e campos que o relatório principal não tem (ex.: $V{ROW_COUNT} nas linhas alternadas).
     */
    private static boolean soExisteOndeOEstiloEUsado(Relatorio rel, String mensagem) {
        Matcher m = Pattern.compile("^(?:O campo|O parâmetro|A variável) \\$([FPV])!?\\{([^}]*)\\} não existe").matcher(mensagem);
        if (!m.find()) return false;
        char t = m.group(1).charAt(0);
        List<Element> conjuntos = new ArrayList<>(filhos(rel.raiz(), "subDataset"));
        org.w3c.dom.NodeList cruzadas = rel.doc().getElementsByTagName("crosstab");
        for (int i = 0; i < cruzadas.getLength(); i++) conjuntos.add(escopo((Element) cruzadas.item(i)));
        for (Element ds : conjuntos) {
            Set<String> grupos = new HashSet<>();
            for (Element g : filhos(ds, "group")) grupos.add(g.getAttribute("name") + "_COUNT");
            if (tipoDe(ds, t, m.group(2), grupos, true) != null) return true;
        }
        return false;
    }

    /** O estilo da condição está em algum elemento, direto ou por outro estilo baseado nele? Sem uso, a condição nunca é calculada. */
    private static boolean estiloUsado(Relatorio rel, Element condicao) {
        Element s = condicao;
        while (s.getParentNode() instanceof Element && s.getParentNode() != rel.raiz()) s = (Element) s.getParentNode();
        String nome = s.getAttribute("name");
        if ("true".equals(s.getAttribute("isDefault"))) return true;
        org.w3c.dom.NodeList todos = rel.doc().getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) if (nome.equals(((Element) todos.item(i)).getAttribute("style"))) return true;
        return false;
    }

    /** Sub-relatórios: arquivo na pasta, parâmetros passados × declarados, valores devolvidos e de onde vêm os dados. */
    static void regrasDosSubrelatorios(Relatorio rel, Resultado r) {
        if (rel.pasta() == null) return;
        Set<String> padraoV = new HashSet<>(Relatorio.VARIAVEIS_PADRAO);
        for (Element sub : rel.subrelatorios()) {
            String arq = Relatorio.arquivoSubrelatorio(sub);
            if (arq == null) continue;
            String onde = rel.descricao(sub), base = arq.replaceAll("(?i)\\.(jasper|jrxml)$", "");
            Relatorio f = rel.subrelatorio(sub);
            if (f == null) {
                if (!Files.exists(rel.pasta().resolve(base + ".jasper")))
                    r.problemas.add(new Problema(Nivel.AVISO, onde, "Não encontrei " + base + ".jrxml nem " + base + ".jasper na pasta do relatório. "
                        + "Se o sub-relatório fica em outra pasta no sistema, tudo bem; se é novo, use \"Criar o .jrxml\" nas propriedades da caixa.", sub));
                continue;
            }
            Set<String> declarados = new HashSet<>();
            for (Element p : f.parametros()) declarados.add(p.getAttribute("name"));
            Set<String> passados = new HashSet<>();
            boolean mapa = filho(sub, "parametersMapExpression") != null;
            for (String[] p : Relatorio.parametrosSubrelatorio(sub)) {
                passados.add(p[0]);
                if (!declarados.contains(p[0]) && !PADRAO_P.containsKey(p[0]))
                    r.problemas.add(new Problema(Nivel.AVISO, onde + " · parâmetro " + p[0], "O sub-relatório " + base + " não tem o parâmetro " + p[0]
                        + ": o valor passado é ignorado. Crie o parâmetro no sub-relatório ou corrija o nome.", sub));
            }
            if (!mapa) for (Element p : f.parametros()) {
                String n = p.getAttribute("name");
                if (passados.contains(n) || filho(p, "defaultValueExpression") != null || n.equals("SUBREPORT_DIR")) continue;
                r.problemas.add(new Problema(Nivel.DICA, onde, "O parâmetro " + n + " do sub-relatório " + base + " não recebe valor e não tem valor padrão: fica nulo.", sub));
            }
            Set<String> varsSub = new HashSet<>(padraoV);
            for (Element v : f.variaveis()) varsSub.add(v.getAttribute("name"));
            for (Element g : f.grupos()) varsSub.add(g.getAttribute("name") + "_COUNT");
            Element ds = Relatorio.datasetDe(sub);
            for (String[] rv : Relatorio.retornosDoSubrelatorio(sub)) {
                if (!varsSub.contains(rv[0]))
                    r.problemas.add(new Problema(Nivel.ERRO, onde, "O sub-relatório " + base + " não tem a variável " + rv[0] + " (valor devolvido): "
                        + "o JasperReports para na impressão.", sub));
                if (!Relatorio.existe(ds, "variable", rv[1]))
                    r.problemas.add(new Problema(Nivel.ERRO, onde, "A variável " + rv[1] + ", que recebe o valor devolvido, não existe neste relatório. "
                        + "O JasperReports recusa ao compilar.", sub));
            }
            boolean temConsulta = !f.consulta().isBlank();
            if (temConsulta && filho(sub, "connectionExpression") == null && filho(sub, "dataSourceExpression") == null)
                r.problemas.add(new Problema(Nivel.AVISO, onde, "O sub-relatório " + base + " tem consulta SQL, mas a caixa não passa a conexão "
                    + "($P{REPORT_CONNECTION}): ele sai vazio.", sub));
        }
    }

    /** Uma só expressão (assistente): problemas e o tipo do resultado. */
    public static Resultado conferirExpressao(Relatorio rel, String texto, String tipoEsperado, List<Path> cp) {
        return conferirExpressao(rel, rel.raiz(), texto, tipoEsperado, cp);
    }

    /** Confere uma expressão avaliada num conjunto de dados (raiz ou subDataset). */
    public static Resultado conferirExpressao(Relatorio rel, Element conjunto, String texto, String tipoEsperado, List<Path> cp) {
        if (conjunto == null) conjunto = rel.raiz();
        Resultado r = new Resultado();
        List<String[]> itens = new ArrayList<>();
        itens.add(new String[]{texto, tipoEsperado == null ? "java.lang.Object" : tipoEsperado});
        for (String[] m : analisar(rel, escopo(conjunto), itens, cp, r).get(0)) r.problemas.add(new Problema(Nivel.valueOf(m[0]), "Expressão", m[1], null));
        r.problemas.sort(Comparator.comparing((Problema p) -> p.nivel));
        return r;
    }

    /**
     * Células de tabela cruzada só enxergam as variáveis dela (um por grupo, com a classe do grupo; um por valor,
     * e os totais VALOR_GRUPO_ALL) e os parâmetros dela (crosstabParameter): monta um conjunto com isso.
     */
    static Element escopo(Element ds) {
        if (ds == null || !ds.getTagName().equals("crosstab")) return ds;
        org.w3c.dom.Document doc = ds.getOwnerDocument();
        Element e = doc.createElement("subDataset");
        e.setAttribute("name", "tabela cruzada");
        java.util.function.BiConsumer<String, String[]> add = (tag, nc) -> {
            Element v = doc.createElement(tag);
            v.setAttribute("name", nc[0]);
            v.setAttribute("class", nc[1]);
            if (tag.equals("parameter") && nc.length > 2) v.appendChild(doc.createElement("defaultValueExpression"));
            e.appendChild(v);
        };
        for (Element p : filhos(ds, "crosstabParameter"))
            add.accept("parameter", new String[]{p.getAttribute("name"), p.getAttribute("class").isEmpty() ? "java.lang.String" : p.getAttribute("class"), "com valor"});
        List<String> grupos = new ArrayList<>();
        for (String t : new String[]{"rowGroup", "columnGroup"})
            for (Element g : filhos(ds, t)) {
                Element b = filho(g, "bucket");
                String cls = b == null || b.getAttribute("class").isEmpty() ? "java.lang.String" : b.getAttribute("class");
                add.accept("variable", new String[]{g.getAttribute("name"), cls});
                grupos.add(g.getAttribute("name"));
            }
        for (Element m : filhos(ds, "measure")) {
            String cls = m.getAttribute("class").isEmpty() ? (m.getAttribute("calculation").matches("Count|DistinctCount") ? "java.lang.Integer" : "java.lang.Object") : m.getAttribute("class");
            String n = m.getAttribute("name");
            add.accept("variable", new String[]{n, cls});
            for (String g : grupos) add.accept("variable", new String[]{n + "_" + g + "_ALL", cls});
            for (String g1 : grupos) for (String g2 : grupos) if (!g1.equals(g2)) add.accept("variable", new String[]{n + "_" + g1 + "_" + g2 + "_ALL", cls});
        }
        for (String v : new String[]{"ROW_COUNT", "COLUMN_COUNT"}) add.accept("variable", new String[]{v, "java.lang.Integer"});
        return e;
    }

    // ------------------------------------------------------------------ análise

    private static final Pattern REF = Pattern.compile("\\$([FPVR])!?\\{([^}]*)\\}");

    /** Tipos das variáveis e parâmetros que o JasperReports já traz. */
    static final Map<String, String> PADRAO_P = new HashMap<>(), PADRAO_V = new HashMap<>();
    static {
        PADRAO_P.put("REPORT_CONNECTION", "java.sql.Connection"); PADRAO_P.put("REPORT_LOCALE", "java.util.Locale");
        PADRAO_P.put("REPORT_PARAMETERS_MAP", "java.util.Map"); PADRAO_P.put("REPORT_TIME_ZONE", "java.util.TimeZone");
        PADRAO_P.put("REPORT_MAX_COUNT", "java.lang.Integer"); PADRAO_P.put("IS_IGNORE_PAGINATION", "java.lang.Boolean");
        PADRAO_P.put("REPORT_RESOURCE_BUNDLE", "java.util.ResourceBundle"); PADRAO_P.put("REPORT_CLASS_LOADER", "java.lang.ClassLoader");
        PADRAO_P.put("REPORT_TEMPLATES", "java.util.Collection"); PADRAO_P.put("SORT_FIELDS", "java.util.List");
        PADRAO_P.put("REPORT_DATA_SOURCE", "net.sf.jasperreports.engine.JRDataSource");
        PADRAO_P.put("JASPER_REPORT", "net.sf.jasperreports.engine.JasperReport");
        PADRAO_P.put("REPORT_SCRIPTLET", "net.sf.jasperreports.engine.JRAbstractScriptlet");
        PADRAO_P.put("REPORT_VIRTUALIZER", "net.sf.jasperreports.engine.JRVirtualizer");
        PADRAO_P.put("REPORT_FORMAT_FACTORY", "net.sf.jasperreports.engine.util.FormatFactory");
        PADRAO_P.put("FILTER", "net.sf.jasperreports.engine.DatasetFilter");
        PADRAO_P.put("REPORT_CONTEXT", "net.sf.jasperreports.engine.ReportContext");
        PADRAO_P.put("JASPER_REPORTS_CONTEXT", "net.sf.jasperreports.engine.JasperReportsContext");
        PADRAO_P.put("REPORT_URL_HANDLER_FACTORY", "java.net.URLStreamHandlerFactory"); PADRAO_P.put("REPORT_FILE_RESOLVER", "java.lang.Object");
        for (String v : Relatorio.VARIAVEIS_PADRAO) PADRAO_V.put(v, "java.lang.Integer");
    }

    /** Os parâmetros que o JasperReports cria sozinho pela linguagem da consulta (começo do nome), e o tipo deles. */
    private static String tipoPelaLinguagem(Element ds, String nome) {
        Element q = filho(ds, "queryString");
        String l = q == null ? "" : q.getAttribute("language").toLowerCase(Locale.ROOT);
        String[] comecos = switch (l) {
            case "plsql" -> new String[]{"ORACLE_REF_CURSOR"};
            case "xpath", "xpath2" -> new String[]{"XML_", "DOCUMENT_BUILDER_FACTORY", "net.sf.jasperreports.xml."};
            case "json", "jsonql" -> new String[]{"JSON_", "net.sf.jasperreports.json."};
            case "csv" -> new String[]{"CSV_", "net.sf.jasperreports.csv."};
            case "xls", "xlsx", "excel" -> new String[]{"XLS_", "XLSX_", "net.sf.jasperreports.xls"};
            case "hql" -> new String[]{"HIBERNATE_"};
            case "ejbql" -> new String[]{"JPA_"};
            case "mdx", "olap4j", "xmla", "xmla-mdx" -> new String[]{"XMLA_", "MONDRIAN_"};
            default -> new String[0];
        };
        if (Arrays.stream(comecos).noneMatch(nome::startsWith)) return null;
        if (nome.equals("ORACLE_REF_CURSOR")) return "java.sql.ResultSet";
        if (nome.endsWith("_LOCALE")) return "java.util.Locale";
        if (nome.endsWith("_TIME_ZONE") || nome.endsWith("_TIMEZONE")) return "java.util.TimeZone";
        if (nome.equals("XML_DATA_DOCUMENT")) return "org.w3c.dom.Document";
        if (nome.endsWith("_INPUT_STREAM")) return "java.io.InputStream";
        if (nome.endsWith("_PATTERN") || nome.endsWith(".pattern")) return "java.lang.String";
        return "java.lang.Object";
    }

    /** Referência a campo/parâmetro/variável: identificador Java, tipo e se pode vir nulo. */
    private static final class Ref { String id, tipo, nome; char t; boolean podeSerNulo, falta; }

    /**
     * Compila as expressões e devolve, para cada uma, uma lista de {nível, mensagem}.
     * Preenche r.tipos com o tipo de cada expressão (ou "?").
     */
    static List<List<String[]>> analisar(Relatorio rel, Element ds, List<String[]> itens, List<Path> cp, Resultado r) {
        List<List<String[]>> saida = new ArrayList<>();
        for (int i = 0; i < itens.size(); i++) { saida.add(new ArrayList<>()); r.tipos.add("?"); }
        boolean temJr = cp.stream().anyMatch(p -> p.getFileName().toString().matches("jasperreports-\\d.*\\.jar"));

        // referências: $F{X} -> $F0 (mesmo comprimento, para as colunas baterem com o texto original)
        Map<String, Ref> refs = new LinkedHashMap<>();
        Set<String> grupos = new HashSet<>();
        for (Element g : filhos(ds, "group")) grupos.add(g.getAttribute("name") + "_COUNT");
        List<String> traduzidas = new ArrayList<>();
        for (int i = 0; i < itens.size(); i++) {
            String texto = itens.get(i)[0];
            StringBuilder sb = new StringBuilder();
            Matcher m = REF.matcher(texto);
            int fim = 0;
            while (m.find()) {
                sb.append(texto, fim, m.start());
                char t = m.group(1).charAt(0);
                String nome = m.group(2), chave = t + nome;
                String troca;
                if (t == 'R') troca = "\"" + nome.replace("\"", "") + "\"";
                else {
                    Ref ref = refs.get(chave);
                    if (ref == null) {
                        String tipo = tipoDe(ds, t, nome, grupos, temJr);
                        ref = new Ref();
                        ref.falta = tipo == null;
                        if (tipo == null) tipo = "java.lang.Object";
                        ref.t = t; ref.nome = nome; ref.tipo = tipo; ref.id = "$" + t + refs.size();
                        // variáveis ficam de fora: costumam ser montadas para nunca vir nulas (ex.: x == null ? "" : ...)
                        ref.podeSerNulo = t == 'F' || t == 'P' && !PADRAO_P.containsKey(nome) && semValorPadrao(ds, nome);
                        refs.put(chave, ref);
                    }
                    // em cada expressão que usa, não só na primeira: todas precisam de conserto
                    String falta = (t == 'F' ? "O campo " : t == 'P' ? "O parâmetro " : "A variável ") + m.group()
                        + " não existe neste relatório. Crie no painel Dados ou corrija o nome (maiúsculas e minúsculas contam).";
                    if (ref.falta && saida.get(i).stream().noneMatch(x -> x[1].equals(falta))) saida.get(i).add(new String[]{"ERRO", falta});
                    troca = ref.id;
                }
                sb.append(troca);
                for (int k = troca.length(); k < m.group().length(); k++) sb.append(' ');
                fim = m.end();
            }
            sb.append(texto.substring(fim));
            traduzidas.add(sb.toString());
        }

        // sem o compilador Java (não deveria acontecer no instalador): fica só a conferência simples
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            for (int i = 0; i < itens.size(); i++) for (String a : rel.validarExpressao(itens.get(i)[0]))
                if (!a.contains("não encontrado")) saida.get(i).add(new String[]{"ERRO", a});
            return saida;
        }
        r.tiposConferidos = true;

        // a classe: imports como os do JasperReports, um método por expressão
        List<String> funcoes = classesDeFuncoes(cp);
        r.funcoesConferidas = !funcoes.isEmpty();
        StringBuilder src = new StringBuilder();
        List<Integer> inicio = new ArrayList<>(), fimLinha = new ArrayList<>();
        int[] linha = {1};
        java.util.function.Consumer<String> ln = s -> { src.append(s).append('\n'); linha[0] += 1 + (int) s.chars().filter(c -> c == '\n').count(); };
        ln.accept("import java.util.*; import java.math.*; import java.text.*; import java.io.*; import java.net.*;");
        if (temJr) ln.accept("import net.sf.jasperreports.engine.*; import net.sf.jasperreports.engine.fill.*; import net.sf.jasperreports.engine.data.*;");
        for (String imp : rel.importacoes()) ln.accept("import " + imp.trim().replace(";", "") + ";");
        for (String f : funcoes) ln.accept("import static " + f + ".*;");
        ln.accept("@SuppressWarnings(\"all\") public class ConferenciaJasperLivre {");
        // o que toda expressão herda do JasperReports, e as funções que não são estáticas (TODAY, YEAR, TEXT…)
        ln.accept("  public String msg(String texto, Object... valores) { return null; } public String str(String chave) { return null; }");
        for (String f : funcoesDeInstancia(cp, funcoes)) ln.accept("  " + f);
        for (Ref ref : refs.values()) ln.accept("  " + ref.tipo + " " + ref.id + ";");
        for (int i = 0; i < traduzidas.size(); i++) {
            String expr = traduzidas.get(i);
            // como nos métodos que o JasperReports gera: SimpleDateFormat.parse e outros que declaram exceção compilam
            ln.accept("  void e" + i + "() throws Throwable {");
            if (expr.trim().equals("null")) { ln.accept("    Object x" + i + " = null;"); inicio.add(linha[0]); fimLinha.add(linha[0]); ln.accept(""); }
            else {
                ln.accept("    var x" + i + " = (");
                inicio.add(linha[0]);
                ln.accept(expr);
                fimLinha.add(linha[0] - 1);
                ln.accept("    );");
            }
            ln.accept("    " + itens.get(i)[1] + " c" + i + " = (" + itens.get(i)[1] + ") x" + i + ";");
            ln.accept("  }");
        }
        ln.accept("}");

        DiagnosticCollector<JavaFileObject> diag = new DiagnosticCollector<>();
        JavaFileObject arquivo = new SimpleJavaFileObject(URI.create("string:///ConferenciaJasperLivre.java"), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignorar) { return src; }
        };
        List<String> opcoes = new ArrayList<>(List.of("-proc:none", "-Xlint:none", "-nowarn", "-encoding", "UTF-8"));
        if (!cp.isEmpty()) {
            StringBuilder c = new StringBuilder();
            for (Path p : cp) { if (c.length() > 0) c.append(java.io.File.pathSeparator); c.append(p); }
            opcoes.add("-classpath"); opcoes.add(c.toString());
        }
        try (StandardJavaFileManager fm = javac.getStandardFileManager(diag, Locale.ROOT, null)) {
            JavacTask tarefa = (JavacTask) javac.getTask(null, fm, diag, opcoes, null, List.of(arquivo));
            Iterable<? extends CompilationUnitTree> unidades = tarefa.parse();
            tarefa.analyze();
            Trees trees = Trees.instance(tarefa);
            for (CompilationUnitTree u : unidades) new Inspetor(trees, u, refs, traduzidas, itens, inicio, fimLinha, saida, r).scan(u, null);
        } catch (IOException | RuntimeException ex) {
            saida.get(0).add(new String[]{"DICA", "A conferência de tipos não pôde rodar: " + ex.getMessage()});
            return saida;
        }

        for (Diagnostic<? extends JavaFileObject> d : diag.getDiagnostics()) {
            if (d.getKind() != Diagnostic.Kind.ERROR) continue;
            int l = (int) d.getLineNumber(), i = indicePorLinha(l, inicio, fimLinha, src.toString());
            if (i < 0 || saida.get(i).stream().anyMatch(x -> x[1].contains("não existe neste relatório"))) continue;
            String msg = d.getMessage(Locale.ROOT);
            if (msg.contains("variable initializer is 'null'")) continue;
            boolean naExpressao = l >= inicio.get(i) && l <= fimLinha.get(i);
            String traduzido = traduzir(msg, refs, itens.get(i)[1]);
            Nivel nivel = Nivel.ERRO;
            Matcher fn = Pattern.compile("symbol:\\s+method\\s+([A-Z][A-Z0-9_]*)\\(").matcher(msg);
            if (!temJr && (msg.contains("net.sf.jasperreports") || msg.matches("(?s).*symbol:\\s+class\\s+JR\\w+.*"))) {
                nivel = Nivel.DICA;
                traduzido = "Usa classes do JasperReports, que só podem ser conferidas com uma versão do JasperReports escolhida.";
                naExpressao = false;
            } else if (fn.find() && funcoes.isEmpty()) {
                nivel = Nivel.DICA;
                traduzido = "A função " + fn.group(1) + " é do JasperReports e só pode ser conferida com uma versão do JasperReports instalada.";
                naExpressao = false;
            }
            if (naExpressao) {
                String original = itens.get(i)[0];
                String[] linhas = original.split("\n", -1);
                int li = l - inicio.get(i);
                if (li >= 0 && li < linhas.length && linhas.length > 0 && d.getColumnNumber() > 0) {
                    int col = (int) d.getColumnNumber() - 1;
                    String trecho = linhas[li];
                    if (col <= trecho.length()) traduzido += "\n      " + trecho + "\n      " + " ".repeat(Math.max(0, col)) + "^";
                }
            }
            String[] novo = {nivel.name(), traduzido};
            if (saida.get(i).stream().noneMatch(x -> x[1].equals(novo[1]))) saida.get(i).add(novo);
        }
        return saida;
    }

    private static int indicePorLinha(int l, List<Integer> inicio, List<Integer> fim, String src) {
        for (int i = 0; i < inicio.size(); i++) if (l >= inicio.get(i) - 2 && l <= fim.get(i) + 2) return i;
        return -1;
    }

    private static boolean semValorPadrao(Element ds, String nome) {
        for (Element p : filhos(ds, "parameter")) if (p.getAttribute("name").equals(nome)) return filho(p, "defaultValueExpression") == null;
        return true;
    }

    /** Tipo Java de uma referência, ou null se ela não existe. */
    private static String tipoDe(Element ds, char t, String nome, Set<String> grupos, boolean temJr) {
        String tag = t == 'F' ? "field" : t == 'P' ? "parameter" : "variable";
        for (Element e : filhos(ds, tag))
            if (e.getAttribute("name").equals(nome)) return limpar(e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class"), temJr);
        if (t == 'P' && PADRAO_P.containsKey(nome)) return limpar(PADRAO_P.get(nome), temJr);
        if (t == 'P' && tipoPelaLinguagem(ds, nome) != null) return tipoPelaLinguagem(ds, nome);
        if (t == 'V' && ds.getTagName().equals("subDataset") && ds.getParentNode() == null) return null;   // tabela cruzada: só as dela
        if (t == 'V' && (PADRAO_V.containsKey(nome) || grupos.contains(nome))) return "java.lang.Integer";
        return null;
    }

    private static String limpar(String classe, boolean temJr) {
        if (classe.startsWith("net.sf.jasperreports") && !temJr) return "java.lang.Object";
        if (classe.startsWith("[")) return "java.lang.Object[]";
        return classe.replace('$', '.');
    }

    /** Classes de funções do JasperReports (TRIM, IF, LEN…) nos jars do classpath. */
    static List<String> classesDeFuncoes(List<Path> cp) {
        List<String> l = new ArrayList<>();
        for (Path p : cp) {
            if (!p.getFileName().toString().startsWith("jasperreports-functions")) continue;
            try (ZipFile z = new ZipFile(p.toFile())) {
                z.stream().map(e -> e.getName())
                    .filter(n -> n.matches("net/sf/jasperreports/functions/standard/[A-Za-z]+Functions\\.class"))
                    .forEach(n -> l.add(n.replace(".class", "").replace('/', '.')));
            } catch (IOException ignorado) { }
        }
        return l;
    }

    private static final Map<List<Path>, List<String>> INSTANCIA = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * As funções do JasperReports que não são estáticas (TODAY, NOW, YEAR, DATEFORMAT, TEXT…) não entram pelo
     * "import static": aqui viram métodos da classe conferida, com a mesma assinatura.
     */
    private static List<String> funcoesDeInstancia(List<Path> cp, List<String> classes) {
        if (classes.isEmpty()) return List.of();
        return INSTANCIA.computeIfAbsent(List.copyOf(cp), k -> {
            List<String> l = new ArrayList<>();
            try {
                java.net.URL[] urls = new java.net.URL[cp.size()];
                for (int i = 0; i < urls.length; i++) urls[i] = cp.get(i).toUri().toURL();
                try (java.net.URLClassLoader cl = new java.net.URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                    for (String c : classes) for (java.lang.reflect.Method m : Class.forName(c, false, cl).getDeclaredMethods()) {
                        int mod = m.getModifiers();
                        if (!java.lang.reflect.Modifier.isPublic(mod) || java.lang.reflect.Modifier.isStatic(mod) || m.isSynthetic()
                            || !m.getName().matches("[A-Z][A-Z0-9_]*")) continue;
                        StringBuilder s = new StringBuilder("public ").append(m.getReturnType().getCanonicalName()).append(' ').append(m.getName()).append('(');
                        Class<?>[] ps = m.getParameterTypes();
                        for (int i = 0; i < ps.length; i++) s.append(i > 0 ? ", " : "").append(ps[i].getCanonicalName()).append(" p").append(i);
                        l.add(s.append(") { throw new RuntimeException(); }").toString());
                    }
                }
            } catch (Exception | LinkageError e) { Registro.erro("funções do JasperReports", e); }
            return l;
        });
    }

    // ------------------------------------------------------------------ mensagens em português

    private static String curto(String tipo) {
        String t = tipo.replaceAll("java\\.lang\\.|java\\.util\\.|java\\.math\\.|java\\.sql\\.", "");
        switch (t) {
            case "String": return "texto (String)";
            case "Boolean": case "boolean": return "verdadeiro/falso (Boolean)";
            case "Integer": case "int": return "inteiro (Integer)";
            case "Long": case "long": return "inteiro (Long)";
            case "BigDecimal": return "decimal (BigDecimal)";
            case "Double": case "double": return "decimal (Double)";
            case "Date": return "data (Date)";
            case "Timestamp": return "data e hora (Timestamp)";
            default: return t;
        }
    }

    static String traduzir(String msg, Map<String, Ref> refs, String esperado) {
        for (Ref ref : refs.values()) msg = msg.replace(ref.id, "$" + ref.t + "{" + ref.nome + "}");
        String primeira = msg.split("\n")[0];
        Matcher m;
        if ((m = Pattern.compile("incompatible types: (.+?) cannot be converted to (.+)").matcher(primeira)).find()) {
            String de = m.group(1).trim(), para = m.group(2).trim();
            String dica = "";
            if (para.endsWith("Boolean") || para.equals("boolean"))
                dica = " Aqui é preciso uma condição, como $F{X} > 0, $F{X} != null ou $F{X}.equals(\"S\").";
            else if (para.endsWith("String")) dica = " Para virar texto, use String.valueOf(...) ou junte com \"\" + ...";
            else if (de.endsWith("String") && (para.endsWith("Integer") || para.endsWith("BigDecimal") || para.endsWith("Double") || para.endsWith("Long")))
                dica = " Para converter texto em número: new java.math.BigDecimal(texto) ou Integer.valueOf(texto).";
            else if (para.endsWith("BigDecimal")) dica = " Para BigDecimal: new java.math.BigDecimal(valor) ou BigDecimal.valueOf(valor).";
            return "O resultado é " + curto(de) + ", mas aqui é esperado " + curto(para) + "." + dica;
        }
        if ((m = Pattern.compile("bad operand types for binary operator '(.+?)'").matcher(primeira)).find()) {
            String op = m.group(1);
            String tipos = msg.contains("first type") ? " (" + msg.replaceAll("(?s).*first type:\\s*(\\S+).*second type:\\s*(\\S+).*", "$1 e $2") + ")" : "";
            if (msg.contains("BigDecimal"))
                return "BigDecimal não aceita o operador " + op + tipos + ". Use os métodos: a.add(b), a.subtract(b), a.multiply(b), "
                    + "a.divide(b, 2, RoundingMode.HALF_UP); para comparar, a.compareTo(b) > 0.";
            return "O operador " + op + " não funciona com estes tipos" + tipos.replace("java.lang.", "") + ".";
        }
        if ((m = Pattern.compile("bad operand type (.+?) for unary operator '(.+?)'").matcher(primeira)).find())
            return "O operador " + m.group(2) + " não funciona com " + curto(m.group(1)) + ".";
        if (primeira.startsWith("cannot find symbol")) {
            String s = msg.replaceAll("(?s).*symbol:\\s*", "").split("\n")[0].trim();
            if (s.startsWith("method ")) {
                String metodo = s.substring(7);
                String loc = msg.contains("location:") ? msg.replaceAll("(?s).*location:\\s*", "").split("\n")[0].replaceAll("^(class|variable|interface) ", "") : "";
                loc = loc.replaceAll("\\$([FPV])\\{", "\\$$1{");
                return "O método " + metodo + " não existe" + (loc.isEmpty() || loc.contains("ConferenciaJasperLivre") ? "" : " em " + curto(loc.replaceAll(".* of type ", "")))
                    + ". Confira o nome (maiúsculas contam) e os tipos dos valores passados.";
            }
            if (s.startsWith("class ")) return "A classe " + s.substring(6) + " não foi encontrada. Escreva o nome completo (ex.: java.text.DecimalFormat) ou inclua o import nas opções do relatório.";
            if (s.startsWith("variable ")) return "\"" + s.substring(9) + "\" não é conhecido. Texto precisa estar entre aspas; campos são $F{NOME}, parâmetros $P{NOME} e variáveis $V{NOME}.";
            return "Não encontrado: " + s;
        }
        if ((m = Pattern.compile("package (\\S+) does not exist").matcher(primeira)).find())
            return "O pacote " + m.group(1) + " não foi encontrado. Confira o nome completo da classe.";
        if (primeira.contains("incomparable types")) return "Não dá para comparar estes tipos: " + primeira.replaceAll(".*incomparable types:\\s*", "").replace("java.lang.", "") + ".";
        if (primeira.contains("unclosed string literal")) return "Há aspas abertas que não foram fechadas.";
        if (primeira.contains("unclosed character literal")) return "Use aspas duplas para texto: \"A\" em vez de 'A'.";
        if (primeira.matches(".*'\\)' expected.*")) return "Falta fechar um parêntese.";
        if (primeira.matches(".*'\\(' expected.*")) return "Falta abrir um parêntese.";
        if (primeira.contains("illegal start of expression") || primeira.contains("expected")) return "Erro de escrita (sintaxe): " + primeira.replace("expected", "esperado") + ".";
        if ((m = Pattern.compile("unreported exception (\\S+?);").matcher(primeira)).find())
            return "Dentro de uma função -> o Java não deixa passar a falha " + m.group(1).replaceAll(".*\\.", "") + ". Faça essa conta fora dela, ou use um método que não a declare.";
        if (primeira.contains("cannot be dereferenced")) return "Não dá para chamar um método num valor " + primeira.replaceAll(" cannot be dereferenced.*", "") + " (tipo primitivo).";
        if (primeira.contains("possible lossy conversion")) return "Conversão com perda de precisão: " + primeira.replaceAll(".*from\\s*", "de ").replace(" to ", " para ") + ".";
        if (primeira.contains("cannot be applied to")) return "O método recebeu valores de tipo diferente do esperado: " + primeira.replace("java.lang.", "") + ".";
        if (primeira.contains("void")) return "Esta expressão não devolve valor (o método é void).";
        return primeira;
    }

    // ------------------------------------------------------------------ armadilhas (compilam, mas saem erradas)

    private static final class Inspetor extends TreePathScanner<Void, Void> {
        final Trees trees; final CompilationUnitTree u; final Map<String, Ref> porId = new HashMap<>();
        final List<String> traduzidas; final List<String[]> itens; final List<Integer> inicio, fim; final List<List<String[]>> saida; final Resultado r;
        Inspetor(Trees trees, CompilationUnitTree u, Map<String, Ref> refs, List<String> traduzidas, List<String[]> itens,
                 List<Integer> inicio, List<Integer> fim, List<List<String[]>> saida, Resultado r) {
            this.trees = trees; this.u = u; this.traduzidas = traduzidas; this.itens = itens; this.inicio = inicio; this.fim = fim; this.saida = saida; this.r = r;
            for (Ref ref : refs.values()) porId.put(ref.id, ref);
        }

        private int indice(Tree t) {
            long pos = trees.getSourcePositions().getStartPosition(u, t);
            if (pos < 0) return -1;
            long l = u.getLineMap().getLineNumber(pos);
            for (int i = 0; i < inicio.size(); i++) if (l >= inicio.get(i) && l <= fim.get(i)) return i;
            return -1;
        }

        private TypeMirror tipo(Tree t) {
            TreePath p = TreePath.getPath(u, t);
            return p == null ? null : trees.getTypeMirror(p);
        }

        private static String nomeTipo(TypeMirror t) { return t == null ? "" : t.toString(); }

        private void avisar(Tree t, String nivel, String msg) {
            int i = indice(t);
            if (i >= 0 && saida.get(i).stream().noneMatch(x -> x[1].equals(msg))) saida.get(i).add(new String[]{nivel, msg});
        }

        private Ref ref(Tree t) {
            while (t instanceof ParenthesizedTree) t = ((ParenthesizedTree) t).getExpression();
            return t instanceof IdentifierTree ? porId.get(((IdentifierTree) t).getName().toString()) : null;
        }

        private boolean verificaNulo(int i, Ref ref) {
            if (i < 0) return true;
            String e = traduzidas.get(i).replaceAll("\\s+", "");
            return e.contains(ref.id + "==null") || e.contains(ref.id + "!=null") || e.contains("null==" + ref.id) || e.contains("null!=" + ref.id)
                || e.matches(".*(Objects\\.|IS_NULL\\(|ISNULL\\(|IF\\(|isNull|isBlank\\(|isEmpty\\().*" + Pattern.quote(ref.id) + ".*");
        }

        @Override public Void visitVariable(VariableTree v, Void x) {
            String n = v.getName().toString();
            if (n.matches("x\\d+")) {
                int i = Integer.parseInt(n.substring(1));
                TypeMirror t = trees.getTypeMirror(getCurrentPath());
                if (t != null && t.getKind() != TypeKind.ERROR && i < r.tipos.size()) r.tipos.set(i, t.toString());
            }
            return super.visitVariable(v, x);
        }

        @Override public Void visitBinary(BinaryTree b, Void x) {
            TypeMirror a = tipo(b.getLeftOperand()), c = tipo(b.getRightOperand());
            String ta = nomeTipo(a), tc = nomeTipo(c);
            switch (b.getKind()) {
                case EQUAL_TO: case NOT_EQUAL_TO:
                    if ((ta.equals("java.lang.String") && !tc.equals("<nulltype>") && !tc.equals("null"))
                        || (tc.equals("java.lang.String") && !ta.equals("<nulltype>") && !ta.equals("null")))
                        if (!(b.getLeftOperand() instanceof LiteralTree && ((LiteralTree) b.getLeftOperand()).getValue() == null)
                            && !(b.getRightOperand() instanceof LiteralTree && ((LiteralTree) b.getRightOperand()).getValue() == null))
                            avisar(b, "AVISO", "Texto comparado com " + (b.getKind() == Tree.Kind.EQUAL_TO ? "==" : "!=")
                                + ": em Java isso compara a referência, não o conteúdo, e costuma dar falso. Use \"S\".equals($F{X}) "
                                + (b.getKind() == Tree.Kind.EQUAL_TO ? "" : "com ! na frente ") + "(funciona mesmo se o campo vier nulo).");
                    if (ta.matches("java.lang.(Integer|Long|Double|Float|Short)|java.math.BigDecimal") && ta.equals(tc))
                        avisar(b, "AVISO", "Números do tipo " + ta.replaceAll(".*\\.", "") + " comparados com ==: compara o objeto, não o valor "
                            + "(127 == 127 dá verdadeiro, 1000 == 1000 pode dar falso). Use a.equals(b) ou a.compareTo(b) == 0.");
                    break;
                case DIVIDE: {
                    boolean ia = ta.matches("int|long|short|byte|java.lang.(Integer|Long|Short|Byte)"), ic = tc.matches("int|long|short|byte|java.lang.(Integer|Long|Short|Byte)");
                    if (ia && ic) avisar(b, "DICA", "Divisão entre inteiros descarta as casas decimais (7 / 2 = 3). Se precisar das casas, "
                        + "converta antes: new BigDecimal(a).divide(new BigDecimal(b), 2, RoundingMode.HALF_UP).");
                    break;
                }
                case PLUS: {
                    String tr = nomeTipo(tipo(b));
                    if (tr.equals("java.lang.String")) for (ExpressionTree lado : List.of(b.getLeftOperand(), b.getRightOperand())) {
                        Ref ref = ref(lado);
                        if (ref != null && ref.podeSerNulo && !verificaNulo(indice(b), ref))
                            avisar(b, "DICA", "Se $" + ref.t + "{" + ref.nome + "} vier vazio (nulo), aparece a palavra \"null\" no texto. "
                                + "Para evitar: ($" + ref.t + "{" + ref.nome + "} == null ? \"\" : $" + ref.t + "{" + ref.nome + "}).");
                    }
                    break;
                }
                default: break;
            }
            if (b.getKind() != Tree.Kind.PLUS && b.getKind() != Tree.Kind.EQUAL_TO && b.getKind() != Tree.Kind.NOT_EQUAL_TO
                && b.getKind() != Tree.Kind.CONDITIONAL_AND && b.getKind() != Tree.Kind.CONDITIONAL_OR)
                for (ExpressionTree lado : List.of(b.getLeftOperand(), b.getRightOperand())) {
                    Ref ref = ref(lado);
                    if (ref != null && ref.podeSerNulo && ref.tipo.matches("java.lang.(Integer|Long|Double|Float|Short|Boolean)") && !verificaNulo(indice(b), ref))
                        avisar(b, "DICA", "Conta com $" + ref.t + "{" + ref.nome + "}: se ele vier vazio, a conta inteira fica vazia e " + SAI_VAZIO
                            + "Para contar como zero: ($" + ref.t + "{" + ref.nome + "} == null ? 0 : $" + ref.t + "{" + ref.nome + "}).");
                }
            return super.visitBinary(b, x);
        }

        /** O JasperReports engole o NullPointerException: a impressão continua, com a expressão valendo nulo. */
        private static final String SAI_VAZIO = "sai \"null\" no papel (ou em branco, com \"Em branco quando nulo\" marcado). ";

        private String traduzida(Tree t) { int i = indice(t); return i < 0 ? "" : traduzidas.get(i).replaceAll("\\s+", ""); }

        /** Integer.parseInt("") ou new BigDecimal("abc"): diferente do valor vazio, isto derruba o relatório. */
        private void textoComoNumero(Tree t, Ref ref) {
            if (!ref.tipo.equals("java.lang.String") || !ref.podeSerNulo || traduzida(t).matches(".*" + Pattern.quote(ref.id) + "\\.(matches|isEmpty|isBlank|trim\\(\\)\\.(isEmpty|matches))\\(.*")) return;
            avisar(t, "AVISO", "Se $" + ref.t + "{" + ref.nome + "} vier com um texto que não é número (ou sem nada escrito), a impressão para com erro. "
                + "Confira antes: $" + ref.t + "{" + ref.nome + "} != null && $" + ref.t + "{" + ref.nome + "}.matches(\"-?\\\\d+\") ? … : null.");
        }

        @Override public Void visitNewClass(NewClassTree n, Void x) {
            if (n.getArguments().size() == 1 && nomeTipo(tipo(n)).matches("java\\.math\\.Big(Decimal|Integer)|java\\.lang\\.(Integer|Long|Double)") && ref(n.getArguments().get(0)) != null)
                textoComoNumero(n, ref(n.getArguments().get(0)));
            return super.visitNewClass(n, x);
        }

        @Override public Void visitMethodInvocation(MethodInvocationTree mi, Void x) {
            if (mi.getMethodSelect() instanceof MemberSelectTree) {
                MemberSelectTree ms = (MemberSelectTree) mi.getMethodSelect();
                String metodo = ms.getIdentifier().toString();
                String tr = nomeTipo(tipo(ms.getExpression()));
                if (metodo.equals("divide") && tr.equals("java.math.BigDecimal") && mi.getArguments().size() == 1)
                    avisar(mi, "AVISO", "BigDecimal.divide(x) sem casas e arredondamento para a impressão com erro quando a divisão não é exata "
                        + "(ex.: 10 / 3). Use .divide(x, 2, RoundingMode.HALF_UP).");
                List<? extends ExpressionTree> args = mi.getArguments();
                Ref arg = args.isEmpty() ? null : ref(args.get(0));
                if (metodo.equals("format") && args.size() == 1 && tr.matches("java\\.text\\.(Decimal|Number)Format") && arg != null && arg.podeSerNulo && !verificaNulo(indice(mi), arg))
                    avisar(mi, "AVISO", "Se $" + arg.t + "{" + arg.nome + "} vier vazio, a impressão para com erro: o DecimalFormat não aceita valor vazio. "
                        + "Prefira o formato nas Propriedades do campo, ou proteja: ($" + arg.t + "{" + arg.nome + "} == null ? \"\" : …).");
                if (arg != null && ms.getExpression().toString().matches("(java\\.lang\\.)?(Integer|Long|Double|Short|Float)") && metodo.matches("parse\\w+|valueOf")) textoComoNumero(mi, arg);
                if (metodo.equals("substring") && ref(ms.getExpression()) != null && args.stream().anyMatch(a -> a.toString().matches("[1-9]\\d*"))) {
                    Ref s = ref(ms.getExpression());
                    if (!traduzida(mi).contains(s.id + ".length()") && !traduzida(mi).contains(s.id + ".matches("))
                        avisar(mi, "DICA", "Se o texto de $" + s.t + "{" + s.nome + "} for mais curto que o trecho pedido, a impressão para com erro. "
                            + "Se isso puder acontecer, confira o tamanho antes: $" + s.t + "{" + s.nome + "}.length() >= " + args.get(args.size() - 1) + " ? … : $" + s.t + "{" + s.nome + "}.");
                }
                Ref ref = ref(ms.getExpression());
                if (ref != null && ref.podeSerNulo && !metodo.equals("equals") && !verificaNulo(indice(mi), ref)) {
                    String vazio = ref.tipo.equals("java.lang.String") ? "\"\"" : ref.tipo.equals("java.math.BigDecimal") ? "BigDecimal.ZERO" : "null";
                    avisar(mi, "DICA", "$" + ref.t + "{" + ref.nome + "}." + metodo + "(…): se o valor vier vazio, a expressão inteira fica vazia e " + SAI_VAZIO
                        + "Para evitar: ($" + ref.t + "{" + ref.nome + "} == null ? " + vazio + " : $" + ref.t + "{" + ref.nome + "}." + metodo + "(…)).");
                }
            }
            return super.visitMethodInvocation(mi, x);
        }
    }

    // ------------------------------------------------------------------ regras do relatório

    private static void regrasDoRelatorio(Relatorio rel, List<Expressao> exprs, Resultado r) {
        Map<Element, String> tipoDoCampo = new HashMap<>();
        for (int i = 0; i < exprs.size() && i < r.tipos.size(); i++)
            if (exprs.get(i).no.getTagName().equals("textFieldExpression")) tipoDoCampo.put(exprs.get(i).dono, r.tipos.get(i));

        // formato (pattern) que não combina com o tipo do valor
        for (Map.Entry<Element, String> e : tipoDoCampo.entrySet()) {
            String padrao = e.getKey().getAttribute("pattern"), t = e.getValue();
            if (padrao.isEmpty() || t.equals("?")) continue;
            boolean data = padrao.matches(".*[dyHhms].*") && !padrao.matches(".*[#0].*"), numero = padrao.matches(".*[#0].*");
            boolean ehTexto = t.equals("java.lang.String"), ehNum = t.matches("java.lang.(Integer|Long|Double|Float|Short|Number)|java.math.BigDecimal|java.math.BigInteger|int|long|double");
            boolean ehData = t.matches("java.util.Date|java.sql.(Date|Timestamp|Time)");
            String onde = rel.descricao(e.getKey());
            if (ehTexto) r.problemas.add(new Problema(Nivel.AVISO, onde, "O formato \"" + padrao + "\" é ignorado porque o valor é texto (String). "
                + "Mude o tipo do campo para número ou data no painel Dados, ou formate na expressão.", e.getKey()));
            else if (ehNum && data) r.problemas.add(new Problema(Nivel.AVISO, onde, "Formato de data (\"" + padrao + "\") num valor numérico.", e.getKey()));
            else if (ehData && numero) r.problemas.add(new Problema(Nivel.AVISO, onde, "Formato de número (\"" + padrao + "\") num valor de data.", e.getKey()));
        }

        // variáveis: cálculo x tipo
        for (Element v : rel.variaveis()) {
            String calc = v.getAttribute("calculation"), cls = v.getAttribute("class").isEmpty() ? "java.lang.String" : v.getAttribute("class");
            boolean numerica = cls.matches("java.lang.(Integer|Long|Double|Float|Short|Number)|java.math.BigDecimal|java.math.BigInteger");
            String onde = "Variável " + v.getAttribute("name");
            if (calc.matches("Sum|Average|StandardDeviation|Variance") && !numerica)
                r.problemas.add(new Problema(Nivel.ERRO, onde, "O cálculo \"" + calc + "\" precisa de um tipo numérico (BigDecimal, Integer…), mas a variável é "
                    + curto(cls) + ".", null));
            if (calc.matches("Count|DistinctCount") && !numerica)
                r.problemas.add(new Problema(Nivel.ERRO, onde, "Contagem precisa de um tipo numérico (Integer ou Long), mas a variável é " + curto(cls) + ".", null));
            if (!calc.isEmpty() && !calc.matches("Nothing|System|Count|DistinctCount") && filho(v, "variableExpression") == null)
                r.problemas.add(new Problema(Nivel.ERRO, onde, "A variável tem cálculo, mas não tem expressão (o que somar).", null));
            if ("Group".equals(v.getAttribute("resetType")) && rel.grupo(v.getAttribute("resetGroup")) == null)
                r.problemas.add(new Problema(Nivel.ERRO, onde, "Reinicia no grupo \"" + v.getAttribute("resetGroup") + "\", que não existe.", null));
        }

        // totais e "Página X de Y": o momento em que o campo é avaliado
        Map<String, Element> vars = new HashMap<>();
        for (Element v : rel.variaveis()) vars.put(v.getAttribute("name"), v);
        for (Map.Entry<Element, String> e : tipoDoCampo.entrySet()) {
            Element tf = e.getKey();
            String quando = tf.getAttribute("evaluationTime"), expr = conteudo(tf), secao = secaoDe(tf);
            if (!quando.isEmpty() && !quando.equals("Now")) continue;
            if (expr.contains("$V{PAGE_NUMBER}") && expr.matches("(?s).*[\"'](\\s*)(de|of|/)(\\s*)[\"'].*"))
                r.problemas.add(new Problema(Nivel.AVISO, rel.descricao(tf), "\"Página X de Y\" num campo só mostra a página atual nas duas posições. "
                    + "Use dois campos: \"Página \" + $V{PAGE_NUMBER} + \" de\" (avaliar: agora) e \" \" + $V{PAGE_NUMBER} (avaliar: no fim do relatório).", tf));
            Matcher m = Pattern.compile("\\$V\\{([^}]+)\\}").matcher(expr);
            while (m.find()) {
                Element v = vars.get(m.group(1));
                if (v == null || v.getAttribute("calculation").isEmpty() || v.getAttribute("calculation").equals("Nothing")) continue;
                String reset = v.getAttribute("resetType").isEmpty() ? "Report" : v.getAttribute("resetType");
                boolean noComeco = secao.matches("title|pageHeader|columnHeader") || secao.equals("groupHeader");
                if (noComeco && (reset.equals("Report") || reset.equals("Group")))
                    r.problemas.add(new Problema(Nivel.AVISO, rel.descricao(tf), "O total $V{" + m.group(1) + "} está numa seção que é impressa antes dos dados: "
                        + "vai sair vazio ou parcial. Em Propriedades, mude \"Avaliar\" para " + (reset.equals("Group") ? "\"no fim do grupo\"" : "\"no fim do relatório\"") + ".", tf));
            }
        }

        // grupos sem expressão
        for (Element g : rel.grupos())
            if (filho(g, "groupExpression") == null || filho(g, "groupExpression").getTextContent().isBlank())
                r.problemas.add(new Problema(Nivel.AVISO, "Grupo " + g.getAttribute("name"), "O grupo não tem expressão: ele nunca muda, e o cabeçalho sai só uma vez.", null));

        // campos que a consulta não traz
        String sql = rel.consulta();
        List<String> colunas = colunasDoSelect(sql);
        if (!colunas.isEmpty() && !sql.matches("(?is).*select\\s+(distinct\\s+)?\\*.*|.*\\.\\*.*")) {
            Set<String> maiusculas = new HashSet<>();
            for (String c : colunas) maiusculas.add(c.toUpperCase());
            for (Element f : rel.campos())
                if (!maiusculas.contains(f.getAttribute("name").toUpperCase()) && f.getAttribute("name").matches("[A-Za-z_][A-Za-z0-9_]*"))
                    r.problemas.add(new Problema(Nivel.AVISO, "Campo " + f.getAttribute("name"), "Não aparece na lista de colunas do SELECT. "
                        + "Ao rodar, o JasperReports para com \"Unknown column name\" (o nome precisa ser igual ao alias da coluna).", null));
        }
    }
}
