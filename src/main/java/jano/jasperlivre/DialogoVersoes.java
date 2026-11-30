package jano.jasperlivre;

import java.awt.*;
import java.nio.file.Path;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Lista as versões do JasperReports e permite importar uma nova a partir de uma pasta. */
public class DialogoVersoes extends JDialog {

    private final DefaultListModel<Compilador.Versao> modelo = new DefaultListModel<>();
    private final JList<Compilador.Versao> lista = new JList<>(modelo);

    public DialogoVersoes(Window dono) {
        super(dono, "Versões do JasperReports", ModalityType.APPLICATION_MODAL);
        lista.setVisibleRowCount(8);
        lista.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                Compilador.Versao ver = (Compilador.Versao) v;
                setText("<html><b>" + ver.nome + "</b> &nbsp;<font color='#8792A0'>" + (ver.doUsuario ? "importada" : "instalada com o JasperLivre")
                    + "</font><br><font size='2' color='#8792A0'>" + ver.pasta + "</font></html>");
                setIcon(Icones.de("versoes", 18));
                setBorder(new EmptyBorder(4, 6, 4, 6));
                return this;
            }
        });
        recarregar();

        JButton importar = new JButton("Importar de uma pasta…"), remover = new JButton("Remover"), fechar = new JButton("Fechar");
        importar.addActionListener(e -> importar());
        remover.addActionListener(e -> remover());
        fechar.addActionListener(e -> dispose());

        JLabel texto = new JLabel("<html><div style='width:430px'>O .jasper deve ser compilado com a mesma versão do JasperReports usada "
            + "pelo sistema que imprime o relatório. Para usar a versão do seu sistema, importe a pasta onde está o arquivo "
            + "<b>jasperreports-X.Y.Z.jar</b> (todas as bibliotecas daquela pasta são copiadas).</div></html>");
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(importar); botoes.add(remover); botoes.add(fechar);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(new EmptyBorder(12, 12, 4, 12));
        p.add(texto, BorderLayout.NORTH);
        p.add(new JScrollPane(lista));
        add(p);
        add(botoes, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(dono);
    }

    private void recarregar() {
        modelo.clear();
        Compilador.versoes().forEach(modelo::addElement);
    }

    private void importar() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Pasta que contém jasperreports-X.Y.Z.jar");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path pasta = fc.getSelectedFile().toPath();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            Compilador.Versao v = Compilador.importar(pasta);
            recarregar();
            JOptionPane.showMessageDialog(this, "Versão " + v.nome + " importada.");
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Não foi possível importar", JOptionPane.WARNING_MESSAGE);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void remover() {
        Compilador.Versao v = lista.getSelectedValue();
        if (v == null) return;
        try {
            if (JOptionPane.showConfirmDialog(this, "Remover a versão " + v.nome + "?", "Remover", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            Compilador.remover(v);
            recarregar();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Remover", JOptionPane.WARNING_MESSAGE);
        }
    }
}
