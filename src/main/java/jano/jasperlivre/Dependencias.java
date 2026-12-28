package jano.jasperlivre;

import java.util.*;
import java.util.regex.Matcher;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Quem usa o quê no relatório, da tabela do banco até o texto na folha:
 * tabela → coluna do SELECT → campo → fórmula, total ou grupo → elemento.
 * Também planeja uma remoção: o que cai junto, o que precisa de revisão e o que pode ficar.
 */
public final class Dependencias {

    public enum Tipo {
        TABELA("Tabela"), COLUNA("Coluna do SELECT"), CONDICAO("Condição da consulta"), PARAMETRO("Parâmetro"), CAMPO("Campo"), FILTRO("Filtro"),
        FORMULA("Fórmula"), TOTAL("Total"), GRUPO("Grupo"), CONJUNTO("Conjunto de dados"), ELEMENTO("Na folha"), SECAO("Seção");
        public final String nome; Tipo(String n) { nome = n; }
    }

    /** Um item do mapa. el: o elemento do .jrxml (null para tabelas, colunas e condições, que estão dentro do SQL). */
    public static final class Item {
        public final Tipo tipo; public final String nome; public final Element el, conjunto;
        /** O que este item usa e quem usa este item. */
        public final Set<Item> usa = new LinkedHashSet<>(), usadoPor = new LinkedHashSet<>();
        /** Só no FROM: a tabela já tem apelido no nome. */
        final Object parte;
        Item(Tipo tipo, String nome, Element el, Element conjunto, Object parte) { this.tipo = tipo; this.nome = nome; this.el = el; this.conjunto = conjunto; this.parte = parte; }
        @Override public String toString() { return tipo.nome + " " + nome; }
    }

    private final Relatorio rel;
    public final List<Item> itens = new ArrayList<>();
    private final Map<String, Item> porChave = new HashMap<>();
    private final Map<Element, Item> porElemento = new HashMap<>();
    /** Por conjunto de dados: o que não dá para saber (coluna sem tabela, consulta que não se edita por partes). */
    public final List<String> duvidas = new ArrayList<>();

    public Dependencias(Relatorio rel) {
        this.rel = rel;
        List<Element> conjuntos = new ArrayList<>(List.of(rel.raiz()));
        conjuntos.addAll(rel.conjuntos());
        for (Element c : conjuntos) conjunto(c);
        for (Element c : conjuntos) for (Element v : filhos(c, "variable"))
            for (String a : new String[]{"resetGroup", "incrementGroup"}) if (!v.getAttribute(a).isEmpty()) liga(porElemento.get(v), achar(c, "group", v.getAttribute(a)));
        for (RelatorioDados.Expressao e : rel.expressoes()) expressao(e);
        ligacoesDosElementos();
        itens.sort(Comparator.comparing((Item i) -> i.tipo));
    }

    private Item novo(Tipo t, String nome, Element el, Element conjunto, Object parte, String chave) {
        Item i = new Item(t, nome, el, conjunto, parte);
        itens.add(i);
        if (el != null) porElemento.put(el, i);
        if (chave != null) porChave.put(System.identityHashCode(conjunto) + chave, i);
        return i;
    }

    private Item achar(Element conjunto, String tag, String nome) { return porChave.get(System.identityHashCode(conjunto) + tag + ":" + nome); }

    private static void liga(Item quem, Item usado) {
        if (quem == null || usado == null || quem == usado) return;
        quem.usa.add(usado);
        usado.usadoPor.add(quem);
    }

