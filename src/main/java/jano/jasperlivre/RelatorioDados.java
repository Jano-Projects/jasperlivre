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

/** Dados do relatório: campos, parâmetros, variáveis, consulta, grupos, opções, estilos e as expressões. Parte de {@link Relatorio}, dividido em camadas por assunto. */
public abstract class RelatorioDados extends RelatorioBase {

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

    private static final Pattern CLAUSULA = Pattern.compile("(\\$X\\{)([^}]*)(\\})");

    /** Nas cláusulas $X{IN, coluna, PARAMETRO} o parâmetro vem sem $P{}: troca do terceiro item em diante. */
    private static void renomearNasClausulas(Element consulta, String velho, String novo) {
        if (consulta == null) return;
        for (Node n = consulta.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() != Node.CDATA_SECTION_NODE && n.getNodeType() != Node.TEXT_NODE) continue;
            String v = CLAUSULA.matcher(n.getNodeValue()).replaceAll(m -> {
                String[] partes = m.group(2).split(",", -1);
                for (int i = 2; i < partes.length; i++) if (partes[i].trim().equals(velho)) partes[i] = partes[i].replace(velho, novo);
                return Matcher.quoteReplacement(m.group(1) + String.join(",", partes) + m.group(3));
            });
            if (!v.equals(n.getNodeValue())) n.setNodeValue(v);
        }
    }

    /** As ordenações (sortField) do conjunto que usam o campo ou a variável. */
    static List<Element> ordenacoes(Element conjunto, String tag, String nome) {
        List<Element> l = new ArrayList<>();
        if (tag.matches("field|variable"))
            for (Element o : filhos(conjunto, "sortField"))
                if (o.getAttribute("name").equals(nome) && tag.equals("Variable".equals(o.getAttribute("type")) ? "variable" : "field")) l.add(o);
        return l;
    }

    /** Renomeia e atualiza as referências (sem registrar desfazer). */
    void renomearItem(Element item, String novo) {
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
        for (Element o : ordenacoes(conjunto, tag, velho)) o.setAttribute("name", novo);
        if (tag.equals("parameter")) renomearNasClausulas(filho(conjunto, "queryString"), velho, novo);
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

    void renomearConjunto(Element ds, String novo) {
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

    static void trocarTextos(Node n, Map<String, String> trocas) { trocarTextos(n, trocas, null); }

    /** Troca textos nas expressões; com conjunto, só nas expressões (e na consulta) daquele conjunto de dados. */
    static void trocarTextos(Node n, Map<String, String> trocas, Element conjunto) {
        if (n.getNodeType() == Node.CDATA_SECTION_NODE || n.getNodeType() == Node.TEXT_NODE) {
            if (conjunto != null && n.getParentNode() instanceof Element) {
                Element pai = (Element) n.getParentNode();
                Element ds = pai.getTagName().equals("queryString") ? (Element) pai.getParentNode() : datasetDe(pai);
                if (ds != conjunto) return;
            }
            String v = n.getNodeValue(), o = v;
            if (v.contains(FormulaSimples.MARCA)) v = FormulaSimples.renomearNoTexto(v, trocas);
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
        n += ordenacoes((Element) item.getParentNode(), item.getTagName(), nome).size();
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

    static final List<String> ORDEM_PARAMETRO = List.of("property", "parameterDescription", "defaultValueExpression");
    static final List<String> ORDEM_CAMPO = List.of("property", "fieldDescription");
    static final List<String> ORDEM_VARIAVEL = List.of("variableExpression", "initialValueExpression");
    static final List<String> ORDEM_GRUPO = List.of("groupExpression", "groupHeader", "groupFooter");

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
        for (Expressao e : expressoes()) if (e.dataset == raiz() && e.texto.contains("$V{" + nome + "_COUNT}")) l.add(e.onde + ", que usa a contagem do grupo");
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
     * isItalic, isUnderline, isStrikeThrough, textAlignment, verticalAlignment, rotation, forecolor, backcolor, mode.
     */
    public static String efetivo(Element el, String chave) {
        Element re = reportElement(el), te = filho(el, "textElement"), f = filho(te, "font");
        String v = "";
        switch (chave) {
            case "forecolor": case "backcolor": case "mode": v = re == null ? "" : re.getAttribute(chave); break;
            case "textAlignment": case "verticalAlignment": case "rotation": v = te == null ? "" : te.getAttribute(chave); break;
            default: v = f == null ? "" : f.getAttribute(chave);
        }
        return v.isEmpty() ? doEstilo(el, chave) : v;
    }

    /** Valor de uma propriedade no estilo do elemento (com herança) ou no estilo padrão; "" se nenhum define. */
    static String doEstilo(Element el, String chave) {
        for (Element s : estilosDe(el)) { String a = atributoDeEstilo(s, chave); if (!a.isEmpty()) return a; }
        return "";
    }

    /** O estilo do elemento (ou o padrão) e os de que ele herda, do mais próximo ao mais distante. */
    static List<Element> estilosDe(Element el) {
        List<Element> cadeia = new ArrayList<>();
        Element re = reportElement(el);
        Element raiz = el.getOwnerDocument().getDocumentElement();
        String nomeEstilo = re == null ? "" : re.getAttribute("style");
        Set<String> vistos = new HashSet<>();
        Element s = null;
        for (Element st : filhos(raiz, "style")) if (st.getAttribute("name").equals(nomeEstilo)) s = st;
        if (s == null && nomeEstilo.isEmpty()) for (Element st : filhos(raiz, "style")) if ("true".equals(st.getAttribute("isDefault"))) s = st;
        while (s != null && vistos.add(s.getAttribute("name"))) {
            cadeia.add(s);
            String pai = s.getAttribute("style");
            s = null;
            for (Element st : filhos(raiz, "style")) if (st.getAttribute("name").equals(pai)) s = st;
        }
        return cadeia;
    }

    static String atributoDeEstilo(Element s, String chave) {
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
                if (f == null) { f = criar("font"); te.insertBefore(f, te.getFirstChild()); }   // antes do paragraph
                f.setAttribute("fontName", para);
                n++;
            }
        alterado();
        return n;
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
        /** A expressão em Java: o texto com $F{X} no meio (type="simpleText") vira a junção que o JasperReports faz. */
        public String java() { return RelatorioDados.java(no); }
    }

    static String java(Element expressao) {
        String t = expressao.getTextContent().trim();
        if (!expressao.getAttribute("type").equals("simpleText")) return t;
        StringBuilder s = new StringBuilder("\"\"");
        Matcher m = Pattern.compile("\\$[FPVR]\\{[^}]*\\}").matcher(t);
        int fim = 0;
        while (true) {
            boolean achou = m.find();
            String fixo = t.substring(fim, achou ? m.start() : t.length());
            if (!fixo.isEmpty()) s.append(" + \"").append(fixo.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "\\n")).append('"');
            if (!achou) return s.toString();
            s.append(" + ").append(m.group());
            fim = m.end();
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
        boolean dentroDeCelula = no.getTagName().matches("cellContents|orderByExpression"), foraDoCrosstab = false;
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
            if (filho(e, "dataset") != null) {   // mapa: <c:markerData>, <c:pathStyle>…; gráfico: <categoryDataset><dataset><datasetRun subDataset=…/></dataset> <categorySeries>…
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

    static String classeOu(Element e, String padrao) { return e.getAttribute("class").isEmpty() ? padrao : e.getAttribute("class"); }

    /** "Campo no Detalhe (x 120, y 4)" ou o nome do item. */
    public String descricao(Element el) {
        if (el == null) return "";
        if (reportElement(el) == null) return el.getTagName();
        Element re = reportElement(el);
        String rotulo = tipoAmigavel(el);
        if (ehTexto(el)) {
            String c = FormulaSimples.legivel(conteudo(el)).trim().replaceAll("\\s+", " ");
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

    Element expressaoNova(String tag, String valor) {
        Element e = criar(tag);
        e.appendChild(doc.createCDATASection(valor == null ? "" : valor));
        return e;
    }

    /** Definido em {@link Relatorio}. */
    public abstract void excluir(Element el);
}
