package jano.jasperlivre;

import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Modelo do relatório: envolve o DOM do .jrxml e oferece operações de alto nível + desfazer/refazer. */
public class Relatorio extends RelatorioGraficos {

    public Relatorio(String xml) throws Exception { abrir(parse(xml)); }

    // ------------------------------------------------------------------ sub-relatórios integrados

    /** Pasta do arquivo deste relatório (null se ainda não foi salvo): é onde se procuram os sub-relatórios. */
    java.nio.file.Path pasta;
    public void definirPasta(java.nio.file.Path p) { pasta = p; }
    public java.nio.file.Path pasta() { return pasta; }

    /** O .jrxml do sub-relatório na pasta deste relatório (nome do .jasper da expressão), ou null. */
    public java.nio.file.Path jrxmlDoSubrelatorio(Element sub) {
        String arq = arquivoSubrelatorio(sub);
        if (arq == null || pasta == null) return null;
        String base = arq.replaceAll("(?i)\\.(jasper|jrxml)$", "");
        java.nio.file.Path exato = pasta.resolve(base + ".jrxml");
        if (java.nio.file.Files.exists(exato)) return exato;
        try (java.util.stream.Stream<java.nio.file.Path> st = java.nio.file.Files.list(pasta)) {
            return st.filter(p -> p.getFileName().toString().equalsIgnoreCase(base + ".jrxml")).findFirst().orElse(null);
        } catch (Exception e) { return null; }
    }

    static final Map<java.nio.file.Path, Object[]> CACHE_SUBS = new HashMap<>();

    /** O sub-relatório lido do .jrxml (guardado enquanto o arquivo não mudar), ou null. */
    public Relatorio subrelatorio(Element sub) {
        java.nio.file.Path p = jrxmlDoSubrelatorio(sub);
        if (p == null) return null;
        try {
            long t = java.nio.file.Files.getLastModifiedTime(p).toMillis();
            Object[] c = CACHE_SUBS.get(p);
            if (c != null && (Long) c[0] == t) return (Relatorio) c[1];
            Relatorio r = new Relatorio(lerArquivo(p));
            r.definirPasta(p.getParent());
            CACHE_SUBS.put(p, new Object[]{t, r});
            return r;
        } catch (Exception e) { return null; }
    }

    /** Valores devolvidos pelo sub-relatório: {variável do sub-relatório, variável do relatório, cálculo}. */
    public static List<String[]> retornosDoSubrelatorio(Element sub) {
        List<String[]> l = new ArrayList<>();
        for (Element r : filhos(sub, "returnValue")) l.add(new String[]{r.getAttribute("subreportVariable"), r.getAttribute("toVariable"), r.getAttribute("calculation")});
        return l;
    }

    public void adicionarRetornoDoSubrelatorio(Element sub, String de, String para) {
        antesDeAlterar(null);
        Element r = criar("returnValue");
        r.setAttribute("subreportVariable", de);
        r.setAttribute("toVariable", para);
        sub.insertBefore(r, filho(sub, "subreportExpression"));
        alterado();
    }

    public void removerRetornoDoSubrelatorio(Element sub, int indice) {
        List<Element> rs = filhos(sub, "returnValue");
        if (indice < 0 || indice >= rs.size()) return;
        antesDeAlterar(null);
        sub.removeChild(rs.get(indice));
        alterado();
    }

    /** Classe de uma expressão simples ($F{X}, $P{X}, $V{X}) no conjunto onde ela é avaliada; senão Object. */
    public static String classeDaExpressao(Element contexto, String expressao) {
        Matcher m = Pattern.compile("\\s*\\$([FPV])\\{([^}]*)\\}\\s*").matcher(expressao == null ? "" : expressao);
        if (!m.matches()) return expressao != null && expressao.trim().startsWith("\"") ? "java.lang.String" : "java.lang.Object";
        String tag = m.group(1).equals("F") ? "field" : m.group(1).equals("P") ? "parameter" : "variable";
        for (Element e : filhos(datasetDe(contexto), tag)) if (e.getAttribute("name").equals(m.group(2))) return classeOu(e, "java.lang.String");
        if (tag.equals("parameter") && m.group(2).equals("REPORT_CONNECTION")) return "java.sql.Connection";
        return "java.lang.Object";
    }

