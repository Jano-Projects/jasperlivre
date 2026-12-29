package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * A oficina de fórmulas (F7): todas as fórmulas do relatório numa lista, separadas pelo que fazem (filtro, valores,
 * totais, grupos, imprimir quando), com um editor em português, a validação enquanto se digita e o teste com o
 * JasperReports de verdade, linha a linha, antes de gravar.
 */
public class DialogoFormulas extends JDialog {

    private static final Color VERDE = new Color(0x2E8B57), VERDE_ESCURO = new Color(0x6FCF97), VERMELHO = new Color(0xC0392B), VERMELHO_ESCURO = new Color(0xF1948A), AMARELO = new Color(0xB9770E);

    private final Relatorio rel;
    private final Path arquivo;
    private final Supplier<Compilador.Versao> versao;
    /** O elemento selecionado na folha ao abrir a janela: é nele que entra um "Imprimir quando" novo. */
    private final Element selecionado;
    private final Consumer<Element> porNaFolha, irPara;

    private final DefaultMutableTreeNode raiz = new DefaultMutableTreeNode();
    private final JTree lista = new JTree(raiz);
    private final DefaultMutableTreeNode raizDados = new DefaultMutableTreeNode();
    private final JTree dados = new JTree(raizDados);
    private final JLabel titulo = new JLabel(), explicacao = new JLabel(), situacao = new JLabel(" "), resumoTeste = new JLabel(" "), dicaItem = new JLabel(" ");
    private final JTextField nome = new JTextField(18);
    private final JComboBox<String> calculo = new JComboBox<>(), reinicio = new JComboBox<>(), classe = new JComboBox<>(), fonte = new JComboBox<>();
    private final JLabel lNome = new JLabel("Nome"), lCalculo = new JLabel("Conta"), lReinicio = new JLabel("Volta a zero"), lClasse = new JLabel("Resultado");
    private final JRadioButton portugues = new JRadioButton("Português", true), emJava = new JRadioButton("Java");
    private final JTextArea texto = new JTextArea(6, 50);
    private final DefaultTableModel tabela = new DefaultTableModel() { @Override public boolean isCellEditable(int l, int c) { return false; } };
    private final JTable grade = new JTable(tabela);
    private final JButton testar = new JButton("Testar", Icones.de("jasper", 16)), salvar = new JButton("Salvar fórmula", Icones.de("salvar", 16)),
        excluir = new JButton("Excluir…"), naFolha = new JButton("Pôr na folha"), mostrar = new JButton("Mostrar no relatório");
    private final Box condicao = Box.createHorizontalBox();
    private final JPanel ondeFiltrar = new JPanel(new BorderLayout(10, 0));
    private final JLabel textoOnde = new JLabel();
    private final FaixaFluxo faixa = new FaixaFluxo(this::irParaEtapa);
    /** Abre a janela da consulta: true vai direto para as condições. */
    Consumer<Boolean> irConsulta;
    private final JComboBox<String> cCampo = new JComboBox<>(), cOperador = new JComboBox<>(), cJunta = new JComboBox<>(new String[]{"e", "ou"});
    private final JTextField cValor = new JTextField(8);
    private final javax.swing.Timer espera = new javax.swing.Timer(350, e -> validar());

    /** O que está no editor. no == null: fórmula nova. */
    private Formulas.Formula atual;
    private List<String[]> reinicios = List.of();
    private String original = "";
    private boolean carregando;
    private int validacoes, testes;
    private boolean valida;
    /** Nível de problema de cada dono de expressão, da conferência do relatório inteiro. */
    private Map<Element, Conferencia.Nivel> niveis = Map.of();
    /** Mudou alguma coisa no relatório? (para quem abriu a janela) */
    boolean mudou;

