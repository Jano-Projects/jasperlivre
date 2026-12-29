package jano.jasperlivre;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * As fórmulas do relatório, separadas pelo que cada uma faz (como no Crystal Reports): o filtro escolhe as linhas,
 * as fórmulas calculam valores para mostrar, os totais acumulam, os grupos dividem e "imprimir quando" esconde.
 * Por baixo, cada uma é um pedaço normal do .jrxml: qualquer editor abre.
 */
public final class Formulas {

    public enum Tipo {
        FILTRO("Filtro do relatório", "Descarta linhas DEPOIS que o banco já as enviou. As descartadas não aparecem nem contam nos totais."),
        VALOR("Fórmulas", "Calculam um valor em cada linha que veio do banco. Não mudam quais linhas vêm."),
        TOTAL("Totais e contagens", "Somam, contam ou tiram a média das linhas, no relatório todo ou por grupo."),
        GRUPO("Grupos", "O relatório abre um grupo novo toda vez que o resultado muda."),
        QUANDO("Imprimir quando", "Decidem se um elemento ou uma seção aparece."),
        CAMPO("Escritas nos campos", "Cálculos digitados direto num campo da folha."),
        OUTRA("Outras", "Valores padrão de parâmetros, imagens, gráficos, sub-relatórios…");
        public final String titulo, explicacao;
        Tipo(String t, String e) { titulo = t; explicacao = e; }
    }

    /** Uma fórmula: o que ela é, como se chama, onde está e o texto. */
    public record Formula(Tipo tipo, String nome, Element dono, Element no, Element conjunto, String texto, String esperado) { }

    private Formulas() { }

    static final Pattern REF = Pattern.compile("\\$([FPV])!?\\{([^}]*)\\}");

    /** Variável sem cálculo acumulado: é o que o Crystal chama de fórmula. */
    static boolean ehFormula(Element v) {
        return v.getTagName().equals("variable") && v.getAttribute("calculation").matches("|Nothing") && !expressao(v, "variableExpression").isBlank()
            && expressao(v, "initialValueExpression").isBlank() && v.getAttribute("incrementerFactoryClass").isEmpty();
    }

    public static List<Formula> todas(Relatorio rel) {
        List<Formula> l = new ArrayList<>();
        for (RelatorioDados.Expressao e : rel.expressoes()) {
            String tag = e.no.getTagName().substring(e.no.getTagName().indexOf(':') + 1);
            Element pai = (Element) e.no.getParentNode();
            Tipo t; String nome = e.onde;
            switch (tag) {
                case "filterExpression":
                    t = Tipo.FILTRO;
                    nome = pai == rel.raiz() ? "Filtro do relatório" : "Filtro do conjunto " + pai.getAttribute("name");
                    break;
                case "variableExpression": t = ehFormula(pai) ? Tipo.VALOR : Tipo.TOTAL; nome = pai.getAttribute("name"); break;
                case "groupExpression": t = Tipo.GRUPO; nome = pai.getAttribute("name"); break;
                case "printWhenExpression": t = Tipo.QUANDO; nome = nome.replace(" · imprimir quando", ""); break;
                case "textFieldExpression":
                    if (FormulaSimples.soJava(e.texto).matches("\\$[FPV]\\{[^}]*\\}")) continue;   // só mostra um campo: não é um cálculo
                    t = Tipo.CAMPO; break;
                default: t = Tipo.OUTRA;
            }
            if (e.dataset != rel.raiz() && e.dataset.getTagName().equals("subDataset") && !nome.contains("conjunto ")) nome += " (conjunto " + e.dataset.getAttribute("name") + ")";
            l.add(new Formula(t, nome, e.dono, e.no, e.dataset, e.texto, e.tipoEsperado));
        }
        l.sort(Comparator.comparing(Formula::tipo));
        return l;
    }

    /** Nome livre para uma fórmula nova. */
    static String nomeLivre(Element conjunto, String base) {
        String n = base;
        for (int i = 2; existe(conjunto, "variable", n); i++) n = base + "_" + i;
        return n;
    }

    // ------------------------------------------------------------------ gravar

