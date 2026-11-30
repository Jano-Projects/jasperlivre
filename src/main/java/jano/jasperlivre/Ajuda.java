package jano.jasperlivre;

import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import javax.swing.*;
import javax.swing.event.HyperlinkEvent;

/** Janela de ajuda: um guia em HTML com índice clicável (recurso ajuda.html). */
public final class Ajuda {

    private static JFrame janela;
    private static JEditorPane texto;

    private Ajuda() {}

    public static void mostrar(Component dono, String ancora) {
        if (janela == null) criar();
        janela.setLocationRelativeTo(dono);
        janela.setVisible(true);
        janela.toFront();
        if (ancora != null) SwingUtilities.invokeLater(() -> texto.scrollToReference(ancora));
    }

    private static void criar() {
        janela = new JFrame("Ajuda — JasperLivre");
        janela.setIconImage(App.iconeJanela());
        texto = new JEditorPane();
        texto.setEditable(false);
        texto.setContentType("text/html");
        texto.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        texto.setText(carregar());
        texto.setCaretPosition(0);
        texto.addHyperlinkListener(e -> {
            if (e.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
            String d = e.getDescription();
            if (d != null && d.startsWith("#")) texto.scrollToReference(d.substring(1));
            else if (e.getURL() != null && Desktop.isDesktopSupported()) {
                try { Desktop.getDesktop().browse(e.getURL().toURI()); } catch (Exception ignored) { }
            }
        });
        JScrollPane sp = new JScrollPane(texto);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        janela.add(sp);
        janela.setSize(820, 680);
    }

    private static String carregar() {
        try (InputStream in = Ajuda.class.getResourceAsStream("ajuda.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("@VERSAO@", App.VERSAO);
        } catch (IOException | NullPointerException e) {
            return "<html><body>Não foi possível carregar a ajuda.</body></html>";
        }
    }
}
