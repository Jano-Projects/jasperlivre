package jano.jasperlivre;

import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.w3c.dom.Element;

/** Mostra o que acontece ao tirar uma tabela, coluna, campo, fórmula… e só tira depois de a pessoa ver e escolher. */
final class DialogoRemover {

    private DialogoRemover() { }

    static boolean remover(Component dono, Relatorio rel, Dependencias d, Dependencias.Item alvo) {
        if (alvo == null) return false;
        Dependencias.Plano p = d.planejar(alvo);
        if (p.impedimento != null) {
            JOptionPane.showMessageDialog(dono, p.impedimento, "Não dá para tirar " + alvo.nome, JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        Map<Dependencias.Item, JCheckBox> junto = new LinkedHashMap<>();
        Map<Element, JCheckBox> titulos = new LinkedHashMap<>();
        JPanel tela = painel(rel, p, junto, titulos);
        Object[] op = {"Tirar do relatório", "Cancelar"};
        if (JOptionPane.showOptionDialog(dono, tela, "Tirar " + alvo.tipo.nome.toLowerCase() + " " + alvo.nome, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, op, op[1]) != 0) return false;
        try {
            d.remover(p, junto.entrySet().stream().filter(e -> e.getValue().isSelected()).map(Map.Entry::getKey).toList(),
                titulos.entrySet().stream().filter(e -> e.getValue().isSelected()).map(Map.Entry::getKey).toList());
            return true;
        } catch (ConsultaSql.NaoDa e) {
            JOptionPane.showMessageDialog(dono, e.getMessage(), "Não deu para tirar", JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
    }

    static JPanel painel(Relatorio rel, Dependencias.Plano p, Map<Dependencias.Item, JCheckBox> junto, Map<Element, JCheckBox> titulos) {
        Box c = Box.createVerticalBox();
        titulo(c, "Sai do relatório");
        for (Dependencias.Item i : p.alvos) linha(c, i);
        if (!p.juntos.isEmpty()) {
            titulo(c, "Só servem para isso: podem sair junto");
            for (Dependencias.Item i : p.juntos) { JCheckBox b = new JCheckBox(rotulo(i), true); junto.put(i, b); c.add(b); }
            for (Element e : p.titulos) { JCheckBox b = new JCheckBox("Título na folha: " + rel.descricao(e), true); titulos.put(e, b); c.add(b); }
        }
        if (!p.revisar.isEmpty()) {
            titulo(c, "Também usam, e ficam: ajuste depois, ou o relatório não compila");
            for (Dependencias.Item i : p.revisar) linha(c, i);
        }
        if (p.juntos.isEmpty() && p.revisar.isEmpty()) { c.add(Box.createVerticalStrut(8)); c.add(new JLabel("Nada mais no relatório depende disso.")); }
        for (Component x : c.getComponents()) if (x instanceof JComponent j) j.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel t = new JPanel(new BorderLayout(0, 10));
        JPanel topo = new JPanel(new BorderLayout());
        topo.add(c, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(topo);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        Dimension d = sp.getPreferredSize();
        sp.setPreferredSize(new Dimension(Math.min(640, Math.max(420, d.width + 24)), Math.min(440, d.height + 4)));
        t.add(sp);
        JLabel volta = new JLabel("Se mudar de ideia, um Ctrl+Z na janela principal traz tudo de volta.");
        volta.setForeground(Tema.textoSecundario());
        t.add(volta, BorderLayout.SOUTH);
        return t;
    }

    private static String rotulo(Dependencias.Item i) {
        String s = i.tipo.nome + ": " + i.nome;
        return s.length() > 100 ? s.substring(0, 99) + "…" : s;
    }

    private static void titulo(Box c, String s) {
        if (c.getComponentCount() > 0) c.add(Box.createVerticalStrut(10));
        JLabel l = new JLabel(s);
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        c.add(l);
        c.add(Box.createVerticalStrut(3));
    }

    private static void linha(Box c, Dependencias.Item i) { c.add(new JLabel("  • " + rotulo(i))); }
}
