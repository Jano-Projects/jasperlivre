package jano.jasperlivre;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.io.File;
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

/** Janela principal do JasperLivre. */
public class Janela extends JFrame {

    private static final Preferences PREFS = Preferences.userNodeForPackage(Janela.class);
    private static final int MENU = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    /** Janelas abertas (o principal e os sub-relatórios): o programa só encerra quando a última fecha. */
    private static int janelasAbertas;

    private Relatorio rel;
    private Path arquivo;

    private final Designer designer = new Designer();
    private final PainelPropriedades propriedades = new PainelPropriedades(designer, this::configurarPagina);
    private final PainelDados dados = new PainelDados(designer, this::status);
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
    private final JMenu menuRecentes = new JMenu("Abrir recente");
    private final JMenu menuSecoes = new JMenu("Seções");
    private final List<Action> acoesDeElemento = new ArrayList<>();
    private Action acaoDesfazer, acaoRefazer;
    private javax.swing.Timer limparStatus;

    public Janela() {
        super("JasperLivre");
        setIconImage(App.iconeJanela());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { sair(); } });

        // ---- designer com réguas
        JScrollPane spDesigner = new JScrollPane(designer);
        spDesigner.setColumnHeaderView(new Designer.Regua(designer, true));
        spDesigner.setRowHeaderView(new Designer.Regua(designer, false));
        JLabel canto = new JLabel("cm", SwingConstants.CENTER);
        canto.setFont(canto.getFont().deriveFont(9f));
        canto.setOpaque(true);
        canto.setBackground(new Color(0xF5F6F8));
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

        abas.addTab("Designer", Icones.de("design", 16), spDesigner, "Edição visual, no formato da página impressa");
        abas.addTab("XML", Icones.de("texto", 16), spXml, "O mesmo relatório em texto (.jrxml)");
        abas.addChangeListener(e -> trocarAba());

        // ---- mensagens
        mensagens.setEditable(false);
        mensagens.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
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
        abas.setMinimumSize(new Dimension(300, 100));
        JSplitPane direita = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, abas, propriedades);
        direita.setResizeWeight(1);
        direita.setOneTouchExpandable(true);
        direita.setBorder(null);
        JSplitPane centro = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, dados, direita);
        centro.setBorder(null);
        divisaoMensagens = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centro, painelMsg);
        divisaoMensagens.setResizeWeight(1);
        divisaoMensagens.setBorder(null);

        add(criarBarra(), BorderLayout.NORTH);
        add(divisaoMensagens);
        add(criarStatus(), BorderLayout.SOUTH);
        setJMenuBar(criarMenus());

        // ---- ligações do designer
        designer.aoMudarSelecao = d -> { propriedades.atualizar(); atualizarAcoes(); };
        designer.aoMoverMouse = s -> stPosicao.setText(s);
        designer.aoTrocarFerramenta = () -> ferramentas.forEach((k, b) -> b.setSelected(k.equals(designer.ferramenta())));
        designer.expressaoPadrao = dados::expressaoSelecionada;
        designer.aoAbrirSubrelatorio = this::abrirSubrelatorio;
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
            centro.setDividerLocation(240);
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

    private final Action aNovo = acao("Novo", "novo", tecla(KeyEvent.VK_N, MENU), "Novo relatório (Ctrl+N)", this::novoComConfirmacao);
    private final Action aAbrir = acao("Abrir…", "abrir", tecla(KeyEvent.VK_O, MENU), "Abrir um .jrxml (Ctrl+O)", this::abrir);
    private final Action aSalvar = acao("Salvar", "salvar", tecla(KeyEvent.VK_S, MENU), "Salvar (Ctrl+S)", () -> salvar(false));
    private final Action aSalvarComo = acao("Salvar como…", null, tecla(KeyEvent.VK_S, MENU | InputEvent.SHIFT_DOWN_MASK), null, () -> salvar(true));
    private final Action aCompilar = acao("Compilar", "compilar", tecla(KeyEvent.VK_F9, 0), "Gerar o .jasper (F9)", this::compilar);
    private final Action aAjuda = acao("Guia de uso", "ajuda", tecla(KeyEvent.VK_F1, 0), "Ajuda (F1)", () -> Ajuda.mostrar(this, null));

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
        ButtonGroup g = new ButtonGroup();
        for (String[] f : new String[][]{{"selecao", "Selecionar", "Selecionar e mover elementos (Esc)"},
                                          {"texto", "Texto", "Texto fixo: clique na folha para criar"},
                                          {"campo", "Campo", "Campo/expressão: clique na folha para criar"},
                                          {"linha", "Linha", "Linha: clique na folha para criar"},
                                          {"retangulo", "Retângulo", "Retângulo: clique na folha para criar"}}) {
            JToggleButton b = new JToggleButton(f[1], Icones.de(f[0]), f[0].equals("selecao"));
            b.setToolTipText(f[2]);
            b.setFocusable(false);
            b.addActionListener(e -> { if (abas.getSelectedIndex() != 0) abas.setSelectedIndex(0); designer.setFerramenta(f[0]); });
            g.add(b); tb.add(b); ferramentas.put(f[0], b);
        }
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
        tb.add(Box.createHorizontalGlue());
        JLabel lv = new JLabel("JasperReports ");
        lv.setToolTipText("Versão da biblioteca usada para compilar. Deve ser a mesma do sistema que imprime.");
        tb.add(lv);
        versao.setMaximumSize(new Dimension(170, 30));
        versao.setToolTipText(lv.getToolTipText());
        versao.addActionListener(e -> {
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            if (v != null) { PREFS.put("versao", v.nome); stVersao.setText("JasperReports " + v.nome); }
        });
        tb.add(versao);
        tb.add(Box.createHorizontalStrut(6));
        JButton comp = new JButton(aCompilar);
        comp.setFocusable(false);
        tb.add(comp);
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
        arq.add(aNovo); arq.add(aAbrir); arq.add(menuRecentes);
        arq.addSeparator();
        arq.add(aSalvar); arq.add(aSalvarComo);
        arq.addSeparator();
        arq.add(item("Sair", null, null, this::sair));
        mb.add(arq);

        JMenu ed = new JMenu("Editar");
        ed.setMnemonic('E');
        ed.add(acaoDesfazer); ed.add(acaoRefazer);
        ed.addSeparator();
        Action dup = acao("Duplicar", null, tecla(KeyEvent.VK_D, MENU), null, () -> {
            if (designer.selecionado() != null) designer.selecionar(rel.duplicar(designer.selecionado()));
        });
        Action exc = acao("Excluir", null, tecla(KeyEvent.VK_DELETE, 0), null, () -> {
            if (designer.selecionado() != null && abas.getSelectedIndex() == 0) { rel.excluir(designer.selecionado()); designer.selecionar(null); }
        });
        Action editar = acao("Editar texto/expressão…", null, tecla(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK), null, () -> {
            if (designer.selecionado() != null && Relatorio.ehTexto(designer.selecionado())) designer.editarConteudo(designer.selecionado());
        });
        acoesDeElemento.addAll(List.of(dup, exc, editar));
        ed.add(editar); ed.add(dup); ed.add(exc);
        mb.add(ed);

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
        mb.add(ex);

        JMenu r = new JMenu("Relatório");
        r.setMnemonic('R');
        r.add(item("Configurar página…", "pagina", null, this::configurarPagina));
        r.add(menuSecoes);
        menuSecoes.addMenuListener(new javax.swing.event.MenuListener() {
            public void menuSelected(javax.swing.event.MenuEvent e) { montarMenuSecoes(); }
            public void menuDeselected(javax.swing.event.MenuEvent e) { }
            public void menuCanceled(javax.swing.event.MenuEvent e) { }
        });
        mb.add(r);

        JMenu c = new JMenu("Compilar");
        c.setMnemonic('C');
        c.add(aCompilar);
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
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xD5DAE0)), new EmptyBorder(3, 8, 3, 8)));
        JPanel dir = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 0));
        for (JLabel l : new JLabel[]{stPosicao, stZoom, stVersao}) { l.setForeground(new Color(0x5F6B78)); dir.add(l); }
        p.add(stStatus, BorderLayout.CENTER);
        p.add(dir, BorderLayout.EAST);
        return p;
    }

    private void arrastarESoltar() {
        setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }
            @Override @SuppressWarnings("unchecked") public boolean importData(TransferSupport s) {
                try {
                    List<File> f = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (!f.isEmpty() && confirmarDescarte()) abrir(f.get(0).toPath());
                    return true;
                } catch (Exception e) { return false; }
            }
        });
    }

    // ------------------------------------------------------------------ relatório atual

    private void carregar(String conteudo, Path origem) throws Exception {
        Relatorio novo = new Relatorio(conteudo);
        rel = novo;
        arquivo = origem;
        rel.aoAlterar(() -> {
            designer.atualizar();
            propriedades.atualizar();
            dados.atualizar();
            atualizarTitulo();
            atualizarAcoes();
        });
        designer.setRelatorio(rel);
        propriedades.atualizar();
        dados.atualizar();
        if (abas.getSelectedIndex() == 1) mostrarXml();
        selecionarVersaoDeclarada(Relatorio.versaoDeclarada(conteudo));
        atualizarTitulo();
        atualizarAcoes();
        if (rel.formato7()) status("Relatório no formato do JasperReports 7: edite pela aba XML.");
    }

    private void novo() {
        try { carregar(Relatorio.modeloNovo(), null); status("Novo relatório (A4, retrato)."); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private void novoComConfirmacao() { if (confirmarDescarte()) novo(); }

    private void abrir() {
        if (!confirmarDescarte()) return;
        JFileChooser fc = new JFileChooser(PREFS.get("pasta", System.getProperty("user.home")));
        fc.setFileFilter(new FileNameExtensionFilter("Relatórios JasperReports (*.jrxml)", "jrxml"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) abrir(fc.getSelectedFile().toPath());
    }

    public void abrir(Path p) {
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
            PREFS.put("pasta", p.getParent().toString());
        }
        try {
            Compilador.Versao v = (Compilador.Versao) versao.getSelectedItem();
            rel.marcarVersao(App.VERSAO, v == null ? null : v.nome);
            Files.writeString(arquivo, rel.xml(), StandardCharsets.UTF_8);
            rel.marcarSalvo();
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
        if (!confirmarDescarte()) return;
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
        for (Frame f : Frame.getFrames())
            if (f instanceof Janela && f.isDisplayable() && achado.equals(((Janela) f).arquivo)) { f.toFront(); return; }
        Janela j = new Janela();
        j.setExtendedState(NORMAL);
        j.setLocation(getX() + 40, getY() + 40);
        j.setVisible(true);
        j.abrir(achado);
        status("Sub-relatório aberto numa janela nova: " + achado.getFileName());
    }

    private String nomeArquivo() { return arquivo == null ? "Novo relatório" : arquivo.getFileName().toString(); }

    private void atualizarTitulo() {
        setTitle((rel != null && rel.isModificado() ? "• " : "") + nomeArquivo() + " — JasperLivre");
    }

    private void atualizarAcoes() {
        boolean naXml = abas.getSelectedIndex() == 1;
        acaoDesfazer.setEnabled(naXml ? desfazerXml.canUndo() || rel.podeDesfazer() : rel != null && rel.podeDesfazer());
        acaoRefazer.setEnabled(naXml ? desfazerXml.canRedo() : rel != null && rel.podeRefazer());
        boolean temSel = designer.selecionado() != null && !naXml;
        for (Action a : acoesDeElemento) a.setEnabled(temSel);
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
            i.addActionListener(e -> { if (confirmarDescarte()) abrir(Paths.get(s)); });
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
        xml.setText(rel.xml());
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
        if (rel.formato7()) return;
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
        status("Compilando…");
        aCompilar.setEnabled(false);
        new SwingWorker<Integer, String>() {
            @Override protected Integer doInBackground() throws Exception {
                return Compilador.compilar(v, arquivo, destino, this::publish);
            }
            @Override protected void process(List<String> linhas) { linhas.forEach(Janela.this::log); }
            @Override protected void done() {
                aCompilar.setEnabled(true);
                try {
                    int rc = get();
                    if (rc == 0) { log("✔ Concluído: " + destino); status("Compilado: " + destino.getFileName()); }
                    else { log("✘ A compilação falhou. Veja as mensagens acima."); status("A compilação falhou."); mostrarMensagens(); Toolkit.getDefaultToolkit().beep(); }
                } catch (Exception e) {
                    log("✘ Erro ao executar o compilador: " + e.getMessage());
                    mostrarMensagens();
                }
            }
        }.execute();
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
            g.setColor(new Color(0xF5F6F8)); g.fillRect(0, 0, getWidth(), getHeight());
            g.setFont(area.getFont());
            g.setColor(new Color(0x9AA5B1));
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
