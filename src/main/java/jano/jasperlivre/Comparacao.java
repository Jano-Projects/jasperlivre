package jano.jasperlivre;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.w3c.dom.*;
import static jano.jasperlivre.Relatorio.*;

/**
 * Compara duas versões de um relatório pelo conteúdo, não pelo texto: a ordem dos atributos, a
 * indentação e os metadados do Jaspersoft Studio não contam. Elementos são reconhecidos pelo uuid
 * (mesmo quando mudam de seção ou de lugar); campos, parâmetros, variáveis, grupos e estilos, pelo nome.
 */
public final class Comparacao {

    public enum Tipo {
        ADICIONADO("+", "Adicionado"), REMOVIDO("−", "Removido"), ALTERADO("≠", "Alterado"), MOVIDO("↔", "Movido");
        public final String simbolo, rotulo;
        Tipo(String s, String r) { simbolo = s; rotulo = r; }
    }

    /** Uma mudança: o quê, onde, e cada propriedade {nome, antes, depois}. */
    public static final class Mudanca {
        public final String categoria, titulo;
        public final Tipo tipo;
        public final List<String[]> detalhes = new ArrayList<>();
        /** Elemento na versão nova (para selecionar), ou null. */
        public final Element alvo;
        Mudanca(String categoria, Tipo tipo, String titulo, Element alvo) { this.categoria = categoria; this.tipo = tipo; this.titulo = titulo; this.alvo = alvo; }
        @Override public String toString() { return tipo.simbolo + " " + titulo; }
    }

    private Comparacao() {}

    public static final List<String> CATEGORIAS = List.of("Relatório", "Consulta SQL", "Campos", "Parâmetros", "Variáveis", "Grupos",
        "Estilos", "Conjuntos de dados", "Seções", "Elementos");

