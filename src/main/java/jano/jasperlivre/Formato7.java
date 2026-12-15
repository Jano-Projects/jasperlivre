package jano.jasperlivre;

import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Tradução entre o formato do JasperReports 7 (&lt;element kind="..."&gt;) e o do JasperReports 6, que é o que o
 * designer, os painéis e a conferência entendem.
 *
 * O relatório do formato 7 é aberto convertido para o formato 6 (só na memória) e volta para o formato 7 ao gravar.
 * A ida e a volta são exatas: o teste de ida e volta (testes/IdaEVolta.java) confere, com os exemplos do próprio
 * JasperReports, que abrir e gravar sem mexer devolve o mesmo XML.
 *
 * O que o tradutor não conhece não se perde:
 *  - um elemento que ele não sabe traduzir (gráfico, tabela cruzada, componentes, ou um atributo desconhecido)
 *    vira, no formato 6, um "elemento reservado": um genericElement com a mesma posição, tamanho e propriedades
 *    comuns, que o designer desenha, move e redimensiona, e que guarda o XML original numa propriedade;
 *  - fora dos elementos (seções, conjuntos de dados, estilos...), algo desconhecido faz a conversão desistir:
 *    o relatório abre como antes, só para editar pela aba XML ({@link NaoConverte}).
 */
public final class Formato7 {

    private Formato7() { }

    /** Propriedade do elemento reservado que guarda o XML do formato 7. */
    public static final String PROPRIEDADE = "net.sf.jasperlivre.formato7";
    /** Namespace do genericElementType dos elementos reservados. */
    public static final String NS_RESERVADO = "http://jasperlivre.jano/formato7";
    static final String NS6 = "http://jasperreports.sourceforge.net/jasperreports";
    static final String XSD6 = NS6 + " http://jasperreports.sourceforge.net/xsd/jasperreport.xsd";

    /** O relatório tem algo fora dos elementos que esta versão não sabe traduzir. */
    public static final class NaoConverte extends Exception {
        NaoConverte(String m) { super(m); }
    }

    /** Elemento que não dá para traduzir: vira elemento reservado (só dentro de {@link #elemento76}). */
    private static final class Desconhecido extends Exception {
        Desconhecido(String m) { super(m, null, false, false); }
    }

    // ------------------------------------------------------------------ detecção

    /** O documento está no formato do JasperReports 7? */
    public static boolean ehFormato7(Document d) {
        Element r = d.getDocumentElement();
        if (r == null || !r.getTagName().equals("jasperReport")) return false;
        if (d.getElementsByTagName("element").getLength() > 0) return true;
        if (r.hasAttribute("xmlns")) return false;
        for (Element f : filhos(r)) {
            String t = f.getTagName();
            if (t.equals("query") || t.equals("dataset")) return true;
            if (SECOES.contains(t) && f.hasAttribute("height")) return true;
        }
        return false;
    }

    /** O elemento (formato 6, na memória) é um elemento reservado do formato 7? */
    public static boolean ehReservado(Element el) {
        if (!el.getTagName().equals("genericElement")) return false;
        Element t = filho(el, "genericElementType");
        return t != null && NS_RESERVADO.equals(t.getAttribute("namespace"));
    }

    /** O tipo do formato 7 de um elemento reservado ("chart", "crosstab", "component"...). */
    public static String tipoReservado(Element el) {
        Element t = filho(el, "genericElementType");
        return t == null ? "" : t.getAttribute("name");
    }

    // ------------------------------------------------------------------ tabelas

    static final Set<String> SECOES = Set.of("background", "title", "pageHeader", "columnHeader", "columnFooter",
        "pageFooter", "lastPageFooter", "summary", "noData");

    /** Atributos do relatório: nome no 7 → nome no 6 (na ordem do formato 7). */
    private static final Map<String, String> RAIZ = mapa(
        "name", "name", "language", "language", "columnCount", "columnCount", "printOrder", "printOrder",
        "columnDirection", "columnDirection", "pageWidth", "pageWidth", "pageHeight", "pageHeight",
        "orientation", "orientation", "whenNoDataType", "whenNoDataType", "sectionType", "sectionType",
        "columnWidth", "columnWidth", "columnSpacing", "columnSpacing", "leftMargin", "leftMargin",
        "rightMargin", "rightMargin", "topMargin", "topMargin", "bottomMargin", "bottomMargin",
        "titleNewPage", "isTitleNewPage", "summaryNewPage", "isSummaryNewPage",
        "summaryWithPageHeaderAndFooter", "isSummaryWithPageHeaderAndFooter", "floatColumnFooter", "isFloatColumnFooter",
        "scriptletClass", "scriptletClass", "formatFactoryClass", "formatFactoryClass", "resourceBundle", "resourceBundle",
        "whenResourceMissingType", "whenResourceMissingType", "ignorePagination", "isIgnorePagination", "uuid", "uuid");

    private static final Map<String, String> CONJUNTO = mapa(
        "name", "name", "scriptletClass", "scriptletClass", "resourceBundle", "resourceBundle",
        "whenResourceMissingType", "whenResourceMissingType", "uuid", "uuid");

    private static final Map<String, String> ESTILO = mapa(
        "name", "name", "default", "isDefault", "style", "style", "mode", "mode", "forecolor", "forecolor",
        "backcolor", "backcolor", "fill", "fill", "radius", "radius", "scaleImage", "scaleImage",
        "hTextAlign", "hTextAlign", "vTextAlign", "vTextAlign", "hImageAlign", "hImageAlign", "vImageAlign", "vImageAlign",
        "rotation", "rotation", "markup", "markup", "pattern", "pattern", "blankWhenNull", "isBlankWhenNull",
        "fontName", "fontName", "fontSize", "fontSize", "bold", "isBold", "italic", "isItalic", "underline", "isUnderline",
        "strikeThrough", "isStrikeThrough", "pdfFontName", "pdfFontName", "pdfEncoding", "pdfEncoding", "pdfEmbedded", "isPdfEmbedded");

    private static final Map<String, String> PARAMETRO = mapa("name", "name", "forPrompting", "isForPrompting", "class", "class",
        "evaluationTime", "evaluationTime", "nestedType", "nestedType");
    private static final Map<String, String> VARIAVEL = mapa("name", "name", "resetType", "resetType", "incrementType", "incrementType",
        "calculation", "calculation", "resetGroup", "resetGroup", "incrementGroup", "incrementGroup",
        "incrementerFactoryClass", "incrementerFactoryClass", "class", "class");
    private static final Map<String, String> GRUPO = mapa("name", "name", "startNewColumn", "isStartNewColumn",
        "startNewPage", "isStartNewPage", "resetPageNumber", "isResetPageNumber", "reprintHeaderOnEachPage", "isReprintHeaderOnEachPage",
        "reprintHeaderOnEachColumn", "isReprintHeaderOnEachColumn", "minHeightToStartNewPage", "minHeightToStartNewPage",
        "minDetailsToStartFromTop", "minDetailsToStartFromTop", "footerPosition", "footerPosition", "keepTogether", "keepTogether",
        "preventOrphanFooter", "preventOrphanFooter");
    private static final Map<String, String> BANDA = mapa("height", "height", "splitType", "splitType");
    private static final Map<String, String> RETORNO = mapa("toVariable", "toVariable", "calculation", "calculation",
        "subreportVariable", "subreportVariable", "incrementerFactoryClass", "incrementerFactoryClass");