    private void conjunto(Element c) {
        String sufixo = c == rel.raiz() ? "" : " (" + c.getAttribute("name") + ")";
        if (c != rel.raiz()) novo(Tipo.CONJUNTO, c.getAttribute("name"), c, c, null, null);
        for (Element p : filhos(c, "parameter")) novo(Tipo.PARAMETRO, p.getAttribute("name") + sufixo, p, c, null, "parameter:" + p.getAttribute("name"));
        String sql = consultaDe(rel, c);
        ConsultaSql q = new ConsultaSql(sql);
        if (!sql.isBlank() && !q.editavel()) duvidas.add((sufixo.isEmpty() ? "Consulta" : "Consulta" + sufixo) + ": " + q.motivo);
        Map<String, Item> tabelas = new HashMap<>();
        for (ConsultaSql.Tabela t : q.tabelas) {
            String nome = t.subconsulta() ? "(subconsulta) " + t.chave() : t.nome() + (t.apelido().isEmpty() ? "" : " " + t.apelido());
            tabelas.put(t.chave().toUpperCase(Locale.ROOT), novo(Tipo.TABELA, nome + sufixo, null, c, t, "tabela:" + t.chave().toUpperCase(Locale.ROOT)));
        }
        for (ConsultaSql.Tabela t : q.tabelas) {
            Item i = tabelas.get(t.chave().toUpperCase(Locale.ROOT));
            for (String u : t.usa()) liga(i, tabelas.get(u));
            for (String p : ConsultaSql.parametros(t.ligacao())) liga(i, achar(c, "parameter", p));
        }
        for (ConsultaSql.Coluna k : q.colunas) {
            Item i = novo(Tipo.COLUNA, (k.nome().isEmpty() ? k.expressao() : k.nome()) + sufixo, null, c, k, "coluna:" + k.nome().toUpperCase(Locale.ROOT));
            for (String t : q.tabelasDe(k)) liga(i, tabelas.get(t));
            for (String p : ConsultaSql.parametros(k.expressao())) liga(i, achar(c, "parameter", p));
        }
        for (ConsultaSql.Coluna k : q.colunasIncertas()) duvidas.add("A coluna " + (k.nome().equals("*") ? k.expressao() : k.nome()) + sufixo + " não diz de qual tabela vem.");
        for (ConsultaSql.Parte p : q.condicoes) condicao(p, "", c, sufixo, tabelas);
        for (ConsultaSql.Parte p : q.agrupamento) condicao(p, "GROUP BY ", c, sufixo, tabelas);
        for (ConsultaSql.Parte p : q.ordem) condicao(p, "ORDER BY ", c, sufixo, tabelas);
        if (!q.editavel()) for (String p : ConsultaSql.parametros(sql)) liga(novoOu("Consulta SQL" + sufixo, c), achar(c, "parameter", p));

        for (Element f : filhos(c, "field")) {
            Item i = novo(Tipo.CAMPO, f.getAttribute("name") + sufixo, f, c, null, "field:" + f.getAttribute("name"));
            Item col = porChave.get(System.identityHashCode(c) + "coluna:" + f.getAttribute("name").toUpperCase(Locale.ROOT));
            if (col != null) liga(i, col);
            else if (q.editavel() && q.colunas.stream().noneMatch(k -> k.nome().equals("*"))) duvidas.add("O campo " + f.getAttribute("name") + sufixo + " não vem de nenhuma coluna do SELECT.");
        }
        for (Element v : filhos(c, "variable")) novo(Formulas.ehFormula(v) ? Tipo.FORMULA : Tipo.TOTAL, v.getAttribute("name") + sufixo, v, c, null, "variable:" + v.getAttribute("name"));
        for (Element g : filhos(c, "group")) novo(Tipo.GRUPO, g.getAttribute("name") + sufixo, g, c, null, "group:" + g.getAttribute("name"));
        Element f = filho(c, "filterExpression");
        if (f != null) novo(Tipo.FILTRO, c == rel.raiz() ? "Filtro do relatório" : "Filtro do conjunto " + c.getAttribute("name"), f, c, null, null);
    }

    private Item novoOu(String nome, Element c) {
        for (Item i : itens) if (i.tipo == Tipo.CONDICAO && i.nome.equals(nome)) return i;
        return novo(Tipo.CONDICAO, nome, null, c, null, null);
    }

    private void condicao(ConsultaSql.Parte p, String antes, Element c, String sufixo, Map<String, Item> tabelas) {
        Item i = novo(Tipo.CONDICAO, antes + p.texto().trim().replaceAll("\\s+", " ") + sufixo, null, c, p, null);
        for (String t : p.tabelas()) liga(i, tabelas.get(t));
        for (String x : ConsultaSql.parametros(p.texto())) liga(i, achar(c, "parameter", x));
    }

