package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.tree.*;
import org.w3c.dom.Element;

/** Janela da comparação entre duas versões: lista das mudanças à esquerda, antes e depois à direita. */
public class DialogoComparacao extends JDialog {

    private final List<Comparacao.Mudanca> mudancas;
    private final JTree arvore;
    private final Detalhes modelo = new Detalhes();
    private final JTable tabela = new JTable(modelo);
    private final JTextArea antes = area(), depois = area();
    private final JButton irPara = new JButton("Ir para o elemento");
    private final Consumer<Element> aoIrPara;
    private Comparacao.Mudanca atual;

    public DialogoComparacao(Window dono, Relatorio relAntes, String nomeAntes, Relatorio relDepois, String nomeDepois, Consumer<Element> aoIrPara) {
        super(dono, "Comparar versões", ModalityType.MODELESS);
        this.aoIrPara = aoIrPara;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        mudancas = Comparacao.comparar(relAntes, relDepois);

        DefaultMutableTreeNode raiz = new DefaultMutableTreeNode("Mudanças");
        DefaultMutableTreeNode cat = null;
        for (Comparacao.Mudanca m : mudancas) {
            if (cat == null || !cat.getUserObject().equals(m.categoria)) { cat = new DefaultMutableTreeNode(m.categoria); raiz.add(cat); }
            cat.add(new DefaultMutableTreeNode(m));
        }
        arvore = new JTree(raiz);
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(true);
        arvore.setRowHeight(22);
        for (int i = 0; i < arvore.getRowCount(); i++) arvore.expandRow(i);
        arvore.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean folha, int row, boolean foco) {
                super.getTreeCellRendererComponent(t, v, sel, exp, folha, row, foco);
                Object o = ((DefaultMutableTreeNode) v).getUserObject();
                setIcon(null);
                if (o instanceof Comparacao.Mudanca) {
                    Comparacao.Mudanca m = (Comparacao.Mudanca) o;
                    String cor = m.tipo == Comparacao.Tipo.ADICIONADO ? "#2E8B57" : m.tipo == Comparacao.Tipo.REMOVIDO ? "#C0392B"
                        : m.tipo == Comparacao.Tipo.MOVIDO ? "#B9770E" : Tema.escuro() ? "#7FB2E5" : "#2F6FB2";
                    setText("<html><b><font color='" + cor + "'>" + m.tipo.simbolo + "</font></b> " + m.titulo.replace("<", "&lt;") + "</html>");
                    setToolTipText(m.tipo.rotulo + " · " + m.detalhes.size() + " propriedade(s)");
                } else {
                    long n = mudancas.stream().filter(x -> x.categoria.equals(o)).count();
                    setText("<html><b>" + o + "</b> <font color='gray'>(" + n + ")</font></html>");
                }
                return this;
            }
        });
        arvore.addTreeSelectionListener(e -> selecionar());
        arvore.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) irPara(); }
        });

        tabela.setRowHeight(22);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(170);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(260);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(260);
        tabela.getSelectionModel().addListSelectionListener(e -> linhaSelecionada());
        tabela.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foco, int r, int c) {
                String s = v == null ? "" : v.toString().replaceAll("\\s+", " ");
                super.getTableCellRendererComponent(t, s.isEmpty() && c > 0 ? "(vazio)" : s, sel, foco, r, c);
                if (!sel) setBackground(c == 1 ? (Tema.escuro() ? new Color(0x4A2E2C) : new Color(0xFDF1F0)) : c == 2 ? (Tema.escuro() ? new Color(0x26402F) : new Color(0xEEF8F1)) : t.getBackground());
                setForeground(s.isEmpty() && c > 0 ? Color.GRAY : sel ? t.getSelectionForeground() : t.getForeground());
                setToolTipText(s.length() > 40 ? "<html><div style='width:420px'>" + s.replace("<", "&lt;") + "</div></html>" : null);
                return this;
            }
        });

        JPanel valores = new JPanel(new GridLayout(1, 2, 6, 0));
        valores.add(comTitulo("Antes", new JScrollPane(antes)));
        valores.add(comTitulo("Depois", new JScrollPane(depois)));
        JSplitPane dir = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(tabela), valores);
        dir.setResizeWeight(0.55);
        JSplitPane div = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(arvore), dir);
        div.setDividerLocation(400);

        JLabel titulo = new JLabel("<html><b>" + Comparacao.resumo(mudancas) + "</b><br><font color='gray'>Antes: "
            + nomeAntes.replace("<", "&lt;") + " · Depois: " + nomeDepois.replace("<", "&lt;") + "</font></html>");
        titulo.setBorder(new EmptyBorder(8, 10, 8, 10));

        irPara.addActionListener(e -> irPara());
        irPara.setEnabled(false);
        JButton html = new JButton("Salvar relatório HTML…", Icones.de("salvar", 16));
        html.setToolTipText("Um arquivo com todas as mudanças, para anexar à homologação ou enviar por e-mail");
        html.addActionListener(e -> salvarHtml(nomeAntes, nomeDepois));
        JButton fechar = new JButton("Fechar");
        fechar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(irPara); botoes.add(html); botoes.add(fechar);

        add(titulo, BorderLayout.NORTH);
        add(div);
        add(botoes, BorderLayout.SOUTH);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1180, 720);
        setLocationRelativeTo(dono);
        if (!mudancas.isEmpty()) arvore.setSelectionRow(1);
    }

    private static JTextArea area() {
        JTextArea a = new JTextArea();
        a.setEditable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        return a;
    }

    private static JPanel comTitulo(String t, JComponent c) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        p.add(l, BorderLayout.NORTH);
        p.add(c);
        return p;
    }

    private void selecionar() {
        TreePath p = arvore.getSelectionPath();
        Object o = p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        atual = o instanceof Comparacao.Mudanca ? (Comparacao.Mudanca) o : null;
        modelo.fireTableDataChanged();
        if (atual != null && !atual.detalhes.isEmpty()) tabela.setRowSelectionInterval(0, 0);
        else { antes.setText(""); depois.setText(""); }
        irPara.setEnabled(atual != null && atual.alvo != null);
    }

    private void linhaSelecionada() {
        int r = tabela.getSelectedRow();
        if (atual == null || r < 0 || r >= atual.detalhes.size()) return;
        antes.setText(atual.detalhes.get(r)[1]); antes.setCaretPosition(0);
        depois.setText(atual.detalhes.get(r)[2]); depois.setCaretPosition(0);
    }

    private void irPara() {
        if (atual != null && atual.alvo != null) aoIrPara.accept(atual.alvo);
    }

    private void salvarHtml(String nomeAntes, String nomeDepois) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new java.io.File("comparacao-" + nomeDepois.replaceAll("[^A-Za-z0-9_.-]+", "_").replaceAll("\\.jrxml.*", "") + ".html"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Files.writeString(fc.getSelectedFile().toPath(), Comparacao.html(mudancas, nomeAntes, nomeDepois), StandardCharsets.UTF_8);
            if (Desktop.isDesktopSupported()) try { Desktop.getDesktop().browse(fc.getSelectedFile().toURI()); } catch (Exception ignorado) { }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar: " + Janela.explicar(e));
        }
    }

    public List<Comparacao.Mudanca> mudancas() { return mudancas; }

    private final class Detalhes extends AbstractTableModel {
        @Override public int getRowCount() { return atual == null ? 0 : atual.detalhes.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return new String[]{"Propriedade", "Antes", "Depois"}[c]; }
        @Override public Object getValueAt(int r, int c) { return atual.detalhes.get(r)[c]; }
    }
}
