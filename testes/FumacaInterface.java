import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Teste de fumaça da interface: abre o JasperLivre com um relatório, desenha o designer,
 * seleciona um elemento, liga a prévia, abre a aba XML e a ajuda. Qualquer exceção reprova.
 * Precisa de tela (no CI, roda com xvfb-run).
 */
public class FumacaInterface {

    private static final List<Throwable> erros = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        vigia(90);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { synchronized (erros) { erros.add(e); } });
        System.setProperty("java.util.prefs.userRoot", Path.of("build/testes/prefs").toAbsolutePath().toString());
        jano.jasperlivre.App.main(new String[]{"testes/relatorios/pedidos.jrxml"});

        JFrame janela = esperarJanela();
        passo("título mostra o arquivo", () -> janela.getTitle().contains("pedidos.jrxml"));

        Object designer = campo(janela, "designer");
        jano.jasperlivre.Relatorio rel = (jano.jasperlivre.Relatorio) campo(janela, "rel");
        passo("relatório carregado no designer", () -> rel != null && rel.faixas().size() == 7);
        passo("desenhar o designer", () -> desenhar((JComponent) designer));
        passo("selecionar um elemento", () -> {
            ((jano.jasperlivre.Designer) designer).selecionar(
                jano.jasperlivre.Relatorio.elementos(rel.bandaDaSecao("detail")).get(0));
            return desenhar((JComponent) designer);
        });
        passo("prévia da página", () -> { chamar(janela, "alternarPrevia", true); return desenhar((JComponent) designer); });
        passo("voltar ao designer", () -> { chamar(janela, "alternarPrevia", false); return true; });
        passo("aba XML", () -> { ((JTabbedPane) campo(janela, "abas")).setSelectedIndex(1); return true; });
        passo("voltar para o designer", () -> { ((JTabbedPane) campo(janela, "abas")).setSelectedIndex(0); return true; });
        passo("ajuda", () -> { jano.jasperlivre.Ajuda.mostrar(janela, "atalhos"); return true; });
        passo("abrir relatório com sub-relatório", () -> {
            Method m = janela.getClass().getMethod("abrir", Path.class);
            m.invoke(janela, Path.of("testes/relatorios/pedido-com-itens.jrxml").toAbsolutePath());
            return ((jano.jasperlivre.Relatorio) campo(janela, "rel")).subrelatorios().size() == 1;
        });
        passo("abrir o sub-relatório numa janela nova", () -> {
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            Method m = janela.getClass().getDeclaredMethod("abrirSubrelatorio", org.w3c.dom.Element.class);
            m.setAccessible(true);
            m.invoke(janela, r.subrelatorios().get(0));
            long janelas = java.util.Arrays.stream(Frame.getFrames())
                .filter(f -> f instanceof jano.jasperlivre.Janela && f.isShowing()).count();
            return janelas == 2;
        });

        Thread.sleep(1500);
        SwingUtilities.invokeAndWait(() -> { });
        synchronized (erros) {
            for (Throwable e : erros) { System.out.println("  ✘ exceção: " + e); e.printStackTrace(System.out); }
            System.out.println(erros.isEmpty() ? "\nInterface sem erros." : "\nA interface lançou exceções.");
            System.exit(erros.isEmpty() ? 0 : 1);
        }
    }

    /**
     * Se o teste não terminar em N segundos, mostra as janelas abertas (um diálogo modal esquecido
     * trava tudo) e onde cada thread está parada, e encerra com erro, em vez de travar o CI.
     */
    private static void vigia(int segundos) {
        Thread t = new Thread(() -> {
            try { Thread.sleep(segundos * 1000L); } catch (InterruptedException e) { return; }
            System.out.println("\n  ✘ o teste da interface passou de " + segundos + " s: provavelmente travou.");
            System.out.println("  Janelas abertas:");
            for (Window w : Window.getWindows())
                if (w.isShowing()) System.out.println("    - " + w.getClass().getSimpleName() + ": "
                    + (w instanceof Frame ? ((Frame) w).getTitle() : w instanceof Dialog ? ((Dialog) w).getTitle() : ""));
            System.out.println("  Threads:");
            Thread.getAllStackTraces().forEach((th, pilha) -> {
                if (!th.getName().startsWith("AWT") && !th.getName().equals("main") && !th.getName().startsWith("Java2D")) return;
                System.out.println("    " + th.getName() + " (" + th.getState() + ")");
                for (int i = 0; i < Math.min(pilha.length, 12); i++) System.out.println("        at " + pilha[i]);
            });
            System.out.flush();
            Runtime.getRuntime().halt(1);
        }, "vigia");
        t.setDaemon(true);
        t.start();
    }

    interface Passo { boolean executar() throws Exception; }

    private static void passo(String nome, Passo p) throws Exception {
        boolean[] ok = {false};
        SwingUtilities.invokeAndWait(() -> {
            try { ok[0] = p.executar(); } catch (Exception e) { synchronized (erros) { erros.add(e); } }
        });
        System.out.println((ok[0] ? "  ✓ " : "  ✘ ") + nome);
        if (!ok[0]) synchronized (erros) { erros.add(new AssertionError(nome)); }
    }

    private static JFrame esperarJanela() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            for (Frame f : Frame.getFrames()) if (f instanceof JFrame && f.isShowing()) { Thread.sleep(800); return (JFrame) f; }
            Thread.sleep(100);
        }
        throw new IllegalStateException("a janela não abriu");
    }

    private static boolean desenhar(JComponent c) {
        Dimension d = c.getPreferredSize();
        BufferedImage img = new BufferedImage(Math.max(1, d.width), Math.max(1, d.height), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.setSize(d);
        c.paint(g);
        g.dispose();
        return img.getRGB(d.width / 2, d.height / 2) != 0;
    }

    private static Object campo(Object o, String nome) throws Exception {
        Field f = o.getClass().getDeclaredField(nome);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void chamar(Object o, String nome, boolean valor) throws Exception {
        Method m = o.getClass().getDeclaredMethod(nome, boolean.class);
        m.setAccessible(true);
        m.invoke(o, valor);
    }
}
