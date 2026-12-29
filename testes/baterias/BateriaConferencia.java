package jano.jasperlivre;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * A conferência do editor contra a compilação de verdade, relatório por relatório: ela não pode
 * apontar erro no que o JasperReports compila, nem deixar passar o que ele recusa. Uso:
 * BateriaConferencia pasta-do-jasperreports pasta-de-relatorios...
 */
public class BateriaConferencia {
    /**
     * Exemplos que usam extensões vendidas ou distribuídas à parte: faltam os arquivos delas, e não
     * é defeito do relatório.
     */
    static final String EXTENSAO =
            "(?s).*(Unknown entity http|mondrian\\.).*";

    /** Expressões com o campo vazio ou estranho: a conferência diz que a impressão para só quando ela para mesmo. */
    static final String[] ARMADILHAS = {
        "$F{N}.toString()", "$F{N}.negate()", "$F{T}.trim()", "$F{I} * 2", "$F{I} > 1 ? \"a\" : \"b\"",
        "new java.text.SimpleDateFormat(\"dd/MM\").format($F{D})", "new java.math.BigDecimal(\"2\").add($F{N})",
        "new java.text.DecimalFormat(\"0.00\").format($F{N})", "java.text.NumberFormat.getInstance().format($F{N})",
        "Integer.parseInt($F{X})", "Long.valueOf($F{X})", "new java.math.BigDecimal($F{X})", "$F{X}.substring(0, 5)",
        "$F{N} == null ? \"\" : new java.text.DecimalFormat(\"0.00\").format($F{N})",
        "$F{X}.length() >= 5 ? $F{X}.substring(0, 5) : $F{X}",
        "$F{X} != null && $F{X}.matches(\"-?\\\\d+\") ? Integer.valueOf($F{X}) : null",
    };

    static int armadilhas(List<Path> cp) throws Exception {
        int ruins = 0;
        for (String e : ARMADILHAS) {
            String x = "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" name=\"a\" pageWidth=\"500\" pageHeight=\"500\" columnWidth=\"460\""
                + " leftMargin=\"20\" rightMargin=\"20\" topMargin=\"20\" bottomMargin=\"20\">"
                + "<field name=\"N\" class=\"java.math.BigDecimal\"/><field name=\"D\" class=\"java.util.Date\"/><field name=\"I\" class=\"java.lang.Integer\"/>"
                + "<field name=\"T\" class=\"java.lang.String\"/><field name=\"X\" class=\"java.lang.String\"/><detail><band height=\"20\"><textField>"
                + "<reportElement x=\"0\" y=\"0\" width=\"200\" height=\"20\"/><textFieldExpression><![CDATA[" + e + "]]></textFieldExpression></textField></band></detail></jasperReport>";
            var r = net.sf.jasperreports.engine.JasperCompileManager.compileReport(new java.io.ByteArrayInputStream(x.getBytes("UTF-8")));
            boolean para = false;
            try {
                net.sf.jasperreports.engine.JasperFillManager.fillReport(r, new HashMap<>(), new net.sf.jasperreports.engine.data.JRMapCollectionDataSource(List.of(Map.of("X", "abc"))));
            } catch (net.sf.jasperreports.engine.JRException | RuntimeException estourou) { para = true; }
            boolean avisa = Conferencia.conferir(new Relatorio(x), cp).problemas.stream().anyMatch(p -> p.mensagem.contains("a impressão para"));
            if (para != avisa) { ruins++; System.out.println("ARMADILHA " + e + ": a impressão " + (para ? "para" : "segue") + ", a conferência " + (avisa ? "avisa" : "não avisa")); }
        }
        return ruins;
    }

    public static void main(String[] a) throws Exception {
        List<Path> cp;
        try (var s = Files.list(Path.of(a[0]))) {
            cp = s.filter(p -> p.toString().endsWith(".jar")).collect(Collectors.toList());
        }
        List<Path> fs;
        fs = new ArrayList<>();
        for (int i = 1; i < a.length; i++)
            try (var s = Files.walk(Path.of(a[i]))) {
                s.filter(
                                p ->
                                        p.toString().endsWith(".jrxml")
                                                && !p.toString().contains("com-erros"))
                        .sorted()
                        .forEach(fs::add);
            }
        int ok = 0, falso = 0, perd = 0;
        int fora = 0;
        for (Path f : fs) {
            String r = null;
            try {
                String x = Relatorio.lerArquivo(f);
                if (new Relatorio(x).formato7()) continue; // esta versão não lê o formato 7
                net.sf.jasperreports.engine.JasperCompileManager.compileReport(
                        new java.io.ByteArrayInputStream(x.getBytes("UTF-8")));
            } catch (Throwable t) {
                r = String.valueOf(t.getMessage());
            }
            Conferencia.Resultado q;
            try {
                Relatorio rel = new Relatorio(Relatorio.lerArquivo(f));
                rel.definirPasta(f.toAbsolutePath().getParent());
                q = Conferencia.conferir(rel, cp);
            } catch (Throwable t) {
                System.out.println("EXCECAO " + f + " " + t);
                t.printStackTrace(System.out);
                continue;
            }
            if (r == null && q.erros() > 0) {
                falso++;
                System.out.println("FALSO " + f.getFileName());
                q.problemas.stream()
                        .filter(p -> p.nivel == Conferencia.Nivel.ERRO)
                        .limit(4)
                        .forEach(
                                p ->
                                        System.out.println(
                                                "    "
                                                        + p.onde
                                                        + ": "
                                                        + p.mensagem.replace("\n", " | ")));
            } else if (r != null && r.matches(EXTENSAO)) fora++;
            else if (r != null && q.erros() == 0) {
                perd++;
                System.out.println(
                        "PERDIDO "
                                + f.getFileName()
                                + ": "
                                + r.replace("\n", " ").substring(0, Math.min(260, r.length())));
            } else ok++;
        }
        System.out.println(
                "arquivos "
                        + fs.size()
                        + " ok "
                        + ok
                        + " falsos "
                        + falso
                        + " perdidos "
                        + perd
                        + " com extensões à parte "
                        + fora);
        System.exit(armadilhas(cp) + falso + perd > 0 || ok == 0 ? 1 : 0);
    }
}
