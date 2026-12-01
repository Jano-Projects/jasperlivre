package jano.jasperlivre;

import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Modelo do relatório: envolve o DOM do .jrxml e oferece operações de alto nível + desfazer/refazer. */
public class Relatorio {

    /** Seções "simples" do relatório: nome no JRXML e nome mostrado ao usuário. */
    public static final String[][] SECOES = {
        {"background", "Fundo"}, {"title", "Título"}, {"pageHeader", "Cabeçalho da página"},
        {"columnHeader", "Cabeçalho da coluna"}, {"detail", "Detalhe"}, {"columnFooter", "Rodapé da coluna"},
        {"pageFooter", "Rodapé da página"}, {"lastPageFooter", "Rodapé da última página"},
        {"summary", "Resumo"}, {"noData", "Sem dados"}};

    /** Ordem exigida pelo schema do JRXML (6.x) para os filhos de &lt;jasperReport&gt;. */
    private static final List<String> ORDEM_RAIZ = List.of("property", "import", "template", "reportFont", "style",
        "subDataset", "scriptlet", "parameter", "queryString", "field", "sortField", "variable", "filterExpression",
        "group", "background", "title", "pageHeader", "columnHeader", "detail", "columnFooter", "pageFooter",
        "lastPageFooter", "summary", "noData");

    public static final String[][] TIPOS_JAVA = {
        {"java.lang.String", "Texto"}, {"java.lang.Integer", "Inteiro"}, {"java.lang.Long", "Inteiro longo"},
        {"java.math.BigDecimal", "Decimal (valores)"}, {"java.lang.Double", "Decimal (double)"},
        {"java.util.Date", "Data"}, {"java.sql.Timestamp", "Data e hora"}, {"java.lang.Boolean", "Sim/Não"}};

    /** Uma faixa (band) visível no designer. */
    public static final class Faixa {
        public final String secao, rotulo;
        public final Element banda;
        Faixa(String secao, String rotulo, Element banda) { this.secao = secao; this.rotulo = rotulo; this.banda = banda; }
    }

    private Document doc;
    private final Deque<String> pilhaDesfazer = new ArrayDeque<>(), pilhaRefazer = new ArrayDeque<>();
    private String ultimaChave; private long ultimoTempo;
    private boolean modificado;
    private final List<Runnable> ouvintes = new ArrayList<>();

    public Relatorio(String xml) throws Exception { doc = parse(xml); }

