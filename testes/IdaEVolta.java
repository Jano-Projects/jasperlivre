import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import jano.jasperlivre.Comparacao;
import jano.jasperlivre.Designer;
import jano.jasperlivre.Relatorio;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Teste de ida e volta com relatórios reais: os exemplos do próprio JasperReports.
 *
 * Para cada .jrxml: abre no modelo do JasperLivre, grava sem mexer em nada e confere que
 *  1. o XML gravado tem o mesmo conteúdo do original (elementos, atributos, textos e expressões);
 *  2. gravar de novo dá exatamente o mesmo texto (a gravação é estável);
 *  3. a comparação de versões do editor não vê diferença entre o original e o gravado;
 *  4. editar todos os elementos num passo e desfazer volta exatamente ao gravado (e refazer/desfazer também);
 *  5. o que a interface usa ao abrir (seções, elementos, campos, estilos… e o desenho da folha) não dá erro;
 *  6. com o JasperReports no classpath: o JasperReports lê os dois e chega ao mesmo relatório
 *     (o JRXML que ele mesmo escreve é igual) e, se o original compila, o gravado também compila.
 *
 * Relatórios do formato 7 são abertos traduzidos para o formato 6 (Formato7) e gravados de volta no 7: as
 * mesmas conferências valem para eles, e o JasperReports 6 (quando presente) tem de aceitar a tradução.
 *
 * Uso: java -cp "jasperlivre.jar:classes[:jars do JasperReports]" IdaEVolta [--sem-compilar] pasta-ou-arquivo…
 */
public class IdaEVolta {

    private static int falhas, total, compilados, lidosPeloJr, pulados, formato7, soXml, traducoesLidas;
    private static final List<String> erros = new ArrayList<>();
    private static boolean compilar = true;
    private static Method carregar, escrever, compilarRelatorio;

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        List<Path> arquivos = new ArrayList<>();
        for (String a : args) {
            if (a.equals("--sem-compilar")) { compilar = false; continue; }
            Path p = Path.of(a);
            if (Files.isDirectory(p)) try (Stream<Path> s = Files.walk(p)) {
                s.filter(f -> f.toString().endsWith(".jrxml")).sorted().forEach(arquivos::add);
            } else arquivos.add(p);
        }
        if (arquivos.isEmpty()) { System.out.println("Nenhum .jrxml para testar."); System.exit(2); }
        prepararJasperReports();

        for (Path p : arquivos) testar(p);

