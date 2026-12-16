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

/** Gráficos e tabelas cruzadas (crosstab). Parte de {@link Relatorio}, dividido em camadas por assunto. */
public abstract class RelatorioGraficos extends RelatorioTabelas {

    // ------------------------------------------------------------------ gráficos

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

    static String tagDoGrafico(Element g, String qual) {
        switch (qual) {
            case "serie": return "seriesExpression";
            case "categoria": return g.getTagName().equals("pieChart") ? "keyExpression" : "categoryExpression";
            default: return "valueExpression";
        }
    }

    static final List<String> ORDEM_SERIE = List.of("seriesExpression", "categoryExpression", "keyExpression", "valueExpression",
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
    void montarGrafico(Element g, Element container, String conjunto) {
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

    Element plotNovo(String tag) {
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

    /** Cálculos da medida: valor, nome. */
    public static final String[][] CALCULOS_CRUZADA = {{"Sum", "Soma"}, {"Count", "Contagem"}, {"Average", "Média"}, {"Highest", "Maior"},
        {"Lowest", "Menor"}, {"DistinctCount", "Contagem de diferentes"}};

    public static List<Element> gruposDaCruzada(Element ct, String tag) { return filhos(ct, tag); }
    public static List<Element> medidas(Element ct) { return filhos(ct, "measure"); }

    Element conteudoDeCelula(String cor, Element elemento) {
        Element cc = criar("cellContents");
        if (cor != null) { cc.setAttribute("backcolor", cor); cc.setAttribute("mode", "Opaque"); }
        Element box = criar("box"), pen = criar("pen");
        pen.setAttribute("lineWidth", "0.5"); pen.setAttribute("lineColor", "#BFBFBF");
        box.appendChild(pen); cc.appendChild(box);
        if (elemento != null) cc.appendChild(elemento);
        return cc;
    }

    static String nomeLivre(Element ct, String base) {
        String b = base.replaceAll("[^A-Za-z0-9_]", "_");
        if (b.isEmpty() || !Character.isJavaIdentifierStart(b.charAt(0))) b = "G" + b;
        Set<String> usados = new HashSet<>();
        for (String t : new String[]{"rowGroup", "columnGroup", "measure", "crosstabParameter"}) for (Element e : filhos(ct, t)) usados.add(e.getAttribute("name"));
        String n = b;
        for (int i = 2; usados.contains(n); i++) n = b + i;
        return n;
    }

    /** Tabela cruzada nova: linhas por um campo, colunas por outro, soma de um valor, com totais. */
    void montarCrosstab(Element ct, Element container, String conjunto) {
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

    Element bucketNovo(String expressao, String classe) {
        Element b = criar("bucket");
        b.setAttribute("class", classe);
        b.appendChild(expressaoNova("bucketExpression", expressao));
        return b;
    }

    Element cabecalhoCruz(String tag, String expressao, int w, int h, boolean total, String cor) {
        Element c = criar(tag);
        Element t = expressao == null ? textoNaCelula("staticText", w, h, "Total", true, false) : textoNaCelula("textField", w, h, expressao, false, false);
        if (expressao != null) t.removeAttribute("textAdjust");
        c.appendChild(conteudoDeCelula(cor, t));
        return c;
    }

    /** Célula de valor (crosstabCell): base, total da linha, total da coluna ou total geral. */
    Element celulaCruz(Element ct, String totalLinha, String totalColuna, int w, int h) {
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
}