    // ------------------------------------------------------------------ XML

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        f.setExpandEntityReferences(false);
        Document d = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        if (!"jasperReport".equals(d.getDocumentElement().getTagName()))
            throw new IllegalArgumentException("o elemento raiz não é <jasperReport>");
        return d;
    }

    /** Serializa o documento com indentação limpa. */
    public String xml() {
        try {
            limparEspacos(doc.getDocumentElement());
            doc.setXmlStandalone(true);
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            t.setOutputProperty(OutputKeys.INDENT, "yes");
            t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
            if (doc.getDoctype() != null && doc.getDoctype().getSystemId() != null) {
                t.setOutputProperty(OutputKeys.DOCTYPE_SYSTEM, doc.getDoctype().getSystemId());
                if (doc.getDoctype().getPublicId() != null) t.setOutputProperty(OutputKeys.DOCTYPE_PUBLIC, doc.getDoctype().getPublicId());
            }
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(doc), new StreamResult(w));
            return w.toString().replaceFirst("\\?><", "?>\n<").replaceAll("--><", "-->\n<");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void limparEspacos(Element e) {
        boolean temFilhoElemento = false;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) { temFilhoElemento = true; break; }
        for (Node n = e.getFirstChild(); n != null; ) {
            Node prox = n.getNextSibling();
            if (temFilhoElemento && n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().isBlank()) e.removeChild(n);
            else if (n instanceof Element) limparEspacos((Element) n);
            n = prox;
        }
    }

    /** Substitui todo o conteúdo (ex.: edição na aba XML). */
    public void substituir(String xml) throws Exception {
        Document novo = parse(xml);
        antesDeAlterar(null);
        doc = novo;
        alterado();
    }

    /** Atualiza (ou cria) o comentário de cabeçalho com a versão do JasperReports usada. */
    public void marcarVersao(String versaoApp, String versaoJr) {
        if (versaoJr == null) return;
        for (Node n = doc.getFirstChild(); n != null; n = n.getNextSibling())
            if (n.getNodeType() == Node.COMMENT_NODE && n.getNodeValue().contains("JasperReports Library version")) { doc.removeChild(n); break; }
        doc.insertBefore(doc.createComment(" Created with JasperLivre " + versaoApp + " using JasperReports Library version " + versaoJr + " "),
            doc.getDocumentElement());
    }

    /** Lê a versão do JasperReports registrada no comentário de cabeçalho (Jaspersoft Studio ou JasperLivre). */
    public static String versaoDeclarada(String xml) {
        Matcher m = Pattern.compile("JasperReports Library version ([0-9][0-9.]*[0-9])").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    /** Relatórios no formato do JasperReports 7 usam &lt;element kind="..."&gt;. */
    public boolean formato7() { return doc.getElementsByTagName("element").getLength() > 0; }

    // ------------------------------------------------------------------ desfazer / ouvintes

    /** Chamar antes de qualquer alteração. Alterações seguidas com a mesma chave (ex.: girar um spinner) viram um só passo. */
    public void antesDeAlterar(String chave) {
        long agora = System.currentTimeMillis();
        if (chave != null && chave.equals(ultimaChave) && agora - ultimoTempo < 1200) { ultimoTempo = agora; return; }
        ultimaChave = chave; ultimoTempo = agora;
        pilhaDesfazer.push(xml());
        while (pilhaDesfazer.size() > 100) pilhaDesfazer.removeLast();
        pilhaRefazer.clear();
    }

    public void alterado() { modificado = true; ouvintes.forEach(Runnable::run); }
    public void aoAlterar(Runnable r) { ouvintes.add(r); }
    public boolean isModificado() { return modificado; }
    public void marcarSalvo() { modificado = false; }
    public boolean podeDesfazer() { return !pilhaDesfazer.isEmpty(); }
    public boolean podeRefazer() { return !pilhaRefazer.isEmpty(); }

    public void desfazer() { trocar(pilhaDesfazer, pilhaRefazer); }
    public void refazer() { trocar(pilhaRefazer, pilhaDesfazer); }
    private void trocar(Deque<String> de, Deque<String> para) {
        if (de.isEmpty()) return;
        try { para.push(xml()); doc = parse(de.pop()); ultimaChave = null; alterado(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    // ------------------------------------------------------------------ utilidades DOM

    public Document doc() { return doc; }
    public Element raiz() { return doc.getDocumentElement(); }

    public static int num(Element e, String attr, int padrao) {
        if (e == null) return padrao;
        try { return (int) Math.round(Double.parseDouble(e.getAttribute(attr))); } catch (Exception x) { return padrao; }
    }

    public static List<Element> filhos(Element p, String nome) {
        List<Element> l = new ArrayList<>();
        if (p == null) return l;
        for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && (nome == null || nome.equals(((Element) n).getTagName()))) l.add((Element) n);
        return l;
    }

    public static Element filho(Element p, String nome) {
        List<Element> l = filhos(p, nome);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Insere 'novo' em 'pai' respeitando a ordem de nomes informada. */
    static void inserirOrdenado(Element pai, Element novo, List<String> ordem) {
        int idx = ordem.indexOf(novo.getTagName());
        for (Element f : filhos(pai, null)) {
            int i = ordem.indexOf(f.getTagName());
            if (i > idx) { pai.insertBefore(novo, f); return; }
        }
        pai.appendChild(novo);
    }

    Element criar(String nome) { return doc.createElement(nome); }

    // ------------------------------------------------------------------ página

    public String nome() { return raiz().getAttribute("name"); }
    public int larguraPagina() { return num(raiz(), "pageWidth", 595); }
    public int alturaPagina() { return num(raiz(), "pageHeight", 842); }
    public int margem(String lado) { return num(raiz(), lado + "Margin", 20); }
    public boolean paisagem() {
        String o = raiz().getAttribute("orientation");
        return o.isEmpty() ? larguraPagina() > alturaPagina() : o.equalsIgnoreCase("Landscape");
    }
    public int larguraColuna() {
        int c = num(raiz(), "columnWidth", -1);
        return c > 0 ? c : larguraPagina() - margem("left") - margem("right");
    }

    public void definirPagina(int largura, int altura, boolean paisagem, int esq, int dir, int topo, int base) {
        antesDeAlterar(null);
        Element r = raiz();
        r.setAttribute("pageWidth", "" + largura);
        r.setAttribute("pageHeight", "" + altura);
        r.setAttribute("orientation", paisagem ? "Landscape" : "Portrait");
        r.setAttribute("leftMargin", "" + esq); r.setAttribute("rightMargin", "" + dir);
        r.setAttribute("topMargin", "" + topo); r.setAttribute("bottomMargin", "" + base);
        int colunas = Math.max(1, num(r, "columnCount", 1));
        int espaco = num(r, "columnSpacing", 0);
        r.setAttribute("columnWidth", "" + Math.max(1, (largura - esq - dir - espaco * (colunas - 1)) / colunas));
        alterado();
    }

    public void renomear(String nome) { antesDeAlterar("nome"); raiz().setAttribute("name", nome); alterado(); }

    // ------------------------------------------------------------------ seções e faixas

    public static String rotuloSecao(String secao) {
        for (String[] s : SECOES) if (s[0].equals(secao)) return s[1];
        return secao;
    }

    /** Faixas na ordem em que aparecem na impressão (inclui grupos). */
    public List<Faixa> faixas() {
        List<Faixa> l = new ArrayList<>();
        Element r = raiz();
        List<Element> grupos = filhos(r, "group");
        for (String s : new String[]{"background", "title", "pageHeader", "columnHeader"}) adicionarSecao(l, r, s);
        for (Element g : grupos) for (Element b : filhos(filho(g, "groupHeader"), "band"))
            l.add(new Faixa("groupHeader", "Cabeçalho do grupo " + g.getAttribute("name"), b));
        adicionarSecao(l, r, "detail");
        for (int i = grupos.size() - 1; i >= 0; i--) for (Element b : filhos(filho(grupos.get(i), "groupFooter"), "band"))
            l.add(new Faixa("groupFooter", "Rodapé do grupo " + grupos.get(i).getAttribute("name"), b));
        for (String s : new String[]{"columnFooter", "pageFooter", "lastPageFooter", "summary", "noData"}) adicionarSecao(l, r, s);
        return l;
    }

    private void adicionarSecao(List<Faixa> l, Element r, String s) {
        List<Element> bandas = filhos(filho(r, s), "band");
        for (int i = 0; i < bandas.size(); i++)
            l.add(new Faixa(s, rotuloSecao(s) + (bandas.size() > 1 ? " " + (i + 1) : ""), bandas.get(i)));
    }

    public boolean temSecao(String secao) { return filho(raiz(), secao) != null; }

    public void criarSecao(String secao, int altura) {
        if (temSecao(secao)) return;
        antesDeAlterar(null);
        Element s = criar(secao), b = criar("band");
        b.setAttribute("height", "" + altura);
        s.appendChild(b);
        inserirOrdenado(raiz(), s, ORDEM_RAIZ);
        alterado();
    }

    public void removerSecao(String secao) {
        Element s = filho(raiz(), secao);
        if (s == null) return;
        antesDeAlterar(null);
        raiz().removeChild(s);
        alterado();
    }

    public Element bandaDaSecao(String secao) { return filho(filho(raiz(), secao), "band"); }

    public static int altura(Element banda) { return num(banda, "height", 0); }

    // ------------------------------------------------------------------ elementos

    public static Element reportElement(Element el) { return filho(el, "reportElement"); }

    /** Elementos gráficos diretos de uma banda ou frame. */
    public static List<Element> elementos(Element container) {
        List<Element> l = new ArrayList<>();
        for (Element e : filhos(container, null)) if (reportElement(e) != null) l.add(e);
        return l;
    }

    /** Maior "base" (y + altura) dos elementos de uma banda: a banda não pode ser menor que isso. */
    public static int alturaMinima(Element banda) {
        int m = 0;
        for (Element e : elementos(banda)) { Element re = reportElement(e); m = Math.max(m, num(re, "y", 0) + num(re, "height", 0)); }
        return m;
    }

    public static String tipoAmigavel(Element el) {
        switch (tipo(el)) {
            case "staticText": return "Texto fixo";
            case "textField": return "Campo (expressão)";
            case "line": return "Linha";
            case "rectangle": return "Retângulo";
            case "ellipse": return "Elipse";
            case "image": return "Imagem";
            case "frame": return "Moldura";
            case "subreport": return "Sub-relatório";
            case "break": return "Column".equals(el.getAttribute("type")) ? "Quebra de coluna" : "Quebra de página";
            case "barcode": return "Código de barras";
            case "qrcode": return "QR Code";
            case "table": return "Tabela";
            case "list": return "Lista";
            case "component": return "Componente";
            default: return el.getTagName();
        }
    }

    // ------------------------------------------------------------------ sub-relatórios

    /** Todos os sub-relatórios do relatório, inclusive dentro de molduras e grupos. */
    public List<Element> subrelatorios() {
        List<Element> l = new ArrayList<>();
        NodeList nl = doc.getElementsByTagName("subreport");
        for (int i = 0; i < nl.getLength(); i++) l.add((Element) nl.item(i));
        return l;
    }

    /** Texto de um filho de expressão (ex.: subreportExpression), ou "" se não existir. */
    public static String expressao(Element el, String tag) {
        Element e = filho(el, tag);
        return e == null ? "" : e.getTextContent().trim();
    }

    /**
     * Nome do arquivo que o sub-relatório usa, tirado da expressão: o último texto entre aspas,
     * sem a pasta. Ex.: $P{SUBREPORT_DIR} + "NFE_DANFE_FATURA.jasper" → NFE_DANFE_FATURA.jasper.
     * Devolve null quando a expressão não tem um nome fixo (ex.: um parâmetro com o relatório já carregado).
     */
    public static String arquivoSubrelatorio(Element el) {
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(expressao(el, "subreportExpression"));
        String ultimo = null;
        while (m.find()) ultimo = m.group(1);
        if (ultimo == null || ultimo.isBlank()) return null;
        return ultimo.replaceAll(".*[/\\\\]", "");
    }

    /** Parâmetros passados ao sub-relatório: {nome, expressão}. */
    public static List<String[]> parametrosSubrelatorio(Element el) {
        List<String[]> l = new ArrayList<>();
        for (Element p : filhos(el, "subreportParameter"))
            l.add(new String[]{p.getAttribute("name"), expressao(p, "subreportParameterExpression")});
        return l;
    }

    /** De onde o sub-relatório tira os dados: {tipo, expressão}, ou null. */
    public static String[] origemSubrelatorio(Element el) {
        if (filho(el, "connectionExpression") != null) return new String[]{"Conexão", expressao(el, "connectionExpression")};
        if (filho(el, "dataSourceExpression") != null) return new String[]{"Fonte de dados", expressao(el, "dataSourceExpression")};
        return null;
    }

    /** Altera a expressão de um filho (cria o filho se não existir). */
    public void definirExpressao(Element el, String tag, String valor) {
        antesDeAlterar("expr" + tag + System.identityHashCode(el));
        Element c = filho(el, tag);
        if (c == null) { c = criar(tag); el.appendChild(c); }
        while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
        c.appendChild(doc.createCDATASection(valor));
        alterado();
    }

    public static boolean ehTexto(Element el) { return el.getTagName().equals("staticText") || el.getTagName().equals("textField"); }

    /** Cria um novo elemento de um dos tipos básicos dentro da banda. */
    /** Namespace dos componentes do JasperReports (código de barras, QR Code, tabela...). */
    public static final String NS_COMPONENTES = "http://jasperreports.sourceforge.net/jasperreports/components";

    /**
     * Cria um elemento dentro de uma banda ou moldura. Tipos: staticText, textField, line, rectangle,
     * ellipse, image, frame, subreport, break, barcode (Code128) e qrcode. O conteúdo é o texto
     * ou a expressão principal do elemento (quando ele tem uma).
     */
    public Element novoElemento(Element container, String tipo, int x, int y, int w, int h, String conteudo) {
        antesDeAlterar(null);
        boolean componente = tipo.equals("barcode") || tipo.equals("qrcode");
        Element el = criar(componente ? "componentElement" : tipo), re = criar("reportElement");
        re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
        re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
        el.appendChild(re);
        switch (tipo) {
            case "staticText": case "textField": {
                Element te = criar("textElement");
                te.setAttribute("verticalAlignment", "Middle");
                el.appendChild(te);
                Element c = criar(tipo.equals("staticText") ? "text" : "textFieldExpression");
                c.appendChild(doc.createCDATASection(conteudo));
                el.appendChild(c);
                break;
            }
            case "rectangle": case "ellipse": {
                Element gr = criar("graphicElement"), pen = criar("pen");
                pen.setAttribute("lineWidth", "1.0");
                gr.appendChild(pen); el.appendChild(gr);
                break;
            }
            case "image":
                el.setAttribute("scaleImage", "RetainShape");
                el.setAttribute("hAlign", "Center");
                el.setAttribute("vAlign", "Middle");
                el.appendChild(expressaoNova("imageExpression", conteudo));
                break;
            case "subreport":
                el.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
                el.appendChild(expressaoNova("subreportExpression", conteudo));
                break;
            case "break":
                el.setAttribute("type", "Page");
                break;
            case "barcode": {
                Element bc = criar("jr:barbecue");
                bc.setAttribute("xmlns:jr", NS_COMPONENTES);
                bc.setAttribute("xsi:schemaLocation", NS_COMPONENTES + " http://jasperreports.sourceforge.net/xsd/components.xsd");
                bc.setAttribute("type", "Code128");
                bc.setAttribute("drawText", "false");
                bc.setAttribute("checksumRequired", "false");
                bc.appendChild(expressaoNova("jr:codeExpression", conteudo));
                el.appendChild(bc);
                break;
            }
            case "qrcode": {
                Element qr = criar("jr:QRCode");
                qr.setAttribute("xmlns:jr", NS_COMPONENTES);
                qr.setAttribute("xsi:schemaLocation", NS_COMPONENTES + " http://jasperreports.sourceforge.net/xsd/components.xsd");
                qr.setAttribute("errorCorrectionLevel", "M");
                qr.appendChild(expressaoNova("jr:codeExpression", conteudo));
                el.appendChild(qr);
                break;
            }
            default: break;
        }
        container.appendChild(el);
        ajustarContainers(container);
        alterado();
        return el;
    }

    private Element expressaoNova(String tag, String valor) {
        Element e = criar(tag);
        e.appendChild(doc.createCDATASection(valor == null ? "" : valor));
        return e;
    }

    /** Tipo lógico do elemento (o componente de código de barras e o QR Code são componentElement no XML). */
    public static String tipo(Element el) {
        if (!el.getTagName().equals("componentElement")) return el.getTagName();
        Element c = componente(el);
        if (c == null) return "component";
        String nome = c.getTagName().substring(c.getTagName().indexOf(':') + 1);
        if (nome.equals("QRCode")) return "qrcode";
        if (nome.equals("table")) return "table";
        if (nome.equals("list")) return "list";
        if (nome.equals("barbecue") || nome.matches("Codabar|Code128|Code39|EAN128|EAN13|EAN8|UPCA|UPCE|Interleaved2Of5|Royal\\w*|USPS\\w*|POSTNET|PDF417|DataMatrix|Code\\w*"))
            return "barcode";
        return "component";
    }

    /** O componente dentro de um componentElement (o primeiro filho depois do reportElement). */
    public static Element componente(Element el) {
        for (Element f : filhos(el, null)) if (!f.getTagName().equals("reportElement")) return f;
        return null;
    }

    /** Primeiro filho com este nome, com ou sem prefixo de namespace (ex.: "codeExpression" acha "jr:codeExpression"). */
    public static Element filhoLocal(Element p, String local) {
        for (Element f : filhos(p, null)) if (f.getTagName().equals(local) || f.getTagName().endsWith(":" + local)) return f;
        return null;
    }

    /** Expressão do código (barras ou QR). */
    public static String codigo(Element el) {
        Element c = filhoLocal(componente(el), "codeExpression");
        return c == null ? "" : c.getTextContent().trim();
    }

    public void definirCodigo(Element el, String valor) {
        Element comp = componente(el);
        if (comp == null) return;
        antesDeAlterar("codigo" + System.identityHashCode(el));
        Element c = filhoLocal(comp, "codeExpression");
        if (c == null) {
            String prefixo = comp.getTagName().contains(":") ? comp.getTagName().substring(0, comp.getTagName().indexOf(':') + 1) : "";
            c = criar(prefixo + "codeExpression");
            comp.appendChild(c);
        }
        while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
        c.appendChild(doc.createCDATASection(valor));
        alterado();
    }

    /** Expressão "Imprimir quando" (printWhenExpression do reportElement), ou "". */
    public static String imprimirQuando(Element el) {
        Element p = filho(reportElement(el), "printWhenExpression");
        return p == null ? "" : p.getTextContent().trim();
    }

    public void definirImprimirQuando(Element el, String expr) {
        antesDeAlterar("quando" + System.identityHashCode(el));
        Element re = reportElement(el), p = filho(re, "printWhenExpression");
        if (expr == null || expr.isBlank()) { if (p != null) re.removeChild(p); alterado(); return; }
        if (p == null) { p = criar("printWhenExpression"); re.appendChild(p); }
        while (p.getFirstChild() != null) p.removeChild(p.getFirstChild());
        p.appendChild(doc.createCDATASection(expr));
        alterado();
    }

    /** Formatação do texto (markup): none, html, styled ou rtf. Relatórios antigos usam isStyledText. */
    public static String markup(Element el) {
        Element te = filho(el, "textElement");
        if (te == null) return "none";
        if (!te.getAttribute("markup").isEmpty()) return te.getAttribute("markup");
        return "true".equals(te.getAttribute("isStyledText")) ? "styled" : "none";
    }

    public void definirMarkup(Element el, String markup) {
        antesDeAlterar(null);
        Element te = textElement(el, true);
        te.removeAttribute("isStyledText");
        if (markup == null || markup.equals("none")) te.removeAttribute("markup"); else te.setAttribute("markup", markup);
        alterado();
    }

    /** Espessura da linha (graphicElement/pen) de linhas, retângulos e elipses. */
    public void definirEspessura(Element el, double espessura) {
        antesDeAlterar("espessura" + System.identityHashCode(el));
        Element ge = filho(el, "graphicElement");
        if (ge == null) { ge = criar("graphicElement"); el.insertBefore(ge, reportElement(el).getNextSibling()); }
        Element pen = filho(ge, "pen");
        if (pen == null) { pen = criar("pen"); ge.appendChild(pen); }
        pen.setAttribute("lineWidth", String.valueOf(espessura));
        alterado();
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
        re.removeAttribute("uuid");
        re.setAttribute("x", "" + (num(re, "x", 0) + 10));
        re.setAttribute("y", "" + (num(re, "y", 0) + 10));
        el.getParentNode().insertBefore(c, el.getNextSibling());
        if (c.getParentNode() instanceof Element && ((Element) c.getParentNode()).getTagName().equals("band"))
            garantirAltura((Element) c.getParentNode());
        alterado();
        return c;
    }

    /** Aumenta a banda se algum elemento passar do limite inferior. */
    public static void garantirAltura(Element banda) {
        int min = alturaMinima(banda);
        if (altura(banda) < min) banda.setAttribute("height", "" + min);
    }

    /** Conteúdo editável de um elemento de texto (texto fixo ou expressão). */
    public static String conteudo(Element el) {
        Element c = filho(el, el.getTagName().equals("staticText") ? "text" : "textFieldExpression");
        return c == null ? "" : c.getTextContent();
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

    /** &lt;textElement&gt; do elemento (criado na posição correta se não existir). */
    Element textElement(Element el, boolean criarSeFaltar) {
        Element te = filho(el, "textElement");
        if (te == null && criarSeFaltar) {
            te = criar("textElement");
            Node ref = reportElement(el).getNextSibling();
            Element box = filho(el, "box");
            if (box != null) ref = box.getNextSibling();
            el.insertBefore(te, ref);
        }
        return te;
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

    public void definirBorda(Element el, boolean ligada) {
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
        Element box = filho(el, "box");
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

    /** Depois de mudar elementos: molduras crescem para caber o conteúdo, e a banda também. */
    public static void ajustarContainers(Element container) {
        for (Node n = container; n instanceof Element; n = n.getParentNode()) {
            Element c = (Element) n;
            if (c.getTagName().equals("band")) { garantirAltura(c); return; }
            if (c.getTagName().equals("frame")) {
                Element re = reportElement(c);
                int w = num(re, "width", 0), h = num(re, "height", 0);
                for (Element f : elementos(c)) {
                    Element r = reportElement(f);
                    w = Math.max(w, num(r, "x", 0) + num(r, "width", 0));
                    h = Math.max(h, num(r, "y", 0) + num(r, "height", 0));
                }
                re.setAttribute("width", "" + w);
                re.setAttribute("height", "" + h);
            }
        }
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

    private static int pos(Element e, boolean h, java.util.function.Function<Element, int[]> origem) {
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

    private static String serializar(Element e) {
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(e), new StreamResult(w));
            return w.toString();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static boolean ehTransferencia(String texto) { return texto != null && texto.startsWith(MARCA_TRANSFERENCIA); }

    /**
     * Cola os elementos da área de transferência no container, deslocados (dx, dy).
     * Cria os campos e parâmetros que faltarem. Devolve os elementos colados.
     */
    public List<Element> colar(String texto, Element container, int dx, int dy) throws Exception {
        List<Element> novos = new ArrayList<>();
        if (!ehTransferencia(texto)) return novos;
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        Document t = f.newDocumentBuilder().parse(new ByteArrayInputStream(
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
            for (int i = 0; i < res.getLength(); i++) ((Element) res.item(i)).removeAttribute("uuid");
            Element re = reportElement(novo);
            re.setAttribute("x", "" + Math.max(0, num(re, "x", 0) + dx));
            re.setAttribute("y", "" + Math.max(0, num(re, "y", 0) + dy));
            container.appendChild(novo);
            novos.add(novo);
        }
        ajustarContainers(container);
        alterado();
        return novos;
    }

    // ------------------------------------------------------------------ validar expressões

    static final Set<String> PARAMETROS_PADRAO = Set.of("REPORT_PARAMETERS_MAP", "REPORT_CONNECTION", "REPORT_MAX_COUNT",
        "REPORT_DATA_SOURCE", "REPORT_SCRIPTLET", "REPORT_LOCALE", "REPORT_RESOURCE_BUNDLE", "REPORT_TIME_ZONE",
        "REPORT_FORMAT_FACTORY", "REPORT_CLASS_LOADER", "REPORT_URL_HANDLER_FACTORY", "REPORT_FILE_RESOLVER",
        "REPORT_TEMPLATES", "REPORT_VIRTUALIZER", "IS_IGNORE_PAGINATION", "REPORT_CONTEXT", "JASPER_REPORT",
        "JASPER_REPORTS_CONTEXT", "SORT_FIELDS", "FILTER");
    static final Set<String> VARIAVEIS_PADRAO = Set.of("PAGE_NUMBER", "COLUMN_NUMBER", "REPORT_COUNT", "PAGE_COUNT", "COLUMN_COUNT", "MASTER_CURRENT_PAGE", "MASTER_TOTAL_PAGES");

    /** Avisos sobre uma expressão: parênteses e aspas, e campos/parâmetros/variáveis que não existem. */
    public List<String> validarExpressao(String expr) {
        List<String> avisos = new ArrayList<>();
        if (expr == null || expr.isBlank()) { avisos.add("A expressão está vazia."); return avisos; }
        int par = 0; boolean aspas = false;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '"' && (i == 0 || expr.charAt(i - 1) != '\\')) aspas = !aspas;
            if (aspas) continue;
            if (c == '(') par++;
            if (c == ')') par--;
            if (par < 0) { avisos.add("Há um ')' sem o '(' correspondente."); par = 0; }
        }
        if (aspas) avisos.add("Há aspas (\") abertas que não foram fechadas.");
        if (par > 0) avisos.add("Falta fechar " + par + " parêntese(s).");
        Set<String> grupos = new HashSet<>();
        for (Element g : filhos(raiz(), "group")) grupos.add(g.getAttribute("name") + "_COUNT");
        Matcher m = Pattern.compile("\\$([FPV])!?\\{([^}]*)\\}").matcher(expr);
        while (m.find()) {
            String tipo = m.group(1), nome = m.group(2);
            boolean ok = tipo.equals("F") ? existe("field", nome)
                : tipo.equals("P") ? existe("parameter", nome) || PARAMETROS_PADRAO.contains(nome)
                : existe("variable", nome) || VARIAVEIS_PADRAO.contains(nome) || grupos.contains(nome);
            if (!ok) avisos.add((tipo.equals("F") ? "Campo" : tipo.equals("P") ? "Parâmetro" : "Variável") + " não encontrado: " + m.group());
        }
        return avisos;
    }

    // ------------------------------------------------------------------ dados: campos, parâmetros, variáveis, consulta

    public List<Element> campos() { return filhos(raiz(), "field"); }
    public List<Element> parametros() { return filhos(raiz(), "parameter"); }
    public List<Element> variaveis() { return filhos(raiz(), "variable"); }

    public String consulta() {
        Element q = filho(raiz(), "queryString");
        return q == null ? "" : q.getTextContent();
    }

    public void definirConsulta(String sql) {
        antesDeAlterar(null);
        Element q = filho(raiz(), "queryString");
        if (sql.isBlank()) { if (q != null) raiz().removeChild(q); alterado(); return; }
        if (q == null) { q = criar("queryString"); q.setAttribute("language", "SQL"); inserirOrdenado(raiz(), q, ORDEM_RAIZ); }
        while (q.getFirstChild() != null) q.removeChild(q.getFirstChild());
        q.appendChild(doc.createCDATASection(sql));
        alterado();
    }

    public boolean existe(String tag, String nome) {
        for (Element e : filhos(raiz(), tag)) if (e.getAttribute("name").equals(nome)) return true;
        return false;
    }

    /** Cria &lt;field&gt; ou &lt;parameter&gt;. */
    public void novoDado(String tag, String nome, String classe, String descricao) {
        if (existe(tag, nome)) return;
        antesDeAlterar(null);
        Element e = criar(tag);
        e.setAttribute("name", nome);
        e.setAttribute("class", classe);
        if (descricao != null && !descricao.isBlank()) {
            Element d = criar(tag.equals("field") ? "fieldDescription" : "parameterDescription");
            d.appendChild(doc.createCDATASection(descricao));
            e.appendChild(d);
        }
        inserirOrdenado(raiz(), e, ORDEM_RAIZ);
        alterado();
    }

    public void removerDado(Element e) { excluir(e); }

    /** Extrai os nomes das colunas de um SELECT simples (alias ou último identificador). */
    public static List<String> colunasDoSelect(String sql) {
        List<String> l = new ArrayList<>();
        Matcher m = Pattern.compile("(?is)^\\s*select\\s+(?:distinct\\s+)?").matcher(sql);
        if (!m.find()) return l;
        // o FROM principal é o primeiro que aparece fora de parênteses (subconsultas e funções ficam de fora)
        int fim = -1, prof = 0;
        String minusculo = sql.toLowerCase();
        for (int i = m.end(); i < sql.length() && fim < 0; i++) {
            char c = sql.charAt(i);
            if (c == '(') prof++;
            else if (c == ')') prof--;
            else if (prof == 0 && minusculo.startsWith("from", i) && Character.isWhitespace(sql.charAt(i - 1))
                     && (i + 4 >= sql.length() || !Character.isLetterOrDigit(sql.charAt(i + 4)))) fim = i;
        }
        if (fim < 0) return l;
        String lista = sql.substring(m.end(), fim);
        int nivel = 0; StringBuilder atual = new StringBuilder();
        List<String> partes = new ArrayList<>();
        for (char c : lista.toCharArray()) {
            if (c == '(') nivel++;
            if (c == ')') nivel--;
            if (c == ',' && nivel == 0) { partes.add(atual.toString()); atual.setLength(0); } else atual.append(c);
        }
        partes.add(atual.toString());
        for (String p : partes) {
            p = p.trim();
            if (p.isEmpty() || p.endsWith("*")) continue;
            Matcher a = Pattern.compile("(?is)\\s+(?:as\\s+)?\"?([A-Za-z_][A-Za-z0-9_]*)\"?$").matcher(p);
            String nome = a.find() && !p.matches("(?is)^[A-Za-z0-9_.\"]+$") ? a.group(1) : p.replaceAll(".*\\.", "").replace("\"", "");
            if (nome.matches("[A-Za-z_][A-Za-z0-9_]*")) l.add(nome);
        }
        return l;
    }

    // ------------------------------------------------------------------ prévia

    /** Versão "legível" de uma expressão, usada na prévia da página. */
    public static String textoPrevia(Element el, int linha) {
        if (el.getTagName().equals("staticText")) return conteudo(el);
        String s = conteudo(el).trim();
        s = s.replace("$V{PAGE_NUMBER}", "1").replace("$V{REPORT_COUNT}", "" + linha).replace("$V{PAGE_COUNT}", "" + linha);
        s = s.replaceAll("new\\s+java\\.util\\.Date\\(\\)", "30/11/2026");
        s = s.replaceAll("\\$[FPV]\\{([^}]+)\\}", "‹$1›");
        s = s.replaceAll("\"\\s*\\+\\s*|\\s*\\+\\s*\"", "").replace("\"", "");
        return s;
    }

    /** Novo relatório (A4 retrato) com as seções mais usadas. */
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
