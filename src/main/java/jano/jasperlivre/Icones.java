package jano.jasperlivre;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.Icon;

/** Ícones vetoriais desenhados em código (nítidos em qualquer escala, sem arquivos de imagem). */
public final class Icones implements Icon {

    public static final Color AZUL = new Color(0x2F6FB2), CINZA = new Color(0x4A5563), VERDE = new Color(0x2E8B57),
        LARANJA = new Color(0xD9822B), VERMELHO = new Color(0xC0392B);

    private final String tipo; private final int t;
    private Icones(String tipo, int tamanho) { this.tipo = tipo; this.t = tamanho; }
    public static Icon de(String tipo) { return new Icones(tipo, 20); }
    public static Icon de(String tipo, int tamanho) { return new Icones(tipo, tamanho); }

    @Override public int getIconWidth() { return t; }
    @Override public int getIconHeight() { return t; }

    @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.translate(x, y);
        g.scale(t / 20.0, t / 20.0);
        if (c != null && !c.isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (tipo) {
            case "novo": folha(g); g.setColor(VERDE); g.setStroke(new BasicStroke(2f)); g.drawLine(13, 12, 13, 18); g.drawLine(10, 15, 16, 15); break;
            case "abrir":
                g.setColor(LARANJA);
                g.fill(new Path2D.Double(new Polygon(new int[]{2, 8, 10, 18, 18, 2}, new int[]{4, 4, 6, 6, 16, 16}, 6)));
                g.setColor(new Color(0xF2B35E)); g.fill(new Polygon(new int[]{4, 20, 17, 1}, new int[]{9, 9, 16, 16}, 4)); break;
            case "salvar":
                g.setColor(AZUL); g.fill(new RoundRectangle2D.Double(2, 2, 16, 16, 3, 3));
                g.setColor(Color.WHITE); g.fillRect(5, 3, 10, 5); g.fillRect(5, 11, 10, 6);
                g.setColor(AZUL); g.fillRect(12, 4, 2, 3); break;
            case "desfazer": case "refazer":
                if (tipo.equals("refazer")) { g.translate(20, 0); g.scale(-1, 1); }
                g.setColor(CINZA); g.draw(new Arc2D.Double(4, 5, 13, 11, 90, -200, Arc2D.OPEN));
                g.fill(new Polygon(new int[]{1, 8, 8}, new int[]{6, 1, 10}, 3)); break;
            case "selecao":
                g.setColor(CINZA); g.fill(new Polygon(new int[]{5, 5, 9, 12, 14, 11, 16}, new int[]{2, 17, 13, 19, 18, 12, 12}, 7)); break;
            case "texto": letra(g, "A", CINZA); break;
            case "campo":
                g.setColor(AZUL); g.drawRoundRect(2, 4, 16, 12, 4, 4);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9)); g.drawString("abc", 3, 13); break;
            case "linha": g.setColor(CINZA); g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, 0)); g.drawLine(3, 16, 17, 4); break;
            case "retangulo": g.setColor(CINZA); g.setStroke(new BasicStroke(1.8f)); g.drawRect(3, 5, 14, 10); break;
            case "zoom+": case "zoom-":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.8f)); g.drawOval(2, 2, 12, 12);
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, 0)); g.drawLine(13, 13, 18, 18);
                g.setStroke(new BasicStroke(1.6f)); g.drawLine(5, 8, 11, 8); if (tipo.equals("zoom+")) g.drawLine(8, 5, 8, 11); break;
            case "compilar":
                g.setColor(VERDE); g.fill(new Polygon(new int[]{5, 17, 5}, new int[]{3, 10, 17}, 3)); break;
            case "ajuda":
                g.setColor(AZUL); g.fillOval(1, 1, 18, 18);
                g.setColor(Color.WHITE); g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14)); centro(g, "?", 15); break;
            case "pagina":
                folha(g); g.setColor(new Color(0x9AA5B1)); for (int i = 0; i < 4; i++) g.drawLine(6, 8 + i * 3, 13, 8 + i * 3); break;
            case "design":
                g.setColor(LARANJA); g.fill(new RoundRectangle2D.Double(1, 6, 18, 8, 2, 2));
                g.setColor(Color.WHITE); for (int i = 4; i < 18; i += 3) g.drawLine(i, 6, i, i % 2 == 0 ? 9 : 11); break;
            case "dados":
                g.setColor(AZUL); g.fill(new Ellipse2D.Double(3, 2, 14, 5)); g.fillRect(3, 4, 14, 12); g.fill(new Ellipse2D.Double(3, 13, 14, 5));
                g.setColor(Color.WHITE); g.draw(new Arc2D.Double(3, 7, 14, 5, 180, 180, Arc2D.OPEN)); g.draw(new Arc2D.Double(3, 10, 14, 5, 180, 180, Arc2D.OPEN)); break;
            case "versoes":
                g.setColor(CINZA); for (int i = 0; i < 3; i++) g.drawRoundRect(3 + i * 2, 3 + i * 4, 12, 6, 2, 2); break;
            case "logo":
                g.setColor(AZUL); g.fill(new RoundRectangle2D.Double(1, 1, 18, 18, 5, 5));
                g.setColor(Color.WHITE); g.fillRect(5, 5, 10, 2); g.fillRect(5, 9, 7, 2); g.fillRect(5, 13, 10, 2); break;
            default: break;
        }
        g.dispose();
    }

    private static void folha(Graphics2D g) {
        g.setColor(Color.WHITE); g.fill(new Polygon(new int[]{4, 12, 16, 16, 4}, new int[]{2, 2, 6, 18, 18}, 5));
        g.setColor(CINZA); g.draw(new Polygon(new int[]{4, 12, 16, 16, 4}, new int[]{2, 2, 6, 18, 18}, 5)); g.drawLine(12, 2, 12, 6); g.drawLine(12, 6, 16, 6);
    }

    private static void letra(Graphics2D g, String s, Color c) {
        g.setColor(c); g.setFont(new Font(Font.SERIF, Font.BOLD, 17)); centro(g, s, 16);
    }

    private static void centro(Graphics2D g, String s, int base) {
        g.drawString(s, 10 - g.getFontMetrics().stringWidth(s) / 2f, base);
    }
}
