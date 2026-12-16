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

/** Criação de elementos (modelos de cada tipo), sub-relatórios e containers (molduras e listas). Parte de {@link Relatorio}, dividido em camadas por assunto. */
public abstract class RelatorioCriacao extends RelatorioDados {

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

    /** O elemento de dados do gráfico (categoryDataset, pieDataset…). */
    public static Element dadosDoGrafico(Element g) {
        for (Element c : filhos(g, null)) if (c.getTagName().endsWith("Dataset")) return c;
        return null;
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

    static final int ALTURA_CABECALHO = 20, ALTURA_DETALHE = 18;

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

    /** Definido em {@link RelatorioTabelas}. */
    abstract Element colunaNova(String px, String titulo, String expressao, int largura, boolean cabecalho, String classe);

    /** Definido em {@link RelatorioTabelas}. */
    public abstract Element conjunto(String nome);

    /** Definido em {@link RelatorioTabelas}. */
    abstract String conjuntoParaComponente(String pedido);

    /** Definido em {@link RelatorioGraficos}. */
    abstract void montarCrosstab(Element ct, Element container, String conjunto);

    /** Definido em {@link RelatorioGraficos}. */
    abstract void montarGrafico(Element g, Element container, String conjunto);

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

    /** Célula de tabela (o container dos elementos dela). */
    public static boolean ehCelula(Element el) {
        if (el == null || !(el.getParentNode() instanceof Element)) return false;
        if (el.getTagName().equals("cellContents")) return tabelaDaCelula(el) != null;
        return local((Element) el.getParentNode()).equals("column")
            && local(el).matches("tableHeader|tableFooter|columnHeader|columnFooter|detailCell|groupHeader|groupFooter");
    }

    /** Aumenta a banda se algum elemento passar do limite inferior. */
    public static void garantirAltura(Element banda) {
        int min = alturaMinima(banda);
        if (altura(banda) < min) banda.setAttribute("height", "" + min);
    }

    /** A tabela (componentElement) de uma célula. */
    public static Element tabelaDaCelula(Element celula) {
        for (Node n = celula; n instanceof Element; n = n.getParentNode())
            if (((Element) n).getTagName().equals("componentElement") || ((Element) n).getTagName().equals("crosstab")) return (Element) n;
        return null;
    }

    /** Colunas (jr:column) de uma tabela, da esquerda para a direita; vazio se houver grupos de colunas. */
    public static List<Element> colunas(Element tabela) {
        List<Element> l = new ArrayList<>();
        for (Element c : filhos(componente(tabela), null)) {
            if (local(c).equals("columnGroup")) return new ArrayList<>();
            if (local(c).equals("column")) l.add(c);
        }
        return l;
    }

    static final int CRUZ_LARGURA = 70, CRUZ_ALTURA = 20, CRUZ_CABECALHO = 90;

    /** A tabela usa recursos que o designer não edita (grupos de colunas, linhas de grupo): só pelo XML. */
    public static boolean tabelaAvancada(Element tabela) {
        for (Element c : filhos(componente(tabela), null)) {
            if (local(c).equals("columnGroup")) return true;
            if (local(c).equals("column")) for (Element f : filhos(c, null)) if (local(f).matches("groupHeader|groupFooter")) return true;
        }
        return false;
    }

    /** Linhas de uma tabela, na ordem em que são impressas (nome da célula, rótulo). */
    public static final String[][] LINHAS_TABELA = {{"tableHeader", "Cabeçalho da tabela"}, {"columnHeader", "Cabeçalho das colunas"},
        {"detailCell", "Detalhe (uma por linha)"}, {"columnFooter", "Rodapé das colunas"}, {"tableFooter", "Rodapé da tabela"}};

    public static Element celula(Element coluna, String linha) {
        for (Element f : filhos(coluna, null)) if (local(f).equals(linha)) return f;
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

    static String local(Element e) { return e.getTagName().substring(e.getTagName().indexOf(':') + 1); }
}
