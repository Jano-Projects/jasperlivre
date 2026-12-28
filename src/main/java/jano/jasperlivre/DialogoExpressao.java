package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.tree.*;
import org.w3c.dom.Element;

/**
 * Assistente de expressões: escreve a expressão com a ajuda da lista de campos, parâmetros,
 * variáveis, funções do JasperReports (TRIM, IF, DATEFORMAT...), trechos prontos de Java e
 * máscaras (CNPJ, CPF, CEP...). Dois cliques inserem o item no cursor. Ao confirmar, a
 * expressão é conferida (parênteses, aspas e nomes que não existem no relatório).
 */
public class DialogoExpressao extends JDialog {

    /** {rótulo, texto inserido, descrição}. No texto, "|" marca onde o cursor fica. */
    static final Object[][] FUNCOES = {
        {"Texto", new String[][]{
            {"TRIM(texto)", "TRIM(|)", "Tira os espaços do início e do fim."},
            {"LTRIM(texto)", "LTRIM(|)", "Tira os espaços do início."},
            {"RTRIM(texto)", "RTRIM(|)", "Tira os espaços do fim."},
            {"UPPER(texto)", "UPPER(|)", "Tudo em maiúsculas."},
            {"LOWER(texto)", "LOWER(|)", "Tudo em minúsculas."},
            {"PROPER(texto)", "PROPER(|)", "Primeira letra de cada palavra em maiúscula."},
            {"LEN(texto)", "LEN(|)", "Quantidade de caracteres."},
            {"LEFT(texto, n)", "LEFT(|, 10)", "Os n primeiros caracteres."},
            {"RIGHT(texto, n)", "RIGHT(|, 4)", "Os n últimos caracteres."},
            {"MID(texto, início, n)", "MID(|, 1, 5)", "n caracteres a partir da posição (a primeira é 1)."},
            {"CONCATENATE(a, b, ...)", "CONCATENATE(|, \" \")", "Junta textos."},
            {"SUBSTITUTE(texto, antigo, novo)", "SUBSTITUTE(|, \".\", \"\")", "Troca um trecho por outro em todo o texto."},
            {"FIND(procurado, texto)", "FIND(\"|\", )", "Posição do trecho procurado (a primeira é 1)."},
            {"TEXT(número, formato)", "TEXT(|, \"#,##0.00\")", "Número formatado como texto."},
            {"REPT(texto, n)", "REPT(\"|\", 3)", "Repete o texto n vezes."},
        }},
        {"Lógica", new String[][]{
            {"IF(condição, se sim, se não)", "IF(|, \"\", \"\")", "Escolhe um valor conforme a condição."},
            {"AND(a, b, ...)", "AND(|, )", "Verdadeiro se todas forem verdadeiras."},
            {"OR(a, b, ...)", "OR(|, )", "Verdadeiro se alguma for verdadeira."},
            {"NOT(a)", "NOT(|)", "Inverte a condição."},
        }},
        {"Números", new String[][]{
            {"ROUND(n, casas)", "ROUND(|, 2)", "Arredonda para o número de casas."},
            {"ABS(n)", "ABS(|)", "Valor sem sinal."},
            {"FLOOR(n)", "FLOOR(|)", "Arredonda para baixo."},
            {"CEIL(n)", "CEIL(|)", "Arredonda para cima."},
            {"MOD(a, b)", "MOD(|, 2)", "Resto da divisão."},
            {"SUM(a, b, ...)", "SUM(|, )", "Soma os valores."},
            {"SQRT(n)", "SQRT(|)", "Raiz quadrada."},
        }},
        {"Datas", new String[][]{
            {"TODAY()", "TODAY()|", "Data de hoje."},
            {"NOW()", "NOW()|", "Data e hora de agora."},
            {"DATE(ano, mês, dia)", "DATE(|, 1, 1)", "Monta uma data."},
            {"DAY(data)", "DAY(|)", "Dia do mês."},
            {"MONTH(data)", "MONTH(|)", "Mês (1 a 12)."},
            {"YEAR(data)", "YEAR(|)", "Ano."},
            {"WEEKDAY(data)", "WEEKDAY(|)", "Dia da semana."},
            {"DATEFORMAT(data, formato)", "DATEFORMAT(|, \"dd/MM/yyyy\")", "Data como texto, no formato informado."},
            {"EDATE(data, meses)", "EDATE(|, 1)", "Soma meses à data."},
            {"DAYS(fim, início)", "DAYS(|, )", "Dias entre duas datas."},
        }},
        {"Java (trechos prontos)", new String[][]{
            {"Valor padrão se vazio", "$F{CAMPO} == null ? \"\" : $F{CAMPO}|", "Evita imprimir \"null\" quando o campo está vazio."},
            {"Texto + campo", "\"Total: \" + |", "Junta texto fixo com um valor."},
            {"Página X de Y", "\"Página \" + $V{PAGE_NUMBER}|", "Número da página (para \"de Y\", use um segundo campo com avaliação no fim do relatório)."},
            {"Número como texto", "String.valueOf(|)", "Converte qualquer valor em texto."},
            {"Data formatada", "new java.text.SimpleDateFormat(\"dd/MM/yyyy\").format(|)", "Data no formato informado."},
            {"Valor com 2 casas", "new java.text.DecimalFormat(\"#,##0.00\").format(|)", "Número com separador de milhar e 2 casas."},
            {"Comparar textos", "\"S\".equals(|)", "Verdadeiro se o campo for igual ao texto (seguro com valores vazios)."},
        }},
        {"Máscaras (Brasil)", new String[][]{
            {"CNPJ 00.000.000/0000-00", "$F{CAMPO}.replaceAll(\"(\\\\d{2})(\\\\d{3})(\\\\d{3})(\\\\d{4})(\\\\d{2})\", \"$1.$2.$3/$4-$5\")|", "Formata 14 dígitos como CNPJ. Troque CAMPO pelo nome do campo."},
            {"CPF 000.000.000-00", "$F{CAMPO}.replaceAll(\"(\\\\d{3})(\\\\d{3})(\\\\d{3})(\\\\d{2})\", \"$1.$2.$3-$4\")|", "Formata 11 dígitos como CPF."},
            {"CEP 00000-000", "$F{CAMPO}.replaceAll(\"(\\\\d{5})(\\\\d{3})\", \"$1-$2\")|", "Formata 8 dígitos como CEP."},
            {"Telefone (00) 00000-0000", "$F{CAMPO}.replaceAll(\"(\\\\d{2})(\\\\d{4,5})(\\\\d{4})\", \"($1) $2-$3\")|", "Formata telefone com DDD (10 ou 11 dígitos)."},
            {"Chave de acesso NF-e (grupos de 4)", "$F{CAMPO}.replaceAll(\"(\\\\d{4})(?=\\\\d)\", \"$1 \")|", "Separa os 44 dígitos da chave em grupos de 4, como no DANFE."},
            {"Só os dígitos", "$F{CAMPO}.replaceAll(\"\\\\D\", \"\")|", "Tira pontos, traços e barras."},
        }},
    };

