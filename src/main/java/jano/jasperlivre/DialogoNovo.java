package jano.jasperlivre;

import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;

/**
 * Assistente de relatório novo: escolher um modelo (lista, lista com grupos, etiquetas, ficha, em branco ou um
 * modelo guardado), a página, o título e os campos (lidos do SELECT), e receber o .jrxml pronto para ajustar.
 */
public final class DialogoNovo extends JDialog {

    private String resultado;
    private final JList<Object> modelos;
    private final JTextField titulo = new JTextField("Relatório", 24), nome = new JTextField("NovoRelatorio", 16);
    private final JComboBox<String> papel = new JComboBox<>();
    private final JRadioButton retrato = new JRadioButton("Retrato", true), paisagem = new JRadioButton("Paisagem");
    private final JTextArea sql = new JTextArea(5, 50);
    private final DefaultTableModel campos = new DefaultTableModel(new Object[]{"Usar", "Campo", "Título", "Tipo", "Total"}, 0) {
        @Override public Class<?> getColumnClass(int c) { return c == 0 || c == 4 ? Boolean.class : String.class; }
    };
    private final JComboBox<String> agrupar = new JComboBox<>();
    private final JSpinner colunasEtiqueta = new JSpinner(new SpinnerNumberModel(2, 1, 6, 1)), alturaEtiqueta = new JSpinner(new SpinnerNumberModel(32, 10, 200, 1));
    private final JLabel descricao = new JLabel(" ");
    private final JPanel opcoesGrupo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)), opcoesEtiqueta = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));

    private DialogoNovo(Window dono) {
        super(dono, "Novo relatório", ModalityType.APPLICATION_MODAL);
        DefaultListModel<Object> lm = new DefaultListModel<>();
        for (String[] t : Modelos.TIPOS) lm.addElement(t);
        for (Path p : Modelos.doUsuario()) lm.addElement(p);
        modelos = new JList<>(lm);
        modelos.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                String t = v instanceof String[] ? ((String[]) v)[1] : "★ " + ((Path) v).getFileName().toString().replaceAll("(?i)\\.jrxml$", "");
                super.getListCellRendererComponent(l, t, i, s, f);
                setBorder(new EmptyBorder(5, 8, 5, 8));
                return this;
            }
        });
        modelos.setSelectedIndex(0);
        modelos.addListSelectionListener(e -> atualizarOpcoes());

        for (Object[] p : Modelos.PAPEIS) papel.addItem((String) p[0]);
        ButtonGroup g = new ButtonGroup(); g.add(retrato); g.add(paisagem);
        sql.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        sql.setLineWrap(true);
        JButton ler = new JButton("Ler campos do SELECT");
        ler.addActionListener(e -> lerCampos());
        JButton mais = new JButton("+ Campo"), menos = new JButton("Remover");
        mais.addActionListener(e -> {
            String n = JOptionPane.showInputDialog(this, "Nome do campo (igual à coluna do SELECT):");
            if (n == null || !n.trim().matches("[A-Za-z_][A-Za-z0-9_]*")) return;
            adicionarCampo(n.trim());
        });
        JTable tabela = new JTable(campos);
        menos.addActionListener(e -> { int i = tabela.getSelectedRow(); if (i >= 0) { campos.removeRow(i); atualizarAgrupar(); } });
        JComboBox<String> tipos = new JComboBox<>();
        for (String[] t : Modelos.TIPOS_CAMPO) tipos.addItem(t[0]);
        tabela.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(tipos));
        tabela.getColumnModel().getColumn(0).setMaxWidth(46);
        tabela.getColumnModel().getColumn(4).setMaxWidth(46);
        tabela.setRowHeight(22);
        campos.addTableModelListener(e -> atualizarAgrupar());

        // ---- montagem
        JPanel esquerda = new JPanel(new BorderLayout(0, 6));
        esquerda.add(new JLabel("Modelo"), BorderLayout.NORTH);
        JScrollPane spm = new JScrollPane(modelos);
        spm.setPreferredSize(new Dimension(190, 300));
        esquerda.add(spm);
        descricao.setVerticalAlignment(SwingConstants.TOP);
        descricao.setPreferredSize(new Dimension(190, 110));
        esquerda.add(descricao, BorderLayout.SOUTH);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridy = 0; c.anchor = GridBagConstraints.WEST; c.insets = new Insets(3, 0, 3, 8);
        form.add(new JLabel("Título"), c); c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; form.add(titulo, c);
        c.gridx = 0; c.gridy++; c.fill = GridBagConstraints.NONE; c.weightx = 0; form.add(new JLabel("Nome interno"), c);
        c.gridx = 1; form.add(nome, c);
        JPanel pag = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)); pag.add(papel); pag.add(retrato); pag.add(paisagem);
        c.gridx = 0; c.gridy++; form.add(new JLabel("Página"), c); c.gridx = 1; form.add(pag, c);
        opcoesGrupo.add(new JLabel("Agrupar por")); opcoesGrupo.add(agrupar);
        opcoesEtiqueta.add(new JLabel("Etiquetas por linha")); opcoesEtiqueta.add(colunasEtiqueta);
        opcoesEtiqueta.add(new JLabel("altura (mm)")); opcoesEtiqueta.add(alturaEtiqueta);
        c.gridx = 1; c.gridy++; form.add(opcoesGrupo, c);
        c.gridy++; form.add(opcoesEtiqueta, c);

        JPanel dados = new JPanel(new BorderLayout(0, 6));
        JPanel sqlP = new JPanel(new BorderLayout(0, 4));
        sqlP.add(new JLabel("<html>Consulta SQL (opcional): cole o SELECT e clique em <b>Ler campos</b>. Ou acrescente os campos à mão.</html>"), BorderLayout.NORTH);
        sqlP.add(new JScrollPane(sql));
        JPanel bl = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0)); bl.add(ler); bl.add(mais); bl.add(menos);
        sqlP.add(bl, BorderLayout.SOUTH);
        dados.add(sqlP, BorderLayout.NORTH);
        JScrollPane spt = new JScrollPane(tabela);
        spt.setPreferredSize(new Dimension(520, 170));
        dados.add(spt);
        dados.add(new JLabel("<html><small>O tipo é deduzido pelo nome (valor, total → Decimal; data → Data; qtd, número → Inteiro). "
            + "Total soma a coluna no fim (e em cada grupo).</small></html>"), BorderLayout.SOUTH);

        JPanel direita = new JPanel(new BorderLayout(0, 10));
        direita.add(form, BorderLayout.NORTH);
        direita.add(dados);

        JButton criar = new JButton("Criar"), cancelar = new JButton("Cancelar");
        criar.addActionListener(e -> criar());
        cancelar.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(criar);
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0)); bt.add(cancelar); bt.add(criar);

        JPanel raiz = new JPanel(new BorderLayout(12, 10));
        raiz.setBorder(new EmptyBorder(12, 12, 12, 12));
        raiz.add(esquerda, BorderLayout.WEST);
        raiz.add(direita);
        raiz.add(bt, BorderLayout.SOUTH);
        setContentPane(raiz);
        atualizarOpcoes();
        pack();
        setLocationRelativeTo(dono);
    }

    /** Abre o assistente; devolve o .jrxml do relatório novo, ou null se cancelar. */
    public static String mostrar(Window dono) {
        DialogoNovo d = new DialogoNovo(dono);
        d.setVisible(true);
        return d.resultado;
    }

    private String modeloEscolhido() {
        Object v = modelos.getSelectedValue();
        return v instanceof String[] ? ((String[]) v)[0] : null;
    }

    private void atualizarOpcoes() {
        Object v = modelos.getSelectedValue();
        String m = modeloEscolhido();
        descricao.setText("<html><div style='width:150px;color:" + Tema.hex(Tema.textoSecundario()) + "'>"
            + (v instanceof String[] ? ((String[]) v)[2] : "Modelo guardado por você: abre uma cópia, sem arquivo, para salvar com outro nome.") + "</div></html>");
        boolean proprio = v instanceof Path;
        opcoesGrupo.setVisible(Modelos.GRUPO.equals(m));
        opcoesEtiqueta.setVisible(Modelos.ETIQUETAS.equals(m));
        for (Component c : new Component[]{titulo, nome, papel, retrato, paisagem, sql}) c.setEnabled(!proprio);
    }

    private void lerCampos() {
        List<String> cols = Relatorio.colunasDoSelect(sql.getText());
        if (cols.isEmpty()) { JOptionPane.showMessageDialog(this, "Não encontrei colunas no SELECT. Use apelidos simples (ex.: c.nome AS CLIENTE)."); return; }
        Set<String> ja = new HashSet<>();
        for (int i = 0; i < campos.getRowCount(); i++) ja.add((String) campos.getValueAt(i, 1));
        for (String c : cols) if (!ja.contains(c)) adicionarCampo(c);
    }

    private void adicionarCampo(String n) {
        String classe = Modelos.tipoProvavel(n), tipo = "Texto";
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[1].equals(classe)) tipo = t[0];
        boolean total = classe.equals("java.math.BigDecimal") && n.toUpperCase(Locale.ROOT).matches(".*(VALOR|VLR|TOTAL).*");
        campos.addRow(new Object[]{true, n, Modelos.rotulo(n), tipo, total});
    }

    private void atualizarAgrupar() {
        Object atual = agrupar.getSelectedItem();
        agrupar.removeAllItems();
        for (int i = 0; i < campos.getRowCount(); i++) if (Boolean.TRUE.equals(campos.getValueAt(i, 0))) agrupar.addItem((String) campos.getValueAt(i, 1));
        if (atual != null) agrupar.setSelectedItem(atual);
    }

    private void criar() {
        Object v = modelos.getSelectedValue();
        if (v instanceof Path) {
            try { resultado = Files.readString((Path) v, StandardCharsets.UTF_8); dispose(); }
            catch (Exception e) { JOptionPane.showMessageDialog(this, "Não foi possível ler o modelo: " + Janela.explicar(e)); }
            return;
        }
        Modelos.Opcoes o = new Modelos.Opcoes();
        o.modelo = modeloEscolhido();
        o.titulo = titulo.getText().trim().isEmpty() ? "Relatório" : titulo.getText().trim();
        o.nome = nome.getText().trim().isEmpty() ? "NovoRelatorio" : nome.getText().trim();
        o.papel = (String) papel.getSelectedItem();
        o.paisagem = paisagem.isSelected();
        o.sql = sql.getText();
        o.agrupar = (String) agrupar.getSelectedItem();
        o.colunasEtiqueta = (Integer) colunasEtiqueta.getValue();
        o.alturaEtiqueta = (int) Math.round((Integer) alturaEtiqueta.getValue() * 72 / 25.4);
        for (int i = 0; i < campos.getRowCount(); i++) {
            if (!Boolean.TRUE.equals(campos.getValueAt(i, 0))) continue;
            String classe = "java.lang.String";
            for (String[] t : Modelos.TIPOS_CAMPO) if (t[0].equals(campos.getValueAt(i, 3))) classe = t[1];
            o.campos.add(new Modelos.Campo((String) campos.getValueAt(i, 1), classe, String.valueOf(campos.getValueAt(i, 2)), Boolean.TRUE.equals(campos.getValueAt(i, 4))));
        }
        if (o.campos.isEmpty() && !Modelos.BRANCO.equals(o.modelo)) {
            JOptionPane.showMessageDialog(this, "Escolha ao menos um campo (cole o SELECT e clique em \"Ler campos do SELECT\", ou use + Campo).");
            return;
        }
        if (Modelos.GRUPO.equals(o.modelo) && (o.agrupar == null || o.agrupar.isEmpty())) { JOptionPane.showMessageDialog(this, "Escolha o campo para agrupar."); return; }
        resultado = Modelos.gerar(o);
        dispose();
    }
}
