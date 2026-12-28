package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.tree.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Estrutura do relatório: as seções, na ordem de impressão, com os elementos de cada uma
 * (e o que está dentro das molduras). Serve para achar e selecionar elementos escondidos
 * atrás de outros ou pequenos demais para clicar, e para mudar a ordem (frente e fundo).
 */
public class PainelEstrutura extends JPanel {

    private final Designer d;
    private final DefaultMutableTreeNode raiz = new DefaultMutableTreeNode("Relatório");
    private final JTree arvore = new JTree(raiz);
    private final JTextField filtro = new JTextField();
    private boolean sincronizando;

    public PainelEstrutura(Designer d) {
        super(new BorderLayout());
        this.d = d;
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(true);
        arvore.setRowHeight(22);
        arvore.setToolTipText("");
        arvore.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        arvore.setCellRenderer(new Renderizador());
        arvore.addTreeSelectionListener(e -> { if (!sincronizando) selecionarNaFolha(); });
        arvore.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && d.selecionado() != null && Relatorio.ehTexto(d.selecionado())) d.editarConteudo(d.selecionado());
            }
        });
        filtro.putClientProperty("JTextField.placeholderText", "Procurar (texto, campo, $F{...})");
        filtro.setToolTipText("Mostra só os elementos cujo texto ou expressão contém o que for digitado");
        filtro.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { atualizar(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { atualizar(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        JLabel titulo = new JLabel("Estrutura", Icones.de("design", 16), SwingConstants.LEFT);
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 13f));
        titulo.setBorder(new EmptyBorder(8, 8, 4, 8));
        JPanel topo = new JPanel(new BorderLayout(0, 4));
        topo.setBorder(new EmptyBorder(0, 6, 6, 6));
        topo.add(titulo, BorderLayout.NORTH);
        topo.add(filtro);
        add(topo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(arvore);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Tema.linha()));
        add(sp);
        JLabel dica = new JLabel("<html><div style='width:200px'>Clique para selecionar na folha (Ctrl+clique: vários). "
            + "Botão direito: trazer para a frente ou mandar para o fundo.</div></html>");
        dica.setForeground(Tema.textoSecundario());
        dica.setFont(dica.getFont().deriveFont(11f));
        dica.setBorder(new EmptyBorder(6, 8, 8, 8));
        add(dica, BorderLayout.SOUTH);
    }

    /** Nó da árvore: uma seção ou um elemento. */
    private static final class No {
        final Element el; final String texto, icone; final boolean secao;
        No(Element el, String texto, String icone, boolean secao) { this.el = el; this.texto = texto; this.icone = icone; this.secao = secao; }
        @Override public String toString() { return texto; }
    }

    /** Reconstrói a árvore (mantendo a seleção do designer). */
    public void atualizar() {
        Relatorio rel = d.relatorio();
        raiz.removeAllChildren();
        String f = filtro.getText().trim().toLowerCase();
        if (rel != null && rel.soXml() == null) {
            for (Faixa fx : rel.faixas()) {
                DefaultMutableTreeNode s = new DefaultMutableTreeNode(new No(fx.banda, fx.rotulo + "  ·  " + elementos(fx.banda).size(), "pagina", true));
                adicionar(s, fx.banda, f);
                if (f.isEmpty() || s.getChildCount() > 0) raiz.add(s);
            }
        }
        sincronizando = true;
        ((DefaultTreeModel) arvore.getModel()).reload();
        for (int i = 0; i < arvore.getRowCount(); i++) arvore.expandRow(i);
        sincronizando = false;
        sincronizar();
    }

    private void adicionar(DefaultMutableTreeNode pai, Element container, String filtro) {
        for (Element el : elementos(container)) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(new No(el, rotulo(el), icone(el), false));
            if (ehContainer(el)) adicionar(n, interior(el), filtro);
            for (Object[] c : celulasDe(el)) adicionar(n, (Element) c[0], filtro);
            if (filtro.isEmpty() || n.getChildCount() > 0 || textoDe(el).toLowerCase().contains(filtro)) pai.add(n);
        }
    }

    private static String textoDe(Element el) {
        String t = ehTexto(el) ? FormulaSimples.legivel(conteudo(el)) : tipo(el).equals("image") ? expressao(el, "imageExpression")
            : tipo(el).equals("subreport") ? expressao(el, "subreportExpression") : tipo(el).matches("barcode|qrcode") ? codigo(el) : "";
        return tipoAmigavel(el) + " " + t + " " + imprimirQuando(el);
    }

    private static String rotulo(Element el) {
        String t = ehTexto(el) ? FormulaSimples.legivel(conteudo(el)) : tipo(el).equals("image") ? expressao(el, "imageExpression")
            : tipo(el).equals("subreport") ? (arquivoSubrelatorio(el) != null ? arquivoSubrelatorio(el) : expressao(el, "subreportExpression"))
            : tipo(el).matches("barcode|qrcode") ? codigo(el)
            : tipo(el).matches("list|table") && execucao(el) != null ? tipoAmigavel(el) + " · " + execucao(el).getAttribute("subDataset")
            : tipo(el).equals("chart") ? tipoAmigavel(el) + " · " + expressaoDoGrafico(el, "titulo") : "";
        t = t.trim().replaceAll("\\s+", " ");
        if (t.length() > 40) t = t.substring(0, 39) + "…";
        return t.isEmpty() ? tipoAmigavel(el) : t;
    }

    private static String icone(Element el) {
        switch (tipo(el)) {
            case "staticText": return "texto";
            case "textField": return "campo";
            case "line": return "linha";
            case "ellipse": return "elipse";
            case "image": return "imagem";
            case "frame": return "moldura";
            case "list": return "lista";
            case "table": return "tabela";
            case "crosstab": return "cruzada";
            case "chart": return "grafico";
            case "subreport": return "subrelatorio";
            case "break": return "quebra";
            case "barcode": return "codigobarras";
            case "qrcode": return "qrcode";
            default: return "retangulo";
        }
    }

    private void selecionarNaFolha() {
        TreePath[] ps = arvore.getSelectionPaths();
        if (ps == null) return;
        List<Element> els = new ArrayList<>();
        Element banda = null;
        for (TreePath p : ps) {
            Object o = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
            if (!(o instanceof No)) continue;
            No n = (No) o;
            if (n.secao) banda = n.el; else els.add(n.el);
        }
        sincronizando = true;
        try {
            if (!els.isEmpty()) { d.selecionarVarios(els); d.mostrar(els.get(els.size() - 1)); }
            else if (banda != null) d.selecionarBanda(banda);
        } finally { sincronizando = false; }
    }

    /** Destaca na árvore o que está selecionado no designer. */
    public void sincronizar() {
        if (sincronizando) return;
        sincronizando = true;
        try {
            List<Element> sel = d.selecionados();
            List<TreePath> caminhos = new ArrayList<>();
            java.util.Enumeration<?> e = raiz.depthFirstEnumeration();
            while (e.hasMoreElements()) {
                DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
                if (n.getUserObject() instanceof No) {
                    No no = (No) n.getUserObject();
                    if (sel.contains(no.el) || (sel.isEmpty() && no.el == d.bandaSelecionada())) caminhos.add(new TreePath(n.getPath()));
                }
            }
            arvore.setSelectionPaths(caminhos.toArray(new TreePath[0]));
            if (!caminhos.isEmpty()) arvore.scrollPathToVisible(caminhos.get(caminhos.size() - 1));
        } finally { sincronizando = false; }
    }

    private void menu(MouseEvent e) {
        TreePath p = arvore.getPathForLocation(e.getX(), e.getY());
        if (p == null) return;
        if (!arvore.isPathSelected(p)) arvore.setSelectionPath(p);
        if (d.selecionados().isEmpty()) return;
        JPopupMenu m = new JPopupMenu();
        JMenuItem frente = new JMenuItem("Trazer para a frente"), fundo = new JMenuItem("Mandar para o fundo"),
            editar = new JMenuItem("Editar texto/expressão…"), excluir = new JMenuItem("Excluir");
        frente.addActionListener(a -> d.relatorio().ordem(d.selecionados(), true));
        fundo.addActionListener(a -> d.relatorio().ordem(d.selecionados(), false));
        editar.addActionListener(a -> d.editarConteudo(d.selecionado()));
        excluir.addActionListener(a -> d.excluirSelecionados());
        editar.setEnabled(d.selecionados().size() == 1);
        m.add(frente); m.add(fundo); m.addSeparator(); m.add(editar); m.add(excluir);
        m.show(arvore, e.getX(), e.getY());
    }

    private static final class Renderizador extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean folha, int row, boolean foco) {
            super.getTreeCellRendererComponent(t, v, sel, exp, folha, row, foco);
            Object o = ((DefaultMutableTreeNode) v).getUserObject();
            setFont(t.getFont());
            if (o instanceof No) {
                No n = (No) o;
                setIcon(Icones.de(n.icone, 14));
                if (n.secao) { setFont(getFont().deriveFont(Font.BOLD)); setToolTipText(null); }
                else {
                    Element re = reportElement(n.el);
                    String quando = imprimirQuando(n.el);
                    setToolTipText("<html>" + tipoAmigavel(n.el) + String.format(" · x %.1f mm, y %.1f mm", num(re, "x", 0) / Designer.MM, num(re, "y", 0) / Designer.MM)
                        + (quando.isEmpty() ? "" : "<br>Imprimir quando: " + quando.replace("<", "&lt;")) + "</html>");
                    if (!quando.isEmpty()) setText(n.texto + "  ⓘ");
                }
            }
            return this;
        }
    }
}