    /** Troca o texto de uma expressão, no lugar onde ela está. */
    public static void gravar(Relatorio rel, Element no, String texto) {
        if (no.getTextContent().trim().equals(texto.trim())) return;
        rel.antesDeAlterar(null);
        escrever(rel, no, texto);
        if (no.getParentNode() instanceof Element v && v.getTagName().equals("variable")) ordenar((Element) v.getParentNode());
        rel.alterado();
    }

    private static void escrever(Relatorio rel, Element no, String texto) {
        while (no.getFirstChild() != null) no.removeChild(no.getFirstChild());
        no.appendChild(rel.doc.createCDATASection(texto.trim()));
    }

    /**
     * Cria ou altera uma fórmula de valor. Ela é gravada com resetType="None": sem isso o JasperReports a deixa
     * vazia no título e no cabeçalho da primeira página.
     */
    public static Element salvarValor(Relatorio rel, Element conjunto, Element v, String nome, String classe, String texto) {
        return rel.emUmPasso(() -> {
            Element r = rel.salvarVariavel(conjunto, v, nome, classe, "Nothing", "None", null, texto.trim(), "");
            ordenar(conjunto);
            rel.alterado();
            return r;
        });
    }

    /** Cria ou altera um total. grupo: o nome do grupo em que ele recomeça, ou null (relatório todo). */
    public static Element salvarTotal(Relatorio rel, Element conjunto, Element v, String nome, String classe, String calculo, String grupo, String texto) {
        return salvarTotal(rel, conjunto, v, nome, classe, calculo, grupo == null ? "Report" : "Group", grupo, texto);
    }

    /** reinicio: Report, Page, Column, Group ou None. */
    static Element salvarTotal(Relatorio rel, Element conjunto, Element v, String nome, String classe, String calculo, String reinicio, String grupo, String texto) {
        return rel.emUmPasso(() -> {
            Element r = rel.salvarVariavel(conjunto, v, nome, classe, calculo, reinicio, grupo, texto.trim(),
                v == null ? "" : expressao(v, "initialValueExpression"));
            ordenar(conjunto);
            rel.alterado();
            return r;
        });
    }

    /** O filtro do relatório (ou de um conjunto de dados); vazio remove. */
    public static void definirFiltro(Relatorio rel, Element conjunto, String texto) {
        if (texto.trim().equals(expressao(conjunto, "filterExpression").trim())) return;
        rel.antesDeAlterar(null);
        rel.textoFilho(conjunto, "filterExpression", texto.trim(), conjunto == rel.raiz() ? RelatorioBase.ORDEM_RAIZ : RelatorioBase.ORDEM_CONJUNTO);
        rel.alterado();
    }

    // ------------------------------------------------------------------ ordem de cálculo

    private static Set<String> variaveisUsadas(Element v) {
        Set<String> s = new LinkedHashSet<>();
        for (String t : new String[]{"variableExpression", "initialValueExpression"}) {
            Matcher m = REF.matcher(expressao(v, t));
            while (m.find()) if (m.group(1).equals("V")) s.add(m.group(2));
        }
        return s;
    }

    /**
     * O JasperReports calcula as variáveis na ordem em que estão no arquivo: uma que usa outra declarada depois pega
     * o valor da linha anterior, sem erro nenhum. Põe cada uma depois das que ela usa, mexendo só no necessário.
     */
    static boolean ordenar(Element conjunto) {
        List<Element> atual = filhos(conjunto, "variable"), certa = new ArrayList<>();
        Map<String, Element> porNome = new HashMap<>();
        for (Element v : atual) porNome.put(v.getAttribute("name"), v);
        Set<Element> visitadas = new HashSet<>();
        for (Element v : atual) visitar(v, porNome, visitadas, certa);
        if (certa.equals(atual)) return false;
        org.w3c.dom.Node depois = atual.get(atual.size() - 1).getNextSibling();
        for (Element v : certa) { conjunto.removeChild(v); conjunto.insertBefore(v, depois); }
        return true;
    }

    private static void visitar(Element v, Map<String, Element> porNome, Set<Element> visitadas, List<Element> certa) {
        if (!visitadas.add(v)) return;
        for (String n : variaveisUsadas(v)) if (porNome.containsKey(n)) visitar(porNome.get(n), porNome, visitadas, certa);
        certa.add(v);
    }

