package jano.jasperlivre;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.undo.UndoManager;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Janela principal do JasperLivre. */
public class Janela extends JFrame {

    static final Preferences PREFS = Preferences.userNodeForPackage(Janela.class);
    static final int MENU = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    /** Janelas abertas (o principal e os sub-relatórios): o programa só encerra quando a última fecha. */
    static int janelasAbertas;

    Relatorio rel;
    Path arquivo;

    /** Um relatório aberto numa aba: o modelo, o arquivo e a versão do JasperReports escolhida para ele. */
    static final class Documento {
        Relatorio rel;
        Path arquivo;
        /** Como o arquivo estava no disco ao abrir ou salvar: se mudou depois, outro programa mexeu nele. */
        String marca;
        Compilador.Versao versao;
        boolean ouvindo;
    }
    final List<Documento> documentos = new ArrayList<>();
    Documento atual;
    /** Abas dos relatórios abertos (só a faixa das abas: o editor é um só, trocado ao mudar de aba). */
    final JTabbedPane abasDocumentos = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    boolean trocandoDocumento;

    final Designer designer = new Designer();
    final PainelPropriedades propriedades = new PainelPropriedades(designer, this::configurarPagina);
    final PainelDados dados = new PainelDados(designer, this::status);
    final PainelEstrutura estrutura = new PainelEstrutura(designer);
    final JTabbedPane esquerda = new JTabbedPane();
    /** Linhas das mensagens que levam a algum lugar ao clicar: posição inicial e fim no texto → ação. */
    final TreeMap<Integer, Object[]> acoesMensagem = new TreeMap<>();
    final JTabbedPane abas = new JTabbedPane();
    final JTextArea xml = new JTextArea();
    final UndoManager desfazerXml = new UndoManager();
    boolean xmlSujo, carregandoXml;
    int abaAnterior;

    final JTextArea mensagens = new JTextArea(5, 80);
    final JSplitPane divisaoMensagens;
    final JLabel stStatus = new JLabel(" "), stPosicao = new JLabel(" "), stZoom = new JLabel(), stVersao = new JLabel();
    final JComboBox<Compilador.Versao> versao = new JComboBox<>();
    final JComboBox<String> zoom = new JComboBox<>(new String[]{"Página inteira", "Largura", "50%", "75%", "100%", "125%", "150%", "200%"});
    final JToggleButton botaoPrevia = new JToggleButton("Prévia", Icones.de("pagina"));
    final JCheckBoxMenuItem compilarAoSalvar = new JCheckBoxMenuItem("Compilar ao salvar", PREFS.getBoolean("compilarAoSalvar", true));
    final Map<String, JToggleButton> ferramentas = new LinkedHashMap<>();
    final JButton botaoAprendiz = new JButton("Perguntar ao Aprendiz");
    /** A última compilação (do menu ou do Aprendiz): para o Aprendiz explicar um erro. */
    record Compilacao(boolean ok, String versao, Path arquivo, List<String> mensagens) {}
    volatile Compilacao ultimaCompilacao;
    final JMenu menuRecentes = new JMenu("Abrir recente");
    final JMenu menuSecoes = new JMenu("Seções");
    final List<Action> acoesDeElemento = new ArrayList<>();
    Action acaoDesfazer, acaoRefazer;
    javax.swing.Timer limparStatus;
    final JPanel barraBusca = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
    final JTextField campoBusca = new JTextField(22), campoTroca = new JTextField(16);
    final JCheckBox buscaMaiusculas = new JCheckBox("Maiúsc./minúsc.");

    /** As ações que o Aprendiz pede pela Ponte Jano. */
    final AcoesDaPonte acoesDaPonte = new AcoesDaPonte(this);

