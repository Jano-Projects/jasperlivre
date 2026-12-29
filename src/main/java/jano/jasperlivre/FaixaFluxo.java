package jano.jasperlivre;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.w3c.dom.Element;

/**
 * O caminho dos dados, no alto das janelas de Dados: o banco traz as linhas (colunas e condições da consulta), o
 * relatório calcula em cima delas (filtro e fórmulas) e a folha mostra. A etapa da janela aberta fica marcada e as
 * outras são botões que levam até elas.
 */
final class FaixaFluxo extends JPanel {

    enum Etapa {
        COLUNAS("1. Tabelas e colunas", "o que buscar"),
        CONDICOES("2. Condições", "quais linhas vêm"),
        FORMULAS("3. Fórmulas e filtro", "o que fazer com elas");
        final String titulo, resumo;
        Etapa(String t, String r) { titulo = t; resumo = r; }
    }

    interface IrPara { void ir(Etapa e); }

    private final Etapa[] etapas = Etapa.values();
    private final JButton[] botoes = new JButton[etapas.length];

    FaixaFluxo(IrPara ir) {
        super(new GridBagLayout());
        setBorder(new EmptyBorder(8, 10, 0, 10));
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.BOTH;
        for (int i = 0; i < etapas.length; i++) {
            Etapa e = etapas[i];
            JButton b = botoes[i] = new JButton();
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.setMargin(new Insets(4, 10, 4, 10));
            b.addActionListener(x -> ir.ir(e));
            g.weightx = 1;
            add(b, g);
            g.weightx = 0;
            JLabel seta = new JLabel(" → ");
            seta.setForeground(Tema.textoSecundario());
            add(seta, g);
        }
        JLabel folha = new JLabel("<html><b>4. Folha</b><br><font color='" + Tema.hex(Tema.textoSecundario()) + "'>o que é impresso</font></html>");
        folha.setBorder(new EmptyBorder(4, 6, 4, 6));
        add(folha, g);
    }

    /** Marca a etapa atual e escreve a situação de cada uma ("7 tabelas, 169 colunas"). */
    void atualizar(Etapa atual, Relatorio rel, Element conjunto) {
        ConsultaSql q = new ConsultaSql(Dependencias.consultaDe(rel, conjunto));
        int c = new CondicoesSql(q).folhas().size();
        long f = Formulas.todas(rel).stream().filter(x -> x.tipo() != Formulas.Tipo.FILTRO).count();
        boolean filtro = !Relatorio.expressao(rel.raiz(), "filterExpression").isBlank();
        String[] tem = {q.editavel() ? n(q.tabelas.size(), "tabela") + ", " + n(q.colunas.size(), "coluna") : "editada só no SQL",
            !q.editavel() ? "editadas só no SQL" : c == 0 ? "nenhuma: vêm todas as linhas" : c == 1 ? "1 condição" : c + " condições",
            n((int) f, "fórmula") + (filtro ? " e 1 filtro" : ", sem filtro")};
        for (int i = 0; i < etapas.length; i++) {
            boolean a = etapas[i] == atual;
            String cinza = a ? "" : " color='" + Tema.hex(Tema.textoSecundario()) + "'";
            botoes[i].setText("<html><b>" + etapas[i].titulo + "</b> · " + etapas[i].resumo + "<br><font" + cinza + ">" + (i < 2 ? "roda no banco" : "roda no relatório") + " · " + tem[i] + "</font></html>");
            botoes[i].setBackground(a ? new Color(Tema.escuro() ? 0x2B4460 : 0xD6E6F7) : null);
            botoes[i].putClientProperty("JButton.buttonType", a ? null : "borderless");
            botoes[i].setToolTipText(a ? "Você está aqui" : "Ir para " + etapas[i].titulo.substring(3).toLowerCase());
        }
    }

    private static String n(int q, String nome) { return q + " " + nome + (q == 1 ? "" : "s"); }
}
