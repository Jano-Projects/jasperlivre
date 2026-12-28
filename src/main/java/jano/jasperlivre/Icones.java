package jano.jasperlivre;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.Icon;

/** Ícones vetoriais desenhados em código (nítidos em qualquer escala, sem arquivos de imagem). */
public final class Icones implements Icon {

    public static final Color AZUL = new Color(0x2F6FB2), VERDE = new Color(0x2E8B57),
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
        Color CINZA = Tema.icone();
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
            case "imagem":
                g.setColor(CINZA); g.drawRoundRect(2, 3, 16, 14, 3, 3);
                g.setColor(VERDE); g.fill(new Polygon(new int[]{4, 9, 12, 14, 17}, new int[]{15, 9, 12, 10, 15}, 5));
                g.setColor(LARANJA); g.fillOval(12, 5, 4, 4); break;
            case "elipse": g.setColor(CINZA); g.setStroke(new BasicStroke(1.8f)); g.drawOval(2, 5, 16, 10); break;
            case "moldura":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{3, 2}, 0));
                g.drawRect(2, 3, 16, 14); g.setStroke(new BasicStroke(1.4f)); g.drawRect(5, 6, 6, 4); g.drawLine(5, 13, 15, 13); break;
            case "tabela":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.2f));
                g.drawRect(2, 3, 16, 14); g.setColor(AZUL); g.fillRect(2, 3, 16, 4); g.setColor(CINZA);
                g.drawLine(2, 11, 18, 11); g.drawLine(8, 3, 8, 17); g.drawLine(13, 3, 13, 17); break;
            case "cruzada":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.2f));
                g.drawRect(2, 3, 16, 14); g.setColor(AZUL); g.fillRect(2, 3, 16, 4); g.fillRect(2, 3, 5, 14); g.setColor(CINZA);
                g.drawLine(7, 11, 18, 11); g.drawLine(12, 3, 12, 17); g.setColor(VERDE); g.fillRect(13, 12, 5, 5); break;
            case "grafico":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.2f)); g.drawLine(2, 17, 18, 17); g.drawLine(2, 3, 2, 17);
                g.setColor(AZUL); g.fillRect(4, 10, 3, 7); g.setColor(VERDE); g.fillRect(9, 5, 3, 12); g.setColor(new Color(0xE0802B)); g.fillRect(14, 8, 3, 9); break;
            case "lista":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{3, 2}, 0));
                g.drawRect(2, 2, 16, 16); g.setStroke(new BasicStroke(1.4f)); g.setColor(AZUL);
                for (int yy : new int[]{5, 10, 15}) { g.fillRect(5, yy - 1, 2, 2); g.drawLine(9, yy, 15, yy); }
                break;
            case "codigobarras":
                g.setColor(CINZA); int[] larg = {2, 1, 1, 2, 1, 3, 1, 1, 2, 1};
                for (int i = 0, x0 = 2; i < larg.length && x0 < 18; x0 += larg[i] + 1, i++) g.fillRect(x0, 4, larg[i], 12);
                break;
            case "qrcode":
                g.setColor(CINZA);
                for (int[] q : new int[][]{{2, 2}, {12, 2}, {2, 12}}) { g.drawRect(q[0], q[1], 6, 6); g.fillRect(q[0] + 2, q[1] + 2, 3, 3); }
                g.fillRect(12, 12, 2, 2); g.fillRect(16, 12, 2, 2); g.fillRect(14, 14, 2, 2); g.fillRect(12, 16, 2, 2); g.fillRect(16, 16, 2, 2); break;
            case "estrutura":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.4f)); g.drawLine(6, 10, 14, 4); g.drawLine(6, 10, 14, 16);
                g.setColor(AZUL); g.fillOval(1, 7, 6, 6); g.setColor(VERDE); g.fillOval(13, 1, 6, 6); g.setColor(LARANJA); g.fillOval(13, 13, 6, 6); break;
            case "subrelatorio":
                folha(g); g.setColor(AZUL); g.fillRect(6, 10, 8, 6); g.setColor(Color.WHITE); g.drawLine(7, 12, 13, 12); g.drawLine(7, 14, 11, 14); break;
            case "quebra":
                g.setColor(CINZA); g.drawRect(4, 2, 12, 5); g.drawRect(4, 13, 12, 5);
                g.setColor(VERMELHO); g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{2, 2}, 0));
                g.drawLine(1, 10, 19, 10); break;
            case "expressao":
                g.setColor(AZUL); g.setFont(new Font(Font.SERIF, Font.BOLD | Font.ITALIC, 14)); g.drawString("fx", 2, 15); break;
            case "copiar":
                g.setColor(CINZA); g.drawRoundRect(3, 6, 10, 12, 2, 2); g.drawRoundRect(7, 2, 10, 12, 2, 2); break;
            case "colar":
                g.setColor(LARANJA); g.fillRoundRect(3, 4, 14, 15, 3, 3);
                g.setColor(Color.WHITE); g.fillRect(6, 8, 8, 9); g.setColor(CINZA); g.fillRect(7, 2, 6, 4); break;
            case "recortar":
                g.setColor(CINZA); g.drawOval(2, 12, 6, 6); g.drawOval(12, 12, 6, 6); g.drawLine(7, 13, 15, 2); g.drawLine(13, 13, 5, 2); break;
            case "buscar":
                g.setColor(CINZA); g.setStroke(new BasicStroke(1.8f)); g.drawOval(2, 2, 11, 11);
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, 0)); g.drawLine(12, 12, 17, 17); break;
            case "tema":
                g.setColor(CINZA); g.fillOval(3, 3, 14, 14);
                g.setColor(c == null ? Color.WHITE : c.getBackground()); g.fillOval(8, 1, 12, 12); break;
            case "compilartudo":
                g.setColor(VERDE); g.fill(new Polygon(new int[]{3, 11, 3}, new int[]{3, 10, 17}, 3)); g.fill(new Polygon(new int[]{10, 18, 10}, new int[]{3, 10, 17}, 3)); break;
            case "jasper":
                folha(g); g.setColor(LARANJA); g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8)); g.drawString("J", 8, 15); break;
            case "al-esquerda": case "al-direita": case "al-topo": case "al-base": case "al-centro": case "al-meio": {
                g.setColor(AZUL);
                boolean vert = tipo.equals("al-topo") || tipo.equals("al-base") || tipo.equals("al-meio");
                if (vert) { g.rotate(-Math.PI / 2, 10, 10); }
                String t = tipo.replace("al-", "");
                int guia = t.equals("esquerda") || t.equals("topo") ? 3 : t.equals("direita") || t.equals("base") ? 17 : 10;
                if (vert) guia = 20 - guia;
                g.drawLine(guia, 1, guia, 19);
                g.setColor(CINZA);
                int w1 = 12, w2 = 7;
                int x1 = t.equals("esquerda") || (vert && t.equals("base")) ? 4 : t.equals("direita") || (vert && t.equals("topo")) ? 16 - w1 : 10 - w1 / 2;
                int x2 = t.equals("esquerda") || (vert && t.equals("base")) ? 4 : t.equals("direita") || (vert && t.equals("topo")) ? 16 - w2 : 10 - w2 / 2;
                g.fillRect(x1, 4, w1, 4); g.fillRect(x2, 12, w2, 4);
                break;
            }
            case "mesmo-tamanho":
                g.setColor(CINZA); g.drawRect(2, 5, 7, 10); g.drawRect(11, 5, 7, 10); g.setColor(AZUL); g.drawLine(2, 2, 18, 2); break;
            case "logo":
                g.setColor(AZUL); g.fill(new RoundRectangle2D.Double(1, 1, 18, 18, 5, 5));
                g.setColor(Color.WHITE); g.fillRect(5, 5, 10, 2); g.fillRect(5, 9, 7, 2); g.fillRect(5, 13, 10, 2); break;
            default: break;
        }
        g.dispose();
    }

    private static void folha(Graphics2D g) {
        Color CINZA = Tema.icone();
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
