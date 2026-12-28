package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.tree.*;
import org.w3c.dom.Element;

/** O mapa do relatório: de um item, tudo que ele usa e tudo que usa ele, da tabela do banco até o texto na folha. */
public class DialogoDependencias extends JDialog {

    private final Relatorio rel;
    private Dependencias mapa;
    private final DefaultMutableTreeNode raiz = new DefaultMutableTreeNode(), rUsa = new DefaultMutableTreeNode(), rUsado = new DefaultMutableTreeNode();
    private final JTree lista = new JTree(raiz), usa = new JTree(rUsa), usado = new JTree(rUsado);
    private final JTextField busca = new JTextField(14);
    private final JCheckBox semUso = new JCheckBox("Só o que nada usa");
    private final JLabel titulo = new JLabel(" "), resumo = new JLabel(" "), duvidas = new JLabel(" ");
    private final JButton ir = new JButton("Mostrar no relatório"), tirar = new JButton("Tirar do relatório…");
    private Dependencias.Item atual;

    public DialogoDependencias(Window dono, Relatorio rel, Element inicial, Consumer<Element> irPara) {
        super(dono, "Mapa de dependências", ModalityType.APPLICATION_MODAL);
        this.rel = rel;
        for (JTree t : new JTree[]{lista, usa, usado}) {
            t.setRootVisible(false);
            t.setShowsRootHandles(true);
            t.setRowHeight(22);
            t.setCellRenderer(new Renderizador());
            ToolTipManager.sharedInstance().registerComponent(t);
        }
        lista.addTreeSelectionListener(e -> { if (item(lista) != null) mostrar(item(lista)); });
        // dois cliques num vizinho andam pelo mapa
        for (JTree t : new JTree[]{usa, usado}) {
            t.setToggleClickCount(0);
            t.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && item(t) != null) selecionar(item(t)); } });
        }
        busca.putClientProperty("JTextField.placeholderText", "Procurar…");
        busca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { montarLista(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { montarLista(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { montarLista(); }
        });
        semUso.setToolTipText("Campos, parâmetros, fórmulas e totais que não aparecem em lugar nenhum");
        semUso.addActionListener(e -> montarLista());

        JPanel esq = new JPanel(new BorderLayout(0, 6)), topo = new JPanel(new BorderLayout(6, 0));
        topo.add(busca); topo.add(semUso, BorderLayout.EAST);
        esq.add(topo, BorderLayout.NORTH); esq.add(new JScrollPane(lista));
        esq.setPreferredSize(new Dimension(340, 460));
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 15f));
        resumo.setForeground(Tema.textoSecundario());
        JPanel cab = new JPanel(new GridLayout(0, 1, 0, 2));
        cab.add(titulo); cab.add(resumo);
        JPanel dois = new JPanel(new GridLayout(1, 2, 10, 0));
        dois.add(coluna("Depende de", usa)); dois.add(coluna("É usado por", usado));
        JPanel bot = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bot.add(ir); bot.add(tirar);
        JPanel dir = new JPanel(new BorderLayout(0, 8));
        dir.add(cab, BorderLayout.NORTH); dir.add(dois); dir.add(bot, BorderLayout.SOUTH);
        JSplitPane div = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir);
        div.setBorder(new EmptyBorder(10, 10, 6, 10));
        div.setDividerLocation(360);
        ir.addActionListener(e -> { Element el = atual.el; dispose(); irPara.accept(el); });
        tirar.addActionListener(e -> { if (DialogoRemover.remover(this, rel, mapa, atual)) recarregar(null); });
        JButton fechar = new JButton("Fechar");
        fechar.addActionListener(e -> dispose());
        JPanel sul = new JPanel(new BorderLayout()), sd = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        sd.add(fechar);
        duvidas.setForeground(new Color(0xB9770E));
        duvidas.setBorder(new EmptyBorder(0, 12, 0, 0));
        sul.add(duvidas); sul.add(sd, BorderLayout.EAST);
        add(div); add(sul, BorderLayout.SOUTH);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        recarregar(inicial);
        setSize(1060, 660);
        setLocationRelativeTo(dono);
    }

    private static JPanel coluna(String t, JTree a) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JLabel(t), BorderLayout.NORTH);
        p.add(new JScrollPane(a));
        return p;
    }

    private static Dependencias.Item item(JTree t) {
        TreePath p = t.getSelectionPath();
        return p != null && ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof Dependencias.Item i ? i : null;
    }

    private void recarregar(Element inicial) {
        mapa = new Dependencias(rel);
        duvidas.setText(mapa.duvidas.isEmpty() ? " " : "⚠ " + mapa.duvidas.get(0) + (mapa.duvidas.size() > 1 ? " (+" + (mapa.duvidas.size() - 1) + ")" : ""));
        duvidas.setToolTipText(mapa.duvidas.isEmpty() ? null : DialogoFormulas.html(String.join("\n", mapa.duvidas)));
        montarLista();
        Dependencias.Item i = inicial == null ? null : mapa.de(inicial);
        if (i == null && !mapa.itens.isEmpty()) i = mapa.itens.get(0);
        if (i != null) selecionar(i); else { ir.setEnabled(false); tirar.setEnabled(false); }
    }

    private void montarLista() {
        raiz.removeAllChildren();
        String b = FormulaSimples.semAcento(busca.getText().trim());
        List<Dependencias.Item> itens = semUso.isSelected() ? mapa.semUso() : mapa.itens;
        for (Dependencias.Tipo t : Dependencias.Tipo.values()) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(t);
            for (Dependencias.Item i : itens) if (i.tipo == t && FormulaSimples.semAcento(i.nome).contains(b)) n.add(new DefaultMutableTreeNode(i));
            if (n.getChildCount() > 0) raiz.add(n);
        }
        ((DefaultTreeModel) lista.getModel()).reload();
        for (int k = 0; k < lista.getRowCount(); k++) lista.expandRow(k);
    }

    private void selecionar(Dependencias.Item i) {
        for (Enumeration<?> e = raiz.depthFirstEnumeration(); e.hasMoreElements(); ) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
            if (n.getUserObject() == i) { TreePath p = new TreePath(n.getPath()); lista.setSelectionPath(p); DialogoFormulas.mostrarLinha(lista, p); return; }
        }
        mostrar(i);   // escondido pela busca
    }

    private void mostrar(Dependencias.Item i) {
        atual = i;
        String nome = emPortugues(i).replaceAll("\\s+", " ");
        titulo.setText(i.tipo.nome + ": " + (nome.length() > 70 ? nome.substring(0, 69) + "…" : nome));
        int n = Dependencias.alcance(i).size();
        resumo.setText(n == 0 ? "Nada no relatório usa este item." : "Mudar ou tirar este item afeta " + n + (n == 1 ? " outro." : " outros, direta ou indiretamente."));
        ramo(rUsa, i, true, new HashSet<>(Set.of(i)));
        ramo(rUsado, i, false, new HashSet<>(Set.of(i)));
        for (JTree t : new JTree[]{usa, usado}) {
            ((DefaultTreeModel) t.getModel()).reload();
            for (int k = 0; k < Math.min(200, t.getRowCount()); k++) t.expandRow(k);
        }
        ir.setEnabled(i.el != null && !i.el.getTagName().equals("sortField"));
        tirar.setEnabled(Set.of(Dependencias.Tipo.TABELA, Dependencias.Tipo.COLUNA, Dependencias.Tipo.CAMPO, Dependencias.Tipo.PARAMETRO, Dependencias.Tipo.FORMULA, Dependencias.Tipo.TOTAL).contains(i.tipo));
    }

    /** Cada item aparece aberto uma vez só: num relatório grande, repetir os ramos cresceria sem fim. */
    private static void ramo(DefaultMutableTreeNode n, Dependencias.Item i, boolean usa, Set<Dependencias.Item> vistos) {
        n.removeAllChildren();
        for (Dependencias.Item x : usa ? i.usa : i.usadoPor) {
            DefaultMutableTreeNode f = new DefaultMutableTreeNode(x);
            n.add(f);
            if (vistos.add(x)) ramo(f, x, usa, vistos);
        }
    }

    /** Uma condição do WHERE como na tela de condições; o que não é condição (ordem, agrupamento) fica como está. */
    static String emPortugues(Dependencias.Item i) {
        if (i.tipo != Dependencias.Tipo.CONDICAO || !(i.parte instanceof ConsultaSql.Parte p)) return i.nome;
        CondicoesSql c = CondicoesSql.de(p.texto());
        return i.nome.startsWith(p.texto().trim().replaceAll("\\s+", " ")) && c.raiz != null ? c.emPortugues() : i.nome;
    }

    private static final class Renderizador extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean folha, int r, boolean fo) {
            super.getTreeCellRendererComponent(t, v, s, ex, folha, r, fo);
            Object o = ((DefaultMutableTreeNode) v).getUserObject();
            setFont(t.getFont());
            setIcon(null);
            setToolTipText(null);
            if (o instanceof Dependencias.Tipo x) { setText(x.nome + " (" + ((DefaultMutableTreeNode) v).getChildCount() + ")"); setFont(t.getFont().deriveFont(Font.BOLD)); }
            else if (o instanceof Dependencias.Item i) {
                String nome = emPortugues(i).replaceAll("\\s+", " ");
                setText(nome.length() > 80 ? nome.substring(0, 79) + "…" : nome);
                setToolTipText(i.tipo == Dependencias.Tipo.CONDICAO ? "<html><pre>" + emPortugues(i).replace("<", "&lt;") + "</pre></html>" : i.tipo.nome + ": " + i.nome);
                setIcon(Icones.de(switch (i.tipo) { case TABELA -> "tabela"; case COLUNA, CONDICAO -> "dados"; case PARAMETRO -> "texto"; case CAMPO -> "campo"; case FILTRO -> "buscar";
                    case FORMULA -> "expressao"; case TOTAL -> "versoes"; case GRUPO -> "design"; case CONJUNTO -> "lista"; default -> "pagina"; }, 14));
            }
            return this;
        }
    }
}