    /** O caminho de uma fórmula que acaba usando a si mesma ("A → B → A"), ou null. texto: a expressão ainda não gravada de nome. */
    public static String circular(Element conjunto, String nome, String texto) {
        Map<String, Set<String>> usa = new HashMap<>();
        for (Element v : filhos(conjunto, "variable")) usa.put(v.getAttribute("name"), variaveisUsadas(v));
        Set<String> s = new LinkedHashSet<>();
        Matcher m = REF.matcher(texto);
        while (m.find()) if (m.group(1).equals("V")) s.add(m.group(2));
        usa.put(nome, s);
        Deque<String> caminho = new ArrayDeque<>();
        return volta(nome, nome, usa, caminho, new HashSet<>()) ? nome + " → " + String.join(" → ", caminho) : null;
    }

    private static boolean volta(String de, String alvo, Map<String, Set<String>> usa, Deque<String> caminho, Set<String> vistos) {
        for (String n : usa.getOrDefault(de, Set.of())) {
            caminho.addLast(n);
            if (n.equals(alvo) || vistos.add(n) && volta(n, alvo, usa, caminho, vistos)) return true;
            caminho.removeLast();
        }
        return false;
    }

    // ------------------------------------------------------------------ armadilhas que compilam e saem erradas

    /** Regras para a conferência (F8): ordem das variáveis, total no filtro e fórmula vazia no título. */
    static void regras(Relatorio rel, Conferencia.Resultado r) {
        List<Element> conjuntos = new ArrayList<>(List.of(rel.raiz()));
        conjuntos.addAll(rel.conjuntos());
        for (Element c : conjuntos) {
            Map<String, Element> vars = new LinkedHashMap<>();
            for (Element v : filhos(c, "variable")) vars.put(v.getAttribute("name"), v);
            Set<String> calculadas = new HashSet<>();
            for (Element v : vars.values()) {
                String nome = v.getAttribute("name");
                calculadas.add(nome);
                String volta = circular(c, nome, expressao(v, "variableExpression"));
                if (volta != null && !volta.equals(nome + " → " + nome)) {   // somar a si mesma é um acumulador escrito à mão: vale
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, "Fórmula " + nome, "Usa a si mesma por outro caminho: " + volta
                        + ". O valor vem atrasado, da linha anterior.", v));
                    continue;
                }
                for (String u : variaveisUsadas(v)) if (vars.containsKey(u) && !calculadas.contains(u))
                    r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, "Fórmula " + nome, "Usa $V{" + u + "}, que é calculada depois dela: "
                        + "sai o valor da linha anterior. Abra e salve a fórmula em Dados › Fórmulas (F7) para acertar a ordem.", v));
            }
            Element f = filho(c, "filterExpression");
            if (f == null) continue;
            Matcher m = REF.matcher(f.getTextContent());
            Set<String> ja = new HashSet<>();
            while (m.find()) if (m.group(1).equals("V") && ja.add(m.group(2)) && !(vars.containsKey(m.group(2)) && ehFormula(vars.get(m.group(2)))))
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, "Filtro do relatório", "Usa $V{" + m.group(2)
                    + "}, um total ou contador: ele só existe depois que as linhas foram escolhidas, e o filtro pode tirar todas.", c == rel.raiz() ? f : c));
        }
        for (Element v : rel.variaveis()) {
            if (!ehFormula(v) || v.getAttribute("resetType").equals("None")) continue;
            String marca = "$V{" + v.getAttribute("name") + "}";
            for (RelatorioDados.Expressao e : rel.expressoes()) {
                if (!e.texto.contains(marca) || !e.no.getTagName().equals("textFieldExpression") || !secaoDe(e.dono).matches("title|pageHeader|columnHeader")) continue;
                if (!e.dono.getAttribute("evaluationTime").matches("|Now")) continue;
                r.problemas.add(new Conferencia.Problema(Conferencia.Nivel.AVISO, e.onde, "A fórmula " + v.getAttribute("name")
                    + " sai vazia no começo do relatório: a primeira linha ainda não foi calculada. Abra e salve a fórmula em Dados › Fórmulas (F7) para corrigir.", v));
                break;
            }
        }
    }
}
