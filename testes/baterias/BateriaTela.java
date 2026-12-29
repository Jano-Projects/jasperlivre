package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

import javax.swing.*;
import javax.swing.text.*;

/**
 * Clica, digita e arrasta ao acaso em tudo, em todas as janelas: nenhuma exceção, nenhum
 * travamento, e o relatório sempre legível. Uso: BateriaTela pasta semente segundos
 * relatorio.jrxml,outro.jrxml
 */
public class BateriaTela {
    static volatile boolean falha;
    static Random g;
    static Path casa;
    static Map<String, Integer> erros = new LinkedHashMap<>();
    static Map<String, String> passos = new HashMap<>();
    static Deque<String> log = new ArrayDeque<>();
    static Set<String> vistas = new TreeSet<>();
    static String[] V = {
        "",
        "abc",
        "CLIENTE",
        "{VALOR} * 2",
        "se {VALOR} > 1 então \"a\" senão \"b\"",
        "-1",
        "0",
        "99999999999",
        "10,5",
        "select * from x",
        "a\"<>&'",
        "$F{X",
        "$F{CLIENTE}",
        "ção é",
        "31/12/2026",
        "  ",
        "NOVO NOME",
        "N1",
        "\"texto\"",
        "]]>",
        "1; 2; 3",
        "#ZZZ",
        "x".repeat(300)
    };

    static void erro(Throwable t) {
        StringBuilder s = new StringBuilder(t.toString().split("\n")[0]);
        int n = 0;
        for (Throwable c = t; c != null; c = c.getCause())
            for (StackTraceElement e : c.getStackTrace())
                if (e.getClassName().startsWith("jano")
                        && !e.getClassName().endsWith("BateriaTela")
                        && n++ < 4) s.append("\n      ").append(e);
        if (n == 0)
            for (int i = 0; i < Math.min(6, t.getStackTrace().length); i++)
                s.append("\n      . ").append(t.getStackTrace()[i]);
        String c = s.toString();
        synchronized (erros) {
            if (erros.merge(c, 1, Integer::sum) == 1) passos.put(c, String.join(" > ", log));
        }
    }

    static List<Component> todos(Container c, List<Component> l) {
        for (Component x : c.getComponents())
            if (x.isShowing()) {
                l.add(x);
                if (x instanceof Container k
                        && !(x instanceof JComboBox)
                        && !(x instanceof JSpinner)) todos(k, l);
            }
        return l;
    }

    static String nome(Component c) {
        String t =
                c instanceof AbstractButton b
                        ? (b.getText() == null || b.getText().isEmpty()
                                ? "" + b.getToolTipText()
                                : b.getText())
                        : "";
        return c.getClass().getSimpleName()
                + (t.isEmpty() ? "" : "[" + t.substring(0, Math.min(40, t.length())) + "]");
    }

    static boolean proibido(String t) {
        return t != null
                && t.matches(
                        "(?is).*(sair|aprendiz|instalar|baixar|leitor|registro de erros|abrir"
                            + " no|navegador|procurar no computador).*");
    }

    static Window topo() {
        Window w = null;
        for (Window x : Window.getWindows())
            if (x.isShowing() && (x instanceof Dialog || x instanceof JFrame)) {
                if (w == null || x instanceof Dialog d && d.isModal() || !(w instanceof Dialog))
                    w = x;
            }
        return w;
    }

    static void menus(MenuElement m, List<JMenuItem> l) {
        if (m instanceof JMenuItem i && !(m instanceof JMenu)) l.add(i);
        for (MenuElement s : m.getSubElements()) menus(s, l);
    }

    static void mouse(Component c, int id, int x, int y, int b, int n) {
        int mod = b == 3 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK;
        if (g != null && g.nextInt(6) == 0) mod |= InputEvent.CTRL_DOWN_MASK;
        c.dispatchEvent(
                new MouseEvent(
                        c,
                        id,
                        System.currentTimeMillis(),
                        mod,
                        x,
                        y,
                        n,
                        b == 3 && id == MouseEvent.MOUSE_PRESSED,
                        b));
    }