    /**
     * Cria o .jrxml de um sub-relatório que ainda não existe, ao lado deste relatório, com os parâmetros que a caixa já passa.
     * Devolve o caminho criado.
     */
    public java.nio.file.Path criarArquivoDoSubrelatorio(Element sub) throws java.io.IOException {
        String arq = arquivoSubrelatorio(sub);
        if (arq == null || pasta == null) throw new java.io.IOException("O sub-relatório precisa de um nome de arquivo fixo e o relatório precisa estar salvo.");
        String base = arq.replaceAll("(?i)\\.(jasper|jrxml)$", "");
        java.nio.file.Path destino = pasta.resolve(base + ".jrxml");
        if (java.nio.file.Files.exists(destino)) throw new java.io.IOException(destino.getFileName() + " já existe.");
        List<String[]> params = new ArrayList<>();
        for (String[] p : parametrosSubrelatorio(sub)) params.add(new String[]{p[0], classeDaExpressao(sub, p[1])});
        java.nio.file.Files.writeString(destino, modeloSubrelatorio(base.replaceAll("[^A-Za-z0-9_]", "_"), Math.max(50, num(reportElement(sub), "width", 200)), params), StandardCharsets.UTF_8);
        return destino;
    }

    /** Passa ao sub-relatório os parâmetros que ele declara e que este relatório também tem (mesmo nome). Devolve os nomes. */
    public List<String> passarParametrosIguais(Element sub, Relatorio filho) {
        List<String> feitos = new ArrayList<>();
        Set<String> ja = new HashSet<>();
        for (String[] p : parametrosSubrelatorio(sub)) ja.add(p[0]);
        Element ds = datasetDe(sub);
        for (Element p : filho.parametros()) {
            String n = p.getAttribute("name");
            if (ja.contains(n) || n.equals("SUBREPORT_DIR")) continue;
            if (existe(ds, "parameter", n)) { novoParametroSubrelatorio(sub, n, "$P{" + n + "}"); feitos.add(n); }
            else if (existe(ds, "field", n)) { novoParametroSubrelatorio(sub, n, "$F{" + n + "}"); feitos.add(n); }
        }
        return feitos;
    }

    /** Parâmetros do sub-relatório: acrescenta um (na posição exigida pelo schema). */
    public void novoParametroSubrelatorio(Element sub, String nome, String expressao) {
        antesDeAlterar(null);
        Element p = criar("subreportParameter");
        p.setAttribute("name", nome);
        p.appendChild(expressaoNova("subreportParameterExpression", expressao));
        Node ref = null;
        for (Element f : filhos(sub, null))
            if (f.getTagName().matches("connectionExpression|dataSourceExpression|returnValue|subreportExpression")) { ref = f; break; }
        sub.insertBefore(p, ref);
        alterado();
    }

    public void removerParametroSubrelatorio(Element sub, String nome) {
        for (Element p : filhos(sub, "subreportParameter"))
            if (p.getAttribute("name").equals(nome)) { antesDeAlterar(null); sub.removeChild(p); alterado(); return; }
    }

    public void excluir(Element el) {
        antesDeAlterar(null);
        el.getParentNode().removeChild(el);
        alterado();
    }

    public Element duplicar(Element el) {
        antesDeAlterar(null);
        Element c = (Element) el.cloneNode(true);
        Element re = reportElement(c);
        NodeList copias = c.getElementsByTagName("reportElement");
        for (int i = 0; i < copias.getLength(); i++) ((Element) copias.item(i)).setAttribute("uuid", java.util.UUID.randomUUID().toString());
        re.setAttribute("x", "" + (num(re, "x", 0) + 10));
        re.setAttribute("y", "" + (num(re, "y", 0) + 10));
        el.getParentNode().insertBefore(c, el.getNextSibling());
        caberNaCelula(c);
        ajustarContainers((Element) c.getParentNode());
        alterado();
        return c;
    }

