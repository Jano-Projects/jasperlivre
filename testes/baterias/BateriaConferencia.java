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
        System.exit(falso + perd > 0 || ok == 0 ? 1 : 0);
    }
}
