package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import org.w3c.dom.Element;

/**
 * Janela da prévia real: gera o relatório com o JasperReports (dados de exemplo ou CSV, sem banco),
 * mostra as páginas e permite salvar ou abrir o PDF.
 */
public class DialogoPrevia extends JDialog {

    private static final Preferences PREFS = Preferences.userNodeForPackage(DialogoPrevia.class);

    private final Supplier<Relatorio> relatorio;
    private final Supplier<Path> arquivo;
    private final Supplier<Compilador.Versao> versao;

    private final JRadioButton usarExemplo = new JRadioButton("Dados de exemplo");
    private final JRadioButton usarCsv = new JRadioButton("Arquivo CSV:");
    private final JSpinner linhas = new JSpinner(new SpinnerNumberModel(3, 1, 500, 1));
    private final JTextField caminhoCsv = new JTextField(30);
    private final JButton gerar = new JButton("Gerar", Icones.de("compilar", 16));
    private final JButton parar = new JButton("Parar");
    private final JButton salvarPdf = new JButton("Salvar PDF…", Icones.de("salvar", 16));
    private final JButton abrirPdf = new JButton("Abrir PDF");
    private final JButton anterior = new JButton("◀"), proxima = new JButton("▶");
    private final JLabel pagina = new JLabel(" ");
    private final JComboBox<String> zoom = new JComboBox<>(new String[]{"Largura da janela", "Página inteira", "50%", "75%", "100%", "150%", "200%"});
    private final JLabel status = new JLabel(" ");
    private final JProgressBar gerando = new JProgressBar();
    private final JTextArea log = new JTextArea(5, 60);
    private final Folha folha = new Folha();
    private final Map<String, String> parametros = new LinkedHashMap<>();

    private Previa.Resultado resultado;
    private int atual;
    private boolean pdfAberto;   // o leitor de PDF está com o arquivo: só é apagado ao sair do programa
    private BufferedImage imagem;
    private SwingWorker<Previa.Resultado, String> tarefa;