    public static List<Mudanca> comparar(Relatorio antes, Relatorio depois) {
        List<Mudanca> l = new ArrayList<>();
        Element ra = antes.raiz(), rd = depois.raiz();

        // relatório: atributos da raiz, propriedades e imports
        Map<String, String> aa = new TreeMap<>(), ad = new TreeMap<>();
        atributos(ra, aa); atributos(rd, ad);
        for (Element p : filhos(ra, "property")) if (!estudio(p)) aa.put("property:" + p.getAttribute("name"), p.getAttribute("value"));
        for (Element p : filhos(rd, "property")) if (!estudio(p)) ad.put("property:" + p.getAttribute("name"), p.getAttribute("value"));
        aa.put("imports", String.join(", ", antes.importacoes())); ad.put("imports", String.join(", ", depois.importacoes()));
        Mudanca rel = new Mudanca("Relatório", Tipo.ALTERADO, "Opções do relatório", null);
        diferencas(aa, ad, rel.detalhes);
        if (!rel.detalhes.isEmpty()) l.add(rel);

        // consulta SQL
        String qa = antes.consulta().trim(), qd = depois.consulta().trim();
        Element qea = filho(ra, "queryString"), qed = filho(rd, "queryString");
        String la = qea == null ? "" : qea.getAttribute("language"), ld = qed == null ? "" : qed.getAttribute("language");
        if (!normalizarEspacos(qa).equals(normalizarEspacos(qd)) || !la.equalsIgnoreCase(ld)) {
            Mudanca m = new Mudanca("Consulta SQL", qa.isEmpty() ? Tipo.ADICIONADO : qd.isEmpty() ? Tipo.REMOVIDO : Tipo.ALTERADO, "Consulta do relatório", null);
            if (!la.equalsIgnoreCase(ld)) m.detalhes.add(new String[]{"Linguagem", la, ld});
            if (!normalizarEspacos(qa).equals(normalizarEspacos(qd))) {
                m.detalhes.add(new String[]{"Linhas alteradas", resumoDiff(qa, qd, true), resumoDiff(qa, qd, false)});
                m.detalhes.add(new String[]{"Consulta completa", qa, qd});
            }
            l.add(m);
        }

        // itens com nome
        porNome(l, "Campos", "Campo", filhos(ra, "field"), filhos(rd, "field"));
        porNome(l, "Parâmetros", "Parâmetro", filhos(ra, "parameter"), filhos(rd, "parameter"));
        porNome(l, "Variáveis", "Variável", filhos(ra, "variable"), filhos(rd, "variable"));
        porNome(l, "Estilos", "Estilo", filhos(ra, "style"), filhos(rd, "style"));
        porNome(l, "Conjuntos de dados", "Conjunto", filhos(ra, "subDataset"), filhos(rd, "subDataset"));
        List<Element> ga = filhos(ra, "group"), gd = filhos(rd, "group");
        porNome(l, "Grupos", "Grupo", ga, gd);
        List<String> ordemA = new ArrayList<>(), ordemD = new ArrayList<>();
        for (Element g : ga) ordemA.add(g.getAttribute("name"));
        for (Element g : gd) ordemD.add(g.getAttribute("name"));
        List<String> comunsA = new ArrayList<>(ordemA), comunsD = new ArrayList<>(ordemD);
        comunsA.retainAll(ordemD); comunsD.retainAll(ordemA);
        if (!comunsA.equals(comunsD)) {
            Mudanca m = new Mudanca("Grupos", Tipo.ALTERADO, "Ordem dos grupos (de fora para dentro)", null);
            m.detalhes.add(new String[]{"Ordem", String.join(" › ", ordemA), String.join(" › ", ordemD)});
            l.add(m);
        }

        // seções (bandas)
        Map<String, Element> ba = bandas(ra), bd = bandas(rd);
        for (Map.Entry<String, Element> e : bd.entrySet()) {
            Element velha = ba.get(e.getKey());
            String nome = rotuloSecao(e.getKey());
            if (velha == null) { l.add(new Mudanca("Seções", Tipo.ADICIONADO, nome, e.getValue())); continue; }
            Map<String, String> ma = achatar(velha, true), md = achatar(e.getValue(), true);
            Mudanca m = new Mudanca("Seções", Tipo.ALTERADO, nome, e.getValue());
            diferencas(ma, md, m.detalhes);
            if (!m.detalhes.isEmpty()) l.add(m);
        }
        for (String k : ba.keySet()) if (!bd.containsKey(k)) l.add(new Mudanca("Seções", Tipo.REMOVIDO, rotuloSecao(k), null));

        // elementos
        Map<String, Element[]> ea = elementosComLugar(ra, ba), ed = elementosComLugar(rd, bd);
        Map<String, String> lugarA = lugares(ea), lugarD = lugares(ed);
        // sem uuid (relatórios antigos ou feitos à mão): um elemento que "sumiu" de um lugar e "apareceu"
        // em outro com o mesmo tipo e conteúdo é o mesmo elemento, que mudou de lugar
        List<String> soAntes = new ArrayList<>(), soDepois = new ArrayList<>();
        for (String k : ea.keySet()) if (!ed.containsKey(k)) soAntes.add(k);
        for (String k : ed.keySet()) if (!ea.containsKey(k)) soDepois.add(k);
        for (String kd : soDepois) {
            Element nd = ed.get(kd)[0];
            String assinatura = tipo(nd) + "|" + conteudoDe(nd);
            if (conteudoDe(nd).isEmpty()) continue;
            for (Iterator<String> it = soAntes.iterator(); it.hasNext(); ) {
                String ka = it.next();
                Element na = ea.get(ka)[0];
                if (!(tipo(na) + "|" + conteudoDe(na)).equals(assinatura)) continue;
                it.remove();
                ea.put(kd, ea.remove(ka));
                lugarA.put(kd, lugarA.remove(ka));
                break;
            }
        }
        for (Map.Entry<String, Element[]> e : ed.entrySet()) {
            Element novo = e.getValue()[0];
            Element[] velho = ea.get(e.getKey());
            if (velho == null) {
                Mudanca m = new Mudanca("Elementos", Tipo.ADICIONADO, titulo(novo) + " em " + lugarD.get(e.getKey()), novo);
                String c = conteudoDe(novo);
                if (!c.isEmpty()) m.detalhes.add(new String[]{"Conteúdo", "", c});
                Element re = reportElement(novo);
                m.detalhes.add(new String[]{"Posição e tamanho (pt)", "", re.getAttribute("x") + ", " + re.getAttribute("y") + " · " + re.getAttribute("width") + " × " + re.getAttribute("height")});
                l.add(m);
                continue;
            }
            Map<String, String> ma = achatar(velho[0], true), md = achatar(novo, true);
            List<String[]> det = new ArrayList<>();
            boolean moveu = !lugarA.get(e.getKey()).equals(lugarD.get(e.getKey()));
            if (moveu) det.add(new String[]{"Lugar", lugarA.get(e.getKey()), lugarD.get(e.getKey())});
            diferencas(ma, md, det);
            if (det.isEmpty()) continue;
            Mudanca m = new Mudanca("Elementos", moveu ? Tipo.MOVIDO : Tipo.ALTERADO, titulo(novo) + " em " + lugarD.get(e.getKey()), novo);
            m.detalhes.addAll(det);
            l.add(m);
        }
        for (Map.Entry<String, Element[]> e : ea.entrySet()) {
            if (ed.containsKey(e.getKey())) continue;
            Mudanca m = new Mudanca("Elementos", Tipo.REMOVIDO, titulo(e.getValue()[0]) + " em " + lugarA.get(e.getKey()), null);
            String c = conteudoDe(e.getValue()[0]);
            if (!c.isEmpty()) m.detalhes.add(new String[]{"Conteúdo", c, ""});
            l.add(m);
        }
        l.sort(Comparator.comparing((Mudanca m) -> CATEGORIAS.indexOf(m.categoria)));
        return l;
    }