    /** Numa célula, o elemento não pode passar da borda (o JasperReports recusa): volta para dentro o quanto for preciso. */
    static void caberNaCelula(Element el) {
        Element celula = (Element) el.getParentNode(), re = reportElement(el);
        boolean deGrupo = local(celula).equals("cell");   // <column><groupHeader><cell>
        if (!deGrupo && !ehCelula(celula)) return;
        int w, h;
        if (celula.getTagName().equals("cellContents")) {
            w = h = -1;
            for (Object[] c : celulasDaCruzada(tabelaDaCelula(celula))) if (c[0] == celula) { w = (Integer) c[3]; h = (Integer) c[4]; }
        } else { w = num((Element) (deGrupo ? celula.getParentNode() : celula).getParentNode(), "width", 0); h = num(celula, "height", 0); }
        int livreW = w - Layout.padding(celula, "left") - Layout.padding(celula, "right"), livreH = h - Layout.padding(celula, "top") - Layout.padding(celula, "bottom");
        re.setAttribute("x", "" + Math.max(0, Math.min(num(re, "x", 0), livreW - num(re, "width", 0))));
        re.setAttribute("y", "" + Math.max(0, Math.min(num(re, "y", 0), livreH - num(re, "height", 0))));
    }

    public void definirConteudo(Element el, String valor) {
        String tag = el.getTagName().equals("staticText") ? "text" : "textFieldExpression";
        antesDeAlterar("conteudo" + System.identityHashCode(el));
        Element c = filho(el, tag);
        if (c == null) { c = criar(tag); el.appendChild(c); }
        while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
        c.appendChild(doc.createCDATASection(valor));
        alterado();
    }

    public static Element fonte(Element el) { return filho(filho(el, "textElement"), "font"); }

    public void definirFonte(Element el, String attr, String valor) {
        antesDeAlterar("fonte" + attr + System.identityHashCode(el));
        Element te = textElement(el, true);
        Element f = filho(te, "font");
        if (f == null) { f = criar("font"); te.insertBefore(f, te.getFirstChild()); }
        if (valor == null) f.removeAttribute(attr); else f.setAttribute(attr, valor);
        alterado();
    }

    public void definirAlinhamento(Element el, String alinhamento) {
        antesDeAlterar(null);
        textElement(el, true).setAttribute("textAlignment", alinhamento);
        alterado();
    }

    /** Altera um atributo do próprio elemento (ex.: pattern) ou do reportElement. */
    public void definirAtributo(Element alvo, String attr, String valor, String chave) {
        antesDeAlterar(chave);
        if (valor == null || valor.isEmpty()) alvo.removeAttribute(attr); else alvo.setAttribute(attr, valor);
        alterado();
    }

    /** Onde a borda (box) mora: no próprio elemento, no chart dos gráficos, ou null (linhas, sub-relatórios, códigos de barras… não têm). */
    static Element donoDaBorda(Element el) {
        if (el.getTagName().endsWith("Chart")) return filho(el, "chart");
        return el.getTagName().matches("staticText|textField|image|frame") ? el : null;
    }

    public static boolean aceitaBorda(Element el) { return donoDaBorda(el) != null; }

    public void definirBorda(Element elemento, boolean ligada) {
        Element el = donoDaBorda(elemento);
        if (el == null) return;
        antesDeAlterar(null);
        Element box = filho(el, "box");
        if (!ligada) { if (box != null) el.removeChild(box); }
        else if (box == null) {
            box = criar("box");
            Element pen = criar("pen"); pen.setAttribute("lineWidth", "0.5");
            box.appendChild(pen);
            el.insertBefore(box, reportElement(el).getNextSibling());
        }
        alterado();
    }

    public static boolean temBorda(Element el) {
        Element box = filho(donoDaBorda(el) == null ? el : donoDaBorda(el), "box");
        if (box == null) return false;
        for (Element p : filhos(box, null)) if (num(p, "lineWidth", 0) > 0 || p.getAttribute("lineWidth").matches("0\\.[1-9].*")) return true;
        return false;
    }

    /** Move um elemento para outra banda, mantendo a posição visual. */
    public void moverParaBanda(Element el, Element novaBanda, int novoY) {
        moverPara(el, novaBanda, Relatorio.num(reportElement(el), "x", 0), novoY);
    }