    private final Relatorio rel;
    private final JTextArea texto = new JTextArea(7, 60);
    private final JLabel descricao = new JLabel(" ");
    private final JTextArea avisos = new JTextArea(5, 60);
    private boolean confirmado;
    private final String tipoEsperado;
    /** Conjunto de dados onde a expressão é avaliada: a raiz do relatório ou um subDataset (lista). */
    private final Element conjunto;
    private int conferencias;

    private DialogoExpressao(Window dono, Relatorio rel, Element conjunto, String titulo, String expressao, String tipoEsperado) {
        super(dono, conjunto != null && conjunto != rel.raiz() ? titulo + " · conjunto " + conjunto.getAttribute("name") : titulo, ModalityType.APPLICATION_MODAL);
        this.rel = rel;
        this.conjunto = conjunto == null ? rel.raiz() : conjunto;
        this.tipoEsperado = tipoEsperado == null ? "java.lang.Object" : tipoEsperado;
        texto.setText(expressao);
        texto.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        texto.setLineWrap(true);
        texto.setTabSize(4);
        avisos.setEditable(false);
        avisos.setLineWrap(true);
        avisos.setWrapStyleWord(true);
        avisos.setFont(avisos.getFont().deriveFont(12f));
        descricao.setForeground(Tema.textoSecundario());

        JTree arvore = new JTree(montarArvore());
        arvore.setRootVisible(false);
        arvore.setShowsRootHandles(true);
        arvore.setToolTipText("");
        for (int i = 0; i < 4; i++) arvore.expandRow(i);
        arvore.addTreeSelectionListener(e -> {
            Object o = no(arvore);
            descricao.setText(o instanceof String[] ? "<html>" + ((String[]) o)[2] + "</html>" : " ");
        });
        arvore.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) inserir(no(arvore)); }
        });
        arvore.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean ex, boolean f, int r, boolean fo) {
                super.getTreeCellRendererComponent(t, v, s, ex, f, r, fo);
                Object o = ((DefaultMutableTreeNode) v).getUserObject();
                setIcon(o instanceof String[] ? Icones.de(((String[]) o)[1].startsWith("$F") ? "campo"
                    : ((String[]) o)[1].startsWith("$P") ? "texto" : ((String[]) o)[1].startsWith("$V") ? "versoes" : "expressao", 14) : null);
                if (o instanceof String[]) setText(((String[]) o)[0]);
                return this;
            }
        });

        JScrollPane spArvore = new JScrollPane(arvore);
        spArvore.setPreferredSize(new Dimension(280, 360));
        JPanel direita = new JPanel(new BorderLayout(0, 8));
        JLabel dica = new JLabel("<html>Dois cliques num item da lista o inserem onde está o cursor. "
            + "<code>$F{}</code> são campos, <code>$P{}</code> parâmetros e <code>$V{}</code> variáveis. "
            + "Textos ficam entre aspas duplas.</html>");
        dica.setForeground(Tema.textoSecundario());
        direita.add(dica, BorderLayout.NORTH);
        direita.add(new JScrollPane(texto));
        JPanel sul = new JPanel(new BorderLayout(0, 6));
        sul.add(descricao, BorderLayout.NORTH);
        JScrollPane spAvisos = new JScrollPane(avisos);
        spAvisos.setBorder(BorderFactory.createTitledBorder("Conferência"));
        sul.add(spAvisos);
        direita.add(sul, BorderLayout.SOUTH);

        JSplitPane div = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, spArvore, direita);
        div.setBorder(new EmptyBorder(10, 10, 6, 10));
        div.setResizeWeight(0);

        JButton conferir = new JButton("Conferir", Icones.de("expressao", 16)), ok = new JButton("OK"), cancelar = new JButton("Cancelar");
        conferir.addActionListener(e -> conferir());
        ok.addActionListener(e -> {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            Conferencia.Resultado r;
            try { r = Conferencia.conferirExpressao(rel, this.conjunto, texto.getText(), this.tipoEsperado, Conferencia.classpathPadrao.get()); }
            finally { setCursor(Cursor.getDefaultCursor()); }
            mostrar(r);
            List<String> l = new java.util.ArrayList<>();
            for (Conferencia.Problema p : r.problemas) if (p.nivel != Conferencia.Nivel.DICA) l.add(p.nivel.rotulo + ": " + p.mensagem.split("\n")[0]);
            if (!l.isEmpty() && JOptionPane.showConfirmDialog(this, "A conferência encontrou problemas:\n\n• " + String.join("\n• ", l)
                + "\n\nUsar a expressão assim mesmo?", "Expressão", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            confirmado = true;
            dispose();
        });
        cancelar.addActionListener(e -> dispose());
        JPanel botoes = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        botoes.add(conferir); botoes.add(cancelar); botoes.add(ok);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> ok.doClick(), KeyStroke.getKeyStroke("ctrl ENTER"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        add(div);
        add(botoes, BorderLayout.SOUTH);
        conferir();
        pack();
        setLocationRelativeTo(dono);
        SwingUtilities.invokeLater(texto::requestFocusInWindow);
    }

    private static Object no(JTree t) {
        TreePath p = t.getSelectionPath();
        return p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
    }

    private DefaultMutableTreeNode montarArvore() {
        DefaultMutableTreeNode raiz = new DefaultMutableTreeNode();
        grupo(raiz, "Campos", Relatorio.filhos(conjunto, "field"), "F");
        grupo(raiz, "Parâmetros", Relatorio.filhos(conjunto, "parameter"), "P");
        DefaultMutableTreeNode vars = grupo(raiz, "Variáveis", Relatorio.filhos(conjunto, "variable"), "V");
        String[][] padrao = conjunto == rel.raiz()
            ? new String[][]{{"PAGE_NUMBER", "Número da página"}, {"REPORT_COUNT", "Linhas impressas até agora"},
                             {"PAGE_COUNT", "Linhas nesta página"}, {"COLUMN_NUMBER", "Número da coluna"}}
            : new String[][]{{"REPORT_COUNT", "Linhas do conjunto lidas até agora"}};
        for (String[] v : padrao)
            vars.add(new DefaultMutableTreeNode(new String[]{v[0] + " (padrão)", "$V{" + v[0] + "}|", v[1] + "."}));
        DefaultMutableTreeNode func = new DefaultMutableTreeNode("Funções e trechos");
        for (Object[] g : FUNCOES) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(g[0]);
            for (String[] f : (String[][]) g[1]) n.add(new DefaultMutableTreeNode(f));
            func.add(n);
        }
        raiz.add(func);
        return raiz;
    }

    private DefaultMutableTreeNode grupo(DefaultMutableTreeNode raiz, String titulo, List<Element> itens, String tipo) {
        DefaultMutableTreeNode g = new DefaultMutableTreeNode(titulo + " (" + itens.size() + ")");
        for (Element e : itens) {
            String nome = e.getAttribute("name"), classe = e.getAttribute("class");
            g.add(new DefaultMutableTreeNode(new String[]{nome, "$" + tipo + "{" + nome + "}|",
                classe.substring(classe.lastIndexOf('.') + 1) + " · " + classe}));
        }
        raiz.add(g);
        return g;
    }

    private void inserir(Object o) {
        if (!(o instanceof String[])) return;
        String t = ((String[]) o)[1];
        int cursor = t.indexOf('|');
        String limpo = t.replace("|", "");
        int pos = texto.getSelectionStart();
        texto.replaceSelection(limpo);
        texto.setCaretPosition(pos + (cursor >= 0 ? cursor : limpo.length()));
        texto.requestFocusInWindow();
        conferir();
    }

    /** Confere em segundo plano (o compilador Java leva uma fração de segundo) e mostra o resultado. */
    private void conferir() {
        int minha = ++conferencias;
        String t = texto.getText();
        avisos.setForeground(Tema.textoSecundario());
        avisos.setText("Conferindo…");
        new SwingWorker<Conferencia.Resultado, Void>() {
            @Override protected Conferencia.Resultado doInBackground() {
                return Conferencia.conferirExpressao(rel, conjunto, t, tipoEsperado, Conferencia.classpathPadrao.get());
            }
            @Override protected void done() {
                if (minha != conferencias) return;
                try { mostrar(get()); } catch (Exception e) { avisos.setText("Não foi possível conferir: " + e.getMessage()); }
            }
        }.execute();
    }

    private void mostrar(Conferencia.Resultado r) {
        StringBuilder sb = new StringBuilder();
        String tipo = r.tipos.isEmpty() ? "?" : r.tipos.get(0);
        if (r.tiposConferidos && !tipo.equals("?")) sb.append("Resultado: ").append(tipo.replaceAll("java\\.(lang|util|math|sql)\\.", "")).append("\n");
        if (r.problemas.isEmpty()) sb.append("✔ Nenhum problema encontrado.");
        for (Conferencia.Problema p : r.problemas) sb.append(p.nivel == Conferencia.Nivel.ERRO ? "✘ " : p.nivel == Conferencia.Nivel.AVISO ? "⚠ " : "• ")
            .append(p.mensagem).append("\n");
        if (!r.tiposConferidos) sb.append("\n(Conferência simples: o compilador Java não está disponível.)");
        avisos.setText(sb.toString().trim());
        avisos.setCaretPosition(0);
        avisos.setForeground(r.erros() > 0 ? new Color(0xC0392B) : r.avisos() > 0 ? new Color(0xB9770E) : Tema.escuro() ? new Color(0x6FCF97) : new Color(0x2E8B57));
    }

    /** Abre o assistente. Devolve a nova expressão, ou null se o usuário cancelar. */
    public static String editar(Component dono, Relatorio rel, String titulo, String expressao) {
        return editar(dono, rel, titulo, expressao, null);
    }

    /** Abre o assistente sabendo o tipo que o JasperReports espera (ex.: java.lang.Boolean em "imprimir quando"). */
    public static String editar(Component dono, Relatorio rel, String titulo, String expressao, String tipoEsperado) {
        return editar(dono, rel, null, titulo, expressao, tipoEsperado);
    }

    /** Abre o assistente para uma expressão avaliada num conjunto de dados (null = o principal). */
    public static String editar(Component dono, Relatorio rel, Element conjunto, String titulo, String expressao, String tipoEsperado) {
        DialogoExpressao d = new DialogoExpressao(SwingUtilities.getWindowAncestor(dono), rel, conjunto, titulo, FormulaSimples.soJava(expressao == null ? "" : expressao), tipoEsperado);
        String antes = d.texto.getText();
        d.setVisible(true);
        // sem mudança, volta como estava: assim a fórmula escrita em português não perde o texto dela
        return !d.confirmado ? null : d.texto.getText().equals(antes) && expressao != null ? expressao : d.texto.getText().trim();
    }

    /** Edita a expressão principal do elemento (campo, imagem, código, sub-relatório) e grava no relatório. */
    public static void editarElemento(Component dono, Relatorio rel, Element el) {
        String tipo = Relatorio.tipo(el);
        String atual, titulo;
        switch (tipo) {
            case "textField": atual = Relatorio.conteudo(el); titulo = "Expressão do campo"; break;
            case "image": atual = Relatorio.expressao(el, "imageExpression"); titulo = "Expressão da imagem (caminho do arquivo)"; break;
            case "barcode": case "qrcode": atual = Relatorio.codigo(el); titulo = "Conteúdo do " + Relatorio.tipoAmigavel(el); break;
            case "subreport": atual = Relatorio.expressao(el, "subreportExpression"); titulo = "Arquivo do sub-relatório"; break;
            default: return;
        }
        String novo = editar(dono, rel, Relatorio.datasetDe(el), titulo, atual, tipo.matches("barcode|qrcode") ? "java.lang.String" : null);
        if (novo == null || novo.equals(atual)) return;
        switch (tipo) {
            case "textField": rel.definirConteudo(el, novo); break;
            case "image": rel.definirExpressao(el, "imageExpression", novo); break;
            case "subreport": rel.definirExpressao(el, "subreportExpression", novo); break;
            default: rel.definirCodigo(el, novo); break;
        }
    }
}