    // ------------------------------------------------------------------ itens com nome

    private static void porNome(List<Mudanca> l, String categoria, String rotulo, List<Element> antes, List<Element> depois) {
        Map<String, Element> ma = new LinkedHashMap<>(), md = new LinkedHashMap<>();
        for (Element e : antes) ma.put(e.getAttribute("name"), e);
        for (Element e : depois) md.put(e.getAttribute("name"), e);
        for (Map.Entry<String, Element> e : md.entrySet()) {
            Element velho = ma.get(e.getKey());
            if (velho == null) {
                Mudanca m = new Mudanca(categoria, Tipo.ADICIONADO, rotulo + " " + e.getKey(), e.getValue());
                String cls = e.getValue().getAttribute("class");
                if (!cls.isEmpty()) m.detalhes.add(new String[]{"Tipo", "", cls});
                Map<String, String> vals = achatar(e.getValue(), false);
                vals.forEach((k, v) -> { if (k.endsWith("#texto")) m.detalhes.add(new String[]{nomeAmigavel(k), "", v}); });
                l.add(m);
                continue;
            }
            Mudanca m = new Mudanca(categoria, Tipo.ALTERADO, rotulo + " " + e.getKey(), e.getValue());
            diferencas(achatar(velho, false), achatar(e.getValue(), false), m.detalhes);
            if (!m.detalhes.isEmpty()) l.add(m);
        }
        for (String k : ma.keySet()) if (!md.containsKey(k)) l.add(new Mudanca(categoria, Tipo.REMOVIDO, rotulo + " " + k, null));
    }

    // ------------------------------------------------------------------ seções e elementos

    /** Bandas por chave estável: "title", "detail[1]", "group:Cliente/groupHeader[0]"… */
    static Map<String, Element> bandas(Element raiz) {
        Map<String, Element> m = new LinkedHashMap<>();
        for (Node n = raiz.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            Element e = (Element) n;
            if (e.getTagName().equals("group")) {
                for (String s : new String[]{"groupHeader", "groupFooter"}) {
                    int i = 0;
                    for (Element b : filhos(filho(e, s), "band")) m.put("group:" + e.getAttribute("name") + "/" + s + "[" + i++ + "]", b);
                }
            } else {
                int i = 0;
                for (Element b : filhos(e, "band")) m.put(e.getTagName() + "[" + i++ + "]", b);
            }
        }
        return m;
    }

