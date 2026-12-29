package jano.jasperlivre;

import static jano.jasperlivre.RelatorioBase.*;

import org.w3c.dom.*;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * Edições sorteadas nos relatórios de exemplo (acrescentar, excluir, renomear, colar, agrupar…).
 * Depois delas o relatório tem de compilar, a conferência tem de concordar com o JasperReports, e
 * desfazer tudo tem de voltar ao original. Uso: BateriaEdicoes pasta-do-jasperreports parte partes
 * sementes pasta-de-relatorios...
 */
public class BateriaEdicoes {
    static <T> T um(Random r, List<T> l) {
        return l.isEmpty() ? null : l.get(r.nextInt(l.size()));
    }

    static List<Element> els(Relatorio r) {
        List<Element> l = new ArrayList<>();
        NodeList n = r.doc().getElementsByTagName("reportElement");
        for (int i = 0; i < n.getLength(); i++) {
            Element q = (Element) n.item(i).getParentNode();
            if (((Element) q.getParentNode()).getTagName().endsWith("TextField")) continue;
            l.add(q.getTagName().equals("chart") ? (Element) q.getParentNode() : q);
        }
        return l;
    }

    static String[] TIPOS = {
        "staticText",
        "textField",
        "line",
        "rectangle",
        "ellipse",
        "image",
        "barcode",
        "qrcode",
        "frame",
        "list",
        "table",
        "chart",
        "crosstab",
        "subreport",
        "break"
    };

