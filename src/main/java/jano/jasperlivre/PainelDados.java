package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.tree.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/** Painel à esquerda: consulta SQL, campos, parâmetros e variáveis do relatório. */
public class PainelDados extends JPanel {

    private final Designer d;
    private final Consumer<String> mensagem;
    private final DefaultMutableTreeNode raiz = new DefaultMutableTreeNode("Dados");
    private final JTree arvore = new JTree(raiz);

    /** Nó folha da árvore. */
    private static final class Item {
        final String tipo, nome, classe; final Element el;
        Item(String tipo, String nome, String classe, Element el) { this.tipo = tipo; this.nome = nome; this.classe = classe; this.el = el; }
        String expressao() { return "$" + tipo.charAt(0) + "{" + nome + "}"; }
        @Override public String toString() { return nome; }
    }

    private Consumer<Element> abrirSubrelatorio = el -> { };

    /** O que fazer com dois cliques num sub-relatório da lista. */
    public void aoAbrirSubrelatorio(Consumer<Element> c) { abrirSubrelatorio = c; }

    public PainelDados(Designer d, Consumer<String> mensagem) {
        super(new BorderLayout());
        this.d = d;
        this.mensagem = mensagem;
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(true);
        arvore.setRowHeight(22);
        arvore.setToolTipText("");
        arvore.setCellRenderer(new Renderizador());
        arvore.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && !SwingUtilities.isRightMouseButton(e)) usarSelecionado();
            }
            @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
        });

        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.add(botao("SQL", "Editar a consulta SQL do relatório", this::editarConsulta));
        tb.add(botao("+ Campo", "Criar um campo (coluna retornada pela consulta)", () -> novoDado("field")));
        tb.add(botao("+ Parâmetro", "Criar um parâmetro (valor informado ao rodar o relatório)", () -> novoDado("parameter")));

        JLabel dica = new JLabel("<html><div style='width:200px;color:#5F6B78'>Dois cliques num <b>campo</b> criam a coluna no relatório. "
            + "Em parâmetros e variáveis, dois cliques e depois um clique na folha.</div></html>");
        dica.setFont(dica.getFont().deriveFont(11f));
        dica.setBorder(new EmptyBorder(6, 8, 8, 8));

        JLabel titulo = new JLabel("Dados do relatório", Icones.de("dados", 16), SwingConstants.LEFT);
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 13f));
        titulo.setBorder(new EmptyBorder(8, 8, 4, 8));
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(titulo, BorderLayout.NORTH);
        topo.add(tb, BorderLayout.SOUTH);
        add(topo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(arvore);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(0xDDE2E7)));
        add(sp);
        add(dica, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(230, 400));
    }

    private static JButton botao(String rotulo, String dica, Runnable r) {
        JButton b = new JButton(rotulo);
        b.setToolTipText(dica);
        b.addActionListener(e -> r.run());
        return b;
    }

    /** Reconstrói a árvore a partir do relatório, preservando os grupos abertos. */
    public void atualizar() {
        Relatorio rel = d.relatorio();
        raiz.removeAllChildren();
        if (rel != null) {
            DefaultMutableTreeNode sql = new DefaultMutableTreeNode(new Item("SQL", rel.consulta().isBlank() ? "Consulta SQL (vazia)" : "Consulta SQL", "", null));
            raiz.add(sql);
            grupo("Campos", "field", rel.campos());
            grupo("Parâmetros", "parameter", rel.parametros());
            grupo("Variáveis", "variable", rel.variaveis());
            List<Element> subs = rel.subrelatorios();
            if (!subs.isEmpty()) {
                DefaultMutableTreeNode g = new DefaultMutableTreeNode("Sub-relatórios (" + subs.size() + ")");
                for (Element s : subs) {
                    String arq = arquivoSubrelatorio(s);
                    g.add(new DefaultMutableTreeNode(new Item("S", arq != null ? arq : expressao(s, "subreportExpression"), "", s)));
                }
                raiz.add(g);
            }
        }
        ((DefaultTreeModel) arvore.getModel()).reload();
        for (int i = 0; i < arvore.getRowCount(); i++) arvore.expandRow(i);
    }

    private void grupo(String titulo, String tipo, List<Element> itens) {
        DefaultMutableTreeNode g = new DefaultMutableTreeNode(titulo + " (" + itens.size() + ")");
        for (Element e : itens) {
            String prefixo = tipo.equals("field") ? "F" : tipo.equals("parameter") ? "P" : "V";
            g.add(new DefaultMutableTreeNode(new Item(prefixo, e.getAttribute("name"), e.getAttribute("class"), e)));
        }
        raiz.add(g);
    }

    private Item selecionado() {
        TreePath p = arvore.getSelectionPath();
        if (p == null) return null;
        Object o = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        return o instanceof Item ? (Item) o : null;
    }

    /** Expressão do item selecionado (usada ao criar um campo com a ferramenta). */
    public String expressaoSelecionada() {
        Item i = selecionado();
        if (i != null && !i.tipo.equals("SQL") && !i.tipo.equals("S")) return i.expressao();
        Relatorio rel = d.relatorio();
        if (rel != null && !rel.campos().isEmpty()) return "$F{" + rel.campos().get(0).getAttribute("name") + "}";
        return "\"Expressão\"";
    }

    private void usarSelecionado() {
        Item i = selecionado();
        if (i == null) return;
        if (i.tipo.equals("SQL")) { editarConsulta(); return; }
        if (i.tipo.equals("S")) { d.selecionar(i.el); abrirSubrelatorio.accept(i.el); return; }
        if (i.tipo.equals("F")) { inserirColuna(i.nome); return; }
        d.setFerramenta("campo");
        mensagem.accept("Clique na folha onde o " + (i.tipo.equals("P") ? "parâmetro" : "variável") + " " + i.nome + " deve aparecer.");
    }

    private void menu(MouseEvent e) {
        TreePath p = arvore.getPathForLocation(e.getX(), e.getY());
        if (p == null) return;
        arvore.setSelectionPath(p);
        Item i = selecionado();
        if (i == null || i.tipo.equals("SQL")) return;
        JPopupMenu m = new JPopupMenu();
        if (i.tipo.equals("S")) {
            JMenuItem abrir = new JMenuItem("Abrir sub-relatório");
            abrir.addActionListener(a -> { d.selecionar(i.el); abrirSubrelatorio.accept(i.el); });
            JMenuItem mostrar = new JMenuItem("Selecionar na folha");
            mostrar.addActionListener(a -> d.selecionar(i.el));
            m.add(abrir); m.add(mostrar);
            m.show(arvore, e.getX(), e.getY());
            return;
        }
        if (i.tipo.equals("F")) {
            JMenuItem col = new JMenuItem("Criar coluna no detalhe");
            col.addActionListener(a -> inserirColuna(i.nome));
            m.add(col);
        }
        JMenuItem pos = new JMenuItem("Posicionar manualmente na folha");
        pos.addActionListener(a -> { d.setFerramenta("campo"); mensagem.accept("Clique na folha para posicionar " + i.expressao()); });
        m.add(pos);
        JMenuItem copiar = new JMenuItem("Copiar expressão " + i.expressao());
        copiar.addActionListener(a -> Toolkit.getDefaultToolkit().getSystemClipboard()
            .setContents(new java.awt.datatransfer.StringSelection(i.expressao()), null));
        m.add(copiar);
        if (!i.tipo.equals("V")) {
            m.addSeparator();
            JMenuItem rem = new JMenuItem("Excluir");
            rem.addActionListener(a -> {
                if (JOptionPane.showConfirmDialog(this, "Excluir " + i.nome + "? Expressões que usam " + i.expressao()
                    + " deixarão de compilar.", "Excluir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) d.relatorio().removerDado(i.el);
            });
            m.add(rem);
        }
        m.show(arvore, e.getX(), e.getY());
    }

    /** Cria o campo no detalhe e o título correspondente no cabeçalho da coluna, ao lado dos já existentes. */
    private void inserirColuna(String nome) {
        Relatorio rel = d.relatorio();
        if (!rel.temSecao("detail")) rel.criarSecao("detail", 22);
        Element det = rel.bandaDaSecao("detail");
        int x = 0, y = 0, larg = 100;
        for (Element el : elementos(det)) { Element re = reportElement(el); x = Math.max(x, num(re, "x", 0) + num(re, "width", 0)); }
        if (x > 0) x += 5;
        if (x + larg > rel.larguraColuna()) { x = 0; y = alturaMinima(det) + 2; }
        Element tf = rel.novoElemento(det, "textField", x, y, larg, 20, "$F{" + nome + "}");
        Element cab = rel.bandaDaSecao("columnHeader");
        if (cab != null && y == 0) {
            Element st = rel.novoElemento(cab, "staticText", x, Math.max(0, altura(cab) - 22), larg, 20, nome);
            rel.definirFonte(st, "isBold", "true");
        }
        d.selecionar(tf);
        mensagem.accept("Coluna " + nome + " criada no Detalhe.");
    }

    private void novoDado(String tag) {
        boolean campo = tag.equals("field");
        JTextField nome = new JTextField(16), descricao = new JTextField(16);
        JComboBox<String> tipo = new JComboBox<>();
        for (String[] t : TIPOS_JAVA) tipo.addItem(t[1] + "  (" + t[0] + ")");
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.add(new JLabel(campo ? "Nome (igual ao nome da coluna na consulta):" : "Nome do parâmetro:"));
        p.add(nome);
        p.add(new JLabel("Tipo:")); p.add(tipo);
        p.add(new JLabel("Descrição (opcional):")); p.add(descricao);
        SwingUtilities.invokeLater(nome::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(this, p, campo ? "Novo campo" : "Novo parâmetro", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String n = nome.getText().trim();
        if (!n.matches("[A-Za-z_][A-Za-z0-9_]*")) { JOptionPane.showMessageDialog(this, "Use apenas letras, números e _ (sem espaços)."); return; }
        if (d.relatorio().existe(tag, n)) { JOptionPane.showMessageDialog(this, "Já existe um item com esse nome."); return; }
        d.relatorio().novoDado(tag, n, TIPOS_JAVA[tipo.getSelectedIndex()][0], descricao.getText());
    }

    private void editarConsulta() {
        Relatorio rel = d.relatorio();
        JTextArea sql = new JTextArea(rel.consulta(), 16, 70);
        sql.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        sql.setTabSize(4);
        JButton detectar = new JButton("Criar campos a partir do SELECT");
        detectar.setToolTipText("Lê a lista de colunas do SELECT e cria os campos que ainda não existem (tipo Texto).");
        detectar.addActionListener(e -> {
            List<String> cols = colunasDoSelect(sql.getText());
            cols.removeIf(c -> rel.existe("field", c));
            if (cols.isEmpty()) { JOptionPane.showMessageDialog(sql, "Nenhuma coluna nova encontrada."); return; }
            if (JOptionPane.showConfirmDialog(sql, "Criar os campos:\n" + String.join(", ", cols) + "\n\nTodos serão do tipo Texto; "
                + "ajuste o tipo depois, se necessário.", "Criar campos", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION)
                for (String c : cols) rel.novoDado("field", c, "java.lang.String", null);
        });
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel("<html>Consulta executada no banco quando o relatório roda. Use <code>$P{NOME}</code> para parâmetros "
            + "(ex.: <code>WHERE empresa = $P{EMPRESA}</code>).<br>A conexão com o banco é fornecida pelo sistema que executa o relatório.</html>"),
            BorderLayout.NORTH);
        p.add(new JScrollPane(sql));
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)); sul.add(detectar);
        p.add(sul, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, p, "Consulta SQL", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION
            && !sql.getText().equals(rel.consulta())) rel.definirConsulta(sql.getText());
    }

    private static final class Renderizador extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean folha, int row, boolean foco) {
            super.getTreeCellRendererComponent(t, v, sel, exp, folha, row, foco);
            Object o = ((DefaultMutableTreeNode) v).getUserObject();
            setFont(t.getFont());
            if (o instanceof Item) {
                Item i = (Item) o;
                setIcon(Icones.de(i.tipo.equals("SQL") ? "dados" : i.tipo.equals("S") ? "pagina" : i.tipo.equals("F") ? "campo" : i.tipo.equals("P") ? "texto" : "versoes", 14));
                if (i.tipo.equals("S")) {
                    setText(i.nome);
                    setToolTipText("Dois cliques para abrir o sub-relatório · " + expressao(i.el, "subreportExpression"));
                    return this;
                }
                String tipo = i.classe.isEmpty() ? "" : i.classe.substring(i.classe.lastIndexOf('.') + 1);
                setText(i.tipo.equals("SQL") ? i.nome : "<html>" + i.nome + " <font color='#8792A0'>" + tipo + "</font></html>");
                setToolTipText(i.tipo.equals("SQL") ? "Dois cliques para editar a consulta" : i.expressao() + " · " + i.classe);
            } else {
                setFont(getFont().deriveFont(Font.BOLD));
                setIcon(null);
                setToolTipText(null);
            }
            return this;
        }
    }
}