    private static final Map<String, String> SECOES = Map.ofEntries(Map.entry("background", "Fundo"), Map.entry("title", "Título"),
        Map.entry("pageHeader", "Cabeçalho da página"), Map.entry("columnHeader", "Cabeçalho da coluna"), Map.entry("detail", "Detalhe"),
        Map.entry("columnFooter", "Rodapé da coluna"), Map.entry("pageFooter", "Rodapé da página"), Map.entry("lastPageFooter", "Rodapé da última página"),
        Map.entry("summary", "Resumo"), Map.entry("noData", "Sem dados"), Map.entry("groupHeader", "Cabeçalho do grupo"), Map.entry("groupFooter", "Rodapé do grupo"));

    static String rotuloSecao(String chave) {
        String n = chave.replaceAll("\\[(\\d+)]$", "");
        int i = Integer.parseInt(chave.replaceAll(".*\\[(\\d+)]$", "$1"));
        String rot;
        if (n.startsWith("group:")) {
            String[] p = n.substring(6).split("/");
            rot = SECOES.getOrDefault(p[1], p[1]) + " " + p[0];
        } else rot = SECOES.getOrDefault(n, n);
        return rot + (i > 0 ? " (faixa " + (i + 1) + ")" : "");
    }

    /** Elementos com identidade: uuid (ou, sem uuid, lugar + posição na ordem). Valor: {elemento, banda}. */
    private static Map<String, Element[]> elementosComLugar(Element raiz, Map<String, Element> bandas) {
        Map<String, Element[]> m = new LinkedHashMap<>();
        for (Map.Entry<String, Element> b : bandas.entrySet()) coletar(b.getValue(), b.getKey(), m);
        return m;
    }

    private static void coletar(Element container, String lugar, Map<String, Element[]> m) {
        int i = 0;
        for (Node n = container.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            Element e = (Element) n;
            Element re = filho(e, "reportElement");
            if (re == null) {   // conteúdo de componentes (ex.: c:list > c:listContents)
                if (!e.getTagName().endsWith("Expression") && !e.getTagName().endsWith("datasetRun")) coletar(e, lugar, m);
                continue;
            }
            String id = re.getAttribute("uuid");
            String chave = id;
            if (id.isEmpty()) {
                // sem uuid: reconhece pelo tipo e conteúdo (resiste a mudanças de lugar); sem conteúdo, pelo lugar
                String c = conteudoDe(e).replaceAll("\\s+", " ").trim();
                String base = c.isEmpty() ? "lugar:" + lugar + "|" + tipo(e) : "conteudo:" + tipo(e) + "|" + c;
                int ocorr = 1;
                while (m.containsKey(base + "#" + ocorr)) ocorr++;
                chave = base + "#" + ocorr;
            }
            i++;
            m.put(chave, new Element[]{e});
            lugares.put(e, lugar);
            coletar(e, lugar + " › " + titulo(e), m);
        }
    }

    // lugar de cada elemento (seção e molduras), preenchido durante a coleta
    private static final Map<Element, String> lugares = new WeakHashMap<>();

    private static Map<String, String> lugares(Map<String, Element[]> m) {
        Map<String, String> l = new HashMap<>();
        for (Map.Entry<String, Element[]> e : m.entrySet()) {
            String lugar = lugares.getOrDefault(e.getValue()[0], "");
            int corte = lugar.indexOf(" › ");
            String secao = corte < 0 ? lugar : lugar.substring(0, corte);
            l.put(e.getKey(), rotuloSecao(secao) + (corte < 0 ? "" : lugar.substring(corte)));
        }
        return l;
    }