    static String consultaDe(Relatorio rel, Element c) { return c == rel.raiz() ? rel.consulta() : Relatorio.consultaDe(c); }

    /** O item de quem guarda uma expressão: a variável, o grupo, o parâmetro, o filtro, a seção ou o elemento da folha. */
    private Item dono(RelatorioDados.Expressao e) {
        if (e.no.getTagName().equals("filterExpression")) return porElemento.get(e.no);
        Element d = e.dono;
        Item i = porElemento.get(d);
        if (i != null) return i;
        for (org.w3c.dom.Node n = d; n instanceof Element x; n = n.getParentNode()) {
            if (reportElement(x) != null) { d = x; break; }
            if (x.getTagName().equals("band")) { if (porElemento.containsKey(x)) return porElemento.get(x); return novo(Tipo.SECAO, rel.rotuloBanda(x), x, e.dataset, null, null); }
        }
        i = porElemento.get(d);
        return i != null ? i : novo(Tipo.ELEMENTO, reportElement(d) != null ? rel.descricao(d) : e.onde, d, e.dataset, null, null);
    }

    private void expressao(RelatorioDados.Expressao e) {
        Item quem = dono(e);
        Matcher m = Formulas.REF.matcher(e.texto);
        while (m.find()) {
            String nome = m.group(2);
            liga(quem, achar(e.dataset, m.group(1).equals("F") ? "field" : m.group(1).equals("P") ? "parameter" : "variable", nome));
            if (m.group(1).equals("V") && nome.endsWith("_COUNT")) liga(quem, achar(e.dataset, "group", nome.substring(0, nome.length() - 6)));
        }
    }

    /** Ligações por nome, fora das expressões: ordem do relatório, valores devolvidos, conjunto usado, grupo da avaliação. */
    private void ligacoesDosElementos() {
        org.w3c.dom.NodeList todos = rel.raiz().getElementsByTagName("*");
        for (int k = 0; k < todos.getLength(); k++) {
            Element e = (Element) todos.item(k);
            String local = e.getTagName().substring(e.getTagName().indexOf(':') + 1);
            boolean conjunto = local.equals("datasetRun"), devolve = local.equals("returnValue") && e.hasAttribute("toVariable"),
                noGrupo = !e.getAttribute("evaluationGroup").isEmpty() || !e.getAttribute("printWhenGroupChanges").isEmpty();
            if (local.equals("sortField")) {
                Element c = (Element) e.getParentNode();
                liga(novo(Tipo.CONDICAO, "Ordenar por " + e.getAttribute("name"), e, c, null, null), achar(c, "Variable".equals(e.getAttribute("type")) ? "variable" : "field", e.getAttribute("name")));
                continue;
            }
            if (!conjunto && !devolve && !noGrupo) continue;
            Element d = e;
            while (d != null && reportElement(d) == null) d = d.getParentNode() instanceof Element x ? x : null;
            if (d == null) continue;
            Item i = porElemento.get(d);
            if (i == null) i = novo(Tipo.ELEMENTO, rel.descricao(d), d, datasetDe(d), null, null);
            if (conjunto) liga(i, porElemento.get(rel.conjunto(e.getAttribute("subDataset"))));
            // o valor devolvido entra na variável: sem ela, o relatório não compila
            if (devolve) liga(i, achar(datasetDe(d), "variable", e.getAttribute("toVariable")));
            for (String a : new String[]{"evaluationGroup", "printWhenGroupChanges"}) if (!e.getAttribute(a).isEmpty()) liga(i, achar(datasetDe(d), "group", e.getAttribute(a)));
        }
    }

    // ------------------------------------------------------------------ consultas

    /** O item de um elemento do .jrxml (campo, parâmetro, variável, grupo ou elemento da folha), ou null. */
    public Item de(Element el) { return porElemento.get(el); }

    public Item tabela(Element conjunto, String chave) { return porChave.get(System.identityHashCode(conjunto) + "tabela:" + chave.toUpperCase(Locale.ROOT)); }
    public Item coluna(Element conjunto, String nome) { return porChave.get(System.identityHashCode(conjunto) + "coluna:" + nome.toUpperCase(Locale.ROOT)); }

