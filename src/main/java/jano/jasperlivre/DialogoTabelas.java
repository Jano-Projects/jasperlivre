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
import static jano.jasperlivre.Relatorio.*;

/**
 * Tabelas e campos da consulta: à esquerda, as tabelas do banco que a pessoa importou; à direita, as que o relatório
 * usa, com as colunas. Na outra aba, as condições (quais linhas vêm). Acrescentar e tirar mexe no SELECT, nos campos e,
 * se pedido, na folha.
 */
public class DialogoTabelas extends JDialog {

    private final Relatorio rel;
    /** Cria a coluna na folha (detalhe e título) para um campo do conjunto principal. */
    private final Consumer<String> criarNaFolha;
    private final Runnable editarSql;
    private final JComboBox<String> conjuntos = new JComboBox<>();
    private final DefaultMutableTreeNode rBanco = new DefaultMutableTreeNode(), rConsulta = new DefaultMutableTreeNode();
    private final JTree banco = new JTree(rBanco), consulta = new JTree(rConsulta);
    private final JTextArea sql = new JTextArea(9, 60);
    private final JLabel aviso = new JLabel(" ");
    private final JTextField busca = new JTextField(12);
    private final JButton maisTabela = new JButton("+ Tabela…"), maisColuna = new JButton("+ Campo…"), tirar = new JButton("Tirar…");
    private final JCheckBox naFolha = new JCheckBox("Pôr o campo novo também na folha", true);
    private DicionarioTabelas dicionario = DicionarioTabelas.carregar();
    private ConsultaSql q;
    private final PainelCondicoes condicoes;
    private final JPanel paginas = new JPanel(new CardLayout());
    private FaixaFluxo.Etapa etapa = FaixaFluxo.Etapa.COLUNAS;
    private final FaixaFluxo faixa;
    private final JButton desfazer = new JButton("Desfazer", Icones.de("desfazer", 16));
    /** Mudanças feitas nesta janela que "Desfazer" ainda pode voltar. */
    private int feitas;
    /** Vai para a janela de fórmulas (ela abre depois que esta fecha). */
    Runnable irFormulas;