    public DialogoPrevia(Window dono, Supplier<Relatorio> relatorio, Supplier<Path> arquivo, Supplier<Compilador.Versao> versao) {
        super(dono, "Prévia real", ModalityType.MODELESS);
        this.relatorio = relatorio; this.arquivo = arquivo; this.versao = versao;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        ButtonGroup g = new ButtonGroup(); g.add(usarExemplo); g.add(usarCsv);
        usarExemplo.setToolTipText("Valores inventados a partir do nome e do tipo de cada campo (CNPJ, datas, valores…)");
        usarCsv.setToolTipText("Uma linha por registro, com os nomes dos campos na primeira linha. Separador ; ou , (exporte o SELECT no SQL Developer, DBeaver ou Excel)");
        JButton escolher = new JButton("Escolher…");
        escolher.addActionListener(e -> escolherCsv());
        JButton modelo = new JButton("CSV modelo…");
        modelo.setToolTipText("Gera um CSV com uma coluna por campo do relatório, para preencher numa planilha");
        modelo.addActionListener(e -> salvarModelo());
        JButton params = new JButton("Parâmetros…");
        params.setToolTipText("Valores dos parâmetros do relatório (ex.: pasta dos sub-relatórios, número da nota)");
        params.addActionListener(e -> editarParametros());
        gerar.setToolTipText("Gerar a prévia com o JasperReports (F5)");
        gerar.addActionListener(e -> gerar());
        parar.setEnabled(false);
        parar.addActionListener(e -> Previa.cancelar());
        caminhoCsv.addActionListener(e -> { usarCsv.setSelected(true); gerar(); });

        JPanel dados = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        dados.add(new JLabel("Dados:"));
        dados.add(usarExemplo); dados.add(linhas); dados.add(new JLabel("linha(s)"));
        dados.add(Box.createHorizontalStrut(10));
        dados.add(usarCsv); dados.add(caminhoCsv); dados.add(escolher); dados.add(modelo);

        anterior.addActionListener(e -> mostrar(atual - 1));
        proxima.addActionListener(e -> mostrar(atual + 1));
        zoom.addActionListener(e -> folha.atualizar());
        salvarPdf.addActionListener(e -> salvarPdf());
        abrirPdf.addActionListener(e -> abrirPdf());
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        gerar.setFont(gerar.getFont().deriveFont(Font.BOLD));
        nav.add(gerar); nav.add(parar); nav.add(params);
        nav.add(Box.createHorizontalStrut(16));
        nav.add(anterior); nav.add(pagina); nav.add(proxima);
        nav.add(Box.createHorizontalStrut(10)); nav.add(new JLabel("Zoom:")); nav.add(zoom);
        nav.add(Box.createHorizontalStrut(10)); nav.add(salvarPdf); nav.add(abrirPdf);

        JPanel topo = new JPanel(new GridLayout(2, 1));
        topo.setBorder(new EmptyBorder(4, 6, 4, 6));
        topo.add(dados); topo.add(nav);

        JScrollPane sp = new JScrollPane(folha);
        sp.getViewport().setBackground(Tema.fundoDaFolha());
        sp.getVerticalScrollBar().setUnitIncrement(24);
        sp.getViewport().addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { folha.atualizar(); } });

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane spLog = new JScrollPane(log);
        JPanel baixo = new JPanel(new BorderLayout(0, 4));
        baixo.setBorder(new EmptyBorder(4, 6, 6, 6));
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        // Barra de trabalho (0.15): gira enquanto o JasperReports gera a prévia.
        gerando.setIndeterminate(true);
        gerando.setVisible(false);
        gerando.setPreferredSize(new Dimension(110, 12));
        JPanel linhaStatus = new JPanel(new BorderLayout(8, 0));
        linhaStatus.add(gerando, BorderLayout.WEST);
        linhaStatus.add(status, BorderLayout.CENTER);
        baixo.add(linhaStatus, BorderLayout.NORTH);
        baixo.add(spLog);
        JLabel aviso = new JLabel("<html>Sem conexão com banco: consultas próprias de sub-relatórios e listas saem vazias. "
            + "O texto, as fontes, as quebras de página e os formatos são os do JasperReports de verdade.</html>");
        aviso.setForeground(Tema.textoSecundario());
        aviso.setFont(aviso.getFont().deriveFont(11.5f));
        baixo.add(aviso, BorderLayout.SOUTH);

        JSplitPane div = new JSplitPane(JSplitPane.VERTICAL_SPLIT, sp, baixo);
        div.setResizeWeight(1);
        add(topo, BorderLayout.NORTH);
        add(div);

        getRootPane().registerKeyboardAction(e -> gerar(), KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> mostrar(atual + 1), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> mostrar(atual - 1), KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        carregarPreferencias();
        atualizarBotoes();
        setSize(1100, 860);
        setLocationRelativeTo(dono);
        SwingUtilities.invokeLater(() -> div.setDividerLocation(div.getHeight() - 150));
    }

    // ------------------------------------------------------------------ preferências por relatório

    private String chave() { return chave(arquivo.get()); }

    /** Os dados escolhidos na prévia real para este relatório (CSV e parâmetros), para a prévia da página usar os mesmos. */
    static Avaliador dadosGuardados(Relatorio rel, Path arquivo) {
        List<Map<String, String>> csv = null;
        Map<String, String> params = new HashMap<>();
        Path pasta = arquivo == null ? null : arquivo.toAbsolutePath().getParent();
        try {
            if (arquivo != null && PREFS.nodeExists(chave(arquivo))) {
                Preferences n = PREFS.node(chave(arquivo));
                for (String k : n.keys()) if (k.startsWith("p.")) params.put(k.substring(2), n.get(k, ""));
                Path p = n.get("csv", "").isBlank() ? null : Paths.get(n.get("csv", ""));
                if (n.getBoolean("usarCsv", false) && p != null && Files.isRegularFile(p)) {
                    Set<String> campos = new LinkedHashSet<>();
                    for (Element f : rel.campos()) campos.add(f.getAttribute("name"));
                    csv = Previa.lerCsv(p, campos);
                    if (csv.isEmpty()) csv = null;
                }
            }
        } catch (java.util.prefs.BackingStoreException | IOException | RuntimeException e) {
            System.err.println("Dados da prévia não lidos (vão os de exemplo): " + e);
        }
        return new Avaliador(rel, csv, params, pasta);
    }

    /** O CSV escolhido para este relatório, na prévia real ou no teste de fórmulas; null se não há ou sumiu do disco. */
    static String csvGuardado(Path arquivo) {
        String s = PREFS.node(chave(arquivo)).get("csv", "");
        return s.isBlank() || !Files.isRegularFile(Paths.get(s)) ? null : s;
    }
    static boolean usaCsv(Path arquivo) { return PREFS.node(chave(arquivo)).getBoolean("usarCsv", false) && csvGuardado(arquivo) != null; }
    /** csv null mantém o que estava. */
    static void guardarCsv(Path arquivo, String csv, boolean usar) {
        Preferences n = PREFS.node(chave(arquivo));
        if (csv != null) n.put("csv", csv);
        n.putBoolean("usarCsv", usar);
    }

    static Map<String, String> parametrosGuardados(Path arquivo) {
        Map<String, String> m = new HashMap<>();
        Preferences n = PREFS.node(chave(arquivo));
        try { for (String k : n.keys()) if (k.startsWith("p.") && !n.get(k, "").isBlank()) m.put(k.substring(2), n.get(k, "")); }
        catch (java.util.prefs.BackingStoreException e) { System.err.println("Parâmetros guardados não lidos: " + e); }
        return m;
    }
    static void guardarParametros(Path arquivo, Map<String, String> m) {
        Preferences n = PREFS.node(chave(arquivo));
        m.forEach((k, v) -> n.put("p." + k, v));
    }

    private static String chave(Path p) {
        return "previa-" + Integer.toHexString((p == null ? "novo" : p.toAbsolutePath().toString()).hashCode());
    }

    private void carregarPreferencias() {
        Preferences n = PREFS.node(chave());
        caminhoCsv.setText(n.get("csv", ""));
        linhas.setValue(n.getInt("linhas", 3));
        (n.getBoolean("usarCsv", false) && !caminhoCsv.getText().isBlank() ? usarCsv : usarExemplo).setSelected(true);
        zoom.setSelectedIndex(Math.max(0, Math.min(zoom.getItemCount() - 1, PREFS.getInt("zoom", 0))));
        Relatorio rel = relatorio.get();
        Path pasta = arquivo.get() == null ? null : arquivo.get().toAbsolutePath().getParent();
        for (Element p : rel.parametros()) {
            String nome = p.getAttribute("name");
            String salvo = n.get("p." + nome, null);
            if (salvo != null) parametros.put(nome, salvo);
            else if (pasta != null && Previa.ehParametroDePasta(nome, p.getAttribute("class").isEmpty() ? "java.lang.String" : p.getAttribute("class")))
                parametros.put(nome, pasta.toString() + java.io.File.separator);   // sub-relatórios e imagens ao lado do relatório
        }
    }

    private void salvarPreferencias() {
        Preferences n = PREFS.node(chave());
        n.put("csv", caminhoCsv.getText().trim());
        n.putInt("linhas", (Integer) linhas.getValue());
        n.putBoolean("usarCsv", usarCsv.isSelected());
        for (Map.Entry<String, String> e : parametros.entrySet()) n.put("p." + e.getKey(), e.getValue());
        PREFS.putInt("zoom", zoom.getSelectedIndex());
    }

    // ------------------------------------------------------------------ ações

    private void escolherCsv() {
        JFileChooser fc = new JFileChooser(caminhoCsv.getText().isBlank() ? (arquivo.get() == null ? null : arquivo.get().toFile()) : Paths.get(caminhoCsv.getText()).toFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Dados (.csv, .txt)", "csv", "txt"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        caminhoCsv.setText(fc.getSelectedFile().getAbsolutePath());
        usarCsv.setSelected(true);
        gerar();
    }

    private void salvarModelo() {
        Path base = arquivo.get();
        JFileChooser fc = new JFileChooser(base == null ? null : base.toAbsolutePath().getParent().toFile());
        fc.setSelectedFile(new java.io.File(fc.getCurrentDirectory(), (base == null ? "relatorio" : base.getFileName().toString().replaceAll("\\.jrxml$", "")) + "-dados.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Files.writeString(fc.getSelectedFile().toPath(), Previa.csvModelo(relatorio.get()), java.nio.charset.StandardCharsets.UTF_8);
            caminhoCsv.setText(fc.getSelectedFile().getAbsolutePath());
            usarCsv.setSelected(true);
            status.setText("CSV modelo salvo. Preencha numa planilha (salve como CSV) e clique em Gerar.");
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar: " + ex.getMessage());
        }
    }

    private void editarParametros() {
        Relatorio rel = relatorio.get();
        DefaultTableModel m = new DefaultTableModel(new Object[]{"Parâmetro", "Tipo", "Valor"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return c == 2; }
        };
        for (Element p : rel.parametros()) {
            String cls = p.getAttribute("class").isEmpty() ? "java.lang.String" : p.getAttribute("class");
            m.addRow(new Object[]{p.getAttribute("name"), cls.replaceAll("java\\.(lang|util|math|sql)\\.", ""), parametros.getOrDefault(p.getAttribute("name"), "")});
        }
        if (m.getRowCount() == 0) { JOptionPane.showMessageDialog(this, "O relatório não tem parâmetros."); return; }
        JTable t = new JTable(m);
        t.setRowHeight(24);
        t.getColumnModel().getColumn(2).setPreferredWidth(300);
        JScrollPane sp = new JScrollPane(t);
        sp.setPreferredSize(new Dimension(620, Math.min(400, 60 + 24 * m.getRowCount())));
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(sp);
        p.add(new JLabel("<html>Vazio = nulo (vale o valor padrão do parâmetro). Datas: dd/MM/aaaa. Números: 1234,56.</html>"), BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, p, "Parâmetros da prévia", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (t.isEditing()) t.getCellEditor().stopCellEditing();
        parametros.clear();
        for (int i = 0; i < m.getRowCount(); i++) {
            String v = String.valueOf(m.getValueAt(i, 2)).trim();
            if (!v.isEmpty()) parametros.put(String.valueOf(m.getValueAt(i, 0)), v);
        }
        salvarPreferencias();
        gerar();
    }

    /** Gera a prévia em segundo plano. */
    public void gerar() {
        if (tarefa != null && !tarefa.isDone()) return;
        Compilador.Versao v = versao.get();
        if (v == null) {
            status.setText("Nenhuma versão do JasperReports instalada: importe uma em Compilar → Versões.");
            return;
        }
        String dadosArg;
        if (usarCsv.isSelected()) {
            Path csv = Paths.get(caminhoCsv.getText().trim());
            if (caminhoCsv.getText().isBlank() || !Files.isRegularFile(csv)) { status.setText("Escolha o arquivo CSV."); return; }
            dadosArg = csv.toAbsolutePath().toString();
        } else dadosArg = "exemplo:" + linhas.getValue();
        salvarPreferencias();
        String xml = relatorio.get().texto();
        Path pasta = arquivo.get() == null ? null : arquivo.get().toAbsolutePath().getParent();
        Map<String, String> params = new LinkedHashMap<>(parametros);
        log.setText("");
        status.setText("Gerando com o JasperReports " + v.nome + "…");
        gerar.setEnabled(false); parar.setEnabled(true);
        gerando.setVisible(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        tarefa = new SwingWorker<>() {
            @Override protected Previa.Resultado doInBackground() throws Exception {
                return Previa.gerar(v, xml, pasta, dadosArg, params, this::publish);
            }
            @Override protected void process(List<String> l) { for (String s : l) log.append(s + "\n"); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                gerando.setVisible(false);
                gerar.setEnabled(true); parar.setEnabled(false);
                try {
                    Previa.Resultado r = get();
                    if (!r.ok()) { status.setText("✘ " + (r.erro == null ? "A prévia não foi gerada." : r.erro)); Previa.descartar(r); return; }
                    if (!pdfAberto) Previa.descartar(resultado);
                    pdfAberto = false;
                    if (!isDisplayable()) { Previa.descartar(r); return; }   // a janela foi fechada enquanto gerava
                    resultado = r;
                    status.setText("✔ " + r.paginas.size() + " página(s)" + (r.avisos.isEmpty() ? "" : " · " + r.avisos.size() + " aviso(s) abaixo")
                        + " · JasperReports " + v.nome);
                    mostrar(Math.min(atual, Math.max(0, r.paginas.size() - 1)));
                } catch (Exception e) {
                    status.setText("✘ " + e.getMessage());
                }
                atualizarBotoes();
            }
        };
        tarefa.execute();
    }

    private void mostrar(int i) {
        if (resultado == null || resultado.paginas.isEmpty()) { imagem = null; folha.atualizar(); atualizarBotoes(); return; }
        atual = Math.max(0, Math.min(i, resultado.paginas.size() - 1));
        try { imagem = ImageIO.read(resultado.paginas.get(atual).toFile()); } catch (IOException e) { imagem = null; }
        folha.atualizar();
        atualizarBotoes();
    }

    private void atualizarBotoes() {
        int n = resultado == null ? 0 : resultado.paginas.size();
        pagina.setText(n == 0 ? "sem páginas" : "Página " + (atual + 1) + " de " + n);
        anterior.setEnabled(n > 0 && atual > 0);
        proxima.setEnabled(n > 0 && atual < n - 1);
        boolean temPdf = resultado != null && resultado.pdf != null && Files.exists(resultado.pdf);
        salvarPdf.setEnabled(temPdf);
        abrirPdf.setEnabled(temPdf && Desktop.isDesktopSupported());
    }

    private void salvarPdf() {
        Path base = arquivo.get();
        JFileChooser fc = new JFileChooser(base == null ? null : base.toAbsolutePath().getParent().toFile());
        fc.setSelectedFile(new java.io.File(fc.getCurrentDirectory(), (base == null ? "relatorio" : base.getFileName().toString().replaceAll("\\.jrxml$", "")) + "-previa.pdf"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Files.copy(resultado.pdf, fc.getSelectedFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
            status.setText("PDF salvo: " + fc.getSelectedFile());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar: " + Janela.explicar(e));
        }
    }

    private void abrirPdf() {
        try { Desktop.getDesktop().open(resultado.pdf.toFile()); pdfAberto = true; }
        catch (Exception e) { JOptionPane.showMessageDialog(this, "Não foi possível abrir o PDF: " + e.getMessage()); }
    }

    @Override public void dispose() {
        super.dispose();
        if (!pdfAberto && (tarefa == null || tarefa.isDone())) Previa.descartar(resultado);
    }

    public Previa.Resultado resultado() { return resultado; }
    public String status() { return status.getText(); }

    // ------------------------------------------------------------------ a página

    private final class Folha extends JPanel {
        private double escala = 1;
        Folha() { setOpaque(false); }

        void atualizar() {
            if (imagem != null) {
                Container vp = getParent();
                int largura = vp == null ? 800 : vp.getWidth() - 40, altura = vp == null ? 600 : vp.getHeight() - 40;
                switch (zoom.getSelectedIndex()) {
                    case 0: escala = Math.max(0.1, largura / (double) imagem.getWidth()); break;
                    case 1: escala = Math.max(0.1, Math.min(largura / (double) imagem.getWidth(), altura / (double) imagem.getHeight())); break;
                    default: {
                        // as páginas são desenhadas com zoom 2 (mais nitidez): 100% = metade do tamanho da imagem
                        String z = (String) zoom.getSelectedItem();
                        escala = Integer.parseInt(z.replace("%", "")) / 200.0;
                    }
                }
                setPreferredSize(new Dimension((int) (imagem.getWidth() * escala) + 40, (int) (imagem.getHeight() * escala) + 40));
            } else setPreferredSize(new Dimension(10, 10));
            revalidate();
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (imagem == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            int w = (int) (imagem.getWidth() * escala), h = (int) (imagem.getHeight() * escala);
            int x = Math.max(20, (getWidth() - w) / 2), y = 20;
            g.setColor(new Color(0, 0, 0, 40));
            g.fillRect(x + 3, y + 3, w, h);
            g.drawImage(imagem, x, y, w, h, null);
            g.setColor(new Color(0, 0, 0, 70));
            g.drawRect(x, y, w - 1, h - 1);
            g.dispose();
        }
    }
}