    /** Move um elemento para uma banda ou moldura (sem registrar desfazer: quem chama registra). */
    public void moverPara(Element el, Element container, int x, int y) {
        container = interior(container);
        if (container == el || contem(el, container)) return;
        Element antigo = (Element) el.getParentNode();
        Element re = reportElement(el);
        re.setAttribute("x", "" + Math.max(0, x));
        re.setAttribute("y", "" + Math.max(0, y));
        container.appendChild(el);
        ajustarContainers(container);
        if (antigo != null) ajustarContainers(antigo);
    }

    /** Um elemento (moldura) contém outro, em qualquer nível? */
    public static boolean contem(Element pai, Element outro) {
        for (Node n = outro; n != null; n = n.getParentNode()) if (n == pai) return true;
        return false;
    }


    // ------------------------------------------------------------------ alinhar

    /**
     * Alinha ou iguala vários elementos em relação ao último (o de referência).
     * origem: posição absoluta (em pontos) da banda ou moldura de cada elemento, para alinhar
     * elementos que estão em containers diferentes.
     * Modos: esquerda, centro, direita, topo, meio, base, largura, altura, tamanho, distribuirH, distribuirV.
     */
    public void alinhar(List<Element> els, String modo, java.util.function.Function<Element, int[]> origem) {
        if (els.size() < 2 && !modo.startsWith("distribuir")) return;
        if (modo.startsWith("distribuir") && els.size() < 3) return;
        antesDeAlterar(null);
        Element ref = els.get(els.size() - 1);
        int[] o = origem.apply(ref);
        Element rr = reportElement(ref);
        int rx = o[0] + num(rr, "x", 0), ry = o[1] + num(rr, "y", 0), rw = num(rr, "width", 0), rh = num(rr, "height", 0);
        if (modo.startsWith("distribuir")) {
            boolean h = modo.equals("distribuirH");
            List<Element> ord = new ArrayList<>(els);
            ord.sort(Comparator.comparingInt(e -> origem.apply(e)[h ? 0 : 1] + num(reportElement(e), h ? "x" : "y", 0)));
            int ini = pos(ord.get(0), h, origem), fim = pos(ord.get(ord.size() - 1), h, origem) + num(reportElement(ord.get(ord.size() - 1)), h ? "width" : "height", 0);
            int total = 0;
            for (Element e : ord) total += num(reportElement(e), h ? "width" : "height", 0);
            double espaco = (fim - ini - total) / (double) (ord.size() - 1), atual = ini;
            for (Element e : ord) {
                int[] oe = origem.apply(e);
                reportElement(e).setAttribute(h ? "x" : "y", "" + Math.max(0, (int) Math.round(atual) - (h ? oe[0] : oe[1])));
                atual += num(reportElement(e), h ? "width" : "height", 0) + espaco;
            }
        } else {
            for (Element e : els) {
                if (e == ref) continue;
                Element re = reportElement(e);
                int[] oe = origem.apply(e);
                int w = num(re, "width", 0), hh = num(re, "height", 0);
                switch (modo) {
                    case "esquerda": re.setAttribute("x", "" + Math.max(0, rx - oe[0])); break;
                    case "direita": re.setAttribute("x", "" + Math.max(0, rx + rw - w - oe[0])); break;
                    case "centro": re.setAttribute("x", "" + Math.max(0, rx + rw / 2 - w / 2 - oe[0])); break;
                    case "topo": re.setAttribute("y", "" + Math.max(0, ry - oe[1])); break;
                    case "base": re.setAttribute("y", "" + Math.max(0, ry + rh - hh - oe[1])); break;
                    case "meio": re.setAttribute("y", "" + Math.max(0, ry + rh / 2 - hh / 2 - oe[1])); break;
                    case "largura": re.setAttribute("width", "" + rw); break;
                    case "altura": re.setAttribute("height", "" + rh); break;
                    case "tamanho": re.setAttribute("width", "" + rw); re.setAttribute("height", "" + rh); break;
                    default: break;
                }
            }
        }
        for (Element e : els) ajustarContainers((Element) e.getParentNode());
        alterado();
    }

    static int pos(Element e, boolean h, java.util.function.Function<Element, int[]> origem) {
        return origem.apply(e)[h ? 0 : 1] + num(reportElement(e), h ? "x" : "y", 0);
    }


    // ------------------------------------------------------------------ copiar e colar

    static final String MARCA_TRANSFERENCIA = "<!-- JasperLivre: elementos -->";