    public DialogoTabelas(Window dono, Relatorio rel, Consumer<String> criarNaFolha, Runnable editarSql) {
        super(dono, "Consulta: o que vem do banco", ModalityType.APPLICATION_MODAL);
        this.rel = rel; this.criarNaFolha = criarNaFolha; this.editarSql = editarSql;
        for (JTree t : new JTree[]{banco, consulta}) { t.setRootVisible(false); t.setShowsRootHandles(true); t.setRowHeight(22); t.setCellRenderer(new Renderizador()); t.setToggleClickCount(0); ToolTipManager.sharedInstance().registerComponent(t); }
        conjuntos.addItem("Relatório");
        for (Element c : rel.conjuntos()) conjuntos.addItem("Conjunto " + c.getAttribute("name"));
        conjuntos.addActionListener(e -> recarregar());

        // ---- banco
        busca.putClientProperty("JTextField.placeholderText", "Procurar tabela ou coluna…");
        busca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { montarBanco(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { montarBanco(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { montarBanco(); }
        });
        banco.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) usarDoBanco(); } });
        JButton importar = new JButton("Importar tabelas…"), usar = new JButton("Usar no relatório →");
        importar.setToolTipText("Lê um arquivo .sql com os CREATE TABLE ou um CSV com tabela, coluna e tipo");
        importar.addActionListener(e -> importar());
        usar.addActionListener(e -> usarDoBanco());
        JPanel esq = new JPanel(new BorderLayout(0, 6)), eb = new JPanel(new GridLayout(1, 2, 4, 0));
        eb.add(importar); eb.add(usar);
        esq.setBorder(BorderFactory.createTitledBorder("Tabelas do banco"));
        esq.add(busca, BorderLayout.NORTH); esq.add(new JScrollPane(banco)); esq.add(eb, BorderLayout.SOUTH);
        esq.setPreferredSize(new Dimension(350, 420));

        // ---- consulta
        consulta.addTreeSelectionListener(e -> botoes());
        maisTabela.addActionListener(e -> novaTabela("", ""));
        maisColuna.addActionListener(e -> novaColuna(tabelaSelecionada(), "", "java.lang.String"));
        tirar.addActionListener(e -> tirar());
        consulta.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "tirar");
        consulta.getActionMap().put("tirar", new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { if (tirar.isEnabled()) tirar(); } });
        JPanel dir = new JPanel(new BorderLayout(0, 6)), db = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton b : new JButton[]{maisTabela, maisColuna, tirar}) db.add(b);
        dir.setBorder(BorderFactory.createTitledBorder("Na consulta do relatório"));
        JPanel dt = new JPanel(new BorderLayout(0, 4));
        dt.add(db);
        dir.add(dt, BorderLayout.NORTH); dir.add(new JScrollPane(consulta)); dir.add(naFolha, BorderLayout.SOUTH);

        sql.setEditable(false);
        sql.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel baixo = new JPanel(new BorderLayout(0, 4)), bt = new JPanel(new BorderLayout());
        JButton editar = new JButton("Editar o SQL…");
        editar.addActionListener(e -> { editarSql.run(); feitas = 0; recarregar(); });
        bt.add(new JLabel("O SQL enviado ao banco")); bt.add(editar, BorderLayout.EAST);
        aviso.setForeground(new Color(0xB9770E));
        baixo.add(bt, BorderLayout.NORTH); baixo.add(new JScrollPane(sql)); baixo.add(aviso, BorderLayout.SOUTH);
        this.editar = editar;
        JSplitPane lados = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, dir), div = new JSplitPane(JSplitPane.VERTICAL_SPLIT, paginas, baixo);
        lados.setBorder(new EmptyBorder(6, 0, 0, 0)); lados.setResizeWeight(0.35);
        condicoes = new PainelCondicoes(rel, this::conjunto, this::gravarCondicao, this::marcarNoSql, (t, c) -> dicionario.colunas(t).stream().filter(x -> x.nome().equalsIgnoreCase(c)).findFirst().map(x -> DicionarioTabelas.tipoJava(x.tipo())).orElse(null));
        condicoes.setBorder(new EmptyBorder(8, 0, 0, 0));
        paginas.add(lados, FaixaFluxo.Etapa.COLUNAS.name());
        paginas.add(condicoes, FaixaFluxo.Etapa.CONDICOES.name());
        faixa = new FaixaFluxo(e -> { if (e == FaixaFluxo.Etapa.FORMULAS) { if (irFormulas != null) { dispose(); SwingUtilities.invokeLater(irFormulas); } } else mostrar(e); });
        div.setResizeWeight(0.65); div.setBorder(new EmptyBorder(8, 10, 4, 10));
        JButton fechar = new JButton("Fechar"), ajuda = new JButton("Ajuda");
        fechar.addActionListener(e -> dispose());
        ajuda.addActionListener(e -> Ajuda.mostrar(this, etapa == FaixaFluxo.Etapa.CONDICOES ? "condicoes" : "consulta"));
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        desfazer.setToolTipText("Volta a última mudança feita nesta janela");
        desfazer.addActionListener(e -> { if (feitas > 0) { rel.desfazer(); feitas--; recarregar(); } });
        sul.add(desfazer);
        if (Janela.de(this) != null) sul.add(Janela.de(this).botaoDoAprendiz());
        sul.add(ajuda); sul.add(fechar);
        JPanel norte = new JPanel(new BorderLayout(0, 4));
        norte.add(faixa);
        if (conjuntos.getItemCount() > 1) {
            JPanel c = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
            c.add(new JLabel("Consulta de")); c.add(conjuntos);
            norte.add(c, BorderLayout.SOUTH);
        }
        add(norte, BorderLayout.NORTH);
        add(div); add(sul, BorderLayout.SOUTH);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowListener(new WindowAdapter() { @Override public void windowOpened(WindowEvent e) { (etapa == FaixaFluxo.Etapa.CONDICOES ? condicoes : consulta).requestFocusInWindow(); } });
        montarBanco();
        recarregar();
        setSize(1120, 800);
        setLocationRelativeTo(dono);
    }

    private final JButton editar;

    /** Abre direto nas condições. */
    void mostrarCondicoes() { mostrar(FaixaFluxo.Etapa.CONDICOES); }

    private void mostrar(FaixaFluxo.Etapa e) {
        etapa = e;
        ((CardLayout) paginas.getLayout()).show(paginas, e.name());
        recarregar();
    }

    /** Mostra no SQL o trecho da condição escolhida. */
    private void marcarNoSql(CondicoesSql.No n) {
        if (n == null || n.fim > sql.getDocument().getLength()) { sql.select(0, 0); return; }
        sql.select(n.ini, n.fim);
        sql.getCaret().setSelectionVisible(true);
        try { Rectangle r = sql.modelToView2D(n.ini).getBounds(); r.x = 0; r.height = Math.min(120, sql.modelToView2D(n.fim).getBounds().y + r.height - r.y); sql.scrollRectToVisible(r); }
        catch (javax.swing.text.BadLocationException | RuntimeException e) { /* a janela ainda não foi desenhada */ }
    }

    private void gravarCondicao(String novo, List<String[]> parametros) {
        Element c = conjunto();
        rel.emUmPasso(() -> {
            for (String[] p : parametros) {
                Element e = rel.novoDadoEm(c, "parameter", p[0], p[1]);
                if (!p[2].isEmpty()) rel.editarParametro(e, p[1], p[2], "", true);
            }
            Dependencias.definirConsulta(rel, c, novo);
            return null;
        });
        feitas++;
        recarregar();
    }

    /** O Aprendiz mexeu no relatório com esta janela aberta: mostra o novo estado, e Desfazer vale também para isso. */
    void mudouPorFora() { feitas++; recarregar(); }

    private Element conjunto() { int i = conjuntos.getSelectedIndex(); return i <= 0 ? rel.raiz() : rel.conjuntos().get(i - 1); }

    // ------------------------------------------------------------------ árvores

    private record Aviso(String texto) { }
    private record DoBanco(String tabela, DicionarioTabelas.Coluna coluna) { }

    private void montarBanco() {
        rBanco.removeAllChildren();
        String b = FormulaSimples.semAcento(busca.getText().trim());
        dicionario.tabelas.forEach((t, l) -> {
            boolean tudo = FormulaSimples.semAcento(t).contains(b);
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(new DoBanco(t, null));
            for (DicionarioTabelas.Coluna c : l) if (tudo || FormulaSimples.semAcento(c.nome()).contains(b)) n.add(new DefaultMutableTreeNode(new DoBanco(t, c)));
            if (tudo || n.getChildCount() > 0) rBanco.add(n);
        });
        if (dicionario.tabelas.isEmpty()) for (String s : new String[]{"Nenhuma tabela importada ainda.", "Clique em \"Importar tabelas…\" para escolher", "da lista, ou use \"+ Tabela…\" e digite."}) rBanco.add(new DefaultMutableTreeNode(new Aviso(s)));
        ((DefaultTreeModel) banco.getModel()).reload();
        if (!b.isEmpty()) for (int i = 0; i < Math.min(300, banco.getRowCount()); i++) banco.expandRow(i);
    }

    private void recarregar() {
        String s = Dependencias.consultaDe(rel, conjunto());
        q = new ConsultaSql(s);
        sql.setText(s);
        sql.setCaretPosition(0);
        rConsulta.removeAllChildren();
        for (ConsultaSql.Tabela t : q.tabelas) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(t);
            for (ConsultaSql.Coluna c : q.colunas) if (q.tabelasDe(c).contains(t.chave().toUpperCase(Locale.ROOT))) n.add(new DefaultMutableTreeNode(c));
            rConsulta.add(n);
        }
        ramo("Colunas calculadas ou sem tabela", q.colunas.stream().filter(c -> q.tabelasDe(c).isEmpty()).toList());
        ((DefaultTreeModel) consulta.getModel()).reload();
        for (int i = 0; i < consulta.getRowCount(); i++) consulta.expandRow(i);
        String m = q.editavel() && etapa == FaixaFluxo.Etapa.CONDICOES ? " " : q.editavel() ? new Dependencias(rel).duvidas.stream().findFirst().map(x -> "⚠ " + x).orElse(" ")
            : s.isBlank() ? "O relatório ainda não tem consulta: comece com \"+ Tabela…\"." : "⚠ " + q.motivo + " Use \"Editar o SQL…\".";
        aviso.setText(m);
        naFolha.setVisible(conjunto() == rel.raiz());
        editar.setEnabled(conjunto() == rel.raiz());
        desfazer.setEnabled(feitas > 0);
        condicoes.recarregar(q);
        faixa.atualizar(etapa, rel, conjunto());
        botoes();
    }

    private void ramo(String titulo, List<?> itens) {
        if (itens.isEmpty()) return;
        DefaultMutableTreeNode n = new DefaultMutableTreeNode(titulo);
        for (Object o : itens) n.add(new DefaultMutableTreeNode(o));
        rConsulta.add(n);
    }

    private static Object no(JTree t) { TreePath p = t.getSelectionPath(); return p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject(); }

    private void botoes() {
        boolean vazia = sql.getText().isBlank();
        maisTabela.setEnabled(q.editavel() || vazia);
        maisColuna.setEnabled(q.editavel());
        Object o = no(consulta);
        tirar.setEnabled(q.editavel() && (o instanceof ConsultaSql.Tabela || o instanceof ConsultaSql.Coluna));
    }

    private ConsultaSql.Tabela tabelaSelecionada() {
        TreePath p = consulta.getSelectionPath();
        for (; p != null; p = p.getParentPath()) if (((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof ConsultaSql.Tabela t) return t;
        return q.tabelas.isEmpty() ? null : q.tabelas.get(0);
    }

    private final class Renderizador extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean folha, int r, boolean fo) {
            super.getTreeCellRendererComponent(t, v, s, ex, folha, r, fo);
            Object o = ((DefaultMutableTreeNode) v).getUserObject();
            setIcon(null);
            setToolTipText(null);
            String cinza = s ? "" : " color='" + Tema.hex(Tema.textoSecundario()) + "'";
            if (o instanceof DoBanco b) {
                setIcon(Icones.de(b.coluna == null ? "tabela" : "campo", 14));
                setText(b.coluna == null ? b.tabela : "<html>" + b.coluna.nome() + " <font" + cinza + ">" + b.coluna.tipo().toLowerCase() + (b.coluna.referencia().isEmpty() ? "" : " → " + b.coluna.referencia()) + "</font></html>");
            } else if (o instanceof ConsultaSql.Tabela x) {
                setIcon(Icones.de("tabela", 14));
                setText("<html><b>" + (x.subconsulta() ? "(subconsulta)" : x.nome()) + "</b> " + x.apelido() + (x.ligacao().isEmpty() ? "" : " <font" + cinza + ">" + (x.juncao().contains("LEFT") ? "opcional, " : "") + "por " + x.ligacao().replace("<", "&lt;") + "</font>") + "</html>");
                setToolTipText(x.juncao().contains("LEFT") ? "LEFT JOIN: a linha aparece mesmo sem registro nesta tabela" : null);
            } else if (o instanceof ConsultaSql.Coluna c) {
                Element f = campo(c.nome());
                setIcon(Icones.de("campo", 14));
                setText("<html>" + c.nome() + " <font" + cinza + ">" + (c.expressao().replaceAll(".*\\.", "").equalsIgnoreCase(c.nome()) ? "" : "= " + (c.expressao().length() > 50 ? c.expressao().substring(0, 49) + "…" : c.expressao()).replace("<", "&lt;") + " ")
                    + (f == null ? "· sem campo no relatório" : "· " + PainelDados.nomeDe(TIPOS_JAVA, f.getAttribute("class").isEmpty() ? "java.lang.String" : f.getAttribute("class"))) + "</font></html>");
            } else if (o instanceof Aviso a) { setText(a.texto); if (!s) setForeground(Tema.textoSecundario()); }
            return this;
        }
    }

    private Element campo(String nome) {
        for (Element f : filhos(conjunto(), "field")) if (f.getAttribute("name").equalsIgnoreCase(nome)) return f;
        return null;
    }

    // ------------------------------------------------------------------ banco

    private void importar() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(new JLabel("<html><div style='width:480px'>O JasperLivre não se conecta ao banco. Rode a consulta abaixo na ferramenta que você já usa, salve o resultado em CSV e importe. "
            + "Também serve um arquivo .sql com os CREATE TABLE. Só entram nomes e tipos, nunca os dados.</div></html>"), BorderLayout.NORTH);
        JTextArea t = new JTextArea(DicionarioTabelas.CONSULTAS[0][1], 9, 60);
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        t.setEditable(false);
        JComboBox<String> b = new JComboBox<>();
        for (String[] c : DicionarioTabelas.CONSULTAS) b.addItem(c[0]);
        b.addActionListener(e -> { t.setText(DicionarioTabelas.CONSULTAS[b.getSelectedIndex()][1]); t.setCaretPosition(0); });
        JButton copiar = new JButton("Copiar consulta", Icones.de("copiar", 16));
        copiar.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(t.getText()), null));
        JPanel l = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        l.add(new JLabel("Banco")); l.add(b); l.add(copiar);
        JPanel c = new JPanel(new BorderLayout(0, 4));
        c.add(l, BorderLayout.NORTH); c.add(new JScrollPane(t));
        p.add(c);
        Object[] op = {"Escolher o arquivo…", "Cancelar"};
        if (JOptionPane.showOptionDialog(this, p, "Importar tabelas do banco", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[0]) != 0) return;
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Tabelas (.csv, .sql, .txt)", "csv", "sql", "txt"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            int n = dicionario.importar(fc.getSelectedFile().toPath());
            dicionario.gravar();
            montarBanco();
            JOptionPane.showMessageDialog(this, n + " tabela(s) importada(s). Dois cliques numa coluna a levam para o relatório.");
        } catch (java.io.IOException | IllegalArgumentException e) {
            dicionario = DicionarioTabelas.carregar();
            JOptionPane.showMessageDialog(this, e.getMessage(), "Não foi possível importar", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** A tabela ou coluna escolhida do banco vai para a consulta; se a tabela da coluna ainda não está lá, entra antes. */
    private void usarDoBanco() {
        if (!(no(banco) instanceof DoBanco b) || !maisTabela.isEnabled()) return;
        ConsultaSql.Tabela t = null;
        for (ConsultaSql.Tabela x : q.tabelas) if (dicionario.colunas(x.nome()) == dicionario.colunas(b.tabela)) t = x;
        if (b.coluna == null) { novaTabela(b.tabela, ""); return; }
        if (t == null) { novaTabela(b.tabela, b.coluna.nome()); return; }
        novaColuna(t, b.coluna.nome(), DicionarioTabelas.tipoJava(b.coluna.tipo()));
    }

    // ------------------------------------------------------------------ acrescentar

    /** Pergunta até dar certo ou a pessoa desistir: o erro aparece em cima, e o que foi digitado continua lá. */
    private void perguntar(String titulo, JPanel campos, java.util.concurrent.Callable<Void> faz) {
        JLabel erro = new JLabel(" ");
        erro.setForeground(new Color(0xC0392B));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(campos); p.add(erro, BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(this, p, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try { faz.call(); recarregar(); return; }
            catch (Exception e) { erro.setText("<html><div style='width:420px'>" + (e.getMessage() == null ? e.toString() : e.getMessage()).replace("<", "&lt;") + "</div></html>"); }
        }
    }

    private static JPanel formulario(Object... pares) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 0, 3, 8);
        g.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < pares.length; i += 2) {
            g.gridy = i; g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
            p.add(new JLabel((String) pares[i]), g);
            g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
            p.add((JComponent) pares[i + 1], g);
        }
        return p;
    }

    private static String apelido(String tabela, ConsultaSql q) {
        String n = tabela.substring(tabela.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT).replaceAll("\\W", ""), base = n.isEmpty() ? "t" : n.substring(0, 1), a = base.matches("[a-z]") ? base : "t";
        for (int i = 2; q.tabela(a) != null; i++) a = base + i;
        return a;
    }

    private void novaTabela(String nome, String coluna) {
        boolean primeira = q.sql.isBlank();
        JComboBox<String> tabela = new JComboBox<>(dicionario.tabelas.keySet().toArray(new String[0]));
        tabela.setEditable(true);
        tabela.setSelectedItem(nome);
        JTextField apelido = new JTextField(nome.isEmpty() ? "" : apelido(nome, q), 8), ligacao = new JTextField(34), primeiraColuna = new JTextField(coluna, 20);
        JCheckBox opcional = new JCheckBox("Mostrar a linha mesmo quando não houver registro nesta tabela (LEFT JOIN)", true);
        Runnable sugerir = () -> {
            String t = String.valueOf(tabela.getSelectedItem()).trim();
            if (t.isEmpty() || t.equals("null")) return;
            apelido.setText(apelido(t, q));
            ligacao.setText(dicionario.sugerirLigacao(t, apelido.getText(), q.tabelas));
            if (primeira && primeiraColuna.getText().isBlank() && !dicionario.colunas(t).isEmpty()) primeiraColuna.setText(dicionario.colunas(t).get(0).nome());
        };
        if (!nome.isEmpty()) sugerir.run();
        tabela.addActionListener(e -> sugerir.run());
        ligacao.setToolTipText("Ex.: c.id = p.id_cliente");
        JPanel p = primeira ? formulario("Tabela", tabela, "Apelido", apelido, "Primeira coluna", primeiraColuna) : formulario("Tabela", tabela, "Apelido", apelido, "Ligada por", ligacao, "", opcional);
        perguntar(primeira ? "Primeira tabela da consulta" : "Acrescentar tabela", p, () -> {
            String t = String.valueOf(tabela.getSelectedItem()).trim(), a = apelido.getText().trim();
            if (t.isEmpty() || t.equals("null")) throw new ConsultaSql.NaoDa("Escreva o nome da tabela.");
            if (primeira) {
                String c = primeiraColuna.getText().trim();
                if (!c.matches("[A-Za-z_]\\w*")) throw new ConsultaSql.NaoDa("Diga a primeira coluna que o relatório vai usar.");
                String s = "SELECT " + (a.isEmpty() ? "" : a + ".") + c + "\n  FROM " + t + (a.isEmpty() ? "" : " " + a);
                ConsultaSql novo = new ConsultaSql(s);
                if (!ConsultaSql.NOME_TABELA.matcher(t).matches() || !novo.editavel()) throw new ConsultaSql.NaoDa("O nome da tabela só pode ter letras, números, _ e pontos.");
                aplicar(s, c, tipoNoBanco(t, c));
            } else {
                String s = q.adicionarTabela(t, a, opcional.isSelected() ? "LEFT JOIN" : "JOIN", ligacao.getText().trim());
                if (!coluna.isEmpty()) {
                    String n = nomeLivre(coluna, t);
                    aplicar(new ConsultaSql(s).adicionarColuna((a.isEmpty() ? t.substring(t.lastIndexOf('.') + 1) : a) + "." + coluna, n), n, tipoNoBanco(t, coluna));
                } else aplicar(s, null, null);
            }
            return null;
        });
    }

    private String tipoNoBanco(String tabela, String coluna) {
        for (DicionarioTabelas.Coluna c : dicionario.colunas(tabela)) if (c.nome().equalsIgnoreCase(coluna)) return DicionarioTabelas.tipoJava(c.tipo());
        return "java.lang.String";
    }

    /** Dois "nome" na mesma consulta dão no mesmo campo: o segundo leva o nome da tabela junto. */
    private String nomeLivre(String coluna, String tabela) {
        if (q.coluna(coluna) == null) return coluna;
        String n = tabela.substring(tabela.lastIndexOf('.') + 1).replaceAll("\\W", "") + "_" + coluna, r = n;
        for (int i = 2; q.coluna(r) != null; i++) r = n + i;
        return r;
    }

    private void novaColuna(ConsultaSql.Tabela tab, String coluna, String classe) {
        String[] opcoes = tab == null ? new String[0] : dicionario.colunas(tab.nome()).stream().map(DicionarioTabelas.Coluna::nome).toArray(String[]::new);
        String chave = tab == null ? "" : tab.chave() + ".";
        JComboBox<String> expressao = new JComboBox<>(Arrays.stream(opcoes).map(x -> chave + x).toArray(String[]::new));
        expressao.setEditable(true);
        expressao.setSelectedItem(coluna.isEmpty() ? chave : chave + coluna);
        expressao.setToolTipText("tabela.coluna, ou um cálculo do banco: COALESCE(c.nome, 'sem nome')");
        JTextField nome = new JTextField(coluna.isEmpty() ? "" : nomeLivre(coluna, tab.nome()), 20);
        JComboBox<String> tipo = new JComboBox<>();
        for (String[] t : TIPOS_JAVA) tipo.addItem(t[1]);
        for (int i = 0; i < TIPOS_JAVA.length; i++) if (TIPOS_JAVA[i][0].equals(classe)) tipo.setSelectedIndex(i);
        expressao.addActionListener(e -> {
            String x = String.valueOf(expressao.getSelectedItem()).trim();
            if (!x.matches("\\w+\\.\\w+")) return;
            ConsultaSql.Tabela t = q.tabela(x.substring(0, x.indexOf('.')));
            if (t == null) return;
            String c = x.substring(x.indexOf('.') + 1), j = tipoNoBanco(t.nome(), c);
            nome.setText(nomeLivre(c, t.nome()));
            for (int i = 0; i < TIPOS_JAVA.length; i++) if (TIPOS_JAVA[i][0].equals(j)) tipo.setSelectedIndex(i);
        });
        perguntar("Acrescentar campo", formulario("Coluna", expressao, "Nome no relatório", nome, "Tipo", tipo), () -> {
            String x = String.valueOf(expressao.getSelectedItem()).trim(), n = nome.getText().trim();
            if (n.isEmpty()) n = x.matches("(\\w+\\.)?\\w+") ? nomeLivre(x.substring(x.lastIndexOf('.') + 1), tab == null ? "" : tab.nome()) : "";
            aplicar(q.adicionarColuna(x, n), n, TIPOS_JAVA[tipo.getSelectedIndex()][0]);
            return null;
        });
    }

    /** Grava o SQL novo e, se veio um campo, cria o campo e a coluna na folha: tudo num Ctrl+Z só. */
    void aplicar(String novo, String campo, String classe) {
        Element c = conjunto();
        rel.emUmPasso(() -> {
            Dependencias.definirConsulta(rel, c, novo);
            if (campo != null && !existe(c, "field", campo)) {
                rel.novoDadoEm(c, "field", campo, classe);
                if (c == rel.raiz() && naFolha.isSelected()) criarNaFolha.accept(campo);
            }
            return null;
        });
        feitas++;
    }

    // ------------------------------------------------------------------ tirar

    private void tirar() {
        Object o = no(consulta);
        Element c = conjunto();
        Dependencias d = new Dependencias(rel);
        if (!DialogoRemover.remover(this, rel, d, o instanceof ConsultaSql.Tabela t ? d.tabela(c, t.chave()) : d.coluna(c, ((ConsultaSql.Coluna) o).nome()))) return;
        feitas++;
        recarregar();
    }
}