        System.out.println();
        for (String e : erros) System.out.println("  ✘ " + e);
        System.out.println(total + " relatórios · " + (total - falhas) + " ok · " + falhas + " com falha"
            + (pulados > 0 ? " · " + pulados + " pulados (não são relatórios)" : "")
            + (formato7 > 0 ? " · " + formato7 + " no formato 7 (" + (formato7 - soXml) + " no designer, " + soXml + " só pela aba XML"
                + (carregar != null ? ", " + traducoesLidas + " traduções aceitas pelo JasperReports 6" : "") + ")" : "")
            + (carregar == null ? " · sem o JasperReports no classpath (só ida e volta do XML)"
                : " · " + lidosPeloJr + " conferidos pelo JasperReports · " + compilados + " compilados"));
        System.exit(falhas == 0 ? 0 : 1);
    }

    private static void testar(Path p) {
        Path pai = p.getParent(), avo = pai == null ? null : pai.getParent();
        String nome = (avo != null && pai.getFileName().toString().equals("reports") ? avo.getFileName() + "/" : "")
            + (pai == null ? "" : pai.getFileName() + "/") + p.getFileName();
        String original;
        try {
            original = Files.readString(p, StandardCharsets.UTF_8);
            if (!original.contains("<jasperReport")) { pulados++; return; }
        } catch (Exception e) { pulados++; return; }
        total++;
        List<String> problemas = new ArrayList<>();
        try {
            Relatorio r = new Relatorio(original);
            if (r.formato7()) { formato7++; if (r.soXml() != null) soXml++; }
            exercitarModelo(r, problemas);
            String salvo = r.texto();
            String diferenca = diferenca(documento(original).getDocumentElement(), documento(salvo).getDocumentElement(), "");
            if (diferenca != null) problemas.add("o XML gravado mudou: " + diferenca);
            if (!new Relatorio(salvo).texto().equals(salvo)) problemas.add("gravar de novo muda o texto");
            if (r.soXml() == null) editarEDesfazer(r, salvo, problemas);
            if (carregar != null && r.formato7() && r.soXml() == null) {
                try { ler(r.xml()); traducoesLidas++; }
                catch (Throwable e) { problemas.add("o JasperReports 6 não aceita a tradução para o formato 6: " + causa(e)); }
            }
            List<Comparacao.Mudanca> mudancas = Comparacao.comparar(new Relatorio(original), new Relatorio(salvo));
            if (!mudancas.isEmpty()) problemas.add("a comparação vê " + mudancas.size() + " mudança(s): " + mudancas.get(0));
            if (carregar != null && !r.formato7()) conferirNoJasperReports(p, original, salvo, problemas);
        } catch (Throwable e) {
            problemas.add("erro: " + e);
        }
        if (problemas.isEmpty()) System.out.println("  ✓ " + nome);
        else {
            falhas++;
            System.out.println("  ✘ " + nome);
            for (String pr : problemas) { System.out.println("      " + pr); erros.add(nome + ": " + pr); }
        }
    }

    /** O que a janela consulta ao abrir um relatório: nada disso pode lançar exceção. */
    private static void exercitarModelo(Relatorio r, List<String> problemas) {
        try {
            r.versaoDeclarada(r.xml());
            r.campos(); r.parametros(); r.variaveis(); r.grupos(); r.estilos(); r.conjuntos();
            if (r.soXml() == null) {
                for (Relatorio.Faixa f : r.faixas()) Relatorio.elementos(f.banda);
                r.larguraPagina(); r.alturaPagina(); r.larguraColuna();
                Designer d = new Designer();
                d.setFont(new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 12)); // sem janela, não herda a fonte
                d.setRelatorio(r);
                Dimension t = d.getPreferredSize();
                int w = Math.max(1, Math.min(t.width, 4000)), h = Math.max(1, Math.min(t.height, 8000));
                d.setSize(w, h);
                BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                d.paint(g);
                g.dispose();
            }
        } catch (Throwable e) {
            StackTraceElement onde = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
            problemas.add("erro ao abrir no editor: " + e + (onde == null ? "" : " em " + onde));
        }
    }

    /** Move todos os elementos 1 ponto para a direita num passo só; desfazer tem de voltar ao texto gravado. */
    private static void editarEDesfazer(Relatorio r, String salvo, List<String> problemas) {
        List<Element> todos = new ArrayList<>();
        for (Relatorio.Faixa f : r.faixas()) todos.addAll(Relatorio.elementos(f.banda));
        if (todos.isEmpty()) return;
        r.emUmPasso(() -> {
            for (Element el : todos) {
                Element re = Relatorio.reportElement(el);
                r.definirAtributo(re, "x", String.valueOf(Integer.parseInt(re.getAttribute("x").isEmpty() ? "0" : re.getAttribute("x")) + 1), null);
            }
            return null;
        });
        String editado = r.texto();
        if (editado.equals(salvo)) { problemas.add("mover os elementos não mudou o XML"); return; }
        if (r.formato7()) {
            // no formato 7, cada elemento movido tem de sair com x + 1 (inclusive gráficos, tabelas e componentes)
            int antes = contarX(salvo), depois = contarX(editado);
            if (depois != antes + todos.size()) problemas.add("mover os elementos mudou a soma das posições de " + antes + " para " + depois + " (esperado " + antes + " + " + todos.size() + ")");
        }
        r.desfazer();
        if (!r.texto().equals(salvo)) { problemas.add("desfazer a edição não volta ao XML gravado"); return; }
        r.refazer();
        if (!r.texto().equals(editado)) { problemas.add("refazer não repete a edição"); return; }
        r.desfazer();
        if (!r.texto().equals(salvo)) problemas.add("desfazer depois de refazer não volta ao XML gravado");
    }

    /** Soma dos x dos &lt;element&gt; de primeiro nível em cada banda do formato 7 (para conferir o "mover"). */
    private static int contarX(String xml) {
        try {
            Document d = documento(xml);
            int soma = 0;
            org.w3c.dom.NodeList l = d.getElementsByTagName("element");
            for (int i = 0; i < l.getLength(); i++) {
                Element e = (Element) l.item(i);
                if (e.getAttribute("kind").equals("elementGroup")) continue;
                soma += e.getAttribute("x").isEmpty() ? 0 : (int) Math.round(Double.parseDouble(e.getAttribute("x")));
            }
            return soma;
        } catch (Exception e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ comparação do XML

    private static Document documento(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        f.setNamespaceAware(false);
        f.setCoalescing(true); // CDATA e texto comum valem o mesmo
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /** Primeira diferença entre dois elementos (nome, atributos, filhos e texto), ou null se iguais. */
    private static String diferenca(Element a, Element b, String caminho) {
        String aqui = caminho + "/" + a.getTagName();
        if (!a.getTagName().equals(b.getTagName())) return aqui + ": virou <" + b.getTagName() + ">";
        TreeMap<String, String> atA = atributos(a), atB = atributos(b);
        if (a.getTagName().equals("element") && !a.getAttribute("kind").equals("elementGroup"))
            for (String xy : new String[]{"x", "y"}) { atA.putIfAbsent(xy, "0"); atB.putIfAbsent(xy, "0"); } // o formato 7 pode omitir x="0"
        if (!atA.equals(atB)) return aqui + ": atributos " + atA + " → " + atB;
        List<Element> fa = filhos(a), fb = filhos(b);
        if (fa.isEmpty() && fb.isEmpty()) {
            String ta = a.getTextContent(), tb = b.getTextContent();
            if (!ta.equals(tb)) return aqui + ": texto «" + resumo(ta) + "» → «" + resumo(tb) + "»";
            return null;
        }
        if (fa.size() != fb.size()) return aqui + ": " + fa.size() + " filhos → " + fb.size();
        for (int i = 0; i < fa.size(); i++) {
            String d = diferenca(fa.get(i), fb.get(i), aqui);
            if (d != null) return d;
        }
        return null;
    }

    private static TreeMap<String, String> atributos(Element e) {
        TreeMap<String, String> m = new TreeMap<>();
        NamedNodeMap at = e.getAttributes();
        for (int i = 0; i < at.getLength(); i++) m.put(at.item(i).getNodeName(), at.item(i).getNodeValue());
        return m;
    }

    private static List<Element> filhos(Element e) {
        List<Element> l = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) l.add((Element) n);
        return l;
    }

    private static String resumo(String s) {
        s = s.replace("\n", "⏎").replace("\t", "⇥");
        return s.length() > 60 ? s.substring(0, 57) + "…" : s;
    }

    // ------------------------------------------------------------------ JasperReports (opcional)

    private static void prepararJasperReports() {
        try {
            Class<?> loader = Class.forName("net.sf.jasperreports.engine.xml.JRXmlLoader");
            Class<?> design = Class.forName("net.sf.jasperreports.engine.design.JasperDesign");
            Class<?> writer = Class.forName("net.sf.jasperreports.engine.xml.JRXmlWriter");
            Class<?> manager = Class.forName("net.sf.jasperreports.engine.JasperCompileManager");
            carregar = loader.getMethod("load", InputStream.class);
            escrever = writer.getMethod("writeReport", Class.forName("net.sf.jasperreports.engine.JRReport"), String.class);
            compilarRelatorio = manager.getMethod("compileReport", design);
        } catch (Throwable e) {
            carregar = null;
        }
    }

    private static Object ler(String xml) throws Exception {
        return carregar.invoke(null, new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * O JasperReports lê os dois arquivos e reescreve cada um no seu próprio JRXML: se o JasperLivre
     * tivesse perdido ou trocado algo, os dois textos seriam diferentes.
     */
    private static void conferirNoJasperReports(Path p, String original, String salvo, List<String> problemas) {
        Object dOriginal;
        try {
            dOriginal = ler(original);
        } catch (Throwable e) {
            return; // o próprio JasperReports desta versão não lê o original: nada a comparar
        }
        Object dSalvo;
        try {
            dSalvo = ler(salvo);
        } catch (Throwable e) {
            problemas.add("o JasperReports lê o original mas não o gravado: " + causa(e));
            return;
        }
        try {
            // uuid: o JasperReports sorteia um para quem não tem (a igualdade dos uuid já foi conferida no XML)
            String a = semUuid((String) escrever.invoke(null, dOriginal, "UTF-8")), b = semUuid((String) escrever.invoke(null, dSalvo, "UTF-8"));
            lidosPeloJr++;
            if (!a.equals(b)) problemas.add("o JasperReports vê outro relatório depois de gravar: " + primeiraLinhaDiferente(a, b));
        } catch (Throwable e) {
            problemas.add("o JasperReports não reescreveu o relatório: " + causa(e));
            return;
        }
        if (!compilar) return;
        try {
            compilarRelatorio.invoke(null, dOriginal);
        } catch (Throwable e) {
            return; // o original depende de classes do exemplo (scriptlets, fontes…): não compila aqui
        }
        try {
            compilarRelatorio.invoke(null, dSalvo);
            compilados++;
        } catch (Throwable e) {
            problemas.add("o original compila mas o gravado não: " + causa(e));
        }
    }

    private static String semUuid(String xml) { return xml.replaceAll(" uuid=\"[^\"]*\"", ""); }

    private static String causa(Throwable e) {
        while ((e instanceof java.lang.reflect.InvocationTargetException || e.getCause() != null) && e.getCause() != null && e.getCause() != e) e = e.getCause();
        String m = String.valueOf(e.getMessage());
        return e.getClass().getSimpleName() + ": " + (m.length() > 160 ? m.substring(0, 157) + "…" : m);
    }

    private static String primeiraLinhaDiferente(String a, String b) {
        String[] la = a.split("\n"), lb = b.split("\n");
        for (int i = 0; i < Math.min(la.length, lb.length); i++)
            if (!la[i].equals(lb[i])) return "linha " + (i + 1) + ": «" + resumo(la[i].trim()) + "» → «" + resumo(lb[i].trim()) + "»";
        return la.length + " linhas → " + lb.length;
    }
}
