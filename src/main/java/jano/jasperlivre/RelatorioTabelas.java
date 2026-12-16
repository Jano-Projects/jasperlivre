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

/** Listas, conjuntos de dados (subDataset) e tabelas (componente table). Parte de {@link Relatorio}, dividido em camadas por assunto. */
public abstract class RelatorioTabelas extends RelatorioCriacao {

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
    String conjuntoParaComponente(String pedido) {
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

    static final List<String> ORDEM_COLUNA = List.of("property", "propertyExpression", "printWhenExpression",
        "tableHeader", "tableFooter", "groupHeader", "groupFooter", "columnHeader", "columnFooter", "detailCell");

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
    static String prefixo(Element tabela) {
        String t = componente(tabela).getTagName();
        return t.contains(":") ? t.substring(0, t.indexOf(':') + 1) : "";
    }

    /** Como inserirOrdenado, comparando os nomes sem prefixo. */
    static void inserirOrdenadoLocal(Element pai, Element novo, List<String> ordem) {
        int idx = ordem.indexOf(local(novo));
        for (Element f : filhos(pai, null)) if (ordem.indexOf(local(f)) > idx) { pai.insertBefore(novo, f); return; }
        pai.appendChild(novo);
    }

    Element celulaNova(String px, String linha, int altura, Element conteudo) {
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

    Element textoNaCelula(String tag, int w, int h, String texto, boolean negrito, boolean direita) {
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

    Element colunaNova(String px, String titulo, String expressao, int largura, boolean cabecalho, String classe) {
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

    static boolean celulaDaLinha(Element tabela, String linha) {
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

    /** Total já existe no rodapé da coluna? */
    public static boolean temTotal(Element coluna) {
        Element cel = celula(coluna, "columnFooter");
        for (Element e : elementos(cel)) if (e.getTagName().equals("textField") && conteudo(e).startsWith("$V{")) return true;
        return false;
    }

}