    /** Tudo que depende do item, direta ou indiretamente, do mais perto ao mais longe. */
    public static List<Item> alcance(Item i) {
        LinkedHashSet<Item> s = new LinkedHashSet<>(i.usadoPor);
        for (List<Item> frente = new ArrayList<>(s); !frente.isEmpty(); ) {
            List<Item> prox = new ArrayList<>();
            for (Item x : frente) for (Item y : x.usadoPor) if (y != i && s.add(y)) prox.add(y);
            frente = prox;
        }
        return new ArrayList<>(s);
    }

    /** Campos, parâmetros, fórmulas e totais que nada usa (o campo pode ser tirado do SELECT sem mudar o relatório). */
    public List<Item> semUso() {
        List<Item> l = new ArrayList<>();
        for (Item i : itens) if (i.usadoPor.isEmpty() && (i.tipo == Tipo.CAMPO || i.tipo == Tipo.PARAMETRO || i.tipo == Tipo.FORMULA || i.tipo == Tipo.TOTAL)) l.add(i);
        return l;
    }

    // ------------------------------------------------------------------ remoção

    /** O que acontece ao tirar um item. */
    public static final class Plano {
        public final List<Item> alvos = new ArrayList<>();
        /** Só existem por causa do que sai: dá para tirar junto (é o recomendado). */
        public final List<Item> juntos = new ArrayList<>();
        /** Usam o que sai e outras coisas: ficam, e a pessoa precisa ajustar. */
        public final List<Item> revisar = new ArrayList<>();
        /** Títulos de coluna em cima dos textos que saem. */
        public final List<Element> titulos = new ArrayList<>();
        /** Por que não dá, ou null. */
        public String impedimento;
    }

    /** Planeja tirar uma tabela, coluna, campo, parâmetro, fórmula ou total. */
    public Plano planejar(Item alvo) {
        Plano p = new Plano();
        Set<Item> saem = new LinkedHashSet<>();
        ConsultaSql q = new ConsultaSql(consultaDe(rel, alvo.conjunto));
        saem.add(alvo);
        if (alvo.tipo == Tipo.TABELA) {
            ConsultaSql.Tabela t = (ConsultaSql.Tabela) alvo.parte;
            p.impedimento = q.impedimento(q.tabela(t.chave()));
            for (ConsultaSql.Tabela d : q.dependentes(q.tabela(t.chave()))) saem.add(tabela(alvo.conjunto, d.chave()));
        } else if (alvo.tipo == Tipo.COLUNA && q.colunas.size() == 1) p.impedimento = "É a única coluna da consulta.";
        // a coluna que alimenta o campo sai com ele, a não ser que outra coisa a use
        if (alvo.tipo == Tipo.CAMPO && q.colunas.size() > 1) for (Item u : alvo.usa) if (u.tipo == Tipo.COLUNA) saem.add(u);
        p.alvos.addAll(saem);
        for (boolean mudou = true; mudou; ) {
            mudou = false;
            for (Item s : new ArrayList<>(saem)) for (Item u : s.usadoPor) {
                if (saem.contains(u) || p.juntos.contains(u)) continue;
                if (soExistePor(u, saem)) { saem.add(u); p.juntos.add(u); mudou = true; }
            }
        }
        // colunas e condições de uma tabela que sai não têm como ficar: não são escolha
        for (Item i : new ArrayList<>(p.juntos)) if (alvo.tipo == Tipo.TABELA && i.el == null) { p.juntos.remove(i); p.alvos.add(i); }
        for (Item s : saem) for (Item u : s.usadoPor) if (!saem.contains(u) && !p.revisar.contains(u)) p.revisar.add(u);
        for (Item i : p.juntos) if (i.tipo == Tipo.ELEMENTO) { Element t = titulo(i.el); if (t != null && !p.titulos.contains(t)) p.titulos.add(t); }
        return p;
    }