    /**
     * Texto para a área de transferência: os elementos e as declarações dos campos e parâmetros
     * que as expressões deles usam, para que colar em outro relatório já crie o que falta.
     */
    public String paraTransferencia(List<Element> els) {
        StringBuilder sb = new StringBuilder(MARCA_TRANSFERENCIA + "\n<transferencia xmlns:jr=\"" + NS_COMPONENTES
            + "\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n");
        StringBuilder texto = new StringBuilder();
        for (Element e : els) { String x = serializar(e); texto.append(x); }
        Set<String> usados = new LinkedHashSet<>();
        Matcher m = Pattern.compile("\\$([FP])\\{([^}]+)\\}").matcher(texto);
        while (m.find()) usados.add(m.group(1) + m.group(2));
        for (Element f : campos()) if (usados.contains("F" + f.getAttribute("name"))) sb.append(serializar(f));
        for (Element p : parametros()) if (usados.contains("P" + p.getAttribute("name"))) sb.append(serializar(p));
        sb.append("<elementos>").append(texto).append("</elementos>\n</transferencia>\n");
        return sb.toString();
    }

    static String serializar(Element original) {
        try {
            // prefixos declarados lá em cima no relatório (xsi:, jr:) acompanham o pedaço: sem eles, copiar um mapa falha
            Element e = (Element) original.cloneNode(true);
            for (Node n = original.getParentNode(); n instanceof Element; n = n.getParentNode()) {
                org.w3c.dom.NamedNodeMap as = n.getAttributes();
                for (int i = 0; i < as.getLength(); i++) {
                    Node a = as.item(i);
                    if (a.getNodeName().startsWith("xmlns:") && !e.hasAttribute(a.getNodeName()) && usaPrefixo(e, a.getNodeName().substring(6) + ":"))
                        e.setAttribute(a.getNodeName(), a.getNodeValue());
                }
            }
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(e), new StreamResult(w));
            return w.toString();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean usaPrefixo(Element e, String prefixo) {
        if (e.getTagName().startsWith(prefixo)) return true;
        for (int i = 0; i < e.getAttributes().getLength(); i++) if (e.getAttributes().item(i).getNodeName().startsWith(prefixo)) return true;
        for (Element f : filhos(e, null)) if (usaPrefixo(f, prefixo)) return true;
        return false;
    }

    public static boolean ehTransferencia(String texto) { return texto != null && texto.startsWith(MARCA_TRANSFERENCIA); }

    /**
     * Cola os elementos da área de transferência no container, deslocados (dx, dy).
     * Cria os campos e parâmetros que faltarem. Devolve os elementos colados.
     */
    public List<Element> colar(String texto, Element container, int dx, int dy) throws Exception {
        List<Element> novos = new ArrayList<>();
        if (!ehTransferencia(texto)) return novos;
        Document t = Xml.leitorSemDoctype().parse(new ByteArrayInputStream(   // o texto vem de fora do editor
            texto.substring(MARCA_TRANSFERENCIA.length()).trim().getBytes(StandardCharsets.UTF_8)));
        antesDeAlterar(null);
        for (Element d : filhos(t.getDocumentElement(), null)) {
            if (d.getTagName().equals("field") || d.getTagName().equals("parameter")) {
                if (!existe(d.getTagName(), d.getAttribute("name"))) inserirOrdenado(raiz(), (Element) doc.importNode(d, true), ORDEM_RAIZ);
            }
        }
        Element lista = filho(t.getDocumentElement(), "elementos");
        for (Element e : filhos(lista, null)) {
            Element novo = (Element) doc.importNode(e, true);
            NodeList res = novo.getElementsByTagName("reportElement");
            for (int i = 0; i < res.getLength(); i++) ((Element) res.item(i)).setAttribute("uuid", java.util.UUID.randomUUID().toString());
            Element re = reportElement(novo);
            re.setAttribute("x", "" + Math.max(0, num(re, "x", 0) + dx));
            re.setAttribute("y", "" + Math.max(0, num(re, "y", 0) + dy));
            container.appendChild(novo);
            caberNaCelula(novo);
            novos.add(novo);
        }
        ajustarContainers(container);
        alterado();
        return novos;
    }


    // ------------------------------------------------------------------ prévia

    /** Versão "legível" de uma expressão, usada na prévia da página. */
    public static String textoPrevia(Element el, int linha) {
        if (el.getTagName().equals("staticText")) return conteudo(el);
        String s = FormulaSimples.soJava(conteudo(el)).trim();
        s = s.replace("$V{PAGE_NUMBER}", "1").replace("$V{REPORT_COUNT}", "" + linha).replace("$V{PAGE_COUNT}", "" + linha);
        s = s.replaceAll("new\\s+java\\.util\\.Date\\(\\)", "30/11/2026");
        s = s.replaceAll("\\$[FPV]\\{([^}]+)\\}", "‹$1›");
        s = s.replaceAll("\"\\s*\\+\\s*|\\s*\\+\\s*\"", "").replace("\"", "");
        return s;
    }

    /** Sub-relatório novo (sem margens, na largura da caixa), com os parâmetros indicados: {nome, classe}. */
    public static String modeloSubrelatorio(String nome, int largura, List<String[]> parametros) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
            + "xsi:schemaLocation=\"http://jasperreports.sourceforge.net/jasperreports http://jasperreports.sourceforge.net/xsd/jasperreport.xsd\" "
            + "name=\"" + nome + "\" pageWidth=\"" + largura + "\" pageHeight=\"842\" columnWidth=\"" + largura + "\" "
            + "leftMargin=\"0\" rightMargin=\"0\" topMargin=\"0\" bottomMargin=\"0\" uuid=\"" + java.util.UUID.randomUUID() + "\">\n");
        for (String[] p : parametros) sb.append("<parameter name=\"").append(p[0]).append("\" class=\"").append(p[1]).append("\"/>\n");
        sb.append("<field name=\"NOME\" class=\"java.lang.String\"/>\n");
        sb.append("<detail><band height=\"20\"><textField><reportElement x=\"0\" y=\"0\" width=\"").append(Math.min(largura, 200))
          .append("\" height=\"20\" uuid=\"").append(java.util.UUID.randomUUID()).append("\"/>")
          .append("<textElement verticalAlignment=\"Middle\"/><textFieldExpression><![CDATA[$F{NOME}]]></textFieldExpression></textField></band></detail>\n");
        return sb.append("</jasperReport>\n").toString();
    }

    public static String modeloNovo() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
            + "xsi:schemaLocation=\"http://jasperreports.sourceforge.net/jasperreports http://jasperreports.sourceforge.net/xsd/jasperreport.xsd\" "
            + "name=\"NovoRelatorio\" pageWidth=\"595\" pageHeight=\"842\" orientation=\"Portrait\" columnWidth=\"555\" "
            + "leftMargin=\"20\" rightMargin=\"20\" topMargin=\"20\" bottomMargin=\"20\">\n"
            + "<field name=\"NOME\" class=\"java.lang.String\"/>\n"
            + "<title><band height=\"50\"><staticText><reportElement x=\"0\" y=\"10\" width=\"555\" height=\"30\"/>"
            + "<textElement textAlignment=\"Center\" verticalAlignment=\"Middle\"><font size=\"18\" isBold=\"true\"/></textElement>"
            + "<text><![CDATA[Título do relatório]]></text></staticText></band></title>\n"
            + "<columnHeader><band height=\"24\"><staticText><reportElement x=\"0\" y=\"2\" width=\"200\" height=\"20\"/>"
            + "<textElement verticalAlignment=\"Middle\"><font isBold=\"true\"/></textElement><text><![CDATA[Nome]]></text></staticText></band></columnHeader>\n"
            + "<detail><band height=\"22\"><textField><reportElement x=\"0\" y=\"1\" width=\"200\" height=\"20\"/>"
            + "<textElement verticalAlignment=\"Middle\"/><textFieldExpression><![CDATA[$F{NOME}]]></textFieldExpression></textField></band></detail>\n"
            + "<pageFooter><band height=\"24\"><textField><reportElement x=\"355\" y=\"2\" width=\"200\" height=\"20\"/>"
            + "<textElement textAlignment=\"Right\" verticalAlignment=\"Middle\"/>"
            + "<textFieldExpression><![CDATA[\"Página \" + $V{PAGE_NUMBER}]]></textFieldExpression></textField></band></pageFooter>\n"
            + "</jasperReport>\n";
    }
}