    private static String titulo(Element el) {
        String c = conteudoDe(el).replaceAll("\\s+", " ").trim();
        if (c.length() > 40) c = c.substring(0, 39) + "…";
        return tipoAmigavel(el) + (c.isEmpty() ? "" : " «" + c + "»");
    }

    private static String conteudoDe(Element el) {
        String t = tipo(el);
        if (ehTexto(el)) return conteudo(el);
        if (t.equals("image")) return expressao(el, "imageExpression");
        if (t.equals("subreport")) return expressao(el, "subreportExpression");
        if (t.matches("barcode|qrcode")) return codigo(el);
        return "";
    }

    // ------------------------------------------------------------------ achatar e comparar

    private static boolean estudio(Element p) { return p.getAttribute("name").startsWith("com.jaspersoft.studio."); }

    private static void atributos(Element e, Map<String, String> m) {
        NamedNodeMap at = e.getAttributes();
        for (int i = 0; i < at.getLength(); i++) {
            String n = at.item(i).getNodeName();
            if (n.equals("uuid") || n.startsWith("xmlns") || n.contains(":schemaLocation") || n.equals("xsi:schemaLocation")) continue;
            m.put("@" + n, at.item(i).getNodeValue());
        }
    }

    /**
     * Transforma o elemento num mapa caminho → valor (atributos e textos), sem uuid nem metadados do
     * Studio. Com pararEmElementos, não entra nos elementos de dentro (molduras, listas), que são comparados à parte.
     */
    static Map<String, String> achatar(Element e, boolean pararEmElementos) {
        Map<String, String> m = new TreeMap<>();
        achatar(e, "", m, pararEmElementos, true);
        return m;
    }