    public Janela() {
        super("JasperLivre");
        setIconImage(App.iconeJanela());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { focarEditor(); }
            @Override public void windowClosing(WindowEvent e) { sair(); }
            @Override public void windowActivated(WindowEvent e) {
                Conferencia.classpathPadrao = () -> Conferencia.classpath((Compilador.Versao) versao.getSelectedItem());
                Ponte.definirExecutor(Janela.this::executarPonte); // o Aprendiz comanda a janela em uso
            }
        });

        // ---- designer com réguas
        JScrollPane spDesigner = new JScrollPane(designer);
        spDesigner.setColumnHeaderView(new Designer.Regua(designer, true));
        spDesigner.setRowHeaderView(new Designer.Regua(designer, false));
        JLabel canto = new JLabel("cm", SwingConstants.CENTER);
        canto.setFont(canto.getFont().deriveFont(9f));
        canto.setOpaque(false);
        spDesigner.setCorner(JScrollPane.UPPER_LEFT_CORNER, canto);
        spDesigner.getVerticalScrollBar().setUnitIncrement(20);
        spDesigner.getHorizontalScrollBar().setUnitIncrement(20);
        spDesigner.setBorder(BorderFactory.createEmptyBorder());

        // ---- XML
        xml.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        xml.setTabSize(4);
        xml.getDocument().addUndoableEditListener(e -> { if (!carregandoXml) desfazerXml.addEdit(e.getEdit()); });
        xml.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { if (!carregandoXml) xmlSujo = true; }
            public void removeUpdate(DocumentEvent e) { if (!carregandoXml) xmlSujo = true; }
            public void changedUpdate(DocumentEvent e) { }
        });
        JScrollPane spXml = new JScrollPane(xml);
        spXml.setRowHeaderView(new NumerosDeLinha(xml));
        spXml.setBorder(BorderFactory.createEmptyBorder());

        JPanel painelDesigner = new JPanel(new BorderLayout());
        painelDesigner.add(criarPaleta(), BorderLayout.WEST);
        painelDesigner.add(spDesigner);
        JPanel painelXml = new JPanel(new BorderLayout());
        painelXml.add(criarBusca(), BorderLayout.NORTH);
        painelXml.add(spXml);
        abas.addTab("Designer", Icones.de("design", 16), painelDesigner, "Edição visual, no formato da página impressa");
        abas.addTab("XML", Icones.de("texto", 16), painelXml, "O mesmo relatório em texto (.jrxml)");
        abas.addChangeListener(e -> trocarAba());

        // ---- mensagens
        mensagens.setEditable(false);
        mensagens.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        mensagens.setToolTipText("");
        mensagens.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                Runnable r = acaoEm(e.getPoint());
                if (r != null) r.run();
            }
        });
        mensagens.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                mensagens.setCursor(Cursor.getPredefinedCursor(acaoEm(e.getPoint()) != null ? Cursor.HAND_CURSOR : Cursor.TEXT_CURSOR));
            }
        });
        JScrollPane spMsg = new JScrollPane(mensagens);
        JLabel tituloMsg = new JLabel("  Mensagens");
        tituloMsg.setFont(tituloMsg.getFont().deriveFont(Font.BOLD, 11.5f));
        tituloMsg.setBorder(new EmptyBorder(3, 0, 3, 0));
        JPanel painelMsg = new JPanel(new BorderLayout());
        painelMsg.add(tituloMsg, BorderLayout.NORTH);
        painelMsg.add(spMsg);

        // ---- divisões
        propriedades.setMinimumSize(new Dimension(250, 100));
        dados.setMinimumSize(new Dimension(190, 100));
        esquerda.addTab("Dados", Icones.de("dados", 14), dados, "Consulta SQL, campos, parâmetros, variáveis, grupos e estilos");
        esquerda.addTab("Estrutura", Icones.de("design", 14), estrutura, "Todas as seções e elementos, para achar e selecionar");
        esquerda.setMinimumSize(new Dimension(190, 100));
        abas.setMinimumSize(new Dimension(300, 100));
        abasDocumentos.addChangeListener(e -> {
            int i = abasDocumentos.getSelectedIndex();
            if (!trocandoDocumento && i >= 0 && i < documentos.size() && documentos.get(i) != atual) ativar(documentos.get(i));
        });
        abasDocumentos.setFocusable(false);
        JPanel editor = new JPanel(new BorderLayout());
        editor.add(abasDocumentos, BorderLayout.NORTH);
        editor.add(abas);
        editor.setMinimumSize(new Dimension(300, 100));
        JSplitPane direita = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editor, propriedades);
        direita.setResizeWeight(1);
        direita.setOneTouchExpandable(true);
        direita.setBorder(null);
        JSplitPane centro = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, esquerda, direita);
        centro.setBorder(null);
        divisaoMensagens = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centro, painelMsg);
        divisaoMensagens.setResizeWeight(1);
        divisaoMensagens.setBorder(null);

        add(criarBarra(), BorderLayout.NORTH);
        add(divisaoMensagens);
        add(criarStatus(), BorderLayout.SOUTH);
        setJMenuBar(criarMenus());

        // ---- ligações do designer
        designer.aoMudarSelecao = d -> { propriedades.atualizar(); atualizarAcoes(); estrutura.sincronizar(); };
        designer.aoMoverMouse = s -> stPosicao.setText(s);
        designer.aoTrocarFerramenta = () -> ferramentas.forEach((k, b) -> b.setSelected(k.equals(designer.ferramenta())));
        designer.expressaoPadrao = dados::expressaoSelecionada;
        designer.aoAbrirSubrelatorio = this::abrirSubrelatorio;
        designer.aoEditarExpressao = el -> DialogoExpressao.editarElemento(this, rel, el);
        designer.aoZoom = this::definirZoom;
        dados.aoAbrirSubrelatorio(this::abrirSubrelatorio);
        dados.aoAbrirJanelas(this::abrirFormulas, this::abrirTabelas, this::abrirMapa);
        janelasAbertas++;

        arrastarESoltar();
        carregarVersoes();
        setSize(PREFS.getInt("largura", 1360), PREFS.getInt("altura", 860));
        setLocationRelativeTo(null);
        if (PREFS.getBoolean("maximizada", false)) setExtendedState(MAXIMIZED_BOTH);
        SwingUtilities.invokeLater(() -> {
            divisaoMensagens.setDividerLocation(divisaoMensagens.getHeight() - 120);
            direita.setDividerLocation(direita.getWidth() - 300);
            centro.setDividerLocation(250);
            if (PREFS.get("zoom", null) == null) SwingUtilities.invokeLater(() -> ajustarZoom(false));
        });
        definirZoom(PREFS.getDouble("zoom", 1.0));
        novo();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(teclasDaJanela);
    }

    // ------------------------------------------------------------------ teclado

    /**
     * Teclas que valem na janela inteira, onde quer que esteja o cursor. Sem isto, os componentes do Java ficam com
     * algumas antes do menu: as divisões da janela usam F6 e F8, e as barras de rolagem, Ctrl+PageUp e Ctrl+PageDown.
     */
    private static final Set<KeyStroke> DA_JANELA = Set.of(tecla(KeyEvent.VK_F1, 0), tecla(KeyEvent.VK_F5, 0), tecla(KeyEvent.VK_F6, 0),
        tecla(KeyEvent.VK_F7, 0), tecla(KeyEvent.VK_F7, MENU), tecla(KeyEvent.VK_F7, java.awt.event.InputEvent.SHIFT_DOWN_MASK), tecla(KeyEvent.VK_F8, 0), tecla(KeyEvent.VK_F9, 0), tecla(KeyEvent.VK_F9, MENU), tecla(KeyEvent.VK_PAGE_UP, MENU), tecla(KeyEvent.VK_PAGE_DOWN, MENU));

    private final KeyEventDispatcher teclasDaJanela = this::teclaDaJanela;

    private boolean teclaDaJanela(KeyEvent e) {
        if (e.getID() != KeyEvent.KEY_PRESSED || KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() != this) return false;
        KeyStroke k = KeyStroke.getKeyStrokeForEvent(e);
        if (!DA_JANELA.contains(k) || MenuSelectionManager.defaultManager().getSelectedPath().length > 0) return false;
        JMenuItem i = itemDoAtalho(getJMenuBar(), k);
        if (i == null) return false;
        if (i.isEnabled()) SwingUtilities.notifyAction(i.getAction(), k, e, i, e.getModifiersEx());
        return true;
    }

    private static JMenuItem itemDoAtalho(MenuElement m, KeyStroke k) {
        if (m instanceof JMenuItem && !(m instanceof JMenu) && k.equals(((JMenuItem) m).getAccelerator())) return (JMenuItem) m;
        for (MenuElement s : m.getSubElements()) { JMenuItem i = itemDoAtalho(s, k); if (i != null) return i; }
        return null;
    }

    /** Leva o cursor à folha (ou ao XML), para Delete, setas, Ctrl+A, Ctrl+C e Ctrl+V agirem no relatório. */
    void focarEditor() {
        SwingUtilities.invokeLater(() -> (abas.getSelectedIndex() == 1 ? xml : designer).requestFocusInWindow());
    }

    @Override public void dispose() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(teclasDaJanela);
        super.dispose();
    }

    // ------------------------------------------------------------------ construção da interface

    Action acao(String nome, String icone, KeyStroke tecla, String dica, Runnable r) {
        Action a = new AbstractAction(nome, icone == null ? null : Icones.de(icone, 16)) {
            @Override public void actionPerformed(ActionEvent e) { r.run(); }
        };
        if (tecla != null) a.putValue(Action.ACCELERATOR_KEY, tecla);
        if (dica != null) a.putValue(Action.SHORT_DESCRIPTION, dica);
        if (icone != null) a.putValue(Action.LARGE_ICON_KEY, Icones.de(icone));
        return a;
    }

    static KeyStroke tecla(int codigo, int mod) { return KeyStroke.getKeyStroke(codigo, mod); }

    final Action aNovo = acao("Novo…", "novo", tecla(KeyEvent.VK_N, MENU), "Novo relatório a partir de um modelo (Ctrl+N)", this::novoComAssistente);
    final Action aAbrir = acao("Abrir…", "abrir", tecla(KeyEvent.VK_O, MENU), "Abrir um .jrxml (Ctrl+O)", this::abrir);
    final Action aSalvar = acao("Salvar", "salvar", tecla(KeyEvent.VK_S, MENU), "Salvar (Ctrl+S)", () -> salvar(false));
    final Action aSalvarComo = acao("Salvar como…", null, tecla(KeyEvent.VK_S, MENU | InputEvent.SHIFT_DOWN_MASK), null, () -> salvar(true));
    final Action aCompilar = acao("Compilar", "compilar", tecla(KeyEvent.VK_F9, 0), "Gerar o .jasper (F9)", this::compilar);
    final Action aAjuda = acao("Guia de uso", "ajuda", tecla(KeyEvent.VK_F1, 0), "Ajuda (F1)", () -> Ajuda.mostrar(this, null));
    final Action aCompilarTudo = acao("Compilar tudo (com sub-relatórios)", "compilartudo", tecla(KeyEvent.VK_F9, MENU),
        "Compilar este relatório e todos os sub-relatórios que ele usa (Ctrl+F9)", this::compilarTudo);
    final Action aRecortar = acao("Recortar", "recortar", tecla(KeyEvent.VK_X, MENU), "Recortar (Ctrl+X)", () -> { if (copiar()) designer.excluirSelecionados(); });
    final Action aCopiar = acao("Copiar", "copiar", tecla(KeyEvent.VK_C, MENU), "Copiar (Ctrl+C) — dá para colar em outro relatório", this::copiar);
    final Action aColar = acao("Colar", "colar", tecla(KeyEvent.VK_V, MENU), "Colar (Ctrl+V)", this::colar);
    final Action aConferir = acao("Conferir fórmulas", "expressao", tecla(KeyEvent.VK_F8, 0),
        "Conferir todas as expressões do relatório: erros de tipo, campos que não existem e armadilhas (F8)", this::conferirRelatorio);
    final Action aPreviaReal = acao("Prévia real (PDF)…", "pagina", tecla(KeyEvent.VK_F6, 0),
        "Gerar o relatório com o JasperReports, com dados de exemplo ou de um CSV, sem banco (F6)", this::previaReal);
    final Action aComparar = acao("Comparar com…", "buscar", null,
        "Comparar este relatório com outra versão (.jrxml ou .jasper) e ver o que mudou", this::comparar);
    DialogoPrevia dialogoPrevia;
    final Action aRecuperar = acao("Recuperar .jrxml de um .jasper…", "jasper", null,
        "Abre um relatório que só existe compilado (.jasper)", this::recuperarEscolhendo);

    JToolBar criarBarra() {
        acaoDesfazer = acao("Desfazer", "desfazer", tecla(KeyEvent.VK_Z, MENU), "Desfazer (Ctrl+Z)", this::desfazer);
        acaoRefazer = acao("Refazer", "refazer", tecla(KeyEvent.VK_Y, MENU), "Refazer (Ctrl+Y)", this::refazer);
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setBorder(new EmptyBorder(4, 6, 4, 6));
        for (Action a : new Action[]{aNovo, aAbrir, aSalvar}) tb.add(botao(a));
        tb.addSeparator();
        tb.add(botao(acaoDesfazer)); tb.add(botao(acaoRefazer));
        tb.addSeparator();
        for (Action ac : new Action[]{aRecortar, aCopiar, aColar}) tb.add(botao(ac));
        tb.addSeparator();
        JButton alinhar = new JButton("Alinhar", Icones.de("al-esquerda"));
        alinhar.setToolTipText("Alinhar, igualar e distribuir os elementos selecionados (selecione dois ou mais)");
        alinhar.setFocusable(false);
        alinhar.addActionListener(e -> menuAlinhar().show(alinhar, 0, alinhar.getHeight()));
        tb.add(alinhar);
        tb.addSeparator();
        JButton bf = new JButton(aFormulas);
        bf.setText("Fórmulas");
        bf.setFocusable(false);
        bf.setToolTipText("Criar, testar e validar as fórmulas, os totais e o filtro (F7)");
        tb.add(bf);
        tb.add(botao(aTabelas));
        tb.add(botao(aMapa));
        tb.addSeparator();
        tb.add(botao(acao("", "zoom-", null, "Diminuir zoom (Ctrl+-)", () -> definirZoom(designer.zoom() / 1.25))));
        zoom.setEditable(true);
        zoom.setMaximumSize(new Dimension(125, 30));
        zoom.setToolTipText("Zoom (100% = tamanho real)");
        zoom.addActionListener(e -> {
            Component dono = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (dono != null && SwingUtilities.isDescendingFrom(dono, zoom)) focarEditor();   // escolhido o zoom, volta à folha
            if ("Página inteira".equals(zoom.getSelectedItem())) { ajustarZoom(true); return; }
            if ("Largura".equals(zoom.getSelectedItem())) { ajustarZoom(false); return; }
            try { definirZoom(Double.parseDouble(((String) zoom.getSelectedItem()).replace("%", "").trim()) / 100); }
            catch (Exception ignored) { }
        });
        tb.add(zoom);
        tb.add(botao(acao("", "zoom+", null, "Aumentar zoom (Ctrl+=)", () -> definirZoom(designer.zoom() * 1.25))));
        tb.addSeparator();
        botaoPrevia.setToolTipText("Esboço rápido da página, com dados de exemplo (F5). Para o resultado do JasperReports, use a Prévia real (F6)");
        botaoPrevia.setFocusable(false);
        botaoPrevia.addActionListener(e -> alternarPrevia(botaoPrevia.isSelected()));
        tb.add(botaoPrevia);
        JButton tema = botao(acao("", "tema", null, Tema.temFlatLaf() ? "Alternar tema claro / escuro" : "Tema escuro: disponível no programa instalado",
            () -> trocarTema(Tema.escuro() ? "claro" : "escuro")));
        tema.setEnabled(Tema.temFlatLaf());
        tb.add(tema);
        tb.add(Box.createHorizontalGlue());
        // Ponte Jano: abre o Aprendiz ao lado. Sempre visível: sem o Aprendiz, explica onde procurou e como obter.
        botaoAprendiz.setToolTipText("Abre o Aprendiz ao lado. Peça, por exemplo: cria um relatório novo com grupos");
        botaoAprendiz.setFocusable(false);
        botaoAprendiz.addActionListener(e -> perguntarAoAprendiz());
        tb.add(botaoAprendiz);
        tb.addSeparator();
        JLabel lv = new JLabel("JasperReports ");
        lv.setToolTipText("Versão da biblioteca usada para compilar. Deve ser a mesma do sistema que imprime.");
        tb.add(lv);
        versao.setMaximumSize(new Dimension(170, 30));
        versao.setToolTipText(lv.getToolTipText());
        versao.addActionListener(e -> {
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            Conferencia.classpathPadrao = () -> Conferencia.classpath((Compilador.Versao) versao.getSelectedItem());
            if (v != null) { PREFS.put("versao", v.nome); stVersao.setText("JasperReports " + v.nome); }
        });
        tb.add(versao);
        tb.add(Box.createHorizontalStrut(6));
        JButton comp = new JButton(aCompilar);
        comp.setFocusable(false);
        tb.add(comp);
        tb.add(botao(aCompilarTudo));
        tb.add(botao(aConferir));
        tb.add(botao(aPreviaReal));
        tb.add(Box.createHorizontalStrut(6));
        tb.add(botao(aAjuda));
        return tb;
    }

    static JButton botao(Action a) {
        JButton b = new JButton(a);
        b.setHideActionText(true);
        b.setFocusable(false);
        b.setToolTipText((String) a.getValue(Action.SHORT_DESCRIPTION));
        return b;
    }

    JMenuBar criarMenus() {
        JMenuBar mb = new JMenuBar();

        JMenu arq = new JMenu("Arquivo");
        arq.setMnemonic('A');
        arq.add(aNovo); arq.add(aAbrir); arq.add(menuRecentes); arq.add(aRecuperar); arq.add(aComparar);
        arq.addSeparator();
        arq.add(aSalvar); arq.add(aSalvarComo);
        arq.add(item("Salvar como modelo…", null, null, this::salvarComoModelo));
        arq.add(item("Fechar aba", null, tecla(KeyEvent.VK_W, MENU), () -> { if (atual != null) fecharDocumento(atual); }));
        arq.add(item("Próxima aba", null, tecla(KeyEvent.VK_PAGE_DOWN, MENU), () -> trocarDocumento(1)));
        arq.add(item("Aba anterior", null, tecla(KeyEvent.VK_PAGE_UP, MENU), () -> trocarDocumento(-1)));
        arq.addSeparator();
        arq.add(item("Sair", null, null, this::sair));
        mb.add(arq);

        JMenu ed = new JMenu("Editar");
        ed.setMnemonic('E');
        ed.add(acaoDesfazer); ed.add(acaoRefazer);
        ed.addSeparator();
        ed.add(aRecortar); ed.add(aCopiar); ed.add(aColar);
        ed.addSeparator();
        Action tudo = acao("Selecionar tudo", null, tecla(KeyEvent.VK_A, MENU), null, () -> { if (abas.getSelectedIndex() == 0) designer.selecionarTudo(); });
        Action dup = acao("Duplicar", null, tecla(KeyEvent.VK_D, MENU), null, () -> { if (abas.getSelectedIndex() == 0) designer.duplicarSelecionados(); });
        Action exc = acao("Excluir", null, tecla(KeyEvent.VK_DELETE, 0), null, () -> { if (abas.getSelectedIndex() == 0) designer.excluirSelecionados(); });
        Action editar = acao("Editar texto/expressão…", "expressao", tecla(KeyEvent.VK_F2, 0), null, () -> {
            if (designer.selecionado() != null) designer.editarConteudo(designer.selecionado());
        });
        acoesDeElemento.addAll(List.of(dup, exc, editar, aRecortar, aCopiar));
        ed.add(tudo); ed.add(editar); ed.add(dup); ed.add(exc);
        mb.add(ed);

        JMenu fm = new JMenu("Formatar");
        fm.setMnemonic('F');
        for (Component c : menuAlinhar().getComponents()) fm.add(c);
        fm.addSeparator();
        Action frente = acao("Trazer para a frente", null, tecla(KeyEvent.VK_CLOSE_BRACKET, MENU), null,
            () -> { if (!designer.selecionados().isEmpty()) rel.ordem(designer.selecionados(), true); });
        Action fundo = acao("Mandar para o fundo", null, tecla(KeyEvent.VK_OPEN_BRACKET, MENU), null,
            () -> { if (!designer.selecionados().isEmpty()) rel.ordem(designer.selecionados(), false); });
        acoesDeElemento.addAll(List.of(frente, fundo));
        fm.add(frente); fm.add(fundo);
        mb.add(fm);

        JMenu ex = new JMenu("Exibir");
        ex.setMnemonic('x');
        ex.add(item("Aumentar zoom", "zoom+", tecla(KeyEvent.VK_EQUALS, MENU), () -> definirZoom(designer.zoom() * 1.25)));
        ex.add(item("Diminuir zoom", "zoom-", tecla(KeyEvent.VK_MINUS, MENU), () -> definirZoom(designer.zoom() / 1.25)));
        ex.add(item("Tamanho real (100%)", null, tecla(KeyEvent.VK_0, MENU), () -> definirZoom(1)));
        ex.add(item("Ajustar página inteira à janela", null, tecla(KeyEvent.VK_9, MENU), () -> ajustarZoom(true)));
        ex.add(item("Ajustar à largura da janela", null, tecla(KeyEvent.VK_8, MENU), () -> ajustarZoom(false)));
        ex.addSeparator();
        ex.add(item("Alternar Designer / Prévia", "pagina", tecla(KeyEvent.VK_F5, 0), () -> alternarPrevia(!designer.isPrevia())));
        JCheckBoxMenuItem grade = new JCheckBoxMenuItem("Mostrar grade", PREFS.getBoolean("grade", true));
        grade.addActionListener(e -> { designer.setGrade(grade.isSelected()); PREFS.putBoolean("grade", grade.isSelected()); });
        designer.setGrade(grade.isSelected());
        JCheckBoxMenuItem encaixe = new JCheckBoxMenuItem("Encaixar na grade (5 pt)", PREFS.getBoolean("encaixar", true));
        encaixe.addActionListener(e -> { designer.setEncaixar(encaixe.isSelected()); PREFS.putBoolean("encaixar", encaixe.isSelected()); });
        designer.setEncaixar(encaixe.isSelected());
        ex.add(grade); ex.add(encaixe);
        ex.addSeparator();
        JMenu temas = new JMenu("Tema");
        temas.setIcon(Icones.de("tema", 16));
        ButtonGroup gt = new ButtonGroup();
        for (String[] t : new String[][]{{"claro", "Claro"}, {"escuro", "Escuro"}}) {
            JRadioButtonMenuItem i = new JRadioButtonMenuItem(t[1], Tema.atual().equals(t[0]));
            i.setEnabled(Tema.temFlatLaf() || t[0].equals("claro"));
            i.addActionListener(e -> trocarTema(t[0]));
            gt.add(i); temas.add(i);
        }
        ex.add(temas);
        mb.add(ex);

        JMenu da = new JMenu("Dados");
        da.setMnemonic('D');
        da.add(tituloDeMenu("No banco: o que vem"));
        da.add(aTabelas);
        da.add(aCondicoes);
        da.add(item("Consulta em SQL…", "dados", null, () -> { if (rel != null) dados.editarConsulta(); }));
        da.addSeparator();
        da.add(tituloDeMenu("No relatório: o que fazer com o que veio"));
        da.add(aFormulas);
        da.add(item("Filtro do relatório…", "buscar", null, () -> abrirFormulas(Formulas.Tipo.FILTRO)));
        da.addSeparator();
        da.add(aMapa);
        mb.add(da);

        JMenu r = new JMenu("Relatório");
        r.setMnemonic('R');
        r.add(item("Configurar página…", "pagina", null, this::configurarPagina));
        r.add(menuSecoes);
        r.add(item("Fontes…", "texto", null, () -> {
            if (rel == null) return;
            new DialogoFontes(this, rel, (Compilador.Versao) versao.getSelectedItem()).setVisible(true);
        }));
        menuSecoes.addMenuListener(new javax.swing.event.MenuListener() {
            public void menuSelected(javax.swing.event.MenuEvent e) { montarMenuSecoes(); }
            public void menuDeselected(javax.swing.event.MenuEvent e) { }
            public void menuCanceled(javax.swing.event.MenuEvent e) { }
        });
        mb.add(r);

        JMenu c = new JMenu("Compilar");
        c.setMnemonic('C');
        c.add(aCompilar);
        c.add(aCompilarTudo);
        c.add(aConferir);
        c.add(aPreviaReal);
        compilarAoSalvar.addActionListener(e -> PREFS.putBoolean("compilarAoSalvar", compilarAoSalvar.isSelected()));
        c.add(compilarAoSalvar);
        c.addSeparator();
        c.add(item("Gerenciar versões do JasperReports…", "versoes", null, () -> { new DialogoVersoes(this).setVisible(true); carregarVersoes(); }));
        mb.add(c);

        JMenu aj = new JMenu("Ajuda");
        aj.setMnemonic('j');
        aj.add(aAjuda);
        aj.add(item("Atalhos de teclado", null, null, () -> Ajuda.mostrar(this, "atalhos")));
        aj.add(item("Seções do relatório", null, null, () -> Ajuda.mostrar(this, "secoes")));
        aj.add(item("Expressões e campos", null, null, () -> Ajuda.mostrar(this, "dados")));
        aj.addSeparator();
        aj.add(item("Perguntar ao Aprendiz", null, null, this::perguntarAoAprendiz));
        aj.addSeparator();
        aj.add(item("Registro de erros", null, null, this::abrirRegistro));
        aj.add(item("Sobre o JasperLivre", "logo", null, this::sobre));
        mb.add(aj);
        return mb;
    }

    JMenuItem item(String nome, String icone, KeyStroke tecla, Runnable r) {
        return new JMenuItem(acao(nome, icone, tecla, null, r));
    }

    void montarMenuSecoes() {
        menuSecoes.removeAll();
        for (String[] s : Relatorio.SECOES) {
            if (s[0].equals("detail")) continue;
            JCheckBoxMenuItem i = new JCheckBoxMenuItem(s[1], rel.temSecao(s[0]));
            i.setToolTipText(Designer.dicaSecao(s[0]));
            i.addActionListener(e -> {
                if (i.isSelected()) rel.criarSecao(s[0], 30);
                else {
                    org.w3c.dom.Element b = rel.bandaDaSecao(s[0]);
                    if (b == null || Relatorio.elementos(b).isEmpty() || JOptionPane.showConfirmDialog(this,
                        "A seção \"" + s[1] + "\" tem elementos. Remover mesmo assim?", "Remover seção", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
                        rel.removerSecao(s[0]);
                }
            });
            menuSecoes.add(i);
        }
    }

    JPanel criarStatus() {
        JPanel p = new JPanel(new BorderLayout(12, 0));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Tema.linha()), new EmptyBorder(3, 8, 3, 8)));
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 0));
        for (JLabel l : new JLabel[]{stPosicao, stZoom, stVersao}) { l.setForeground(Tema.textoSecundario()); dir.add(l); }
        // Barra de trabalho (0.15): gira enquanto uma tarefa demorada roda (compilar, recuperar, conferir…).
        progresso.setIndeterminate(true);
        progresso.setVisible(false);
        progresso.setPreferredSize(new Dimension(110, 12));
        JPanel esq = new JPanel(new BorderLayout(8, 0));
        esq.setOpaque(false);
        esq.add(progresso, BorderLayout.WEST);
        esq.add(stStatus, BorderLayout.CENTER);
        p.add(esq, BorderLayout.CENTER);
        p.add(dir, BorderLayout.EAST);
        return p;
    }

    final JProgressBar progresso = new JProgressBar();
    int tarefas;

    /**
     * Mostra que uma tarefa demorada está em andamento (0.15): a barra da linha de status gira e o texto fica
     * até ela terminar. Devolve o que se chama no fim (uma vez só; pode ser chamado de qualquer thread).
     */
    Runnable ocupado(String texto) {
        Runnable ligar = () -> {
            tarefas++;
            if (limparStatus != null) limparStatus.stop();
            stStatus.setText(texto);
            progresso.setVisible(true);
        };
        if (SwingUtilities.isEventDispatchThread()) ligar.run(); else SwingUtilities.invokeLater(ligar);
        java.util.concurrent.atomic.AtomicBoolean feito = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (!feito.compareAndSet(false, true)) return;
            Runnable desligar = () -> {
                tarefas = Math.max(0, tarefas - 1);
                if (tarefas == 0) {
                    progresso.setVisible(false);
                    if (stStatus.getText().equals(texto)) stStatus.setText(" ");
                }
            };
            if (SwingUtilities.isEventDispatchThread()) desligar.run(); else SwingUtilities.invokeLater(desligar);
        };
    }

    void arrastarESoltar() {
        setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }
            @Override @SuppressWarnings("unchecked") public boolean importData(TransferSupport s) {
                try {
                    List<File> f = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    for (File arq : f) abrir(arq.toPath());
                    return true;
                } catch (Exception e) { return false; }
            }
        });
    }

    // ------------------------------------------------------------------ relatório atual

    /**
     * Abre o conteúdo numa aba nova (ou no lugar do "Novo relatório" vazio e sem alterações, se for a aba atual)
     * e passa a editá-lo.
     */
    void carregar(String conteudo, Path origem) throws Exception {
        Relatorio novo = new Relatorio(conteudo);
        novo.definirPasta(origem == null ? null : origem.getParent());
        if (atual != null && !aplicarXmlPendente()) throw new IllegalStateException("O XML da aba atual tem um erro: corrija ou desfaça antes.");
        Documento d;
        boolean reaproveitar = atual != null && atual.arquivo == null && !atual.rel.isModificado() && !xmlSujo && origem != null;
        if (reaproveitar) d = atual;
        else {
            d = new Documento();
            documentos.add(d);
            trocandoDocumento = true;
            JPanel vazio = new JPanel();
            vazio.setPreferredSize(new Dimension(0, 0));
            abasDocumentos.addTab("", vazio);
            abasDocumentos.setTabComponentAt(documentos.size() - 1, cabecalhoDaAba(d));
            trocandoDocumento = false;
        }
        d.rel = novo;
        d.arquivo = origem;
        d.marca = marcaDoArquivo(origem);
        d.ouvindo = false;
        d.versao = null;
        atual = null;
        ativar(d);
        selecionarVersaoDeclarada(Relatorio.versaoDeclarada(conteudo));
        d.versao = (Compilador.Versao) versao.getSelectedItem();
        if (rel.soXml() != null) status("Relatório no formato do JasperReports 7 com algo que o editor visual ainda não conhece ("
            + rel.soXml() + "): edite pela aba XML.");
        else if (rel.formato7()) status("Relatório no formato do JasperReports 7: o editor grava de volta nesse formato."
            + (rel.temReservados() ? " Gráficos, tabelas e outros componentes aparecem como caixas: mova e redimensione no designer e edite o conteúdo pela aba XML." : ""));
    }

    /** Passa a editar o relatório de uma aba: designer, painéis, XML e versão escolhida. */
    void ativar(Documento d) {
        if (d == atual) return;
        if (atual != null) {
            if (!aplicarXmlPendente()) { trocandoDocumento = true; abasDocumentos.setSelectedIndex(documentos.indexOf(atual)); trocandoDocumento = false; return; }
            atual.versao = (Compilador.Versao) versao.getSelectedItem();
            if (dialogoPrevia != null) { dialogoPrevia.dispose(); dialogoPrevia = null; }
        }
        atual = d;
        rel = d.rel;
        arquivo = d.arquivo;
        if (!d.ouvindo) {
            d.ouvindo = true;
            Relatorio esse = d.rel;
            esse.aoAlterar(() -> {
                atualizarAba(d);
                if (rel != esse) return;
                designer.atualizar();
                propriedades.atualizar();
                dados.atualizar();
                estrutura.atualizar();
                atualizarTitulo();
                atualizarAcoes();
            });
        }
        designer.setRelatorio(rel);
        designer.setPastaBase(arquivo == null ? null : arquivo.getParent());
        propriedades.atualizar();
        dados.atualizar();
        estrutura.atualizar();
        if (abas.getSelectedIndex() == 1) mostrarXml();
        if (d.versao != null) versao.setSelectedItem(d.versao);
        trocandoDocumento = true;
        abasDocumentos.setSelectedIndex(documentos.indexOf(d));
        trocandoDocumento = false;
        atualizarAba(d);
        atualizarTitulo();
        atualizarAcoes();
        focarEditor();
    }

    /** Cabeçalho da aba: nome do arquivo (• quando alterado) e o × para fechar. */
    JComponent cabecalhoDaAba(Documento d) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        p.setOpaque(false);
        JLabel nome = new JLabel();
        nome.setIcon(Icones.de("pagina", 14));
        JButton fechar = new JButton("×");
        fechar.setMargin(new Insets(0, 3, 0, 3));
        fechar.setBorderPainted(false);
        fechar.setContentAreaFilled(false);
        fechar.setFocusable(false);
        fechar.setToolTipText("Fechar (Ctrl+W)");
        fechar.addActionListener(e -> fecharDocumento(d));
        p.add(nome);
        p.add(fechar);
        p.putClientProperty("nome", nome);
        // clicar no rótulo também troca de aba (o JLabel não repassa o clique)
        nome.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) { fecharDocumento(d); return; }
                ativar(d);
            }
        });
        return p;
    }

    void atualizarAba(Documento d) {
        int i = documentos.indexOf(d);
        if (i < 0 || i >= abasDocumentos.getTabCount()) return;
        Component c = abasDocumentos.getTabComponentAt(i);
        if (!(c instanceof JComponent)) return;
        JLabel nome = (JLabel) ((JComponent) c).getClientProperty("nome");
        String n = d.arquivo == null ? "Novo relatório" : d.arquivo.getFileName().toString();
        nome.setText((d.rel.isModificado() || (d == atual && xmlSujo) ? "• " : "") + n);
        nome.setToolTipText(d.arquivo == null ? "Ainda não salvo" : d.arquivo.toString());
    }

    /** Fecha a aba (perguntando se há alterações). A última aba fechada vira um relatório novo. */
    void fecharDocumento(Documento d) {
        if (d != atual) ativar(d);
        if (atual != d || !confirmarDescarte()) return;
        int i = documentos.indexOf(d);
        documentos.remove(i);
        trocandoDocumento = true;
        abasDocumentos.removeTabAt(i);
        trocandoDocumento = false;
        atual = null;
        if (documentos.isEmpty()) novo();
        else ativar(documentos.get(Math.min(i, documentos.size() - 1)));
    }

    Documento documentoDe(Path p) {
        for (Documento d : documentos) if (d.arquivo != null && d.arquivo.equals(p.toAbsolutePath())) return d;
        return null;
    }

    void trocarDocumento(int delta) {
        if (documentos.size() < 2) return;
        int i = (documentos.indexOf(atual) + delta + documentos.size()) % documentos.size();
        ativar(documentos.get(i));
    }

    void novo() {
        try { carregar(Relatorio.modeloNovo(), null); status("Novo relatório (A4, retrato)."); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** Assistente: lista, lista com grupos, etiquetas, ficha, em branco ou um modelo guardado. */
    void novoComAssistente() {
        String xml = DialogoNovo.mostrar(this);
        if (xml == null) return;
        try { carregar(xml, null); rel.alterado(); status("Relatório novo criado. Salve (Ctrl+S) para escolher o nome do arquivo."); }
        catch (Exception e) { erro("Não foi possível criar o relatório", e); }
    }

    /** Guarda o relatório atual como modelo (aparece no assistente de relatório novo). */
    void salvarComoModelo() {
        if (rel == null || !aplicarXmlPendente()) return;
        String n = JOptionPane.showInputDialog(this, "Nome do modelo (aparece em Arquivo → Novo…):", arquivo == null ? rel.nome() : arquivo.getFileName().toString().replaceAll("(?i)\\.jrxml$", ""));
        if (n == null || n.isBlank()) return;
        try {
            Path p = Modelos.guardar(n.trim(), rel.texto());
            status("Modelo guardado: " + p.getFileName() + " (em " + p.getParent() + ").");
        } catch (Exception e) { erro("Não foi possível guardar o modelo", e); }
    }

    void abrir() {
        JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
        fc.addChoosableFileFilter(new FileNameExtensionFilter("Relatórios compilados (*.jasper) — recupera o .jrxml", "jasper"));
        fc.setFileFilter(new FileNameExtensionFilter("Relatórios JasperReports (*.jrxml, *.jasper)", "jrxml", "jasper"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) abrir(fc.getSelectedFile().toPath());
    }

    public void abrir(Path p) {
        if (p.toString().toLowerCase().endsWith(".jasper")) { recuperar(p); return; }
        Documento ja = documentoDe(p);
        if (ja != null) { ativar(ja); status("Já estava aberto: " + p.getFileName()); return; }
        try {
            carregar(Relatorio.lerArquivo(p), p.toAbsolutePath());
            PREFS.put("pasta", p.toAbsolutePath().getParent().toString());
            lembrarRecente(p.toAbsolutePath());
            status("Aberto: " + p.getFileName());
        } catch (Exception e) {
            erro("Não foi possível abrir o arquivo", e);
        }
    }

    /** Data e tamanho do arquivo no disco; null se ele não existe. */
    static String marcaDoArquivo(Path p) {
        try { return p == null ? null : Files.getLastModifiedTime(p).toMillis() + "/" + Files.size(p); }
        catch (java.io.IOException naoExiste) { return null; }
    }

    /** O arquivo do documento foi alterado por outro programa depois de aberto ou salvo aqui? */
    static boolean mudouNoDisco(Documento d) {
        String agora = marcaDoArquivo(d.arquivo);
        return d.marca != null && agora != null && !agora.equals(d.marca);
    }

    boolean salvar(boolean comoNovo) {
        if (!aplicarXmlPendente()) return false;
        if (arquivo != null && !comoNovo && mudouNoDisco(atual)) {
            Object[] opcoes = {"Salvar com outro nome…", "Substituir", "Cancelar"};
            int o = JOptionPane.showOptionDialog(this, "Outro programa alterou " + arquivo.getFileName() + " depois que ele foi aberto aqui.\n\n"
                + "Se substituir, o que foi feito lá se perde.", "O arquivo mudou no disco", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, opcoes, opcoes[0]);
            if (o == 0) comoNovo = true;
            else if (o != 1) return false;
        }
        Path destino = arquivo;
        if (arquivo == null || comoNovo) {
            JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
            fc.setFileFilter(new FileNameExtensionFilter("Relatórios JasperReports (*.jrxml)", "jrxml"));
            fc.setSelectedFile(new File(arquivo == null ? rel.nome() + ".jrxml" : arquivo.getFileName().toString()));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
            Path p = fc.getSelectedFile().toPath();
            if (!p.toString().toLowerCase().endsWith(".jrxml")) p = Paths.get(p + ".jrxml");
            if (Files.exists(p) && !p.equals(arquivo) && JOptionPane.showConfirmDialog(this, p.getFileName() + " já existe. Substituir?",
                "Salvar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return false;
            p = p.toAbsolutePath();
            Documento outro = documentoDe(p);
            if (outro != null && outro != atual) {
                JOptionPane.showMessageDialog(this, p.getFileName() + " está aberto em outra aba. Feche a outra aba ou escolha outro nome.", "Salvar", JOptionPane.WARNING_MESSAGE);
                return false;
            }
            destino = p;
        }
        try {
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            rel.marcarVersao(App.VERSAO, v == null ? null : v.nome);
            Relatorio.gravarArquivo(destino, rel.texto());
            // só agora o documento passa a ser o arquivo novo: se a gravação falhar, continua no de antes
            if (!destino.equals(arquivo)) {
                arquivo = atual.arquivo = destino;
                rel.definirPasta(destino.getParent());
                designer.setPastaBase(destino.getParent());
                PREFS.put("pasta", destino.getParent().toString());
            }
            atual.marca = marcaDoArquivo(destino);
            rel.marcarSalvo();
            atualizarAba(atual);
            lembrarRecente(arquivo);
            atualizarTitulo();
            if (abas.getSelectedIndex() == 1) mostrarXml();
            status("Salvo: " + arquivo.getFileName());
            if (compilarAoSalvar.isSelected()) compilarArquivo();
            return true;
        } catch (Exception e) {
            erro("Não foi possível salvar", e);
            return false;
        }
    }

    boolean confirmarDescarte() {
        if (rel == null || (!rel.isModificado() && !xmlSujo)) return true;
        int r = JOptionPane.showConfirmDialog(this, "Há alterações não salvas em " + nomeArquivo() + ". Deseja salvar?",
            "Alterações não salvas", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        return r == JOptionPane.NO_OPTION || (r == JOptionPane.YES_OPTION && salvar(false));
    }

    void sair() {
        // primeiro o XML pendente da aba atual: enquanto ele tiver erro, não dá para passar às outras abas
        Documento resolvido = null;
        if (xmlSujo) {
            if (!confirmarDescarte()) return;
            xmlSujo = false;
            resolvido = atual;
        }
        for (Documento d : new ArrayList<>(documentos)) {
            if (d == resolvido || !d.rel.isModificado()) continue;
            ativar(d);
            if (atual != d) return;
            if (!confirmarDescarte()) return;
        }
        PREFS.putBoolean("maximizada", (getExtendedState() & MAXIMIZED_BOTH) != 0);
        if ((getExtendedState() & MAXIMIZED_BOTH) == 0) { PREFS.putInt("largura", getWidth()); PREFS.putInt("altura", getHeight()); }
        PREFS.putDouble("zoom", designer.zoom());
        dispose();
        if (--janelasAbertas <= 0) System.exit(0);
    }

    /**
     * Abre o .jrxml de um sub-relatório numa janela nova. Procura, na pasta do relatório atual,
     * o arquivo com o mesmo nome do .jasper da expressão; se não achar, pergunta onde ele está.
     */
    void abrirSubrelatorio(org.w3c.dom.Element el) {
        String arq = Relatorio.arquivoSubrelatorio(el);
        Path pasta = arquivo != null ? arquivo.getParent() : Paths.get(PREFS.get("pasta", System.getProperty("user.home")));
        String base = arq == null ? null : arq.replaceAll("(?i)\\.(jasper|jrxml)$", "");
        Path achado = null;
        if (base != null) {
            try (java.util.stream.Stream<Path> s = Files.list(pasta)) {
                achado = s.filter(p -> p.getFileName().toString().equalsIgnoreCase(base + ".jrxml")).findFirst().orElse(null);
            } catch (Exception ignorado) { }
        }
        if (achado == null && base != null && Files.exists(pasta.resolve(base + ".jasper"))) {
            if (JOptionPane.showConfirmDialog(this, "Não encontrei " + base + ".jrxml, mas existe o " + base + ".jasper (compilado) na pasta.\n\n"
                + "Recuperar o .jrxml a partir dele e abrir numa aba nova?", "Abrir sub-relatório", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
                recuperar(pasta.resolve(base + ".jasper"));
            return;
        }
        if (achado == null) {
            String msg = base == null
                ? "A expressão do sub-relatório não tem um nome de arquivo fixo:\n" + Relatorio.expressao(el, "subreportExpression")
                  + "\n\nEscolha o .jrxml do sub-relatório."
                : "Não encontrei " + base + ".jrxml na pasta do relatório:\n" + pasta
                  + "\n\nEscolha onde ele está. Se existir só o " + arq + " (já compilado), sem o .jrxml,"
                  + "\no JasperLivre ainda não consegue abri-lo.";
            if (JOptionPane.showConfirmDialog(this, msg, "Abrir sub-relatório", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.INFORMATION_MESSAGE) != JOptionPane.OK_OPTION) return;
            JFileChooser fc = new JFileChooser(pasta.toFile());
            fc.setFileFilter(new FileNameExtensionFilter("Relatórios JasperReports (*.jrxml)", "jrxml"));
            if (base != null) fc.setSelectedFile(pasta.resolve(base + ".jrxml").toFile());
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            achado = fc.getSelectedFile().toPath().toAbsolutePath();
        }
        Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
        abrir(achado);
        if (v != null && atual != null && achado.equals(atual.arquivo) && atual.versao != v) { versao.setSelectedItem(v); atual.versao = v; }
        status("Sub-relatório aberto numa aba: " + achado.getFileName() + ". Salve lá e compile tudo (Ctrl+F9) daqui.");
    }

    String nomeArquivo() { return arquivo == null ? "Novo relatório" : arquivo.getFileName().toString(); }

    void atualizarTitulo() {
        setTitle((rel != null && rel.isModificado() ? "• " : "") + nomeArquivo() + " — JasperLivre");
    }

    void atualizarAcoes() {
        boolean naXml = abas.getSelectedIndex() == 1;
        acaoDesfazer.setEnabled(naXml ? desfazerXml.canUndo() || rel.podeDesfazer() : rel != null && rel.podeDesfazer());
        acaoRefazer.setEnabled(naXml ? desfazerXml.canRedo() : rel != null && rel.podeRefazer());
        boolean temSel = !designer.selecionados().isEmpty() && !naXml;
        for (Action a : acoesDeElemento) a.setEnabled(temSel);
        // no formato 7, o editor ainda não grava gráficos, tabelas, listas, tabelas cruzadas nem códigos de barras novos
        boolean f7 = rel != null && rel.formato7();
        for (String f : Designer.SO_FORMATO_6) {
            JToggleButton b = ferramentas.get(f);
            if (b != null) b.setEnabled(!f7);
        }
    }

    void lembrarRecente(Path p) {
        List<String> l = new ArrayList<>(Arrays.asList(PREFS.get("recentes", "").split("\n")));
        l.removeIf(s -> s.isBlank() || s.equals(p.toString()));
        l.add(0, p.toString());
        while (l.size() > 8) l.remove(l.size() - 1);
        PREFS.put("recentes", String.join("\n", l));
        montarRecentes();
    }

    void montarRecentes() {
        menuRecentes.removeAll();
        for (String s : PREFS.get("recentes", "").split("\n")) {
            if (s.isBlank()) continue;
            JMenuItem i = new JMenuItem(Paths.get(s).getFileName().toString());
            i.setToolTipText(s);
            i.addActionListener(e -> abrir(Paths.get(s)));
            menuRecentes.add(i);
        }
        menuRecentes.setEnabled(menuRecentes.getItemCount() > 0);
    }

    // ------------------------------------------------------------------ abas Designer / XML

    void trocarAba() {
        int nova = abas.getSelectedIndex();
        if (abaAnterior == 1 && nova == 0 && !aplicarXmlPendente()) { abas.setSelectedIndex(1); return; }
        if (nova == 1) mostrarXml();
        abaAnterior = nova;
        atualizarAcoes();
        focarEditor();
    }

    void mostrarXml() {
        carregandoXml = true;
        int pos = xml.getCaretPosition();
        String texto;
        try {
            texto = rel.texto();
        } catch (IllegalStateException e) {
            // há um elemento que o formato 7 ainda não recebe (ex.: colado de um relatório do formato 6)
            texto = "<!-- " + e.getMessage().replace("--", "- -") + " -->\n" + rel.xml();
        }
        xml.setText(texto);
        xml.setCaretPosition(Math.min(pos, xml.getDocument().getLength()));
        desfazerXml.discardAllEdits();
        carregandoXml = false;
        xmlSujo = false;
    }

    /** Aplica o texto da aba XML no relatório. Retorna false se o XML for inválido. */
    boolean aplicarXmlPendente() {
        if (!xmlSujo) return true;
        try {
            rel.substituir(xml.getText());
            xmlSujo = false;
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "O XML tem um erro e não pôde ser aplicado:\n\n" + explicar(e).replace("O arquivo tem um erro de XML n", "N"),
                "XML inválido", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    void desfazer() {
        if (abas.getSelectedIndex() == 1 && desfazerXml.canUndo()) desfazerXml.undo();
        else if (rel.podeDesfazer()) { rel.desfazer(); if (abas.getSelectedIndex() == 1) mostrarXml(); }
        atualizarAcoes();
    }

    void refazer() {
        if (abas.getSelectedIndex() == 1 && desfazerXml.canRedo()) desfazerXml.redo();
        else if (rel.podeRefazer()) { rel.refazer(); if (abas.getSelectedIndex() == 1) mostrarXml(); }
        atualizarAcoes();
    }

    // ------------------------------------------------------------------ exibição

    // ------------------------------------------------------------------ paleta, alinhar, área de transferência, tema

    /** Paleta vertical com as ferramentas de criação (à esquerda da folha). */
    JComponent criarPaleta() {
        JToolBar p = new JToolBar(JToolBar.VERTICAL);
        p.setFloatable(false);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Tema.linha()), new EmptyBorder(4, 3, 4, 3)));
        ButtonGroup g = new ButtonGroup();
        String[][] itens = {
            {"selecao", "Selecionar e mover (Esc). Ctrl/Shift+clique ou arrastar uma área: vários elementos."}, null,
            {"texto", "Texto fixo"}, {"campo", "Campo (expressão)"}, null,
            {"linha", "Linha"}, {"retangulo", "Retângulo"}, {"elipse", "Elipse"}, null,
            {"imagem", "Imagem (logotipo, figura)"}, {"codigobarras", "Código de barras (ex.: chave da NF-e)"}, {"qrcode", "QR Code"}, null,
            {"moldura", "Moldura: agrupa elementos que se movem juntos"},
            {"lista", "Lista: repete o seu conteúdo para cada linha de um conjunto de dados (ex.: duplicatas da nota)"},
            {"tabela", "Tabela: colunas com cabeçalho, linhas de um conjunto de dados e totais no rodapé"},
            {"grafico", "Gráfico: pizza, barras, linhas ou área (troque o tipo nas propriedades)"},
            {"cruzada", "Tabela cruzada: totais por linha e coluna (ex.: vendas por cliente × mês)"},
            {"subrelatorio", "Sub-relatório"}, {"quebra", "Quebra de página"}};
        for (String[] f : itens) {
            if (f == null) { p.addSeparator(); continue; }
            JToggleButton b = new JToggleButton(Icones.de(f[0], 22), f[0].equals("selecao"));
            b.setToolTipText("<html><b>" + f[1] + "</b>" + (f[0].equals("selecao") ? "" : "<br>Escolha e clique na folha, dentro da seção (ou moldura/lista).") + "</html>");
            b.setFocusable(false);
            b.addActionListener(e -> { if (abas.getSelectedIndex() != 0) abas.setSelectedIndex(0); if (designer.isPrevia()) alternarPrevia(false); designer.setFerramenta(f[0]); });
            g.add(b); p.add(b); ferramentas.put(f[0], b);
        }
        return p;
    }

    /** Menu de alinhar, igualar e distribuir (barra de ferramentas e menu Formatar). */
    JPopupMenu menuAlinhar() {
        JPopupMenu m = new JPopupMenu();
        Object[][] itens = {
            {"Alinhar à esquerda", "esquerda", "al-esquerda", KeyEvent.VK_LEFT}, {"Centralizar na horizontal", "centro", "al-centro", null},
            {"Alinhar à direita", "direita", "al-direita", KeyEvent.VK_RIGHT}, null,
            {"Alinhar pelo topo", "topo", "al-topo", KeyEvent.VK_UP}, {"Centralizar na vertical", "meio", "al-meio", null},
            {"Alinhar pela base", "base", "al-base", KeyEvent.VK_DOWN}, null,
            {"Mesma largura", "largura", "mesmo-tamanho", null}, {"Mesma altura", "altura", null, null}, {"Mesmo tamanho", "tamanho", null, null}, null,
            {"Distribuir na horizontal", "distribuirH", null, null}, {"Distribuir na vertical", "distribuirV", null, null}};
        for (Object[] i : itens) {
            if (i == null) { m.addSeparator(); continue; }
            JMenuItem mi = new JMenuItem((String) i[0], i[2] == null ? null : Icones.de((String) i[2], 16));
            if (i[3] != null) mi.setAccelerator(KeyStroke.getKeyStroke((Integer) i[3], MENU | InputEvent.SHIFT_DOWN_MASK));
            mi.addActionListener(e -> {
                if (designer.selecionados().size() < 2) { status("Selecione dois ou mais elementos (Ctrl+clique ou arraste uma área). O último é a referência."); return; }
                designer.alinhar((String) i[1]);
            });
            m.add(mi);
        }
        return m;
    }

    /** Copia os elementos selecionados (como texto: dá para colar em outra janela/relatório). */
    boolean copiar() {
        if (abas.getSelectedIndex() != 0) return false;
        String t = designer.copiar();
        if (t == null) return false;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(t), null);
        status(designer.selecionados().size() + " elemento(s) copiado(s).");
        return true;
    }

    void colar() {
        if (abas.getSelectedIndex() != 0) return;
        try {
            String t = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (!Relatorio.ehTransferencia(t)) { status("A área de transferência não tem elementos do JasperLivre."); return; }
            int n = designer.colar(t).size();
            status(n + " elemento(s) colado(s). Campos e parâmetros que faltavam foram criados.");
        } catch (Exception e) {
            status("Não foi possível colar: " + e.getMessage());
        }
    }

    void trocarTema(String tema) {
        Tema.aplicar(tema, true);
        designer.repaint();
        propriedades.atualizar();
        dados.atualizar();
        estrutura.atualizar();
        status(tema.equals("escuro") ? "Tema escuro." : "Tema claro.");
    }

    // ------------------------------------------------------------------ recuperar .jrxml de .jasper

    void recuperarEscolhendo() {
        JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
        fc.setDialogTitle("Relatório compilado (.jasper) a recuperar");
        fc.setFileFilter(new FileNameExtensionFilter("Relatórios compilados (*.jasper)", "jasper"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) recuperar(fc.getSelectedFile().toPath().toAbsolutePath());
    }

    /** Gera o .jrxml a partir do .jasper (ao lado dele) e abre. Descobre sozinho a versão que o compilou. */
    void recuperar(Path jasper) {
        Path base = jasper.toAbsolutePath();
        String nome = base.getFileName().toString().replaceAll("(?i)\\.jasper$", "");
        Path destino = base.resolveSibling(nome + ".jrxml");
        if (Files.exists(destino)) {
            int r = JOptionPane.showConfirmDialog(this, "Já existe " + destino.getFileName() + " na mesma pasta.\n\nAbrir o .jrxml existente?\n"
                + "(Não: recupera do .jasper com outro nome, " + nome + "-recuperado.jrxml)", "Recuperar", JOptionPane.YES_NO_CANCEL_OPTION);
            if (r == JOptionPane.YES_OPTION) { abrir(destino); return; }
            if (r != JOptionPane.NO_OPTION) return;
            destino = base.resolveSibling(nome + "-recuperado.jrxml");
        }
        Path saida = destino;
        Compilador.Versao pref = (Compilador.Versao) versao.getSelectedItem();
        log("Recuperando " + base.getFileName() + "…");
        Runnable fim = ocupado("Recuperando o .jrxml (tentando cada versão do JasperReports)…");
        new SwingWorker<Compilador.Versao, String>() {
            @Override protected Compilador.Versao doInBackground() throws Exception { return Compilador.recuperar(pref, base, saida, this::publish); }
            @Override protected void process(List<String> l) { l.forEach(Janela.this::log); }
            @Override protected void done() {
                fim.run();
                try {
                    Compilador.Versao v = get();
                    if (v == null) {
                        log("✘ Nenhuma versão instalada conseguiu ler o arquivo. Importe a versão do sistema em Compilar → Gerenciar versões.");
                        mostrarMensagens();
                        return;
                    }
                    log("✔ Recuperado com JasperReports " + v.nome + ": " + saida.getFileName() + " (o .jasper foi compilado com essa versão ou uma compatível).");
                    abrir(saida);
                    for (int i = 0; i < versao.getItemCount(); i++) if (versao.getItemAt(i).pasta.equals(v.pasta)) versao.setSelectedIndex(i);
                } catch (Exception e) {
                    log("✘ Erro ao recuperar: " + e.getMessage());
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ compilar tudo

    /** Compila o relatório e, em seguida, todos os sub-relatórios que ele usa (e os deles), na mesma versão. */
    void compilarTudo() {
        if (arquivo == null || rel.isModificado() || xmlSujo) {
            boolean antes = compilarAoSalvar.isSelected();
            compilarAoSalvar.setSelected(false);
            try { if (!salvar(false)) return; } finally { compilarAoSalvar.setSelected(antes); }
        }
        Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
        if (v == null) { log("Nenhuma versão do JasperReports instalada."); return; }
        List<Path> fila = new ArrayList<>(List.of(arquivo));
        List<String> naoEncontrados = new ArrayList<>();
        for (int i = 0; i < fila.size() && i < 100; i++) {
            try {
                Relatorio r = new Relatorio(Relatorio.lerArquivo(fila.get(i)));
                for (org.w3c.dom.Element s : r.subrelatorios()) {
                    String arq = Relatorio.arquivoSubrelatorio(s);
                    if (arq == null) { naoEncontrados.add("(expressão sem nome fixo) em " + fila.get(i).getFileName()); continue; }
                    Path jrxml = fila.get(i).resolveSibling(arq.replaceAll("(?i)\\.(jasper|jrxml)$", "") + ".jrxml");
                    if (Files.exists(jrxml)) { if (!fila.contains(jrxml.toAbsolutePath())) fila.add(jrxml.toAbsolutePath()); }
                    else naoEncontrados.add(jrxml.getFileName().toString());
                }
            } catch (Exception e) { log("Não foi possível ler " + fila.get(i).getFileName() + ": " + explicar(e)); }
        }
        log("Compilar tudo: " + fila.size() + " relatório(s) com JasperReports " + v.nome + ".");
        for (String n : naoEncontrados) log("  ! sub-relatório sem .jrxml na pasta: " + n);
        aCompilar.setEnabled(false); aCompilarTudo.setEnabled(false);
        Runnable fim = ocupado("Compilando " + fila.size() + " relatório(s)…");
        new SwingWorker<int[], String>() {
            @Override protected int[] doInBackground() throws Exception {
                int ok = 0, erro = 0;
                for (Path p : fila) {
                    Path dest = Paths.get(p.toString().replaceAll("(?i)\\.jrxml$", "") + ".jasper");
                    publish("→ " + p.getFileName());
                    if (Compilador.compilar(v, p, dest, this::publish) == 0) ok++; else erro++;
                }
                return new int[]{ok, erro};
            }
            @Override protected void process(List<String> l) { l.forEach(Janela.this::log); }
            @Override protected void done() {
                fim.run();
                aCompilar.setEnabled(true); aCompilarTudo.setEnabled(true);
                try {
                    int[] r = get();
                    log((r[1] == 0 ? "✔ " : "✘ ") + r[0] + " compilado(s), " + r[1] + " com erro.");
                    status(r[1] == 0 ? "Tudo compilado: " + r[0] + " relatório(s)." : r[1] + " relatório(s) com erro. Veja as mensagens.");
                    if (r[1] > 0) mostrarMensagens();
                } catch (Exception e) { log("✘ " + e.getMessage()); }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ busca na aba XML

    JComponent criarBusca() {
        barraBusca.setVisible(false);
        barraBusca.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Tema.linha()));
        JButton prox = new JButton("Próximo"), ant = new JButton("Anterior"), trocar = new JButton("Substituir todos"), fechar = new JButton("✕");
        campoBusca.addActionListener(e -> buscar(true));
        prox.addActionListener(e -> buscar(true));
        ant.addActionListener(e -> buscar(false));
        trocar.addActionListener(e -> substituirTodos());
        fechar.addActionListener(e -> { barraBusca.setVisible(false); xml.getHighlighter().removeAllHighlights(); xml.requestFocusInWindow(); });
        campoBusca.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "fechar");
        campoBusca.getActionMap().put("fechar", new AbstractAction() { public void actionPerformed(ActionEvent e) { fechar.doClick(); } });
        barraBusca.add(new JLabel(Icones.de("buscar", 16)));
        barraBusca.add(campoBusca); barraBusca.add(ant); barraBusca.add(prox); barraBusca.add(buscaMaiusculas);
        barraBusca.add(new JLabel("  Trocar por")); barraBusca.add(campoTroca); barraBusca.add(trocar); barraBusca.add(fechar);
        xml.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_F, MENU), "buscar");
        xml.getActionMap().put("buscar", new AbstractAction() { public void actionPerformed(ActionEvent e) { mostrarBusca(); } });
        xml.getInputMap().put(KeyStroke.getKeyStroke("F3"), "proximo");
        xml.getActionMap().put("proximo", new AbstractAction() { public void actionPerformed(ActionEvent e) { buscar(true); } });
        return barraBusca;
    }

    void mostrarBusca() {
        if (abas.getSelectedIndex() != 1) abas.setSelectedIndex(1);
        barraBusca.setVisible(true);
        if (xml.getSelectedText() != null && !xml.getSelectedText().contains("\n")) campoBusca.setText(xml.getSelectedText());
        campoBusca.selectAll();
        campoBusca.requestFocusInWindow();
        barraBusca.revalidate();
    }

    void buscar(boolean frente) {
        String t = campoBusca.getText();
        if (t.isEmpty()) return;
        String doc = xml.getText(), alvo = t;
        if (!buscaMaiusculas.isSelected()) { doc = doc.toLowerCase(); alvo = alvo.toLowerCase(); }
        int pos = frente ? doc.indexOf(alvo, xml.getSelectionEnd()) : doc.lastIndexOf(alvo, Math.max(0, xml.getSelectionStart() - 1));
        if (pos < 0) pos = frente ? doc.indexOf(alvo) : doc.lastIndexOf(alvo);
        javax.swing.text.Highlighter h = xml.getHighlighter();
        h.removeAllHighlights();
        if (pos < 0) { status("\"" + t + "\" não encontrado."); Toolkit.getDefaultToolkit().beep(); return; }
        int total = 0;
        for (int i = doc.indexOf(alvo); i >= 0 && total < 2000; i = doc.indexOf(alvo, i + alvo.length()), total++) {
            try { h.addHighlight(i, i + alvo.length(), new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(new Color(255, 213, 79, 120))); }
            catch (Exception ignorado) { }
        }
        xml.select(pos, pos + t.length());
        try {
            Rectangle r = xml.modelToView2D(pos).getBounds();
            r.height += 80;
            xml.scrollRectToVisible(r);
        } catch (Exception ignorado) { }
        status(total + " ocorrência(s) de \"" + t + "\".");
    }

    void substituirTodos() {
        String t = campoBusca.getText(), novo = campoTroca.getText();
        if (t.isEmpty()) return;
        String doc = xml.getText();
        String resultado = buscaMaiusculas.isSelected() ? doc.replace(t, novo)
            : doc.replaceAll("(?i)" + java.util.regex.Pattern.quote(t), java.util.regex.Matcher.quoteReplacement(novo));
        if (resultado.equals(doc)) { status("Nada para substituir."); return; }
        int n = (doc.length() - resultado.length()) / Math.max(1, t.length() - novo.length());
        xml.setText(resultado);
        status("Substituído" + (t.length() != novo.length() ? " (" + Math.abs(n) + " ocorrência(s))" : "") + ". Ctrl+Z desfaz.");
    }

    void definirZoom(double z) {
        designer.setZoom(z);
        String s = Math.round(designer.zoom() * 100) + "%";
        stZoom.setText("Zoom " + s);
        if (!s.equals(zoom.getSelectedItem())) zoom.setSelectedItem(s);
    }

    /** Zoom para caber a página inteira (ou só a largura) na área visível. */
    void ajustarZoom(boolean inteira) {
        if (rel == null) return;
        Container vp = designer.getParent();
        if (vp == null || vp.getWidth() == 0) return;
        double base = 96 / 72.0;
        double zl = (vp.getWidth() - Designer.CALHA - Designer.PAD * 2 - 8) / (rel.larguraPagina() * base);
        double za = (vp.getHeight() - Designer.PAD * 2 - 8) / (designer.alturaFolhaPt() * base);
        definirZoom(Math.max(0.25, inteira ? Math.min(zl, za) : zl));
    }

    void alternarPrevia(boolean previa) {
        if (abas.getSelectedIndex() != 0) abas.setSelectedIndex(0);
        if (previa) designer.setDadosDaPrevia(DialogoPrevia.dadosGuardados(rel, arquivo));
        designer.setPrevia(previa);
        botaoPrevia.setSelected(previa);
        ferramentas.values().forEach(b -> b.setEnabled(!previa));
        status(previa ? "Esboço da página com " + designer.origemDosDados() + ". Para o resultado real, do JasperReports, pressione F6. F5 volta ao designer." : "Designer.");
        if (previa) SwingUtilities.invokeLater(() -> ajustarZoom(true));
        focarEditor();
    }

    void configurarPagina() {
        if (rel.soXml() != null) {
            JOptionPane.showMessageDialog(this, "Este relatório está no formato do JasperReports 7 e só pode ser editado pela aba XML: mude o papel e as margens por lá.",
                "Configurar página", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DialogoPagina.mostrar(this, rel);
    }

    // ------------------------------------------------------------------ compilação

    void carregarVersoes() {
        Object atual = versao.getSelectedItem();
        versao.removeAllItems();
        List<Compilador.Versao> vs = Compilador.versoes();
        vs.forEach(versao::addItem);
        String preferida = atual != null ? ((Compilador.Versao) atual).nome : PREFS.get("versao", "");
        for (Compilador.Versao v : vs) if (v.nome.equals(preferida)) versao.setSelectedItem(v);
        aCompilar.setEnabled(!vs.isEmpty());
        if (vs.isEmpty()) {
            stVersao.setText("Nenhuma versão do JasperReports");
            log("Nenhuma versão do JasperReports foi encontrada. Use Compilar → Gerenciar versões para importar uma.");
        }
    }

    void selecionarVersaoDeclarada(String declarada) {
        if (declarada == null) return;
        for (int i = 0; i < versao.getItemCount(); i++)
            if (versao.getItemAt(i).nome.equals(declarada)) {
                versao.setSelectedIndex(i);
                log("Relatório criado com JasperReports " + declarada + " — versão selecionada automaticamente.");
                return;
            }
        log("Atenção: o relatório foi criado com JasperReports " + declarada + ", que não está instalada. "
            + "Importe essa versão em Compilar → Gerenciar versões para compilar com segurança.");
    }

    void compilar() {
        if (arquivo == null || rel.isModificado() || xmlSujo) {
            boolean antes = compilarAoSalvar.isSelected();
            compilarAoSalvar.setSelected(true);
            try { salvar(false); } finally { compilarAoSalvar.setSelected(antes); }
        } else compilarArquivo();
    }

    void compilarArquivo() {
        Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
        if (v == null) { log("Nenhuma versão do JasperReports instalada."); return; }
        Path destino = Paths.get(arquivo.toString().replaceAll("(?i)\\.jrxml$", "") + ".jasper");
        log("Compilando " + arquivo.getFileName() + " com JasperReports " + v.nome + "…");
        aCompilar.setEnabled(false);
        Runnable fim = ocupado("Compilando " + arquivo.getFileName() + "…");
        Path compilado = arquivo;
        List<String> mensagens = Collections.synchronizedList(new ArrayList<>());
        new SwingWorker<Integer, String>() {
            @Override protected Integer doInBackground() throws Exception {
                return Compilador.compilar(v, compilado, destino, linha -> { mensagens.add(linha); publish(linha); });
            }
            @Override protected void process(List<String> linhas) { linhas.forEach(Janela.this::log); }
            @Override protected void done() {
                fim.run();
                aCompilar.setEnabled(true);
                try {
                    int rc = get();
                    ultimaCompilacao = new Compilacao(rc == 0, v.nome, compilado, List.copyOf(mensagens));
                    if (rc == 0) { log("✔ Concluído: " + destino); status("Compilado: " + destino.getFileName()); }
                    else {
                        log("✘ A compilação falhou. Veja as mensagens acima.");
                        status("A compilação falhou.");
                        mostrarMensagens();
                        Toolkit.getDefaultToolkit().beep();
                        log("Conferindo as fórmulas para localizar o problema…");
                        conferirRelatorio();
                    }
                } catch (Exception e) {
                    log("✘ Erro ao executar o compilador: " + e.getMessage());
                    mostrarMensagens();
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ Ponte Jano (o Aprendiz comandando o editor)

    /** Na primeira abertura sem o Aprendiz, oferece instalá-lo uma vez (depois, só pelo botão). */
    void oferecerAprendizNaPrimeiraVez() {
        if (Boolean.getBoolean("jasperlivre.teste") || PREFS.getBoolean("aprendiz.oferecido", false)) return;
        javax.swing.Timer t = new javax.swing.Timer(2500, e -> {
            if (Ponte.aprendizInstalado()) return;
            PREFS.putBoolean("aprendiz.oferecido", true);
            oferecerAprendiz(true);
        });
        t.setRepeats(false);
        t.start();
    }

    /** Sem o Aprendiz: explica o que é e oferece instalar (o editor baixa o instalador oficial e o abre) ou a página. */
    void oferecerAprendiz(boolean primeiraVez) {
        List<String> opcoes = new ArrayList<>();
        if (InstalarAprendiz.suportado()) opcoes.add("Instalar o Aprendiz");
        opcoes.add("Abrir a página para baixar");
        opcoes.add(primeiraVez ? "Agora não" : "Fechar");
        int r = JOptionPane.showOptionDialog(this,
            "<html><body style='width:440px'>O <b>Aprendiz</b> " + (primeiraVez ? "ainda não está instalado" : "não foi encontrado")
            + " neste computador.<br><br>"
            + "Ele é o assistente do Projeto Jano que executa os seus pedidos aqui no editor (cria relatórios, adiciona "
            + "campos, troca a consulta, explica erros de compilação) e tira dúvidas sobre o JasperReports, em português "
            + "e sem internet. É gratuito e roda só neste computador.<br><br>"
            + (primeiraVez ? "Quer instalá-lo agora? Depois, o botão <b>Perguntar ao Aprendiz</b> também oferece."
               : "Procurei o aviso de instalação em:<br>" + String.join("<br>", Ponte.ondeProcurei())
                 + "<br><br>Se ele já está instalado, abra-o uma vez pelo menu do sistema e tente de novo.")
            + "</body></html>",
            "Perguntar ao Aprendiz", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null,
            opcoes.toArray(), opcoes.get(0));
        String escolha = r >= 0 ? opcoes.get(r) : "";
        if (escolha.equals("Instalar o Aprendiz")) {
            instalarAprendiz();
        } else if (escolha.equals("Abrir a página para baixar")) {
            try { Desktop.getDesktop().browse(java.net.URI.create(Ponte.PAGINA_DO_APRENDIZ)); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, Ponte.PAGINA_DO_APRENDIZ, "Endereço para baixar", JOptionPane.PLAIN_MESSAGE); }
        }
    }

    void instalarAprendiz() {
        botaoAprendiz.setEnabled(false);
        Runnable trabalho = ocupado("Instalando o Aprendiz…");
        new Thread(() -> {
            String fim;
            boolean ok;
            try {
                fim = InstalarAprendiz.instalar(passo -> SwingUtilities.invokeLater(() -> stStatus.setText(passo)));
                ok = true;
            } catch (Exception ex) {
                fim = "Não consegui instalar o Aprendiz: " + (ex.getMessage() != null ? ex.getMessage() : ex.toString())
                        + ". Você pode baixá-lo pela página de versões dele.";
                ok = false;
            }
            String mensagem = fim;
            boolean deuCerto = ok;
            trabalho.run();
            SwingUtilities.invokeLater(() -> {
                botaoAprendiz.setEnabled(true);
                status(mensagem);
                JOptionPane.showMessageDialog(this, mensagem, "Aprendiz",
                        deuCerto ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            });
        }, "instalar-aprendiz").start();
    }

    /** Botão e menu "Perguntar ao Aprendiz": abre o Aprendiz ou, se ele não estiver instalado, explica e oferece o download. */
    void perguntarAoAprendiz() {
        if (!Ponte.aprendizInstalado()) {
            oferecerAprendiz(false);
            return;
        }
        botaoAprendiz.setEnabled(false);
        new Thread(() -> {
            String problema = Ponte.abrirAprendiz();
            SwingUtilities.invokeLater(() -> {
                botaoAprendiz.setEnabled(true);
                if (problema != null) JOptionPane.showMessageDialog(this, problema, "Aprendiz", JOptionPane.WARNING_MESSAGE);
                else status("Abrindo o Aprendiz…");
            });
        }, "abrir-aprendiz").start();
    }

    /** Executa uma ação pedida pelo Aprendiz (ver {@link AcoesDaPonte}). Chamada pela thread da ponte. */
    Ponte.Resposta executarPonte(String acao, Map<String, Object> p, boolean confirmado) {
        return acoesDaPonte.executar(acao, p, confirmado);
    }

    /** A janela do editor dona de um diálogo; null se não houver. */
    static Janela de(java.awt.Window w) {
        while (w != null && !(w instanceof Janela)) w = w.getOwner();
        return (Janela) w;
    }

    /** O mesmo botão da barra, para o rodapé das janelas de fórmulas e da consulta: a dúvida aparece é ali. */
    JButton botaoDoAprendiz() {
        JButton b = new JButton("Perguntar ao Aprendiz");
        b.setToolTipText("Abre o Aprendiz ao lado. Pergunte, por exemplo: quais condições tem a consulta?");
        b.addActionListener(e -> perguntarAoAprendiz());
        return b;
    }

    void mostrarMensagens() {
        if (divisaoMensagens.getHeight() - divisaoMensagens.getDividerLocation() < 80)
            divisaoMensagens.setDividerLocation(divisaoMensagens.getHeight() - 160);
    }

    // ------------------------------------------------------------------ mensagens

    void log(String s) {
        mensagens.append(s + "\n");
        mensagens.setCaretPosition(mensagens.getDocument().getLength());
    }

    /** Mensagem que leva a algum lugar ao clicar (o elemento com problema, a linha do XML…). */
    void logComAcao(String s, Runnable acao) {
        int ini = mensagens.getDocument().getLength();
        log(s);
        acoesMensagem.put(ini, new Object[]{mensagens.getDocument().getLength(), acao});
    }

    Runnable acaoEm(Point p) {
        int pos = mensagens.viewToModel2D(p);
        Map.Entry<Integer, Object[]> e = acoesMensagem.floorEntry(pos);
        if (e != null && pos < (Integer) e.getValue()[0]) return (Runnable) e.getValue()[1];
        try {   // linhas com "lineNumber: N" (erro de XML) levam à linha do XML
            int l = mensagens.getLineOfOffset(pos);
            String linha = mensagens.getText(mensagens.getLineStartOffset(l), mensagens.getLineEndOffset(l) - mensagens.getLineStartOffset(l));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:lineNumber|linha)[: ]+(\\d+)").matcher(linha);
            if (m.find()) { int n = Integer.parseInt(m.group(1)); return () -> irParaLinhaXml(n); }
        } catch (Exception ignorado) { }
        return null;
    }

    void irParaLinhaXml(int linha) {
        abas.setSelectedIndex(1);
        try {
            int ini = xml.getLineStartOffset(Math.max(0, Math.min(linha - 1, xml.getLineCount() - 1)));
            xml.setCaretPosition(ini);
            xml.moveCaretPosition(xml.getLineEndOffset(xml.getLineOfOffset(ini)) - 1);
            xml.requestFocusInWindow();
        } catch (Exception ignorado) { }
    }

    /** Leva ao lugar do problema: o elemento na folha, a seção ou o item no painel Dados. */
    void irPara(Element alvo) {
        if (alvo == null || rel == null) return;
        Node n = alvo;
        while (n != null && n != rel.raiz()) n = n.getParentNode();
        if (n == null) { status("O item mudou desde a conferência. Confira de novo (F8)."); return; }
        if (designer.isPrevia()) alternarPrevia(false);
        abas.setSelectedIndex(0);
        if (alvo.getTagName().equals("band")) { designer.selecionarBanda(alvo); designer.mostrar(alvo); }
        else if (Relatorio.reportElement(alvo) != null) { designer.selecionar(alvo); designer.mostrar(alvo); }
        else { esquerda.setSelectedComponent(dados); dados.editarItem(alvo); }
    }

    final Action aFormulas = acao("Fórmulas…", "expressao", tecla(KeyEvent.VK_F7, 0), "Fórmulas, totais e filtro: o que fazer com o que veio do banco (F7)", () -> abrirFormulas(null));
    final Action aTabelas = acao("Tabelas e campos…", "tabela", tecla(KeyEvent.VK_F7, MENU), "Tabelas e campos: o que buscar no banco (Ctrl+F7)", () -> abrirTabelas(false));
    final Action aCondicoes = acao("Condições da consulta…", "buscar", tecla(KeyEvent.VK_F7, java.awt.event.InputEvent.SHIFT_DOWN_MASK), "Condições: quais linhas o banco envia (Shift+F7)", () -> abrirTabelas(true));
    final Action aMapa = acao("Mapa de dependências…", "estrutura", null, "Mapa de dependências: quem usa o quê no relatório", () -> abrirMapa(designer.selecionado()));

    /** A oficina de fórmulas. onde: um Formulas.Tipo começa uma nova; um Element abre a fórmula dele; null mostra a lista. */
    void abrirFormulas(Object onde) {
        if (rel == null || !aplicarXmlPendente()) return;
        DialogoFormulas d = new DialogoFormulas(this, rel, arquivo, () -> (Compilador.Versao) versao.getSelectedItem(), designer.selecionado(), dados::posicionar, this::irPara);
        d.irConsulta = this::abrirTabelas;
        if (onde instanceof Formulas.Tipo t) d.nova(t); else if (onde instanceof Element el) d.abrirEm(el);
        d.setVisible(true);
        if (d.mudou && designer.isPrevia()) alternarPrevia(true);
    }

    /** A consulta por partes; condicoes: abre na aba que diz quais linhas vêm. */
    void abrirTabelas(boolean condicoes) {
        if (rel == null || !aplicarXmlPendente()) return;
        DialogoTabelas d = new DialogoTabelas(this, rel, dados::inserirColuna, dados::editarConsulta);
        d.irFormulas = () -> abrirFormulas(null);
        if (condicoes) d.mostrarCondicoes();
        d.setVisible(true);
    }

    private static JMenuItem tituloDeMenu(String s) { JMenuItem i = new JMenuItem(s); i.setEnabled(false); i.setFont(i.getFont().deriveFont(Font.BOLD, 11f)); return i; }

    void abrirMapa(Element inicial) {
        if (rel == null || !aplicarXmlPendente()) return;
        new DialogoDependencias(this, rel, inicial, this::irPara).setVisible(true);
    }

    /** Abre (ou traz para a frente) a prévia real e gera de novo. */
    void previaReal() {
        if (rel == null || !aplicarXmlPendente()) return;
        if (dialogoPrevia == null || !dialogoPrevia.isDisplayable())
            dialogoPrevia = new DialogoPrevia(this, () -> rel, () -> arquivo, () -> (Compilador.Versao) versao.getSelectedItem());
        dialogoPrevia.setTitle("Prévia real — " + (arquivo == null ? "relatório novo" : arquivo.getFileName()));
        dialogoPrevia.setVisible(true);
        dialogoPrevia.toFront();
        dialogoPrevia.gerar();
    }

    /** Compara o relatório aberto com outra versão. */
    void comparar() {
        if (rel == null || !aplicarXmlPendente()) return;
        JFileChooser fc = new JFileChooser(arquivo == null ? null : arquivo.toAbsolutePath().getParent().toFile());
        fc.setDialogTitle("Comparar com qual versão?");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Relatórios (.jrxml, .jasper)", "jrxml", "jasper"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        java.nio.file.Path outro = fc.getSelectedFile().toPath();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        Runnable fim = ocupado("Lendo " + outro.getFileName() + " para comparar…");
        new SwingWorker<Relatorio, Void>() {
            @Override protected Relatorio doInBackground() throws Exception {
                java.nio.file.Path jrxml = outro;
                if (outro.toString().toLowerCase().endsWith(".jasper")) {
                    jrxml = java.nio.file.Files.createTempFile("jasperlivre-comparar-", ".jrxml");
                    java.nio.file.Files.deleteIfExists(jrxml);
                    if (Compilador.recuperar((Compilador.Versao) versao.getSelectedItem(), outro, jrxml, s -> { }) == null)
                        throw new java.io.IOException("Nenhuma versão do JasperReports conseguiu ler " + outro.getFileName());
                }
                return new Relatorio(Relatorio.lerArquivo(jrxml));
            }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                fim.run();
                try {
                    Relatorio antes = get();
                    new DialogoComparacao(Janela.this, antes, outro.getFileName().toString(), rel,
                        arquivo == null ? "relatório aberto" : arquivo.getFileName() + " (aberto)", Janela.this::irPara).setVisible(true);
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(Janela.this, "Não foi possível comparar: " + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage()));
                }
            }
        }.execute();
    }

    /** Confere as fórmulas de todo o relatório e lista os problemas nas mensagens, clicáveis. */
    void conferirRelatorio() {
        if (rel == null) return;
        if (!aplicarXmlPendente()) return;
        Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
        List<java.nio.file.Path> cp = Conferencia.classpath(v);
        Runnable fim = ocupado("Conferindo as fórmulas…");
        new SwingWorker<Conferencia.Resultado, Void>() {
            @Override protected Conferencia.Resultado doInBackground() { return Conferencia.conferir(rel, cp); }
            @Override protected void done() {
                fim.run();
                Conferencia.Resultado r;
                try { r = get(); } catch (Exception e) { log("Não foi possível conferir: " + e.getMessage()); return; }
                log("── Conferência das fórmulas" + (v != null ? " (JasperReports " + v.nome + ")" : "") + " ──");
                if (r.problemas.isEmpty()) log("✔ Nenhum problema encontrado nas " + r.tipos.size() + " expressões.");
                for (Conferencia.Problema p : r.problemas) {
                    String ic = p.nivel == Conferencia.Nivel.ERRO ? "✘" : p.nivel == Conferencia.Nivel.AVISO ? "⚠" : "•";
                    String texto = ic + " " + p.onde + "\n    " + p.mensagem.replace("\n", "\n    ");
                    if (p.alvo != null) logComAcao(texto + "   [clique para ir]", () -> irPara(p.alvo)); else log(texto);
                }
                if (!r.tiposConferidos) log("(Conferência simples: o compilador Java não está disponível neste computador.)");
                else if (!r.funcoesConferidas && v == null) log("(Sem uma versão do JasperReports, funções como TRIM e IF não são conferidas.)");
                status(r.erros() > 0 ? r.erros() + " erro(s) nas fórmulas. Clique nas mensagens para ir ao elemento."
                    : r.avisos() > 0 ? r.avisos() + " ponto(s) de atenção nas fórmulas." : "Fórmulas conferidas: nenhum erro.");
                if (!r.problemas.isEmpty()) mostrarMensagens();
            }
        }.execute();
    }

    void status(String s) {
        stStatus.setText(s);
        if (limparStatus != null) limparStatus.stop();
        limparStatus = new javax.swing.Timer(8000, e -> stStatus.setText(" "));
        limparStatus.setRepeats(false);
        limparStatus.start();
    }

    void erro(String titulo, Exception e) {
        String s = explicar(e);
        log(titulo + ": " + s);
        Registro.erro(titulo, e);
        JOptionPane.showMessageDialog(this, s, titulo, JOptionPane.ERROR_MESSAGE);
    }

    /** O erro em português: os do sistema de arquivos só trazem o caminho, e os do leitor de XML vêm em inglês. */
    static String explicar(Throwable e) {
        String m = e.getMessage() == null || e.getMessage().isBlank() ? "Erro inesperado (" + e.getClass().getSimpleName() + "). Veja Ajuda → Registro de erros." : e.getMessage();
        if (e instanceof java.nio.file.NoSuchFileException) return "O arquivo (ou a pasta dele) não existe mais:\n" + m;
        if (e instanceof java.nio.file.AccessDeniedException) return "Sem permissão para usar este arquivo. Ele pode ser só de leitura ou estar aberto em outro programa:\n" + m;
        if (e instanceof org.xml.sax.SAXParseException) {
            org.xml.sax.SAXParseException x = (org.xml.sax.SAXParseException) e;
            return (x.getLineNumber() <= 1 ? "O arquivo não é um relatório .jrxml (não é um XML)." : "O arquivo tem um erro de XML na linha " + x.getLineNumber() + ", coluna " + x.getColumnNumber() + ".") + "\n\nDetalhe: " + m;
        }
        if (e instanceof java.io.IOException && m.toLowerCase().matches("(?s).*(no space left|espaço insuficiente|not enough space).*")) return "O disco está cheio: libere espaço e tente de novo. O arquivo que já existia continua inteiro.\n\nDetalhe: " + m;
        return m;
    }

    /** Abre o erros.log (para anexar a um relato de problema) ou diz onde ele ficaria. */
    void abrirRegistro() {
        Path a = Registro.arquivo();
        if (!Files.isRegularFile(a)) {
            JOptionPane.showMessageDialog(this, "Nenhum erro registrado até agora.\n\nQuando houver, ficam em:\n" + a,
                "Registro de erros", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try { Desktop.getDesktop().open(a.toFile()); }
        catch (Exception e) {
            JOptionPane.showMessageDialog(this, "O registro de erros fica em:\n" + a, "Registro de erros", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    void sobre() {
        JOptionPane.showMessageDialog(this, "<html><h2 style='color:#2F6FB2'>JasperLivre " + App.VERSAO + "</h2>"
            + "Editor livre de relatórios JasperReports (.jrxml → .jasper).<br><br>"
            + "Licença MIT · Projeto Jano<br>"
            + "Java: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")<br>"
            + "Versões do JasperReports instaladas: " + Compilador.versoes().size() + "<br><br>"
            + "<font color='#8792A0'>JasperReports é distribuído sob a licença LGPL.</font></html>",
            "Sobre", JOptionPane.INFORMATION_MESSAGE, Icones.de("logo", 48));
    }

    @Override public void setVisible(boolean b) {
        if (b) montarRecentes();
        super.setVisible(b);
    }

    // ------------------------------------------------------------------ números de linha na aba XML

    private static final class NumerosDeLinha extends JComponent {
        private final JTextArea area;
        NumerosDeLinha(JTextArea area) {
            this.area = area;
            area.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void removeUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void changedUpdate(DocumentEvent e) { }
            });
        }
        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(area.getFont());
            return new Dimension(fm.stringWidth("00000") + 12, area.getPreferredSize().height);
        }
        @Override protected void paintComponent(Graphics g) {
            g.setColor(Tema.regua()); g.fillRect(0, 0, getWidth(), getHeight());
            g.setFont(area.getFont());
            g.setColor(Tema.numerosDeLinha());
            FontMetrics fm = g.getFontMetrics();
            int h = fm.getHeight(), ini = Math.max(0, g.getClipBounds().y / h), fim = (g.getClipBounds().y + g.getClipBounds().height) / h + 1;
            int total = area.getLineCount();
            for (int i = ini; i < Math.min(fim, total); i++) {
                String s = "" + (i + 1);
                g.drawString(s, getWidth() - fm.stringWidth(s) - 6, (i + 1) * h - fm.getDescent() + area.getInsets().top);
            }
        }
    }
}