    /** Atributos comuns a todos os elementos: no 7 ficam no próprio elemento, no 6 no reportElement. */
    private static final Map<String, String> COMUM = mapa(
        "uuid", "uuid", "key", "key", "x", "x", "y", "y", "width", "width", "height", "height",
        "forecolor", "forecolor", "backcolor", "backcolor", "mode", "mode", "positionType", "positionType",
        "stretchType", "stretchType", "printRepeatedValues", "isPrintRepeatedValues",
        "printInFirstWholeBand", "isPrintInFirstWholeBand", "printWhenDetailOverflows", "isPrintWhenDetailOverflows",
        "printWhenGroupChanges", "printWhenGroupChanges", "removeLineWhenBlank", "isRemoveLineWhenBlank", "style", "style");

    /** Atributos de texto: no 6 ficam no textElement. */
    private static final Map<String, String> TEXTO = mapa("markup", "markup", "rotation", "rotation",
        "hTextAlign", "textAlignment", "vTextAlign", "verticalAlignment");
    /** Atributos de fonte: no 6 ficam no font, dentro do textElement. */
    private static final Map<String, String> FONTE = mapa("fontName", "fontName", "fontSize", "size", "pdfFontName", "pdfFontName",
        "bold", "isBold", "italic", "isItalic", "underline", "isUnderline", "strikeThrough", "isStrikeThrough",
        "pdfEncoding", "pdfEncoding", "pdfEmbedded", "isPdfEmbedded");

    private static final Map<String, String> CAMPO_TEXTO = mapa("textAdjust", "textAdjust", "evaluationTime", "evaluationTime",
        "linkType", "hyperlinkType", "linkTarget", "hyperlinkTarget", "pattern", "pattern", "evaluationGroup", "evaluationGroup",
        "bookmarkLevel", "bookmarkLevel", "blankWhenNull", "isBlankWhenNull");
    private static final Map<String, String> IMAGEM = mapa("scaleImage", "scaleImage", "rotation", "rotation",
        "hImageAlign", "hAlign", "vImageAlign", "vAlign", "evaluationTime", "evaluationTime", "evaluationGroup", "evaluationGroup",
        "linkType", "hyperlinkType", "linkTarget", "hyperlinkTarget", "usingCache", "isUsingCache", "lazy", "isLazy",
        "onErrorType", "onErrorType", "bookmarkLevel", "bookmarkLevel");
    private static final Map<String, String> SUBRELATORIO = mapa("usingCache", "isUsingCache", "runToBottom", "runToBottom",
        "overflowType", "overflowType");

    /** Expressões de âncora e hiperlink, iguais nos dois formatos (na ordem). */
    private static final List<String> LINKS = List.of("anchorNameExpression", "bookmarkLevelExpression",
        "hyperlinkReferenceExpression", "hyperlinkWhenExpression", "hyperlinkAnchorExpression", "hyperlinkPageExpression",
        "hyperlinkTooltipExpression");

    private static final List<String> ORDEM_RAIZ_7 = List.of("property", "propertyExpression", "import", "template", "style",
        "dataset", "scriptlet", "parameter", "query", "field", "sortField", "variable", "filterExpression", "group",
        "background", "title", "pageHeader", "columnHeader", "detail", "columnFooter", "pageFooter", "lastPageFooter", "summary", "noData");

