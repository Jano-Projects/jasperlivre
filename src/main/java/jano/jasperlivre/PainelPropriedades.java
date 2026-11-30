package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.function.DoubleConsumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/** Painel à direita: mostra e edita as propriedades do que está selecionado (relatório, seção ou elemento). */
public class PainelPropriedades extends JPanel {

    private final Designer d;
    private final Runnable configurarPagina;
    private final JPanel corpo = new JPanel(new GridBagLayout());
    private int linha;
    private boolean aplicando;

    static final String[][] ALINHAMENTOS = {{"Left", "Esquerda"}, {"Center", "Centro"}, {"Right", "Direita"}, {"Justified", "Justificado"}};
    static final String[][] VERTICAIS = {{"Top", "Topo"}, {"Middle", "Meio"}, {"Bottom", "Base"}};
    static final String[] PADROES = {"", "#,##0.00", "#,##0", "R$ #,##0.00", "0.00%", "dd/MM/yyyy", "dd/MM/yyyy HH:mm", "HH:mm"};

    public PainelPropriedades(Designer d, Runnable configurarPagina) {
        super(new BorderLayout());
        this.d = d;
        this.configurarPagina = configurarPagina;
        corpo.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel topo = new Rolavel();
        topo.add(corpo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(topo);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(16);
        add(sp);
        setPreferredSize(new Dimension(290, 400));
    }

    /** Reconstrói o painel (chamado ao mudar a seleção ou o relatório). */
    public void atualizar() {
        if (aplicando) return;
        corpo.removeAll();
        linha = 0;
        Relatorio rel = d.relatorio();
        if (rel == null || rel.formato7()) { titulo("Propriedades", null); dica("Nada para editar aqui."); }
        else if (d.selecionado() != null) elemento(rel, d.selecionado());
        else if (d.bandaSelecionada() != null) banda(rel, d.bandaSelecionada());
        else relatorio(rel);
        corpo.revalidate();
        corpo.repaint();
    }

    // ------------------------------------------------------------------ telas

    private void relatorio(Relatorio rel) {
        titulo("Relatório", "pagina");
        JTextField nome = new JTextField(rel.nome());
        aoConfirmar(nome, () -> { if (!nome.getText().isBlank()) aplicar(() -> rel.renomear(nome.getText().trim())); });
        campo("Nome", nome, "Nome interno do relatório (sem espaços, de preferência).");
        secao("Página");
        texto(String.format("%s · %s", nomePapel(rel.larguraPagina(), rel.alturaPagina()), rel.paisagem() ? "Paisagem" : "Retrato"));
        texto(String.format("%.0f × %.0f mm", rel.larguraPagina() / Designer.MM, rel.alturaPagina() / Designer.MM));
        texto(String.format("Margens: %.0f · %.0f · %.0f · %.0f mm", rel.margem("left") / Designer.MM,
            rel.margem("right") / Designer.MM, rel.margem("top") / Designer.MM, rel.margem("bottom") / Designer.MM));
        texto("(esquerda · direita · superior · inferior)");
        JButton b = new JButton("Configurar página…", Icones.de("pagina", 16));
        b.addActionListener(e -> configurarPagina.run());
        largo(b);
        secao("Conteúdo");
        texto(rel.campos().size() + " campo(s)");
        texto(rel.parametros().size() + " parâmetro(s)");
        texto(rel.variaveis().size() + " variável(is)");
        texto(rel.consulta().isBlank() ? "Sem consulta SQL" : "Com consulta SQL");
        dica("Dica: clique numa seção (à esquerda da folha) ou em um elemento para editar as propriedades dele.");
    }

    private void banda(Relatorio rel, Element banda) {
        Faixa faixa = null;
        for (Faixa f : rel.faixas()) if (f.banda == banda) faixa = f;
        if (faixa == null) { relatorio(rel); return; }
        titulo(faixa.rotulo, "design");
        dica(Designer.dicaSecao(faixa.secao));
        int min = alturaMinima(banda);
        campo("Altura (mm)", mm(altura(banda), min, 2000, v -> aplicar(() -> {
            rel.antesDeAlterar("altura" + System.identityHashCode(banda));
            banda.setAttribute("height", "" + Math.max(min, pt(v)));
            rel.alterado();
        })), "A seção não pode ficar menor que o elemento mais baixo dentro dela.");
        texto(elementos(banda).size() + " elemento(s) nesta seção");
        String s = faixa.secao;
        if (!s.equals("detail") && !s.startsWith("group")) {
            JButton rem = new JButton("Remover esta seção");
            rem.addActionListener(e -> {
                if (elementos(banda).isEmpty() || JOptionPane.showConfirmDialog(this, "A seção tem elementos. Remover mesmo assim?",
                    "Remover seção", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) rel.removerSecao(s);
            });
            largo(rem);
        }
    }

    private void elemento(Relatorio rel, Element el) {
        titulo(tipoAmigavel(el), iconeDe(el));
        Element re = reportElement(el);
        if (ehTexto(el)) {
            boolean campo = el.getTagName().equals("textField");
            JTextArea ta = new JTextArea(conteudo(el), 3, 20);
            ta.setLineWrap(true);
            ta.setFont(campo ? new Font(Font.MONOSPACED, Font.PLAIN, 12) : ta.getFont());
            ta.addFocusListener(new FocusAdapter() {
                @Override public void focusLost(FocusEvent e) { if (!ta.getText().equals(conteudo(el))) aplicar(() -> rel.definirConteudo(el, ta.getText())); }
            });
            JScrollPane spTa = new JScrollPane(ta);
            spTa.setPreferredSize(new Dimension(100, 72));
            spTa.setMinimumSize(new Dimension(50, 72));
            campo(campo ? "Expressão" : "Texto", spTa,
                campo ? "Ex.: $F{NOME} (campo), $P{EMPRESA} (parâmetro), \"Total: \" + $V{TOTAL}" : "Texto impresso exatamente como digitado.");
            if (campo) {
                JComboBox<String> padrao = new JComboBox<>(PADROES);
                padrao.setEditable(true);
                padrao.setSelectedItem(el.getAttribute("pattern"));
                padrao.addActionListener(e -> aplicar(() -> rel.definirAtributo(el, "pattern", (String) padrao.getSelectedItem(), null)));
                campo("Formato", padrao, "Máscara de número ou data. Ex.: #,##0.00 ou dd/MM/yyyy");
            }
        }
        secao("Posição e tamanho (mm)");
        JPanel pos = new JPanel(new GridLayout(2, 2, 8, 4));
        for (String[] a : new String[][]{{"x", "X"}, {"y", "Y"}, {"width", "Largura"}, {"height", "Altura"}}) {
            String at = a[0];
            int minimo = at.equals("width") || (at.equals("height") && !el.getTagName().equals("line")) ? 1 : 0;
            JPanel celula = new JPanel(new BorderLayout(6, 0));
            celula.add(rotuloPequeno(a[1]), BorderLayout.WEST);
            celula.add(mm(num(re, at, 0), minimo, 3000, v -> aplicar(() -> {
                rel.antesDeAlterar(at + System.identityHashCode(el));
                re.setAttribute(at, "" + Math.max(minimo, pt(v)));
                if (((Element) el.getParentNode()).getTagName().equals("band")) garantirAltura((Element) el.getParentNode());
                rel.alterado();
            })));
            ((JLabel) celula.getComponent(0)).setPreferredSize(new Dimension(44, 10));
            pos.add(celula);
        }
        largo(pos);

        if (ehTexto(el)) {
            secao("Texto");
            Element f = fonte(el);
            JSpinner tam = new JSpinner(new SpinnerNumberModel(f != null && !f.getAttribute("size").isEmpty()
                ? (int) Float.parseFloat(f.getAttribute("size")) : 10, 4, 96, 1));
            tam.setPreferredSize(new Dimension(70, tam.getPreferredSize().height));
            tam.addChangeListener(e -> aplicar(() -> rel.definirFonte(el, "size", "" + tam.getValue())));
            campo("Tamanho da fonte", tam, null);
            JPanel estilos = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            estilos.add(alternar("<html><b>N</b></html>", "Negrito", f, "isBold", rel, el));
            estilos.add(alternar("<html><i>I</i></html>", "Itálico", f, "isItalic", rel, el));
            estilos.add(alternar("<html><u>S</u></html>", "Sublinhado", f, "isUnderline", rel, el));
            campo("Estilo", estilos, null);
            Element te = filho(el, "textElement");
            campo("Alinhamento", combo(ALINHAMENTOS, te == null ? "Left" : te.getAttribute("textAlignment"), v -> rel.definirAlinhamento(el, v)), null);
            campo("Vertical", combo(VERTICAIS, te == null ? "Top" : te.getAttribute("verticalAlignment"), v -> {
                rel.antesDeAlterar(null); rel.textElement(el, true).setAttribute("verticalAlignment", v); rel.alterado();
            }), null);
            if (el.getTagName().equals("textField")) {
                largo(caixa("Esticar se o texto não couber", "StretchHeight".equals(el.getAttribute("textAdjust")),
                    v -> rel.definirAtributo(el, "textAdjust", v ? "StretchHeight" : null, null)));
                largo(caixa("Em branco quando nulo", "true".equals(el.getAttribute("isBlankWhenNull")),
                    v -> rel.definirAtributo(el, "isBlankWhenNull", v ? "true" : null, null)));
            }
        }

        if (el.getTagName().equals("subreport")) subrelatorio(rel, el);

        secao("Aparência");
        JPanel cores = new JPanel(new GridLayout(1, 2, 6, 0));
        cores.add(botaoCor("Cor", re, "forecolor", Color.BLACK, rel));
        cores.add(botaoCor("Fundo", re, "backcolor", Color.WHITE, rel));
        largo(cores);
        largo(caixa("Fundo preenchido", "Opaque".equals(re.getAttribute("mode")),
            v -> rel.definirAtributo(re, "mode", v ? "Opaque" : null, null)));
        if (!el.getTagName().equals("line") && !el.getTagName().equals("rectangle") && !el.getTagName().equals("ellipse"))
            largo(caixa("Borda", temBorda(el), v -> rel.definirBorda(el, v)));

        secao("Ações");
        JPanel acoes = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton dup = new JButton("Duplicar"), exc = new JButton("Excluir");
        dup.addActionListener(e -> d.selecionar(rel.duplicar(el)));
        exc.addActionListener(e -> { rel.excluir(el); d.selecionar(null); });
        acoes.add(dup); acoes.add(exc);
        largo(acoes);
        dica("Arraste para mover, use as alças para redimensionar. Setas movem 1 pt (Shift: 10). Dois cliques editam o texto.");
    }

    private void subrelatorio(Relatorio rel, Element el) {
        secao("Sub-relatório");
        String arq = arquivoSubrelatorio(el);
        JLabel nome = new JLabel(arq != null ? arq : "(nome definido por expressão)");
        nome.setFont(nome.getFont().deriveFont(Font.BOLD, 13f));
        nome.setIcon(Icones.de("pagina", 16));
        campo("Arquivo usado", nome, "Arquivo .jasper que o sistema carrega na hora de imprimir");
        JButton abrir = new JButton("Abrir sub-relatório…", Icones.de("abrir", 16));
        abrir.setToolTipText("Abre o .jrxml do sub-relatório numa janela nova (dois cliques na caixa fazem o mesmo)");
        abrir.addActionListener(e -> d.aoAbrirSubrelatorio.accept(el));
        largo(abrir);

        JTextArea expr = new JTextArea(expressao(el, "subreportExpression"), 2, 20);
        expr.setLineWrap(true);
        expr.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        expr.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                if (!expr.getText().trim().equals(expressao(el, "subreportExpression")))
                    aplicar(() -> rel.definirExpressao(el, "subreportExpression", expr.getText().trim()));
            }
        });
        JScrollPane spExpr = new JScrollPane(expr);
        spExpr.setPreferredSize(new Dimension(100, 52));
        spExpr.setMinimumSize(new Dimension(50, 52));
        campo("Expressão do arquivo", spExpr, "Ex.: $P{SUBREPORT_DIR} + \"itens.jasper\". O sistema procura o .jasper nesse caminho.");