    static void agir(Component c) {
        int k;
        if (c instanceof JFileChooser f) {
            if (g.nextInt(3) == 0) f.cancelSelection();
            else {
                String[] ns = {
                    "pedidos copia.jrxml",
                    "relatório é.jrxml",
                    "pedidos.jrxml",
                    "nao existe.jrxml",
                    "dados.csv",
                    "x",
                    "saida.jasper"
                };
                f.setSelectedFile(casa.resolve(ns[g.nextInt(ns.length)]).toFile());
                f.approveSelection();
            }
        } else if (c instanceof AbstractButton b) {
            if (b.isEnabled() && !proibido(b.getText()) && !proibido(b.getToolTipText()))
                b.doClick(0);
        } else if (c instanceof JComboBox<?> b) {
            if (b.isEnabled() && b.getItemCount() > 0) {
                if (b.isEditable() && g.nextBoolean()) b.setSelectedItem(V[g.nextInt(V.length)]);
                else b.setSelectedIndex(g.nextInt(b.getItemCount()));
            }
        } else if (c instanceof JSpinner s) {
            Object v = g.nextBoolean() ? s.getNextValue() : s.getPreviousValue();
            if (v != null && s.isEnabled()) s.setValue(v);
        } else if (c instanceof JTextComponent t) {
            if (t.isEditable() && t.isEnabled()) {
                t.requestFocusInWindow();
                if (g.nextInt(3) == 0) {
                    int n = t.getDocument().getLength();
                    t.setCaretPosition(g.nextInt(n + 1));
                    t.replaceSelection(V[g.nextInt(V.length)]);
                } else t.setText(V[g.nextInt(V.length)]);
                if (t instanceof JTextField f && g.nextInt(3) == 0) f.postActionEvent();
            }
        } else if (c instanceof JTabbedPane t) {
            if (t.getTabCount() > 0) {
                k = g.nextInt(t.getTabCount());
                if (t.isEnabledAt(k)) t.setSelectedIndex(k);
            }
        } else if (c instanceof JTree t) {
            if (t.getRowCount() > 0) {
                k = g.nextInt(t.getRowCount());
                t.setSelectionRow(k);
                Rectangle r = t.getRowBounds(k);
                clique(t, r.x + 3 + g.nextInt(Math.max(1, r.width)), r.y + 4);
            }
        } else if (c instanceof JTable t) {
            if (t.getRowCount() > 0 && t.getColumnCount() > 0) {
                int l = g.nextInt(t.getRowCount()), q = g.nextInt(t.getColumnCount());
                t.changeSelection(l, q, false, false);
                if (t.isCellEditable(l, q) && t.editCellAt(l, q)) {
                    Component e = t.getEditorComponent();
                    if (e instanceof JTextField f) f.setText(V[g.nextInt(V.length)]);
                    else if (e instanceof JCheckBox b) b.doClick(0);
                    if (t.getCellEditor() != null) t.getCellEditor().stopCellEditing();
                } else {
                    Rectangle r = t.getCellRect(l, q, false);
                    clique(t, r.x + 3, r.y + 3);
                }
            }
        } else if (c instanceof JList<?> t) {
            int n = t.getModel().getSize();
            if (n > 0) {
                k = g.nextInt(n);
                t.setSelectedIndex(k);
                Rectangle r = t.getCellBounds(k, k);
                if (r != null) clique(t, r.x + 4, r.y + 4);
            }
        } else if (c instanceof Designer || c.getMouseListeners().length > 0) {
            if (c.getWidth() > 4 && c.getHeight() > 4) {
                Rectangle v = c instanceof JComponent j ? j.getVisibleRect() : c.getBounds();
                if (v.width < 2 || v.height < 2) return;
                int x = v.x + g.nextInt(v.width), y = v.y + g.nextInt(v.height);
                if (g.nextInt(3) > 0) clique(c, x, y);
                else {
                    mouse(c, MouseEvent.MOUSE_PRESSED, x, y, 1, 1);
                    for (int i = 1; i < 4; i++)
                        mouse(
                                c,
                                MouseEvent.MOUSE_DRAGGED,
                                x + i * g.nextInt(30) - 15,
                                y + i * g.nextInt(30) - 15,
                                1,
                                1);
                    mouse(c, MouseEvent.MOUSE_RELEASED, x + 20, y + 20, 1, 1);
                }
                if (g.nextInt(3) == 0)
                    for (int t :
                            new int[] {
                                KeyEvent.VK_RIGHT,
                                KeyEvent.VK_UP,
                                KeyEvent.VK_DELETE,
                                KeyEvent.VK_ESCAPE
                            })
                        if (g.nextBoolean())
                            c.dispatchEvent(
                                    new KeyEvent(
                                            c,
                                            KeyEvent.KEY_PRESSED,
                                            System.currentTimeMillis(),
                                            g.nextInt(4) == 0 ? InputEvent.SHIFT_DOWN_MASK : 0,
                                            t,
                                            KeyEvent.CHAR_UNDEFINED));
            }
        }
    }

    static void clique(Component c, int x, int y) {
        int b = g.nextInt(5) == 0 ? 3 : 1, n = g.nextInt(5) == 0 ? 2 : 1;
        mouse(c, MouseEvent.MOUSE_MOVED, x, y, 1, 0);
        mouse(c, MouseEvent.MOUSE_PRESSED, x, y, b, n);
        mouse(c, MouseEvent.MOUSE_RELEASED, x, y, b, n);
        mouse(c, MouseEvent.MOUSE_CLICKED, x, y, b, n);
    }

    static boolean parado(int s) throws Exception {
        CountDownLatch l = new CountDownLatch(1);
        SwingUtilities.invokeLater(l::countDown);
        return l.await(s, TimeUnit.SECONDS);
    }

