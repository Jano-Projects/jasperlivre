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
    private static final List<String> ORDEM_CONJUNTO = List.of("property", "scriptlet", "parameter", "queryString", "field",
        "sortField", "variable", "filterExpression", "group");
    private static final List<String> ORDEM_RUN = List.of("propertyExpression", "datasetParameter", "parametersMapExpression",
        "connectionExpression", "dataSourceExpression", "returnValue");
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

    public Relatorio(String xml) throws Exception { abrir(parse(xml)); }

    /** O arquivo está no formato do JasperReports 7 (o documento na memória é a tradução para o formato 6). */
    private boolean origem7;
    /** Formato 7 que o tradutor não conseguiu traduzir: só a aba XML edita (o documento é o original). */
    private String motivoSoXml;

    /** Guarda o documento lido; um relatório do formato 7 é traduzido para o formato 6 (ver {@link Formato7}). */
    private void abrir(Document lido) {
        origem7 = Formato7.ehFormato7(lido);
        motivoSoXml = null;
        if (!origem7) { doc = lido; return; }
        try {
            doc = Formato7.para6(lido);
        } catch (Formato7.NaoConverte e) {
            doc = lido;
            motivoSoXml = e.getMessage();
        }
    }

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

    /**
     * O texto do arquivo, no formato em que ele foi aberto: é o que se grava, o que a aba XML mostra e o que vai
     * para a compilação e a prévia. Num relatório do formato 7, é a tradução de volta do documento editado.
     */
    public String texto() {
        if (!origem7 || motivoSoXml != null) return xml();
        return serializar(Formato7.para7(doc));
    }

    /** Serializa o documento da memória (no formato 6, mesmo para os relatórios do formato 7). */
    public String xml() { return serializar(doc); }

    /** Serializa um documento com indentação limpa. */
    static String serializar(Document doc) {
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

    /** Substitui todo o conteúdo (ex.: edição na aba XML, no formato do arquivo). */
    public void substituir(String xml) throws Exception {
        Document novo = parse(xml);
        antesDeAlterar(null);
        boolean era7 = origem7;
        String eraSoXml = motivoSoXml;
        abrir(novo);
        // desfazer volta ao documento anterior, que é do formato de antes
        if (era7 != origem7 || (eraSoXml == null) != (motivoSoXml == null)) { pilhaDesfazer.clear(); pilhaRefazer.clear(); }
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

    /** O arquivo está no formato do JasperReports 7 (&lt;element kind="..."&gt;): é gravado de volta nesse formato. */
    public boolean formato7() { return origem7; }

    /**
     * Relatório do formato 7 com algo que o tradutor não conhece fora dos elementos: o designer e os painéis não
     * editam, só a aba XML. Devolve o motivo, ou null quando o designer edita normalmente.
     */
    public String soXml() { return motivoSoXml; }

    /** Há elementos do formato 7 que o editor só move e redimensiona (gráficos, tabelas, componentes...)? */
    public boolean temReservados() {
        org.w3c.dom.NodeList l = doc.getElementsByTagName("genericElement");
        for (int i = 0; i < l.getLength(); i++) if (Formato7.ehReservado((Element) l.item(i))) return true;
        return false;
    }

    // ------------------------------------------------------------------ desfazer / ouvintes

    /** Chamar antes de qualquer alteração. Alterações seguidas com a mesma chave (ex.: girar um spinner) viram um só passo. */
    public void antesDeAlterar(String chave) {
        if (emLote) return;                       // dentro de um lote, só o primeiro estado é guardado
        long agora = System.currentTimeMillis();
        if (chave != null && chave.equals(ultimaChave) && agora - ultimoTempo < 1200) { ultimoTempo = agora; return; }
        ultimaChave = chave; ultimoTempo = agora;
        pilhaDesfazer.push(xml());
        while (pilhaDesfazer.size() > 100) pilhaDesfazer.removeLast();
        pilhaRefazer.clear();
    }

    private boolean emLote;

    /** Executa várias alterações como um só passo de desfazer (ex.: uma ação do Aprendiz que cria o campo e a coluna). */
    public <T> T emUmPasso(java.util.function.Supplier<T> alteracoes) {
        if (emLote) return alteracoes.get();
        String antes = xml();
        emLote = true;
        try {
            T r = alteracoes.get();
            if (!xml().equals(antes)) {
                pilhaDesfazer.push(antes);
                while (pilhaDesfazer.size() > 100) pilhaDesfazer.removeLast();
                pilhaRefazer.clear();
                ultimaChave = null;
            }
            return r;
        } finally {
            emLote = false;
        }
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

    public static Element reportElement(Element el) {
        Element re = filho(el, "reportElement");
        if (re == null && el != null && el.getTagName().endsWith("Chart")) re = filho(filho(el, "chart"), "reportElement");   // gráficos: <chart><reportElement/>
        return re;
    }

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

    /** Nome, para a tela, de um elemento do formato 7 que o editor só move e redimensiona. */
    static String nomeReservado(String kind) {
        switch (kind) {
            case "chart": return "Gráfico (formato 7)";
            case "crosstab": return "Tabela cruzada (formato 7)";
            case "component": return "Componente (formato 7)";
            case "generic": return "Elemento genérico (formato 7)";
            default: return "Elemento do formato 7 (" + kind + ")";
        }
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
            case "crosstab": return "Tabela cruzada";
            case "chart": return nomeGrafico(el.getTagName());
            case "component": return "Componente";
            case "genericElement": return Formato7.ehReservado(el) ? nomeReservado(Formato7.tipoReservado(el)) : "Elemento genérico";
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
        boolean componente = tipo.equals("barcode") || tipo.equals("qrcode") || tipo.equals("list") || tipo.equals("table");
        boolean grafico = tipo.endsWith("Chart");
        if (tipo.equals("crosstab")) {
            container = interior(container);
            Element ct = criar("crosstab"), re = criar("reportElement");
            re.setAttribute("uuid", java.util.UUID.randomUUID().toString());
            re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
            re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
            ct.appendChild(re);
            montarCrosstab(ct, container, conteudo);
            container.appendChild(ct);
            ajustarContainers(container);
            alterado();
            return ct;
        }
        container = interior(container);
        Element el = criar(componente ? "componentElement" : tipo), re = criar("reportElement");
        re.setAttribute("uuid", java.util.UUID.randomUUID().toString());   // identidade estável (comparar versões, Studio)
        re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
        re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
        if (grafico) {
            Element ch = criar("chart");
            ch.appendChild(re);
            el.appendChild(ch);
            montarGrafico(el, container, conteudo);
        } else el.appendChild(re);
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
            case "table": {
                String ds = conjuntoParaComponente(conteudo);
                Element t = criar("jr:table");
                t.setAttribute("xmlns:jr", NS_COMPONENTES);
                t.setAttribute("xsi:schemaLocation", NS_COMPONENTES + " http://jasperreports.sourceforge.net/xsd/components.xsd");
                Element run = criar("datasetRun");
                run.setAttribute("subDataset", ds);
                run.setAttribute("uuid", java.util.UUID.randomUUID().toString());
                run.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
                t.appendChild(run);
                el.appendChild(t);
                // uma coluna por campo do conjunto (até caber), ou uma coluna vazia
                List<Element> campos = filhos(conjunto(ds), "field");
                int n = Math.max(1, Math.min(campos.size(), Math.max(1, w / 60)));
                for (int i = 0; i < n; i++) {
                    String nome = campos.isEmpty() ? null : campos.get(i).getAttribute("name");
                    int lw = i == n - 1 ? w - (w / n) * (n - 1) : w / n;
                    String cls = campos.isEmpty() ? "" : campos.get(i).getAttribute("class");
                    t.appendChild(colunaNova("jr:", nome == null ? "Coluna " + (i + 1) : nome, nome == null ? "\"\"" : "$F{" + nome + "}", lw, true, cls));
                }
                re.setAttribute("height", "" + Math.max(h, ALTURA_CABECALHO + ALTURA_DETALHE));
                break;
            }
            case "list": {
                // a lista repete o seu conteúdo para cada linha de um conjunto de dados (subDataset)
                String ds = conjuntoParaComponente(conteudo);
                Element l = criar("jr:list");
                l.setAttribute("xmlns:jr", NS_COMPONENTES);
                l.setAttribute("xsi:schemaLocation", NS_COMPONENTES + " http://jasperreports.sourceforge.net/xsd/components.xsd");
                l.setAttribute("printOrder", "Vertical");
                Element run = criar("datasetRun");
                run.setAttribute("subDataset", ds);
                run.setAttribute("uuid", java.util.UUID.randomUUID().toString());
                run.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
                l.appendChild(run);
                Element lc = criar("jr:listContents");
                lc.setAttribute("height", "" + h);
                lc.setAttribute("width", "" + w);
                l.appendChild(lc);
                el.appendChild(l);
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
        if (el.getTagName().endsWith("Chart")) return "chart";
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

    // ------------------------------------------------------------------ sub-relatórios integrados

    /** Pasta do arquivo deste relatório (null se ainda não foi salvo): é onde se procuram os sub-relatórios. */
    private java.nio.file.Path pasta;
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

    private static final Map<java.nio.file.Path, Object[]> CACHE_SUBS = new HashMap<>();

    /** O sub-relatório lido do .jrxml (guardado enquanto o arquivo não mudar), ou null. */
    public Relatorio subrelatorio(Element sub) {
        java.nio.file.Path p = jrxmlDoSubrelatorio(sub);
        if (p == null) return null;
        try {
            long t = java.nio.file.Files.getLastModifiedTime(p).toMillis();
            Object[] c = CACHE_SUBS.get(p);
            if (c != null && (Long) c[0] == t) return (Relatorio) c[1];
            Relatorio r = new Relatorio(java.nio.file.Files.readString(p, StandardCharsets.UTF_8));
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

    /** Depois de mudar elementos: molduras crescem para caber o conteúdo, e a banda também. */
    public static void ajustarContainers(Element container) {
        for (Node n = container; n instanceof Element; n = n.getParentNode()) {
            Element c = (Element) n;
            if (c.getTagName().equals("band")) { garantirAltura(c); return; }
            if (ehCelula(c)) { if (tipo(tabelaDaCelula(c)).equals("table")) ajustarTabela(tabelaDaCelula(c)); continue; }
            if (c.getTagName().endsWith("listContents")) {   // o item da lista cresce para caber o conteúdo; a lista, para caber o item
                int w = num(c, "width", 0), h = num(c, "height", 0);
                for (Element f : elementos(c)) {
                    Element r = reportElement(f);
                    w = Math.max(w, num(r, "x", 0) + num(r, "width", 0));
                    h = Math.max(h, num(r, "y", 0) + num(r, "height", 0));
                }
                c.setAttribute("width", "" + w);
                c.setAttribute("height", "" + h);
                Element lista = donoDoInterior(c);
                Element re = reportElement(lista);
                if (num(re, "height", 0) < h) re.setAttribute("height", "" + h);
                if (num(re, "width", 0) < w) re.setAttribute("width", "" + w);
                continue;
            }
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
            for (int i = 0; i < res.getLength(); i++) ((Element) res.item(i)).setAttribute("uuid", java.util.UUID.randomUUID().toString());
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
        return existe(raiz(), tag, nome);
    }

    /** Existe um item com esse nome no conjunto de dados (raiz ou subDataset)? */
    public static boolean existe(Element conjunto, String tag, String nome) {
        for (Element e : filhos(conjunto, tag)) if (e.getAttribute("name").equals(nome)) return true;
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

    // ------------------------------------------------------------------ containers: molduras e listas

    /** Moldura ou lista: elementos que contêm outros elementos. */
    public static boolean ehContainer(Element el) {
        return el != null && (el.getTagName().equals("frame") || tipo(el).equals("list"));
    }

    /** Onde ficam os elementos de dentro: a própria moldura, ou o listContents da lista. */
    public static Element interior(Element el) {
        if (el == null || !tipo(el).equals("list")) return el;
        Element lista = componente(el);
        for (Element c : filhos(lista, null)) if (c.getTagName().endsWith("listContents")) return c;
        return lista;
    }

    /** Elementos dentro de uma moldura ou lista. */
    public static List<Element> elementosDentro(Element container) {
        return elementos(interior(container));
    }

    /**
     * Depois de redimensionar uma lista no designer: a caixa da lista mostra um item, então o item
     * acompanha (altura; e largura, se a lista é vertical), sem ficar menor que o seu conteúdo.
     */
    public static void sincronizarLista(Element lista) {
        if (tipo(lista).equals("table")) { redimensionarTabela(lista); return; }
        if (!tipo(lista).equals("list")) return;
        Element in = interior(lista), re = reportElement(lista);
        int w = 0, h = 0;
        for (Element f : elementos(in)) {
            Element r = reportElement(f);
            w = Math.max(w, num(r, "x", 0) + num(r, "width", 0));
            h = Math.max(h, num(r, "y", 0) + num(r, "height", 0));
        }
        int altura = Math.max(num(re, "height", 1), h);
        in.setAttribute("height", "" + altura);
        re.setAttribute("height", "" + altura);
        boolean horizontal = "Horizontal".equals(componente(lista).getAttribute("printOrder"));
        int largura = Math.max(num(re, "width", 1), w);
        if (!horizontal) in.setAttribute("width", "" + largura);
        else if (num(in, "width", 0) > largura) in.setAttribute("width", "" + largura);
        re.setAttribute("width", "" + largura);
    }

    /** O elemento (moldura ou lista) dono de um interior; para bandas e molduras, ele mesmo. */
    public static Element donoDoInterior(Element interior) {
        if (interior != null && interior.getTagName().endsWith("listContents")) return (Element) interior.getParentNode().getParentNode();
        return interior;
    }

    // ------------------------------------------------------------------ listas e conjuntos de dados

    public List<Element> conjuntos() { return filhos(raiz(), "subDataset"); }

    public Element conjunto(String nome) {
        for (Element d : conjuntos()) if (d.getAttribute("name").equals(nome)) return d;
        return null;
    }

    /** Cria um conjunto de dados (subDataset) com uma consulta. */
    public Element novoConjunto(String nome, String sql) {
        antesDeAlterar(null);
        Element d = criar("subDataset");
        d.setAttribute("name", nome);
        d.setAttribute("uuid", java.util.UUID.randomUUID().toString());
        if (sql != null && !sql.isBlank()) {
            Element q = criar("queryString");
            q.setAttribute("language", "SQL");
            q.appendChild(doc.createCDATASection(sql));
            d.appendChild(q);
        }
        inserirOrdenado(raiz(), d, ORDEM_RAIZ);
        alterado();
        return d;
    }

    /** Consulta de um conjunto de dados (ou da raiz). */
    public static String consultaDe(Element conjunto) {
        Element q = filho(conjunto, "queryString");
        return q == null ? "" : q.getTextContent().trim();
    }

    public void definirConsultaDe(Element conjunto, String sql, String linguagem) {
        antesDeAlterar(null);
        Element q = filho(conjunto, "queryString");
        if (sql == null || sql.isBlank()) { if (q != null) conjunto.removeChild(q); alterado(); return; }
        if (q == null) { q = criar("queryString"); inserirOrdenado(conjunto, q, conjunto == raiz() ? ORDEM_RAIZ : ORDEM_CONJUNTO); }
        while (q.getFirstChild() != null) q.removeChild(q.getFirstChild());
        q.appendChild(doc.createCDATASection(sql));
        q.setAttribute("language", linguagem == null || linguagem.isBlank() ? "SQL" : linguagem);
        alterado();
    }

    /** Cria campo ou parâmetro num conjunto de dados (raiz ou subDataset). */
    public Element novoDadoEm(Element conjunto, String tag, String nome, String classe) {
        antesDeAlterar(null);
        Element e = criar(tag);
        e.setAttribute("name", nome);
        e.setAttribute("class", classe == null || classe.isBlank() ? "java.lang.String" : classe);
        inserirOrdenado(conjunto, e, conjunto == raiz() ? ORDEM_RAIZ : ORDEM_CONJUNTO);
        alterado();
        return e;
    }

    /** Exclui o conjunto e as listas que o usam deixam de ter dados (o datasetRun some junto com elas? não: só avisa). */
    public List<Element> listasDoConjunto(String nome) {
        List<Element> l = new ArrayList<>();
        NodeList runs = doc.getElementsByTagName("*");
        for (int i = 0; i < runs.getLength(); i++) {
            Element e = (Element) runs.item(i);
            if (e.getTagName().endsWith("datasetRun") && nome.equals(e.getAttribute("subDataset"))) {
                Node comp = e.getParentNode() == null ? null : e.getParentNode().getParentNode();
                if (comp instanceof Element) l.add((Element) comp);
            }
        }
        return l;
    }

    public void excluirConjunto(Element ds) {
        antesDeAlterar(null);
        raiz().removeChild(ds);
        alterado();
    }

    /** O datasetRun de uma lista. */
    public static Element execucao(Element lista) {
        if (lista == null) return null;
        if (tipo(lista).equals("chart")) return filho(filho(dadosDoGrafico(lista), "dataset"), "datasetRun");
        if (tipo(lista).equals("crosstab")) return filho(filho(filho(lista, "crosstabDataset"), "dataset"), "datasetRun");
        for (Element c : filhos(componente(lista), null)) if (c.getTagName().endsWith("datasetRun")) return c;
        return null;
    }

    /** Liga a lista a um conjunto de dados. */
    public void definirConjuntoDaLista(Element lista, String conjunto) {
        antesDeAlterar(null);
        Element run = execucao(lista);
        if (tipo(lista).matches("chart|crosstab")) {
            // gráfico e tabela cruzada: sem conjunto = dados do relatório principal (sem datasetRun)
            Element dados = tipo(lista).equals("chart") ? dadosDoGrafico(lista) : filho(lista, "crosstabDataset"), d = filho(dados, "dataset");
            if (conjunto == null || conjunto.isEmpty()) { if (run != null) d.removeChild(run); alterado(); return; }
            if (d == null) { d = criar("dataset"); dados.insertBefore(d, dados.getFirstChild()); }
            if (run == null) {
                run = criar("datasetRun");
                run.setAttribute("uuid", java.util.UUID.randomUUID().toString());
                run.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
                d.appendChild(run);
            }
        } else if (run == null) {
            run = criar("datasetRun");
            componente(lista).insertBefore(run, componente(lista).getFirstChild());
        }
        run.setAttribute("subDataset", conjunto);
        alterado();
    }

    /** De onde vêm os dados da lista: "conexao" (a do relatório), "expressao" (fonte de dados) ou "nenhum". */
    public static String origemDaLista(Element lista) {
        Element run = execucao(lista);
        if (filho(run, "dataSourceExpression") != null) return "expressao";
        if (filho(run, "connectionExpression") != null) return "conexao";
        return "nenhum";
    }

    public void definirOrigemDaLista(Element lista, String origem, String expressao) {
        antesDeAlterar(null);
        Element run = execucao(lista);
        for (String t : new String[]{"connectionExpression", "dataSourceExpression"}) { Element c = filho(run, t); if (c != null) run.removeChild(c); }
        if (origem.equals("conexao")) inserirOrdenado(run, expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"), ORDEM_RUN);
        else if (origem.equals("expressao"))
            inserirOrdenado(run, expressaoNova("dataSourceExpression", expressao == null || expressao.isBlank()
                ? "new net.sf.jasperreports.engine.JREmptyDataSource(1)" : expressao), ORDEM_RUN);
        alterado();
    }

    /** Parâmetros passados à lista: {nome, expressão}. */
    public static List<String[]> parametrosDaLista(Element lista) {
        List<String[]> l = new ArrayList<>();
        for (Element p : filhos(execucao(lista), "datasetParameter")) l.add(new String[]{p.getAttribute("name"), expressao(p, "datasetParameterExpression")});
        return l;
    }

    /** Cria, altera (expressão) ou remove (expressão null) um parâmetro passado à lista. */
    public void definirParametroDaLista(Element lista, String nome, String expressao) {
        antesDeAlterar(null);
        Element run = execucao(lista);
        Element p = null;
        for (Element c : filhos(run, "datasetParameter")) if (c.getAttribute("name").equals(nome)) p = c;
        if (expressao == null) { if (p != null) run.removeChild(p); alterado(); return; }
        if (p == null) {
            p = criar("datasetParameter");
            p.setAttribute("name", nome);
            inserirOrdenado(run, p, ORDEM_RUN);
        }
        Element ex = filho(p, "datasetParameterExpression");
        if (ex != null) p.removeChild(ex);
        p.appendChild(expressaoNova("datasetParameterExpression", expressao));
        alterado();
    }

    /** Valores devolvidos pela lista: {variável do conjunto, variável do relatório, cálculo}. */
    public static List<String[]> retornosDaLista(Element lista) {
        List<String[]> l = new ArrayList<>();
        for (Element r : filhos(execucao(lista), "returnValue"))
            l.add(new String[]{r.getAttribute("fromVariable"), r.getAttribute("toVariable"), r.getAttribute("calculation")});
        return l;
    }

    public void adicionarRetornoDaLista(Element lista, String de, String para, String calculo) {
        antesDeAlterar(null);
        Element r = criar("returnValue");
        r.setAttribute("fromVariable", de);
        r.setAttribute("toVariable", para);
        if (calculo != null && !calculo.isEmpty() && !calculo.equals("Nothing")) r.setAttribute("calculation", calculo);
        inserirOrdenado(execucao(lista), r, ORDEM_RUN);
        alterado();
    }

    public void removerRetornoDaLista(Element lista, int indice) {
        List<Element> rs = filhos(execucao(lista), "returnValue");
        if (indice < 0 || indice >= rs.size()) return;
        antesDeAlterar(null);
        execucao(lista).removeChild(rs.get(indice));
        alterado();
    }

    /** Conjunto pedido (criado se não existe), o primeiro existente, ou um novo "Conjunto1". */
    private String conjuntoParaComponente(String pedido) {
        String ds = pedido != null && !pedido.isBlank() ? pedido : conjuntos().isEmpty() ? null : conjuntos().get(0).getAttribute("name");
        if (ds == null) ds = "Conjunto1";
        if (conjunto(ds) == null) {
            Element d = criar("subDataset");
            d.setAttribute("name", ds);
            d.setAttribute("uuid", java.util.UUID.randomUUID().toString());
            inserirOrdenado(raiz(), d, ORDEM_RAIZ);
        }
        return ds;
    }

    // ------------------------------------------------------------------ tabelas

    static final int ALTURA_CABECALHO = 20, ALTURA_DETALHE = 18;
    /** Linhas de uma tabela, na ordem em que são impressas (nome da célula, rótulo). */
    public static final String[][] LINHAS_TABELA = {{"tableHeader", "Cabeçalho da tabela"}, {"columnHeader", "Cabeçalho das colunas"},
        {"detailCell", "Detalhe (uma por linha)"}, {"columnFooter", "Rodapé das colunas"}, {"tableFooter", "Rodapé da tabela"}};
    private static final List<String> ORDEM_COLUNA = List.of("property", "propertyExpression", "printWhenExpression",
        "tableHeader", "tableFooter", "groupHeader", "groupFooter", "columnHeader", "columnFooter", "detailCell");

    private static String local(Element e) { return e.getTagName().substring(e.getTagName().indexOf(':') + 1); }

    /** Colunas (jr:column) de uma tabela, da esquerda para a direita; vazio se houver grupos de colunas. */
    public static List<Element> colunas(Element tabela) {
        List<Element> l = new ArrayList<>();
        for (Element c : filhos(componente(tabela), null)) {
            if (local(c).equals("columnGroup")) return new ArrayList<>();
            if (local(c).equals("column")) l.add(c);
        }
        return l;
    }

    /** A tabela usa recursos que o designer não edita (grupos de colunas, linhas de grupo): só pelo XML. */
    public static boolean tabelaAvancada(Element tabela) {
        for (Element c : filhos(componente(tabela), null)) {
            if (local(c).equals("columnGroup")) return true;
            if (local(c).equals("column")) for (Element f : filhos(c, null)) if (local(f).matches("groupHeader|groupFooter")) return true;
        }
        return false;
    }

    public static Element celula(Element coluna, String linha) {
        for (Element f : filhos(coluna, null)) if (local(f).equals(linha)) return f;
        return null;
    }

    /** Célula de tabela (o container dos elementos dela). */
    public static boolean ehCelula(Element el) {
        if (el == null || !(el.getParentNode() instanceof Element)) return false;
        if (el.getTagName().equals("cellContents")) return tabelaDaCelula(el) != null;
        return local((Element) el.getParentNode()).equals("column")
            && local(el).matches("tableHeader|tableFooter|columnHeader|columnFooter|detailCell|groupHeader|groupFooter");
    }

    /** Células de uma tabela ou de uma tabela cruzada, com posição: {célula, x, y, largura, altura, …}. */
    public static List<Object[]> celulasDe(Element el) {
        if (el == null) return new ArrayList<>();
        if (tipo(el).equals("table")) return celulas(el);
        if (tipo(el).equals("crosstab")) return celulasDaCruzada(el);
        return new ArrayList<>();
    }

    /** Tamanho {largura, altura} de uma célula de tabela ou de tabela cruzada. */
    public static int[] tamanhoDaCelula(Element celula) {
        for (Object[] c : celulasDe(tabelaDaCelula(celula))) if (c[0] == celula) return new int[]{(Integer) c[3], (Integer) c[4]};
        return new int[]{100, 20};
    }

    /** A tabela (componentElement) de uma célula. */
    public static Element tabelaDaCelula(Element celula) {
        for (Node n = celula; n instanceof Element; n = n.getParentNode())
            if (((Element) n).getTagName().equals("componentElement") || ((Element) n).getTagName().equals("crosstab")) return (Element) n;
        return null;
    }

    /** Linhas presentes (alguma coluna tem a célula) e a altura de cada uma. */
    public static List<Object[]> linhasDaTabela(Element tabela) {
        List<Object[]> l = new ArrayList<>();
        for (String[] lt : LINHAS_TABELA) {
            int h = -1;
            for (Element c : colunas(tabela)) { Element cel = celula(c, lt[0]); if (cel != null) h = Math.max(h, num(cel, "height", 0)); }
            if (h >= 0) l.add(new Object[]{lt[0], h});
        }
        return l;
    }

    /** Células com a posição relativa à tabela: {célula, x, y, largura, altura}. */
    public static List<Object[]> celulas(Element tabela) {
        List<Object[]> l = new ArrayList<>();
        if (tabelaAvancada(tabela)) return l;
        int y = 0;
        for (Object[] linha : linhasDaTabela(tabela)) {
            int x = 0, h = (Integer) linha[1];
            for (Element c : colunas(tabela)) {
                int w = num(c, "width", 0);
                Element cel = celula(c, (String) linha[0]);
                if (cel != null) l.add(new Object[]{cel, x, y, w, h});
                x += w;
            }
            y += h;
        }
        return l;
    }

    /** Posição da célula dentro da tabela {x, y}. */
    public static int[] posicaoDaCelula(Element celula) {
        Element t = tabelaDaCelula(celula);
        if (t != null) for (Object[] c : celulasDe(t)) if (c[0] == celula) return new int[]{(Integer) c[1], (Integer) c[2]};
        return new int[]{0, 0};
    }

    /** Prefixo do namespace dos componentes usado pela tabela (jr:, c:…), para as partes novas usarem o mesmo. */
    private static String prefixo(Element tabela) {
        String t = componente(tabela).getTagName();
        return t.contains(":") ? t.substring(0, t.indexOf(':') + 1) : "";
    }

    /** Como inserirOrdenado, comparando os nomes sem prefixo. */
    private static void inserirOrdenadoLocal(Element pai, Element novo, List<String> ordem) {
        int idx = ordem.indexOf(local(novo));
        for (Element f : filhos(pai, null)) if (ordem.indexOf(local(f)) > idx) { pai.insertBefore(novo, f); return; }
        pai.appendChild(novo);
    }

    private Element celulaNova(String px, String linha, int altura, Element conteudo) {
        Element cel = criar(px + linha);
        cel.setAttribute("height", "" + altura);
        if (!linha.equals("detailCell")) cel.setAttribute("rowSpan", "1");
        Element box = criar("box"), pen = criar("pen");
        pen.setAttribute("lineWidth", "0.5");
        pen.setAttribute("lineColor", "#BFBFBF");
        box.appendChild(pen);
        cel.appendChild(box);
        if (conteudo != null) cel.appendChild(conteudo);
        return cel;
    }

    private Element textoNaCelula(String tag, int w, int h, String texto, boolean negrito, boolean direita) {
        Element t = criar(tag), re = criar("reportElement");
        re.setAttribute("uuid", java.util.UUID.randomUUID().toString());
        re.setAttribute("x", "0"); re.setAttribute("y", "0");
        re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
        t.appendChild(re);
        Element box = criar("box");
        box.setAttribute("leftPadding", "3"); box.setAttribute("rightPadding", "3");
        t.appendChild(box);
        Element te = criar("textElement");
        te.setAttribute("verticalAlignment", "Middle");
        if (direita) te.setAttribute("textAlignment", "Right");
        if (negrito) { Element f = criar("font"); f.setAttribute("isBold", "true"); te.appendChild(f); }
        t.appendChild(te);
        if (tag.equals("textField")) {
            t.setAttribute("textAdjust", "StretchHeight");
            t.appendChild(expressaoNova("textFieldExpression", texto));
        } else {
            Element c = criar("text");
            c.appendChild(doc.createCDATASection(texto));
            t.appendChild(c);
        }
        return t;
    }

    private Element colunaNova(String px, String titulo, String expressao, int largura, boolean cabecalho, String classe) {
        boolean numerica = classe != null && classe.matches(".*(BigDecimal|Double|Float|Integer|Long|Short|Number)");
        Element c = criar(px + "column");
        c.setAttribute("width", "" + largura);
        c.setAttribute("uuid", java.util.UUID.randomUUID().toString());
        if (cabecalho) c.appendChild(celulaNova(px, "columnHeader", ALTURA_CABECALHO, textoNaCelula("staticText", largura, ALTURA_CABECALHO, titulo, true, numerica)));
        Element det = textoNaCelula("textField", largura, ALTURA_DETALHE, expressao, false, numerica);
        if (classe != null && classe.matches(".*(BigDecimal|Double|Float)")) det.setAttribute("pattern", "#,##0.00");
        c.appendChild(celulaNova(px, "detailCell", ALTURA_DETALHE, det));
        return c;
    }

    /** Título (texto fixo do cabeçalho das colunas) e conteúdo (campo do detalhe) de uma coluna. */
    public static String tituloDaColuna(Element coluna) {
        for (Element e : elementos(celula(coluna, "columnHeader"))) if (ehTexto(e)) return conteudo(e);
        return "";
    }

    public static String conteudoDaColuna(Element coluna) {
        for (Element e : elementos(celula(coluna, "detailCell"))) if (e.getTagName().equals("textField")) return conteudo(e);
        return "";
    }

    /** Nova coluna no fim (ou na posição indicada), com as mesmas linhas das outras. */
    public Element novaColuna(Element tabela, String titulo, String expressao, int largura, String classe) {
        antesDeAlterar(null);
        String px = prefixo(tabela);
        Element c = colunaNova(px, titulo, expressao, largura, celulaDaLinha(tabela, "columnHeader"), classe);
        for (Object[] l : linhasDaTabela(tabela)) {
            String linha = (String) l[0];
            if (celula(c, linha) == null) inserirOrdenadoLocal(c, celulaNova(px, linha, (Integer) l[1], null), ORDEM_COLUNA);
            else celula(c, linha).setAttribute("height", "" + l[1]);
        }
        componente(tabela).appendChild(c);
        ajustarTabela(tabela);
        alterado();
        return c;
    }

    private static boolean celulaDaLinha(Element tabela, String linha) {
        for (Element c : colunas(tabela)) if (celula(c, linha) != null) return true;
        return colunas(tabela).isEmpty() && linha.equals("columnHeader");
    }

    public void removerColuna(Element tabela, Element coluna) {
        antesDeAlterar(null);
        componente(tabela).removeChild(coluna);
        ajustarTabela(tabela);
        alterado();
    }

    public void moverColuna(Element tabela, Element coluna, int delta) {
        List<Element> cs = colunas(tabela);
        int i = cs.indexOf(coluna), j = i + delta;
        if (i < 0 || j < 0 || j >= cs.size()) return;
        antesDeAlterar(null);
        Element t = componente(tabela);
        if (delta < 0) t.insertBefore(coluna, cs.get(j));
        else t.insertBefore(coluna, cs.get(j).getNextSibling());
        alterado();
    }

    /** Largura da coluna: os elementos de dentro acompanham (os que ocupavam a largura toda continuam ocupando). */
    public void definirLarguraColuna(Element tabela, Element coluna, int largura) {
        antesDeAlterar("larguraColuna" + System.identityHashCode(coluna));
        int velha = num(coluna, "width", 0);
        largura = Math.max(1, largura);
        coluna.setAttribute("width", "" + largura);
        for (Element cel : filhos(coluna, null))
            for (Element e : elementos(cel)) {
                Element re = reportElement(e);
                int x = num(re, "x", 0), w = num(re, "width", 0);
                if (x + w >= velha || x + w > largura) re.setAttribute("width", "" + Math.max(1, largura - x));
            }
        ajustarTabela(tabela);
        alterado();
    }

    public void definirTituloColuna(Element coluna, String titulo) {
        antesDeAlterar("tituloColuna" + System.identityHashCode(coluna));
        Element cel = celula(coluna, "columnHeader");
        Element alvo = null;
        for (Element e : elementos(cel)) if (ehTexto(e)) alvo = e;
        if (alvo != null) {
            Element c = filho(alvo, alvo.getTagName().equals("staticText") ? "text" : "textFieldExpression");
            while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
            c.appendChild(doc.createCDATASection(alvo.getTagName().equals("staticText") ? titulo : "\"" + titulo.replace("\"", "\\\"") + "\""));
        } else if (cel != null) cel.appendChild(textoNaCelula("staticText", num(coluna, "width", 60), num(cel, "height", ALTURA_CABECALHO), titulo, true, false));
        alterado();
    }

    public void definirConteudoColuna(Element coluna, String expressao) {
        antesDeAlterar("conteudoColuna" + System.identityHashCode(coluna));
        Element cel = celula(coluna, "detailCell");
        Element alvo = null;
        for (Element e : elementos(cel)) if (e.getTagName().equals("textField")) alvo = e;
        if (alvo != null) {
            Element c = filho(alvo, "textFieldExpression");
            while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
            c.appendChild(doc.createCDATASection(expressao));
        } else if (cel != null) cel.appendChild(textoNaCelula("textField", num(coluna, "width", 60), num(cel, "height", ALTURA_DETALHE), expressao, false, false));
        alterado();
    }

    /** Liga ou desliga uma linha da tabela em todas as colunas. */
    public void definirLinhaDaTabela(Element tabela, String linha, boolean ligada) {
        antesDeAlterar(null);
        for (Element c : colunas(tabela)) {
            Element cel = celula(c, linha);
            if (!ligada && cel != null) c.removeChild(cel);
            if (ligada && cel == null) inserirOrdenadoLocal(c, celulaNova(prefixo(tabela), linha, linha.equals("detailCell") ? ALTURA_DETALHE : ALTURA_CABECALHO, null), ORDEM_COLUNA);
        }
        ajustarTabela(tabela);
        alterado();
    }

    public void definirAlturaLinha(Element tabela, String linha, int altura) {
        antesDeAlterar("alturaLinha" + linha + System.identityHashCode(tabela));
        for (Element c : colunas(tabela)) {
            Element cel = celula(c, linha);
            if (cel == null) continue;
            cel.setAttribute("height", "" + Math.max(0, altura));
            for (Element e : elementos(cel)) {   // quem ocupava a altura toda acompanha
                Element re = reportElement(e);
                if (num(re, "y", 0) == 0) re.setAttribute("height", "" + Math.max(1, altura));
            }
        }
        ajustarTabela(tabela);
        alterado();
    }

    /** Total da coluna no rodapé das colunas: uma variável de soma no conjunto da tabela. */
    public void definirTotalColuna(Element tabela, Element coluna, boolean total) {
        antesDeAlterar(null);
        Element ds = conjunto(execucao(tabela) == null ? "" : execucao(tabela).getAttribute("subDataset"));
        Element cel = celula(coluna, "columnFooter");
        if (!total) {
            if (cel != null) for (Element e : elementos(cel)) cel.removeChild(e);
            alterado();
            return;
        }
        if (ds == null) return;
        if (cel == null) {
            for (Element c : colunas(tabela)) if (celula(c, "columnFooter") == null) inserirOrdenadoLocal(c, celulaNova(prefixo(tabela), "columnFooter", ALTURA_DETALHE, null), ORDEM_COLUNA);
            cel = celula(coluna, "columnFooter");
        }
        String expr = conteudoDaColuna(coluna);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$F\\{([^}]*)\\}").matcher(expr);
        String base = m.find() ? m.group(1) : "COLUNA" + (colunas(tabela).indexOf(coluna) + 1);
        String nome = "TOTAL_" + base;
        for (int i = 2; existe(ds, "variable", nome); i++) nome = "TOTAL_" + base + "_" + i;
        String classe = "java.math.BigDecimal";
        Element campo = null;
        for (Element f : filhos(ds, "field")) if (f.getAttribute("name").equals(base)) campo = f;
        if (campo != null && campo.getAttribute("class").matches(".*(Integer|Long|Double|Float|Short)")) classe = campo.getAttribute("class");
        Element v = criar("variable");
        v.setAttribute("name", nome);
        v.setAttribute("class", classe);
        v.setAttribute("calculation", "Sum");
        v.appendChild(expressaoNova("variableExpression", expr));
        inserirOrdenado(ds, v, ORDEM_CONJUNTO);
        Element t = textoNaCelula("textField", num(coluna, "width", 60), num(cel, "height", ALTURA_DETALHE), "$V{" + nome + "}", true, true);
        t.setAttribute("pattern", "#,##0.00");
        cel.appendChild(t);
        ajustarTabela(tabela);
        alterado();
    }

    /** Depois de redimensionar a caixa da tabela: as colunas são esticadas ou encolhidas na mesma proporção. */
    public static void redimensionarTabela(Element tabela) {
        List<Element> cs = colunas(tabela);
        int soma = 0;
        for (Element c : cs) soma += num(c, "width", 0);
        int alvo = num(reportElement(tabela), "width", soma);
        if (cs.isEmpty() || soma <= 0 || alvo == soma) { ajustarTabela(tabela); return; }
        int usado = 0;
        for (int i = 0; i < cs.size(); i++) {
            Element c = cs.get(i);
            int velha = num(c, "width", 0), nova = i == cs.size() - 1 ? Math.max(1, alvo - usado) : Math.max(1, (int) Math.round(velha * (double) alvo / soma));
            usado += nova;
            c.setAttribute("width", "" + nova);
            for (Element cel : filhos(c, null))
                for (Element e : elementos(cel)) {
                    Element re = reportElement(e);
                    int x = num(re, "x", 0), w = num(re, "width", 0);
                    if (x + w >= velha || x + w > nova) re.setAttribute("width", "" + Math.max(1, nova - Math.min(x, nova - 1)));
                    if (x >= nova) re.setAttribute("x", "" + Math.max(0, nova - 1));
                }
        }
        ajustarTabela(tabela);
    }

    /** Total já existe no rodapé da coluna? */
    public static boolean temTotal(Element coluna) {
        Element cel = celula(coluna, "columnFooter");
        for (Element e : elementos(cel)) if (e.getTagName().equals("textField") && conteudo(e).startsWith("$V{")) return true;
        return false;
    }

    /**
     * Depois de mexer numa tabela: cada célula cresce para caber o conteúdo; todas as células de uma linha ficam
     * com a mesma altura (o JasperReports exige); a caixa da tabela acompanha a soma das colunas e das linhas.
     */
    public static void ajustarTabela(Element tabela) {
        if (tabela == null || tabelaAvancada(tabela)) return;
        for (String[] lt : LINHAS_TABELA) {
            int h = -1;
            for (Element c : colunas(tabela)) {
                Element cel = celula(c, lt[0]);
                if (cel == null) continue;
                h = Math.max(h, num(cel, "height", 0));
                for (Element e : elementos(cel)) { Element re = reportElement(e); h = Math.max(h, num(re, "y", 0) + num(re, "height", 0)); }
                for (Element e : elementos(cel)) {
                    Element re = reportElement(e);
                    if (num(re, "x", 0) + num(re, "width", 0) > num(c, "width", 0)) c.setAttribute("width", "" + (num(re, "x", 0) + num(re, "width", 0)));
                }
            }
            if (h < 0) continue;
            for (Element c : colunas(tabela)) { Element cel = celula(c, lt[0]); if (cel != null) cel.setAttribute("height", "" + h); }
        }
        int w = 0, h = 0;
        for (Element c : colunas(tabela)) w += num(c, "width", 0);
        for (Object[] l : linhasDaTabela(tabela)) h += (Integer) l[1];
        Element re = reportElement(tabela);
        if (w > 0) re.setAttribute("width", "" + w);
        if (num(re, "height", 0) < h) re.setAttribute("height", "" + h);
    }

    // ------------------------------------------------------------------ gráficos

    /** Tipos de gráfico editáveis: tag, nome. */
    public static final String[][] GRAFICOS = {{"pieChart", "Pizza"}, {"barChart", "Barras"}, {"stackedBarChart", "Barras empilhadas"},
        {"lineChart", "Linhas"}, {"areaChart", "Área"}};

    public static String nomeGrafico(String tag) {
        for (String[] g : GRAFICOS) if (g[0].equals(tag)) return "Gráfico de " + g[1].toLowerCase();
        return "Gráfico";
    }

    /** O elemento de dados do gráfico (categoryDataset, pieDataset…). */
    public static Element dadosDoGrafico(Element g) {
        for (Element c : filhos(g, null)) if (c.getTagName().endsWith("Dataset")) return c;
        return null;
    }

    /** A série (categorySeries ou pieSeries); no pieDataset antigo, o próprio pieDataset. */
    public static Element serieDoGrafico(Element g) {
        Element d = dadosDoGrafico(g);
        if (d == null) return null;
        for (Element c : filhos(d, null)) if (c.getTagName().endsWith("Series")) return c;
        return d.getTagName().equals("pieDataset") && filho(d, "keyExpression") != null ? d : null;
    }

    /** Quantas séries o gráfico tem (o painel edita a primeira). */
    public static int seriesDoGrafico(Element g) {
        int n = 0;
        for (Element c : filhos(dadosDoGrafico(g), null)) if (c.getTagName().endsWith("Series")) n++;
        return n;
    }

    /** Expressão do gráfico: "titulo", "serie", "categoria" (ou chave, na pizza) e "valor". */
    public static String expressaoDoGrafico(Element g, String qual) {
        if (qual.equals("titulo")) return expressao(filho(filho(g, "chart"), "chartTitle"), "titleExpression");
        Element s = serieDoGrafico(g);
        return s == null ? "" : expressao(s, tagDoGrafico(g, qual));
    }

    private static String tagDoGrafico(Element g, String qual) {
        switch (qual) {
            case "serie": return "seriesExpression";
            case "categoria": return g.getTagName().equals("pieChart") ? "keyExpression" : "categoryExpression";
            default: return "valueExpression";
        }
    }

    private static final List<String> ORDEM_SERIE = List.of("seriesExpression", "categoryExpression", "keyExpression", "valueExpression",
        "labelExpression", "itemHyperlink", "sectionHyperlink");

    public void definirExpressaoDoGrafico(Element g, String qual, String valor) {
        antesDeAlterar("grafico" + qual + System.identityHashCode(g));
        if (qual.equals("titulo")) {
            Element ch = filho(g, "chart"), t = filho(ch, "chartTitle");
            if (t == null) { t = criar("chartTitle"); inserirOrdenado(ch, t, List.of("reportElement", "box", "chartTitle", "chartSubtitle", "chartLegend")); }
            textoFilho(t, "titleExpression", valor, List.of("font", "titleExpression"));
        } else {
            Element s = serieDoGrafico(g);
            if (s == null) {
                Element d = dadosDoGrafico(g);
                s = criar(g.getTagName().equals("pieChart") ? "pieSeries" : "categorySeries");
                d.appendChild(s);
            }
            if (qual.equals("serie") && g.getTagName().equals("pieChart")) return;
            textoFilho(s, tagDoGrafico(g, qual), valor, ORDEM_SERIE);
        }
        alterado();
    }

    /** Preenche o gráfico novo: título, dados (série, categoria e valor) e o plot; momento de avaliar conforme a seção. */
    private void montarGrafico(Element g, Element container, String conjunto) {
        Element ch = filho(g, "chart");
        Element t = criar("chartTitle");
        t.appendChild(expressaoNova("titleExpression", "\"" + nomeGrafico(g.getTagName()) + "\""));
        ch.appendChild(t);
        ch.appendChild(criar("chartSubtitle"));
        ch.appendChild(criar("chartLegend"));
        Element ds = conjunto == null ? null : conjunto(conjunto);
        Element dados = criar(g.getTagName().equals("pieChart") ? "pieDataset" : "categoryDataset");
        Element d = criar("dataset");
        // seção do gráfico: no título e nos cabeçalhos, só no fim do relatório os dados estão completos
        String secao = secaoDe(container);
        Element grupo = null;
        for (Node n = container; n instanceof Element; n = n.getParentNode())
            if (((Element) n).getTagName().equals("group")) grupo = (Element) n;
        if (grupo != null && secao.equals("groupFooter")) {
            d.setAttribute("resetType", "Group"); d.setAttribute("resetGroup", grupo.getAttribute("name"));
            ch.setAttribute("evaluationTime", "Group"); ch.setAttribute("evaluationGroup", grupo.getAttribute("name"));
        } else if (!secao.matches("summary|detail") && ds == null) ch.setAttribute("evaluationTime", "Report");
        dados.appendChild(d);
        if (ds != null) {
            Element run = criar("datasetRun");
            run.setAttribute("subDataset", ds.getAttribute("name"));
            run.setAttribute("uuid", java.util.UUID.randomUUID().toString());
            run.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
            d.appendChild(run);
        }
        List<Element> campos = filhos(ds == null ? raiz() : ds, "field");
        String cat = null, val = null;
        for (Element f : campos) {
            String c = f.getAttribute("class").isEmpty() ? "java.lang.String" : f.getAttribute("class");
            if (cat == null && c.equals("java.lang.String")) cat = "$F{" + f.getAttribute("name") + "}";
            if (val == null && c.matches(".*(BigDecimal|Double|Float)")) val = "$F{" + f.getAttribute("name") + "}";
        }
        // valor: de preferência um campo com decimais (valor, preço); senão, um inteiro (quantidade)
        if (val == null) for (Element f : campos) if (val == null && f.getAttribute("class").matches(".*(Integer|Long|Short)")) val = "$F{" + f.getAttribute("name") + "}";
        if (cat == null) cat = "\"Categoria\"";
        if (val == null) val = "1";
        Element s = criar(g.getTagName().equals("pieChart") ? "pieSeries" : "categorySeries");
        if (!g.getTagName().equals("pieChart")) s.appendChild(expressaoNova("seriesExpression", "\"Total\""));
        s.appendChild(expressaoNova(g.getTagName().equals("pieChart") ? "keyExpression" : "categoryExpression", cat));
        s.appendChild(expressaoNova("valueExpression", val));
        dados.appendChild(s);
        g.appendChild(dados);
        g.appendChild(plotNovo(g.getTagName()));
    }

    private Element plotNovo(String tag) {
        String nome = tag.equals("pieChart") ? "piePlot" : tag.endsWith("BarChart") || tag.equals("barChart") ? "barPlot"
            : tag.equals("lineChart") ? "linePlot" : "areaPlot";
        Element p = criar(nome);
        p.appendChild(criar("plot"));
        if (nome.equals("barPlot") || nome.equals("piePlot")) p.appendChild(criar("itemLabel"));
        return p;
    }

    /** Troca o tipo do gráfico mantendo título, posição, dados e expressões. Devolve o elemento novo. */
    public Element mudarTipoGrafico(Element g, String tag) {
        if (g.getTagName().equals(tag)) return g;
        antesDeAlterar(null);
        String cat = expressaoDoGrafico(g, "categoria"), val = expressaoDoGrafico(g, "valor"), ser = expressaoDoGrafico(g, "serie");
        Element novo = criar(tag);
        Element ch = filho(g, "chart");
        novo.appendChild(ch);
        Element dadosVelhos = dadosDoGrafico(g);
        Element dados = criar(tag.equals("pieChart") ? "pieDataset" : "categoryDataset");
        Element d = filho(dadosVelhos, "dataset");
        if (d != null) dados.appendChild(d);
        if (tag.equals("pieChart") || dadosVelhos.getTagName().equals("pieDataset") || !dadosVelhos.getTagName().equals("categoryDataset")) {
            Element s = criar(tag.equals("pieChart") ? "pieSeries" : "categorySeries");
            if (!tag.equals("pieChart")) s.appendChild(expressaoNova("seriesExpression", ser.isEmpty() ? "\"Total\"" : ser));
            s.appendChild(expressaoNova(tag.equals("pieChart") ? "keyExpression" : "categoryExpression", cat.isEmpty() ? "\"Categoria\"" : cat));
            s.appendChild(expressaoNova("valueExpression", val.isEmpty() ? "1" : val));
            dados.appendChild(s);
        } else {
            // de categorias para categorias: as séries vão como estão
            for (Element c : filhos(dadosVelhos, null)) if (!c.getTagName().equals("dataset")) dados.appendChild(c);
        }
        novo.appendChild(dados);
        novo.appendChild(plotNovo(tag));
        g.getParentNode().replaceChild(novo, g);
        alterado();
        return novo;
    }

    public static boolean legendaDoGrafico(Element g) { return !"false".equals(filho(g, "chart").getAttribute("isShowLegend")); }

    public void definirLegendaDoGrafico(Element g, boolean mostrar) {
        antesDeAlterar(null);
        Element ch = filho(g, "chart");
        if (mostrar) ch.removeAttribute("isShowLegend"); else ch.setAttribute("isShowLegend", "false");
        alterado();
    }

    /** Momento de avaliar o gráfico (Now, Report, Page, Group), com o grupo quando for o caso. */
    public void definirAvaliacaoDoGrafico(Element g, String quando, String grupo) {
        antesDeAlterar(null);
        Element ch = filho(g, "chart");
        if (quando == null || quando.equals("Now")) ch.removeAttribute("evaluationTime"); else ch.setAttribute("evaluationTime", quando);
        if ("Group".equals(quando) && grupo != null) ch.setAttribute("evaluationGroup", grupo); else ch.removeAttribute("evaluationGroup");
        alterado();
    }

    // ------------------------------------------------------------------ tabela cruzada (crosstab)

    static final int CRUZ_LARGURA = 70, CRUZ_ALTURA = 20, CRUZ_CABECALHO = 90;
    /** Cálculos da medida: valor, nome. */
    public static final String[][] CALCULOS_CRUZADA = {{"Sum", "Soma"}, {"Count", "Contagem"}, {"Average", "Média"}, {"Highest", "Maior"},
        {"Lowest", "Menor"}, {"DistinctCount", "Contagem de diferentes"}};

    public static List<Element> gruposDaCruzada(Element ct, String tag) { return filhos(ct, tag); }
    public static List<Element> medidas(Element ct) { return filhos(ct, "measure"); }

    private Element conteudoDeCelula(String cor, Element elemento) {
        Element cc = criar("cellContents");
        if (cor != null) { cc.setAttribute("backcolor", cor); cc.setAttribute("mode", "Opaque"); }
        Element box = criar("box"), pen = criar("pen");
        pen.setAttribute("lineWidth", "0.5"); pen.setAttribute("lineColor", "#BFBFBF");
        box.appendChild(pen); cc.appendChild(box);
        if (elemento != null) cc.appendChild(elemento);
        return cc;
    }

    private static String nomeLivre(Element ct, String base) {
        String b = base.replaceAll("[^A-Za-z0-9_]", "_");
        if (b.isEmpty() || !Character.isJavaIdentifierStart(b.charAt(0))) b = "G" + b;
        Set<String> usados = new HashSet<>();
        for (String t : new String[]{"rowGroup", "columnGroup", "measure", "crosstabParameter"}) for (Element e : filhos(ct, t)) usados.add(e.getAttribute("name"));
        String n = b;
        for (int i = 2; usados.contains(n); i++) n = b + i;
        return n;
    }

    /** Tabela cruzada nova: linhas por um campo, colunas por outro, soma de um valor, com totais. */
    private void montarCrosstab(Element ct, Element container, String conjunto) {
        Element ds = conjunto == null ? null : conjunto(conjunto);
        Element cd = criar("crosstabDataset"), d = criar("dataset");
        String secao = secaoDe(container);
        Element grupo = null;
        for (Node n = container; n instanceof Element; n = n.getParentNode()) if (((Element) n).getTagName().equals("group")) grupo = (Element) n;
        if (grupo != null && secao.equals("groupFooter")) { d.setAttribute("resetType", "Group"); d.setAttribute("resetGroup", grupo.getAttribute("name")); }
        cd.appendChild(d);
        if (ds != null) {
            Element run = criar("datasetRun");
            run.setAttribute("subDataset", ds.getAttribute("name"));
            run.setAttribute("uuid", java.util.UUID.randomUUID().toString());
            run.appendChild(expressaoNova("connectionExpression", "$P{REPORT_CONNECTION}"));
            d.appendChild(run);
        }
        ct.appendChild(cd);
        List<Element> campos = filhos(ds == null ? raiz() : ds, "field");
        Element linha = null, coluna = null, valor = null;
        for (Element f : campos) {
            String c = f.getAttribute("class").isEmpty() ? "java.lang.String" : f.getAttribute("class");
            if (c.equals("java.lang.String")) { if (linha == null) linha = f; else if (coluna == null) coluna = f; }
            if (valor == null && c.matches(".*(BigDecimal|Double|Float)")) valor = f;
        }
        for (String tipos : new String[]{".*(Date|Timestamp)", ".*(Integer|Long|Short)"})
            if (coluna == null) for (Element f : campos) if (coluna == null && f != linha && f.getAttribute("class").matches(tipos)) coluna = f;
        if (valor == null) for (Element f : campos) if (valor == null && f != coluna && f.getAttribute("class").matches(".*(Integer|Long|Short)")) valor = f;
        String nl = nomeLivre(ct, linha == null ? "LINHA" : linha.getAttribute("name"));
        Element rg = criar("rowGroup");
        rg.setAttribute("name", nl); rg.setAttribute("width", "" + CRUZ_CABECALHO); rg.setAttribute("totalPosition", "End");
        rg.appendChild(bucketNovo(linha == null ? "\"Linha\"" : "$F{" + linha.getAttribute("name") + "}", linha == null ? "java.lang.String" : classeOu(linha, "java.lang.String")));
        ct.appendChild(rg);
        String nc = nomeLivre(ct, coluna == null ? "COLUNA" : coluna.getAttribute("name"));
        Element cg = criar("columnGroup");
        cg.setAttribute("name", nc); cg.setAttribute("height", "" + CRUZ_ALTURA); cg.setAttribute("totalPosition", "End");
        cg.appendChild(bucketNovo(coluna == null ? "\"Coluna\"" : "$F{" + coluna.getAttribute("name") + "}", coluna == null ? "java.lang.String" : classeOu(coluna, "java.lang.String")));
        ct.appendChild(cg);
        String nm = nomeLivre(ct, (valor == null ? "QTD" : valor.getAttribute("name")) + "_" + (valor == null ? "CONTAGEM" : "SOMA"));
        Element m = criar("measure");
        m.setAttribute("name", nm);
        m.setAttribute("class", valor == null ? "java.lang.Integer" : classeOu(valor, "java.math.BigDecimal"));
        m.setAttribute("calculation", valor == null ? "Count" : "Sum");
        m.appendChild(expressaoNova("measureExpression", valor == null ? (linha == null ? "1" : "$F{" + linha.getAttribute("name") + "}") : "$F{" + valor.getAttribute("name") + "}"));
        ct.appendChild(m);
        // cabeçalhos e células
        rg.appendChild(cabecalhoCruz("crosstabRowHeader", "$V{" + nl + "}", CRUZ_CABECALHO, CRUZ_ALTURA, false, "#F2F5F9"));
        rg.appendChild(cabecalhoCruz("crosstabTotalRowHeader", null, CRUZ_CABECALHO, CRUZ_ALTURA, true, "#E4EAF2"));
        cg.appendChild(cabecalhoCruz("crosstabColumnHeader", "$V{" + nc + "}", CRUZ_LARGURA, CRUZ_ALTURA, false, "#F2F5F9"));
        cg.appendChild(cabecalhoCruz("crosstabTotalColumnHeader", null, CRUZ_LARGURA, CRUZ_ALTURA, true, "#E4EAF2"));
        for (String[] t : new String[][]{{null, null}, {nl, null}, {null, nc}, {nl, nc}}) ct.appendChild(celulaCruz(ct, t[0], t[1], CRUZ_LARGURA, CRUZ_ALTURA));
        for (Element g : new Element[]{rg, cg}) {   // datas nos cabeçalhos: dd/MM/yyyy
            String cls = filho(g, "bucket").getAttribute("class");
            if (cls.matches(".*(Date|Timestamp)"))
                for (Element h : filhos(g, null)) for (Element e : elementos(filho(h, "cellContents"))) if (e.getTagName().equals("textField")) e.setAttribute("pattern", "dd/MM/yyyy");
        }
        Element re = reportElement(ct);
        re.setAttribute("width", "" + Math.max(num(re, "width", 0), CRUZ_CABECALHO + 2 * CRUZ_LARGURA));
        re.setAttribute("height", "" + Math.max(num(re, "height", 0), 3 * CRUZ_ALTURA));
    }

    private Element bucketNovo(String expressao, String classe) {
        Element b = criar("bucket");
        b.setAttribute("class", classe);
        b.appendChild(expressaoNova("bucketExpression", expressao));
        return b;
    }

    private Element cabecalhoCruz(String tag, String expressao, int w, int h, boolean total, String cor) {
        Element c = criar(tag);
        Element t = expressao == null ? textoNaCelula("staticText", w, h, "Total", true, false) : textoNaCelula("textField", w, h, expressao, false, false);
        if (expressao != null) t.removeAttribute("textAdjust");
        c.appendChild(conteudoDeCelula(cor, t));
        return c;
    }

    /** Célula de valor (crosstabCell): base, total da linha, total da coluna ou total geral. */
    private Element celulaCruz(Element ct, String totalLinha, String totalColuna, int w, int h) {
        Element m = medidas(ct).isEmpty() ? null : medidas(ct).get(0);
        Element c = criar("crosstabCell");
        c.setAttribute("width", "" + w); c.setAttribute("height", "" + h);
        if (totalLinha != null) c.setAttribute("rowTotalGroup", totalLinha);
        if (totalColuna != null) c.setAttribute("columnTotalGroup", totalColuna);
        boolean total = totalLinha != null || totalColuna != null;
        Element t = textoNaCelula("textField", w, h, m == null ? "\"\"" : "$V{" + m.getAttribute("name") + "}", total, true);
        t.removeAttribute("textAdjust");
        if (m != null && m.getAttribute("class").matches(".*(BigDecimal|Double|Float)")) t.setAttribute("pattern", "#,##0.00");
        c.appendChild(conteudoDeCelula(total ? "#E4EAF2" : null, t));
        return c;
    }

    /** Células de valor e dos cabeçalhos, com a posição relativa à tabela cruzada: {cellContents, x, y, largura, altura, rótulo}. */
    public static List<Object[]> celulasDaCruzada(Element ct) {
        List<Object[]> l = new ArrayList<>();
        List<Element> rgs = filhos(ct, "rowGroup"), cgs = filhos(ct, "columnGroup");
        Map<String, Element> cel = new HashMap<>();
        for (Element c : filhos(ct, "crosstabCell")) cel.put(c.getAttribute("rowTotalGroup") + "|" + c.getAttribute("columnTotalGroup"), c);
        Element base = cel.get("|");
        int W = num(base, "width", CRUZ_LARGURA), H = num(base, "height", CRUZ_ALTURA);
        // colunas de dados: a base e, de dentro para fora, o total de cada grupo de colunas
        List<String> cols = new ArrayList<>(), lins = new ArrayList<>();
        cols.add("");
        for (int j = cgs.size() - 1; j >= 0; j--) if (!"None".equals(cgs.get(j).getAttribute("totalPosition")) && !cgs.get(j).getAttribute("totalPosition").isEmpty()) cols.add(cgs.get(j).getAttribute("name"));
        lins.add("");
        for (int i = rgs.size() - 1; i >= 0; i--) if (!"None".equals(rgs.get(i).getAttribute("totalPosition")) && !rgs.get(i).getAttribute("totalPosition").isEmpty()) lins.add(rgs.get(i).getAttribute("name"));
        int esquerda = 0, topo = 0;
        for (Element r : rgs) esquerda += num(r, "width", 0);
        for (Element c : cgs) topo += num(c, "height", 0);
        int[] xs = new int[cols.size()], ws = new int[cols.size()], ys = new int[lins.size()], hs = new int[lins.size()];
        int x = esquerda;
        for (int j = 0; j < cols.size(); j++) { Element c = cel.get("|" + cols.get(j)); ws[j] = num(c, "width", W); xs[j] = x; x += ws[j]; }
        int y = topo;
        for (int i = 0; i < lins.size(); i++) { Element c = cel.get(lins.get(i) + "|"); hs[i] = num(c, "height", H); ys[i] = y; y += hs[i]; }
        for (int i = 0; i < lins.size(); i++) for (int j = 0; j < cols.size(); j++) {
            Element c = cel.get(lins.get(i) + "|" + cols.get(j));
            if (c != null && filho(c, "cellContents") != null) l.add(new Object[]{filho(c, "cellContents"), xs[j], ys[i], ws[j], hs[i], "valor"});
        }
        // cabeçalhos das colunas: grupo j ocupa a linha j; o total do grupo, da linha j até o fim
        int yj = 0;
        for (int j = 0; j < cgs.size(); j++) {
            Element g = cgs.get(j);
            int hj = num(g, "height", 0);
            Element h = filho(filho(g, "crosstabColumnHeader"), "cellContents");
            int larg = ws[0];
            for (int k = 1; k < cols.size(); k++) for (int q = j + 1; q < cgs.size(); q++) if (cols.get(k).equals(cgs.get(q).getAttribute("name"))) larg += ws[k];
            if (h != null) l.add(new Object[]{h, esquerda, yj, larg, hj, "grupo " + g.getAttribute("name")});
            int k = cols.indexOf(g.getAttribute("name"));
            Element t = filho(filho(g, "crosstabTotalColumnHeader"), "cellContents");
            if (k > 0 && t != null) l.add(new Object[]{t, xs[k], yj, ws[k], topo - yj, "total"});
            yj += hj;
        }
        int xi = 0;
        for (int i = 0; i < rgs.size(); i++) {
            Element g = rgs.get(i);
            int wi = num(g, "width", 0);
            Element h = filho(filho(g, "crosstabRowHeader"), "cellContents");
            int alt = hs[0];
            for (int k = 1; k < lins.size(); k++) for (int q = i + 1; q < rgs.size(); q++) if (lins.get(k).equals(rgs.get(q).getAttribute("name"))) alt += hs[k];
            if (h != null) l.add(new Object[]{h, xi, topo, wi, alt, "grupo " + g.getAttribute("name")});
            int k = lins.indexOf(g.getAttribute("name"));
            Element t = filho(filho(g, "crosstabTotalRowHeader"), "cellContents");
            if (k > 0 && t != null) l.add(new Object[]{t, xi, ys[k], esquerda - xi, hs[k], "total"});
            xi += wi;
        }
        Element canto = filho(filho(ct, "crosstabHeaderCell"), "cellContents");
        if (canto != null) l.add(new Object[]{canto, 0, 0, esquerda, topo, "canto"});
        return l;
    }

    /** Expressão do grupo (bucket) e a classe: a do campo, quando a expressão é só um campo. */
    public void definirGrupoDaCruzada(Element grupo, String expressao) {
        antesDeAlterar("grupoCruz" + System.identityHashCode(grupo));
        Element b = filho(grupo, "bucket");
        textoFilho(b, "bucketExpression", expressao, List.of("bucketExpression", "orderByExpression", "comparatorExpression"));
        Matcher m = Pattern.compile("\\s*\\$F\\{([^}]*)\\}\\s*").matcher(expressao);
        if (m.matches()) {
            Element ds = datasetDe(b);
            for (Element f : filhos(ds, "field")) if (f.getAttribute("name").equals(m.group(1))) b.setAttribute("class", classeOu(f, "java.lang.String"));
        } else if (expressao.trim().startsWith("\"")) b.setAttribute("class", "java.lang.String");
        boolean data = b.getAttribute("class").matches(".*(Date|Timestamp)");
        for (Element h : filhos(grupo, null))
            for (Element e : elementos(filho(h, "cellContents")))
                if (e.getTagName().equals("textField") && conteudo(e).equals("$V{" + grupo.getAttribute("name") + "}")) {
                    if (data && e.getAttribute("pattern").isEmpty()) e.setAttribute("pattern", "dd/MM/yyyy");
                    if (!data && e.getAttribute("pattern").matches(".*[dMy].*")) e.removeAttribute("pattern");
                }
        alterado();
    }

    /** Valor (medida): expressão, cálculo e classe (contagem é Integer; senão, a do campo, quando é só um campo). */
    public void definirMedida(Element medida, String expressao, String calculo) {
        antesDeAlterar("medida" + System.identityHashCode(medida));
        if (expressao != null) textoFilho(medida, "measureExpression", expressao, List.of("measureExpression"));
        if (calculo != null) medida.setAttribute("calculation", calculo);
        String expr = expressao(medida, "measureExpression"), calc = medida.getAttribute("calculation");
        if (calc.matches("Count|DistinctCount")) medida.setAttribute("class", "java.lang.Integer");
        else {
            Matcher m = Pattern.compile("\\s*\\$F\\{([^}]*)\\}\\s*").matcher(expr);
            Element ds = datasetDe(medida);
            String cls = null;
            if (m.matches()) for (Element f : filhos(ds, "field")) if (f.getAttribute("name").equals(m.group(1))) cls = classeOu(f, "java.lang.String");
            if (cls != null && calc.equals("Average") && cls.matches(".*(Integer|Long|Short)")) cls = "java.math.BigDecimal";
            if (cls != null) medida.setAttribute("class", cls);
            else if (medida.getAttribute("class").equals("java.lang.Integer") && calc.equals("Average")) medida.setAttribute("class", "java.math.BigDecimal");
        }
        // formato dos valores acompanha a classe
        boolean decimal = medida.getAttribute("class").matches(".*(BigDecimal|Double|Float)");
        Element ct = (Element) medida.getParentNode();
        for (Element c : filhos(ct, "crosstabCell"))
            for (Element e : elementos(filho(c, "cellContents")))
                if (e.getTagName().equals("textField") && conteudo(e).equals("$V{" + medida.getAttribute("name") + "}")) {
                    if (decimal) { if (e.getAttribute("pattern").isEmpty()) e.setAttribute("pattern", "#,##0.00"); } else e.removeAttribute("pattern");
                }
        alterado();
    }

    /** Liga ou desliga o total de um grupo (linha ou coluna de total). */
    public void definirTotalDaCruzada(Element grupo, boolean total) {
        antesDeAlterar(null);
        Element ct = (Element) grupo.getParentNode();
        boolean linha = grupo.getTagName().equals("rowGroup");
        String nome = grupo.getAttribute("name"), attr = linha ? "rowTotalGroup" : "columnTotalGroup";
        String tagTotal = linha ? "crosstabTotalRowHeader" : "crosstabTotalColumnHeader";
        if (!total) {
            grupo.setAttribute("totalPosition", "None");
            Element h = filho(grupo, tagTotal);
            if (h != null) grupo.removeChild(h);
            for (Element c : filhos(ct, "crosstabCell")) if (c.getAttribute(attr).equals(nome)) ct.removeChild(c);
        } else {
            grupo.setAttribute("totalPosition", "End");
            if (filho(grupo, tagTotal) == null)
                grupo.appendChild(cabecalhoCruz(tagTotal, null, linha ? num(grupo, "width", CRUZ_CABECALHO) : CRUZ_LARGURA, linha ? CRUZ_ALTURA : num(grupo, "height", CRUZ_ALTURA), true, "#E4EAF2"));
            Set<String> existentes = new HashSet<>();
            for (Element c : filhos(ct, "crosstabCell")) existentes.add(c.getAttribute("rowTotalGroup") + "|" + c.getAttribute("columnTotalGroup"));
            List<String> outros = new ArrayList<>();
            outros.add("");
            for (Element g : filhos(ct, linha ? "columnGroup" : "rowGroup")) if (!"None".equals(g.getAttribute("totalPosition")) && !g.getAttribute("totalPosition").isEmpty()) outros.add(g.getAttribute("name"));
            Element base = null;
            for (Element c : filhos(ct, "crosstabCell")) if (c.getAttribute("rowTotalGroup").isEmpty() && c.getAttribute("columnTotalGroup").isEmpty()) base = c;
            int w = num(base, "width", CRUZ_LARGURA), h = num(base, "height", CRUZ_ALTURA);
            for (String o : outros) {
                String tl = linha ? nome : o, tc = linha ? o : nome;
                if (existentes.contains(tl + "|" + tc)) continue;
                Element c = celulaCruz(ct, tl.isEmpty() ? null : tl, tc.isEmpty() ? null : tc, w, h);
                Element ref = filho(ct, "whenNoDataCell");
                ct.insertBefore(c, ref);
            }
        }
        alterado();
    }

    /** Tamanho das células de valor (todas iguais) e do cabeçalho das linhas / colunas. */
    public void definirTamanhoDaCruzada(Element ct, int largura, int altura, int larguraCabecalho, int alturaCabecalho) {
        antesDeAlterar("tamCruz" + System.identityHashCode(ct));
        java.util.function.BiConsumer<Element, int[]> ajustar = (cc, wh) -> {   // wh = {larguraVelha, alturaVelha, larguraNova, alturaNova}
            for (Element e : elementos(cc)) {
                Element re = reportElement(e);
                int x = num(re, "x", 0), y = num(re, "y", 0), w = num(re, "width", 0), h = num(re, "height", 0);
                if (wh[2] > 0 && (x + w >= wh[0] || x + w > wh[2])) re.setAttribute("width", "" + Math.max(1, wh[2] - Math.min(x, wh[2] - 1)));
                if (wh[3] > 0 && (y + h >= wh[1] || y + h > wh[3])) re.setAttribute("height", "" + Math.max(1, wh[3] - Math.min(y, wh[3] - 1)));
            }
        };
        int bw = CRUZ_LARGURA, bh = CRUZ_ALTURA;
        for (Element c : filhos(ct, "crosstabCell"))
            if (c.getAttribute("rowTotalGroup").isEmpty() && c.getAttribute("columnTotalGroup").isEmpty()) { bw = num(c, "width", bw); bh = num(c, "height", bh); }
        for (Element c : filhos(ct, "crosstabCell")) {
            int ow = num(c, "width", largura), oh = num(c, "height", altura);
            if (largura > 0) c.setAttribute("width", "" + largura);
            if (altura > 0) c.setAttribute("height", "" + altura);
            ajustar.accept(filho(c, "cellContents"), new int[]{ow, oh, largura, altura});
        }
        for (Element g : filhos(ct, "rowGroup")) {
            int ow = num(g, "width", 0);
            if (larguraCabecalho > 0) g.setAttribute("width", "" + larguraCabecalho);
            for (String t : new String[]{"crosstabRowHeader", "crosstabTotalRowHeader"})
                ajustar.accept(filho(filho(g, t), "cellContents"), new int[]{ow, bh, larguraCabecalho, altura});
        }
        for (Element g : filhos(ct, "columnGroup")) {
            int oh = num(g, "height", 0);
            if (alturaCabecalho > 0) g.setAttribute("height", "" + alturaCabecalho);
            for (String t : new String[]{"crosstabColumnHeader", "crosstabTotalColumnHeader"})
                ajustar.accept(filho(filho(g, t), "cellContents"), new int[]{bw, oh, largura, alturaCabecalho});
        }
        alterado();
    }

    /** Altura de cada item da lista (listContents) e repetição na horizontal. */
    public void definirItemDaLista(Element lista, int altura, int largura, boolean horizontal) {
        antesDeAlterar(null);
        Element in = interior(lista);
        in.setAttribute("height", "" + Math.max(1, altura));
        in.setAttribute("width", "" + (largura > 0 ? largura : num(reportElement(lista), "width", 1)));
        Element l = componente(lista);
        l.setAttribute("printOrder", horizontal ? "Horizontal" : "Vertical");
        Element re = reportElement(lista);
        if (num(re, "height", 0) < altura) re.setAttribute("height", "" + altura);
        ajustarContainers((Element) lista.getParentNode());
        alterado();
    }

    // ------------------------------------------------------------------ edição de campos, parâmetros e variáveis

    /** Renomeia um campo, parâmetro, variável ou grupo e atualiza todas as expressões que o usam. */
    public void renomear(Element item, String novo) {
        String tag = item.getTagName(), velho = item.getAttribute("name");
        Element conjunto = (Element) item.getParentNode();
        if (tag.equals("subDataset")) { renomearConjunto(item, novo); return; }
        if (velho.equals(novo) || existe(conjunto, tag, novo)) return;
        antesDeAlterar(null);
        renomearItem(item, novo);
        alterado();
    }

    /** Renomeia e atualiza as referências (sem registrar desfazer). */
    private void renomearItem(Element item, String novo) {
        String tag = item.getTagName(), velho = item.getAttribute("name");
        Element conjunto = (Element) item.getParentNode();
        item.setAttribute("name", novo);
        Map<String, String> trocas = new LinkedHashMap<>();
        switch (tag) {
            case "field": trocas.put("$F{" + velho + "}", "$F{" + novo + "}"); break;
            case "parameter": trocas.put("$P{" + velho + "}", "$P{" + novo + "}"); trocas.put("$P!{" + velho + "}", "$P!{" + novo + "}"); break;
            case "variable": trocas.put("$V{" + velho + "}", "$V{" + novo + "}"); break;
            case "group":
                trocas.put("$V{" + velho + "_COUNT}", "$V{" + novo + "_COUNT}");
                for (String a : new String[]{"resetGroup", "incrementGroup", "evaluationGroup", "printWhenGroupChanges"}) {
                    NodeList todos = doc.getElementsByTagName("*");
                    for (int i = 0; i < todos.getLength(); i++) {
                        Element e = (Element) todos.item(i);
                        if (velho.equals(e.getAttribute(a))) e.setAttribute(a, novo);
                    }
                }
                break;
            default: break;
        }
        // só nas expressões do mesmo conjunto de dados (um campo de um subDataset pode ter o nome de um do relatório)
        trocarTextos(doc.getDocumentElement(), trocas, conjunto);
        // ligações por nome: parâmetros passados ao conjunto e valores devolvidos pelas listas
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            String local = e.getTagName().substring(e.getTagName().indexOf(':') + 1);
            if (local.equals("returnValue") && ((Element) e.getParentNode()).getTagName().equals("subreport") && tag.equals("variable")
                && conjunto == datasetDe((Element) e.getParentNode()) && velho.equals(e.getAttribute("toVariable"))) e.setAttribute("toVariable", novo);
            Element run = local.equals("datasetParameter") || local.equals("returnValue") ? (Element) e.getParentNode() : null;
            if (run == null || !run.getTagName().endsWith("datasetRun")) continue;
            boolean doConjunto = conjunto.getTagName().equals("subDataset") && conjunto.getAttribute("name").equals(run.getAttribute("subDataset"));
            if (local.equals("datasetParameter") && tag.equals("parameter") && doConjunto && velho.equals(e.getAttribute("name"))) e.setAttribute("name", novo);
            if (local.equals("returnValue") && tag.equals("variable") && doConjunto && velho.equals(e.getAttribute("fromVariable"))) e.setAttribute("fromVariable", novo);
            if (local.equals("returnValue") && tag.equals("variable") && conjunto == raiz() && velho.equals(e.getAttribute("toVariable"))) e.setAttribute("toVariable", novo);
        }
    }

    private void renomearConjunto(Element ds, String novo) {
        String velho = ds.getAttribute("name");
        if (velho.equals(novo) || existe(raiz(), "subDataset", novo)) return;
        antesDeAlterar(null);
        ds.setAttribute("name", novo);
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            if (e.getTagName().endsWith("datasetRun") && velho.equals(e.getAttribute("subDataset"))) e.setAttribute("subDataset", novo);
        }
        alterado();
    }

    private static void trocarTextos(Node n, Map<String, String> trocas) { trocarTextos(n, trocas, null); }

    /** Troca textos nas expressões; com conjunto, só nas expressões (e na consulta) daquele conjunto de dados. */
    private static void trocarTextos(Node n, Map<String, String> trocas, Element conjunto) {
        if (n.getNodeType() == Node.CDATA_SECTION_NODE || n.getNodeType() == Node.TEXT_NODE) {
            if (conjunto != null && n.getParentNode() instanceof Element) {
                Element pai = (Element) n.getParentNode();
                Element ds = pai.getTagName().equals("queryString") ? (Element) pai.getParentNode() : datasetDe(pai);
                if (ds != conjunto) return;
            }
            String v = n.getNodeValue(), o = v;
            for (Map.Entry<String, String> t : trocas.entrySet()) v = v.replace(t.getKey(), t.getValue());
            if (!v.equals(o)) n.setNodeValue(v);
            return;
        }
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) trocarTextos(c, trocas, conjunto);
    }

    /** Lugares que usam $F{nome}, $P{nome}, $V{nome}: quantidade de expressões. */
    public int usos(Element item) {
        String nome = item.getAttribute("name");
        String marca = item.getTagName().equals("field") ? "$F{" + nome + "}" : item.getTagName().equals("parameter") ? "{" + nome + "}"
            : item.getTagName().equals("group") ? "$V{" + nome + "_COUNT}" : "$V{" + nome + "}";
        int n = 0;
        for (Expressao e : expressoes()) if (e.texto.contains(item.getTagName().equals("parameter") ? "$P" + marca : marca)
            || item.getTagName().equals("parameter") && e.texto.contains("$P!" + marca)) n++;
        if (item.getTagName().equals("parameter") && consulta().contains("{" + nome + "}")) n++;
        return n;
    }

    /** Altera o texto de uma expressão-filha (cria na posição indicada pela ordem; vazio remove). */
    void textoFilho(Element pai, String tag, String valor, List<String> ordem) {
        Element c = filho(pai, tag);
        if (valor == null || valor.isBlank()) { if (c != null) pai.removeChild(c); return; }
        if (c == null) { c = criar(tag); inserirOrdenado(pai, c, ordem); }
        while (c.getFirstChild() != null) c.removeChild(c.getFirstChild());
        c.appendChild(doc.createCDATASection(valor));
    }

    private static final List<String> ORDEM_PARAMETRO = List.of("property", "parameterDescription", "defaultValueExpression");
    private static final List<String> ORDEM_CAMPO = List.of("property", "fieldDescription");
    private static final List<String> ORDEM_VARIAVEL = List.of("variableExpression", "initialValueExpression");
    private static final List<String> ORDEM_GRUPO = List.of("groupExpression", "groupHeader", "groupFooter");

    /** Edita um campo: tipo e descrição. */
    public void editarCampo(Element f, String classe, String descricao) {
        antesDeAlterar(null);
        f.setAttribute("class", classe);
        textoFilho(f, "fieldDescription", descricao, ORDEM_CAMPO);
        alterado();
    }

    /** Edita um parâmetro: tipo, descrição, valor padrão e se é pedido ao usuário. */
    public void editarParametro(Element p, String classe, String descricao, String padrao, boolean pedir) {
        antesDeAlterar(null);
        p.setAttribute("class", classe);
        if (pedir) p.removeAttribute("isForPrompting"); else p.setAttribute("isForPrompting", "false");
        textoFilho(p, "parameterDescription", descricao, ORDEM_PARAMETRO);
        textoFilho(p, "defaultValueExpression", padrao, ORDEM_PARAMETRO);
        alterado();
    }

    /** Cálculos de variável: {valor no JRXML, nome mostrado}. */
    public static final String[][] CALCULOS = {{"Nothing", "Nenhum (só a expressão)"}, {"Sum", "Soma"}, {"Count", "Contagem"},
        {"DistinctCount", "Contagem de distintos"}, {"Average", "Média"}, {"Lowest", "Menor valor"}, {"Highest", "Maior valor"},
        {"First", "Primeiro valor"}, {"StandardDeviation", "Desvio padrão"}, {"Variance", "Variância"}};
    /** Quando a variável volta ao valor inicial. */
    public static final String[][] REINICIOS = {{"Report", "Nunca (total do relatório)"}, {"Page", "A cada página"},
        {"Column", "A cada coluna"}, {"Group", "A cada grupo"}, {"None", "Nunca acumula"}};

    /** Cria ou altera uma variável. resetGrupo só vale com reinicio = Group. Devolve a variável. */
    public Element salvarVariavel(Element v, String nome, String classe, String calculo, String reinicio, String resetGrupo,
                                  String expressao, String inicial) {
        return salvarVariavel(raiz(), v, nome, classe, calculo, reinicio, resetGrupo, expressao, inicial);
    }

    /** Cria (no conjunto indicado: raiz ou subDataset) ou altera uma variável. */
    public Element salvarVariavel(Element conjunto, Element v, String nome, String classe, String calculo, String reinicio, String resetGrupo,
                                  String expressao, String inicial) {
        antesDeAlterar(null);
        if (v == null) { v = criar("variable"); inserirOrdenado(conjunto, v, conjunto == raiz() ? ORDEM_RAIZ : ORDEM_CONJUNTO); }
        String velho = v.getAttribute("name");
        if (velho.isEmpty()) v.setAttribute("name", nome);
        v.setAttribute("class", classe);
        if (calculo == null || calculo.equals("Nothing")) v.removeAttribute("calculation"); else v.setAttribute("calculation", calculo);
        if (reinicio == null || reinicio.equals("Report")) v.removeAttribute("resetType"); else v.setAttribute("resetType", reinicio);
        if ("Group".equals(reinicio) && resetGrupo != null) v.setAttribute("resetGroup", resetGrupo); else v.removeAttribute("resetGroup");
        textoFilho(v, "variableExpression", expressao, ORDEM_VARIAVEL);
        textoFilho(v, "initialValueExpression", inicial, ORDEM_VARIAVEL);
        if (!velho.isEmpty() && !velho.equals(nome)) renomearItem(v, nome);   // expressões do conjunto e valores devolvidos
        alterado();
        return v;
    }

    // ------------------------------------------------------------------ grupos

    public List<Element> grupos() { return filhos(raiz(), "group"); }

    public Element grupo(String nome) {
        for (Element g : grupos()) if (g.getAttribute("name").equals(nome)) return g;
        return null;
    }

    /** Cria um grupo (depois dos existentes, ou seja, o mais interno), com cabeçalho e rodapé. */
    public Element novoGrupo(String nome, String expressao, int alturaCabecalho, int alturaRodape) {
        antesDeAlterar(null);
        Element g = criar("group");
        g.setAttribute("name", nome);
        g.appendChild(expressaoNova("groupExpression", expressao));
        Element cab = criar("groupHeader"), bc = criar("band"); bc.setAttribute("height", "" + alturaCabecalho); cab.appendChild(bc);
        Element rod = criar("groupFooter"), br = criar("band"); br.setAttribute("height", "" + alturaRodape); rod.appendChild(br);
        g.appendChild(cab); g.appendChild(rod);
        inserirOrdenado(raiz(), g, ORDEM_RAIZ);
        alterado();
        return g;
    }

    public void definirExpressaoGrupo(Element g, String expressao) {
        antesDeAlterar(null);
        textoFilho(g, "groupExpression", expressao, ORDEM_GRUPO);
        alterado();
    }

    /** Liga ou remove o cabeçalho ou rodapé de um grupo ("groupHeader" ou "groupFooter"). */
    public void definirSecaoGrupo(Element g, String tag, boolean ligada) {
        Element s = filho(g, tag);
        if (ligada == (s != null && filho(s, "band") != null)) return;
        antesDeAlterar(null);
        if (!ligada) g.removeChild(s);
        else {
            if (s == null) { s = criar(tag); inserirOrdenado(g, s, ORDEM_GRUPO); }
            Element b = criar("band"); b.setAttribute("height", "20"); s.appendChild(b);
        }
        alterado();
    }

    /** Move o grupo para fora (-1) ou para dentro (+1): a ordem define quem agrupa quem. */
    public void moverGrupo(Element g, int direcao) {
        List<Element> gs = grupos();
        int i = gs.indexOf(g), j = i + direcao;
        if (i < 0 || j < 0 || j >= gs.size()) return;
        antesDeAlterar(null);
        if (direcao < 0) raiz().insertBefore(g, gs.get(j));
        else raiz().insertBefore(g, gs.get(j).getNextSibling());
        alterado();
    }

    /** Variáveis e campos que dependem do grupo (para avisar antes de excluir). */
    public List<String> dependentesDoGrupo(Element g) {
        String nome = g.getAttribute("name");
        List<String> l = new ArrayList<>();
        for (Element v : variaveis())
            if (nome.equals(v.getAttribute("resetGroup")) || nome.equals(v.getAttribute("incrementGroup"))) l.add("variável " + v.getAttribute("name"));
        NodeList tfs = doc.getElementsByTagName("textField");
        for (int i = 0; i < tfs.getLength(); i++) if (nome.equals(((Element) tfs.item(i)).getAttribute("evaluationGroup"))) l.add("um campo avaliado no grupo");
        return l;
    }

    /** Exclui o grupo; variáveis que reiniciavam nele passam a valer para o relatório. */
    public void excluirGrupo(Element g) {
        String nome = g.getAttribute("name");
        antesDeAlterar(null);
        for (Element v : variaveis()) {
            if (nome.equals(v.getAttribute("resetGroup"))) { v.removeAttribute("resetGroup"); v.removeAttribute("resetType"); }
            if (nome.equals(v.getAttribute("incrementGroup"))) { v.removeAttribute("incrementGroup"); v.removeAttribute("incrementType"); }
        }
        NodeList tfs = doc.getElementsByTagName("textField");
        for (int i = 0; i < tfs.getLength(); i++) {
            Element t = (Element) tfs.item(i);
            if (nome.equals(t.getAttribute("evaluationGroup"))) { t.removeAttribute("evaluationGroup"); t.setAttribute("evaluationTime", "Report"); }
        }
        raiz().removeChild(g);
        alterado();
    }

    // ------------------------------------------------------------------ opções do relatório

    /** O que imprimir quando a consulta não traz linhas. */
    public static final String[][] SEM_DADOS = {{"NoPages", "Nada (nenhuma página)"}, {"BlankPage", "Uma página em branco"},
        {"AllSectionsNoDetail", "Todas as seções, sem o detalhe"}, {"NoDataSection", "A seção \"Sem dados\""}};

    /** Número de colunas (etiquetas, listas lado a lado): recalcula a largura de cada coluna. */
    public void definirColunas(int colunas, int espaco, boolean horizontal) {
        antesDeAlterar(null);
        Element r = raiz();
        colunas = Math.max(1, colunas);
        if (colunas == 1) { r.removeAttribute("columnCount"); r.removeAttribute("columnSpacing"); r.removeAttribute("printOrder"); }
        else {
            r.setAttribute("columnCount", "" + colunas);
            r.setAttribute("columnSpacing", "" + Math.max(0, espaco));
            if (horizontal) r.setAttribute("printOrder", "Horizontal"); else r.removeAttribute("printOrder");
        }
        int util = larguraPagina() - margem("left") - margem("right");
        r.setAttribute("columnWidth", "" + Math.max(1, (util - Math.max(0, espaco) * (colunas - 1)) / colunas));
        alterado();
    }

    public List<String> importacoes() {
        List<String> l = new ArrayList<>();
        for (Element i : filhos(raiz(), "import")) l.add(i.getAttribute("value"));
        return l;
    }

    public void definirImportacoes(List<String> valores) {
        antesDeAlterar(null);
        for (Element i : filhos(raiz(), "import")) raiz().removeChild(i);
        for (String v : valores) {
            if (v.isBlank()) continue;
            Element i = criar("import"); i.setAttribute("value", v.trim());
            inserirOrdenado(raiz(), i, ORDEM_RAIZ);
        }
        alterado();
    }

    // ------------------------------------------------------------------ estilos

    public List<Element> estilos() { return filhos(raiz(), "style"); }

    public Element estilo(String nome) {
        if (nome == null || nome.isEmpty()) return null;
        for (Element s : estilos()) if (s.getAttribute("name").equals(nome)) return s;
        return null;
    }

    public Element estiloPadrao() {
        for (Element s : estilos()) if ("true".equals(s.getAttribute("isDefault"))) return s;
        return null;
    }

    public Element novoEstilo(String nome) {
        antesDeAlterar(null);
        Element s = criar("style");
        s.setAttribute("name", nome);
        inserirOrdenado(raiz(), s, ORDEM_RAIZ);
        alterado();
        return s;
    }

    /** Altera um atributo do estilo; isDefault é exclusivo (só um estilo pode ser o padrão). */
    public void definirEstilo(Element s, String attr, String valor) {
        antesDeAlterar("estilo" + attr + System.identityHashCode(s));
        if (attr.equals("isDefault") && "true".equals(valor)) for (Element o : estilos()) o.removeAttribute("isDefault");
        if (valor == null || valor.isEmpty()) s.removeAttribute(attr); else s.setAttribute(attr, valor);
        alterado();
    }

    /** Elementos que usam o estilo. */
    public List<Element> usosDoEstilo(String nome) {
        List<Element> l = new ArrayList<>();
        NodeList res = doc.getElementsByTagName("reportElement");
        for (int i = 0; i < res.getLength(); i++) if (nome.equals(((Element) res.item(i)).getAttribute("style"))) l.add((Element) res.item(i).getParentNode());
        return l;
    }

    public void renomearEstilo(Element s, String novo) {
        String velho = s.getAttribute("name");
        if (velho.equals(novo) || estilo(novo) != null) return;
        antesDeAlterar(null);
        s.setAttribute("name", novo);
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            if ((e.getTagName().equals("reportElement") || e.getTagName().equals("style")) && velho.equals(e.getAttribute("style"))) e.setAttribute("style", novo);
        }
        alterado();
    }

    /** Exclui o estilo e tira a referência dos elementos que o usavam. */
    public void excluirEstilo(Element s) {
        String nome = s.getAttribute("name");
        antesDeAlterar(null);
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            if (nome.equals(e.getAttribute("style")) && e != s) e.removeAttribute("style");
        }
        raiz().removeChild(s);
        alterado();
    }

    /** Aplica (ou tira, com null) o estilo em vários elementos. */
    public void aplicarEstilo(List<Element> els, String nome) {
        antesDeAlterar(null);
        for (Element el : els) {
            Element re = reportElement(el);
            if (nome == null || nome.isEmpty()) re.removeAttribute("style"); else re.setAttribute("style", nome);
        }
        alterado();
    }

    /** Tira do elemento a fonte, as cores e o alinhamento próprios, para valer só o estilo. */
    public void limparFormatacaoPropria(List<Element> els) {
        antesDeAlterar(null);
        for (Element el : els) {
            Element re = reportElement(el);
            for (String a : new String[]{"forecolor", "backcolor", "mode"}) re.removeAttribute(a);
            Element te = filho(el, "textElement");
            if (te != null) {
                te.removeAttribute("textAlignment"); te.removeAttribute("verticalAlignment");
                Element f = filho(te, "font");
                if (f != null) te.removeChild(f);
            }
        }
        alterado();
    }

    /**
     * Valor efetivo de uma propriedade de aparência: o do próprio elemento; senão o do estilo dele
     * (e dos estilos de que ele herda); senão o do estilo padrão. Chaves: fontName, size, isBold,
     * isItalic, isUnderline, isStrikeThrough, textAlignment, verticalAlignment, forecolor, backcolor, mode.
     */
    public static String efetivo(Element el, String chave) {
        Element re = reportElement(el), te = filho(el, "textElement"), f = filho(te, "font");
        String v = "";
        switch (chave) {
            case "forecolor": case "backcolor": case "mode": v = re == null ? "" : re.getAttribute(chave); break;
            case "textAlignment": case "verticalAlignment": v = te == null ? "" : te.getAttribute(chave); break;
            default: v = f == null ? "" : f.getAttribute(chave);
        }
        if (!v.isEmpty()) return v;
        Element raiz = el.getOwnerDocument().getDocumentElement();
        String nomeEstilo = re == null ? "" : re.getAttribute("style");
        Set<String> vistos = new HashSet<>();
        Element s = null;
        for (Element st : filhos(raiz, "style")) if (st.getAttribute("name").equals(nomeEstilo)) s = st;
        if (s == null && nomeEstilo.isEmpty()) for (Element st : filhos(raiz, "style")) if ("true".equals(st.getAttribute("isDefault"))) s = st;
        while (s != null && vistos.add(s.getAttribute("name"))) {
            String a = atributoDeEstilo(s, chave);
            if (!a.isEmpty()) return a;
            String pai = s.getAttribute("style");
            s = null;
            for (Element st : filhos(raiz, "style")) if (st.getAttribute("name").equals(pai)) s = st;
        }
        return "";
    }

    private static String atributoDeEstilo(Element s, String chave) {
        switch (chave) {
            case "size": return s.getAttribute("fontSize");
            case "textAlignment": return !s.getAttribute("hTextAlign").isEmpty() ? s.getAttribute("hTextAlign") : s.getAttribute("hAlign");
            case "verticalAlignment": return !s.getAttribute("vTextAlign").isEmpty() ? s.getAttribute("vTextAlign") : s.getAttribute("vAlign");
            default: return s.getAttribute(chave);
        }
    }

    /** Troca uma fonte por outra em todo o relatório (elementos e estilos). Devolve quantos lugares mudaram. */
    public int trocarFonte(String de, String para) {
        antesDeAlterar(null);
        int n = 0;
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            if ((e.getTagName().equals("font") || e.getTagName().equals("style")) && de.equalsIgnoreCase(e.getAttribute("fontName"))) {
                if (para == null || para.isEmpty()) e.removeAttribute("fontName"); else e.setAttribute("fontName", para);
                n++;
            }
        }
        // a fonte padrão (sem nome) é SansSerif: trocar "SansSerif" vale também para os textos sem fonte
        if ("SansSerif".equalsIgnoreCase(de) && para != null && !para.isEmpty())
            for (int i = 0; i < todos.getLength(); i++) {
                Element e = (Element) todos.item(i);
                if (!ehTexto(e) || !efetivo(e, "fontName").isEmpty()) continue;
                Element te = filho(e, "textElement");
                if (te == null) { te = criar("textElement"); e.insertBefore(te, filhos(e, null).stream().filter(f -> f.getTagName().matches("text|textFieldExpression")).findFirst().orElse(null)); }
                Element f = filho(te, "font");
                if (f == null) { f = criar("font"); te.appendChild(f); }
                f.setAttribute("fontName", para);
                n++;
            }
        alterado();
        return n;
    }

    // ------------------------------------------------------------------ ordem (frente e fundo)

    /** Traz para a frente (último no container) ou manda para o fundo (primeiro). */
    public void ordem(List<Element> els, boolean frente) {
        antesDeAlterar(null);
        List<Element> lista = new ArrayList<>(els);
        if (!frente) Collections.reverse(lista);
        for (Element el : lista) {
            Element pai = (Element) el.getParentNode();
            if (frente) pai.appendChild(el);
            else {
                Node primeiro = null;
                for (Element c : elementos(pai)) { primeiro = c; break; }
                if (primeiro != null && primeiro != el) pai.insertBefore(el, primeiro);
            }
        }
        alterado();
    }

    // ------------------------------------------------------------------ todas as expressões

    /** Uma expressão do relatório, onde ela está e o tipo que o JasperReports espera dela. */
    public static final class Expressao {
        public final Element no, dono;
        public final String texto, onde, tipoEsperado;
        /** Conjunto de dados da expressão: o elemento raiz (consulta principal) ou um subDataset. */
        public final Element dataset;
        Expressao(Element no, Element dono, String onde, String tipoEsperado) {
            this.no = no; this.dono = dono; this.texto = no.getTextContent().trim(); this.onde = onde; this.tipoEsperado = tipoEsperado;
            this.dataset = datasetDe(no);
        }
    }

    /**
     * Em qual conjunto de dados a expressão é avaliada: dentro de um subDataset, ou no conteúdo de
     * uma lista/tabela que roda um subDataset, valem os campos, parâmetros e variáveis dele. Os
     * parâmetros passados ao datasetRun (datasetParameterExpression) são avaliados por fora.
     */
    public static Element datasetDe(Element no) {
        Element raiz = no.getOwnerDocument().getDocumentElement();
        Node filhoAnterior = no;
        boolean dentroDeCelula = no.getTagName().equals("cellContents"), foraDoCrosstab = false;
        for (Node n = no.getParentNode(); n instanceof Element; filhoAnterior = n, n = n.getParentNode()) {
            Element e = (Element) n;
            String local = e.getTagName().substring(e.getTagName().indexOf(':') + 1);
            if (local.equals("subDataset")) return e;
            if (local.equals("cellContents")) dentroDeCelula = true;
            if (local.matches("crosstabParameter|parametersMapExpression|crosstabDataset")) foraDoCrosstab = true;
            if (local.equals("crosstab")) {
                // células: só as variáveis e os parâmetros da própria tabela cruzada
                if (dentroDeCelula) return e;
                // grupos e medidas: o conjunto de dados da tabela cruzada (ou o de fora)
                Element run = filho(filho(filho(e, "crosstabDataset"), "dataset"), "datasetRun");
                if (!foraDoCrosstab && run != null)
                    for (Element sd : filhos(raiz, "subDataset")) if (sd.getAttribute("name").equals(run.getAttribute("subDataset"))) return sd;
                dentroDeCelula = false; foraDoCrosstab = false;
                continue;
            }
            if (local.equals("datasetRun")) continue;
            if (local.equals("list") || local.equals("table")) {
                Element run = null;
                for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling())
                    if (c instanceof Element && ((Element) c).getTagName().endsWith("datasetRun")) run = (Element) c;
                if (run != null && filhoAnterior != run) {
                    String nome = run.getAttribute("subDataset");
                    for (Element sd : filhos(raiz, "subDataset")) if (sd.getAttribute("name").equals(nome)) return sd;
                }
            }
            if (local.endsWith("Dataset")) {   // gráfico: <categoryDataset><dataset><datasetRun subDataset=…/></dataset> <categorySeries>…
                Element d = filho(e, "dataset"), run = filho(d, "datasetRun");
                if (run != null && filhoAnterior != d) {
                    String nome = run.getAttribute("subDataset");
                    for (Element sd : filhos(raiz, "subDataset")) if (sd.getAttribute("name").equals(nome)) return sd;
                }
            }
        }
        return raiz;
    }

    /** Todas as expressões Java do relatório (sem a consulta SQL). */
    public List<Expressao> expressoes() {
        List<Expressao> l = new ArrayList<>();
        Map<String, String> classes = new HashMap<>();
        for (Element v : variaveis()) classes.put(v.getAttribute("name"), classeOu(v, "java.lang.String"));
        NodeList todos = doc.getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            String tag = e.getTagName(), local = tag.substring(tag.indexOf(':') + 1);
            if (!local.endsWith("Expression") || e.getTextContent().isBlank()) continue;
            Element pai = (Element) e.getParentNode();
            String tipo = "java.lang.Object", onde;
            switch (local) {
                case "printWhenExpression":
                    tipo = "java.lang.Boolean";
                    Element dono = (Element) pai.getParentNode();
                    onde = (pai.getTagName().equals("band") ? "Seção " + rotuloBanda(pai) : descricao(dono)) + " · imprimir quando";
                    l.add(new Expressao(e, pai.getTagName().equals("band") ? pai : dono, onde, tipo));
                    continue;
                case "variableExpression": tipo = classeOu(pai, "java.lang.String");
                    if (pai.getAttribute("calculation").matches("Count|DistinctCount")) tipo = "java.lang.Object";
                    onde = "Variável " + pai.getAttribute("name"); break;
                case "initialValueExpression": tipo = classeOu(pai, "java.lang.String"); onde = "Variável " + pai.getAttribute("name") + " · valor inicial"; break;
                case "defaultValueExpression": tipo = classeOu(pai, "java.lang.String"); onde = "Parâmetro " + pai.getAttribute("name") + " · valor padrão"; break;
                case "groupExpression": onde = "Grupo " + pai.getAttribute("name"); break;
                case "textFieldExpression":
                    if (!e.getAttribute("class").isEmpty()) tipo = e.getAttribute("class");
                    onde = descricao(pai); break;
                case "subreportParameterExpression": onde = descricao((Element) pai.getParentNode()) + " · parâmetro " + pai.getAttribute("name"); break;
                case "connectionExpression": tipo = "java.sql.Connection"; onde = descricao(pai) + " · conexão"; break;
                case "dataSourceExpression": onde = descricao(pai) + " · fonte de dados"; break;
                case "codeExpression": tipo = "java.lang.String"; onde = descricao((Element) pai.getParentNode()) + " · conteúdo"; pai = (Element) pai.getParentNode(); break;
                case "imageExpression": onde = descricao(pai) + " · arquivo"; break;
                case "subreportExpression": onde = descricao(pai) + " · arquivo"; break;
                case "bucketExpression": case "measureExpression": case "orderByExpression": {
                    Element ct = pai;
                    while (ct != null && !ct.getTagName().equals("crosstab") && ct.getParentNode() instanceof Element) ct = (Element) ct.getParentNode();
                    if (ct == null || !ct.getTagName().equals("crosstab")) { onde = descricao(pai) + " · " + local; break; }
                    if (local.equals("bucketExpression")) {
                        tipo = classeOu(pai, "java.lang.String");
                        onde = descricao(ct) + " · grupo " + ((Element) pai.getParentNode()).getAttribute("name");
                    } else if (local.equals("measureExpression")) {
                        tipo = pai.getAttribute("calculation").matches("Count|DistinctCount") ? "java.lang.Object" : classeOu(pai, "java.lang.Object");
                        onde = descricao(ct) + " · valor " + pai.getAttribute("name");
                    } else onde = descricao(ct) + " · ordem";
                    l.add(new Expressao(e, ct, onde, tipo));
                    continue;
                }
                case "categoryExpression": case "seriesExpression": case "keyExpression":
                case "valueExpression": case "labelExpression": case "titleExpression": case "subtitleExpression": {
                    Element g = pai;
                    while (g != null && reportElement(g) == null && g.getParentNode() instanceof Element) g = (Element) g.getParentNode();
                    if (g != null && tipo(g).equals("chart")) {
                        tipo = local.equals("valueExpression") ? "java.lang.Number" : local.matches("labelExpression|titleExpression|subtitleExpression")
                            ? "java.lang.String" : "java.lang.Comparable";
                        String[][] nomes = {{"categoryExpression", "categoria"}, {"seriesExpression", "série"}, {"keyExpression", "fatia"},
                            {"valueExpression", "valor"}, {"labelExpression", "rótulo"}, {"titleExpression", "título"}, {"subtitleExpression", "subtítulo"}};
                        String nome = local;
                        for (String[] n : nomes) if (n[0].equals(local)) nome = n[1];
                        l.add(new Expressao(e, g, descricao(g) + " · " + nome, tipo));
                        continue;
                    }
                    onde = descricao(pai) + " · " + local; break;
                }
                default: onde = descricao(pai) + " · " + local;
            }
            if (local.equals("filterExpression")) tipo = "java.lang.Boolean";
            l.add(new Expressao(e, pai, onde, tipo));
        }
        return l;
    }

    private static String classeOu(Element e, String padrao) { return e.getAttribute("class").isEmpty() ? padrao : e.getAttribute("class"); }

    /** "Campo no Detalhe (x 120, y 4)" ou o nome do item. */
    public String descricao(Element el) {
        if (el == null) return "";
        if (reportElement(el) == null) return el.getTagName();
        Element re = reportElement(el);
        String rotulo = tipoAmigavel(el);
        if (ehTexto(el)) {
            String c = conteudo(el).trim().replaceAll("\\s+", " ");
            if (c.length() > 28) c = c.substring(0, 27) + "…";
            rotulo += " «" + c + "»";
        }
        Element banda = el;
        while (banda != null && !banda.getTagName().equals("band")) banda = banda.getParentNode() instanceof Element ? (Element) banda.getParentNode() : null;
        return rotulo + (banda != null ? " em " + rotuloBanda(banda) : "") + String.format(" (%.0f, %.0f mm)", num(re, "x", 0) / 2.8346, num(re, "y", 0) / 2.8346);
    }

    /** Nome da seção de uma banda. */
    public String rotuloBanda(Element banda) {
        for (Faixa f : faixas()) if (f.banda == banda) return f.rotulo;
        return "seção";
    }

    /** Seção (title, detail, groupHeader...) onde o elemento está. */
    public static String secaoDe(Element el) {
        for (Node n = el; n instanceof Element; n = n.getParentNode()) {
            Element e = (Element) n;
            if (e.getTagName().equals("band") && e.getParentNode() instanceof Element) return ((Element) e.getParentNode()).getTagName();
        }
        return "";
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
