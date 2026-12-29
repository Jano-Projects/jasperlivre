package jano.jasperlivre;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.font.*;
import java.io.InputStream;
import java.nio.file.Path;
import java.text.AttributedString;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Regras de layout da conferência. As marcadas como erro são as mesmas que fazem o JasperReports
 * recusar o relatório ao compilar (JRVerifier): elemento abaixo do fim da seção, além da largura da
 * moldura, largura negativa, seções que não cabem na página, parâmetro da consulta não declarado.
 * As demais são avisos sobre o que sai diferente do esperado na impressão.
 */
final class Layout {

    private Layout() {}

    static void regras(Relatorio rel, Conferencia.Resultado r, List<Path> cp) {
        Medidor medidor = new Medidor(cp);
        Set<String> fontesAvisadas = new HashSet<>(Fontes.nasExtensoes(cp).keySet());   // com extensão na versão escolhida: sem aviso
        int util = rel.larguraPagina() - rel.margem("left") - rel.margem("right");
        for (Relatorio.Faixa f : rel.faixas()) {
            int altura = num(f.banda, "height", 0);
            List<Element> els = elementos(f.banda);
            for (Element el : els) {
                Element re = reportElement(el);
                int x = num(re, "x", 0), y = num(re, "y", 0), w = num(re, "width", 0), h = num(re, "height", 0);
                if (y + h > altura)
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "Passa do fim da seção (vai até "
                        + (y + h) + " pt; a seção tem " + altura + " pt). O JasperReports recusa ao compilar: aumente a seção ou suba o elemento.", el));
                if (x + w > util + rel.margem("right") || x < -rel.margem("left"))
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, rel.descricao(el), "Sai do papel (" + (x < 0 ? "à esquerda" : "à direita")
                        + "): a parte de fora não é impressa.", el));
                verificarElemento(rel, el, r, medidor, fontesAvisadas);
            }
            sobrepostos(rel, els, r);
        }
        alturasDaPagina(rel, r);
        ordenacoes(rel, r);
        consultas(rel, r);
    }

    /** Regras de cada elemento (e, nas molduras, dos de dentro). */
    private static void verificarElemento(Relatorio rel, Element el, Conferencia.Resultado r, Medidor medidor, Set<String> fontesAvisadas) {
        Element re = reportElement(el);
        if (num(re, "width", 0) < 0)
            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "Largura negativa: o JasperReports recusa ao compilar.", el));
        if (ehTexto(el)) {
            String fonte = efetivo(el, "fontName");
            if (!fonte.isEmpty() && !FONTES_SEMPRE.contains(fonte) && !"true".equals(efetivoPdf(el)) && fontesAvisadas.add(fonte))
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.DICA, "Fonte " + fonte,
                    "Não vem com o JasperReports: no PDF ela só sai igual se o computador que gera o relatório tiver a extensão dessa fonte; "
                    + "sem ela, o PDF usa Helvetica e as larguras mudam. As fontes DejaVu Sans, DejaVu Serif e DejaVu Sans Mono sempre funcionam.", el));
            if (tipo(el).equals("staticText")) cabe(rel, el, r, medidor);
        }
        if (el.getTagName().equals("frame")) {
            int larg = num(re, "width", 0) - padding(el, "left") - padding(el, "right");
            List<Element> filhos = elementos(el);
            for (Element c : filhos) {
                Element rc = reportElement(c);
                int x = num(rc, "x", 0), w = num(rc, "width", 0);
                if (x + w > larg)
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da largura da moldura (vai até " + (x + w)
                        + " pt; a moldura tem " + larg + " pt livres). O JasperReports recusa ao compilar.", c));
                verificarElemento(rel, c, r, medidor, fontesAvisadas);
            }
            sobrepostos(rel, filhos, r);
        }
        if (tipo(el).equals("table") && tabelaAvancada(el)) {
            org.w3c.dom.NodeList todos = el.getElementsByTagName("*");
            for (int i = 0; i < todos.getLength(); i++) {
                Element cel = (Element) todos.item(i), col = (Element) cel.getParentNode();
                if (local(cel).equals("cell")) col = (Element) col.getParentNode();   // <groupHeader><cell>
                if (!cel.hasAttribute("height") || !col.hasAttribute("width") || !local(col).matches("column|columnGroup")) continue;
                int livreW = num(col, "width", 0) - padding(cel, "left") - padding(cel, "right"), livreH = num(cel, "height", 0) - padding(cel, "top") - padding(cel, "bottom");
                for (Element c : elementos(cel)) {
                    Element rc = reportElement(c);
                    if (num(rc, "x", 0) + num(rc, "width", 0) > livreW || num(rc, "y", 0) + num(rc, "height", 0) > livreH)
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da célula da tabela (" + livreW + " x " + livreH
                            + " pt livres). O JasperReports recusa ao compilar.", c));
                }
            }
        }
        if (tipo(el).equals("table") && !tabelaAvancada(el)) {
            if (colunas(el).isEmpty())
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "Tabela sem colunas. O JasperReports recusa ao compilar.", el));
            java.util.Map<String, Integer> alturas = new java.util.HashMap<>();
            for (Object[] l : linhasDaTabela(el)) alturas.put((String) l[0], (Integer) l[1]);
            for (Element col : colunas(el)) {
                for (Element cel : filhos(col, null)) {
                    if (!ehCelula(cel)) continue;
                    String linha = cel.getTagName().substring(cel.getTagName().indexOf(':') + 1);
                    String nomeLinha = linha;
                    for (String[] lt : LINHAS_TABELA) if (lt[0].equals(linha)) nomeLinha = lt[1].toLowerCase();
                    int hCel = num(cel, "height", 0);
                    if (alturas.containsKey(linha) && hCel != alturas.get(linha))
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "Na linha \"" + nomeLinha + "\" as células têm alturas diferentes ("
                            + hCel + " e " + alturas.get(linha) + " pt). O JasperReports recusa ao compilar.", el));
                    int livreW = num(col, "width", 0) - padding(cel, "left") - padding(cel, "right");
                    int livreH = hCel - padding(cel, "top") - padding(cel, "bottom");
                    List<Element> filhos = elementos(cel);
                    for (Element c : filhos) {
                        Element rc = reportElement(c);
                        int x = num(rc, "x", 0), y = num(rc, "y", 0), w = num(rc, "width", 0), h = num(rc, "height", 0);
                        if (x < 0 || y < 0)
                            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Dentro de tabela, a posição não pode ser negativa. O JasperReports recusa ao compilar.", c));
                        if (y + h > livreH)
                            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da altura da célula (" + nomeLinha + ": vai até " + (y + h)
                                + " pt; a célula tem " + livreH + " pt livres). O JasperReports recusa ao compilar.", c));
                        if (x + w > livreW)
                            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da largura da coluna (vai até " + (x + w)
                                + " pt; a coluna tem " + livreW + " pt livres). O JasperReports recusa ao compilar.", c));
                        verificarElemento(rel, c, r, medidor, fontesAvisadas);
                    }
                    sobrepostos(rel, filhos, r);
                }
            }
        }
        if (tipo(el).equals("crosstab")) {
            if (filhos(el, "rowGroup").isEmpty() || filhos(el, "columnGroup").isEmpty() || filhos(el, "measure").isEmpty())
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el),
                    "A tabela cruzada precisa de pelo menos um grupo de linhas, um de colunas e um valor. O JasperReports recusa ao compilar.", el));
            for (Object[] c : celulasDaCruzada(el)) {
                Element cc = (Element) c[0];
                int livreW = (Integer) c[3] - padding(cc, "left") - padding(cc, "right"), livreH = (Integer) c[4] - padding(cc, "top") - padding(cc, "bottom");
                List<Element> filhos = elementos(cc);
                for (Element f : filhos) {
                    Element rf = reportElement(f);
                    int x = num(rf, "x", 0), y = num(rf, "y", 0), w = num(rf, "width", 0), h = num(rf, "height", 0);
                    if (x + w > livreW)
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(f), "Passa da largura da célula da tabela cruzada (" + c[5] + ": vai até "
                            + (x + w) + " pt; a célula tem " + livreW + " pt livres). O JasperReports recusa ao compilar.", f));
                    if (y + h > livreH)
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(f), "Passa da altura da célula da tabela cruzada (" + c[5] + ": vai até "
                            + (y + h) + " pt; a célula tem " + livreH + " pt livres). O JasperReports recusa ao compilar.", f));
                    String t = tipo(f);
                    if (t.matches("chart|crosstab"))
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(f), "Gráficos e tabelas cruzadas não podem ficar dentro de uma célula de tabela cruzada.", f));
                    String quando = f.getAttribute("evaluationTime");
                    if (!quando.isEmpty() && !quando.equals("Now"))
                        r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(f), "Dentro de tabela cruzada, os campos são avaliados na hora: tire o \"avaliar no fim\".", f));
                    verificarElemento(rel, f, r, medidor, fontesAvisadas);
                }
                sobrepostos(rel, filhos, r);
            }
        }
        if (tipo(el).equals("list")) {
            Element in = interior(el);
            boolean horizontal = "Horizontal".equals(componente(el).getAttribute("printOrder"));
            int hItem = num(in, "height", 0);
            int lItem = in.hasAttribute("width") ? num(in, "width", 0) : num(re, "width", 0);
            if (execucao(el) == null)
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "A lista não diz de qual conjunto de dados vêm as linhas.", el));
            if (horizontal && !in.hasAttribute("width"))
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "Lista na horizontal precisa da largura do item.", el));
            if (horizontal && lItem > num(re, "width", 0))
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(el), "O item (" + lItem + " pt) é mais largo que a lista ("
                    + num(re, "width", 0) + " pt). O JasperReports recusa ao compilar.", el));
            List<Element> filhos = elementosDentro(el);
            for (Element c : filhos) {
                Element rc = reportElement(c);
                int x = num(rc, "x", 0), y = num(rc, "y", 0), w = num(rc, "width", 0), h = num(rc, "height", 0);
                if (x < 0 || y < 0)
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Dentro de lista, a posição não pode ser negativa. O JasperReports recusa ao compilar.", c));
                if (y + h > hItem)
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da altura do item da lista (vai até " + (y + h)
                        + " pt; o item tem " + hItem + " pt). O JasperReports recusa ao compilar.", c));
                if (x + w > lItem)
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, rel.descricao(c), "Passa da largura do item da lista (vai até " + (x + w)
                        + " pt; o item tem " + lItem + " pt). O JasperReports recusa ao compilar.", c));
                verificarElemento(rel, c, r, medidor, fontesAvisadas);
            }
            sobrepostos(rel, filhos, r);
        }
    }

    /** Fontes sempre disponíveis no PDF: as lógicas do Java (viram Helvetica, Times, Courier) e as DejaVu do jasperreports-fonts. */
    static final Set<String> FONTES_SEMPRE = Set.of("SansSerif", "Serif", "Monospaced", "Dialog", "DialogInput",
        "DejaVu Sans", "DejaVu Serif", "DejaVu Sans Mono");

    private static String efetivoPdf(Element el) {
        Element f = filho(filho(el, "textElement"), "font");
        return f == null ? "" : f.getAttribute("isPdfEmbedded");
    }

    static int padding(Element el, String lado) {
        Element box = filho(el, "box");
        if (box == null) return 0;
        String v = box.getAttribute(lado + "Padding");
        if (v.isEmpty()) v = box.getAttribute("padding");
        try { return v.isEmpty() ? 0 : (int) Math.round(Double.parseDouble(v)); } catch (NumberFormatException e) { return 0; }
    }

    /** Textos que se sobrepõem (sem condição de impressão que os separe) ficam ilegíveis. */
    private static void sobrepostos(Relatorio rel, List<Element> els, Conferencia.Resultado r) {
        List<Element> textos = new ArrayList<>();
        for (Element e : els) if (ehTexto(e) && imprimirQuando(e).isEmpty() && !conteudo(e).isBlank()) textos.add(e);
        Set<Element> avisados = new HashSet<>();
        for (int i = 0; i < textos.size(); i++)
            for (int j = i + 1; j < textos.size(); j++) {
                Element a = reportElement(textos.get(i)), b = reportElement(textos.get(j));
                int ix = Math.min(num(a, "x", 0) + num(a, "width", 0), num(b, "x", 0) + num(b, "width", 0)) - Math.max(num(a, "x", 0), num(b, "x", 0));
                int iy = Math.min(num(a, "y", 0) + alturaOcupada(textos.get(i)), num(b, "y", 0) + alturaOcupada(textos.get(j)))
                    - Math.max(num(a, "y", 0), num(b, "y", 0));
                if (ix >= 3 && iy >= 3 && avisados.add(textos.get(j)))
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.DICA, rel.descricao(textos.get(j)),
                        "Está por cima de " + tipoAmigavel(textos.get(i)) + " «" + curto(conteudo(textos.get(i))) + "» (" + ix + " × " + iy
                        + " pt em comum). Se os dois aparecem juntos, os textos se misturam.", textos.get(j)));
            }
    }

    /**
     * Altura que o texto ocupa de fato: num texto fixo alinhado ao topo, as linhas escritas (a caixa
     * pode ser maior que as letras); nos demais, a caixa inteira.
     */
    private static int alturaOcupada(Element el) {
        Element re = reportElement(el);
        int h = num(re, "height", 0);
        if (!tipo(el).equals("staticText")) return h;
        String va = efetivo(el, "verticalAlignment");
        if (!va.isEmpty() && !va.equals("Top")) return h;
        float tam = 10f;
        try { if (!efetivo(el, "size").isEmpty()) tam = Float.parseFloat(efetivo(el, "size")); } catch (NumberFormatException e) { return h; }
        int linhas = conteudo(el).replaceAll("[\\s\\u00A0]+$", "").split("\r?\n", -1).length;
        return Math.min(h, (int) Math.ceil(tam * 1.25f * linhas));
    }

    private static String curto(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > 30 ? s.substring(0, 29) + "…" : s;
    }

    /** Texto fixo que não cabe na caixa: as linhas de baixo não saem (o JasperReports corta). */
    private static void cabe(Relatorio rel, Element el, Conferencia.Resultado r, Medidor medidor) {
        Element te = filho(el, "textElement");
        if (te != null && !te.getAttribute("markup").isEmpty() && !te.getAttribute("markup").equals("none")) return;
        if (te != null && te.getAttribute("rotation").matches("Left|Right")) return;
        Element par = filho(te, "paragraph");
        if (par != null && !par.getAttribute("lineSpacing").isEmpty() && !par.getAttribute("lineSpacing").equals("Single")) return;
        String texto = conteudo(el).replaceAll("[\\s\\u00A0]+$", "");   // quebras de linha no fim não ocupam nada visível
        if (texto.isBlank()) return;
        float tam = 10f;
        try { if (!efetivo(el, "size").isEmpty()) tam = Float.parseFloat(efetivo(el, "size")); } catch (NumberFormatException e) { return; }
        int estilo = ("true".equals(efetivo(el, "isBold")) ? Font.BOLD : 0) | ("true".equals(efetivo(el, "isItalic")) ? Font.ITALIC : 0);
        Font f = medidor.fonte(efetivo(el, "fontName"), estilo, tam);
        if (f == null) return;   // sem a fonte certa, a medida não seria confiável
        Element re = reportElement(el);
        int recuo = par == null ? 0 : num(par, "leftIndent", 0) + num(par, "rightIndent", 0) + num(par, "firstLineIndent", 0);
        float largura = num(re, "width", 0) - padding(el, "left") - padding(el, "right") - recuo;
        float altura = num(re, "height", 0) - padding(el, "top") - padding(el, "bottom");
        if (largura <= 2 || altura <= 0) return;
        FontRenderContext frc = new FontRenderContext(null, true, true);
        int linhas = 0;
        float alturaLinha = 0;
        for (String paragrafo : texto.split("\r?\n", -1)) {
            if (paragrafo.isEmpty()) { LineMetrics lm = f.getLineMetrics("Ag", frc); alturaLinha = lm.getAscent() + lm.getDescent() + lm.getLeading(); linhas++; continue; }
            AttributedString as = new AttributedString(paragrafo);
            as.addAttribute(TextAttribute.FONT, f);
            LineBreakMeasurer lbm = new LineBreakMeasurer(as.getIterator(), frc);
            while (lbm.getPosition() < paragrafo.length()) {
                TextLayout tl = lbm.nextLayout(largura);
                alturaLinha = tl.getAscent() + tl.getDescent() + tl.getLeading();
                linhas++;
            }
        }
        if (linhas >= 2 && linhas * alturaLinha > altura + alturaLinha * 0.5f) {
            int cabem = Math.max(0, (int) Math.floor((altura + 0.01f) / alturaLinha));
            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, rel.descricao(el), "O texto precisa de " + linhas + " linha(s) e a caixa só tem altura para "
                + cabem + ": " + (cabem == 0 ? "ele não sai" : "o restante é cortado") + ". Aumente a caixa ou diminua a fonte.", el));
        }
    }

    /** Seções que, somadas às margens, não cabem na página (mesma regra do JasperReports). */
    private static void alturasDaPagina(Relatorio rel, Conferencia.Resultado r) {
        int pagina = num(rel.raiz(), "pageHeight", 842), margens = rel.margem("top") + rel.margem("bottom");
        Map<String, Integer> alt = new HashMap<>(), corte = new HashMap<>();
        for (Relatorio.Faixa f : rel.faixas())
            if (!f.secao.equals("detail") && !f.secao.startsWith("group")) { alt.put(f.secao, num(f.banda, "height", 0)); corte.put(f.secao, alturaSemCorte(f.banda)); }
        int cabecalhos = alt.getOrDefault("pageHeader", 0) + alt.getOrDefault("columnHeader", 0) + alt.getOrDefault("columnFooter", 0), fixas = cabecalhos + alt.getOrDefault("pageFooter", 0);
        boolean tituloSeparado = "true".equals(rel.raiz().getAttribute("isTitleNewPage"));
        naoCabe(r, "Seção Fundo", "O fundo e as margens", margens + alt.getOrDefault("background", 0), pagina, null);
        if (tituloSeparado) naoCabe(r, "Seção Título", "O título e as margens", margens + corte.getOrDefault("title", 0), pagina, null);
        else naoCabe(r, "Seções da página", "Título, cabeçalhos, rodapés e margens", margens + corte.getOrDefault("title", 0) + fixas, pagina, null);
        if (tituloSeparado || !alt.containsKey("title")) naoCabe(r, "Seções da página", "Cabeçalhos, rodapés e margens", margens + fixas, pagina, null);
        naoCabe(r, "Seções da página", "Cabeçalhos, rodapé da última página e margens", margens + cabecalhos + alt.getOrDefault("lastPageFooter", 0), pagina, null);
        naoCabe(r, "Seção Resumo", "O resumo e as margens", margens + corte.getOrDefault("summary", 0), pagina, null);
        naoCabe(r, "Seção Sem dados", "A seção e as margens", margens + corte.getOrDefault("noData", 0), pagina, null);
        for (Relatorio.Faixa f : rel.faixas()) {
            boolean grupo = f.secao.startsWith("group");
            if (!f.secao.equals("detail") && !grupo) continue;
            // cabeçalho e rodapé de grupo precisam caber na primeira página, junto do título
            naoCabe(r, "Seção " + f.rotulo, grupo ? "A seção, o título, os cabeçalhos, os rodapés e as margens" : "A seção, os cabeçalhos, os rodapés e as margens",
                margens + fixas + (grupo ? alt.getOrDefault("title", 0) : 0) + alturaSemCorte(f.banda), pagina, f.banda);
        }
        if (rel.doc().getElementsByTagName("part").getLength() > 0 && !rel.faixas().isEmpty())
            r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, "Relatório em partes", "Um relatório montado em partes (livro) não pode ter seções próprias: "
                + "o JasperReports recusa ao compilar. Coloque o conteúdo nos relatórios de cada parte.", null));
    }

    /** O que da banda precisa ficar inteiro numa página: tudo, ou até o fim do primeiro elemento se ela puder ser cortada (Immediate). */
    private static int alturaSemCorte(Element banda) {
        int h = num(banda, "height", 0);
        if ("Immediate".equals(banda.getAttribute("splitType")))
            for (Element e : elementos(banda)) h = Math.min(h, num(reportElement(e), "y", 0) + num(reportElement(e), "height", 0));
        return h;
    }

    private static void naoCabe(Conferencia.Resultado r, String onde, String quem, int total, int pagina, Element alvo) {
        if (total > pagina) r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, onde, quem + " somam " + total + " pt, mais que a altura da página ("
            + pagina + " pt). O JasperReports recusa ao compilar: diminua as alturas ou aumente a página.", alvo));
    }

    /** Ordenações por um campo ou variável que não existe. */
    private static void ordenacoes(Relatorio rel, Conferencia.Resultado r) {
        org.w3c.dom.NodeList l = rel.doc().getElementsByTagName("sortField");
        for (int i = 0; i < l.getLength(); i++) {
            Element o = (Element) l.item(i), ds = (Element) o.getParentNode();
            boolean variavel = "Variable".equals(o.getAttribute("type"));
            if (filhos(ds, variavel ? "variable" : "field").stream().noneMatch(x -> x.getAttribute("name").equals(o.getAttribute("name"))))
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, "Ordenar por " + o.getAttribute("name"), (variavel ? "A variável " : "O campo ")
                    + o.getAttribute("name") + " não existe" + (ds == rel.raiz() ? "" : " no conjunto " + ds.getAttribute("name")) + ". O JasperReports recusa ao compilar.", null));
        }
    }

    /** Parâmetros usados nas consultas SQL (principal e conjuntos de dados) precisam estar declarados. */
    private static final Set<String> EMBUTIDOS = Set.of("ORACLE_REF_CURSOR");

    private static void consultas(Relatorio rel, Conferencia.Resultado r) {
        List<Element> conjuntos = new ArrayList<>();
        conjuntos.add(rel.raiz());
        conjuntos.addAll(filhos(rel.raiz(), "subDataset"));
        for (Element ds : conjuntos) {
            Element q = filho(ds, "queryString");
            if (q == null) continue;
            String ling = q.getAttribute("language").toLowerCase(Locale.ROOT);
            if (!ling.isEmpty() && !ling.equals("sql") && !ling.equals("plsql")) continue;
            Set<String> declarados = new HashSet<>();
            for (Element p : filhos(ds, "parameter")) declarados.add(p.getAttribute("name"));
            String sql = q.getTextContent();
            Set<String> usados = new LinkedHashSet<>();
            Matcher m = Pattern.compile("\\$P!?\\{([^}]+)\\}").matcher(sql);
            while (m.find()) usados.add(m.group(1));
            m = Pattern.compile("\\$X\\{[^,}]+,[^,}]+,\\s*([^,}\\s]+)\\s*(,[^}]*)?\\}").matcher(sql);
            while (m.find()) usados.add(m.group(1));
            String onde = ds == rel.raiz() ? "Consulta SQL" : "Consulta do conjunto " + ds.getAttribute("name");
            for (String u : usados)
                if (!declarados.contains(u) && !Conferencia.PADRAO_P.containsKey(u) && !EMBUTIDOS.contains(u))
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.ERRO, onde, "Usa $P{" + u + "}, que não está declarado"
                        + (ds == rel.raiz() ? "" : " no conjunto") + ". O JasperReports recusa ao compilar (\"Query parameter not found\"). Crie o parâmetro com esse nome.",
                        ds == rel.raiz() ? null : ds));
        }
    }

    // ------------------------------------------------------------------ fontes para medir

    /** Fontes para medir textos: as instaladas e, se faltar, as DejaVu de dentro do jasperreports-fonts. */
    private static final class Medidor {
        private final List<Path> cp;
        private final Set<String> instaladas;
        private final Map<String, Font> cache = new HashMap<>();
        Medidor(List<Path> cp) {
            this.cp = cp;
            Set<String> s = new HashSet<>();
            try { s.addAll(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())); } catch (Throwable ignorado) { }
            instaladas = s;
        }

        Font fonte(String nome, int estilo, float tam) {
            if (nome.isEmpty()) nome = "SansSerif";
            if (instaladas.contains(nome) || Set.of("SansSerif", "Serif", "Monospaced", "Dialog", "DialogInput").contains(nome)) {
                if (!instaladas.contains(nome) && !Set.of("SansSerif", "Serif", "Monospaced", "Dialog", "DialogInput").contains(nome)) return null;
                return new Font(nome, estilo, 1).deriveFont(tam);
            }
            String arq = arquivoDejaVu(nome, estilo);
            if (arq == null) return null;
            Font base = cache.computeIfAbsent(arq, this::carregar);
            return base == null ? null : base.deriveFont(tam);
        }

        private static String arquivoDejaVu(String nome, int estilo) {
            String b = (estilo & Font.BOLD) != 0 ? "Bold" : "", i = (estilo & Font.ITALIC) != 0 ? "Oblique" : "";
            switch (nome) {
                case "DejaVu Sans": return "DejaVuSans" + (b + i).replaceAll("^(.)", "-$1") + ".ttf";
                case "DejaVu Sans Mono": return "DejaVuSansMono" + (b + i).replaceAll("^(.)", "-$1") + ".ttf";
                case "DejaVu Serif": return "DejaVuSerif" + (b + i.replace("Oblique", "Italic")).replaceAll("^(.)", "-$1") + ".ttf";
                default: return null;
            }
        }

        private Font carregar(String arquivo) {
            for (Path p : cp) {
                if (!p.getFileName().toString().startsWith("jasperreports-fonts")) continue;
                try (ZipFile z = new ZipFile(p.toFile())) {
                    var entrada = z.stream().filter(e -> e.getName().endsWith("/" + arquivo)).findFirst().orElse(null);
                    if (entrada == null) continue;
                    try (InputStream in = z.getInputStream(entrada)) { return Font.createFont(Font.TRUETYPE_FONT, in); }
                } catch (Exception ignorado) { }
            }
            return null;
        }
    }
}