    public static void main(String[] a) throws Exception {
        casa = Path.of(a[0]).toAbsolutePath();
        g = new Random(Long.parseLong(a[1]));
        long fim = System.currentTimeMillis() + Integer.parseInt(a[2]) * 1000L;
        Files.createDirectories(casa);
        System.setProperty("java.util.prefs.userRoot", casa.resolve("prefs").toString());
        System.setProperty("jasperlivre.teste", "true");
        System.setProperty("jasperlivre.registro", casa.resolve("erros.log").toString());
        String[] base = a[3].split(",");
        List<String> arqs = new ArrayList<>();
        for (String b : base) {
            Path p = casa.resolve(Path.of(b).getFileName());
            Files.copy(Path.of(b), p, StandardCopyOption.REPLACE_EXISTING);
            arqs.add(p.toString());
        }
        Files.writeString(casa.resolve("dados.csv"), "CLIENTE;VALOR\nAna;10,5\n");
        App.main(arqs.toArray(new String[0]));
        Thread.sleep(2500);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> erro(e));
        SwingUtilities.invokeAndWait(
                () -> Thread.currentThread().setUncaughtExceptionHandler((t, e) -> erro(e)));
        Janela[] jj = {null};
        for (Window w : Window.getWindows()) if (w instanceof Janela x) jj[0] = x;
        int n = 0, emDialogo = 0;
        Window ant = null;
        while (System.currentTimeMillis() < fim) {
            n++;
            Window[] w = {null};
            SwingUtilities.invokeAndWait(() -> w[0] = topo());
            if (w[0] == null) {
                falha = true;
                System.out.println("A JANELA SUMIU depois de " + log);
                break;
            }
            emDialogo = w[0] == ant && w[0] != jj[0] ? emDialogo + 1 : 0;
            ant = w[0];
            final int ed = emDialogo;
            if (w[0] instanceof Dialog d) vistas.add("" + d.getTitle());
            SwingUtilities.invokeLater(
                    () -> {
                        try {
                            if (!w[0].isShowing()) return;
                            if (w[0] != jj[0] && ed > 25) {
                                log.add("fecha " + w[0].getClass().getSimpleName());
                                w[0].dispose();
                                return;
                            }
                            JPopupMenu pop = null;
                            for (MenuElement m :
                                    MenuSelectionManager.defaultManager().getSelectedPath())
                                if (m instanceof JPopupMenu q) pop = q;
                            Component c;
                            if (pop != null && g.nextInt(4) > 0) {
                                List<JMenuItem> l = new ArrayList<>();
                                menus(pop, l);
                                l.removeIf(i -> !i.isEnabled());
                                MenuSelectionManager.defaultManager().clearSelectedPath();
                                if (l.isEmpty()) return;
                                c = l.get(g.nextInt(l.size()));
                            } else if (w[0] == jj[0] && g.nextInt(4) == 0) {
                                if (jj[0].abas.getTabCount() > 0 && g.nextInt(3) == 0)
                                    c = jj[0].abas;
                                else {
                                    List<JMenuItem> l = new ArrayList<>();
                                    menus(jj[0].getJMenuBar(), l);
                                    c = l.get(g.nextInt(l.size()));
                                }
                            } else {
                                List<Component> l = todos(w[0], new ArrayList<>());
                                l.removeIf(
                                        x ->
                                                x.getClass().getName().contains("Scroll")
                                                        || !(x instanceof JFileChooser
                                                                || x instanceof AbstractButton
                                                                || x instanceof JComboBox
                                                                || x instanceof JSpinner
                                                                || x instanceof JTextComponent
                                                                || x instanceof JTabbedPane
                                                                || x instanceof JTree
                                                                || x instanceof JTable
                                                                || x instanceof JList
                                                                || x instanceof Designer
                                                                || x.getMouseListeners().length
                                                                        > 0));
                                for (Component x : l)
                                    if (x instanceof JFileChooser) {
                                        l = List.of(x);
                                        break;
                                    }
                                if (l.isEmpty()) return;
                                c = l.get(g.nextInt(l.size()));
                                if (g.nextInt(3) == 0)
                                    for (Component x : l) if (x instanceof Designer) c = x;
                            }
                            log.add(nome(c));
                            while (log.size() > 7) log.poll();
                            agir(c);
                        } catch (Throwable t) {
                            erro(t);
                        }
                    });
            Thread.sleep(15);
            if (!parado(25)) {
                falha = true;
                System.out.println("TRAVOU depois de " + log);
                for (var e : Thread.getAllStackTraces().entrySet())
                    if (e.getKey().getName().startsWith("AWT-EventQueue"))
                        for (StackTraceElement x : e.getValue()) System.out.println("    " + x);
                break;
            }
            if (n % 20 == 0)
                SwingUtilities.invokeAndWait(
                        () -> {
                            try {
                                if (jj[0].rel != null) {
                                    String x = jj[0].rel.xml();
                                    if (!new Relatorio(x).xml().equals(x)) {
                                        falha = true;
                                        System.out.println("RELEITURA DIFERE " + log);
                                    }
                                }
                            } catch (Throwable t) {
                                erro(t);
                            }
                        });
        }
        System.out.println("passos " + n + " janelas vistas " + vistas);
        erros.forEach(
                (k, v) ->
                        System.out.println(
                                "** " + v + " x " + k + "\n   passos: " + passos.get(k)));
        Runtime.getRuntime().halt(falha || !erros.isEmpty() || vistas.isEmpty() ? 1 : 0);
    }
}
