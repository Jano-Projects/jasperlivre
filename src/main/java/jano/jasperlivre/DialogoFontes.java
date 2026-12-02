package jano.jasperlivre;

import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;

/**
 * Relatório → Fontes: quais fontes o relatório usa, como cada uma sai no PDF, trocar uma por outra e criar a
 * extensão de fonte (.jar) a partir dos arquivos .ttf, instalando nas versões do JasperReports do JasperLivre.
 */
public final class DialogoFontes extends JDialog {

    private final Relatorio rel;
    private final Compilador.Versao versao;
    private final DefaultTableModel modelo = new DefaultTableModel(new Object[]{"Fonte", "Textos", "No PDF"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable tabela = new JTable(modelo);

    public DialogoFontes(Window dono, Relatorio rel, Compilador.Versao versao) {
        super(dono, "Fontes do relatório", ModalityType.APPLICATION_MODAL);
        this.rel = rel;
        this.versao = versao;
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        JLabel topo = new JLabel("<html><div style='width:620px'>No PDF, o JasperReports só usa a fonte de verdade quando ela vem numa <b>extensão de fonte</b> "
            + "(um .jar com os arquivos da fonte) junto do sistema que gera o relatório. Sem ela, o texto sai em Helvetica e as larguras mudam. "
            + "As fontes <b>DejaVu</b> sempre funcionam." + (versao == null ? "" : " Situação conferida na versão " + versao.nome + ".") + "</div></html>");
        p.add(topo, BorderLayout.NORTH);
        tabela.setRowHeight(24);
        tabela.getColumnModel().getColumn(0).setPreferredWidth(170);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(50);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(400);
        JScrollPane sp = new JScrollPane(tabela);
        sp.setPreferredSize(new Dimension(660, 220));
        p.add(sp);

        JButton trocar = new JButton("Trocar por…"), criar = new JButton("Criar extensão de fonte…", Icones.de("novo", 16)), fechar = new JButton("Fechar");
        trocar.setToolTipText("Troca a fonte selecionada por outra em todo o relatório (textos e estilos)");
        criar.setToolTipText("Gera o .jar da extensão a partir de arquivos .ttf/.otf e instala nas versões do JasperReports do JasperLivre");
        trocar.addActionListener(e -> trocar());
        criar.addActionListener(e -> criarExtensao());
        fechar.addActionListener(e -> dispose());
        JPanel bt = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bt.add(trocar); bt.add(criar); bt.add(fechar);
        p.add(bt, BorderLayout.SOUTH);
        setContentPane(p);
        carregar();
        pack();
        setLocationRelativeTo(dono);
    }

    private void carregar() {
        modelo.setRowCount(0);
        Map<String, Path> ext = Fontes.nasExtensoes(Conferencia.classpath(versao));
        for (Map.Entry<String, Integer> f : Fontes.usadas(rel).entrySet())
            modelo.addRow(new Object[]{f.getKey(), f.getValue(), Fontes.situacao(f.getKey(), ext)});
    }

    private void trocar() {
        int i = tabela.getSelectedRow();
        if (i < 0) { JOptionPane.showMessageDialog(this, "Escolha uma fonte na lista."); return; }
        String de = (String) modelo.getValueAt(i, 0);
        Set<String> opcoes = new LinkedHashSet<>(List.of("DejaVu Sans", "DejaVu Serif", "DejaVu Sans Mono", "SansSerif", "Serif", "Monospaced"));
        opcoes.addAll(Fontes.nasExtensoes(Conferencia.classpath(versao)).keySet());
        opcoes.remove(de);
        JComboBox<String> para = new JComboBox<>(opcoes.toArray(new String[0]));
        para.setEditable(true);
        JPanel f = new JPanel(new GridLayout(0, 1, 0, 4));
        f.add(new JLabel("Trocar \"" + de + "\" por:"));
        f.add(para);
        f.add(new JLabel("<html><small>DejaVu Sans é a mais parecida com Arial/Helvetica e sempre funciona no PDF.</small></html>"));
        if (JOptionPane.showConfirmDialog(this, f, "Trocar fonte", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String nova = String.valueOf(para.getSelectedItem()).trim();
        if (nova.isEmpty()) return;
        int n = rel.trocarFonte(de, nova);
        JOptionPane.showMessageDialog(this, n + " lugar(es) passaram a usar " + nova + ".");
        carregar();
    }

    private void criarExtensao() {
        JFileChooser fc = new JFileChooser(Preferences.pasta("pastaFontes"));
        fc.setDialogTitle("Arquivos da fonte (normal, negrito, itálico…)");
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("Fontes TrueType/OpenType (*.ttf, *.otf)", "ttf", "otf", "TTF", "OTF"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || fc.getSelectedFiles().length == 0) return;
        Preferences.guardar("pastaFontes", fc.getSelectedFiles()[0].getParent());
        List<Fontes.Arquivo> arqs = new ArrayList<>();
        List<String> ruins = new ArrayList<>();
        for (java.io.File f : fc.getSelectedFiles()) {
            try { arqs.add(Fontes.ler(f.toPath())); } catch (Exception ex) { ruins.add(ex.getMessage()); }
        }
        if (arqs.isEmpty()) { JOptionPane.showMessageDialog(this, String.join("\n", ruins), "Fontes", JOptionPane.WARNING_MESSAGE); return; }
        StringBuilder sb = new StringBuilder("<html>Arquivos lidos:<br>");
        for (Fontes.Arquivo a : arqs) sb.append("• <b>").append(a.familia).append("</b> — ").append(a.estilo).append(" (").append(a.caminho.getFileName()).append(")<br>");
        for (String r : ruins) sb.append("<font color='#C0392B'>✘ ").append(r).append("</font><br>");
        String nomeJar = "fontes-" + arqs.get(0).familia.replaceAll("[^A-Za-z0-9]+", "-").toLowerCase(Locale.ROOT) + ".jar";
        JTextField nome = new JTextField(nomeJar, 28);
        JCheckBox instalar = new JCheckBox("Instalar nas versões do JasperReports do JasperLivre (compilar, conferir e prévia)", true);
        JPanel f = new JPanel(new BorderLayout(0, 8));
        f.add(new JLabel(sb.append("</html>").toString()), BorderLayout.NORTH);
        JPanel n = new JPanel(new BorderLayout(6, 0));
        n.add(new JLabel("Nome do arquivo:"), BorderLayout.WEST); n.add(nome);
        f.add(n);
        f.add(instalar, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, f, "Criar extensão de fonte", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String arquivo = nome.getText().trim().endsWith(".jar") ? nome.getText().trim() : nome.getText().trim() + ".jar";
        JFileChooser salvar = new JFileChooser(Preferences.pasta("pastaFontes"));
        salvar.setDialogTitle("Onde guardar a extensão (para levar ao sistema)");
        salvar.setSelectedFile(new java.io.File(salvar.getCurrentDirectory(), arquivo));
        if (salvar.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path destino = salvar.getSelectedFile().toPath();
        try {
            Fontes.criarExtensao(arqs, destino);
            List<String> onde = new ArrayList<>();
            if (instalar.isSelected())
                for (Compilador.Versao v : Compilador.versoes()) {
                    try { Files.copy(destino, v.pasta.resolve(destino.getFileName()), StandardCopyOption.REPLACE_EXISTING); onde.add(v.nome); }
                    catch (Exception ex) { onde.add(v.nome + " (sem permissão: " + ex.getMessage() + ")"); }
                }
            JOptionPane.showMessageDialog(this, "<html>Extensão criada: <b>" + destino.getFileName() + "</b><br><br>"
                + (onde.isEmpty() ? "" : "Instalada em: " + String.join(", ", onde) + "<br><br>")
                + "Para o PDF sair igual no sistema, copie esse .jar para a pasta de bibliotecas do JasperReports do sistema<br>"
                + "(a mesma onde está o jasperreports-X.Y.Z.jar) e reinicie o sistema ou o visualizador de relatórios.</html>",
                "Extensão de fonte", JOptionPane.INFORMATION_MESSAGE);
            carregar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Não foi possível criar a extensão: " + ex.getMessage(), "Fontes", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Pastas lembradas entre usos. */
    private static final class Preferences {
        private static final java.util.prefs.Preferences P = java.util.prefs.Preferences.userNodeForPackage(DialogoFontes.class);
        static java.io.File pasta(String chave) { return new java.io.File(P.get(chave, System.getProperty("user.home"))); }
        static void guardar(String chave, String valor) { P.put(chave, valor); }
    }
}