    private static void achatar(Element e, String caminho, Map<String, String> m, boolean parar, boolean raiz) {
        NamedNodeMap at = e.getAttributes();
        for (int i = 0; i < at.getLength(); i++) {
            String n = at.item(i).getNodeName();
            if (n.equals("uuid") || n.startsWith("xmlns") || n.endsWith("schemaLocation")) continue;
            m.put(caminho + "@" + n, at.item(i).getNodeValue());
        }
        StringBuilder texto = new StringBuilder();
        Map<String, Integer> contagem = new HashMap<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) { texto.append(n.getNodeValue()); continue; }
            if (!(n instanceof Element)) continue;
            Element c = (Element) n;
            if (c.getTagName().equals("property") && estudio(c)) continue;
            if (raiz && e.getTagName().equals("group") && c.getTagName().matches("groupHeader|groupFooter")) continue;   // comparadas em Seções
            if (parar && !raiz && filho(c, "reportElement") != null) continue;
            if (parar && filho(c, "reportElement") != null && !c.getTagName().equals("reportElement")) continue;
            String tag = c.getTagName().substring(c.getTagName().indexOf(':') + 1);
            String chave = tag.equals("property") ? "property[" + c.getAttribute("name") + "]"
                : tag.matches("subreportParameter|datasetParameter|field|parameter|variable|group|sortField") && !c.getAttribute("name").isEmpty() ? tag + "[" + c.getAttribute("name") + "]"
                : tag;
            int k = contagem.merge(chave, 1, Integer::sum);
            achatar(c, caminho + (caminho.isEmpty() ? "" : "/") + chave + (k > 1 ? "#" + k : ""), m, parar, false);
        }
        String t = texto.toString().trim();
        if (!t.isEmpty()) m.put(caminho + "#texto", t);
    }

    private static void diferencas(Map<String, String> a, Map<String, String> b, List<String[]> saida) {
        Set<String> chaves = new TreeSet<>(a.keySet());
        chaves.addAll(b.keySet());
        for (String k : chaves) {
            String va = a.getOrDefault(k, ""), vb = b.getOrDefault(k, "");
            if (k.endsWith("#texto") ? normalizarEspacos(va).equals(normalizarEspacos(vb)) : va.equals(vb)) continue;
            if (va.isEmpty() && vb.equals(PADRAO.get(k.replaceAll(".*@", "@"))) || vb.isEmpty() && va.equals(PADRAO.get(k.replaceAll(".*@", "@")))) continue;
            saida.add(new String[]{nomeAmigavel(k), va, vb});
        }
    }

    /** Valores que o Studio às vezes grava e às vezes omite, sem mudar nada (ex.: isBold="false"). */
    private static final Map<String, String> PADRAO = Map.of("@isBold", "false", "@isItalic", "false", "@isUnderline", "false",
        "@isStrikeThrough", "false", "@textAlignment", "Left", "@verticalAlignment", "Top", "@positionType", "FixRelativeToTop",
        "@stretchType", "NoStretch", "@mode", "", "@markup", "none");

    private static String normalizarEspacos(String s) { return s.replaceAll("\\s+", " ").trim(); }

    private static final Map<String, String> NOMES = new LinkedHashMap<>();
    static {
        String[][] n = {
            {"reportElement@x", "Posição x (pt)"}, {"reportElement@y", "Posição y (pt)"}, {"reportElement@width", "Largura (pt)"},
            {"reportElement@height", "Altura (pt)"}, {"reportElement@forecolor", "Cor do texto"}, {"reportElement@backcolor", "Cor de fundo"},
            {"reportElement@mode", "Fundo"}, {"reportElement@style", "Estilo"}, {"reportElement@positionType", "Posição na impressão"},
            {"reportElement@stretchType", "Altura na impressão"}, {"reportElement@isRemoveLineWhenBlank", "Remover espaço quando vazio"},
            {"reportElement@isPrintRepeatedValues", "Repetir valores iguais"}, {"reportElement@key", "Chave"},
            {"reportElement/printWhenExpression#texto", "Imprimir quando"}, {"printWhenExpression#texto", "Imprimir quando"},
            {"textElement@textAlignment", "Alinhamento"}, {"textElement@verticalAlignment", "Alinhamento vertical"},
            {"textElement@markup", "Marcação (HTML…)"}, {"textElement@rotation", "Rotação"},
            {"textElement/font@fontName", "Fonte"}, {"textElement/font@size", "Tamanho da fonte"}, {"textElement/font@isBold", "Negrito"},
            {"textElement/font@isItalic", "Itálico"}, {"textElement/font@isUnderline", "Sublinhado"}, {"textElement/font@isStrikeThrough", "Tachado"},
            {"textFieldExpression#texto", "Expressão"}, {"text#texto", "Texto"}, {"@pattern", "Formato"}, {"@textAdjust", "Texto maior que a caixa"},
            {"@isStretchWithOverflow", "Esticar se não couber (antigo)"}, {"@isBlankWhenNull", "Em branco quando nulo"},
            {"@evaluationTime", "Avaliar"}, {"@evaluationGroup", "Grupo da avaliação"}, {"imageExpression#texto", "Arquivo da imagem"},
            {"@scaleImage", "Escala da imagem"}, {"subreportExpression#texto", "Arquivo do sub-relatório"},
            {"connectionExpression#texto", "Conexão"}, {"dataSourceExpression#texto", "Fonte de dados"},
            {"@height", "Altura (pt)"}, {"@splitType", "Quebra entre páginas"}, {"@class", "Tipo"},
            {"variableExpression#texto", "Expressão"}, {"initialValueExpression#texto", "Valor inicial"}, {"@calculation", "Cálculo"},
            {"@resetType", "Volta a zero"}, {"@resetGroup", "Grupo em que volta a zero"}, {"defaultValueExpression#texto", "Valor padrão"},
            {"parameterDescription#texto", "Descrição"}, {"fieldDescription#texto", "Descrição"}, {"@isForPrompting", "Pedir ao usuário"},
            {"groupExpression#texto", "Expressão do grupo"}, {"@isStartNewPage", "Nova página a cada grupo"},
            {"@isReprintHeaderOnEachPage", "Repetir cabeçalho em cada página"}, {"@isResetPageNumber", "Reiniciar numeração"},
            {"@keepTogether", "Manter junto"}, {"@preventOrphanFooter", "Não deixar rodapé sozinho"},
            {"@pageWidth", "Largura da página (pt)"}, {"@pageHeight", "Altura da página (pt)"}, {"@orientation", "Orientação"},
            {"@leftMargin", "Margem esquerda (pt)"}, {"@rightMargin", "Margem direita (pt)"}, {"@topMargin", "Margem superior (pt)"},
            {"@bottomMargin", "Margem inferior (pt)"}, {"@columnWidth", "Largura da coluna (pt)"}, {"@columnCount", "Colunas"},
            {"@whenNoDataType", "Quando não há dados"}, {"@name", "Nome"}, {"imports", "Imports Java"},
            {"@fontName", "Fonte"}, {"@fontSize", "Tamanho da fonte"}, {"@isBold", "Negrito"}, {"@isItalic", "Itálico"},
            {"@isDefault", "Estilo padrão"}, {"@hTextAlign", "Alinhamento"}, {"@vTextAlign", "Alinhamento vertical"},
            {"@forecolor", "Cor do texto"}, {"@backcolor", "Cor de fundo"},
            {"queryString#texto", "Consulta"},
        };
        for (String[] p : n) NOMES.put(p[0], p[1]);
    }

    static String nomeAmigavel(String chave) {
        if (NOMES.containsKey(chave)) return NOMES.get(chave);
        for (Map.Entry<String, String> e : NOMES.entrySet()) if (chave.endsWith("/" + e.getKey()) && !e.getKey().startsWith("@")) return e.getValue();
        String atr = chave.contains("@") ? chave.substring(chave.lastIndexOf('@')) : null;
        if (atr != null && chave.indexOf('/') < 0 && NOMES.containsKey(atr)) return NOMES.get(atr);
        if (chave.startsWith("property:")) return "Propriedade " + chave.substring(9);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("subreportParameter\\[(.+?)]/subreportParameterExpression#texto").matcher(chave);
        if (m.find()) return "Parâmetro do sub-relatório " + m.group(1);
        m = java.util.regex.Pattern.compile("datasetParameter\\[(.+?)]/datasetParameterExpression#texto").matcher(chave);
        if (m.find()) return "Parâmetro do conjunto " + m.group(1);
        return chave.replace("#texto", "").replace("@", " › ");
    }


    // ------------------------------------------------------------------ diferença de linhas (SQL)

    /** Linhas que só existem de um lado (antes=true: as removidas; false: as acrescentadas). */
    static String resumoDiff(String a, String b, boolean removidas) {
        String[] la = a.split("\r?\n"), lb = b.split("\r?\n");
        int n = la.length, m = lb.length;
        if ((long) n * m > 4_000_000L) return removidas ? "(consulta grande demais para comparar linha a linha)" : "";
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--)
            for (int j = m - 1; j >= 0; j--)
                lcs[i][j] = normalizarEspacos(la[i]).equals(normalizarEspacos(lb[j])) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
        StringBuilder sb = new StringBuilder();
        int i = 0, j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && normalizarEspacos(la[i]).equals(normalizarEspacos(lb[j]))) { i++; j++; }
            else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) { if (!removidas) sb.append("linha ").append(j + 1).append(": ").append(lb[j].trim()).append('\n'); j++; }
            else { if (removidas) sb.append("linha ").append(i + 1).append(": ").append(la[i].trim()).append('\n'); i++; }
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ relatório em texto e HTML

    public static String resumo(List<Mudanca> l) {
        if (l.isEmpty()) return "Nenhuma diferença.";
        Map<Tipo, Integer> n = new EnumMap<>(Tipo.class);
        for (Mudanca m : l) n.merge(m.tipo, 1, Integer::sum);
        StringBuilder sb = new StringBuilder(l.size() + " mudança(s): ");
        List<String> partes = new ArrayList<>();
        for (Map.Entry<Tipo, Integer> e : n.entrySet()) partes.add(e.getValue() + " " + e.getKey().rotulo.toLowerCase() + (e.getValue() > 1 ? "s" : ""));
        return sb.append(String.join(", ", partes)).toString();
    }

    public static String texto(List<Mudanca> l) {
        StringBuilder sb = new StringBuilder(resumo(l)).append('\n');
        String cat = null;
        for (Mudanca m : l) {
            if (!m.categoria.equals(cat)) { cat = m.categoria; sb.append('\n').append("== ").append(cat).append('\n'); }
            sb.append(m.tipo.simbolo).append(' ').append(m.titulo).append('\n');
            for (String[] d : m.detalhes) {
                if (d[0].equals("Consulta completa")) continue;
                sb.append("    ").append(d[0]).append(": ").append(curto(d[1])).append(" → ").append(curto(d[2])).append('\n');
            }
        }
        return sb.toString();
    }

    private static String curto(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? "(vazio)" : s.length() > 120 ? s.substring(0, 119) + "…" : s;
    }

    public static String html(List<Mudanca> l, String nomeAntes, String nomeDepois) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"UTF-8\"><title>Comparação de relatórios</title><style>")
          .append("body{font-family:system-ui,-apple-system,'Segoe UI',sans-serif;margin:32px;color:#1f2933;max-width:1100px}")
          .append("h1{font-size:22px;margin:0 0 4px}h2{font-size:16px;margin:28px 0 8px;border-bottom:1px solid #d9dee5;padding-bottom:4px}")
          .append(".sub{color:#5f6b78;margin-bottom:16px}.m{margin:10px 0 14px;padding:10px 12px;border:1px solid #e3e7ec;border-radius:8px}")
          .append(".t{font-weight:600}.ADICIONADO .s{color:#2e8b57}.REMOVIDO .s{color:#c0392b}.ALTERADO .s{color:#2f6fb2}.MOVIDO .s{color:#b9770e}")
          .append(".s{display:inline-block;width:18px;font-weight:700}table{border-collapse:collapse;width:100%;margin-top:6px;font-size:13px}")
          .append("th,td{border:1px solid #e3e7ec;padding:4px 6px;text-align:left;vertical-align:top}th{background:#f4f6f8;width:22%}")
          .append("td{white-space:pre-wrap;font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12px}td.a{background:#fdf1f0}td.d{background:#eef8f1}")
          .append("</style></head><body><h1>Comparação de relatórios</h1><div class=\"sub\">Antes: <b>").append(esc(nomeAntes))
          .append("</b> · Depois: <b>").append(esc(nomeDepois)).append("</b> · ")
          .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))).append(" · JasperLivre</div><p><b>")
          .append(esc(resumo(l))).append("</b></p>");
        String cat = null;
        for (Mudanca m : l) {
            if (!m.categoria.equals(cat)) { cat = m.categoria; sb.append("<h2>").append(esc(cat)).append("</h2>"); }
            sb.append("<div class=\"m ").append(m.tipo.name()).append("\"><span class=\"s\">").append(m.tipo.simbolo).append("</span><span class=\"t\">")
              .append(esc(m.tipo.rotulo)).append(":</span> ").append(esc(m.titulo));
            if (!m.detalhes.isEmpty()) {
                sb.append("<table><tr><th>Propriedade</th><th>Antes</th><th>Depois</th></tr>");
                for (String[] d : m.detalhes)
                    sb.append("<tr><th>").append(esc(d[0])).append("</th><td class=\"a\">").append(esc(d[1])).append("</td><td class=\"d\">").append(esc(d[2])).append("</td></tr>");
                sb.append("</table>");
            }
            sb.append("</div>");
        }
        if (l.isEmpty()) sb.append("<p>Os dois relatórios são equivalentes.</p>");
        return sb.append("</body></html>").toString();
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