    /** O item perde a razão de existir: tudo que ele mostra ou calcula vem do que está saindo. */
    private boolean soExistePor(Item i, Set<Item> saem) {
        switch (i.tipo) {
            case COLUNA: case CONDICAO: case TABELA: return i.usa.stream().anyMatch(u -> saem.contains(u) && u.tipo == Tipo.TABELA) || i.el != null;
            case CAMPO: return true;
            case FORMULA: case TOTAL: return i.usa.stream().filter(u -> u.tipo != Tipo.GRUPO).allMatch(saem::contains);
            case ELEMENTO:
                // só textos simples: uma imagem, um gráfico ou uma tabela pedem uma decisão de quem edita
                if (i.el == null || !i.el.getTagName().equals("textField") || !dentroDeFaixa(i.el)) return false;
                String t = FormulaSimples.soJava(conteudo(i.el)).trim();
                Matcher m = Formulas.REF.matcher(t);
                if (!m.find()) return false;
                do {
                    Item u = achar(i.conjunto, m.group(1).equals("F") ? "field" : m.group(1).equals("P") ? "parameter" : "variable", m.group(2));
                    if (u == null || !saem.contains(u)) return false;
                } while (m.find());
                return true;
            default: return false;   // grupo, filtro e seção mudam o relatório inteiro: a pessoa decide
        }
    }

    private static boolean dentroDeFaixa(Element el) {
        for (org.w3c.dom.Node n = el.getParentNode(); n instanceof Element e; n = n.getParentNode()) {
            if (e.getTagName().equals("band")) return true;
            if (!e.getTagName().equals("frame")) return false;   // célula de tabela ou de tabela cruzada: tirar o texto deixaria a coluna vazia
        }
        return false;
    }

    /** O título fixo da coluna: no cabeçalho, alinhado com o texto do detalhe. */
    private Element titulo(Element tf) {
        if (!secaoDe(tf).equals("detail")) return null;
        Element re = reportElement(tf), cab = rel.bandaDaSecao("columnHeader");
        if (cab == null || !((Element) tf.getParentNode()).getTagName().equals("band")) return null;
        for (Element e : elementos(cab)) {
            Element r = reportElement(e);
            if (e.getTagName().equals("staticText") && Math.abs(num(r, "x", 0) - num(re, "x", 0)) <= 3 && Math.abs(num(r, "width", 0) - num(re, "width", 0)) <= 6) return e;
        }
        return null;
    }

    /**
     * Tira do relatório, num só Ctrl+Z, os alvos do plano e o que foi escolhido para sair junto.
     * Os itens que ficam e usavam o que saiu passam a aparecer com erro na conferência, até serem ajustados.
     */
    public void remover(Plano p, Collection<Item> junto, Collection<Element> titulos) throws ConsultaSql.NaoDa {
        if (p.impedimento != null) throw new ConsultaSql.NaoDa(p.impedimento);
        List<Item> saem = new ArrayList<>(p.alvos);
        saem.addAll(junto);
        // primeiro o SQL, que pode recusar: assim nada fica pela metade
        Element c = p.alvos.get(0).conjunto;
        String sql = consultaDe(rel, c), novo = sql;
        for (Item i : saem) if (i.tipo == Tipo.TABELA) {
            ConsultaSql q = new ConsultaSql(novo);
            ConsultaSql.Tabela t = q.tabela(((ConsultaSql.Tabela) i.parte).chave());
            if (t != null) novo = q.removerTabela(t);
        }
        for (Item i : saem) if (i.tipo == Tipo.COLUNA) {
            ConsultaSql q = new ConsultaSql(novo);
            ConsultaSql.Coluna k = q.coluna(((ConsultaSql.Coluna) i.parte).nome());
            if (k != null) novo = q.removerColuna(k);
        }
        String sqlNovo = novo;
        rel.emUmPasso(() -> {
            if (!sqlNovo.equals(sql)) definirConsulta(rel, c, sqlNovo);
            List<Element> els = new ArrayList<>(titulos);
            for (Item i : saem) if (i.el != null) els.add(i.el);
            for (Element e : els) if (e.getParentNode() != null) e.getParentNode().removeChild(e);
            rel.alterado();
            return null;
        });
    }

    static void definirConsulta(Relatorio rel, Element c, String sql) {
        if (c == rel.raiz()) { rel.definirConsulta(sql); return; }
        Element q = filho(c, "queryString");
        rel.definirConsultaDe(c, sql, q == null || q.getAttribute("language").isEmpty() ? "SQL" : q.getAttribute("language"));
    }
}
