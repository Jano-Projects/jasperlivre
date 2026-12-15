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

    private static final Preferences PREFS = Preferences.userNodeForPackage(Janela.class);
    private static final int MENU = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    /** Janelas abertas (o principal e os sub-relatórios): o programa só encerra quando a última fecha. */
    private static int janelasAbertas;

    private Relatorio rel;
    private Path arquivo;

    /** Um relatório aberto numa aba: o modelo, o arquivo e a versão do JasperReports escolhida para ele. */
    private static final class Documento {
        Relatorio rel;
        Path arquivo;
        Compilador.Versao versao;
        boolean ouvindo;
    }
    private final List<Documento> documentos = new ArrayList<>();
    private Documento atual;
    /** Abas dos relatórios abertos (só a faixa das abas: o editor é um só, trocado ao mudar de aba). */
    private final JTabbedPane abasDocumentos = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    private boolean trocandoDocumento;

    private final Designer designer = new Designer();
    private final PainelPropriedades propriedades = new PainelPropriedades(designer, this::configurarPagina);
    private final PainelDados dados = new PainelDados(designer, this::status);
    private final PainelEstrutura estrutura = new PainelEstrutura(designer);
    private final JTabbedPane esquerda = new JTabbedPane();
    /** Linhas das mensagens que levam a algum lugar ao clicar: posição inicial e fim no texto → ação. */
    private final TreeMap<Integer, Object[]> acoesMensagem = new TreeMap<>();
    private final JTabbedPane abas = new JTabbedPane();
    private final JTextArea xml = new JTextArea();
    private final UndoManager desfazerXml = new UndoManager();
    private boolean xmlSujo, carregandoXml;
    private int abaAnterior;

    private final JTextArea mensagens = new JTextArea(5, 80);
    private final JSplitPane divisaoMensagens;
    private final JLabel stStatus = new JLabel(" "), stPosicao = new JLabel(" "), stZoom = new JLabel(), stVersao = new JLabel();
    private final JComboBox<Compilador.Versao> versao = new JComboBox<>();
    private final JComboBox<String> zoom = new JComboBox<>(new String[]{"Página inteira", "Largura", "50%", "75%", "100%", "125%", "150%", "200%"});
    private final JToggleButton botaoPrevia = new JToggleButton("Prévia", Icones.de("pagina"));
    private final JCheckBoxMenuItem compilarAoSalvar = new JCheckBoxMenuItem("Compilar ao salvar", PREFS.getBoolean("compilarAoSalvar", true));
    private final Map<String, JToggleButton> ferramentas = new LinkedHashMap<>();
    private final JButton botaoAprendiz = new JButton("Perguntar ao Aprendiz");
    /** A última compilação (do menu ou do Aprendiz): para o Aprendiz explicar um erro. */
    private record Compilacao(boolean ok, String versao, Path arquivo, List<String> mensagens) {}
    private volatile Compilacao ultimaCompilacao;
    private final JMenu menuRecentes = new JMenu("Abrir recente");
    private final JMenu menuSecoes = new JMenu("Seções");
    private final List<Action> acoesDeElemento = new ArrayList<>();
    private Action acaoDesfazer, acaoRefazer;
    private javax.swing.Timer limparStatus;
    private final JPanel barraBusca = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
    private final JTextField campoBusca = new JTextField(22), campoTroca = new JTextField(16);
    private final JCheckBox buscaMaiusculas = new JCheckBox("Maiúsc./minúsc.");

    public Janela() {
        super("JasperLivre");
        setIconImage(App.iconeJanela());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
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
    }

    // ------------------------------------------------------------------ construção da interface

    private Action acao(String nome, String icone, KeyStroke tecla, String dica, Runnable r) {
        Action a = new AbstractAction(nome, icone == null ? null : Icones.de(icone, 16)) {
            @Override public void actionPerformed(ActionEvent e) { r.run(); }
        };
        if (tecla != null) a.putValue(Action.ACCELERATOR_KEY, tecla);
        if (dica != null) a.putValue(Action.SHORT_DESCRIPTION, dica);
        if (icone != null) a.putValue(Action.LARGE_ICON_KEY, Icones.de(icone));
        return a;
    }

    private static KeyStroke tecla(int codigo, int mod) { return KeyStroke.getKeyStroke(codigo, mod); }

    private final Action aNovo = acao("Novo…", "novo", tecla(KeyEvent.VK_N, MENU), "Novo relatório a partir de um modelo (Ctrl+N)", this::novoComAssistente);
    private final Action aAbrir = acao("Abrir…", "abrir", tecla(KeyEvent.VK_O, MENU), "Abrir um .jrxml (Ctrl+O)", this::abrir);
    private final Action aSalvar = acao("Salvar", "salvar", tecla(KeyEvent.VK_S, MENU), "Salvar (Ctrl+S)", () -> salvar(false));
    private final Action aSalvarComo = acao("Salvar como…", null, tecla(KeyEvent.VK_S, MENU | InputEvent.SHIFT_DOWN_MASK), null, () -> salvar(true));
    private final Action aCompilar = acao("Compilar", "compilar", tecla(KeyEvent.VK_F9, 0), "Gerar o .jasper (F9)", this::compilar);
    private final Action aAjuda = acao("Guia de uso", "ajuda", tecla(KeyEvent.VK_F1, 0), "Ajuda (F1)", () -> Ajuda.mostrar(this, null));
    private final Action aCompilarTudo = acao("Compilar tudo (com sub-relatórios)", "compilartudo", tecla(KeyEvent.VK_F9, MENU),
        "Compilar este relatório e todos os sub-relatórios que ele usa (Ctrl+F9)", this::compilarTudo);
    private final Action aRecortar = acao("Recortar", "recortar", tecla(KeyEvent.VK_X, MENU), "Recortar (Ctrl+X)", () -> { if (copiar()) designer.excluirSelecionados(); });
    private final Action aCopiar = acao("Copiar", "copiar", tecla(KeyEvent.VK_C, MENU), "Copiar (Ctrl+C) — dá para colar em outro relatório", this::copiar);
    private final Action aColar = acao("Colar", "colar", tecla(KeyEvent.VK_V, MENU), "Colar (Ctrl+V)", this::colar);
    private final Action aConferir = acao("Conferir fórmulas", "expressao", tecla(KeyEvent.VK_F8, 0),
        "Conferir todas as expressões do relatório: erros de tipo, campos que não existem e armadilhas (F8)", this::conferirRelatorio);
    private final Action aPreviaReal = acao("Prévia real (PDF)…", "pagina", tecla(KeyEvent.VK_F6, 0),
        "Gerar o relatório com o JasperReports, com dados de exemplo ou de um CSV, sem banco (F6)", this::previaReal);
    private final Action aComparar = acao("Comparar com…", "buscar", null,
        "Comparar este relatório com outra versão (.jrxml ou .jasper) e ver o que mudou", this::comparar);
    private DialogoPrevia dialogoPrevia;
    private final Action aRecuperar = acao("Recuperar .jrxml de um .jasper…", "jasper", null,
        "Abre um relatório que só existe compilado (.jasper)", this::recuperarEscolhendo);

    private JToolBar criarBarra() {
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
        tb.add(botao(acao("", "zoom-", null, "Diminuir zoom (Ctrl+-)", () -> definirZoom(designer.zoom() / 1.25))));
        zoom.setEditable(true);
        zoom.setMaximumSize(new Dimension(125, 30));
        zoom.setToolTipText("Zoom (100% = tamanho real)");
        zoom.addActionListener(e -> {
            if ("Página inteira".equals(zoom.getSelectedItem())) { ajustarZoom(true); return; }
            if ("Largura".equals(zoom.getSelectedItem())) { ajustarZoom(false); return; }
            try { definirZoom(Double.parseDouble(((String) zoom.getSelectedItem()).replace("%", "").trim()) / 100); }
            catch (Exception ignored) { }
        });
        tb.add(zoom);
        tb.add(botao(acao("", "zoom+", null, "Aumentar zoom (Ctrl+=)", () -> definirZoom(designer.zoom() * 1.25))));
        tb.addSeparator();
        botaoPrevia.setToolTipText("Mostrar como a página será impressa (F5)");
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

    private static JButton botao(Action a) {
        JButton b = new JButton(a);
        b.setHideActionText(true);
        b.setFocusable(false);
        b.setToolTipText((String) a.getValue(Action.SHORT_DESCRIPTION));
        return b;
    }

    private JMenuBar criarMenus() {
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
        aj.add(item("Sobre o JasperLivre", "logo", null, this::sobre));
        mb.add(aj);
        return mb;
    }

    private JMenuItem item(String nome, String icone, KeyStroke tecla, Runnable r) {
        return new JMenuItem(acao(nome, icone, tecla, null, r));
    }

    private void montarMenuSecoes() {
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

    private JPanel criarStatus() {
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

    private final JProgressBar progresso = new JProgressBar();
    private int tarefas;

    /**
     * Mostra que uma tarefa demorada está em andamento (0.15): a barra da linha de status gira e o texto fica
     * até ela terminar. Devolve o que se chama no fim (uma vez só; pode ser chamado de qualquer thread).
     */
    private Runnable ocupado(String texto) {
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

    private void arrastarESoltar() {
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
    private void carregar(String conteudo, Path origem) throws Exception {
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
    private void ativar(Documento d) {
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
    }

    /** Cabeçalho da aba: nome do arquivo (• quando alterado) e o × para fechar. */
    private JComponent cabecalhoDaAba(Documento d) {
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

    private void atualizarAba(Documento d) {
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
    private void fecharDocumento(Documento d) {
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

    private Documento documentoDe(Path p) {
        for (Documento d : documentos) if (d.arquivo != null && d.arquivo.equals(p.toAbsolutePath())) return d;
        return null;
    }

    private void trocarDocumento(int delta) {
        if (documentos.size() < 2) return;
        int i = (documentos.indexOf(atual) + delta + documentos.size()) % documentos.size();
        ativar(documentos.get(i));
    }

    private void novo() {
        try { carregar(Relatorio.modeloNovo(), null); status("Novo relatório (A4, retrato)."); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** Assistente: lista, lista com grupos, etiquetas, ficha, em branco ou um modelo guardado. */
    private void novoComAssistente() {
        String xml = DialogoNovo.mostrar(this);
        if (xml == null) return;
        try { carregar(xml, null); rel.alterado(); status("Relatório novo criado. Salve (Ctrl+S) para escolher o nome do arquivo."); }
        catch (Exception e) { erro("Não foi possível criar o relatório", e); }
    }

    /** Guarda o relatório atual como modelo (aparece no assistente de relatório novo). */
    private void salvarComoModelo() {
        if (rel == null || !aplicarXmlPendente()) return;
        String n = JOptionPane.showInputDialog(this, "Nome do modelo (aparece em Arquivo → Novo…):", arquivo == null ? rel.nome() : arquivo.getFileName().toString().replaceAll("(?i)\\.jrxml$", ""));
        if (n == null || n.isBlank()) return;
        try {
            Path p = Modelos.guardar(n.trim(), rel.texto());
            status("Modelo guardado: " + p.getFileName() + " (em " + p.getParent() + ").");
        } catch (Exception e) { erro("Não foi possível guardar o modelo", e); }
    }

    private void abrir() {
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
            String conteudo = Files.readString(p, StandardCharsets.UTF_8);
            carregar(conteudo, p.toAbsolutePath());
            PREFS.put("pasta", p.toAbsolutePath().getParent().toString());
            lembrarRecente(p.toAbsolutePath());
            status("Aberto: " + p.getFileName());
        } catch (java.nio.charset.MalformedInputException e) {
            try { carregar(Files.readString(p, StandardCharsets.ISO_8859_1), p.toAbsolutePath()); status("Aberto (codificação ISO-8859-1): " + p.getFileName()); }
            catch (Exception ex) { erro("Não foi possível abrir o arquivo", ex); }
        } catch (Exception e) {
            erro("Não foi possível abrir o arquivo", e);
        }
    }

    private boolean salvar(boolean comoNovo) {
        if (!aplicarXmlPendente()) return false;
        if (arquivo == null || comoNovo) {
            JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
            fc.setFileFilter(new FileNameExtensionFilter("Relatórios JasperReports (*.jrxml)", "jrxml"));
            fc.setSelectedFile(new File(arquivo == null ? rel.nome() + ".jrxml" : arquivo.getFileName().toString()));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
            Path p = fc.getSelectedFile().toPath();
            if (!p.toString().toLowerCase().endsWith(".jrxml")) p = Paths.get(p + ".jrxml");
            if (Files.exists(p) && !p.equals(arquivo) && JOptionPane.showConfirmDialog(this, p.getFileName() + " já existe. Substituir?",
                "Salvar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return false;
            arquivo = p;
            atual.arquivo = p;
            rel.definirPasta(p.getParent());
            designer.setPastaBase(p.getParent());
            PREFS.put("pasta", p.getParent().toString());
        }
        try {
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            rel.marcarVersao(App.VERSAO, v == null ? null : v.nome);
            Files.writeString(arquivo, rel.texto(), StandardCharsets.UTF_8);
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

    private boolean confirmarDescarte() {
        if (rel == null || (!rel.isModificado() && !xmlSujo)) return true;
        int r = JOptionPane.showConfirmDialog(this, "Há alterações não salvas em " + nomeArquivo() + ". Deseja salvar?",
            "Alterações não salvas", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        return r == JOptionPane.NO_OPTION || (r == JOptionPane.YES_OPTION && salvar(false));
    }

    private void sair() {
        for (Documento d : new ArrayList<>(documentos)) {
            if (!d.rel.isModificado() && !(d == atual && xmlSujo)) continue;
            ativar(d);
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
    private void abrirSubrelatorio(org.w3c.dom.Element el) {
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

    private String nomeArquivo() { return arquivo == null ? "Novo relatório" : arquivo.getFileName().toString(); }

    private void atualizarTitulo() {
        setTitle((rel != null && rel.isModificado() ? "• " : "") + nomeArquivo() + " — JasperLivre");
    }

    private void atualizarAcoes() {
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

    private void lembrarRecente(Path p) {
        List<String> l = new ArrayList<>(Arrays.asList(PREFS.get("recentes", "").split("\n")));
        l.removeIf(s -> s.isBlank() || s.equals(p.toString()));
        l.add(0, p.toString());
        while (l.size() > 8) l.remove(l.size() - 1);
        PREFS.put("recentes", String.join("\n", l));
        montarRecentes();
    }

    private void montarRecentes() {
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

    private void trocarAba() {
        int nova = abas.getSelectedIndex();
        if (abaAnterior == 1 && nova == 0 && !aplicarXmlPendente()) { abas.setSelectedIndex(1); return; }
        if (nova == 1) mostrarXml();
        abaAnterior = nova;
        atualizarAcoes();
    }

    private void mostrarXml() {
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
    private boolean aplicarXmlPendente() {
        if (!xmlSujo) return true;
        try {
            rel.substituir(xml.getText());
            xmlSujo = false;
            return true;
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "O XML tem um erro e não pôde ser aplicado:\n\n" + e.getMessage(),
                "XML inválido", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void desfazer() {
        if (abas.getSelectedIndex() == 1 && desfazerXml.canUndo()) desfazerXml.undo();
        else if (rel.podeDesfazer()) { rel.desfazer(); if (abas.getSelectedIndex() == 1) mostrarXml(); }
        atualizarAcoes();
    }

    private void refazer() {
        if (abas.getSelectedIndex() == 1 && desfazerXml.canRedo()) desfazerXml.redo();
        else if (rel.podeRefazer()) { rel.refazer(); if (abas.getSelectedIndex() == 1) mostrarXml(); }
        atualizarAcoes();
    }

    // ------------------------------------------------------------------ exibição

    // ------------------------------------------------------------------ paleta, alinhar, área de transferência, tema

    /** Paleta vertical com as ferramentas de criação (à esquerda da folha). */
    private JComponent criarPaleta() {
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
    private JPopupMenu menuAlinhar() {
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
    private boolean copiar() {
        if (abas.getSelectedIndex() != 0) return false;
        String t = designer.copiar();
        if (t == null) return false;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(t), null);
        status(designer.selecionados().size() + " elemento(s) copiado(s).");
        return true;
    }

    private void colar() {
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

    private void trocarTema(String tema) {
        Tema.aplicar(tema, true);
        designer.repaint();
        propriedades.atualizar();
        dados.atualizar();
        estrutura.atualizar();
        status(tema.equals("escuro") ? "Tema escuro." : "Tema claro.");
    }

    // ------------------------------------------------------------------ recuperar .jrxml de .jasper

    private void recuperarEscolhendo() {
        JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
        fc.setDialogTitle("Relatório compilado (.jasper) a recuperar");
        fc.setFileFilter(new FileNameExtensionFilter("Relatórios compilados (*.jasper)", "jasper"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) recuperar(fc.getSelectedFile().toPath().toAbsolutePath());
    }

    /** Gera o .jrxml a partir do .jasper (ao lado dele) e abre. Descobre sozinho a versão que o compilou. */
    private void recuperar(Path jasper) {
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
    private void compilarTudo() {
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
                Relatorio r = new Relatorio(Files.readString(fila.get(i), StandardCharsets.UTF_8));
                for (org.w3c.dom.Element s : r.subrelatorios()) {
                    String arq = Relatorio.arquivoSubrelatorio(s);
                    if (arq == null) { naoEncontrados.add("(expressão sem nome fixo) em " + fila.get(i).getFileName()); continue; }
                    Path jrxml = fila.get(i).resolveSibling(arq.replaceAll("(?i)\\.(jasper|jrxml)$", "") + ".jrxml");
                    if (Files.exists(jrxml)) { if (!fila.contains(jrxml.toAbsolutePath())) fila.add(jrxml.toAbsolutePath()); }
                    else naoEncontrados.add(jrxml.getFileName().toString());
                }
            } catch (Exception e) { log("Não foi possível ler " + fila.get(i).getFileName() + ": " + e.getMessage()); }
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

    private JComponent criarBusca() {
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

    private void mostrarBusca() {
        if (abas.getSelectedIndex() != 1) abas.setSelectedIndex(1);
        barraBusca.setVisible(true);
        if (xml.getSelectedText() != null && !xml.getSelectedText().contains("\n")) campoBusca.setText(xml.getSelectedText());
        campoBusca.selectAll();
        campoBusca.requestFocusInWindow();
        barraBusca.revalidate();
    }

    private void buscar(boolean frente) {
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

    private void substituirTodos() {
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

    private void definirZoom(double z) {
        designer.setZoom(z);
        String s = Math.round(designer.zoom() * 100) + "%";
        stZoom.setText("Zoom " + s);
        if (!s.equals(zoom.getSelectedItem())) zoom.setSelectedItem(s);
    }

    /** Zoom para caber a página inteira (ou só a largura) na área visível. */
    private void ajustarZoom(boolean inteira) {
        if (rel == null) return;
        Container vp = designer.getParent();
        if (vp == null || vp.getWidth() == 0) return;
        double base = 96 / 72.0;
        double zl = (vp.getWidth() - Designer.CALHA - Designer.PAD * 2 - 8) / (rel.larguraPagina() * base);
        double za = (vp.getHeight() - Designer.PAD * 2 - 8) / (designer.alturaFolhaPt() * base);
        definirZoom(Math.max(0.25, inteira ? Math.min(zl, za) : zl));
    }

    private void alternarPrevia(boolean previa) {
        if (abas.getSelectedIndex() != 0) abas.setSelectedIndex(0);
        designer.setPrevia(previa);
        botaoPrevia.setSelected(previa);
        ferramentas.values().forEach(b -> b.setEnabled(!previa));
        status(previa ? "Prévia da página com dados fictícios. Pressione F5 para voltar ao designer." : "Designer.");
        if (previa) SwingUtilities.invokeLater(() -> ajustarZoom(true));
    }

    private void configurarPagina() {
        if (rel.soXml() != null) {
            JOptionPane.showMessageDialog(this, "Este relatório está no formato do JasperReports 7 e só pode ser editado pela aba XML: mude o papel e as margens por lá.",
                "Configurar página", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DialogoPagina.mostrar(this, rel);
    }

    // ------------------------------------------------------------------ compilação

    private void carregarVersoes() {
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

    private void selecionarVersaoDeclarada(String declarada) {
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

    private void compilar() {
        if (arquivo == null || rel.isModificado() || xmlSujo) {
            boolean antes = compilarAoSalvar.isSelected();
            compilarAoSalvar.setSelected(true);
            try { salvar(false); } finally { compilarAoSalvar.setSelected(antes); }
        } else compilarArquivo();
    }

    private void compilarArquivo() {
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
    private void oferecerAprendiz(boolean primeiraVez) {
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

    private void instalarAprendiz() {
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
    private void perguntarAoAprendiz() {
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

    /** Executa uma ação pedida pelo Aprendiz. Chamada pela thread da ponte, fora da thread da interface. */
    Ponte.Resposta executarPonte(String acao, Map<String, Object> p, boolean confirmado) {
        return switch (acao) {
            case "criar_relatorio" -> naTela(() -> ponteCriar(p));
            case "mudar_orientacao" -> naTela(() -> ponteOrientacao(p));
            case "compilar" -> ponteCompilar();
            case "descrever_relatorio" -> naTela(this::ponteDescrever);
            case "adicionar_campo" -> naTela(() -> rel == null ? ponteAdicionarCampo(p) : rel.emUmPasso(() -> ponteAdicionarCampo(p)));
            case "remover_campo" -> naTela(() -> rel == null ? ponteRemoverCampo(p) : rel.emUmPasso(() -> ponteRemoverCampo(p)));
            case "definir_consulta" -> naTela(() -> rel == null ? ponteDefinirConsulta(p) : rel.emUmPasso(() -> ponteDefinirConsulta(p)));
            case "explicar_compilacao" -> ponteExplicarCompilacao();
            default -> Ponte.Resposta.erro(400, "acao_desconhecida", "Ação não declarada.", null, null);
        };
    }

    /** Roda na thread da interface, com a janela na frente, e devolve o resultado para a ponte. */
    private Ponte.Resposta naTela(java.util.function.Supplier<Ponte.Resposta> s) {
        Ponte.Resposta[] r = new Ponte.Resposta[1];
        try {
            SwingUtilities.invokeAndWait(() -> { toFront(); r[0] = s.get(); });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Ponte.Resposta.erro(500, "falha_execucao", "O JasperLivre foi interrompido.", null, null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Erro no JasperLivre: " + e.getCause().getMessage(), null, null);
        }
        return r[0];
    }

    private static String textoDe(Map<String, Object> p, String chave) {
        Object v = p.get(chave);
        return v == null ? "" : v.toString().trim();
    }

    private Ponte.Resposta ponteCriar(Map<String, Object> p) {
        String titulo = textoDe(p, "titulo");
        List<String> nomes = Ponte.camposDaFrase(textoDe(p, "campos"));
        if (titulo.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o título.", "titulo", null);
        if (nomes.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Faltam os campos.", "campos", null);
        String modelo = switch (textoDe(p, "modelo")) {
            case "grupos" -> Modelos.GRUPO;
            case "etiquetas" -> Modelos.ETIQUETAS;
            case "ficha" -> Modelos.FICHA;
            case "branco" -> Modelos.BRANCO;
            default -> Modelos.LISTA;
        };
        Modelos.Opcoes o = new Modelos.Opcoes();
        o.modelo = modelo;
        o.titulo = titulo;
        o.nome = Ponte.nomeDoRelatorio(titulo);
        o.paisagem = "paisagem".equals(textoDe(p, "orientacao"));
        boolean comTotais = modelo.equals(Modelos.LISTA) || modelo.equals(Modelos.GRUPO);
        for (String n : nomes) {
            String classe = Modelos.tipoProvavel(n);
            o.campos.add(new Modelos.Campo(n, classe, Modelos.rotulo(n), comTotais && classe.endsWith("BigDecimal")));
        }
        if (modelo.equals(Modelos.GRUPO)) {
            String pedido = Ponte.camposDaFrase(textoDe(p, "agrupar")).stream().findFirst().orElse("");
            o.agrupar = nomes.stream().filter(n -> n.equalsIgnoreCase(pedido)).findFirst().orElse(null);
            if (o.agrupar == null) {
                return Ponte.Resposta.erro(409, "ambiguo", pedido.isEmpty() ? "Separar os grupos por qual campo?"
                    : "O campo \"" + pedido + "\" não está na lista. Separar os grupos por qual?", "agrupar", nomes);
            }
        }
        try {
            carregar(Modelos.gerar(o), null);
            rel.alterado();
        } catch (Exception e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui montar o relatório: " + e.getMessage(), null, null);
        }
        String nomeModelo = Arrays.stream(Modelos.TIPOS).filter(t -> t[0].equals(modelo)).map(t -> t[1].toLowerCase(Locale.ROOT)).findFirst().orElse(modelo);
        StringBuilder campos = new StringBuilder();
        for (Modelos.Campo c : o.campos) {
            String tipo = Arrays.stream(Modelos.TIPOS_CAMPO).filter(t -> t[1].equals(c.classe)).map(t -> t[0].toLowerCase(Locale.ROOT)).findFirst().orElse(c.classe);
            campos.append("\n- ").append(c.nome).append(" (").append(tipo).append(c.total ? ", com total" : "").append(")");
        }
        status("Relatório criado pelo Aprendiz: " + o.nome);
        return Ponte.Resposta.ok("Criei o relatório **" + titulo + "** (" + nomeModelo + ", " + (o.paisagem ? "paisagem" : "retrato")
            + (o.agrupar != null ? ", agrupado por " + o.agrupar : "") + ") numa aba nova do JasperLivre, com os campos:" + campos
            + "\nOs tipos foram deduzidos pelo nome; ajuste no painel Dados, se precisar. Para gerar o .jasper, peça: compila o relatório.",
            Map.of("nome", o.nome, "modelo", modelo, "campos", nomes));
    }

    /** Nome de campo citado pelo usuário → o campo do relatório (sem diferença de maiúsculas, acentos e espaços). */
    private Element campoCitado(String dito) {
        List<String> nomes = Ponte.camposDaFrase(dito);
        if (nomes.isEmpty()) return null;
        for (Element c : rel.campos()) if (c.getAttribute("name").equalsIgnoreCase(nomes.get(0))) return c;
        return null;
    }

    private List<String> nomesDosCampos() {
        List<String> r = new ArrayList<>();
        for (Element c : rel.campos()) r.add(c.getAttribute("name"));
        return r;
    }

    /** Cria o campo e uma coluna: o valor no Detalhe e o título no Cabeçalho da coluna, à direita das que já existem. */
    private Ponte.Resposta ponteAdicionarCampo(Map<String, Object> p) {
        if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto. Peça antes: cria um relatório novo.", null, null);
        if (rel.soXml() != null) return Ponte.Resposta.erro(400, "falha_execucao", "Relatório no formato do JasperReports 7 que só a aba XML edita: adicione o campo pelo painel Dados.", null, null);
        List<String> nomes = Ponte.camposDaFrase(textoDe(p, "nome"));
        if (nomes.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o nome do campo.", "nome", null);
        String nome = nomes.get(0);
        if (rel.existe("field", nome) || campoCitado(nome) != null)
            return Ponte.Resposta.erro(400, "parametro_invalido", "O relatório já tem o campo " + nome + ".", "nome", null);
        String tipo = textoDe(p, "tipo");
        String classe = Modelos.tipoProvavel(nome);
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[0].equalsIgnoreCase(tipo)) classe = t[1];
        rel.novoDado("field", nome, classe, null);
        String onde = "";
        Element detalhe = rel.bandaDaSecao("detail");
        if (detalhe != null) {
            int x = 0;
            for (Element e : Relatorio.elementos(detalhe)) {
                Element re = Relatorio.reportElement(e);
                x = Math.max(x, Integer.parseInt(re.getAttribute("x").isEmpty() ? "0" : re.getAttribute("x"))
                    + Integer.parseInt(re.getAttribute("width").isEmpty() ? "0" : re.getAttribute("width")));
            }
            int largura = 100, util = rel.larguraPagina() - rel.margem("left") - rel.margem("right");
            int altura = Math.max(16, Math.min(20, Relatorio.altura(detalhe)));
            boolean numero = classe.endsWith("BigDecimal") || classe.endsWith("Integer") || classe.endsWith("Long") || classe.endsWith("Double");
            String padrao = classe.endsWith("BigDecimal") || classe.endsWith("Double") ? "#,##0.00"
                : classe.endsWith("Timestamp") ? "dd/MM/yyyy HH:mm" : classe.endsWith("Date") ? "dd/MM/yyyy" : "";
            // a coluna nova copia o estilo da primeira coluna (fonte, bordas, altura): só muda texto, posição e formato
            Element valor = colunaModelo(detalhe, "textField");
            if (valor != null) valor = rel.duplicar(valor);
            else valor = rel.novoElemento(detalhe, "textField", x, 0, largura, altura, "$F{" + nome + "}");
            posicionarCopia(valor, x, largura, numero);
            rel.definirConteudo(valor, "$F{" + nome + "}");
            if (padrao.isEmpty()) valor.removeAttribute("pattern"); else valor.setAttribute("pattern", padrao);
            Element cabecalho = rel.bandaDaSecao("columnHeader");
            if (cabecalho != null) {
                Element titulo = colunaModelo(cabecalho, "staticText");
                if (titulo != null) titulo = rel.duplicar(titulo);
                else titulo = rel.novoElemento(cabecalho, "staticText", x, 0, largura, Math.max(16, Math.min(20, Relatorio.altura(cabecalho))), Modelos.rotulo(nome));
                posicionarCopia(titulo, x, largura, numero);
                rel.definirConteudo(titulo, Modelos.rotulo(nome));
            }
            boolean apertou = x + largura > util && encaixarColunas(util, x + largura);
            onde = " e uma coluna" + (cabecalho != null ? " (título no Cabeçalho da coluna, valor no Detalhe)" : " no Detalhe")
                + (apertou ? ". Para caber na página, estreitei as colunas na mesma proporção; se ficarem apertadas, peça: põe o relatório em paisagem" : "");
        }
        rel.alterado();
        designer.repaint();
        status("Campo " + nome + " adicionado pelo Aprendiz.");
        return Ponte.Resposta.ok("Adicionei o campo **" + nome + "** (" + tipoCurto(classe) + ")" + onde + ". Ctrl+Z desfaz.",
            Map.of("nome", nome, "classe", classe));
    }

    /** A coluna mais à esquerda daquele tipo na faixa: o modelo de estilo da coluna nova (null se não houver). */
    private static Element colunaModelo(Element banda, String tag) {
        Element melhor = null;
        int menor = Integer.MAX_VALUE;
        for (Element e : Relatorio.elementos(banda)) {
            if (!tag.equals(e.getTagName())) continue;
            String x = Relatorio.reportElement(e).getAttribute("x");
            int v = x.isEmpty() ? 0 : Integer.parseInt(x);
            if (v < menor) { menor = v; melhor = e; }
        }
        return melhor;
    }

    /** Põe a cópia na posição da coluna nova (o duplicar desloca 10 pt) e alinha números à direita. */
    private void posicionarCopia(Element el, int x, int largura, boolean numero) {
        Element re = Relatorio.reportElement(el);
        String y = re.getAttribute("y");
        re.setAttribute("x", String.valueOf(x));
        re.setAttribute("y", String.valueOf(Math.max(0, (y.isEmpty() ? 10 : Integer.parseInt(y)) - 10)));
        re.setAttribute("width", String.valueOf(largura));
        rel.textElement(el, true).setAttribute("textAlignment", numero ? "Right" : "Left");
    }

    /**
     * Estreita na mesma proporção as colunas das faixas de tabela (cabeçalho da coluna, detalhe, rodapé da coluna e
     * resumo) para caberem na largura útil. Título, cabeçalho e rodapé da página não mudam.
     */
    private boolean encaixarColunas(int util, int direita) {
        double f = (double) util / direita;
        boolean mudou = false;
        for (String secao : new String[]{"columnHeader", "detail", "columnFooter", "summary"}) {
            Element banda = rel.bandaDaSecao(secao);
            if (banda == null) continue;
            for (Element e : Relatorio.elementos(banda)) {
                Element re = Relatorio.reportElement(e);
                int x = re.getAttribute("x").isEmpty() ? 0 : Integer.parseInt(re.getAttribute("x"));
                int w = re.getAttribute("width").isEmpty() ? 0 : Integer.parseInt(re.getAttribute("width"));
                re.setAttribute("x", String.valueOf((int) Math.floor(x * f)));
                re.setAttribute("width", String.valueOf(Math.max(10, (int) Math.floor(w * f))));
                mudou = true;
            }
        }
        return mudou;
    }

    /** Tira o campo e as colunas que mostram só ele (o valor no Detalhe e o título na mesma posição do Cabeçalho). */
    private Ponte.Resposta ponteRemoverCampo(Map<String, Object> p) {
        if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        Element campo = campoCitado(textoDe(p, "nome"));
        if (campo == null) return Ponte.Resposta.erro(409, "ambiguo", "Não achei esse campo no relatório. Qual deles?", "nome", nomesDosCampos());
        String nome = campo.getAttribute("name");
        String expr = "$F{" + nome + "}";
        List<String> posicoes = new ArrayList<>();
        Element detalhe = rel.bandaDaSecao("detail");
        int colunas = 0;
        if (detalhe != null) {
            for (Element e : Relatorio.elementos(detalhe)) {
                if (!"textField".equals(e.getTagName()) || !expr.equals(Relatorio.expressao(e, "textFieldExpression").strip())) continue;
                Element re = Relatorio.reportElement(e);
                posicoes.add(re.getAttribute("x") + "/" + re.getAttribute("width"));
                rel.excluir(e);
                colunas++;
            }
            Element cabecalho = rel.bandaDaSecao("columnHeader");
            if (cabecalho != null) for (Element e : Relatorio.elementos(cabecalho)) {
                Element re = Relatorio.reportElement(e);
                if ("staticText".equals(e.getTagName()) && posicoes.contains(re.getAttribute("x") + "/" + re.getAttribute("width"))) rel.excluir(e);
            }
        }
        rel.removerDado(campo);
        rel.alterado();
        designer.repaint();
        status("Campo " + nome + " removido pelo Aprendiz.");
        return Ponte.Resposta.ok("Removi o campo **" + nome + "**" + (colunas > 0 ? " e a coluna dele" : "")
            + ". Se alguma fórmula, total ou grupo usava esse campo, a compilação vai apontar. Ctrl+Z desfaz.", Map.of("nome", nome));
    }

    /** Troca a consulta SQL e avisa quais colunas do SELECT ainda não têm campo no relatório. */
    private Ponte.Resposta ponteDefinirConsulta(Map<String, Object> p) {
        if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        String sql = textoDe(p, "sql");
        if (sql.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta a consulta.", "sql", null);
        if (!sql.matches("(?is)\\s*(select|with)\\b.*"))
            return Ponte.Resposta.erro(400, "parametro_invalido", "A consulta precisa começar com SELECT (ou WITH). Escreva depois de dois-pontos: usa esta consulta SQL: select ...", "sql", null);
        rel.definirConsulta(sql);
        designer.repaint();
        List<String> semCampo = new ArrayList<>();
        for (String coluna : Ponte.colunasDoSelect(sql)) if (campoCitado(coluna) == null) semCampo.add(coluna);
        status("Consulta SQL trocada pelo Aprendiz.");
        return Ponte.Resposta.ok("Troquei a consulta SQL do relatório **" + rel.nome() + "**. Ctrl+Z desfaz."
            + (semCampo.isEmpty() ? "" : "\nColunas da consulta que ainda não são campos do relatório: " + String.join(", ", semCampo)
                + ". Para mostrar uma delas, peça: adiciona o campo " + semCampo.get(0) + "."),
            Map.of("sem_campo", semCampo));
    }

    /** Ação de consulta: o que tem no relatório aberto (só lê, não muda nada). */
    private Ponte.Resposta ponteDescrever() {
        if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        StringBuilder t = new StringBuilder("Relatório **" + rel.nome() + "**");
        t.append(arquivo == null ? " (ainda não salvo)" : " (" + arquivo + ")").append(":\n");
        t.append("- Página: ").append(rel.paisagem() ? "paisagem" : "retrato")
         .append(", ").append(rel.larguraPagina()).append(" × ").append(rel.alturaPagina()).append(" pt\n");
        String sql = Objects.requireNonNullElse(rel.consulta(), "").strip().replaceAll("\\s+", " ");
        t.append("- Consulta SQL: ").append(sql.isEmpty() ? "nenhuma" : "`" + (sql.length() > 220 ? sql.substring(0, 220) + "…" : sql) + "`").append("\n");
        List<String> campos = new ArrayList<>();
        for (Element c : rel.campos()) campos.add(c.getAttribute("name") + " (" + tipoCurto(c.getAttribute("class")) + ")");
        t.append("- Campos (").append(campos.size()).append("): ").append(campos.isEmpty() ? "nenhum" : String.join(", ", campos)).append("\n");
        List<String> params = new ArrayList<>();
        for (Element pa : rel.parametros()) params.add(pa.getAttribute("name"));
        t.append("- Parâmetros: ").append(params.isEmpty() ? "nenhum" : String.join(", ", params)).append("\n");
        List<String> grupos = new ArrayList<>();
        for (Element g : rel.grupos()) grupos.add(g.getAttribute("name"));
        t.append("- Grupos: ").append(grupos.isEmpty() ? "nenhum" : String.join(", ", grupos)).append("\n");
        t.append("- Variáveis: ").append(rel.variaveis().size()).append("\n");
        Compilacao c = ultimaCompilacao;
        t.append("- Última compilação: ").append(c == null ? "nenhuma nesta sessão"
            : (c.ok() ? "concluída" : "**falhou** (peça: por que a compilação falhou?)") + " com JasperReports " + c.versao());
        return Ponte.Resposta.ok(t.toString(), Map.of("nome", rel.nome(), "campos", campos, "grupos", grupos));
    }

    private static String tipoCurto(String classe) {
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[1].equals(classe)) return t[0].toLowerCase(Locale.ROOT);
        return classe == null || classe.isEmpty() ? "texto" : classe.substring(classe.lastIndexOf('.') + 1);
    }

    /** Ação de consulta: as mensagens da última compilação e a causa mais provável dos erros comuns. */
    private Ponte.Resposta ponteExplicarCompilacao() {
        Compilacao c = ultimaCompilacao;
        if (c == null) return Ponte.Resposta.ok("Nenhum relatório foi compilado nesta sessão. Peça: compila o relatório.", Map.of());
        if (c.ok()) return Ponte.Resposta.ok("A última compilação (" + c.arquivo().getFileName() + ", JasperReports " + c.versao()
            + ") terminou **sem erro**.", Map.of("ok", true));
        List<String> uteis = c.mensagens().stream().filter(l -> !l.isBlank() && !l.startsWith("Picked up ")).toList();
        String todas = String.join("\n", uteis);
        List<String> causas = Ponte.causasProvaveis(todas);
        StringBuilder t = new StringBuilder("A compilação de **" + c.arquivo().getFileName() + "** com JasperReports " + c.versao() + " falhou.\n");
        if (!causas.isEmpty()) {
            t.append("\nCausa mais provável:\n");
            for (String causa : causas) t.append("- ").append(causa).append("\n");
        }
        t.append("\nÚltimas mensagens do compilador:\n```\n")
         .append(String.join("\n", uteis.subList(Math.max(0, uteis.size() - 8), uteis.size()))).append("\n```");
        return Ponte.Resposta.ok(t.toString(), Map.of("ok", false, "causas", causas));
    }

    private Ponte.Resposta ponteOrientacao(Map<String, Object> p) {
        if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        if (rel.soXml() != null) return Ponte.Resposta.erro(400, "falha_execucao", "Relatório no formato do JasperReports 7 que só a aba XML edita: mude a página por lá.", null, null);
        String pedido = textoDe(p, "orientacao");
        if (!pedido.equals("paisagem") && !pedido.equals("retrato"))
            return Ponte.Resposta.erro(400, "parametro_invalido", "Use retrato ou paisagem.", "orientacao", List.of("retrato", "paisagem"));
        boolean paisagem = pedido.equals("paisagem");
        if (rel.paisagem() == paisagem) return Ponte.Resposta.ok("A página já está em " + pedido + ".", Map.of("orientacao", pedido));
        int w = rel.larguraPagina(), h = rel.alturaPagina();
        int largura = paisagem ? Math.max(w, h) : Math.min(w, h), altura = paisagem ? Math.min(w, h) : Math.max(w, h);
        rel.definirPagina(largura, altura, paisagem, rel.margem("left"), rel.margem("right"), rel.margem("top"), rel.margem("bottom"));
        designer.repaint();
        status("Página em " + pedido + ".");
        return Ponte.Resposta.ok("Pronto: a página de **" + rel.nome() + "** agora está em " + pedido + " ("
            + largura + " × " + altura + " pt). Confira se as colunas cabem na largura nova.", Map.of("orientacao", pedido));
    }

    /** Salva (numa pasta padrão, se for um relatório novo) e compila, esperando o resultado para responder. */
    private Ponte.Resposta ponteCompilar() {
        Object[] alvo = new Object[3]; // arquivo, destino, versão
        Ponte.Resposta preparo = naTela(() -> {
            if (rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            if (v == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhuma versão do JasperReports instalada (menu Compilar).", null, null);
            if (arquivo == null) {
                Path pasta = Paths.get(System.getProperty("user.home"), "JasperLivre");
                try { Files.createDirectories(pasta); } catch (IOException e) {
                    return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui criar " + pasta + ": " + e.getMessage(), null, null);
                }
                Path p = pasta.resolve(rel.nome() + ".jrxml");
                for (int n = 2; Files.exists(p); n++) p = pasta.resolve(rel.nome() + "-" + n + ".jrxml");
                arquivo = p;
                atual.arquivo = p;
                rel.definirPasta(p.getParent());
                designer.setPastaBase(p.getParent());
            }
            boolean antes = compilarAoSalvar.isSelected();
            compilarAoSalvar.setSelected(false); // a ponte compila e espera o resultado
            try { if (!salvar(false)) return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui salvar o relatório.", null, null); }
            finally { compilarAoSalvar.setSelected(antes); }
            alvo[0] = arquivo;
            alvo[1] = Paths.get(arquivo.toString().replaceAll("(?i)\\.jrxml$", "") + ".jasper");
            alvo[2] = v;
            log("Compilando " + arquivo.getFileName() + " com JasperReports " + v.nome + " (pedido pelo Aprendiz)…");
            status("Compilando…");
            return null;
        });
        if (preparo != null) return preparo;
        Path jrxml = (Path) alvo[0], jasper = (Path) alvo[1];
        Compilador.Versao v = (Compilador.Versao) alvo[2];
        List<String> saida = Collections.synchronizedList(new ArrayList<>());
        int rc;
        Runnable fim = ocupado("Compilando " + jrxml.getFileName() + " (pedido pelo Aprendiz)…");
        try {
            rc = Compilador.compilar(v, jrxml, jasper, linha -> { saida.add(linha); SwingUtilities.invokeLater(() -> log(linha)); });
        } catch (IOException e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Erro ao executar o compilador: " + e.getMessage(), null, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Ponte.Resposta.erro(500, "falha_execucao", "A compilação foi interrompida.", null, null);
        } finally {
            fim.run();
        }
        ultimaCompilacao = new Compilacao(rc == 0, v.nome, jrxml, List.copyOf(saida));
        if (rc == 0) {
            SwingUtilities.invokeLater(() -> { log("✔ Concluído: " + jasper); status("Compilado: " + jasper.getFileName()); });
            return Ponte.Resposta.ok("Compilado com JasperReports " + v.nome + ":\n- relatório: " + jrxml + "\n- compilado: " + jasper,
                Map.of("jrxml", jrxml.toString(), "jasper", jasper.toString(), "versao", v.nome));
        }
        SwingUtilities.invokeLater(() -> { log("✘ A compilação falhou. Veja as mensagens acima."); status("A compilação falhou."); mostrarMensagens(); });
        // só o que o compilador disse (sem avisos da própria JVM, como "Picked up JAVA_TOOL_OPTIONS")
        List<String> uteis = saida.stream().filter(l -> !l.isBlank() && !l.startsWith("Picked up ")).toList();
        List<String> ultimas = uteis.subList(Math.max(0, uteis.size() - 4), uteis.size());
        return Ponte.Resposta.erro(500, "falha_execucao", "A compilação falhou (o relatório foi salvo em " + jrxml + "). Últimas mensagens:\n"
            + String.join("\n", ultimas), null, null);
    }

    private void mostrarMensagens() {
        if (divisaoMensagens.getHeight() - divisaoMensagens.getDividerLocation() < 80)
            divisaoMensagens.setDividerLocation(divisaoMensagens.getHeight() - 160);
    }

    // ------------------------------------------------------------------ mensagens

    private void log(String s) {
        mensagens.append(s + "\n");
        mensagens.setCaretPosition(mensagens.getDocument().getLength());
    }

    /** Mensagem que leva a algum lugar ao clicar (o elemento com problema, a linha do XML…). */
    private void logComAcao(String s, Runnable acao) {
        int ini = mensagens.getDocument().getLength();
        log(s);
        acoesMensagem.put(ini, new Object[]{mensagens.getDocument().getLength(), acao});
    }

    private Runnable acaoEm(Point p) {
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

    private void irParaLinhaXml(int linha) {
        abas.setSelectedIndex(1);
        try {
            int ini = xml.getLineStartOffset(Math.max(0, Math.min(linha - 1, xml.getLineCount() - 1)));
            xml.setCaretPosition(ini);
            xml.moveCaretPosition(xml.getLineEndOffset(xml.getLineOfOffset(ini)) - 1);
            xml.requestFocusInWindow();
        } catch (Exception ignorado) { }
    }

    /** Leva ao lugar do problema: o elemento na folha, a seção ou o item no painel Dados. */
    private void irPara(Element alvo) {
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

    /** Abre (ou traz para a frente) a prévia real e gera de novo. */
    private void previaReal() {
        if (rel == null || !aplicarXmlPendente()) return;
        if (dialogoPrevia == null || !dialogoPrevia.isDisplayable())
            dialogoPrevia = new DialogoPrevia(this, () -> rel, () -> arquivo, () -> (Compilador.Versao) versao.getSelectedItem());
        dialogoPrevia.setTitle("Prévia real — " + (arquivo == null ? "relatório novo" : arquivo.getFileName()));
        dialogoPrevia.setVisible(true);
        dialogoPrevia.toFront();
        dialogoPrevia.gerar();
    }

    /** Compara o relatório aberto com outra versão. */
    private void comparar() {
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
                return new Relatorio(java.nio.file.Files.readString(jrxml));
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
    private void conferirRelatorio() {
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

    private void status(String s) {
        stStatus.setText(s);
        if (limparStatus != null) limparStatus.stop();
        limparStatus = new javax.swing.Timer(8000, e -> stStatus.setText(" "));
        limparStatus.setRepeats(false);
        limparStatus.start();
    }

    private void erro(String titulo, Exception e) {
        log(titulo + ": " + e.getMessage());
        JOptionPane.showMessageDialog(this, e.getMessage(), titulo, JOptionPane.ERROR_MESSAGE);
    }

    private void sobre() {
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