    public DialogoFormulas(Window dono, Relatorio rel, Path arquivo, Supplier<Compilador.Versao> versao, Element selecionado, Consumer<Element> porNaFolha, Consumer<Element> irPara) {
        super(dono, "Fórmulas do relatório", ModalityType.APPLICATION_MODAL);
        this.rel = rel; this.arquivo = arquivo; this.versao = versao; this.selecionado = selecionado; this.porNaFolha = porNaFolha; this.irPara = irPara;
        espera.setRepeats(false);

        // ---- lista à esquerda
        lista.setRootVisible(false);
        lista.setShowsRootHandles(true);
        lista.setRowHeight(22);
        ToolTipManager.sharedInstance().registerComponent(lista);
        lista.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        lista.setCellRenderer(new RenderizadorLista());
        lista.addTreeSelectionListener(e -> {
            if (carregando) return;
            Object o = no(lista);
            if (!(o instanceof Formulas.Formula f) || f == atual) return;
            if (!podeTrocar()) { selecionarNaLista(atual == null ? null : atual.no()); return; }
            abrir(f);
        });
        JButton nova = new JButton("+ Nova fórmula ▾");
        nova.addActionListener(e -> menuNova().show(nova, 0, nova.getHeight()));
        JPanel esq = new JPanel(new BorderLayout(0, 6));
        esq.add(nova, BorderLayout.NORTH);
        esq.add(new JScrollPane(lista));
        esq.setPreferredSize(new Dimension(250, 400));

        // ---- campos e funções à direita
        dados.setRootVisible(false);
        dados.setShowsRootHandles(true);
        dados.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean f, int r, boolean fo) {
                super.getTreeCellRendererComponent(t, v, s, ex, f, r, fo);
                Object o = ((DefaultMutableTreeNode) v).getUserObject();
                if (o instanceof String[] x) { setText(x[0]); setIcon(Icones.de(x[3], 14)); } else setIcon(null);
                return this;
            }
        });
        dados.addTreeSelectionListener(e -> dicaItem.setText(no(dados) instanceof String[] x ? html(x[2]) : " "));
        dados.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && no(dados) instanceof String[] x) inserir(x[1]); }
        });
        JPanel dir = new JPanel(new BorderLayout(0, 6));
        dir.add(secundario(new JLabel("Dois cliques inserem no cursor")), BorderLayout.NORTH);
        dir.add(new JScrollPane(dados));
        secundario(dicaItem);
        dicaItem.setPreferredSize(new Dimension(200, 48));
        dicaItem.setVerticalAlignment(SwingConstants.TOP);
        dir.add(dicaItem, BorderLayout.SOUTH);
        dir.setPreferredSize(new Dimension(240, 400));

        // ---- editor no meio
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 15f));
        secundario(explicacao);
        JButton abrirCondicoes = new JButton("Abrir as condições");
        abrirCondicoes.setToolTipText("Fecha esta janela e abre as condições da consulta");
        abrirCondicoes.addActionListener(e -> irParaEtapa(FaixaFluxo.Etapa.CONDICOES));
        JPanel ob = new JPanel(new GridBagLayout());
        ob.setOpaque(false);
        ob.add(abrirCondicoes);
        ondeFiltrar.add(textoOnde); ondeFiltrar.add(ob, BorderLayout.EAST);
        ondeFiltrar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 3, 0, 0, AMARELO), new EmptyBorder(2, 8, 2, 4)));
        for (String[] c : CALCULOS) calculo.addItem(c[1]);
        for (String[] t : TIPOS_JAVA) classe.addItem(t[0]);
        classe.setEditable(true);
        classe.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                return super.getListCellRendererComponent(l, PainelDados.nomeDe(TIPOS_JAVA, String.valueOf(v)), i, s, f);
            }
        });
        JPanel campos = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        for (JComponent c : new JComponent[]{lNome, nome, lCalculo, calculo, lReinicio, reinicio}) campos.add(c);
        ButtonGroup g = new ButtonGroup();
        g.add(portugues); g.add(emJava);
        portugues.setToolTipText("Escreva como se fala: se {VALOR} > 1000 então \"Alto\" senão \"Normal\". O editor traduz para o JasperReports.");
        emJava.setToolTipText("A expressão como o JasperReports guarda: $F{VALOR}.doubleValue() > 1000 ? \"Alto\" : \"Normal\"");
        JPanel modo = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        modo.add(new JLabel("Escrever em")); modo.add(portugues); modo.add(emJava); modo.add(Box.createHorizontalStrut(12)); modo.add(lClasse); modo.add(classe);
        ActionListener trocou = e -> trocarModo();
        portugues.addActionListener(trocou); emJava.addActionListener(trocou);

        for (String[] o : OPERADORES) cOperador.addItem(o[0]);
        cOperador.addActionListener(e -> cValor.setEnabled(!OPERADORES[Math.max(0, cOperador.getSelectedIndex())][1].contains("vazio")));
        cCampo.setPrototypeDisplayValue("{NOME_CAMPO}");
        cValor.setToolTipText("Um valor (o editor põe as aspas ou o # da data), ou outro campo entre chaves: {CAMPO}");
        JButton acrescentar = new JButton("Acrescentar");
        acrescentar.addActionListener(e -> acrescentarCondicao());
        cValor.addActionListener(e -> acrescentarCondicao());
        for (JComponent c : new JComponent[]{new JLabel("Condição"), cJunta, cCampo, cOperador, cValor, acrescentar}) { condicao.add(c); condicao.add(Box.createHorizontalStrut(4)); }
        cJunta.setPrototypeDisplayValue("ou");
        cJunta.setToolTipText("Como juntar com a condição que já está escrita");
        condicao.setMaximumSize(new Dimension(Integer.MAX_VALUE, cCampo.getPreferredSize().height));

        texto.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        texto.setLineWrap(true);
        texto.setWrapStyleWord(true);
        texto.setTabSize(4);
        javax.swing.event.DocumentListener ouve = new javax.swing.event.DocumentListener() {
            void m() { if (!carregando) { valida = false; situacao.setText(" "); espera.restart(); botoes(); if (tabela.getRowCount() > 0) resumo("A fórmula mudou depois deste teste: teste de novo.", false); } }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { m(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { m(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { m(); }
        };
        texto.getDocument().addDocumentListener(ouve);
        nome.getDocument().addDocumentListener(ouve);
        ActionListener mudouCombo = e -> { if (!carregando) { espera.restart(); botoes(); } };
        calculo.addActionListener(mudouCombo); reinicio.addActionListener(mudouCombo); classe.addActionListener(mudouCombo);
        situacao.setVerticalAlignment(SwingConstants.TOP);
        situacao.setPreferredSize(new Dimension(300, 52));

        JPanel cab = new JPanel();
        cab.setLayout(new BoxLayout(cab, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[]{titulo, explicacao, ondeFiltrar, campos, modo, condicao}) { c.setAlignmentX(LEFT_ALIGNMENT); cab.add(c); cab.add(Box.createVerticalStrut(4)); }
        JPanel sulEditor = new JPanel(new BorderLayout(0, 4));
        sulEditor.add(situacao);
        JPanel acoes = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton b : new JButton[]{salvar, naFolha, mostrar, excluir}) acoes.add(b);
        sulEditor.add(acoes, BorderLayout.SOUTH);
        JPanel editor = new JPanel(new BorderLayout(0, 6));
        editor.add(cab, BorderLayout.NORTH);
        editor.add(new JScrollPane(texto));
        leitura.setEditable(false); leitura.setLineWrap(true); leitura.setWrapStyleWord(true);
        leitura.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        leitura.setBackground(editor.getBackground());
        painelLeitura.setBorder(BorderFactory.createTitledBorder("O que ela faz, em português (só leitura: a fórmula não muda)"));
        painelLeitura.add(new JScrollPane(leitura));
        painelLeitura.setPreferredSize(new Dimension(300, 130));
        JPanel baixoEditor = new JPanel(new BorderLayout(0, 6));
        baixoEditor.add(painelLeitura, BorderLayout.NORTH); baixoEditor.add(sulEditor);
        editor.add(baixoEditor, BorderLayout.SOUTH);

        // ---- teste embaixo
        JPanel teste = new JPanel(new BorderLayout(0, 4));
        teste.setBorder(BorderFactory.createTitledBorder("Teste com o JasperReports"));
        JPanel barra = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton params = new JButton("Parâmetros…");
        params.setToolTipText("Os valores dos parâmetros usados no teste (os mesmos da prévia real)");
        params.addActionListener(e -> editarParametros());
        params.setEnabled(!rel.parametros().isEmpty());
        for (JComponent c : new JComponent[]{testar, new JLabel("com"), fonte, params, resumoTeste}) barra.add(c);
        montarFontes();
        teste.add(barra, BorderLayout.NORTH);
        grade.setAutoCreateRowSorter(false);
        grade.setFillsViewportHeight(true);
        teste.add(new JScrollPane(grade));
        testar.setToolTipText("Calcula a fórmula em cada linha dos dados, no próprio JasperReports (Ctrl+Enter)");
        testar.addActionListener(e -> testar());
        JSplitPane meio = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editor, teste);
        meio.setResizeWeight(0.55);
        meio.setBorder(null);

        salvar.addActionListener(e -> salvar());
        excluir.addActionListener(e -> excluir());
        naFolha.setToolTipText("Fecha a janela; depois, clique na folha onde o valor deve aparecer");
        naFolha.addActionListener(e -> { if (podeTrocar() && atual.no() != null) { Element v = atual.dono(); dispose(); porNaFolha.accept(v); } });
        mostrar.addActionListener(e -> { if (podeTrocar() && atual.no() != null) { Element v = atual.dono(); dispose(); irPara.accept(v); } });

        JSplitPane d2 = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, meio, dir), d1 = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esq, d2);
        d2.setResizeWeight(1); d2.setBorder(null); d1.setBorder(new EmptyBorder(10, 10, 4, 10));
        d1.setDividerLocation(250);
        esq.setMinimumSize(new Dimension(200, 100));
        JButton fechar = new JButton("Fechar"), ajuda = new JButton("Ajuda");
        fechar.addActionListener(e -> fechar());
        ajuda.addActionListener(e -> Ajuda.mostrar(this, "formulas"));
        JPanel sul = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        if (Janela.de(this) != null) sul.add(Janela.de(this).botaoDoAprendiz());
        sul.add(ajuda); sul.add(fechar);
        add(faixa, BorderLayout.NORTH);
        add(d1);
        add(sul, BorderLayout.SOUTH);
        getRootPane().registerKeyboardAction(e -> fechar(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> testar(), KeyStroke.getKeyStroke("ctrl ENTER"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> { if (salvar.isEnabled()) salvar(); }, KeyStroke.getKeyStroke("ctrl S"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { fechar(); } @Override public void windowOpened(WindowEvent e) { (nome.isVisible() ? nome : texto).requestFocusInWindow(); } });

        montarLista();
        List<Formulas.Formula> l = Formulas.todas(rel);
        if (l.isEmpty()) nova(Formulas.Tipo.VALOR); else { abrir(l.get(0)); selecionarNaLista(l.get(0).no()); }
        conferirTudo();
        setSize(1180, 820);
        setLocationRelativeTo(dono);
    }

    // ------------------------------------------------------------------ lista

    private static Object no(JTree t) {
        TreePath p = t.getSelectionPath();
        return p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
    }

    private static JLabel secundario(JLabel l) { l.setForeground(Tema.textoSecundario()); l.setFont(l.getFont().deriveFont(12f)); return l; }

    static String html(String s) { return "<html>" + s.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</html>"; }

    private void irParaEtapa(FaixaFluxo.Etapa e) {
        if (e == FaixaFluxo.Etapa.FORMULAS || irConsulta == null || !podeTrocar()) return;
        dispose();
        SwingUtilities.invokeLater(() -> irConsulta.accept(e == FaixaFluxo.Etapa.CONDICOES));
    }

    /** No filtro, diz se a regra poderia ir para a consulta, onde o banco nem envia as outras linhas. */
    private void explicarOnde() {
        ondeFiltrar.setVisible(filtro(atual));
        if (!filtro(atual)) return;
        String t = texto.getText();
        boolean pt = portugues.isSelected();
        Set<String> variaveis = nomes(t, pt ? "\\{@([^}]*)}" : "\\$V\\{([^}]*)}"), camposUsados = nomes(t, pt ? "\\{([^@?}][^}]*)}" : "\\$F\\{([^}]*)}");
        ConsultaSql q = new ConsultaSql(Dependencias.consultaDe(rel, atual.conjunto()));
        List<String> doBanco = camposUsados.stream().filter(c -> q.coluna(c) != null).toList();
        textoOnde.setText("<html><div style='width:300px'>" + (variaveis.isEmpty() && !camposUsados.isEmpty() && doBanco.size() == camposUsados.size()
            ? "<b>Esta regra pode ir para a consulta.</b> " + esc(String.join(", ", doBanco)) + (doBanco.size() == 1 ? " vem" : " vêm") + " direto do banco: nas condições, as outras linhas nem são enviadas, e o relatório sai mais rápido."
            : !variaveis.isEmpty() ? "<b>O lugar certo é aqui.</b> A regra usa " + esc(String.join(", ", variaveis)) + ", que só existe depois que o relatório calcula."
            : "<b>Para escolher quais registros buscar, prefira as condições da consulta.</b> Aqui o banco envia tudo, e o relatório descarta. Use este filtro quando a regra depender de uma fórmula.") + "</div></html>");
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

    private static Set<String> nomes(String texto, String padrao) {
        Set<String> s = new LinkedHashSet<>();
        for (java.util.regex.Matcher m = java.util.regex.Pattern.compile(padrao).matcher(texto); m.find(); ) s.add(m.group(1));
        return s;
    }

    private void montarLista() {
        faixa.atualizar(FaixaFluxo.Etapa.FORMULAS, rel, rel.raiz());
        boolean antes = carregando;
        carregando = true;
        raiz.removeAllChildren();
        List<Formulas.Formula> todas = Formulas.todas(rel);
        for (Formulas.Tipo t : Formulas.Tipo.values()) {
            List<Formulas.Formula> l = todas.stream().filter(f -> f.tipo() == t).toList();
            if (l.isEmpty() && t.ordinal() > Formulas.Tipo.TOTAL.ordinal()) continue;
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(t);
            for (Formulas.Formula f : l) n.add(new DefaultMutableTreeNode(f));
            raiz.add(n);
        }
        ((DefaultTreeModel) lista.getModel()).reload();
        for (int i = lista.getRowCount() - 1; i >= 0; i--)
            if (((DefaultMutableTreeNode) lista.getPathForRow(i).getLastPathComponent()).getUserObject() != Formulas.Tipo.OUTRA) lista.expandRow(i);
        carregando = antes;
    }

    private void selecionarNaLista(Element no) {
        boolean antes = carregando;
        carregando = true;
        lista.clearSelection();
        if (no != null) for (Enumeration<?> e = raiz.depthFirstEnumeration(); e.hasMoreElements(); ) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.nextElement();
            if (n.getUserObject() instanceof Formulas.Formula f && f.no() == no) { TreePath p = new TreePath(n.getPath()); lista.setSelectionPath(p); mostrarLinha(lista, p); break; }
        }
        carregando = antes;
    }

    /** Rola até a linha sem andar para o lado: com nomes longos, o começo deles ficaria escondido. */
    static void mostrarLinha(JTree t, TreePath p) {
        Rectangle r = t.getPathBounds(p);
        if (r != null) t.scrollRectToVisible(new Rectangle(0, r.y, 1, r.height));
    }

    private final class RenderizadorLista extends DefaultTreeCellRenderer {
        @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean folha, int r, boolean fo) {
            super.getTreeCellRendererComponent(t, v, s, ex, folha, r, fo);
            Object o = ((DefaultMutableTreeNode) v).getUserObject();
            setFont(t.getFont());
            setToolTipText(null);
            if (o instanceof Formulas.Tipo x) {
                int n = ((DefaultMutableTreeNode) v).getChildCount();
                setText(x.titulo + (n == 0 ? "" : " (" + n + ")"));
                setFont(t.getFont().deriveFont(Font.BOLD));
                setIcon(null);
                setToolTipText(x.explicacao);
            } else if (o instanceof Formulas.Formula f) {
                Conferencia.Nivel n = niveis.get(f.dono()), m = niveis.get(f.no());
                if (n == null || m != null && m.compareTo(n) < 0) n = m;
                setText((n == Conferencia.Nivel.ERRO ? "✘ " : n == Conferencia.Nivel.AVISO ? "⚠ " : niveis == NAO_CONFERIDO ? "" : "✔ ") + f.nome());
                if (!s && n == Conferencia.Nivel.ERRO) setForeground(vermelho());
                setIcon(null);
                setToolTipText(html(FormulaSimples.legivel(f.texto())));
            }
            return this;
        }
    }

    private static final Map<Element, Conferencia.Nivel> NAO_CONFERIDO = new HashMap<>();
    private static Color vermelho() { return Tema.escuro() ? VERMELHO_ESCURO : VERMELHO; }
    private static Color verde() { return Tema.escuro() ? VERDE_ESCURO : VERDE; }

    /** Confere o relatório inteiro em segundo plano, para marcar na lista o que está certo e o que não está. */
    private void conferirTudo() {
        niveis = NAO_CONFERIDO;
        Relatorio copia;
        try { copia = new Relatorio(rel.xml()); } catch (Exception e) { return; }   // a conferência roda noutra thread: não pode ver o relatório mudando
        List<Formulas.Formula> aqui = Formulas.todas(rel), la = Formulas.todas(copia);
        new SwingWorker<Conferencia.Resultado, Void>() {
            @Override protected Conferencia.Resultado doInBackground() { return Conferencia.conferir(copia, Conferencia.classpathPadrao.get()); }
            @Override protected void done() {
                try {
                    Map<Element, Conferencia.Nivel> m = new HashMap<>();
                    for (Conferencia.Problema p : get().problemas) if (p.alvo != null && p.nivel != Conferencia.Nivel.DICA)
                        for (int i = 0; i < Math.min(aqui.size(), la.size()); i++)
                            if (la.get(i).no() == p.alvo || la.get(i).dono() == p.alvo) m.merge(la.get(i).no() == p.alvo ? aqui.get(i).no() : aqui.get(i).dono(), p.nivel, (a, b) -> a.compareTo(b) < 0 ? a : b);
                    niveis = m;
                    lista.repaint();
                } catch (Exception e) { System.err.println("Fórmulas: conferência não terminou: " + e); }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ abrir e criar

    private JPopupMenu menuNova() {
        JPopupMenu m = new JPopupMenu();
        Object[][] op = {
            {Formulas.Tipo.VALOR, "Fórmula de valor", "Calcula um valor em cada linha, para mostrar ou usar noutra fórmula", "expressao"},
            {Formulas.Tipo.TOTAL, "Total ou contagem", "Soma, conta, tira a média…, no relatório todo ou por grupo", "versoes"},
            {Formulas.Tipo.FILTRO, "Filtro do relatório", "Descarta linhas depois que o banco já as enviou", "buscar"},
            {Formulas.Tipo.QUANDO, "Imprimir quando", "Mostra ou esconde o elemento selecionado na folha", "pagina"}};
        for (Object[] o : op) {
            JMenuItem i = new JMenuItem((String) o[1], Icones.de((String) o[3], 16));
            i.setToolTipText((String) o[2]);
            Formulas.Tipo t = (Formulas.Tipo) o[0];
            if (t == Formulas.Tipo.QUANDO && (selecionado == null || reportElement(selecionado) == null)) {
                i.setEnabled(false);
                i.setToolTipText("Selecione um elemento na folha antes de abrir esta janela");
            }
            i.addActionListener(e -> { if (podeTrocar()) nova(t); });
            m.add(i);
        }
        return m;
    }

    /** Começa uma fórmula nova do tipo pedido (ou abre a que já existe, se só pode haver uma). */
    void nova(Formulas.Tipo t) {
        Element r = rel.raiz();
        for (Formulas.Formula f : Formulas.todas(rel)) {
            boolean ja = t == Formulas.Tipo.FILTRO && f.tipo() == t && f.conjunto() == r
                || t == Formulas.Tipo.QUANDO && f.no() == filho(reportElement(selecionado), "printWhenExpression");
            if (ja) { abrir(f); selecionarNaLista(f.no()); return; }
        }
        selecionarNaLista(null);
        String n = switch (t) {
            case FILTRO -> "Filtro do relatório";
            case QUANDO -> rel.descricao(selecionado);
            default -> Formulas.nomeLivre(r, t == Formulas.Tipo.TOTAL ? "TOTAL" : "FORMULA");
        };
        Element c = t == Formulas.Tipo.QUANDO ? datasetDe(selecionado) : r;
        abrir(new Formulas.Formula(t, n, t == Formulas.Tipo.QUANDO ? selecionado : null, null, c, "", t == Formulas.Tipo.FILTRO || t == Formulas.Tipo.QUANDO ? "java.lang.Boolean" : null));
        if (nome.isVisible()) { nome.requestFocusInWindow(); nome.selectAll(); } else texto.requestFocusInWindow();
    }

    /** Abre a fórmula de uma variável, elemento ou expressão do relatório; false se ela não está na lista. */
    boolean abrirEm(Element el) {
        for (Formulas.Formula f : Formulas.todas(rel)) if (f.no() == el || f.dono() == el) { abrir(f); selecionarNaLista(f.no()); return true; }
        return false;
    }

    private void abrir(Formulas.Formula f) {
        carregando = true;
        atual = f;
        boolean variavel = f.tipo() == Formulas.Tipo.VALOR || f.tipo() == Formulas.Tipo.TOTAL, total = f.tipo() == Formulas.Tipo.TOTAL;
        titulo.setText(f.no() == null ? switch (f.tipo()) { case FILTRO -> "Novo filtro"; case QUANDO -> "Imprimir quando: " + f.nome(); case TOTAL -> "Novo total"; default -> "Nova fórmula"; }
            : f.tipo() == Formulas.Tipo.QUANDO ? "Imprimir quando: " + f.nome() : f.nome());
        explicacao.setText(f.tipo().explicacao);
        Element v = variavel && f.no() != null ? f.dono() : null;
        nome.setText(v != null ? v.getAttribute("name") : f.nome());
        for (JComponent c : new JComponent[]{lNome, nome}) c.setVisible(variavel);
        for (JComponent c : new JComponent[]{lCalculo, calculo, lReinicio, reinicio}) c.setVisible(total);
        if (total) {
            String calc = v == null ? "Sum" : v.getAttribute("calculation").isEmpty() ? "Nothing" : v.getAttribute("calculation");
            calculo.setSelectedIndex(1);
            for (int i = 0; i < CALCULOS.length; i++) if (CALCULOS[i][0].equals(calc)) calculo.setSelectedIndex(i);
            reinicios = new ArrayList<>();
            reinicios.add(new String[]{"Report", "Nunca (total do relatório)", null});
            for (Element g : filhos(f.conjunto(), "group")) reinicios.add(new String[]{"Group", "A cada grupo " + g.getAttribute("name"), g.getAttribute("name")});
            if (f.conjunto() == rel.raiz()) { reinicios.add(new String[]{"Page", "A cada página", null}); reinicios.add(new String[]{"Column", "A cada coluna", null}); }
            reinicios.add(new String[]{"None", "Nunca acumula", null});
            reinicio.removeAllItems();
            for (String[] r : reinicios) reinicio.addItem(r[1]);
            String rt = v == null || v.getAttribute("resetType").isEmpty() ? "Report" : v.getAttribute("resetType"), rg = v == null ? "" : v.getAttribute("resetGroup");
            for (int i = 0; i < reinicios.size(); i++) if (reinicios.get(i)[0].equals(rt) && (reinicios.get(i)[2] == null || reinicios.get(i)[2].equals(rg))) reinicio.setSelectedIndex(i);
        }
        classe.setSelectedItem(v != null && !v.getAttribute("class").isEmpty() ? v.getAttribute("class") : total ? "java.math.BigDecimal" : "java.lang.String");
        String pt = f.texto().isBlank() ? "" : emPortugues(f);
        portugues.setSelected(pt != null);
        emJava.setSelected(pt == null);
        texto.setText(pt != null ? pt : f.texto());
        texto.setCaretPosition(0);
        montarDados();
        tabela.setRowCount(0); tabela.setColumnCount(0);
        resumoTeste.setText(" ");
        carregando = false;
        original = estado();
        validar();
        botoes();
    }

    /** Em português: a fórmula guardada assim, ou um campo sozinho; null quando ela foi escrita em Java. */
    private String emPortugues(Formulas.Formula f) {
        String s = FormulaSimples.emPortugues(f.texto(), f.conjunto(), filtro(f));
        if (s != null) return s;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$([FPV])\\{([^}]*)}").matcher(f.texto().trim());
        if (!m.matches()) return null;
        s = "{" + (m.group(1).equals("P") ? "?" : m.group(1).equals("V") ? "@" : "") + m.group(2) + "}";
        try { FormulaSimples.traduzir(s, f.conjunto(), filtro(f)); return s; } catch (FormulaSimples.Erro e) { return null; }
    }

    private static boolean filtro(Formulas.Formula f) { return f.tipo() == Formulas.Tipo.FILTRO; }

    private String estado() { return String.join("\u0001", texto.getText(), nome.getText(), String.valueOf(calculo.getSelectedIndex()), String.valueOf(reinicio.getSelectedIndex()), emJava.isSelected() ? String.valueOf(classe.getSelectedItem()) : ""); }

    private boolean alterada() { return !estado().equals(original); }

    private void botoes() {
        boolean variavel = atual.tipo() == Formulas.Tipo.VALOR || atual.tipo() == Formulas.Tipo.TOTAL, existe = atual.no() != null;
        salvar.setEnabled(alterada() && !texto.getText().isBlank());
        naFolha.setVisible(variavel && atual.conjunto() == rel.raiz());
        naFolha.setEnabled(existe);
        mostrar.setVisible(!variavel && atual.tipo() != Formulas.Tipo.FILTRO);
        mostrar.setEnabled(existe);
        excluir.setVisible(variavel || atual.tipo() == Formulas.Tipo.FILTRO || atual.tipo() == Formulas.Tipo.QUANDO);
        excluir.setEnabled(existe);
        condicao.setVisible(portugues.isSelected() && cCampo.getItemCount() > 0 && atual.tipo() != Formulas.Tipo.TOTAL && atual.tipo() != Formulas.Tipo.GRUPO);
        boolean tipo = emJava.isSelected() && variavel;
        lClasse.setVisible(tipo); classe.setVisible(tipo);
        testar.setEnabled(testavel() && !texto.getText().isBlank());
        testar.setToolTipText(testavel() ? "Calcula a fórmula em cada linha dos dados, no próprio JasperReports (Ctrl+Enter)" : "Esta expressão depende do lugar onde está: veja o resultado na prévia real (F6)");
    }

    private boolean testavel() { return atual.tipo() != Formulas.Tipo.OUTRA && atual.conjunto().getTagName().matches("jasperReport|subDataset"); }

    private void trocarModo() {
        if (carregando) return;
        String t = texto.getText();
        carregando = true;
        try {
            if (emJava.isSelected()) {
                if (!t.isBlank()) try {
                    FormulaSimples.Traducao tr = FormulaSimples.traduzir(t, atual.conjunto(), filtro(atual));
                    texto.setText(tr.java());
                    if (atual.tipo() != Formulas.Tipo.TOTAL) classe.setSelectedItem(tr.classe());
                } catch (FormulaSimples.Erro e) { /* fica o texto, para a pessoa aproveitar o que quiser */ }
            } else if (!t.isBlank()) {
                Formulas.Formula f = atual;
                String pt = emPortugues(new Formulas.Formula(f.tipo(), f.nome(), f.dono(), f.no(), f.conjunto(), t, f.esperado()));
                if (pt == null) try {
                    // voltou sem mexer no Java: devolve o português que estava
                    String antes = original.split("\u0001", -1)[0];
                    if (FormulaSimples.traduzir(antes, f.conjunto(), filtro(f)).java().equals(t)) pt = antes;
                } catch (FormulaSimples.Erro e) { /* não era português */ }
                if (pt != null) texto.setText(pt);
                else if (isShowing() && JOptionPane.showConfirmDialog(this, "Esta fórmula foi escrita em Java, e não dá para traduzi-la de volta.\nComeçar de novo em português? (nada é gravado até você salvar)",
                    "Escrever em português", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) texto.setText("");
                else emJava.setSelected(true);
            }
        } finally { carregando = false; }
        montarDados();
        validar();
        botoes();
    }

    // ------------------------------------------------------------------ campos, funções e condição pronta

    static final String[][] OPERADORES = {{"é igual a", "="}, {"é diferente de", "<>"}, {"é maior que", ">"}, {"é maior ou igual a", ">="}, {"é menor que", "<"}, {"é menor ou igual a", "<="},
        {"contém", "contém"}, {"começa com", "começa com"}, {"termina com", "termina com"}, {"está vazio", "está vazio"}, {"não está vazio", "não está vazio"}};

    private void montarDados() {
        boolean pt = portugues.isSelected();
        raizDados.removeAllChildren();
        Element c = atual.conjunto();
        Object[][] grupos = {{"Campos", "field", pt ? "{%s}" : "$F{%s}", "campo"}, {"Parâmetros", "parameter", pt ? "{?%s}" : "$P{%s}", "texto"}, {"Fórmulas e totais", "variable", pt ? "{@%s}" : "$V{%s}", "versoes"}};
        String antes = (String) cCampo.getSelectedItem();
        cCampo.removeAllItems();
        for (Object[] g : grupos) {
            List<Element> l = filhos(c, (String) g[1]);
            if (g[1].equals("variable")) l = l.stream().filter(v -> !v.getAttribute("name").equals(atual.nome()) && !(filtro(atual) && pt && !Formulas.ehFormula(v))).toList();
            if (l.isEmpty()) continue;
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(g[0] + " (" + l.size() + ")");
            for (Element e : l) {
                String cls = e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class"), ref = String.format((String) g[2], e.getAttribute("name"));
                n.add(new DefaultMutableTreeNode(new String[]{e.getAttribute("name"), ref + "|", ref + " · " + PainelDados.nomeDe(TIPOS_JAVA, cls), (String) g[3]}));
                if (pt) cCampo.addItem(ref);
            }
            raizDados.add(n);
        }
        cCampo.setSelectedItem(antes);
        if (cCampo.getSelectedIndex() < 0 && cCampo.getItemCount() > 0) cCampo.setSelectedIndex(0);
        if (pt) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode("Decisões e comparações");
            for (String[] x : new String[][]{{"se … então … senão …", "se | então  senão ", "Escolhe um valor conforme a condição. Sem o senão, fica vazio."},
                {"e", " e |", "As duas condições precisam valer."}, {"ou", " ou |", "Basta uma das condições valer."}, {"não", "não (|)", "Inverte a condição."},
                {"entre … e …", " entre | e ", "De um valor até o outro, incluindo os dois."}, {"em (…; …)", " em (|)", "O valor é um dos da lista."}, {"contém", " contém \"|\"", "O texto tem esse trecho."},
                {"está vazio", " está vazio|", "O campo veio sem valor."}, {"data fixa", "#|01/01/2026#", "Uma data vai entre #."}, {"juntar textos", " & |", "Junta textos, números e datas num texto só."}})
                n.add(new DefaultMutableTreeNode(new String[]{x[0], x[1], x[2], "expressao"}));
            raizDados.add(n);
            Map<String, DefaultMutableTreeNode> gs = new LinkedHashMap<>();
            for (String[] f : FormulaSimples.FUNCOES) gs.computeIfAbsent(f[0], k -> new DefaultMutableTreeNode("Funções: " + k.toLowerCase())).add(new DefaultMutableTreeNode(new String[]{f[1], f[2], f[3], "expressao"}));
            gs.values().forEach(raizDados::add);
        } else for (Object[] g : DialogoExpressao.FUNCOES) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(g[0]);
            for (String[] f : (String[][]) g[1]) n.add(new DefaultMutableTreeNode(new String[]{f[0], f[1], f[2], "expressao"}));
            raizDados.add(n);
        }
        ((DefaultTreeModel) dados.getModel()).reload();
        for (int i = Math.min(3, dados.getRowCount() - 1); i >= 0; i--) dados.expandRow(i);
    }

    private void inserir(String t) {
        int cursor = t.indexOf('|');
        String limpo = t.replace("|", "");
        int pos = texto.getSelectionStart();
        if (pos == 0 || pos > 0 && Character.isWhitespace(texto.getText().charAt(pos - 1))) { String sem = limpo.stripLeading(); cursor -= limpo.length() - sem.length(); limpo = sem; }
        texto.replaceSelection(limpo);
        texto.setCaretPosition(pos + Math.max(0, cursor));
        texto.requestFocusInWindow();
    }

    /** Escreve a condição escolhida nas listas, pondo as aspas do texto ou o # da data conforme o tipo do campo. */
    void acrescentarCondicao() {
        String campo = (String) cCampo.getSelectedItem(), op = OPERADORES[Math.max(0, cOperador.getSelectedIndex())][1], v = cValor.getText().trim(), t = campo + " " + op;
        if (campo == null) return;
        if (!op.contains("vazio")) {
            FormulaSimples.Tipo tipo = FormulaSimples.Tipo.TEXTO;
            try { tipo = FormulaSimples.traduzir(campo, atual.conjunto(), false).tipo(); } catch (FormulaSimples.Erro e) { /* tipo desconhecido: vai como texto */ }
            if (v.isEmpty() && tipo != FormulaSimples.Tipo.TEXTO) { problema("Escreva o valor para comparar com " + campo + "."); cValor.requestFocusInWindow(); return; }
            if (!v.matches("\\{[^}]+}|\".*\"|#.*#")) switch (tipo) {
                case TEXTO: v = "\"" + v.replace("\"", "\\\"") + "\""; break;
                case DATA: if (v.matches("\\d{1,2}/\\d{1,2}/\\d{4}( \\d{1,2}:\\d{2})?")) v = "#" + v + "#"; break;
                case NUMERO: v = v.replaceAll("\\.(?=\\d{3}(\\D|$))", v.contains(",") ? "" : "."); break;
                default: break;
            }
            t += " " + v;
        }
        String antes = texto.getText().stripTrailing();
        texto.setText(antes.isEmpty() ? t : antes + "\n" + cJunta.getSelectedItem() + " " + t);
        cValor.setText("");
    }

    // ------------------------------------------------------------------ validar

    private void problema(String m) { situacao.setForeground(vermelho()); situacao.setText(html("✘ " + m)); }

    private record Pronta(String expressao, String classe, FormulaSimples.Tipo tipo) { }

    /** A expressão que vai para o .jrxml. */
    private Pronta pronta() throws FormulaSimples.Erro {
        String t = texto.getText().trim();
        if (emJava.isSelected()) return new Pronta(t, String.valueOf(classe.getSelectedItem()).trim(), null);
        FormulaSimples.Traducao tr = FormulaSimples.traduzir(t, atual.conjunto(), filtro(atual));
        if (atual.tipo() == Formulas.Tipo.QUANDO && tr.tipo() != FormulaSimples.Tipo.LOGICO)
            throw new FormulaSimples.Erro("\"Imprimir quando\" precisa ser uma condição (sim ou não), e isto é " + tr.tipo().nome + ". Ex.: " + (t.length() < 30 ? t : "{VALOR}") + (tr.tipo() == FormulaSimples.Tipo.NUMERO ? " > 0" : " não está vazio"), 0);
        String x = FormulaSimples.guardar(t, tr);
        // um campo sozinho não precisa da tradução com o comentário
        if (tr.java().matches("\\$[FPV]\\{[^}]*}")) x = tr.java();
        return new Pronta(x, tr.classe(), tr.tipo());
    }

    private String calculoEscolhido() { return CALCULOS[Math.max(0, calculo.getSelectedIndex())][0]; }

    /** A classe da variável de um total: contagem é sempre inteira, as outras contas seguem o que está sendo acumulado. */
    private String classeDoTotal(Pronta p) {
        if (calculoEscolhido().matches("Count|DistinctCount")) return "java.lang.Integer";
        // um campo sozinho entra na conta com o tipo dele: Double, Integer… somam, mas a média de inteiros perderia as casas
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$([FPV])\\{([^}]*)}").matcher(p.expressao);
        if (portugues.isSelected() && m.matches()) for (Element e : filhos(atual.conjunto(), m.group(1).equals("F") ? "field" : m.group(1).equals("P") ? "parameter" : "variable"))
            if (e.getAttribute("name").equals(m.group(2))) return e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class");
        return p.classe;
    }

    private String erroAntesDeConferir(Pronta p) {
        boolean total = atual.tipo() == Formulas.Tipo.TOTAL;
        if (total || atual.tipo() == Formulas.Tipo.VALOR) {
            String n = nome.getText().trim(), velho = atual.no() == null ? "" : atual.dono().getAttribute("name");
            if (!n.matches("[A-Za-z_][A-Za-z0-9_]*")) return "Dê um nome só com letras, números e _ (sem espaços nem acentos).";
            if (!n.equals(velho) && existe(atual.conjunto(), "variable", n)) return "Já existe uma fórmula ou total com o nome " + n + ".";
            String volta = Formulas.circular(atual.conjunto(), velho.isEmpty() ? n : velho, p.expressao);
            if (volta != null && !(emJava.isSelected() && volta.equals(velho + " → " + velho))) return "A fórmula acaba usando a si mesma: " + volta + ".";
        }
        if (total && calculoEscolhido().matches("Sum|Average|StandardDeviation|Variance") && !classeDoTotal(p).matches(".*(BigDecimal|Integer|Long|Double|Float|Short|Number)"))
            return PainelDados.nomeDe(CALCULOS, calculoEscolhido()) + " só funciona com números. Para texto ou data, use Contagem, Menor ou Maior valor" + (p.tipo == FormulaSimples.Tipo.TEXTO ? ", ou numero(…) para transformar o texto em número" : "") + ".";
        return null;
    }

    private final JTextArea leitura = new JTextArea();
    private final JPanel painelLeitura = new JPanel(new BorderLayout());

    /** Uma fórmula em Java ganha, embaixo, a leitura em português: os relatórios antigos têm muitas. */
    private void lerEmPortugues() {
        String s = emJava.isSelected() ? LeituraJava.ler(texto.getText(), atual.conjunto()) : null;
        boolean mostra = s != null && texto.getText().trim().length() > 25;
        if (mostra && !s.equals(leitura.getText())) { leitura.setText(s); leitura.setCaretPosition(0); }
        if (painelLeitura.isVisible() != mostra) { painelLeitura.setVisible(mostra); revalidate(); }
    }

    private void validar() {
        explicarOnde();
        lerEmPortugues();
        espera.stop();
        int minha = ++validacoes;
        valida = false;
        if (texto.getText().isBlank()) {
            situacao.setForeground(Tema.textoSecundario());
            situacao.setText(html(portugues.isSelected() ? switch (atual.tipo()) {
                case FILTRO -> "Ex.: {VALOR} > 100 e {SITUACAO} = \"Aberto\"";
                case TOTAL -> "O que acumular em cada linha. Ex.: {VALOR}, ou {QUANTIDADE} * {PRECO}, ou se {TIPO} = \"D\" então {VALOR} senão 0";
                case QUANDO -> "Ex.: {DESCONTO} > 0";
                default -> "Ex.: se {VALOR} > 1000 então \"Alto\" senão \"Normal\""; } : "Escreva a expressão em Java."));
            return;
        }
        Pronta p;
        try { p = pronta(); } catch (FormulaSimples.Erro e) { problema(e.getMessage()); return; }
        String erro = erroAntesDeConferir(p);
        if (erro != null) { problema(erro); return; }
        situacao.setForeground(Tema.textoSecundario());
        situacao.setText("Conferindo…");
        Element c = atual.conjunto();
        String esperado = atual.tipo() == Formulas.Tipo.VALOR ? p.classe : atual.tipo() == Formulas.Tipo.TOTAL ? (calculoEscolhido().contains("Count") ? null : classeDoTotal(p)) : atual.esperado();
        new SwingWorker<Conferencia.Resultado, Void>() {
            @Override protected Conferencia.Resultado doInBackground() { return Conferencia.conferirExpressao(rel, c, p.expressao, esperado, Conferencia.classpathPadrao.get()); }
            @Override protected void done() {
                if (minha != validacoes) return;
                try {
                    Conferencia.Resultado r = get();
                    List<Conferencia.Problema> l = r.problemas.stream().filter(x -> x.nivel != Conferencia.Nivel.DICA).toList();
                    if (l.isEmpty()) {
                        valida = true;
                        situacao.setForeground(verde());
                        String t = p.tipo != null ? p.tipo.nome : r.tipos.isEmpty() || r.tipos.get(0).equals("?") ? "" : PainelDados.nomeDe(TIPOS_JAVA, r.tipos.get(0));
                        situacao.setText(html("✔ Fórmula válida." + (t.isEmpty() ? "" : " Resultado: " + t + ".") + (testavel() ? " Use Testar para ver os valores." : "")));
                    } else {
                        boolean e = r.erros() > 0;
                        valida = !e;
                        situacao.setForeground(e ? vermelho() : AMARELO);
                        situacao.setText(html((e ? "✘ " : "⚠ ") + l.get(0).mensagem));
                    }
                } catch (Exception e) { situacao.setText("Não foi possível conferir: " + e.getMessage()); }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ testar

    private void montarFontes() {
        boolean antes = carregando;
        carregando = true;
        fonte.removeAllItems();
        fonte.addItem("dados de exemplo (10 linhas)");
        String csv = DialogoPrevia.csvGuardado(arquivo);
        if (csv != null) { fonte.addItem("o CSV " + Path.of(csv).getFileName()); if (DialogoPrevia.usaCsv(arquivo)) fonte.setSelectedIndex(1); }
        fonte.addItem("Escolher um CSV…");
        carregando = antes;
        if (fonte.getActionListeners().length == 0) fonte.addActionListener(e -> {
            if (carregando) return;
            int i = fonte.getSelectedIndex();
            if (i == fonte.getItemCount() - 1) {
                String atualCsv = DialogoPrevia.csvGuardado(arquivo);
                JFileChooser fc = new JFileChooser(atualCsv != null ? new java.io.File(atualCsv) : arquivo == null ? null : arquivo.toFile());
                fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Dados (.csv, .txt)", "csv", "txt"));
                if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) DialogoPrevia.guardarCsv(arquivo, fc.getSelectedFile().getAbsolutePath(), true);
                SwingUtilities.invokeLater(this::montarFontes);
            } else if (i >= 0) DialogoPrevia.guardarCsv(arquivo, null, i == 1);
        });
    }

    private void editarParametros() {
        Map<String, String> atuais = DialogoPrevia.parametrosGuardados(arquivo);
        JPanel p = new JPanel(new GridLayout(0, 2, 8, 4));
        Map<String, JTextField> campos = new LinkedHashMap<>();
        for (Element e : rel.parametros()) {
            String n = e.getAttribute("name");
            JTextField f = new JTextField(atuais.getOrDefault(n, ""), 16);
            campos.put(n, f);
            p.add(new JLabel(n + " (" + PainelDados.nomeDe(TIPOS_JAVA, e.getAttribute("class").isEmpty() ? "java.lang.String" : e.getAttribute("class")) + ")"));
            p.add(f);
        }
        JPanel tudo = new JPanel(new BorderLayout(0, 8));
        tudo.add(new JLabel("Em branco, vale o valor padrão do relatório."), BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(p);
        sp.setBorder(null);
        if (campos.size() > 14) sp.setPreferredSize(new Dimension(520, 420));
        tudo.add(sp);
        if (JOptionPane.showConfirmDialog(this, tudo, "Parâmetros do teste", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        Map<String, String> m = new HashMap<>();
        campos.forEach((n, f) -> m.put(n, f.getText()));
        DialogoPrevia.guardarParametros(arquivo, m);
    }

    void testar() {
        if (!testar.isEnabled()) return;
        Compilador.Versao v = versao.get();
        if (v == null) { resumo("Escolha a versão do JasperReports na barra da janela principal.", true); return; }
        Pronta p;
        try { p = pronta(); } catch (FormulaSimples.Erro e) { problema(e.getMessage()); return; }
        String erro = erroAntesDeConferir(p);
        if (erro != null) { problema(erro); return; }
        int meu = ++testes;
        Formulas.Formula f = atual;
        boolean total = f.tipo() == Formulas.Tipo.TOTAL, principal = f.conjunto() == rel.raiz();
        String[] r = total ? reinicios.get(Math.max(0, reinicio.getSelectedIndex())) : new String[3];
        String editada = f.no() != null && f.no().getTagName().equals("variableExpression") ? f.dono().getAttribute("name") : null;
        TesteFormula.Pedido pedido = new TesteFormula.Pedido(f.tipo(), editada, p.expressao, total ? classeDoTotal(p) : p.classe, calculoEscolhido(), r[2]);
        String csv = DialogoPrevia.csvGuardado(arquivo), origem = principal && DialogoPrevia.usaCsv(arquivo) && csv != null ? csv : "exemplo:10";
        testar.setEnabled(false);
        resumo("Calculando com o JasperReports " + v.nome + "…", false);
        Relatorio copia;
        try { copia = new Relatorio(rel.xml()); } catch (Exception e) { resumo("Não foi possível testar: " + e.getMessage(), true); return; }
        Element conjunto = principal ? copia.raiz() : copia.conjunto(f.conjunto().getAttribute("name"));
        new SwingWorker<TesteFormula.Resultado, Void>() {
            @Override protected TesteFormula.Resultado doInBackground() {
                return TesteFormula.testar(v, copia, conjunto, pedido, origem, DialogoPrevia.parametrosGuardados(arquivo), arquivo == null ? null : arquivo.toAbsolutePath().getParent());
            }
            @Override protected void done() {
                if (meu != testes) return;
                botoes();
                if (f != atual) return;
                try { mostrarTeste(get(), f.tipo(), r[0]); } catch (Exception e) { resumo("Não foi possível testar: " + e.getMessage(), true); }
            }
        }.execute();
    }

    private void resumo(String s, boolean erro) {
        resumoTeste.setForeground(erro ? vermelho() : Tema.textoSecundario());
        resumoTeste.setText(s);
        resumoTeste.setToolTipText(html(s));
    }

    private void mostrarTeste(TesteFormula.Resultado r, Formulas.Tipo t, String reinicia) {
        Vector<String> col = new Vector<>(List.of("Linha"));
        col.addAll(r.colunas);
        Vector<Vector<Object>> l = new Vector<>();
        for (TesteFormula.Linha x : r.linhas) {
            Vector<Object> v = new Vector<>(List.of(x.numero()));
            for (String s : x.valores()) v.add(s);
            l.add(v);
        }
        tabela.setDataVector(l, col);
        int ultima = col.size() - 1;
        boolean simNao = t == Formulas.Tipo.FILTRO || t == Formulas.Tipo.QUANDO;
        for (int i = 0; i <= ultima; i++) {
            boolean res = i == ultima && !r.colunas.isEmpty();
            grade.getColumnModel().getColumn(i).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable tb, Object v, boolean s, boolean f, int lin, int c) {
                    boolean vazio = v == null;
                    super.getTableCellRendererComponent(tb, vazio ? "(vazio)" : res && simNao ? ("true".equals(v) ? "✔ Sim" : "✘ Não") : v, s, false, lin, c);
                    if (!s) setForeground(vazio ? Tema.textoSecundario() : res && simNao ? ("true".equals(v) ? verde() : vermelho()) : tb.getForeground());
                    setFont(tb.getFont().deriveFont(res ? Font.BOLD : Font.PLAIN));
                    return this;
                }
            });
        }
        if (grade.getColumnCount() > 0) grade.getColumnModel().getColumn(0).setMaxWidth(60);
        if (!r.ok()) { resumo(r.erro, true); return; }
        int n = r.linhas.size();
        String s = n == 0 ? "Nenhuma linha: o filtro do relatório tirou todas." : t == Formulas.Tipo.FILTRO ? r.passaram() + " de " + n + " linha(s) entram no relatório." : t == Formulas.Tipo.QUANDO ? "Imprime em " + r.passaram() + " de " + n + " linha(s)."
            : t == Formulas.Tipo.TOTAL ? "Total no fim: " + Objects.requireNonNullElse(r.linhas.get(n - 1).valores().get(r.linhas.get(n - 1).valores().size() - 1), "(vazio)") : n + " linha(s) calculadas.";
        if (t == Formulas.Tipo.TOTAL && reinicia != null && reinicia.matches("Page|Column")) s += " Aqui não há páginas: a volta a zero aparece na prévia real (F6).";
        resumo(s, false);
    }

    // ------------------------------------------------------------------ gravar e excluir

    /** Grava a fórmula do editor. Devolve false se a pessoa desistiu ou há um erro que impede. */
    boolean salvar() {
        Pronta p;
        if (texto.getText().isBlank()) { problema("Escreva a fórmula antes de salvar."); return false; }
        try { p = pronta(); } catch (FormulaSimples.Erro e) { problema(e.getMessage()); if (e.posicao >= 0) { texto.requestFocusInWindow(); texto.setCaretPosition(Math.min(e.posicao, texto.getText().length())); } return false; }
        String erro = erroAntesDeConferir(p);
        if (erro != null) { problema(erro); return false; }
        Formulas.Formula f = atual;
        Element c = f.conjunto();
        String n = nome.getText().trim(), esperado = f.tipo() == Formulas.Tipo.VALOR ? p.classe : f.tipo() == Formulas.Tipo.TOTAL ? null : f.esperado();
        if (!valida) {
            Conferencia.Resultado r = Conferencia.conferirExpressao(rel, c, p.expressao, esperado, Conferencia.classpathPadrao.get());
            if (r.erros() > 0 && JOptionPane.showConfirmDialog(this, "A fórmula tem um erro, e o relatório não vai compilar:\n\n" + r.problemas.get(0).mensagem + "\n\nSalvar assim mesmo?",
                "Salvar fórmula", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return false;
        }
        Element no;
        switch (f.tipo()) {
            case VALOR: no = filho(Formulas.salvarValor(rel, c, f.no() == null ? null : f.dono(), n, p.classe, p.expressao), "variableExpression"); break;
            case TOTAL: {
                String[] r = reinicios.get(Math.max(0, reinicio.getSelectedIndex()));
                no = filho(Formulas.salvarTotal(rel, c, f.no() == null ? null : f.dono(), n, classeDoTotal(p), calculoEscolhido(), r[0], r[2], p.expressao), "variableExpression");
                break;
            }
            case FILTRO: Formulas.definirFiltro(rel, c, p.expressao); no = filho(c, "filterExpression"); break;
            default:
                // só um "Imprimir quando" pode ser novo aqui; o que já existe é gravado no lugar
                if (f.no() == null) { rel.definirImprimirQuando(f.dono(), p.expressao); no = filho(reportElement(f.dono()), "printWhenExpression"); }
                else { Formulas.gravar(rel, f.no(), p.expressao); no = f.no(); }
        }
        mudou = true;
        recarregar(no);
        return true;
    }

    private void recarregar(Element no) {
        montarLista();
        Formulas.Formula f = null;
        for (Formulas.Formula x : Formulas.todas(rel)) if (x.no() == no) f = x;
        if (f != null) { abrir(f); selecionarNaLista(no); }
        else {
            // um cálculo que virou só um campo ("{VALOR}") sai da lista: abre a primeira que houver
            List<Formulas.Formula> l = Formulas.todas(rel);
            if (l.isEmpty()) nova(Formulas.Tipo.VALOR); else { abrir(l.get(0)); selecionarNaLista(l.get(0).no()); }
        }
        conferirTudo();
    }

    private void excluir() {
        if (atual.no() == null) return;
        if (atual.tipo() == Formulas.Tipo.FILTRO || atual.tipo() == Formulas.Tipo.QUANDO) {
            String q = atual.tipo() == Formulas.Tipo.FILTRO ? "Tirar o filtro? Todas as linhas da consulta voltam a entrar." : "Tirar a condição? O elemento passa a sair sempre.";
            if (JOptionPane.showConfirmDialog(this, q, "Excluir", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            Element no = atual.no();
            rel.emUmPasso(() -> { rel.antesDeAlterar(null); no.getParentNode().removeChild(no); rel.alterado(); return null; });
        } else {
            Dependencias d = new Dependencias(rel);
            if (!DialogoRemover.remover(this, rel, d, d.de(atual.dono()))) return;
        }
        mudou = true;
        recarregar(null);
    }

    /** Há uma alteração não gravada? Pergunta o que fazer com ela. */
    private boolean podeTrocar() {
        if (!alterada() || atual.no() == null && texto.getText().isBlank()) return true;
        int r = JOptionPane.showConfirmDialog(this, "Salvar as alterações em \"" + (nome.isVisible() ? nome.getText() : atual.nome()) + "\"?", "Fórmula alterada", JOptionPane.YES_NO_CANCEL_OPTION);
        if (r == JOptionPane.NO_OPTION) { original = estado(); return true; }
        return r == JOptionPane.YES_OPTION && salvar();
    }

    private void fechar() { if (podeTrocar()) { testes++; dispose(); } }
}