    static String passo(Relatorio r, Random g, int k) throws Exception {
        List<Faixa> fx = r.faixas();
        Element e = um(g, els(r));
        Faixa f = um(g, fx);
        int op = g.nextInt(27);
        String n = "N_" + k;
        switch (op) {
            case 0:
            case 1:
            case 2:
                {
                    if (f == null || f.banda == null) return "-";
                    String t = TIPOS[g.nextInt(4)];
                    int h = num(f.banda, "height", 0);
                    if (h < 12) return "-";
                    r.novoElemento(
                            f.banda,
                            t,
                            g.nextInt(100),
                            0,
                            60 + g.nextInt(60),
                            10,
                            t.equals("textField") ? "\"a\"" : "x");
                    return "novo " + t;
                }
            case 3:
                if (e == null) return "-";
                r.excluir(e);
                return "excluir " + e.getTagName();
            case 4:
                if (e == null) return "-";
                r.duplicar(e);
                return "duplicar " + e.getTagName();
            case 5:
                {
                    Element c = um(g, r.campos());
                    if (c == null) return "-";
                    String v = c.getAttribute("name");
                    r.renomear(c, v + "_X" + k);
                    return "renomear campo " + v;
                }
            case 6:
                {
                    Element c = um(g, r.variaveis());
                    if (c == null) return "-";
                    String v = c.getAttribute("name");
                    r.renomear(c, v + "_X" + k);
                    return "renomear variavel " + v;
                }
            case 7:
                {
                    Element c = um(g, r.parametros());
                    if (c == null) return "-";
                    String v = c.getAttribute("name");
                    r.renomear(c, v + "_X" + k);
                    return "renomear parametro " + v;
                }
            case 8:
                {
                    Element c = um(g, r.grupos());
                    if (c == null) return "-";
                    String v = c.getAttribute("name");
                    r.renomear(c, v + "_X" + k);
                    return "renomear grupo " + v;
                }
            case 9:
                {
                    Element c = um(g, r.campos());
                    r.novoGrupo(
                            "G_" + k,
                            c == null ? "\"x\"" : "$F{" + c.getAttribute("name") + "}",
                            20,
                            20);
                    return "novo grupo";
                }
            case 10:
                {
                    Element c = um(g, r.grupos());
                    if (c == null || !r.dependentesDoGrupo(c).isEmpty()) return "-";
                    r.excluirGrupo(c);
                    return "excluir grupo";
                }
            case 11:
                {
                    String s =
                            um(
                                    g,
                                    List.of(
                                            "title",
                                            "pageHeader",
                                            "columnHeader",
                                            "columnFooter",
                                            "pageFooter",
                                            "lastPageFooter",
                                            "summary",
                                            "noData",
                                            "background"));
                    if (r.temSecao(s)) return "-";
                    r.criarSecao(s, 20);
                    return "criar secao " + s;
                }
            case 12:
                {
                    String s =
                            um(
                                    g,
                                    List.of(
                                            "title",
                                            "pageHeader",
                                            "columnHeader",
                                            "columnFooter",
                                            "pageFooter",
                                            "summary"));
                    if (!r.temSecao(s)) return "-";
                    r.removerSecao(s);
                    return "remover secao " + s;
                }
            case 13:
                r.novoEstilo("E_" + k);
                if (e != null) r.aplicarEstilo(List.of(e), "E_" + k);
                return "estilo";
            case 14:
                {
                    Element s = um(g, r.estilos());
                    if (s == null) return "-";
                    r.renomearEstilo(s, s.getAttribute("name") + "_X" + k);
                    return "renomear estilo";
                }
            case 15:
                {
                    Element s = um(g, r.estilos());
                    if (s == null) return "-";
                    r.excluirEstilo(s);
                    return "excluir estilo";
                }
            case 16:
                if (e == null || !ehTexto(e)) return "-";
                r.definirFonte(e, "isBold", "true");
                r.definirAlinhamento(e, "Center");
                return "fonte";
            case 17:
                if (e == null) return "-";
                r.definirBorda(e, g.nextBoolean());
                return "borda " + e.getTagName();
            case 18:
                if (e == null) return "-";
                r.definirImprimirQuando(e, g.nextBoolean() ? "$V{REPORT_COUNT} > 1" : "");
                return "imprimir quando " + e.getTagName();
            case 19:
                {
                    r.salvarVariavel(
                            (Element) null,
                            "V_" + k,
                            "java.lang.Integer",
                            "Count",
                            "Report",
                            null,
                            "$V{REPORT_COUNT}",
                            null);
                    return "nova variavel";
                }
            case 20:
                {
                    if (e == null || f == null || f.banda == null) return "-";
                    String x = r.paraTransferencia(List.of(e));
                    r.colar(x, f.banda, 2, 0);
                    return "colar " + e.getTagName();
                }
            case 21:
                r.novoDado("parameter", "P_" + k, "java.util.Date", "d");
                return "parametro";
            case 22:
                {
                    List<Element> l = els(r);
                    if (l.size() < 3) return "-";
                    r.ordem(List.of(l.get(g.nextInt(l.size()))), g.nextBoolean());
                    return "ordem";
                }
            case 23:
                {
                    Element c = um(g, r.grupos());
                    if (c == null) return "-";
                    r.moverGrupo(c, g.nextBoolean() ? 1 : -1);
                    return "mover grupo";
                }
            case 24:
                {
                    r.trocarFonte("SansSerif", "DejaVu Sans");
                    return "trocar fonte";
                }
            case 25:
                {
                    Element c = um(g, r.grupos());
                    if (c == null) return "-";
                    r.definirSecaoGrupo(
                            c, g.nextBoolean() ? "groupHeader" : "groupFooter", g.nextBoolean());
                    return "secao do grupo";
                }
            default:
                if (e == null) return "-";
                r.definirAtributo(reportElement(e), "mode", "Opaque", null);
                return "atributo";
        }
    }