        String[] origem = origemSubrelatorio(el);
        if (origem != null) {
            JLabel o = new JLabel("<html><div style='width:190px'>" + origem[0] + ": <code>" + html(origem[1]) + "</code></div></html>");
            campo("Dados", o, origem[0].equals("Conexão")
                ? "O sub-relatório roda a própria consulta SQL, usando esta conexão"
                : "O sub-relatório recebe os dados prontos desta expressão");
        }
        java.util.List<String[]> params = parametrosSubrelatorio(el);
        StringBuilder sb = new StringBuilder("<html><div style='width:190px'>");
        if (params.isEmpty()) sb.append("<i>nenhum</i>");
        for (String[] p : params) sb.append("<b>").append(html(p[0])).append("</b> = <code>").append(html(p[1])).append("</code><br>");
        campo("Parâmetros passados (" + params.size() + ")", new JLabel(sb.append("</div></html>").toString()),
            "Valores que o relatório principal envia ao sub-relatório. Para alterar, use a aba XML.");
    }

    private static String html(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    // ------------------------------------------------------------------ componentes

    private void aplicar(Runnable r) {
        aplicando = true;
        try { r.run(); } finally { aplicando = false; }
        d.atualizar();
    }

    private void titulo(String s, String icone) {
        JLabel l = new JLabel(s, icone == null ? null : Icones.de(icone, 18), SwingConstants.LEFT);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 15f));
        l.setBorder(new EmptyBorder(0, 0, 8, 0));
        largo(l);
    }

    private void secao(String s) {
        JLabel l = new JLabel(s.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 10.5f));
        l.setForeground(new Color(0x6B7785));
        l.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(12, 0, 4, 0),
            BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(0xDDE2E7))));
        largo(l);
    }

    private void texto(String s) { largo(new JLabel("<html><div style='width:190px'>" + s + "</div></html>")); }

    private void dica(String s) {
        JLabel l = new JLabel("<html><div style='width:190px'>" + s + "</div></html>");
        l.setForeground(new Color(0x5F6B78));
        l.setFont(l.getFont().deriveFont(11.5f));
        l.setBorder(new EmptyBorder(6, 0, 6, 0));
        largo(l);
    }

    private static JLabel rotuloPequeno(String s) {
        JLabel l = new JLabel(s);
        l.setFont(l.getFont().deriveFont(10.5f));
        l.setForeground(new Color(0x6B7785));
        return l;
    }

    private void campo(String rotulo, JComponent c, String ajuda) {
        JLabel l = new JLabel(rotulo);
        l.setBorder(new EmptyBorder(6, 0, 2, 0));
        largo(l);
        if (ajuda != null) c.setToolTipText(ajuda);
        largo(c);
    }

    private void largo(JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.gridy = linha++; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(1, 0, 1, 0);
        corpo.add(c, g);
    }

    private static int pt(double mm) { return (int) Math.round(mm * Designer.MM); }

    private JSpinner mm(int pontos, int minPt, int maxPt, DoubleConsumer aoMudar) {
        double v = Math.round(pontos / Designer.MM * 10) / 10.0;
        JSpinner s = new JSpinner(new SpinnerNumberModel(v, Math.min(v, minPt / Designer.MM), maxPt / Designer.MM, 0.5));
        s.setEditor(new JSpinner.NumberEditor(s, "0.0"));
        s.setPreferredSize(new Dimension(66, s.getPreferredSize().height));
        s.addChangeListener(e -> aoMudar.accept(((Number) s.getValue()).doubleValue()));
        return s;
    }

    private void aoConfirmar(JTextField t, Runnable r) {
        t.addActionListener(e -> r.run());
        t.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { r.run(); } });
    }

    private JToggleButton alternar(String rotulo, String dica, Element fonte, String attr, Relatorio rel, Element el) {
        JToggleButton b = new JToggleButton(rotulo, fonte != null && "true".equals(fonte.getAttribute(attr)));
        b.setToolTipText(dica);
        b.setMargin(new Insets(2, 10, 2, 10));
        b.addActionListener(e -> aplicar(() -> rel.definirFonte(el, attr, b.isSelected() ? "true" : null)));
        return b;
    }

    private JComboBox<String> combo(String[][] opcoes, String atual, java.util.function.Consumer<String> aoMudar) {
        JComboBox<String> c = new JComboBox<>();
        int sel = 0;
        for (int i = 0; i < opcoes.length; i++) { c.addItem(opcoes[i][1]); if (opcoes[i][0].equals(atual)) sel = i; }
        c.setSelectedIndex(sel);
        c.addActionListener(e -> aplicar(() -> aoMudar.accept(opcoes[c.getSelectedIndex()][0])));
        return c;
    }

    private JCheckBox caixa(String rotulo, boolean valor, java.util.function.Consumer<Boolean> aoMudar) {
        JCheckBox c = new JCheckBox(rotulo, valor);
        c.addActionListener(e -> aplicar(() -> aoMudar.accept(c.isSelected())));
        return c;
    }

    private JButton botaoCor(String rotulo, Element re, String attr, Color padrao, Relatorio rel) {
        Color atual;
        try { atual = re.getAttribute(attr).isEmpty() ? padrao : Color.decode(re.getAttribute(attr)); } catch (Exception e) { atual = padrao; }
        Color inicial = atual;
        JButton b = new JButton(rotulo, new Icon() {
            public int getIconWidth() { return 14; }
            public int getIconHeight() { return 14; }
            public void paintIcon(Component c, Graphics g, int x, int y) { g.setColor(inicial); g.fillRect(x, y, 14, 14); g.setColor(Color.GRAY); g.drawRect(x, y, 13, 13); }
        });
        b.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, rotulo, inicial);
            if (c != null) aplicar(() -> rel.definirAtributo(re, attr, String.format("#%06X", c.getRGB() & 0xFFFFFF), null));
            atualizar();
        });
        return b;
    }

    private static String iconeDe(Element el) {
        switch (el.getTagName()) {
            case "staticText": return "texto";
            case "textField": return "campo";
            case "line": return "linha";
            default: return "retangulo";
        }
    }

    /** Conteúdo que acompanha a largura do painel (sem rolagem horizontal). */
    private static final class Rolavel extends JPanel implements Scrollable {
        Rolavel() { super(new BorderLayout()); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    static String nomePapel(int w, int h) {
        int a = Math.min(w, h), b = Math.max(w, h);
        for (Object[] p : DialogoPagina.PAPEIS) if (Math.abs((int) p[1] - a) <= 2 && Math.abs((int) p[2] - b) <= 2) return (String) p[0];
        return "Personalizado";
    }
}
