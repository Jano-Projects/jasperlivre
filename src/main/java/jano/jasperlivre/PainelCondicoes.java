package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * As condições da consulta (WHERE) em português: grupos em que todas precisam valer, grupos em que qualquer uma basta,
 * montagem pelas listas e uma simulação do que acontece quando um parâmetro vem vazio.
 */
final class PainelCondicoes extends JPanel {

    /** Quem guarda o relatório: grava o SQL novo e os parâmetros criados junto, num Ctrl+Z só. */
    interface Gravar { void gravar(String sql, List<String[]> parametrosNovos); }

    private final Relatorio rel;
    private final Supplier<Element> conjunto;
    private final Gravar gravar;
    private final Consumer<CondicoesSql.No> aoSelecionar;
    private final java.util.function.BiFunction<String, String, String> tipoNoBanco;
    private final DefaultMutableTreeNode raiz = new DefaultMutableTreeNode();
    private final JTree arvore = new JTree(raiz);
    private final JButton mais = new JButton("+ E também…"), ou = new JButton("+ Ou então…"), editar = new JButton("Editar…"), inverter = new JButton("Trocar todas / qualquer uma"), tirar = new JButton("Tirar…");
    private final JPanel campos = new JPanel(new GridBagLayout());
    private final JLabel resultado = new JLabel();
    private final Map<String, JTextField> valores = new LinkedHashMap<>();
    /** O que foi digitado na simulação continua lá depois de mudar uma condição. */
    private final Map<String, String> digitados = new HashMap<>();
    private CondicoesSql cond = new CondicoesSql(new ConsultaSql(""));