    public static void main(String[] a) throws Exception {
        List<Path> cp;
        try (var s = Files.list(Path.of(a[0]))) {
            cp = s.filter(p -> p.toString().endsWith(".jar")).collect(Collectors.toList());
        }
        int parte = Integer.parseInt(a[1]), partes = Integer.parseInt(a[2]);
        int sementes = Integer.parseInt(a[3]);
        List<Path> fs = new ArrayList<>();
        for (int i = 4; i < a.length; i++)
            try (var s = Files.walk(Path.of(a[i]))) {
                s.filter(
                                p ->
                                        p.toString().endsWith(".jrxml")
                                                && !p.toString().contains("com-erros"))
                        .sorted()
                        .forEach(fs::add);
            }
        int rod = 0, ops = 0, comp = 0;
        Map<String, Integer> vistos = new TreeMap<>();
        for (int fi = parte; fi < fs.size(); fi += partes) {
            Path f = fs.get(fi);
            String x0;
            try {
                x0 = Relatorio.lerArquivo(f);
                Relatorio r0 = new Relatorio(x0);
                if (r0.soXml() != null) continue;
                if (!r0.formato7())
                    net.sf.jasperreports.engine.JasperCompileManager.compileReport(
                            new java.io.ByteArrayInputStream(x0.getBytes("UTF-8")));
            } catch (Throwable t) {
                continue;
            }
            for (int s = 0; s < sementes; s++) {
                Random g = new Random(fi * 1000L + s);
                rod++;
                Relatorio r = new Relatorio(x0);
                String ini = r.xml();
                StringBuilder log = new StringBuilder();
                String erro = null;
                for (int k = 0; k < 12 && erro == null; k++)
                    try {
                        String o = passo(r, g, k);
                        if (!o.equals("-")) {
                            log.append(o).append("; ");
                            ops++;
                        }
                    } catch (Throwable t) {
                        erro =
                                "EXCECAO "
                                        + t
                                        + " @ "
                                        + Arrays.stream(t.getStackTrace())
                                                .filter(q -> q.getClassName().startsWith("jano"))
                                                .limit(3)
                                                .map(Object::toString)
                                                .collect(Collectors.joining(" < "));
                    }
                if (erro == null)
                    try {
                        String fim = r.xml();
                        if (!new Relatorio(fim).xml().equals(fim)) erro = "RELEITURA difere";
                        String t = r.texto();
                        if (erro == null && !r.formato7()) {
                            Conferencia.Resultado q = Conferencia.conferir(new Relatorio(fim), cp);
                            String jr = null;
                            try {
                                net.sf.jasperreports.engine.JasperCompileManager.compileReport(
                                        new java.io.ByteArrayInputStream(t.getBytes("UTF-8")));
                                comp++;
                            } catch (Throwable e) {
                                jr = String.valueOf(e.getMessage()).replace("\n", " ");
                            }
                            if (jr != null && q.erros() == 0)
                                erro =
                                        "JR RECUSA E A CONFERENCIA NAO VIU: "
                                                + jr.substring(0, Math.min(300, jr.length()));
                            if (jr == null && q.erros() > 0)
                                erro =
                                        "FALSO ERRO: "
                                                + q.problemas.stream()
                                                        .filter(
                                                                p ->
                                                                        p.nivel
                                                                                == Conferencia.Nivel
                                                                                        .ERRO)
                                                        .findFirst()
                                                        .get();
                        }
                        if (erro == null) {
                            int n = 0;
                            while (r.podeDesfazer() && n++ < 300) r.desfazer();
                            if (!r.xml().equals(ini)) erro = "DESFAZER nao volta";
                            else {
                                n = 0;
                                while (r.podeRefazer() && n++ < 300) r.refazer();
                                if (!r.xml().equals(fim)) erro = "REFAZER nao volta";
                            }
                        }
                    } catch (Throwable t) {
                        erro =
                                "EXCECAO2 "
                                        + t
                                        + " @ "
                                        + Arrays.stream(t.getStackTrace())
                                                .filter(q -> q.getClassName().startsWith("jano"))
                                                .limit(3)
                                                .map(Object::toString)
                                                .collect(Collectors.joining(" < "));
                    }
                if (erro != null && vistos.size() < 20)
                    try {
                        Files.writeString(
                                Files.createDirectories(Path.of("build/testes/falhas"))
                                        .resolve(f.getFileName() + "-s" + s + ".xml"),
                                r.xml());
                    } catch (Exception x) {
                    }
                if (erro != null) {
                    String ch = erro.replaceAll("[0-9]+", "#");
                    ch = ch.substring(0, Math.min(110, ch.length()));
                    if (vistos.merge(ch, 1, Integer::sum) <= 1)
                        System.out.println(
                                "** "
                                        + f.getFileName()
                                        + " s"
                                        + s
                                        + ": "
                                        + erro
                                        + "\n      passos: "
                                        + log);
                }
            }
        }
        System.out.println("rodadas " + rod + " operacoes " + ops + " compilados " + comp);
        vistos.forEach((k, v) -> System.out.println(v + " x " + k));
        System.exit(vistos.isEmpty() && rod > 0 ? 0 : 1);
    }
}
