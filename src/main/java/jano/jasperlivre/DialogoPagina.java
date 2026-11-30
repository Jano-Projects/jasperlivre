package jano.jasperlivre;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Configuração da página: papel, orientação (retrato/paisagem) e margens, com miniatura. */
public class DialogoPagina extends JDialog {

    /** Nome, lado menor e lado maior em pontos. */
    static final Object[][] PAPEIS = {
        {"A4", 595, 842}, {"A3", 842, 1191}, {"A5", 420, 595}, {"Carta", 612, 792}, {"Ofício", 612, 1008}, {"Personalizado", 0, 0}};

    private final JComboBox<String> papel = new JComboBox<>();
    private final JRadioButton retrato = new JRadioButton("Retrato"), paisagem = new JRadioButton("Paisagem");
    private final JSpinner largura = spinner(1, 2000), altura = spinner(1, 2000),
        esq = spinner(0, 200), dir = spinner(0, 200), topo = spinner(0, 200), base = spinner(0, 200);
    private final JComponent miniatura;
    private boolean confirmado;

    public DialogoPagina(Window dono, Relatorio rel) {
        super(dono, "Configurar página", ModalityType.APPLICATION_MODAL);
        for (Object[] p : PAPEIS) papel.addItem((String) p[0]);
        ButtonGroup g = new ButtonGroup(); g.add(retrato); g.add(paisagem);

        definir(largura, rel.larguraPagina()); definir(altura, rel.alturaPagina());
        definir(esq, rel.margem("left")); definir(dir, rel.margem("right"));
        definir(topo, rel.margem("top")); definir(base, rel.margem("bottom"));
        (rel.paisagem() ? paisagem : retrato).setSelected(true);
        papel.setSelectedItem(PainelPropriedades.nomePapel(rel.larguraPagina(), rel.alturaPagina()));

        miniatura = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g2 = (Graphics2D) g0;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double w = mm(largura), h = mm(altura), e = Math.min((getWidth() - 20) / w, (getHeight() - 20) / h);
                int pw = (int) (w * e), ph = (int) (h * e), x = (getWidth() - pw) / 2, y = (getHeight() - ph) / 2;
                g2.setColor(new Color(0, 0, 0, 40)); g2.fillRect(x + 3, y + 3, pw, ph);
                g2.setColor(Color.WHITE); g2.fillRect(x, y, pw, ph);
                g2.setColor(Color.GRAY); g2.drawRect(x, y, pw, ph);
                g2.setColor(new Color(0x9DC3E6));
                g2.drawRect(x + (int) (mm(esq) * e), y + (int) (mm(topo) * e),
                    pw - (int) ((mm(esq) + mm(dir)) * e), ph - (int) ((mm(topo) + mm(base)) * e));
                g2.setColor(new Color(0xC5CCD3));
                for (int ly = y + (int) (mm(topo) * e) + 8; ly < y + ph - mm(base) * e - 4; ly += 7)
                    g2.drawLine(x + (int) (mm(esq) * e) + 4, ly, x + pw - (int) (mm(dir) * e) - 4, ly);
            }
        };
        miniatura.setPreferredSize(new Dimension(190, 190));

        papel.addActionListener(e -> aplicarPapel());
        retrato.addActionListener(e -> orientar(false));
        paisagem.addActionListener(e -> orientar(true));
        for (JSpinner s : new JSpinner[]{largura, altura, esq, dir, topo, base}) s.addChangeListener(e -> {
            miniatura.repaint();
            if (s == largura || s == altura) papel.setSelectedItem(PainelPropriedades.nomePapel(pt(largura), pt(altura)));
        });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;
        y = linha(form, c, y, "Papel", papel);
        JPanel ori = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)); ori.add(retrato); ori.add(Box.createHorizontalStrut(12)); ori.add(paisagem);
        y = linha(form, c, y, "Orientação", ori);
        y = linha(form, c, y, "Largura (mm)", largura);
        y = linha(form, c, y, "Altura (mm)", altura);
        JLabel m = new JLabel("Margens (mm)"); m.setFont(m.getFont().deriveFont(Font.BOLD));
        c.gridx = 0; c.gridy = y++; c.gridwidth = 2; form.add(m, c); c.gridwidth = 1;
        y = linha(form, c, y, "Esquerda", esq);
        y = linha(form, c, y, "Direita", dir);
        y = linha(form, c, y, "Superior", topo);
        linha(form, c, y, "Inferior", base);

        JButton ok = new JButton("Aplicar"), cancelar = new JButton("Cancelar");
        ok.addActionListener(e -> { confirmado = true; dispose(); });
        cancelar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(cancelar); botoes.add(ok);
        getRootPane().setDefaultButton(ok);

        JLabel nota = new JLabel("<html><div style='width:420px;color:#5F6B78'>Ao trocar a orientação, os elementos não são movidos: "
            + "os que passarem da nova largura ficam destacados em vermelho no designer.</div></html>");
        JPanel conteudo = new JPanel(new BorderLayout(16, 8));
        conteudo.setBorder(new EmptyBorder(14, 14, 6, 14));
        conteudo.add(form, BorderLayout.CENTER);
        conteudo.add(miniatura, BorderLayout.EAST);
        conteudo.add(nota, BorderLayout.SOUTH);
        add(conteudo);
        add(botoes, BorderLayout.SOUTH);
        pack();
        setResizable(false);
        setLocationRelativeTo(dono);
    }

    private static int linha(JPanel p, GridBagConstraints c, int y, String rotulo, JComponent comp) {
        c.gridx = 0; c.gridy = y; c.weightx = 0; p.add(new JLabel(rotulo), c);
        c.gridx = 1; c.weightx = 1; p.add(comp, c);
        return y + 1;
    }

    private static JSpinner spinner(int min, int max) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(0.0, min, max, 1.0));
        s.setEditor(new JSpinner.NumberEditor(s, "0.#"));
        return s;
    }

    private static void definir(JSpinner s, int pontos) { s.setValue(Math.round(pontos / Designer.MM * 10) / 10.0); }
    private static double mm(JSpinner s) { return ((Number) s.getValue()).doubleValue(); }
    private static int pt(JSpinner s) { return (int) Math.round(mm(s) * Designer.MM); }

    private void aplicarPapel() {
        Object[] p = PAPEIS[papel.getSelectedIndex()];
        if ((int) p[1] == 0) return;
        int a = (int) p[1], b = (int) p[2];
        boolean pais = paisagem.isSelected();
        if (Math.abs(pt(largura) - (pais ? b : a)) > 2 || Math.abs(pt(altura) - (pais ? a : b)) > 2) {
            definir(largura, pais ? b : a); definir(altura, pais ? a : b);
        }
    }

    private void orientar(boolean pais) {
        double w = mm(largura), h = mm(altura);
        if (pais == w < h) { largura.setValue(h); altura.setValue(w); }
        miniatura.repaint();
    }

    /** Mostra o diálogo e aplica no relatório se o usuário confirmar. */
    public static void mostrar(Window dono, Relatorio rel) {
        DialogoPagina d = new DialogoPagina(dono, rel);
        d.setVisible(true);
        if (d.confirmado)
            rel.definirPagina(pt(d.largura), pt(d.altura), d.paisagem.isSelected(), pt(d.esq), pt(d.dir), pt(d.topo), pt(d.base));
    }
}