    PainelCondicoes(Relatorio rel, Supplier<Element> conjunto, Gravar gravar, Consumer<CondicoesSql.No> aoSelecionar, java.util.function.BiFunction<String, String, String> tipoNoBanco) {
        super(new BorderLayout(10, 0));
        this.rel = rel; this.conjunto = conjunto; this.gravar = gravar; this.aoSelecionar = aoSelecionar; this.tipoNoBanco = tipoNoBanco;
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(false);
        arvore.setRowHeight(26);
        arvore.setToggleClickCount(0);
        arvore.setCellRenderer(new Renderizador());
        ToolTipManager.sharedInstance().registerComponent(arvore);
        arvore.addTreeSelectionListener(e -> { botoes(); aoSelecionar.accept(selecionado()); });
        arvore.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && editar.isEnabled()) editar(); } });
        arvore.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "tirar");
        arvore.getActionMap().put("tirar", new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { if (tirar.isEnabled()) tirar(); } });
        mais.addActionListener(e -> nova(true));
        ou.addActionListener(e -> nova(false));
        editar.addActionListener(e -> editar());
        inverter.addActionListener(e -> mudar(() -> cond.inverter(selecionado())));
        tirar.addActionListener(e -> tirar());
        mais.setToolTipText("A linha só vem se a condição nova TAMBÉM valer (AND). Entra ao lado do que está selecionado; sem seleção, vale para a consulta inteira.");
        ou.setToolTipText("A condição nova é uma ALTERNATIVA: a linha vem se uma ou outra valer (OR).");
        inverter.setToolTipText("Muda o grupo selecionado entre \"TODAS precisam valer\" e \"QUALQUER UMA basta\"");

        JPanel esq = new JPanel(new BorderLayout(0, 6)), bs = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton b : new JButton[]{mais, ou, editar, inverter, tirar}) bs.add(b);
        JPanel alto = new JPanel(new BorderLayout(0, 6));
        alto.add(new JLabel("<html>O banco só envia as linhas que passam por aqui. As outras <b>nem chegam</b> ao relatório.</html>"), BorderLayout.NORTH);
        alto.add(bs);
        esq.add(alto, BorderLayout.NORTH);
        esq.add(new JScrollPane(arvore));

        JPanel dir = new JPanel(new BorderLayout(0, 8));
        dir.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder("E se o parâmetro vier vazio?"), new EmptyBorder(2, 6, 4, 6)));
        dir.setPreferredSize(new Dimension(300, 200));
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(campos, BorderLayout.NORTH);
        JScrollPane r = new JScrollPane(topo);
        r.setBorder(null);
        JLabel explica = new JLabel("<html><div style='width:205px'>Preencha como o usuário preencheria. A lista ao lado mostra o que passa a filtrar.</div></html>");
        explica.setForeground(Tema.textoSecundario());
        dir.add(explica, BorderLayout.NORTH);
        dir.add(r);
        resultado.setVerticalAlignment(SwingConstants.TOP);
        resultado.setPreferredSize(new Dimension(260, 104));
        dir.add(resultado, BorderLayout.SOUTH);
        add(esq); add(dir, BorderLayout.EAST);
    }

    @Override public boolean requestFocusInWindow() { return arvore.requestFocusInWindow(); }

    CondicoesSql.No selecionado() {
        TreePath p = arvore.getSelectionPath();
        return p != null && ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof CondicoesSql.No n ? n : null;
    }

    void recarregar(ConsultaSql q) {
        cond = new CondicoesSql(q);
        raiz.removeAllChildren();
        if (cond.raiz != null) raiz.add(ramo(cond.raiz));
        else raiz.add(new DefaultMutableTreeNode(!q.editavel() ? (q.sql.isBlank() ? "Escolha antes uma tabela, na etapa 1." : q.motivo + " Use \"Editar o SQL…\".") : "Nenhuma condição: o banco envia todas as linhas das tabelas."));
        ((DefaultTreeModel) arvore.getModel()).reload();
        for (int i = 0; i < arvore.getRowCount(); i++) arvore.expandRow(i);
        montarSimulacao();
        botoes();
    }

    private static DefaultMutableTreeNode ramo(CondicoesSql.No n) {
        DefaultMutableTreeNode d = new DefaultMutableTreeNode(n);
        for (CondicoesSql.No f : n.filhos) d.add(ramo(f));
        return d;
    }

    private void botoes() {
        CondicoesSql.No n = selecionado();
        boolean pode = cond.consulta.editavel();
        mais.setText(cond.raiz == null ? "+ Condição…" : "+ E também…");
        mais.setEnabled(pode);
        ou.setEnabled(pode && cond.raiz != null);
        editar.setEnabled(pode && n != null && !n.grupo());
        inverter.setEnabled(pode && n != null && n.grupo());
        tirar.setEnabled(pode && n != null);
    }

    // ------------------------------------------------------------------ desenho

    private static String h(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

    private static String cor(int claro, int escuro) { return Tema.hex(new Color(Tema.escuro() ? escuro : claro)); }

    private final class Renderizador extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean folha, int r, boolean fo) {
            super.getTreeCellRendererComponent(t, v, s, ex, folha, r, fo);
            setIcon(null);
            setToolTipText(null);
            if (!(((DefaultMutableTreeNode) v).getUserObject() instanceof CondicoesSql.No n)) { if (!s) setForeground(Tema.textoSecundario()); return this; }
            String cinza = s ? "" : " color='" + Tema.hex(Tema.textoSecundario()) + "'", azul = s ? "" : " color='" + cor(0x1F5FA8, 0x7FB3F0) + "'";
            StringBuilder x = new StringBuilder("<html><nobr>");
            boolean simula = simulando();
            CondicoesSql.Efeito e = simula ? CondicoesSql.efeito(n, preenchidos()) : null;
            if (n.pai != null && n.pai.tipo == CondicoesSql.Tipo.QUALQUER) x.append("<font").append(azul).append("><b>Opção ").append(n.pai.filhos.indexOf(n) + 1).append(":</b></font> ");
            if (n.tipo == CondicoesSql.Tipo.COMPARACAO) {
                x.append("<b>").append(h(CondicoesSql.nomeDaColuna(n.coluna))).append("</b> ").append(h(CondicoesSql.comValor(n)));
                String d = descricoes(n);
                if (!d.isEmpty()) x.append(" <font").append(cinza).append(">· ").append(h(d)).append("</font>");
            } else if (n.tipo == CondicoesSql.Tipo.TEXTO) { String f = CondicoesSql.frase(n); x.append(h(f.length() > 90 ? f.substring(0, 89) + "…" : f)).append(" <font").append(cinza).append(">· em SQL</font>"); }
            else x.append("<b>").append(CondicoesSql.frase(n)).append("</b>");
            if (e == CondicoesSql.Efeito.NUNCA_VALE) x.append(" <font").append(s ? "" : " color='" + cor(0xC0392B, 0xF1948A) + "'").append(">✘ ").append(n.grupo() ? "fora de uso" : "sem valor").append("</font>");
            else if (e != null) x.append(" <font").append(s ? "" : " color='" + cor(0x2E8B57, 0x6FCF97) + "'").append(">✔ ").append(e == CondicoesSql.Efeito.FILTRA ? "filtra" : "não filtra: vale sempre").append("</font>");
            setText(x.append("</nobr></html>").toString());
            setToolTipText("<html><pre>" + h(n.texto.trim()) + "</pre></html>");
            return this;
        }
    }

    /** A descrição que o usuário lê ao preencher o parâmetro. */
    private String descricoes(CondicoesSql.No n) {
        List<String> l = new ArrayList<>();
        for (String v : n.valores) {
            String p = CondicoesSql.parametro(v);
            if (p == null) continue;
            Element e = parametro(p);
            if (e == null) l.add("o parâmetro " + p + " não existe no relatório!");
            else if (!expressao(e, "parameterDescription").isBlank()) l.add("“" + expressao(e, "parameterDescription").trim() + "”");
        }
        return String.join(", ", l);
    }

    private Element parametro(String nome) {
        for (Element e : filhos(conjunto.get(), "parameter")) if (e.getAttribute("name").equals(nome)) return e;
        return null;
    }

    // ------------------------------------------------------------------ simulação

    private void montarSimulacao() {
        campos.removeAll();
        valores.clear();
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; g.gridx = 0;
        for (String p : cond.raiz == null ? Set.<String>of() : ConsultaSql.parametros(cond.raiz.texto)) {
            Element e = parametro(p);
            JTextField c = new JTextField(digitados.getOrDefault(p, ""), 14);
            String padrao = e == null ? "" : expressao(e, "defaultValueExpression").trim();
            c.putClientProperty("JTextField.placeholderText", padrao.isEmpty() || padrao.equals("null") ? "vazio" : "valor padrão: " + padrao);
            c.getDocument().addDocumentListener(new DocumentListener() {
                void m() { digitados.put(p, c.getText()); simular(); }
                public void insertUpdate(DocumentEvent x) { m(); }
                public void removeUpdate(DocumentEvent x) { m(); }
                public void changedUpdate(DocumentEvent x) { m(); }
            });
            valores.put(p, c);
            g.insets = new Insets(4, 0, 0, 0);
            campos.add(new JLabel(p), g);
            g.insets = new Insets(1, 0, 2, 0);
            campos.add(c, g);
        }
        campos.revalidate();
        campos.repaint();
        simular();
    }

    private boolean simulando() { return valores.values().stream().anyMatch(c -> !c.getText().isBlank()); }

    /** Os parâmetros com valor digitado ou com valor padrão no relatório. */
    private Set<String> preenchidos() {
        Set<String> s = new HashSet<>();
        valores.forEach((p, c) -> {
            Element e = parametro(p);
            String padrao = e == null ? "" : expressao(e, "defaultValueExpression").trim();
            if (!c.getText().isBlank() || !padrao.isEmpty() && !padrao.equals("null")) s.add(p);
        });
        return s;
    }

    private void simular() {
        arvore.repaint();
        // o texto muda de tamanho com a marca: a árvore precisa medir as linhas de novo
        for (Enumeration<?> e = raiz.depthFirstEnumeration(); e.hasMoreElements(); ) ((DefaultTreeModel) arvore.getModel()).nodeChanged((TreeNode) e.nextElement());
        resultado.setText("<html><div style='width:205px'>" + resumo() + "</div></html>");
    }

    String resumo() {
        if (cond.raiz == null) return "";
        if (valores.isEmpty()) return "As condições não usam parâmetros: valem sempre.";
        Set<String> ok = preenchidos();
        String nota = "<br><font color='" + Tema.hex(Tema.textoSecundario()) + "'>Não consulta o banco: não diz quais linhas existem.</font>";
        CondicoesSql.Efeito e = CondicoesSql.efeito(cond.raiz, ok);
        String antes = simulando() ? "" : "Com tudo vazio: ";
        if (e == CondicoesSql.Efeito.VALE_SEMPRE) return antes + "<b>vêm todas as linhas</b>, sem filtro." + nota;
        if (e == CondicoesSql.Efeito.FILTRA) {
            if (cond.raiz.tipo != CondicoesSql.Tipo.QUALQUER) return antes + "<b>✔ a consulta filtra</b> com esses valores." + nota;
            List<String> l = new ArrayList<>();
            for (int i = 0; i < cond.raiz.filhos.size(); i++) if (CondicoesSql.efeito(cond.raiz.filhos.get(i), ok) != CondicoesSql.Efeito.NUNCA_VALE) l.add(String.valueOf(i + 1));
            return antes + "<b>✔ busca pela" + (l.size() == 1 ? " opção " : "s opções ") + String.join(" e ", l) + "</b>." + nota;
        }
        String f = CondicoesSql.falta(cond.raiz, ok), falta = f.isEmpty() ? "" : "Falta " + h(f) + ".";
        return antes + "<b>✘ nenhuma linha vem</b>. " + falta + nota;
    }

    // ------------------------------------------------------------------ mudanças

    private interface Mudanca { String faz() throws ConsultaSql.NaoDa; }

    private void mudar(Mudanca m) {
        try { gravar.gravar(m.faz(), List.of()); }
        catch (ConsultaSql.NaoDa e) { JOptionPane.showMessageDialog(this, e.getMessage(), "Não foi possível mudar", JOptionPane.WARNING_MESSAGE); }
    }

    private void tirar() {
        CondicoesSql.No n = selecionado();
        String oque = CondicoesSql.de(n.texto).emPortugues();
        if (JOptionPane.showConfirmDialog(this, "Tirar isto da consulta?\n\n" + oque + "\n\nO resultado pode mudar: confira a lista depois. \"Desfazer\" traz de volta.", "Tirar condição", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        mudar(() -> cond.remover(n));
    }

    private void nova(boolean todas) {
        CondicoesSql.No alvo = selecionado();
        String onde = cond.raiz == null ? "" : alvo == null || alvo == cond.raiz ? "a consulta inteira" : alvo.grupo() ? "o grupo selecionado" : "\"" + CondicoesSql.frase(alvo) + "\"";
        String explica = cond.raiz == null ? "A linha só vem se esta condição valer."
            : todas ? "Para " + onde + ", a condição nova TAMBÉM precisa valer." : "Alternativa para " + onde + ": basta uma das duas valer.";
        FormularioCondicao f = new FormularioCondicao(null, explica);
        f.perguntar(cond.raiz == null ? "Condição" : todas ? "E também…" : "Ou então…", s -> cond.acrescentar(alvo, todas, s));
    }

    private void editar() {
        CondicoesSql.No n = selecionado();
        new FormularioCondicao(n, "Muda só esta condição. As outras ficam como estão.").perguntar("Editar condição", s -> cond.trocar(n, s));
    }

    private interface Aplicar { String faz(String condicao) throws ConsultaSql.NaoDa; }

    private static final String[] VALOR = {"Um parâmetro, que o usuário preenche", "Um valor fixo", "Outra coluna ou cálculo em SQL"};

    /** Uma comparação pelas listas: coluna, comparação e valor. O que não couber nelas se escreve em SQL. */
    private final class FormularioCondicao extends JPanel {
        final JComboBox<String> coluna = new JComboBox<>(), op = new JComboBox<>(), origem = new JComboBox<>(VALOR), v1 = new JComboBox<>(), v2 = new JComboBox<>(), tipo = new JComboBox<>(), banco = new JComboBox<>();
        final JCheckBox emSql = new JCheckBox("Escrever em SQL"), comoTexto = new JCheckBox("O sistema envia a data como texto (31/12/2026)");
        final JTextArea sql = new JTextArea(4, 40);
        final JTextField descricao = new JTextField(24);
        final JLabel l1 = new JLabel("Valor"), l2 = new JLabel("Data final"), lTipo = new JLabel("Tipo"), lDesc = new JLabel("Pergunta ao usuário"), lBanco = new JLabel("Banco"), aviso = new JLabel(" "), erro = new JLabel(" ");
        final JPanel listas = new JPanel(new GridBagLayout()), miolo = new JPanel(new CardLayout());
        boolean montando = true;

        FormularioCondicao(CondicoesSql.No n, String explica) {
            super(new BorderLayout(0, 8));
            for (ConsultaSql.Coluna c : cond.consulta.colunas) if (c.expressao().matches("[\\w$#\"`.\\[\\]]+")) coluna.addItem(c.expressao());
            for (CondicoesSql.Op o : ops()) op.addItem(o.nome);
            for (Element e : filhos(conjunto.get(), "parameter")) { v1.addItem(e.getAttribute("name")); v2.addItem(e.getAttribute("name")); }
            for (String[] t : TIPOS_JAVA) tipo.addItem(t[1]);
            for (CondicoesSql.Banco b : CondicoesSql.Banco.values()) banco.addItem(b.nome);
            for (JComboBox<String> c : List.of(coluna, v1, v2)) { c.setEditable(true); c.setSelectedItem(""); c.setMaximumRowCount(16); c.setPrototypeDisplayValue("TABELA_COMPRIDA.COLUNA_DE_NOME_COMPRIDO"); }
            banco.setSelectedIndex(bancoPadrao(rel.consulta()).ordinal());
            sql.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            sql.setLineWrap(true); sql.setWrapStyleWord(true);
            JComponent[][] linhas = {{new JLabel("Coluna"), coluna}, {new JLabel("Comparação"), op}, {new JLabel("Comparar com"), origem}, {l1, v1}, {l2, v2}, {lTipo, tipo}, {lDesc, descricao}, {new JLabel(), comoTexto}, {lBanco, banco}};
            GridBagConstraints g = new GridBagConstraints();
            g.insets = new Insets(3, 0, 3, 8); g.anchor = GridBagConstraints.WEST;
            for (int i = 0; i < linhas.length; i++) {
                g.gridy = i; g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE; listas.add(linhas[i][0], g);
                g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; listas.add(linhas[i][1], g);
            }
            JPanel ps = new JPanel(new BorderLayout(0, 4));
            ps.add(new JLabel("<html>Ex.: <code>n.valor &gt; 0 OR n.tipo = $P{TIPO}</code>. Os parâmetros precisam já existir.</html>"), BorderLayout.NORTH);
            ps.add(new JScrollPane(sql));
            miolo.add(listas, "listas"); miolo.add(ps, "sql");
            JPanel norte = new JPanel(new BorderLayout(0, 4)), sul = new JPanel(new GridLayout(0, 1));
            norte.add(new JLabel("<html><div style='width:400px'>" + h(explica) + "</div></html>")); norte.add(emSql, BorderLayout.SOUTH);
            erro.setForeground(new Color(Tema.escuro() ? 0xF1948A : 0xC0392B));
            aviso.setForeground(Tema.textoSecundario());
            for (JLabel l : new JLabel[]{aviso, erro}) { l.setVerticalAlignment(SwingConstants.TOP); l.setPreferredSize(new Dimension(500, 38)); sul.add(l); }
            add(norte, BorderLayout.NORTH); add(miolo); add(sul, BorderLayout.SOUTH);
            comoTexto.setToolTipText("Marque se o sistema que chama o relatório não envia uma data de verdade, e sim o texto dela. O parâmetro é criado como texto e a consulta faz a conversão.");
            comoTexto.setSelected(CondicoesSql.dataComoTexto(rel.consulta()));
            if (n != null) preencher(n);
            montando = false;
            comoTexto.addActionListener(e -> { tipo.setSelectedIndex(tipoJava(comoTexto.isSelected() ? "java.lang.String" : "java.util.Date")); arrumar(comoTexto); });
            tipo.addActionListener(e -> { if (doDia() && !montando) comoTexto.setSelected(tipo.getSelectedIndex() == tipoJava("java.lang.String")); });
            ActionListener a = e -> arrumar(e.getSource());
            for (JComboBox<?> c : List.of(coluna, op, origem, v1, v2)) c.addActionListener(a);
            for (JComboBox<String> c : List.of(v1, v2)) ((JTextField) c.getEditor().getEditorComponent()).getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { arrumar(null); }
                public void removeUpdate(DocumentEvent e) { arrumar(null); }
                public void changedUpdate(DocumentEvent e) { arrumar(null); }
            });
            emSql.addActionListener(e -> {
                // passa para o SQL o que já foi montado
                if (emSql.isSelected()) try { sql.setText(montar()); } catch (ConsultaSql.NaoDa x) { /* incompleta: fica o que estava */ }
                arrumar(null);
            });
            arrumar(coluna);
        }

        CondicoesSql.Op[] ops() { return Arrays.stream(CondicoesSql.Op.values()).filter(o -> o != CondicoesSql.Op.ENTRE && o != CondicoesSql.Op.FORA_DO_INTERVALO).toArray(CondicoesSql.Op[]::new); }
        CondicoesSql.Op operacao() { return ops()[op.getSelectedIndex()]; }
        String de(JComboBox<String> c) { return ((JTextField) c.getEditor().getEditorComponent()).getText().trim(); }

        int tipoJava(String classe) { for (int i = 0; i < TIPOS_JAVA.length; i++) if (TIPOS_JAVA[i][0].equals(classe)) return i; return -1; }
        /** Comparações pelo dia, em que o SQL precisa receber uma data. */
        boolean doDia() { CondicoesSql.Op o = operacao(); return o == CondicoesSql.Op.PERIODO || o == CondicoesSql.Op.INICIO_DO_DIA || o == CondicoesSql.Op.FIM_DO_DIA; }
        /** O parâmetro chega como texto? O que já existe diz pelo tipo dele; o que vai ser criado, pela caixinha. */
        boolean chegaComoTexto(String nome) { Element e = parametro(nome); return e == null ? comoTexto.isSelected() : e.getAttribute("class").isEmpty() || e.getAttribute("class").equals("java.lang.String"); }

        void preencher(CondicoesSql.No n) {
            sql.setText(n.texto.trim());
            boolean cabe = n.tipo == CondicoesSql.Tipo.COMPARACAO && Arrays.asList(ops()).contains(n.op);
            emSql.setSelected(!cabe);
            if (!cabe) return;
            coluna.setSelectedItem(n.coluna);
            op.setSelectedItem(n.op.nome);
            if (n.valores.isEmpty()) return;
            String v = n.valores.get(0), p = CondicoesSql.parametro(v);
            boolean fixo = n.valores.stream().allMatch(x -> x.trim().matches("(?is)(DATE\\s*)?'([^']|'')*'|-?[\\d.]+"));
            origem.setSelectedIndex(p != null && n.valores.size() == 1 ? 0 : fixo ? 1 : 2);
            v1.setSelectedItem(p != null && n.valores.size() == 1 ? p : fixo ? String.join("; ", n.valores.stream().map(x -> CondicoesSql.valorEmPortugues(x).replaceAll("^\"|\"$", "")).toList()) : String.join(", ", n.valores));
        }

        /** A classe Java da coluna: a do campo que ela preenche, ou a do banco importado. "" se não dá para saber. */
        String classe() {
            String c = de(coluna);
            for (ConsultaSql.Coluna x : cond.consulta.colunas) if (x.expressao().equalsIgnoreCase(c))
                for (Element f : filhos(conjunto.get(), "field")) if (f.getAttribute("name").equalsIgnoreCase(x.nome())) return f.getAttribute("class").isEmpty() ? "java.lang.String" : f.getAttribute("class");
            int i = c.lastIndexOf('.');
            ConsultaSql.Tabela t = i > 0 ? cond.consulta.tabela(c.substring(0, i)) : cond.consulta.tabelas.size() == 1 ? cond.consulta.tabelas.get(0) : null;
            String b = t == null ? null : tipoNoBanco.apply(t.nome(), c.substring(i + 1));
            return b == null ? "" : b;
        }

        boolean data() { return classe().matches("java\\.(util\\.Date|sql\\..*)"); }
        boolean novo(JComboBox<String> c) { return origem.getSelectedIndex() == 0 && !operacao().semValor() && !de(c).isEmpty() && parametro(de(c)) == null; }

        void arrumar(Object quem) {
            if (montando) return;
            ((CardLayout) miolo.getLayout()).show(miolo, emSql.isSelected() ? "sql" : "listas");
            CondicoesSql.Op o = operacao();
            boolean duas = o == CondicoesSql.Op.PERIODO, com = !o.semValor(), param = origem.getSelectedIndex() == 0;
            for (JComponent c : new JComponent[]{origem, l1, v1}) c.setEnabled(com);
            l1.setText(duas ? "Data inicial" : param ? "Parâmetro" : "Valor");
            l2.setVisible(duas); v2.setVisible(duas);
            boolean cria = com && (novo(v1) || duas && novo(v2));
            for (JComponent c : new JComponent[]{lTipo, tipo}) c.setVisible(cria);
            for (JComponent c : new JComponent[]{lDesc, descricao}) c.setVisible(cria && !duas);
            boolean dia = duas || o == CondicoesSql.Op.INICIO_DO_DIA || o == CondicoesSql.Op.FIM_DO_DIA;
            lBanco.setVisible(dia); banco.setVisible(dia);
            comoTexto.setVisible(dia && cria);
            if (quem == coluna || quem == op) {
                String j = dia && comoTexto.isSelected() ? "java.lang.String" : duas || dia || data() ? "java.util.Date" : o == CondicoesSql.Op.NA_LISTA || o == CondicoesSql.Op.FORA_DA_LISTA ? "java.util.Collection" : classe().isEmpty() ? "java.lang.String" : classe();
                for (int i = 0; i < TIPOS_JAVA.length; i++) if (TIPOS_JAVA[i][0].equals(j)) tipo.setSelectedIndex(i);
            }
            boolean lista = o == CondicoesSql.Op.NA_LISTA || o == CondicoesSql.Op.FORA_DA_LISTA;
            tipo.setEnabled(!lista);
            List<String> d = new ArrayList<>();
            if (cria) d.add(duas ? "Os parâmetros que não existem serão criados, para o sistema pedir ao usuário." : "O parâmetro " + de(v1) + " não existe: será criado" + (lista ? " como lista" : "") + ".");
            if (lista && com) d.add(param ? "Com a lista vazia, o relatório não filtra: vêm todas." : "Separe os valores com ponto e vírgula: SP; RJ.");
            else if (dia) d.add(o == CondicoesSql.Op.INICIO_DO_DIA ? "O dia entra inteiro, desde 00:00, mesmo que o sistema envie a data com hora." : "O último dia entra inteiro, até 23:59.");
            else if (o == CondicoesSql.Op.IGUAL && classe().equals("java.sql.Timestamp")) d.add("Esta coluna guarda data e hora: \"é igual a\" só acha a meia-noite. Prefira \"está no período\".");
            else if (o == CondicoesSql.Op.PARECE || o == CondicoesSql.Op.NAO_PARECE) d.add("Use % no lugar de qualquer texto: Maria%.");
            if (param && com && !lista && d.size() < 2) d.add("Se vier vazio, a condição não traz nenhuma linha.");
            aviso.setText(emSql.isSelected() || d.isEmpty() ? " " : "<html><div style='width:400px'>" + h(String.join(" ", d)) + "</div></html>");
        }

        String valor(JComboBox<String> c, String oque) throws ConsultaSql.NaoDa {
            String s = de(c);
            if (s.isEmpty()) throw new ConsultaSql.NaoDa("Preencha " + oque + ".");
            if (origem.getSelectedIndex() == 2) return s;
            if (origem.getSelectedIndex() == 0) {
                if (parametro(s) == null && !s.matches("[A-Za-z_]\\w*")) throw new ConsultaSql.NaoDa("O nome do parâmetro só pode ter letras, números e _, começando por letra.");
                return doDia() && chegaComoTexto(s) ? CondicoesSql.textoEmData("$P{" + s + "}", CondicoesSql.Banco.values()[banco.getSelectedIndex()]) : "$P{" + s + "}";
            }
            return fixo(s);
        }

        /** O valor digitado, escrito como o SQL espera pelo tipo da coluna. */
        String fixo(String s) throws ConsultaSql.NaoDa {
            String c = classe();
            CondicoesSql.Op o = operacao();
            if (data() || o == CondicoesSql.Op.INICIO_DO_DIA || o == CondicoesSql.Op.FIM_DO_DIA || o == CondicoesSql.Op.PERIODO) {
                try {
                    java.time.LocalDate d = java.time.LocalDate.parse(s, java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT));
                    return (banco.getSelectedIndex() == CondicoesSql.Banco.SQLSERVER.ordinal() ? "" : "DATE ") + "'" + d + "'";
                } catch (java.time.DateTimeException e) { throw new ConsultaSql.NaoDa("Escreva a data assim: 31/12/2026."); }
            }
            boolean parece = o == CondicoesSql.Op.PARECE || o == CondicoesSql.Op.NAO_PARECE, numero = s.matches("-?\\d+([.,]\\d+)?");
            if (!parece && numero && !c.equals("java.lang.String")) return s.replace(',', '.');
            if (!parece && !c.isEmpty() && !c.equals("java.lang.String") && !c.equals("java.lang.Boolean")) throw new ConsultaSql.NaoDa("A coluna guarda números: escreva um número, como 10 ou 1234,56.");
            return "'" + s.replace("'", "''") + "'";
        }

        String montar() throws ConsultaSql.NaoDa {
            if (emSql.isSelected()) return sql.getText();
            CondicoesSql.Op o = operacao();
            if (de(coluna).isEmpty()) throw new ConsultaSql.NaoDa("Escolha a coluna.");
            List<String> v = new ArrayList<>();
            boolean lista = o == CondicoesSql.Op.NA_LISTA || o == CondicoesSql.Op.FORA_DA_LISTA;
            if (lista && origem.getSelectedIndex() == 1) { for (String s : de(v1).split(";")) if (!s.isBlank()) v.add(fixo(s.trim())); if (v.isEmpty()) throw new ConsultaSql.NaoDa("Escreva os valores da lista."); }
            else if (!o.semValor()) v.add(valor(v1, o == CondicoesSql.Op.PERIODO ? "a data inicial" : origem.getSelectedIndex() == 0 ? "o parâmetro" : "o valor"));
            if (o == CondicoesSql.Op.PERIODO) v.add(valor(v2, "a data final"));
            return CondicoesSql.escrever(de(coluna), o, v, CondicoesSql.Banco.values()[banco.getSelectedIndex()]);
        }

        List<String[]> parametrosNovos() {
            List<String[]> l = new ArrayList<>();
            if (emSql.isSelected()) return l;
            CondicoesSql.Op o = operacao();
            boolean lista = o == CondicoesSql.Op.NA_LISTA || o == CondicoesSql.Op.FORA_DA_LISTA, duas = o == CondicoesSql.Op.PERIODO;
            String c = lista ? "java.util.Collection" : TIPOS_JAVA[tipo.getSelectedIndex()][0];
            if (novo(v1)) l.add(new String[]{de(v1), c, duas ? "Data inicial" : descricao.getText().trim()});
            if (duas && novo(v2) && !de(v2).equals(de(v1))) l.add(new String[]{de(v2), c, "Data final"});
            return l;
        }

        void perguntar(String titulo, Aplicar faz) {
            while (JOptionPane.showConfirmDialog(PainelCondicoes.this, this, titulo, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                try {
                    String s = montar();
                    List<String[]> novos = parametrosNovos();
                    for (String p : ConsultaSql.parametros(s)) if (parametro(p) == null && novos.stream().noneMatch(x -> x[0].equals(p)))
                        throw new ConsultaSql.NaoDa("O parâmetro " + p + " não existe. Desmarque \"Escrever em SQL\" para criá-lo aqui, ou use \"+ Novo\" no painel Dados.");
                    if (operacao() == CondicoesSql.Op.PERIODO && !emSql.isSelected() && de(v1).equals(de(v2))) throw new ConsultaSql.NaoDa("As duas datas precisam ser diferentes: uma para o começo e outra para o fim.");
                    if (banco.isVisible()) lembrarBanco(CondicoesSql.Banco.values()[banco.getSelectedIndex()]);
                    gravar.gravar(faz.faz(s), novos);
                    return;
                } catch (ConsultaSql.NaoDa e) { erro.setText("<html><div style='width:400px'>" + h(e.getMessage()) + "</div></html>"); }
            }
        }
    }

    /** O banco que a própria consulta revela; senão, o último escolhido. */
    static CondicoesSql.Banco bancoPadrao(String sql) {
        CondicoesSql.Banco b = CondicoesSql.Banco.peloSql(sql);
        String s = java.util.prefs.Preferences.userNodeForPackage(PainelCondicoes.class).get("condicoes.banco.nome", "");
        return b != null ? b : Arrays.stream(CondicoesSql.Banco.values()).filter(x -> x.name().equals(s)).findFirst().orElse(CondicoesSql.Banco.PADRAO);
    }

    static void lembrarBanco(CondicoesSql.Banco b) { java.util.prefs.Preferences.userNodeForPackage(PainelCondicoes.class).put("condicoes.banco.nome", b.name()); }
}