    private static Map<String, String> mapa(String... pares) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) m.put(pares[i], pares[i + 1]);
        return m;
    }

    private static Map<String, String> inverso(Map<String, String> m) {
        Map<String, String> r = new LinkedHashMap<>();
        m.forEach((a, b) -> r.put(b, a));
        return r;
    }

    // ================================================================== 7 → 6

    /** Converte um documento do formato 7 para o formato 6 (um documento novo; o original não muda). */
    public static Document para6(Document d7) throws NaoConverte {
        Document d6 = novoDocumento();
        for (Node n = d7.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.COMMENT_NODE) d6.appendChild(d6.createComment(n.getNodeValue()));
            else if (n instanceof Element) d6.appendChild(raiz76((Element) n, d6));
        }
        return d6;
    }

    private static Element raiz76(Element r7, Document d) throws NaoConverte {
        Element r6 = d.createElement("jasperReport");
        r6.setAttribute("xmlns", NS6);
        r6.setAttribute("xmlns:xsi", "http://www.w3.org/2001/XMLSchema-instance");
        r6.setAttribute("xsi:schemaLocation", XSD6);
        atributos(r7, r6, RAIZ, "o relatório");
        conteudoDeConjunto76(r7, r6, d, true);
        return r6;
    }

    /** Filhos do relatório ou de um conjunto de dados (dataset). */
    private static void conteudoDeConjunto76(Element de, Element para, Document d, boolean raiz) throws NaoConverte {
        for (Node n = de.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.COMMENT_NODE) { para.appendChild(d.createComment(n.getNodeValue())); continue; }
            if (!(n instanceof Element)) { semTexto(n, de); continue; }
            Element e = (Element) n;
            String t = e.getTagName();
            switch (t) {
                case "property": case "propertyExpression": case "sortField": case "filterExpression":
                    para.appendChild(copia(e, t, d)); break;
                case "import":
                    if (!raiz || e.getAttributes().getLength() > 0 || !filhos(e).isEmpty()) throw new NaoConverte("import");
                    Element im = d.createElement("import");
                    im.setAttribute("value", e.getTextContent());
                    para.appendChild(im); break;
                case "template":
                    if (!raiz) throw new NaoConverte("template num conjunto de dados");
                    para.appendChild(copia(e, t, d)); break;
                case "style":
                    if (!raiz) throw new NaoConverte("estilo num conjunto de dados");
                    para.appendChild(estilo76(e, d)); break;
                case "dataset": {
                    if (!raiz || e.hasAttribute("kind")) throw new NaoConverte("dataset");
                    Element s = d.createElement("subDataset");
                    atributos(e, s, CONJUNTO, "o conjunto de dados " + e.getAttribute("name"));
                    conteudoDeConjunto76(e, s, d, false);
                    para.appendChild(s); break;
                }
                case "scriptlet": para.appendChild(scriptlet76(e, d)); break;
                case "parameter": para.appendChild(parametro76(e, d)); break;
                case "query": {
                    Element q = d.createElement("queryString");
                    atributos(e, q, mapa("language", "language"), "a consulta");
                    copiarConteudo(e, q, d);
                    para.appendChild(q); break;
                }
                case "field": para.appendChild(campo76(e, d)); break;
                case "variable": para.appendChild(variavel76(e, d)); break;
                case "group": para.appendChild(grupo76(e, d)); break;
                case "detail": {
                    if (!raiz) throw new NaoConverte("detail");
                    Element det = d.createElement("detail");
                    if (e.getAttributes().getLength() > 0) throw new NaoConverte("atributos da seção detail");
                    for (Element b : filhosSemTexto(e)) {
                        if (!b.getTagName().equals("band")) throw new NaoConverte(b.getTagName() + " na seção detail");
                        det.appendChild(banda76(b, d, "detail"));
                    }
                    para.appendChild(det); break;
                }
                default:
                    if (raiz && SECOES.contains(t)) {
                        Element s = d.createElement(t);
                        s.appendChild(banda76(e, d, t));
                        para.appendChild(s);
                    } else throw new NaoConverte(t);
            }
        }
    }

    private static Element estilo76(Element e, Document d) throws NaoConverte {
        Element s = d.createElement("style");
        atributos(e, s, ESTILO, "o estilo " + e.getAttribute("name"));
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "pen": case "paragraph": s.appendChild(copia(f, f.getTagName(), d)); break;
                case "box": s.appendChild(caixaDeEstilo76(f, e, d)); break;
                case "conditionalStyle": {
                    Element cs = d.createElement("conditionalStyle"), st = d.createElement("style");
                    Map<String, String> m = new LinkedHashMap<>(ESTILO);
                    m.remove("name"); m.remove("default");
                    atributos(f, st, m, "o estilo condicional de " + e.getAttribute("name"));
                    Element cond = null;
                    for (Element g : filhosSemTexto(f)) {
                        switch (g.getTagName()) {
                            case "conditionExpression": if (cond != null) throw new NaoConverte("conditionExpression"); cond = copia(g, "conditionExpression", d); break;
                            case "pen": case "paragraph": st.appendChild(copia(g, g.getTagName(), d)); break;
                            case "box": st.appendChild(caixaDeEstilo76(g, f, d)); break;
                            default: throw new NaoConverte(g.getTagName() + " no estilo condicional");
                        }
                    }
                    if (cond != null) cs.appendChild(cond);
                    cs.appendChild(st);
                    s.appendChild(cs); break;
                }
                default: throw new NaoConverte(f.getTagName() + " no estilo " + e.getAttribute("name"));
            }
        }
        return s;
    }

    private static Element caixaDeEstilo76(Element box, Element dono, Document d) throws NaoConverte {
        try { return caixa76(box, dono, d); } catch (Desconhecido x) { throw new NaoConverte("box do estilo " + dono.getAttribute("name")); }
    }

    private static Element scriptlet76(Element e, Document d) throws NaoConverte {
        Element s = d.createElement("scriptlet");
        atributos(e, s, mapa("name", "name", "class", "class"), "o scriptlet");
        Element desc = null;
        List<Element> props = new ArrayList<>(), exps = new ArrayList<>();
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "property": props.add(copia(f, "property", d)); break;
                case "propertyExpression": exps.add(copia(f, "propertyExpression", d)); break;
                case "description": desc = copia(f, "scriptletDescription", d); break;
                default: throw new NaoConverte(f.getTagName() + " no scriptlet");
            }
        }
        anexar(s, props); anexar(s, exps); anexar(s, desc);
        return s;
    }

    private static Element parametro76(Element e, Document d) throws NaoConverte {
        Element p = d.createElement("parameter");
        atributos(e, p, PARAMETRO, "o parâmetro " + e.getAttribute("name"));
        Element desc = null, padrao = null;
        List<Element> props = new ArrayList<>();
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "property": props.add(copia(f, "property", d)); break;
                case "description": desc = copia(f, "parameterDescription", d); break;
                case "defaultValueExpression": padrao = copia(f, "defaultValueExpression", d); break;
                default: throw new NaoConverte(f.getTagName() + " no parâmetro " + e.getAttribute("name"));
            }
        }
        anexar(p, props); anexar(p, desc); anexar(p, padrao);
        return p;
    }

    private static Element campo76(Element e, Document d) throws NaoConverte {
        Element c = d.createElement("field");
        atributos(e, c, mapa("name", "name", "class", "class"), "o campo " + e.getAttribute("name"));
        Element desc = null;
        List<Element> props = new ArrayList<>(), exps = new ArrayList<>();
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "property": props.add(copia(f, "property", d)); break;
                case "propertyExpression": exps.add(copia(f, "propertyExpression", d)); break;
                case "description": desc = copia(f, "fieldDescription", d); break;
                default: throw new NaoConverte(f.getTagName() + " no campo " + e.getAttribute("name"));
            }
        }
        anexar(c, props); anexar(c, exps); anexar(c, desc);
        return c;
    }

    private static Element variavel76(Element e, Document d) throws NaoConverte {
        Element v = d.createElement("variable");
        atributos(e, v, VARIAVEL, "a variável " + e.getAttribute("name"));
        Element desc = null, exp = null, ini = null;
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "description": desc = copia(f, "variableDescription", d); break;
                case "expression": exp = copia(f, "variableExpression", d); break;
                case "initialValueExpression": ini = copia(f, "initialValueExpression", d); break;
                default: throw new NaoConverte(f.getTagName() + " na variável " + e.getAttribute("name"));
            }
        }
        anexar(v, desc); anexar(v, exp); anexar(v, ini);
        return v;
    }

    private static Element grupo76(Element e, Document d) throws NaoConverte {
        Element g = d.createElement("group");
        atributos(e, g, GRUPO, "o grupo " + e.getAttribute("name"));
        Element exp = null, cab = null, rod = null;
        for (Element f : filhosSemTexto(e)) {
            switch (f.getTagName()) {
                case "expression": exp = copia(f, "groupExpression", d); break;
                case "groupHeader": case "groupFooter": {
                    if (f.getAttributes().getLength() > 0) throw new NaoConverte("atributos de " + f.getTagName());
                    Element s = d.createElement(f.getTagName());
                    for (Element b : filhosSemTexto(f)) {
                        if (!b.getTagName().equals("band")) throw new NaoConverte(b.getTagName() + " no grupo " + e.getAttribute("name"));
                        s.appendChild(banda76(b, d, f.getTagName()));
                    }
                    if (f.getTagName().equals("groupHeader")) cab = s; else rod = s;
                    break;
                }
                default: throw new NaoConverte(f.getTagName() + " no grupo " + e.getAttribute("name"));
            }
        }
        anexar(g, exp); anexar(g, cab); anexar(g, rod);
        return g;
    }

    /** Uma banda: no 7, a própria seção (title, pageHeader...) ou um &lt;band&gt; dentro de detail e grupos. */
    private static Element banda76(Element s7, Document d, String onde) throws NaoConverte {
        Element b = d.createElement("band");
        atributos(s7, b, BANDA, "a seção " + onde);
        List<Element> props = new ArrayList<>(), elems = new ArrayList<>(), retornos = new ArrayList<>();
        Element quando = null;
        for (Node n = s7.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.COMMENT_NODE) { elems.add(null); continue; } // comentário entre elementos: não traduzimos
            if (!(n instanceof Element)) { semTexto(n, s7); continue; }
            Element f = (Element) n;
            switch (f.getTagName()) {
                case "property": props.add(copia(f, "property", d)); break;
                case "printWhenExpression": quando = copia(f, "printWhenExpression", d); break;
                case "returnValue": {
                    Element r = d.createElement("returnValue");
                    atributos(f, r, RETORNO, "o valor de retorno da seção " + onde);
                    if (!filhosSemTexto(f).isEmpty()) throw new NaoConverte("returnValue");
                    retornos.add(r); break;
                }
                case "element": elems.add(elemento76(f, d)); break;
                default: throw new NaoConverte(f.getTagName() + " na seção " + onde);
            }
        }
        if (elems.contains(null)) throw new NaoConverte("comentário dentro da seção " + onde);
        anexar(b, props); anexar(b, quando); anexar(b, elems); anexar(b, retornos);
        return b;
    }

    /** Um elemento: traduzido, ou reservado se o tradutor não conhecer o tipo ou algum detalhe dele. */
    static Element elemento76(Element e7, Document d) {
        try {
            return traduzir76(e7, d);
        } catch (Desconhecido x) {
            return reservado76(e7, d);
        }
    }

    private static Element traduzir76(Element e, Document d) throws Desconhecido {
        String kind = e.getAttribute("kind");
        switch (kind) {
            case "staticText": case "textField": return texto76(e, d, kind);
            case "image": return imagem76(e, d);
            case "line": case "rectangle": case "ellipse": return grafico76(e, d, kind);
            case "frame": return moldura76(e, d);
            case "break": return quebra76(e, d);
            case "elementGroup": return grupoDeElementos76(e, d);
            case "subreport": return subrelatorio76(e, d);
            default: throw new Desconhecido(kind);
        }
    }

    /** Filhos de um elemento separados em comuns (vão para o reportElement) e próprios do tipo. */
    private static final class Partes {
        final Element re;
        final Map<String, List<Element>> proprios = new LinkedHashMap<>();
        final List<String> ordem = new ArrayList<>();
        Partes(Element re) { this.re = re; }
        List<Element> de(String nome) { return proprios.getOrDefault(nome, List.of()); }
        Element um(String nome) throws Desconhecido {
            List<Element> l = de(nome);
            if (l.size() > 1) throw new Desconhecido("dois " + nome);
            return l.isEmpty() ? null : l.get(0);
        }
    }

    /**
     * Separa os atributos e filhos de um elemento do formato 7: os comuns vão para um reportElement novo, os
     * próprios do tipo ficam em {@link Partes#proprios}. Qualquer atributo fora de "comuns + aceitos" ou filho fora
     * de "aceitos" torna o elemento desconhecido.
     */
    private static Partes partes76(Element e, Document d, Set<String> atributosAceitos, Set<String> filhosAceitos) throws Desconhecido {
        Element re = d.createElement("reportElement");
        NamedNodeMap at = e.getAttributes();
        for (String a7 : COMUM.keySet()) if (e.hasAttribute(a7)) re.setAttribute(COMUM.get(a7), e.getAttribute(a7));
        posicaoPadrao(re);
        for (int i = 0; i < at.getLength(); i++) {
            String n = at.item(i).getNodeName();
            if (!n.equals("kind") && !COMUM.containsKey(n) && !atributosAceitos.contains(n)) throw new Desconhecido("atributo " + n);
        }
        Partes p = new Partes(re);
        List<Element> props = new ArrayList<>(), exps = new ArrayList<>();
        Element quando = null;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) { if (n.getNodeType() != Node.TEXT_NODE || !n.getNodeValue().isBlank()) throw new Desconhecido("texto"); continue; }
            Element f = (Element) n;
            String t = f.getTagName();
            switch (t) {
                case "property": props.add(copia(f, "property", d)); break;
                case "propertyExpression": exps.add(copia(f, "propertyExpression", d)); break;
                case "printWhenExpression":
                    if (quando != null) throw new Desconhecido("printWhenExpression");
                    quando = copia(f, "printWhenExpression", d); break;
                default:
                    if (!filhosAceitos.contains(t)) throw new Desconhecido("filho " + t);
                    p.proprios.computeIfAbsent(t, k -> new ArrayList<>()).add(f);
                    p.ordem.add(t);
            }
        }
        anexar(re, props); anexar(re, exps); anexar(re, quando);
        return p;
    }

    /** O formato 7 deixa x e y de fora quando valem 0; o formato 6 exige os dois (na volta, saem como x="0"). */
    private static void posicaoPadrao(Element re) {
        if (!re.hasAttribute("x")) re.setAttribute("x", "0");
        if (!re.hasAttribute("y")) re.setAttribute("y", "0");
    }

    private static Set<String> uniao(Set<String> a, Iterable<String> b) {
        java.util.HashSet<String> s = new java.util.HashSet<>(a);
        for (String x : b) s.add(x);
        return s;
    }

    /**
     * O box do formato 7 repete o style do elemento (ou do estilo) que o contém; o formato 6 não tem esse atributo.
     * Na volta, {@link #caixa67} o recoloca.
     */
    private static Element caixa76(Element box, Element dono, Document d) throws Desconhecido {
        Element c = copia(box, "box", d);
        if (box.hasAttribute("style")) {
            if (!box.getAttribute("style").equals(dono.getAttribute("style"))) throw new Desconhecido("style do box");
            c.removeAttribute("style");
        } else if (dono.hasAttribute("style")) throw new Desconhecido("box sem style");
        return c;
    }

    private static Element texto76(Element e, Document d, String kind) throws Desconhecido {
        boolean campo = kind.equals("textField");
        Set<String> aceitos = uniao(uniao(TEXTO.keySet(), FONTE.keySet()), campo ? CAMPO_TEXTO.keySet() : Set.of());
        Set<String> filhos = campo
            ? uniao(Set.of("box", "paragraph", "expression", "patternExpression", "hyperlinkParameter"), LINKS)
            : Set.of("box", "paragraph", "text");
        Partes p = partes76(e, d, aceitos, filhos);
        Element el = d.createElement(kind);
        if (campo) for (Map.Entry<String, String> m : CAMPO_TEXTO.entrySet()) if (e.hasAttribute(m.getKey())) el.setAttribute(m.getValue(), e.getAttribute(m.getKey()));
        el.appendChild(p.re);
        Element box = p.um("box");
        if (box != null) el.appendChild(caixa76(box, e, d));
        Element te = elementoDeTexto76(e, p.um("paragraph"), d);
        if (te != null) el.appendChild(te);
        if (campo) {
            Element exp = p.um("expression");
            if (exp != null) el.appendChild(copia(exp, "textFieldExpression", d));
            Element pat = p.um("patternExpression");
            if (pat != null) el.appendChild(copia(pat, "patternExpression", d));
            links76(p, el, d);
        } else {
            Element t = p.um("text");
            if (t != null) el.appendChild(copia(t, "text", d));
        }
        return el;
    }

    /** textElement do formato 6 a partir dos atributos de texto e de fonte do elemento do formato 7. */
    private static Element elementoDeTexto76(Element e, Element paragrafo, Document d) {
        Element te = d.createElement("textElement"), fo = d.createElement("font");
        for (Map.Entry<String, String> m : TEXTO.entrySet()) if (e.hasAttribute(m.getKey())) te.setAttribute(m.getValue(), e.getAttribute(m.getKey()));
        for (Map.Entry<String, String> m : FONTE.entrySet()) if (e.hasAttribute(m.getKey())) fo.setAttribute(m.getValue(), e.getAttribute(m.getKey()));
        if (fo.getAttributes().getLength() > 0) te.appendChild(fo);
        if (paragrafo != null) te.appendChild(copia(paragrafo, "paragraph", d));
        return te.getAttributes().getLength() > 0 || te.hasChildNodes() ? te : null;
    }

    /** Âncora, marcador e hiperlink (textField e image). */
    private static void links76(Partes p, Element el, Document d) throws Desconhecido {
        for (String l : LINKS) { Element x = p.um(l); if (x != null) el.appendChild(copia(x, l, d)); }
        for (Element hp : p.de("hyperlinkParameter")) {
            Element h = d.createElement("hyperlinkParameter");
            NamedNodeMap at = hp.getAttributes();
            for (int i = 0; i < at.getLength(); i++) if (!at.item(i).getNodeName().equals("name")) throw new Desconhecido("hyperlinkParameter");
            if (hp.hasAttribute("name")) h.setAttribute("name", hp.getAttribute("name"));
            for (Element f : filhos(hp)) {
                if (!f.getTagName().equals("expression")) throw new Desconhecido("hyperlinkParameter");
                h.appendChild(copia(f, "hyperlinkParameterExpression", d));
            }
            el.appendChild(h);
        }
    }

    private static Element imagem76(Element e, Document d) throws Desconhecido {
        Partes p = partes76(e, d, uniao(IMAGEM.keySet(), List.of("fill")),
            uniao(Set.of("box", "pen", "expression", "hyperlinkParameter"), LINKS));
        Element el = d.createElement("image");
        for (Map.Entry<String, String> m : IMAGEM.entrySet()) if (e.hasAttribute(m.getKey())) el.setAttribute(m.getValue(), e.getAttribute(m.getKey()));
        el.appendChild(p.re);
        Element box = p.um("box");
        if (box != null) el.appendChild(caixa76(box, e, d));
        Element ge = elementoGrafico76(e, p.um("pen"), d);
        if (ge != null) el.appendChild(ge);
        Element exp = p.um("expression");
        if (exp != null) el.appendChild(copia(exp, "imageExpression", d));
        links76(p, el, d);
        return el;
    }

    private static Element elementoGrafico76(Element e, Element pen, Document d) {
        Element ge = d.createElement("graphicElement");
        if (e.hasAttribute("fill")) ge.setAttribute("fill", e.getAttribute("fill"));
        if (pen != null) ge.appendChild(copia(pen, "pen", d));
        return ge.getAttributes().getLength() > 0 || ge.hasChildNodes() ? ge : null;
    }

    private static Element grafico76(Element e, Document d, String kind) throws Desconhecido {
        Set<String> aceitos = kind.equals("line") ? Set.of("fill", "direction") : kind.equals("rectangle") ? Set.of("fill", "radius") : Set.of("fill");
        Partes p = partes76(e, d, aceitos, Set.of("pen"));
        Element el = d.createElement(kind);
        if (e.hasAttribute("direction")) el.setAttribute("direction", e.getAttribute("direction"));
        if (e.hasAttribute("radius")) el.setAttribute("radius", e.getAttribute("radius"));
        el.appendChild(p.re);
        Element ge = elementoGrafico76(e, p.um("pen"), d);
        if (ge != null) el.appendChild(ge);
        return el;
    }

    private static Element moldura76(Element e, Document d) throws Desconhecido {
        Partes p = partes76(e, d, Set.of("borderSplitType"), Set.of("box", "element"));
        Element el = d.createElement("frame");
        if (e.hasAttribute("borderSplitType")) el.setAttribute("borderSplitType", e.getAttribute("borderSplitType"));
        el.appendChild(p.re);
        Element box = p.um("box");
        if (box != null) el.appendChild(caixa76(box, e, d));
        for (Element f : p.de("element")) el.appendChild(elemento76(f, d));
        return el;
    }

    private static Element quebra76(Element e, Document d) throws Desconhecido {
        Partes p = partes76(e, d, Set.of("type"), Set.of());
        Element el = d.createElement("break");
        if (e.hasAttribute("type")) el.setAttribute("type", e.getAttribute("type"));
        el.appendChild(p.re);
        return el;
    }

    private static Element grupoDeElementos76(Element e, Document d) throws Desconhecido {
        NamedNodeMap at = e.getAttributes();
        if (at.getLength() != 1) throw new Desconhecido("atributos do elementGroup");
        Element el = d.createElement("elementGroup");
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) { if (n.getNodeType() != Node.TEXT_NODE || !n.getNodeValue().isBlank()) throw new Desconhecido("texto"); continue; }
            Element f = (Element) n;
            if (!f.getTagName().equals("element")) throw new Desconhecido(f.getTagName());
            el.appendChild(elemento76(f, d));
        }
        return el;
    }

    private static Element subrelatorio76(Element e, Document d) throws Desconhecido {
        Partes p = partes76(e, d, SUBRELATORIO.keySet(), Set.of("parametersMapExpression", "parameter", "connectionExpression",
            "dataSourceExpression", "expression", "returnValue"));
        Element el = d.createElement("subreport");
        for (Map.Entry<String, String> m : SUBRELATORIO.entrySet()) if (e.hasAttribute(m.getKey())) el.setAttribute(m.getValue(), e.getAttribute(m.getKey()));
        el.appendChild(p.re);
        Element pm = p.um("parametersMapExpression");
        if (pm != null) el.appendChild(copia(pm, "parametersMapExpression", d));
        for (Element par : p.de("parameter")) {
            Element sp = d.createElement("subreportParameter");
            NamedNodeMap at = par.getAttributes();
            for (int i = 0; i < at.getLength(); i++) if (!at.item(i).getNodeName().equals("name")) throw new Desconhecido("parameter");
            if (par.hasAttribute("name")) sp.setAttribute("name", par.getAttribute("name"));
            for (Element f : filhos(par)) {
                if (!f.getTagName().equals("expression")) throw new Desconhecido("parameter");
                sp.appendChild(copia(f, "subreportParameterExpression", d));
            }
            el.appendChild(sp);
        }
        Element con = p.um("connectionExpression"), ds = p.um("dataSourceExpression");
        if (con != null) el.appendChild(copia(con, "connectionExpression", d));
        if (ds != null) el.appendChild(copia(ds, "dataSourceExpression", d));
        for (Element rv : p.de("returnValue")) {
            Element r = d.createElement("returnValue");
            NamedNodeMap at = rv.getAttributes();
            for (int i = 0; i < at.getLength(); i++) {
                String n = at.item(i).getNodeName();
                if (!RETORNO.containsKey(n)) throw new Desconhecido("returnValue");
                r.setAttribute(n, at.item(i).getNodeValue());
            }
            if (!filhos(rv).isEmpty()) throw new Desconhecido("returnValue");
            el.appendChild(r);
        }
        Element exp = p.um("expression");
        if (exp != null) el.appendChild(copia(exp, "subreportExpression", d));
        return el;
    }

    /**
     * Elemento reservado: genericElement com os atributos e filhos comuns no reportElement e o resto do XML do
     * formato 7 numa propriedade, para voltar igual.
     */
    private static Element reservado76(Element e7, Document d) {
        Element resto = (Element) e7.cloneNode(true);
        Element re = d.createElement("reportElement");
        if (!e7.getAttribute("kind").equals("elementGroup")) {
            for (Map.Entry<String, String> m : COMUM.entrySet())
                if (resto.hasAttribute(m.getKey())) { re.setAttribute(m.getValue(), resto.getAttribute(m.getKey())); resto.removeAttribute(m.getKey()); }
            posicaoPadrao(re);
        }
        // propriedades e printWhenExpression vão para o reportElement só se vierem no começo, na ordem de sempre
        List<Element> props = new ArrayList<>(), exps = new ArrayList<>();
        Element quando = null;
        int fase = 0;
        for (Node n = resto.getFirstChild(); n != null; ) {
            Node prox = n.getNextSibling();
            if (n instanceof Element) {
                String t = ((Element) n).getTagName();
                int f = t.equals("property") ? 0 : t.equals("propertyExpression") ? 1 : t.equals("printWhenExpression") ? 2 : 3;
                if (f < fase || f == 3 || (f == 2 && quando != null)) break;
                fase = f;
                Element c = copia((Element) n, t, d);
                if (f == 0) props.add(c); else if (f == 1) exps.add(c); else quando = c;
                resto.removeChild(n);
            } else if (n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().isBlank()) resto.removeChild(n);
            else break;
            n = prox;
        }
        Element guarda = d.createElement("property");
        guarda.setAttribute("name", PROPRIEDADE);
        semEspacos(resto); // o mesmo XML guardado, venha o arquivo indentado de um jeito ou de outro
        guarda.setAttribute("value", serializar(resto, false));
        anexar(re, props); re.appendChild(guarda); anexar(re, exps); anexar(re, quando);
        Element g = d.createElement("genericElement");
        g.appendChild(re);
        Element tipo = d.createElement("genericElementType");
        tipo.setAttribute("namespace", NS_RESERVADO);
        tipo.setAttribute("name", e7.getAttribute("kind"));
        g.appendChild(tipo);
        return g;
    }

    // ================================================================== 6 → 7

    /** Converte de volta para o formato 7 o documento que {@link #para6} gerou (e que o editor pode ter mudado). */
    public static Document para7(Document d6) {
        Document d7 = novoDocumento();
        for (Node n = d6.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.COMMENT_NODE) d7.appendChild(d7.createComment(n.getNodeValue()));
            else if (n instanceof Element) d7.appendChild(raiz67((Element) n, d7));
        }
        return d7;
    }

    private static Element raiz67(Element r6, Document d) {
        Element r7 = d.createElement("jasperReport");
        Map<String, String> m = inverso(RAIZ);
        atributos67(r6, r7, m, Set.of("xmlns", "xmlns:xsi", "xsi:schemaLocation"));
        conteudoDeConjunto67(r6, r7, d, true);
        return r7;
    }

    private static void conteudoDeConjunto67(Element de, Element para, Document d, boolean raiz) {
        for (Node n = de.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.COMMENT_NODE) { para.appendChild(d.createComment(n.getNodeValue())); continue; }
            if (!(n instanceof Element)) continue;
            Element e = (Element) n;
            String t = e.getTagName();
            switch (t) {
                case "property": case "propertyExpression": case "sortField": case "filterExpression": case "template":
                    para.appendChild(copia(e, t, d)); break;
                case "import": {
                    Element im = d.createElement("import");
                    im.appendChild(d.createTextNode(e.getAttribute("value")));
                    para.appendChild(im); break;
                }
                case "style": para.appendChild(estilo67(e, d)); break;
                case "subDataset": {
                    Element s = d.createElement("dataset");
                    atributos67(e, s, inverso(CONJUNTO), Set.of());
                    conteudoDeConjunto67(e, s, d, false);
                    para.appendChild(s); break;
                }
                case "scriptlet": {
                    Element s = d.createElement("scriptlet");
                    atributos67(e, s, mapa("name", "name", "class", "class"), Set.of());
                    anexar(s, copias(e, "property", "property", d));
                    anexar(s, copias(e, "scriptletDescription", "description", d));
                    anexar(s, copias(e, "propertyExpression", "propertyExpression", d));
                    para.appendChild(s); break;
                }
                case "parameter": {
                    Element p = d.createElement("parameter");
                    atributos67(e, p, inverso(PARAMETRO), Set.of());
                    anexar(p, copias(e, "property", "property", d));
                    anexar(p, copias(e, "parameterDescription", "description", d));
                    anexar(p, copias(e, "defaultValueExpression", "defaultValueExpression", d));
                    para.appendChild(p); break;
                }
                case "queryString": {
                    Element q = d.createElement("query");
                    atributos67(e, q, mapa("language", "language"), Set.of());
                    copiarConteudo(e, q, d);
                    para.appendChild(q); break;
                }
                case "field": {
                    Element c = d.createElement("field");
                    atributos67(e, c, mapa("name", "name", "class", "class"), Set.of());
                    anexar(c, copias(e, "fieldDescription", "description", d));
                    anexar(c, copias(e, "property", "property", d));
                    anexar(c, copias(e, "propertyExpression", "propertyExpression", d));
                    para.appendChild(c); break;
                }
                case "variable": {
                    Element v = d.createElement("variable");
                    atributos67(e, v, inverso(VARIAVEL), Set.of());
                    anexar(v, copias(e, "variableDescription", "description", d));
                    anexar(v, copias(e, "variableExpression", "expression", d));
                    anexar(v, copias(e, "initialValueExpression", "initialValueExpression", d));
                    para.appendChild(v); break;
                }
                case "group": {
                    Element g = d.createElement("group");
                    atributos67(e, g, inverso(GRUPO), Set.of());
                    anexar(g, copias(e, "groupExpression", "expression", d));
                    for (String s : new String[]{"groupHeader", "groupFooter"}) {
                        Element sec = filho(e, s);
                        if (sec == null) continue;
                        Element s7 = d.createElement(s);
                        for (Element b : filhos(sec)) if (b.getTagName().equals("band")) s7.appendChild(banda67(b, d.createElement("band"), d));
                        g.appendChild(s7);
                    }
                    para.appendChild(g); break;
                }
                case "detail": {
                    Element det = d.createElement("detail");
                    for (Element b : filhos(e)) if (b.getTagName().equals("band")) det.appendChild(banda67(b, d.createElement("band"), d));
                    para.appendChild(det); break;
                }
                default:
                    if (SECOES.contains(t)) {
                        Element b = filho(e, "band");
                        Element s = d.createElement(t);
                        if (b != null) banda67(b, s, d);
                        para.appendChild(s);
                    } else throw new IllegalStateException("o JasperLivre não sabe gravar <" + t + "> no formato do JasperReports 7");
            }
        }
    }

    /** Box no formato 7: com o style de quem o contém (ver {@link #caixa76}). */
    private static List<Element> caixa67(Element pai6, Element dono7, Document d) {
        List<Element> l = copias(pai6, "box", "box", d);
        if (dono7.hasAttribute("style")) for (Element b : l) {
            // o style vem primeiro, como o JasperReports 7 grava
            Element n = d.createElement("box");
            n.setAttribute("style", dono7.getAttribute("style"));
            NamedNodeMap at = b.getAttributes();
            for (int i = 0; i < at.getLength(); i++) n.setAttribute(at.item(i).getNodeName(), at.item(i).getNodeValue());
            while (b.getFirstChild() != null) n.appendChild(b.getFirstChild());
            l.set(l.indexOf(b), n);
        }
        return l;
    }

    private static Element estilo67(Element e, Document d) {
        Element s = d.createElement("style");
        atributos67(e, s, inverso(ESTILO), Set.of());
        for (Element f : filhos(e)) {
            switch (f.getTagName()) {
                case "pen": case "paragraph": s.appendChild(copia(f, f.getTagName(), d)); break;
                case "box": anexar(s, caixa67Unica(f, s, d)); break;
                case "conditionalStyle": {
                    Element cs = d.createElement("conditionalStyle");
                    Element st = filho(f, "style");
                    if (st != null) atributos67(st, cs, inverso(ESTILO), Set.of());
                    if (st != null) for (Element g : filhos(st)) cs.appendChild(g.getTagName().equals("box") ? caixa67Unica(g, cs, d) : copia(g, g.getTagName(), d));
                    anexar(cs, copias(f, "conditionExpression", "conditionExpression", d));
                    s.appendChild(cs); break;
                }
                default: s.appendChild(copia(f, f.getTagName(), d));
            }
        }
        return s;
    }

    private static Element caixa67Unica(Element box6, Element dono7, Document d) {
        Element n = d.createElement("box");
        if (dono7.hasAttribute("style")) n.setAttribute("style", dono7.getAttribute("style"));
        NamedNodeMap at = box6.getAttributes();
        for (int i = 0; i < at.getLength(); i++) n.setAttribute(at.item(i).getNodeName(), at.item(i).getNodeValue());
        copiarConteudo(box6, n, d);
        return n;
    }

    private static Element banda67(Element b, Element s7, Document d) {
        atributos67(b, s7, inverso(BANDA), Set.of("isSplitAllowed"));
        anexar(s7, copias(b, "property", "property", d));
        anexar(s7, copias(b, "printWhenExpression", "printWhenExpression", d));
        anexar(s7, copias(b, "returnValue", "returnValue", d));
        for (Element f : filhos(b)) {
            String t = f.getTagName();
            if (t.equals("property") || t.equals("printWhenExpression") || t.equals("returnValue")) continue;
            s7.appendChild(elemento67(f, d));
        }
        return s7;
    }

    /** Um elemento do formato 6 em formato 7. */
    static Element elemento67(Element el, Document d) {
        String t = el.getTagName();
        if (ehReservado(el)) return reservado67(el, d);
        Element e = d.createElement("element");
        e.setAttribute("kind", t);
        switch (t) {
            case "staticText": case "textField": texto67(el, e, d); break;
            case "image": imagem67(el, e, d); break;
            case "line": case "rectangle": case "ellipse": grafico67(el, e, d); break;
            case "frame": {
                comum67(el, e, Set.of("borderSplitType"));
                propriedades67(el, e, d);
                quando67(el, e, d);
                for (Element f : filhos(el)) if (!f.getTagName().equals("reportElement") && !f.getTagName().equals("box")) e.appendChild(elemento67(f, d));
                anexar(e, caixa67(el, e, d));
                break;
            }
            case "break": comum67(el, e, Set.of("type")); quando67(el, e, d); propriedades67(el, e, d); break;
            case "elementGroup": for (Element f : filhos(el)) e.appendChild(elemento67(f, d)); break;
            case "subreport": subrelatorio67(el, e, d); break;
            default: throw new IllegalStateException("o JasperLivre ainda não sabe gravar \"" + Relatorio.tipoAmigavel(el)
                + "\" no formato do JasperReports 7: remova o elemento ou grave o relatório no formato 6");
        }
        return e;
    }

    /** Atributos comuns (do reportElement) e os próprios do tipo ("nome7=nome6@origem", origem: te = textElement, fo = font, ge = graphicElement). */
    private static void comum67(Element el, Element e, Iterable<String> proprios) { comum67(el, e, proprios, Map.of()); }
    private static void comum67(Element el, Element e, Iterable<String> proprios, Map<String, Element> fontes) {
        Element re = filho(el, "reportElement");
        Map<String, String> inv = inverso(COMUM);
        if (re != null) for (Map.Entry<String, String> m : COMUM.entrySet()) {
            if (m.getKey().equals("style")) continue;
            if (re.hasAttribute(m.getValue())) e.setAttribute(m.getKey(), re.getAttribute(m.getValue()));
        }
        for (String a : proprios) {
            String[] pa = a.split("=", 2);             // "nome7=nome6@fonte" ou só "nome"
            String a7 = pa[0], resto = pa.length > 1 ? pa[1] : pa[0];
            String a6 = resto.contains("@") ? resto.substring(0, resto.indexOf('@')) : resto;
            Element fonte = resto.contains("@") ? fontes.get(resto.substring(resto.indexOf('@') + 1)) : el;
            if (fonte != null && fonte.hasAttribute(a6)) e.setAttribute(a7, fonte.getAttribute(a6));
        }
        if (re != null && re.hasAttribute("style")) e.setAttribute("style", re.getAttribute("style"));
        // atributos que o tradutor não conhece no reportElement (não deveria haver): seguem como estão
        if (re != null) {
            NamedNodeMap at = re.getAttributes();
            for (int i = 0; i < at.getLength(); i++) if (!inv.containsKey(at.item(i).getNodeName())) e.setAttribute(at.item(i).getNodeName(), at.item(i).getNodeValue());
        }
    }

    /*
     * Ordem dos filhos no formato 7: o JasperReports 7 não grava na ordem da documentação dele. A ordem abaixo é a
     * dos exemplos que ele mesmo grava (conferida pelo teste de ida e volta): printWhenExpression primeiro, depois
     * o conteúdo do elemento, depois as propriedades e por fim o box (na moldura, as propriedades vêm antes dos
     * elementos de dentro).
     */
    private static void quando67(Element el, Element e, Document d) {
        Element re = filho(el, "reportElement");
        if (re != null) anexar(e, copias(re, "printWhenExpression", "printWhenExpression", d));
    }

    private static void propriedades67(Element el, Element e, Document d) {
        Element re = filho(el, "reportElement");
        if (re == null) return;
        anexar(e, copias(re, "property", "property", d));
        anexar(e, copias(re, "propertyExpression", "propertyExpression", d));
        anexar(e, copias(re, "styleExpression", "styleExpression", d));
    }

    private static void texto67(Element el, Element e, Document d) {
        boolean campo = el.getTagName().equals("textField");
        Element te = filho(el, "textElement"), fo = te == null ? null : filho(te, "font");
        Map<String, Element> fontes = new HashMap<>();
        if (te != null) fontes.put("te", te);
        if (fo != null) fontes.put("fo", fo);
        List<String> ordem = new ArrayList<>(List.of("markup=markup@te", "fontName=fontName@fo", "fontSize=size@fo", "pdfFontName=pdfFontName@fo"));
        if (campo) ordem.addAll(List.of("rotation=rotation@te", "textAdjust", "evaluationTime", "linkType=hyperlinkType", "linkTarget=hyperlinkTarget",
            "pattern", "bold=isBold@fo", "evaluationGroup", "bookmarkLevel", "blankWhenNull=isBlankWhenNull", "italic=isItalic@fo",
            "strikeThrough=isStrikeThrough@fo", "underline=isUnderline@fo", "pdfEncoding=pdfEncoding@fo", "pdfEmbedded=isPdfEmbedded@fo"));
        else ordem.addAll(List.of("bold=isBold@fo", "italic=isItalic@fo", "pdfEmbedded=isPdfEmbedded@fo", "rotation=rotation@te",
            "strikeThrough=isStrikeThrough@fo", "underline=isUnderline@fo", "pdfEncoding=pdfEncoding@fo"));
        ordem.addAll(List.of("hTextAlign=textAlignment@te", "vTextAlign=verticalAlignment@te"));
        if (te != null && "true".equals(te.getAttribute("isStyledText")) && !te.hasAttribute("markup")) te.setAttribute("markup", "styled");
        comum67(el, e, ordem, fontes);
        quando67(el, e, d);
        if (te != null) anexar(e, copias(te, "paragraph", "paragraph", d));
        if (campo) {
            anexar(e, copias(el, "textFieldExpression", "expression", d));
            anexar(e, copias(el, "patternExpression", "patternExpression", d));
            links67(el, e, d);
        } else anexar(e, copias(el, "text", "text", d));
        propriedades67(el, e, d);
        anexar(e, caixa67(el, e, d));
    }

    private static void links67(Element el, Element e, Document d) {
        for (String l : LINKS) anexar(e, copias(el, l, l, d));
        for (Element hp : filhos(el)) {
            if (!hp.getTagName().equals("hyperlinkParameter")) continue;
            Element h = d.createElement("hyperlinkParameter");
            if (hp.hasAttribute("name")) h.setAttribute("name", hp.getAttribute("name"));
            anexar(h, copias(hp, "hyperlinkParameterExpression", "expression", d));
            e.appendChild(h);
        }
    }

    private static void imagem67(Element el, Element e, Document d) {
        Element ge = filho(el, "graphicElement");
        Map<String, Element> fontes = new HashMap<>();
        if (ge != null) fontes.put("ge", ge);
        comum67(el, e, List.of("fill=fill@ge", "scaleImage", "rotation", "hImageAlign=hAlign", "vImageAlign=vAlign", "evaluationTime",
            "evaluationGroup", "linkType=hyperlinkType", "linkTarget=hyperlinkTarget", "usingCache=isUsingCache", "lazy=isLazy",
            "onErrorType", "bookmarkLevel"), fontes);
        quando67(el, e, d);
        anexar(e, copias(el, "imageExpression", "expression", d));
        links67(el, e, d);
        propriedades67(el, e, d);
        anexar(e, caixa67(el, e, d));
        if (ge != null) anexar(e, copias(ge, "pen", "pen", d));
    }

    private static void grafico67(Element el, Element e, Document d) {
        Element ge = filho(el, "graphicElement");
        Map<String, Element> fontes = new HashMap<>();
        if (ge != null) fontes.put("ge", ge);
        String t = el.getTagName();
        comum67(el, e, t.equals("line") ? List.of("fill=fill@ge", "direction") : t.equals("rectangle") ? List.of("fill=fill@ge", "radius") : List.of("fill=fill@ge"), fontes);
        quando67(el, e, d);
        propriedades67(el, e, d);
        if (ge != null) anexar(e, copias(ge, "pen", "pen", d));
    }

    private static void subrelatorio67(Element el, Element e, Document d) {
        comum67(el, e, List.of("usingCache=isUsingCache", "runToBottom", "overflowType"));
        quando67(el, e, d);
        Map<String, List<Element>> partes = new LinkedHashMap<>();
        partes.put("parametersMapExpression", copias(el, "parametersMapExpression", "parametersMapExpression", d));
        List<Element> pars = new ArrayList<>();
        for (Element sp : filhos(el)) {
            if (!sp.getTagName().equals("subreportParameter")) continue;
            Element p = d.createElement("parameter");
            if (sp.hasAttribute("name")) p.setAttribute("name", sp.getAttribute("name"));
            anexar(p, copias(sp, "subreportParameterExpression", "expression", d));
            pars.add(p);
        }
        partes.put("parameter", pars);
        partes.put("connectionExpression", copias(el, "connectionExpression", "connectionExpression", d));
        partes.put("dataSourceExpression", copias(el, "dataSourceExpression", "dataSourceExpression", d));
        partes.put("expression", copias(el, "subreportExpression", "expression", d));
        partes.put("returnValue", copias(el, "returnValue", "returnValue", d));
        // a ordem em que o JasperReports 7 grava (conferida nos exemplos dele)
        List<String> ordem = List.of("parametersMapExpression", "connectionExpression", "dataSourceExpression", "expression", "returnValue", "parameter");
        for (String s : ordem) anexar(e, partes.getOrDefault(s, List.of()));
        propriedades67(el, e, d);
    }

    private static Element reservado67(Element el, Document d) {
        Element re = filho(el, "reportElement");
        Element guarda = null;
        for (Element p : filhos(re)) if (p.getTagName().equals("property") && PROPRIEDADE.equals(p.getAttribute("name"))) guarda = p;
        Element resto;
        try {
            resto = (Element) d.importNode(lerElemento(guarda.getAttribute("value")), true);
        } catch (Exception x) {
            throw new IllegalStateException("elemento do formato 7 danificado: " + x.getMessage(), x);
        }
        Element e = d.createElement("element");
        e.setAttribute("kind", resto.getAttribute("kind"));
        if (!"elementGroup".equals(resto.getAttribute("kind"))) for (Map.Entry<String, String> m : COMUM.entrySet()) {
            if (m.getKey().equals("style")) continue;
            if (re.hasAttribute(m.getValue())) e.setAttribute(m.getKey(), re.getAttribute(m.getValue()));
        }
        NamedNodeMap at = resto.getAttributes();
        for (int i = 0; i < at.getLength(); i++) if (!at.item(i).getNodeName().equals("kind")) e.setAttribute(at.item(i).getNodeName(), at.item(i).getNodeValue());
        if (re.hasAttribute("style")) e.setAttribute("style", re.getAttribute("style"));
        for (Element p : filhos(re)) {
            if (p == guarda) continue;
            e.appendChild(copia(p, p.getTagName(), d));
        }
        while (resto.getFirstChild() != null) e.appendChild(resto.getFirstChild());
        return e;
    }

    // ================================================================== utilidades

    /** Copia os atributos (nome no 7 → nome no 6); um atributo fora do mapa impede a conversão. */
    private static void atributos(Element de, Element para, Map<String, String> m, String onde) throws NaoConverte {
        NamedNodeMap at = de.getAttributes();
        for (int i = 0; i < at.getLength(); i++) {
            String n = at.item(i).getNodeName();
            if (!m.containsKey(n)) throw new NaoConverte("atributo " + n + " em " + onde);
        }
        for (Map.Entry<String, String> e : m.entrySet()) if (de.hasAttribute(e.getKey())) para.setAttribute(e.getValue(), de.getAttribute(e.getKey()));
    }

    /** Copia os atributos de volta (nome no 6 → nome no 7, na ordem do mapa); os ignorados ficam de fora e os outros seguem iguais. */
    private static void atributos67(Element de, Element para, Map<String, String> m, Set<String> ignorar) {
        for (Map.Entry<String, String> e : m.entrySet()) if (de.hasAttribute(e.getKey())) para.setAttribute(e.getValue(), de.getAttribute(e.getKey()));
        NamedNodeMap at = de.getAttributes();
        for (int i = 0; i < at.getLength(); i++) {
            String n = at.item(i).getNodeName();
            if (!m.containsKey(n) && !ignorar.contains(n)) para.setAttribute(n, at.item(i).getNodeValue());
        }
    }

    /** Cópia de um elemento (atributos e conteúdo) com outro nome, no documento de destino. */
    private static Element copia(Element e, String nome, Document d) {
        Element c = d.createElement(nome);
        NamedNodeMap at = e.getAttributes();
        for (int i = 0; i < at.getLength(); i++) c.setAttribute(at.item(i).getNodeName(), at.item(i).getNodeValue());
        copiarConteudo(e, c, d);
        return c;
    }

    private static List<Element> copias(Element pai, String nome, String novo, Document d) {
        List<Element> l = new ArrayList<>();
        for (Element f : filhos(pai)) if (f.getTagName().equals(nome)) l.add(copia(f, novo, d));
        return l;
    }

    private static void copiarConteudo(Element de, Element para, Document d) {
        for (Node n = de.getFirstChild(); n != null; n = n.getNextSibling()) para.appendChild(d.importNode(n, true));
    }

    private static void anexar(Element pai, Element f) { if (f != null) pai.appendChild(f); }
    private static void anexar(Element pai, List<Element> l) { for (Element f : l) if (f != null) pai.appendChild(f); }

    private static void semTexto(Node n, Element onde) throws NaoConverte {
        if (n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().isBlank()) return;
        throw new NaoConverte("texto solto em <" + onde.getTagName() + ">");
    }

    static List<Element> filhos(Element e) {
        List<Element> l = new ArrayList<>();
        if (e == null) return l;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) l.add((Element) n);
        return l;
    }

    private static List<Element> filhosSemTexto(Element e) throws NaoConverte {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (!(n instanceof Element)) {
            if (n.getNodeType() == Node.COMMENT_NODE) throw new NaoConverte("comentário dentro de <" + e.getTagName() + ">");
            semTexto(n, e);
        }
        return filhos(e);
    }

    static Element filho(Element e, String nome) {
        for (Element f : filhos(e)) if (f.getTagName().equals(nome)) return f;
        return null;
    }

    private static Document novoDocumento() {
        try {
            Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            d.setXmlStandalone(true);
            return d;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Tira os textos em branco entre elementos (indentação), como faz a gravação. */
    private static void semEspacos(Element e) {
        boolean temElemento = false;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) { temElemento = true; break; }
        for (Node n = e.getFirstChild(); n != null; ) {
            Node prox = n.getNextSibling();
            if (temElemento && n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().isBlank()) e.removeChild(n);
            else if (n instanceof Element) semEspacos((Element) n);
            n = prox;
        }
    }

    /** XML de um elemento solto (sem declaração), para guardar numa propriedade. */
    static String serializar(Element e, boolean indentar) {
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            t.setOutputProperty(OutputKeys.INDENT, indentar ? "yes" : "no");
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(e), new StreamResult(w));
            return w.toString();
        } catch (Exception x) {
            throw new IllegalStateException(x);
        }
    }

    private static Element lerElemento(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        f.setExpandEntityReferences(false);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
    }
}
