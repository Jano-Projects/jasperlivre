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

    private Consumer<Object> formulas = t -> { };
    private Consumer<Boolean> tabelas = x -> { };
    private Consumer<Element> mapa = e -> { };

    /** Como abrir as janelas de fórmulas (com o tipo da nova ou o elemento a abrir), de tabelas e do mapa de dependências. */
    void aoAbrirJanelas(Consumer<Object> formulas, Consumer<Boolean> tabelas, Consumer<Element> mapa) { this.formulas = formulas; this.tabelas = tabelas; this.mapa = mapa; }

    /** Deixa a ferramenta pronta para pôr o campo, parâmetro ou variável na folha com um clique. */
    void posicionar(Element el) {
        atualizar();
        for (java.util.Enumeration<?> e = raiz.depthFirstEnumeration(); e.hasMoreElements(); ) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
            if (n.getUserObject() instanceof Item i && i.el == el) {
                arvore.setSelectionPath(new TreePath(n.getPath()));
                d.setFerramenta("campo");
                mensagem.accept("Clique na folha onde " + i.nome + " deve aparecer.");
                return;
            }
        }
    }

    public PainelDados(Designer d, Consumer<String> mensagem) {
        super(new BorderLayout());
        this.d = d;
        this.mensagem = mensagem;
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(true);
        arvore.setRowHeight(22);
        arvore.setToolTipText("");
        arvore.setCellRenderer(new Renderizador());
        arvore.getInputMap().put(KeyStroke.getKeyStroke("F2"), "editar");
        arvore.getActionMap().put("editar", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { Item i = selecionado(); if (i != null) editar(i); }
        });
        arvore.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "excluir");
        arvore.getActionMap().put("excluir", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { Item i = selecionado(); if (i != null) excluir(i); }
        });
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
        JButton novo = botao("+ Novo ▾", "Criar fórmula, total, campo, parâmetro, grupo ou estilo", () -> { });
        novo.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            m.add(itemMenu("Fórmula…", "expressao", () -> formulas.accept(Formulas.Tipo.VALOR)));
            m.add(itemMenu("Total (soma, contagem…)…", "versoes", () -> formulas.accept(Formulas.Tipo.TOTAL)));
            m.add(itemMenu("Filtro do relatório…", "buscar", () -> formulas.accept(Formulas.Tipo.FILTRO)));
            m.addSeparator();
            m.add(itemMenu("Tabela ou campo da consulta…", "tabela", () -> tabelas.accept(false)));
            m.add(itemMenu("Condição da consulta (quais linhas vêm)…", "buscar", () -> tabelas.accept(true)));
            m.add(itemMenu("Campo avulso…", "campo", () -> novoDado("field")));
            m.add(itemMenu("Parâmetro…", "texto", () -> novoDado("parameter")));
            m.add(itemMenu("Variável (todas as opções)…", "versoes", () -> editarVariavel(null)));
            m.add(itemMenu("Grupo…", "design", () -> novoGrupo()));
            m.add(itemMenu("Estilo…", "tema", () -> novoEstilo()));
            m.addSeparator();
            m.add(itemMenu("Conjunto de dados (para listas)…", "lista", () -> editarConjunto(null)));
            m.show(novo, 0, novo.getHeight());
        });
        tb.add(novo);
        tb.add(botao("Editar", "Editar o item selecionado (F2)", () -> { Item i = selecionado(); if (i != null) editar(i); }));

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
            List<CondicoesSql.No> conds = new CondicoesSql(new ConsultaSql(rel.consulta())).folhas();
            if (!conds.isEmpty()) {
                DefaultMutableTreeNode gc = new DefaultMutableTreeNode("Condições da consulta (" + conds.size() + ")");
                for (CondicoesSql.No n : conds) { String t = CondicoesSql.frase(n); gc.add(new DefaultMutableTreeNode(new Item("COND", t.length() > 80 ? t.substring(0, 79) + "…" : t, "", null))); }
                raiz.add(gc);
            }
            String filtro = expressao(rel.raiz(), "filterExpression");
            if (!filtro.isBlank()) raiz.add(new DefaultMutableTreeNode(new Item("FILTRO", "Filtro do relatório: " + FormulaSimples.legivel(filtro).replaceAll("\\s+", " "), "", null)));
            grupo("Campos", "field", rel.campos());
            grupo("Parâmetros", "parameter", rel.parametros());
            grupo("Fórmulas", "variable", rel.variaveis().stream().filter(Formulas::ehFormula).toList());
            grupo("Totais e variáveis", "variable", rel.variaveis().stream().filter(v -> !Formulas.ehFormula(v)).toList());
            grupo("Grupos", "group", rel.grupos());
            grupo("Estilos", "style", rel.estilos());
            List<Element> conjs = rel.conjuntos();
            if (!conjs.isEmpty()) {
                DefaultMutableTreeNode g = new DefaultMutableTreeNode("Conjuntos de dados (" + conjs.size() + ")");
                for (Element c : conjs) {
                    int nl = rel.listasDoConjunto(c.getAttribute("name")).size();
                    g.add(new DefaultMutableTreeNode(new Item("D", c.getAttribute("name"),
                        filhos(c, "field").size() + " campo(s)" + (nl > 0 ? " · usado em " + nl + " elemento(s)" : ""), c)));
                }
                raiz.add(g);
            }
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
            String prefixo = tipo.equals("field") ? "F" : tipo.equals("parameter") ? "P" : tipo.equals("variable") ? "V" : tipo.equals("group") ? "G" : "E";
            String classe = tipo.equals("group") ? "" : tipo.equals("style") ? ("true".equals(e.getAttribute("isDefault")) ? "padrão" : "")
                : e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class");
            if (tipo.equals("variable") && !e.getAttribute("calculation").isEmpty() && !e.getAttribute("calculation").equals("Nothing"))
                classe = classe + " · " + nomeDe(CALCULOS, e.getAttribute("calculation")).toLowerCase();
            g.add(new DefaultMutableTreeNode(new Item(prefixo, e.getAttribute("name"), classe, e)));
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
        if (i != null && "FPV".contains(i.tipo)) return i.expressao();
        Relatorio rel = d.relatorio();
        if (rel != null && !rel.campos().isEmpty()) return "$F{" + rel.campos().get(0).getAttribute("name") + "}";
        return "\"Expressão\"";
    }

    private void usarSelecionado() {
        Item i = selecionado();
        if (i == null) return;
        if (i.tipo.equals("SQL")) { editarConsulta(); return; }
        if (i.tipo.equals("FILTRO")) { formulas.accept(Formulas.Tipo.FILTRO); return; }
        if (i.tipo.equals("COND")) { tabelas.accept(true); return; }
        if (i.tipo.equals("S")) { d.selecionar(i.el); abrirSubrelatorio.accept(i.el); return; }
        if (i.tipo.equals("G") || i.tipo.equals("E") || i.tipo.equals("D")) { editar(i); return; }
        if (i.tipo.equals("F")) { inserirColuna(i.nome); return; }
        d.setFerramenta("campo");
        mensagem.accept("Clique na folha onde o " + (i.tipo.equals("P") ? "parâmetro" : "variável") + " " + i.nome + " deve aparecer.");
    }

    private void menu(MouseEvent e) {
        TreePath p = arvore.getPathForLocation(e.getX(), e.getY());
        if (p == null) return;
        arvore.setSelectionPath(p);
        Item i = selecionado();
        if (i == null || i.tipo.equals("SQL") || i.tipo.equals("FILTRO") || i.tipo.equals("COND")) return;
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
        m.add(itemMenu("Editar…", null, () -> editar(i)));
        if (i.tipo.equals("G")) {
            List<Element> gs = d.relatorio().grupos();
            JMenuItem fora = itemMenu("Mover para fora (agrupa antes)", null, () -> d.relatorio().moverGrupo(i.el, -1));
            JMenuItem dentro = itemMenu("Mover para dentro", null, () -> d.relatorio().moverGrupo(i.el, 1));
            fora.setEnabled(gs.indexOf(i.el) > 0); dentro.setEnabled(gs.indexOf(i.el) < gs.size() - 1);
            m.add(fora); m.add(dentro);
        }
        if (i.tipo.equals("E")) {
            m.add(itemMenu("Aplicar aos elementos selecionados", null, () -> {
                if (d.selecionados().isEmpty()) mensagem.accept("Selecione um ou mais elementos na folha antes.");
                else d.relatorio().aplicarEstilo(d.selecionados(), i.nome);
            }));
        }
        if (i.tipo.equals("V")) m.add(itemMenu("Todas as opções da variável…", null, () -> editarVariavel(i.el)));
        if ("FPVG".contains(i.tipo)) m.add(itemMenu("Quem usa? (mapa de dependências)", null, () -> mapa.accept(i.el)));
        if (i.tipo.equals("F")) m.add(itemMenu("Criar coluna no detalhe", null, () -> inserirColuna(i.nome)));
        if ("FPV".contains(i.tipo)) {
            m.add(itemMenu("Posicionar manualmente na folha", null, () -> { d.setFerramenta("campo"); mensagem.accept("Clique na folha para posicionar " + i.expressao()); }));
            m.add(itemMenu("Copiar expressão " + i.expressao(), null, () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(i.expressao()), null)));
        }
        m.addSeparator();
        m.add(itemMenu("Excluir", null, () -> excluir(i)));
        m.show(arvore, e.getX(), e.getY());
    }

    private static JMenuItem itemMenu(String rotulo, String icone, Runnable r) {
        JMenuItem it = new JMenuItem(rotulo, icone == null ? null : Icones.de(icone, 16));
        it.addActionListener(a -> r.run());
        return it;
    }

    static String nomeDe(String[][] opcoes, String valor) {
        for (String[] o : opcoes) if (o[0].equals(valor)) return o[1];
        return valor;
    }

    /** Abre a edição certa para o item da árvore. */
    private void editar(Item i) {
        switch (i.tipo) {
            case "SQL": editarConsulta(); break;
            case "FILTRO": formulas.accept(Formulas.Tipo.FILTRO); break;
            case "COND": tabelas.accept(true); break;
            case "S": d.selecionar(i.el); abrirSubrelatorio.accept(i.el); break;
            case "F": case "P": editarDado(i.el); break;
            case "V": formulas.accept(i.el); break;
            case "G": editarGrupo(i.el); break;
            case "E": editarEstilo(i.el); break;
            case "D": editarConjunto(i.el); break;
            default: break;
        }
    }

    /** Edição chamada de fora (ex.: ao clicar num problema da conferência). */
    public void editarItem(Element el) {
        switch (el.getTagName()) {
            case "field": case "parameter": editarDado(el); break;
            case "variable": case "filterExpression": formulas.accept(el); break;
            case "group": editarGrupo(el); break;
            case "style": editarEstilo(el); break;
            case "subDataset": editarConjunto(el); break;
            default: break;
        }
    }

    private void excluir(Item i) {
        Relatorio rel = d.relatorio();
        switch (i.tipo) {
            case "F": case "P": case "V": {
                Dependencias mapa = new Dependencias(rel);
                DialogoRemover.remover(this, rel, mapa, mapa.de(i.el));
                break;
            }
            case "G": {
                List<String> dep = rel.dependentesDoGrupo(i.el);
                int els = 0;
                for (String t : new String[]{"groupHeader", "groupFooter"})
                    for (Element b : filhos(filho(i.el, t), "band")) els += elementos(b).size();
                String msg = "Excluir o grupo " + i.nome + "?" + (els > 0 ? "\nO cabeçalho e o rodapé do grupo têm " + els + " elemento(s), que serão apagados." : "")
                    + (dep.isEmpty() ? "" : "\nUsam o grupo: " + String.join(", ", dep) + " (passam a valer para o relatório inteiro).");
                if (JOptionPane.showConfirmDialog(this, msg, "Excluir grupo", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) rel.excluirGrupo(i.el);
                break;
            }
            case "D": {
                int listas = rel.listasDoConjunto(i.nome).size();
                if (listas > 0) {
                    JOptionPane.showMessageDialog(this, listas + " elemento(s) (listas, tabelas ou gráficos) usam o conjunto " + i.nome
                        + ". Exclua-os ou ligue-os a outro conjunto antes.", "Excluir conjunto", JOptionPane.INFORMATION_MESSAGE);
                    break;
                }
                if (JOptionPane.showConfirmDialog(this, "Excluir o conjunto de dados " + i.nome + " (consulta, campos e variáveis dele)?",
                    "Excluir conjunto", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) rel.excluirConjunto(i.el);
                break;
            }
            case "E": {
                int usos = rel.usosDoEstilo(i.nome).size();
                if (JOptionPane.showConfirmDialog(this, "Excluir o estilo " + i.nome + "?" + (usos > 0 ? "\n" + usos + " elemento(s) usam o estilo e voltarão à aparência padrão." : ""),
                    "Excluir estilo", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) rel.excluirEstilo(i.el);
                break;
            }
            default: break;
        }
    }

    // ------------------------------------------------------------------ formulários

    /** Formulário simples: rótulo em cima, campo embaixo. */
    private static final class Formulario extends JPanel {
        private int linha;
        Formulario() { super(new GridBagLayout()); }
        Formulario campo(String rotulo, JComponent c) {
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0; g.gridy = linha++; g.anchor = GridBagConstraints.WEST; g.insets = new Insets(6, 0, 2, 0);
            if (rotulo != null) add(new JLabel(rotulo), g);
            g.gridy = linha++; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; g.insets = new Insets(0, 0, 2, 0);
            add(c, g);
            return this;
        }
        Formulario dica(String texto) {
            JLabel l = new JLabel("<html><div style='width:380px'>" + texto + "</div></html>");
            l.setForeground(Tema.textoSecundario());
            l.setFont(l.getFont().deriveFont(11.5f));
            return campo(null, l);
        }
    }

    private boolean confirmar(JComponent p, String titulo) {
        return JOptionPane.showConfirmDialog(this, p, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }

    /** Combo de tipos Java (editável, para outros tipos). */
    private static JComboBox<String> comboTipo(String atual) {
        JComboBox<String> c = new JComboBox<>();
        c.setEditable(true);
        for (String[] t : TIPOS_JAVA) c.addItem(t[0]);
        c.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                for (String[] t : TIPOS_JAVA) if (t[0].equals(v)) setText(t[1] + "  (" + t[0] + ")");
                return this;
            }
        });
        c.setSelectedItem(atual == null || atual.isEmpty() ? "java.lang.String" : atual);
        return c;
    }

    /** Campo de expressão com o botão fx. */
    private JComponent campoExpressao(JTextArea ta, String titulo) { return campoExpressao(ta, titulo, null); }

    /** Campo de expressão avaliada num conjunto de dados (null = o principal). */
    private JComponent campoExpressao(JTextArea ta, String titulo, Element conjunto) {
        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        ta.setLineWrap(true);
        JButton fx = new JButton(Icones.de("expressao", 16));
        fx.setToolTipText("Abrir o assistente de expressões");
        fx.addActionListener(e -> {
            String novo = DialogoExpressao.editar(this, d.relatorio(), conjunto, titulo, ta.getText(), null);
            if (novo != null) ta.setText(novo);
        });
        JPanel p = new JPanel(new BorderLayout(4, 0));
        JScrollPane sp = new JScrollPane(ta);
        sp.setPreferredSize(new Dimension(380, 54));
        p.add(sp); p.add(fx, BorderLayout.EAST);
        return p;
    }

    private static boolean nomeValido(Component dono, String n) {
        if (n.matches("[A-Za-z_][A-Za-z0-9_]*")) return true;
        JOptionPane.showMessageDialog(dono, "Use apenas letras, números e _ (sem espaços e sem acentos), começando por letra.");
        return false;
    }

    /** Campo ou parâmetro: nome, tipo, descrição e, no parâmetro, valor padrão e se é pedido. */
    private void editarDado(Element el) {
        Relatorio rel = d.relatorio();
        boolean campo = el.getTagName().equals("field");
        String velho = el.getAttribute("name");
        JTextField nome = new JTextField(velho, 24);
        JComboBox<String> tipo = comboTipo(el.getAttribute("class"));
        JTextField descricao = new JTextField(expressao(el, campo ? "fieldDescription" : "parameterDescription"), 24);
        JTextArea padrao = new JTextArea(expressao(el, "defaultValueExpression"), 2, 30);
        JCheckBox pedir = new JCheckBox("Pedir ao usuário ao rodar o relatório", !"false".equals(el.getAttribute("isForPrompting")));
        Formulario f = new Formulario().campo("Nome", nome).campo("Tipo", tipo).campo("Descrição (opcional)", descricao);
        if (campo) f.dica("O nome do campo precisa ser igual ao nome (ou apelido) da coluna no SELECT. Ao renomear, as expressões que usam o campo são atualizadas.");
        else f.campo("Valor padrão (quando o sistema não informar)", campoExpressao(padrao, "Valor padrão de " + velho, (Element) el.getParentNode())).campo(null, pedir)
              .dica("Ex. de valor padrão: \"\" (texto vazio), 0, new java.util.Date(). Ao renomear, as expressões e a consulta SQL são atualizadas.");
        if (!confirmar(f, (campo ? "Campo " : "Parâmetro ") + velho)) return;
        String n = nome.getText().trim();
        if (!nomeValido(this, n)) return;
        if (!n.equals(velho) && Relatorio.existe((Element) el.getParentNode(), el.getTagName(), n)) { JOptionPane.showMessageDialog(this, "Já existe um item com esse nome."); return; }
        String cls = String.valueOf(tipo.getSelectedItem()).trim();
        if (campo) rel.editarCampo(el, cls, descricao.getText().trim());
        else rel.editarParametro(el, cls, descricao.getText().trim(), padrao.getText().trim(), pedir.isSelected());
        if (!n.equals(velho)) rel.renomear(el, n);
    }

    /** Nova variável (v == null) ou edição. */
    private void editarVariavel(Element v) {
        editarVariavel(v == null ? d.relatorio().raiz() : (Element) v.getParentNode(), v);
    }

    /** Nova variável (v == null) ou edição, no conjunto indicado (raiz ou subDataset). */
    private void editarVariavel(Element conjunto, Element v) {
        Relatorio rel = d.relatorio();
        boolean principal = conjunto == rel.raiz();
        boolean nova = v == null;
        String velho = nova ? "" : v.getAttribute("name");
        JTextField nome = new JTextField(nova ? "TOTAL" : velho, 24);
        JComboBox<String> tipo = comboTipo(nova ? "java.math.BigDecimal" : v.getAttribute("class"));
        JComboBox<String> calculo = new JComboBox<>();
        for (String[] c : CALCULOS) calculo.addItem(c[1]);
        String calcAtual = nova ? "Sum" : v.getAttribute("calculation").isEmpty() ? "Nothing" : v.getAttribute("calculation");
        for (int i = 0; i < CALCULOS.length; i++) if (CALCULOS[i][0].equals(calcAtual)) calculo.setSelectedIndex(i);
        JComboBox<String> reinicio = new JComboBox<>();
        List<Element> gs = filhos(conjunto, "group");
        List<String[]> opcoes = new java.util.ArrayList<>();
        for (String[] r : REINICIOS) {
            if (!principal && r[0].matches("Page|Column")) continue;   // conjuntos de dados não têm páginas nem colunas
            if (r[0].equals("Group")) for (Element g : gs) opcoes.add(new String[]{"Group", "A cada grupo " + g.getAttribute("name"), g.getAttribute("name")});
            else opcoes.add(new String[]{r[0], r[1], null});
        }
        String resetAtual = nova || v.getAttribute("resetType").isEmpty() ? "Report" : v.getAttribute("resetType");
        for (int i = 0; i < opcoes.size(); i++) {
            reinicio.addItem(opcoes.get(i)[1]);
            if (opcoes.get(i)[0].equals(resetAtual) && (!resetAtual.equals("Group") || opcoes.get(i)[2].equals(v.getAttribute("resetGroup")))) reinicio.setSelectedIndex(i);
        }
        String exprInicial = nova ? (filhos(conjunto, "field").stream().filter(c -> c.getAttribute("class").matches(".*(BigDecimal|Double|Integer|Long)"))
            .map(c -> "$F{" + c.getAttribute("name") + "}").findFirst().orElse("")) : expressao(v, "variableExpression");
        JTextArea expr = new JTextArea(exprInicial, 2, 30), inicial = new JTextArea(nova ? "" : expressao(v, "initialValueExpression"), 1, 30);
        Formulario f = new Formulario().campo("Nome", nome).campo("Tipo do resultado", tipo).campo("Cálculo", calculo)
            .campo("Volta a zero", reinicio).campo("Expressão (o que somar, contar…)", campoExpressao(expr, "Expressão da variável", conjunto))
            .campo("Valor inicial (opcional)", campoExpressao(inicial, "Valor inicial da variável", conjunto))
            .dica("Ex.: soma de $F{VALOR} (BigDecimal) que volta a zero a cada grupo = subtotal; que nunca volta = total geral. "
                + "Contagem conta as linhas em que a expressão não é nula. Use na folha como $V{NOME}.");
        if (!confirmar(f, (nova ? "Nova variável" : "Variável " + velho) + (principal ? "" : " · conjunto " + conjunto.getAttribute("name")))) return;
        String n = nome.getText().trim();
        if (!nomeValido(this, n)) return;
        if (!n.equals(velho) && Relatorio.existe(conjunto, "variable", n)) { JOptionPane.showMessageDialog(this, "Já existe uma variável com esse nome."); return; }
        String[] r = opcoes.get(Math.max(0, reinicio.getSelectedIndex()));
        String calc = CALCULOS[calculo.getSelectedIndex()][0];
        String cls = String.valueOf(tipo.getSelectedItem()).trim();
        if (calc.matches("Count|DistinctCount") && !cls.matches(".*(Integer|Long|BigDecimal)")) cls = "java.lang.Integer";
        rel.salvarVariavel(conjunto, v, n, cls, calc, r[0], r[2], expr.getText().trim(), inicial.getText().trim());
        if (nova && principal) mensagem.accept("Variável " + n + " criada. Dois cliques nela e um clique na folha para mostrar o valor.");
    }

    /** Conjunto de dados (subDataset) usado por listas: nome, consulta, campos, parâmetros e variáveis. */
    private void editarConjunto(Element ds) {
        Relatorio rel = d.relatorio();
        if (ds == null) {
            String nome = JOptionPane.showInputDialog(this, "Nome do novo conjunto de dados (ex.: Duplicatas):", "Conjunto" + (rel.conjuntos().size() + 1));
            if (nome == null) return;
            nome = nome.trim();
            if (!nomeValido(this, nome)) return;
            if (rel.conjunto(nome) != null) { JOptionPane.showMessageDialog(this, "Já existe um conjunto com esse nome."); return; }
            ds = rel.novoConjunto(nome, null);
        }
        final Element conj = ds;
        String velho = conj.getAttribute("name");
        JTextField nome = new JTextField(velho, 24);
        JTextArea sql = new JTextArea(Relatorio.consultaDe(conj), 10, 64);
        sql.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        sql.setTabSize(4);
        Element q = filho(conj, "queryString");
        JComboBox<String> linguagem = new JComboBox<>(new String[]{"SQL", "plsql"});
        linguagem.setSelectedItem(q == null || q.getAttribute("language").isEmpty() ? "SQL" : q.getAttribute("language").equalsIgnoreCase("plsql") ? "plsql" : "SQL");

        DefaultListModel<Object[]> modelo = new DefaultListModel<>();
        JList<Object[]> itens = new JList<>(modelo);
        itens.setVisibleRowCount(8);
        itens.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                Object[] o = (Object[]) v;
                Element e = (Element) o[1];
                String cls = e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class");
                super.getListCellRendererComponent(l, "<html><b>" + o[0] + "</b> " + e.getAttribute("name") + " <font color='"
                    + Tema.hex(Tema.textoSecundario()) + "'>" + cls.substring(cls.lastIndexOf('.') + 1) + "</font></html>", i, s, f);
                return this;
            }
        });
        Runnable recarregar = () -> {
            modelo.clear();
            for (Element e : filhos(conj, "field")) modelo.addElement(new Object[]{"Campo", e});
            for (Element e : filhos(conj, "parameter")) modelo.addElement(new Object[]{"Parâmetro", e});
            for (Element e : filhos(conj, "variable")) modelo.addElement(new Object[]{"Variável", e});
        };
        recarregar.run();

        JButton detectar = new JButton("Criar campos a partir do SELECT");
        detectar.addActionListener(e -> {
            List<String> cols = colunasDoSelect(sql.getText());
            cols.removeIf(c -> Relatorio.existe(conj, "field", c));
            if (cols.isEmpty()) { JOptionPane.showMessageDialog(sql, "Nenhuma coluna nova encontrada."); return; }
            if (JOptionPane.showConfirmDialog(sql, "Criar os campos:\n" + String.join(", ", cols) + "\n\nTodos serão do tipo Texto; ajuste o tipo depois, se necessário.",
                "Criar campos", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
            for (String c : cols) rel.novoDadoEm(conj, "field", c, "java.lang.String");
            // parâmetros usados na consulta e ainda não declarados
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$P!?\\{([A-Za-z_][A-Za-z0-9_]*)\\}").matcher(sql.getText());
            while (m.find()) if (!Relatorio.existe(conj, "parameter", m.group(1))) rel.novoDadoEm(conj, "parameter", m.group(1), "java.lang.Object");
            recarregar.run();
        });
        JButton maisCampo = new JButton("+ Campo"), maisParam = new JButton("+ Parâmetro"), maisVar = new JButton("+ Variável"),
            editarB = new JButton("Editar…"), excluirB = new JButton("Excluir");
        java.util.function.Consumer<String> novoItem = tag -> {
            String n = JOptionPane.showInputDialog(this, tag.equals("field") ? "Nome do campo (igual à coluna do SELECT):" : "Nome do parâmetro:");
            if (n == null || !nomeValido(this, n.trim())) return;
            if (Relatorio.existe(conj, tag, n.trim())) { JOptionPane.showMessageDialog(this, "Já existe um item com esse nome."); return; }
            Element novo = rel.novoDadoEm(conj, tag, n.trim(), "java.lang.String");
            editarDado(novo);
            recarregar.run();
        };
        maisCampo.addActionListener(e -> novoItem.accept("field"));
        maisParam.addActionListener(e -> novoItem.accept("parameter"));
        maisVar.addActionListener(e -> { editarVariavel(conj, null); recarregar.run(); });
        editarB.addActionListener(e -> {
            Object[] o = itens.getSelectedValue();
            if (o == null) return;
            Element el = (Element) o[1];
            if (el.getTagName().equals("variable")) editarVariavel(conj, el); else editarDado(el);
            recarregar.run();
        });
        excluirB.addActionListener(e -> {
            Object[] o = itens.getSelectedValue();
            if (o == null) return;
            Element el = (Element) o[1];
            if (JOptionPane.showConfirmDialog(this, "Excluir " + el.getAttribute("name") + "?", "Excluir", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                rel.excluir(el);
                recarregar.run();
            }
        });
        itens.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) editarB.doClick(); }
        });

        JPanel p = new JPanel(new BorderLayout(0, 8));
        JPanel topo = new JPanel(new BorderLayout(8, 0));
        JPanel nomeP = new JPanel(new BorderLayout(6, 0));
        nomeP.add(new JLabel("Nome"), BorderLayout.WEST); nomeP.add(nome);
        JPanel lingP = new JPanel(new BorderLayout(6, 0));
        lingP.add(new JLabel("Linguagem"), BorderLayout.WEST); lingP.add(linguagem);
        topo.add(nomeP); topo.add(lingP, BorderLayout.EAST);
        JPanel meio = new JPanel(new BorderLayout(0, 4));
        meio.add(new JLabel("<html>Consulta deste conjunto. Use <code>$P{NOME}</code> para os parâmetros que a lista passa "
            + "(ex.: <code>WHERE nota = $P{NUMERO_NOTA}</code>). Sem consulta, a lista usa a fonte de dados informada nela.</html>"), BorderLayout.NORTH);
        meio.add(new JScrollPane(sql));
        JPanel sd = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)); sd.add(detectar);
        meio.add(sd, BorderLayout.SOUTH);
        JPanel baixo = new JPanel(new BorderLayout(0, 4));
        baixo.add(new JLabel("Campos, parâmetros e variáveis do conjunto (usados pelos elementos dentro da lista):"), BorderLayout.NORTH);
        baixo.add(new JScrollPane(itens));
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton b : new JButton[]{maisCampo, maisParam, maisVar, editarB, excluirB}) bt.add(b);
        baixo.add(bt, BorderLayout.SOUTH);
        JPanel centro = new JPanel(new BorderLayout(0, 10));
        centro.add(meio, BorderLayout.NORTH); centro.add(baixo);
        p.add(topo, BorderLayout.NORTH); p.add(centro);
        if (!confirmar(p, "Conjunto de dados " + velho)) return;
        String n = nome.getText().trim();
        if (!n.equals(velho)) {
            if (!nomeValido(this, n)) return;
            if (rel.conjunto(n) != null) { JOptionPane.showMessageDialog(this, "Já existe um conjunto com esse nome."); return; }
            rel.renomear(conj, n);
        }
        String lingAtual = q == null ? "SQL" : q.getAttribute("language");
        if (!sql.getText().trim().equals(Relatorio.consultaDe(conj)) || !String.valueOf(linguagem.getSelectedItem()).equalsIgnoreCase(lingAtual))
            rel.definirConsultaDe(conj, sql.getText().trim(), String.valueOf(linguagem.getSelectedItem()));
    }

    private void novoGrupo() {
        Relatorio rel = d.relatorio();
        JTextField nome = new JTextField("Grupo" + (rel.grupos().size() + 1), 20);
        JComboBox<String> porCampo = new JComboBox<>();
        porCampo.addItem("(escrever a expressão)");
        for (Element c : rel.campos()) porCampo.addItem(c.getAttribute("name"));
        JTextArea expr = new JTextArea(rel.campos().isEmpty() ? "" : "$F{" + rel.campos().get(0).getAttribute("name") + "}", 2, 30);
        if (!rel.campos().isEmpty()) porCampo.setSelectedIndex(1);
        porCampo.addActionListener(e -> { if (porCampo.getSelectedIndex() > 0) expr.setText("$F{" + porCampo.getSelectedItem() + "}"); });
        JCheckBox total = new JCheckBox("Criar um subtotal no rodapé do grupo", false);
        JComboBox<String> somar = new JComboBox<>();
        for (Element c : rel.campos()) if (c.getAttribute("class").matches(".*(BigDecimal|Double|Integer|Long|Float)")) somar.addItem(c.getAttribute("name"));
        total.setEnabled(somar.getItemCount() > 0); somar.setEnabled(somar.getItemCount() > 0);
        Formulario f = new Formulario().campo("Nome", nome).campo("Agrupar por campo", porCampo).campo("Expressão do grupo", campoExpressao(expr, "Expressão do grupo"))
            .campo(null, total).campo("Somar o campo", somar)
            .dica("O cabeçalho do grupo sai sempre que o valor da expressão muda. A consulta SQL precisa vir ordenada por ele (ORDER BY), "
                + "senão o mesmo grupo aparece várias vezes.");
        if (!confirmar(f, "Novo grupo")) return;
        String n = nome.getText().trim();
        if (!nomeValido(this, n)) return;
        if (rel.existe("group", n)) { JOptionPane.showMessageDialog(this, "Já existe um grupo com esse nome."); return; }
        Element g = rel.novoGrupo(n, expr.getText().trim(), 24, total.isSelected() ? 24 : 0);
        if (!total.isSelected()) rel.definirSecaoGrupo(g, "groupFooter", false);
        if (total.isSelected() && somar.getSelectedItem() != null) {
            String campo = (String) somar.getSelectedItem(), var = "SUBTOTAL_" + campo + "_" + n;
            String cls = rel.campos().stream().filter(c -> c.getAttribute("name").equals(campo)).map(c -> c.getAttribute("class")).findFirst().orElse("java.math.BigDecimal");
            rel.salvarVariavel(null, var, cls, "Sum", "Group", n, "$F{" + campo + "}", "");
            Element rod = filho(filho(rel.grupo(n), "groupFooter"), "band");
            int larg = 120, x = Math.max(0, rel.larguraColuna() - larg);
            Element rot = rel.novoElemento(rod, "staticText", Math.max(0, x - 125), 2, 120, 20, "Subtotal:");
            rel.definirAlinhamento(rot, "Right");
            rel.definirFonte(rot, "isBold", "true");
            Element tf = rel.novoElemento(rod, "textField", x, 2, larg, 20, "$V{" + var + "}");
            rel.definirAlinhamento(tf, "Right");
            rel.definirAtributo(tf, "pattern", "#,##0.00", null);
        }
        mensagem.accept("Grupo " + n + " criado. Confira se a consulta SQL está ordenada por " + expr.getText().trim() + ".");
    }

    private void editarGrupo(Element g) {
        Relatorio rel = d.relatorio();
        String velho = g.getAttribute("name");
        JTextField nome = new JTextField(velho, 20);
        JTextArea expr = new JTextArea(expressao(g, "groupExpression"), 2, 30);
        Object[][] opcoes = {{"isStartNewPage", "Começar cada grupo numa página nova"}, {"isStartNewColumn", "Começar cada grupo numa coluna nova"},
            {"isReprintHeaderOnEachPage", "Repetir o cabeçalho do grupo em cada página"}, {"isResetPageNumber", "Reiniciar a numeração de páginas a cada grupo"},
            {"keepTogether", "Manter o grupo inteiro na mesma página, se couber"}};
        Formulario f = new Formulario().campo("Nome", nome).campo("Expressão (o grupo muda quando ela muda)", campoExpressao(expr, "Expressão do grupo"));
        List<JCheckBox> caixas = new java.util.ArrayList<>();
        for (Object[] o : opcoes) { JCheckBox c = new JCheckBox((String) o[1], "true".equals(g.getAttribute((String) o[0]))); caixas.add(c); f.campo(null, c); }
        JCheckBox cab = new JCheckBox("Tem cabeçalho", filho(filho(g, "groupHeader"), "band") != null);
        JCheckBox rod = new JCheckBox("Tem rodapé (subtotais)", filho(filho(g, "groupFooter"), "band") != null);
        JPanel secoes = new JPanel(new GridLayout(1, 2)); secoes.add(cab); secoes.add(rod);
        f.campo("Seções", secoes);
        f.dica("Grupos de fora agrupam os de dentro (ex.: Cliente e, dentro, Pedido). Para mudar a ordem, use o menu do botão direito.");
        if (!confirmar(f, "Grupo " + velho)) return;
        String n = nome.getText().trim();
        if (!nomeValido(this, n)) return;
        if (!n.equals(velho) && rel.existe("group", n)) { JOptionPane.showMessageDialog(this, "Já existe um grupo com esse nome."); return; }
        rel.definirExpressaoGrupo(g, expr.getText().trim());
        for (int i = 0; i < opcoes.length; i++) rel.definirAtributo(g, (String) opcoes[i][0], caixas.get(i).isSelected() ? "true" : null, null);
        rel.definirSecaoGrupo(g, "groupHeader", cab.isSelected());
        rel.definirSecaoGrupo(g, "groupFooter", rod.isSelected());
        if (!n.equals(velho)) rel.renomear(g, n);
    }

    private void novoEstilo() {
        Relatorio rel = d.relatorio();
        String n = JOptionPane.showInputDialog(this, "Nome do estilo (ex.: Titulo, Cabecalho, Valor):", "Novo estilo", JOptionPane.PLAIN_MESSAGE);
        if (n == null || !nomeValido(this, n.trim())) return;
        if (rel.estilo(n.trim()) != null) { JOptionPane.showMessageDialog(this, "Já existe um estilo com esse nome."); return; }
        Element e = rel.novoEstilo(n.trim());
        editarEstilo(e);
    }

    private void editarEstilo(Element s) {
        Relatorio rel = d.relatorio();
        String velho = s.getAttribute("name");
        JTextField nome = new JTextField(velho, 20);
        JComboBox<String> fonte = new JComboBox<>(PainelPropriedades.FONTES); fonte.setEditable(true); fonte.setSelectedItem(s.getAttribute("fontName"));
        JTextField tamanho = new JTextField(s.getAttribute("fontSize"), 5);
        JCheckBox negrito = new JCheckBox("Negrito", "true".equals(s.getAttribute("isBold"))), italico = new JCheckBox("Itálico", "true".equals(s.getAttribute("isItalic"))),
            sublinhado = new JCheckBox("Sublinhado", "true".equals(s.getAttribute("isUnderline")));
        JPanel estilosFonte = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        estilosFonte.add(new JLabel("Tamanho ")); estilosFonte.add(tamanho); estilosFonte.add(Box.createHorizontalStrut(10));
        estilosFonte.add(negrito); estilosFonte.add(italico); estilosFonte.add(sublinhado);
        String[] cores = {s.getAttribute("forecolor"), s.getAttribute("backcolor")};
        JButton corTexto = new JButton("Cor do texto"), corFundo = new JButton("Cor de fundo");
        JButton[] botoesCor = {corTexto, corFundo};
        for (int i = 0; i < 2; i++) {
            int k = i;
            pintar(botoesCor[k], cores[k]);
            botoesCor[k].addActionListener(e -> {
                Color atual = null;
                try { atual = cores[k].isEmpty() ? null : Color.decode(cores[k]); } catch (Exception ignorado) { }
                Color c = JColorChooser.showDialog(this, botoesCor[k].getText(), atual == null ? (k == 0 ? Color.BLACK : Color.WHITE) : atual);
                if (c != null) { cores[k] = String.format("#%06X", c.getRGB() & 0xFFFFFF); pintar(botoesCor[k], cores[k]); }
            });
        }
        JCheckBox opaco = new JCheckBox("Fundo preenchido", "Opaque".equals(s.getAttribute("mode")));
        JPanel coresP = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)); coresP.add(corTexto); coresP.add(Box.createHorizontalStrut(6)); coresP.add(corFundo);
        coresP.add(Box.createHorizontalStrut(6)); coresP.add(opaco);
        String[][] alH = {{"", "(não definido)"}, {"Left", "Esquerda"}, {"Center", "Centro"}, {"Right", "Direita"}, {"Justified", "Justificado"}};
        String[][] alV = {{"", "(não definido)"}, {"Top", "Topo"}, {"Middle", "Meio"}, {"Bottom", "Base"}};
        JComboBox<String> h = new JComboBox<>(), v = new JComboBox<>();
        String hAtual = !s.getAttribute("hTextAlign").isEmpty() ? s.getAttribute("hTextAlign") : s.getAttribute("hAlign");
        String vAtual = !s.getAttribute("vTextAlign").isEmpty() ? s.getAttribute("vTextAlign") : s.getAttribute("vAlign");
        for (String[] a : alH) { h.addItem(a[1]); if (a[0].equals(hAtual)) h.setSelectedItem(a[1]); }
        for (String[] a : alV) { v.addItem(a[1]); if (a[0].equals(vAtual)) v.setSelectedItem(a[1]); }
        JPanel al = new JPanel(new GridLayout(1, 2, 6, 0)); al.add(h); al.add(v);
        JTextField formato = new JTextField(s.getAttribute("pattern"), 16);
        JCheckBox branco = new JCheckBox("Em branco quando nulo", "true".equals(s.getAttribute("isBlankWhenNull")));
        JCheckBox padrao = new JCheckBox("Estilo padrão (vale para os elementos sem estilo)", "true".equals(s.getAttribute("isDefault")));
        JComboBox<String> herda = new JComboBox<>();
        herda.addItem("");
        for (Element o : rel.estilos()) if (o != s) herda.addItem(o.getAttribute("name"));
        herda.setSelectedItem(s.getAttribute("style"));
        int usos = rel.usosDoEstilo(velho).size();
        Formulario f = new Formulario().campo("Nome", nome).campo("Fonte", fonte).campo(null, estilosFonte).campo("Cores", coresP)
            .campo("Alinhamento (horizontal · vertical)", al).campo("Formato de número ou data (opcional)", formato).campo(null, branco)
            .campo("Herda de", herda).campo(null, padrao)
            .dica("Em branco = não definido (vale o do estilo de que herda, ou o padrão). Usado por " + usos + " elemento(s). "
                + "O que for definido no próprio elemento tem prioridade sobre o estilo.");
        if (!confirmar(f, "Estilo " + velho)) return;
        String n = nome.getText().trim();
        if (!nomeValido(this, n)) return;
        String tam = tamanho.getText().trim().replace(',', '.');
        if (!tam.isEmpty() && !tam.matches("\\d+(\\.\\d+)?")) { JOptionPane.showMessageDialog(this, "Tamanho inválido."); return; }
        rel.definirEstilo(s, "fontName", fonte.getSelectedItem() == null ? "" : fonte.getSelectedItem().toString().trim());
        rel.definirEstilo(s, "fontSize", tam);
        rel.definirEstilo(s, "isBold", negrito.isSelected() ? "true" : null);
        rel.definirEstilo(s, "isItalic", italico.isSelected() ? "true" : null);
        rel.definirEstilo(s, "isUnderline", sublinhado.isSelected() ? "true" : null);
        rel.definirEstilo(s, "forecolor", cores[0]);
        rel.definirEstilo(s, "backcolor", cores[1]);
        rel.definirEstilo(s, "mode", opaco.isSelected() ? "Opaque" : null);
        rel.definirEstilo(s, "hAlign", null); rel.definirEstilo(s, "vAlign", null);
        rel.definirEstilo(s, "hTextAlign", alH[h.getSelectedIndex()][0]);
        rel.definirEstilo(s, "vTextAlign", alV[v.getSelectedIndex()][0]);
        rel.definirEstilo(s, "pattern", formato.getText().trim());
        rel.definirEstilo(s, "isBlankWhenNull", branco.isSelected() ? "true" : null);
        rel.definirEstilo(s, "style", herda.getSelectedItem() == null ? "" : herda.getSelectedItem().toString());
        rel.definirEstilo(s, "isDefault", padrao.isSelected() ? "true" : null);
        if (!n.equals(velho)) rel.renomearEstilo(s, n);
    }

    private static void pintar(JButton b, String cor) {
        Color c = null;
        try { c = cor == null || cor.isEmpty() ? null : Color.decode(cor); } catch (Exception ignorado) { }
        Color fim = c;
        b.setIcon(new Icon() {
            public int getIconWidth() { return 14; }
            public int getIconHeight() { return 14; }
            public void paintIcon(Component comp, Graphics g, int x, int y) {
                if (fim != null) { g.setColor(fim); g.fillRect(x, y, 14, 14); }
                g.setColor(Color.GRAY); g.drawRect(x, y, 13, 13);
                if (fim == null) g.drawLine(x, y + 13, x + 13, y);
            }
        });
    }

    /** Cria o campo no detalhe e o título correspondente no cabeçalho da coluna, ao lado dos já existentes. */
    void inserirColuna(String nome) {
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
        p.add(new JLabel(campo ? "Descrição (opcional):" : "Pergunta ao usuário (opcional):")); p.add(descricao);
        if (!campo) p.add(new JLabel("<html>O parâmetro sozinho <b>não filtra nada</b>. Depois, use-o em Dados › Condições da consulta.</html>"));
        SwingUtilities.invokeLater(nome::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(this, p, campo ? "Novo campo" : "Novo parâmetro", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String n = nome.getText().trim();
        if (!n.matches("[A-Za-z_][A-Za-z0-9_]*")) { JOptionPane.showMessageDialog(this, "Use apenas letras, números e _ (sem espaços)."); return; }
        if (d.relatorio().existe(tag, n)) { JOptionPane.showMessageDialog(this, "Já existe um item com esse nome."); return; }
        d.relatorio().novoDado(tag, n, TIPOS_JAVA[tipo.getSelectedIndex()][0], descricao.getText());
    }

    void editarConsulta() {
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
                setIcon(Icones.de(i.tipo.equals("SQL") ? "dados" : i.tipo.equals("FILTRO") || i.tipo.equals("COND") ? "buscar" : i.tipo.equals("S") ? "pagina" : i.tipo.equals("F") ? "campo" : i.tipo.equals("P") ? "texto"
                    : i.tipo.equals("G") ? "design" : i.tipo.equals("E") ? "tema" : i.tipo.equals("D") ? "lista" : "versoes", 14));
                if (i.tipo.equals("S")) {
                    setText(i.nome);
                    setToolTipText("Dois cliques para abrir o sub-relatório · " + expressao(i.el, "subreportExpression"));
                    return this;
                }
                String tipo = i.classe.isEmpty() ? "" : i.classe.substring(i.classe.lastIndexOf('.') + 1);
                setText(i.tipo.equals("SQL") ? i.nome : "<html>" + i.nome.replace("<", "&lt;") + " <font color='#8792A0'>" + tipo + "</font></html>");
                setToolTipText(i.tipo.equals("SQL") ? "O que o banco envia · dois cliques para editar a consulta em SQL" : i.tipo.equals("COND") ? "Escolhe quais linhas o banco envia · dois cliques para abrir as condições"
                    : i.tipo.equals("FILTRO") ? "Descarta linhas depois que o banco as enviou · dois cliques para editar" : i.tipo.equals("G") ? "Grupo · dois cliques para editar"
                    : i.tipo.equals("E") ? "Estilo · dois cliques para editar"
                    : i.tipo.equals("D") ? "Conjunto de dados das listas · dois cliques para editar a consulta e os campos" : i.expressao() + " · " + i.classe + " · F2 edita");
            } else {
                setFont(getFont().deriveFont(Font.BOLD));
                setIcon(null);
                setToolTipText(null);
            }
            return this;
        }
    }
}
