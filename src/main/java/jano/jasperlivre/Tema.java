package jano.jasperlivre;

import java.awt.*;
import java.util.Map;
import java.util.prefs.Preferences;
import javax.swing.*;

/**
 * Tema da interface (claro ou escuro) e cores das áreas desenhadas pelo próprio JasperLivre.
 * Usa o FlatLaf quando ele está no classpath (os instaladores o trazem). Sem ele, cai no
 * visual nativo do Windows ou no Nimbus, só no tema claro. O FlatLaf é carregado por reflexão:
 * o editor continua compilando sem nenhuma dependência.
 */
public final class Tema {

    private static final Preferences PREFS = Preferences.userNodeForPackage(Tema.class);
    private static final String CLARO = "com.formdev.flatlaf.FlatLightLaf", ESCURO = "com.formdev.flatlaf.FlatDarkLaf";

    private Tema() {}

    /** O FlatLaf está disponível? (sem ele, só o tema claro) */
    public static boolean temFlatLaf() {
        try { Class.forName(CLARO); return true; } catch (ClassNotFoundException e) { return false; }
    }

    public static String atual() { return PREFS.get("tema", "claro"); }

    /** Aplica o tema salvo (chamado ao iniciar o programa). */
    public static void aplicarSalvo() { aplicar(atual(), false); }

    /** Aplica "claro" ou "escuro" e redesenha todas as janelas abertas. */
    public static void aplicar(String tema, boolean atualizarJanelas) {
        PREFS.put("tema", tema);
        try {
            if (temFlatLaf()) {
                Class.forName("com.formdev.flatlaf.FlatLaf").getMethod("setGlobalExtraDefaults", Map.class)
                    .invoke(null, Map.of("@accentColor", "#2F6FB2"));
                UIManager.setLookAndFeel(tema.equals("escuro") ? ESCURO : CLARO);
                UIManager.put("Component.arc", 8);
                UIManager.put("Button.arc", 8);
                UIManager.put("TextComponent.arc", 6);
                UIManager.put("ScrollBar.showButtons", false);
                UIManager.put("ScrollBar.width", 12);
                UIManager.put("ScrollBar.thumbArc", 999);
                UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
                UIManager.put("TabbedPane.showTabSeparators", true);
                UIManager.put("SplitPaneDivider.style", "plain");
                UIManager.put("Tree.rowHeight", 22);
            } else if (System.getProperty("os.name").toLowerCase().contains("win")) {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } else {
                UIManager.put("nimbusBase", new Color(0x4A5D73));
                UIManager.put("nimbusBlueGrey", new Color(0xB8C2CC));
                UIManager.put("control", new Color(0xF3F5F7));
                UIManager.put("nimbusSelectionBackground", new Color(0x2F6FB2));
                for (UIManager.LookAndFeelInfo i : UIManager.getInstalledLookAndFeels())
                    if (i.getName().equals("Nimbus")) UIManager.setLookAndFeel(i.getClassName());
            }
        } catch (Exception ignorado) { }
        // botões das caixas de diálogo em português, qualquer que seja o idioma do sistema
        for (String[] t : new String[][]{{"OptionPane.okButtonText", "OK"}, {"OptionPane.cancelButtonText", "Cancelar"},
                {"OptionPane.yesButtonText", "Sim"}, {"OptionPane.noButtonText", "Não"},
                {"ColorChooser.okText", "OK"}, {"ColorChooser.cancelText", "Cancelar"}, {"ColorChooser.resetText", "Desfazer"},
                {"FileChooser.openButtonText", "Abrir"}, {"FileChooser.saveButtonText", "Salvar"}, {"FileChooser.cancelButtonText", "Cancelar"}})
            UIManager.put(t[0], t[1]);
        ToolTipManager.sharedInstance().setInitialDelay(400);
        ToolTipManager.sharedInstance().setDismissDelay(12000);
        if (atualizarJanelas) for (Window w : Window.getWindows()) { SwingUtilities.updateComponentTreeUI(w); w.repaint(); }
    }

    /** O tema em uso é escuro? (decidido pela cor de fundo dos painéis, vale para qualquer visual) */
    public static boolean escuro() {
        Color c = UIManager.getColor("Panel.background");
        return c != null && (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) < 128;
    }

    private static Color c(int claro, int escuro) { return new Color(escuro() ? escuro : claro); }

    public static Color fundoDaFolha() { return c(0xE4E7EB, 0x1E1F22); }
    public static Color regua() { return c(0xF5F6F8, 0x2B2D30); }
    public static Color reguaUtil() { return c(0xFFFFFF, 0x393B40); }
    public static Color reguaTexto() { return c(0x8792A0, 0x9DA3AB); }
    public static Color linha() { return c(0xDDE2E7, 0x43454A); }
    public static Color textoSecundario() { return c(0x5F6B78, 0xA4ABB4); }
    public static Color icone() { return c(0x4A5563, 0xC9CED6); }
    public static Color numerosDeLinha() { return c(0x9AA5B1, 0x6F737A); }

    /** Cor em hexadecimal, para usar dentro de HTML. */
    public static String hex(Color c) { return String.format("#%06X", c.getRGB() & 0xFFFFFF); }
}
