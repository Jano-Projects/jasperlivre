package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.util.function.DoubleConsumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/** Painel à direita: mostra e edita as propriedades do que está selecionado (relatório, seção ou elemento). */
public class PainelPropriedades extends JPanel {

    private final Designer d;
    private final Runnable configurarPagina;
    private final JPanel corpo = new JPanel(new GridBagLayout());
    private int linha;
    private boolean aplicando;

    static final String[][] ALINHAMENTOS = {{"Left", "Esquerda"}, {"Center", "Centro"}, {"Right", "Direita"}, {"Justified", "Justificado"}};
    static final String[][] VERTICAIS = {{"Top", "Topo"}, {"Middle", "Meio"}, {"Bottom", "Base"}};
    /** Formatos de número e data: {padrão, descrição}. */
    static final String[][] FORMATOS = {
        {"", "(sem formato)"}, {"#,##0.00", "Número com 2 casas: 1.234,56"}, {"#,##0", "Inteiro com milhar: 1.234"},
        {"#,##0.000", "Número com 3 casas: 1.234,567"}, {"R$ #,##0.00", "Moeda: R$ 1.234,56"}, {"0.00%", "Percentual: 12,34%"},
        {"000000", "Zeros à esquerda: 000123"}, {"dd/MM/yyyy", "Data: 30/11/2026"}, {"dd/MM/yyyy HH:mm", "Data e hora: 30/11/2026 14:05"},
        {"dd/MM/yy", "Data curta: 30/11/26"}, {"MM/yyyy", "Mês/ano: 11/2026"}, {"dd 'de' MMMM 'de' yyyy", "Por extenso: 30 de novembro de 2026"},
        {"HH:mm:ss", "Hora: 14:05:09"}};
    static final String[][] MARKUPS = {{"none", "Nenhuma (texto puro)"}, {"html", "HTML (<b>, <i>, <br>…)"},
        {"styled", "Estilizado (JasperReports)"}, {"rtf", "RTF"}};
    static final String[] FONTES = {"", "SansSerif", "Serif", "Monospaced", "DejaVu Sans", "DejaVu Serif", "DejaVu Sans Mono",
        "Arial", "Times New Roman", "Courier New"};
    static final String[][] ESCALAS = {{"RetainShape", "Manter proporção"}, {"FillFrame", "Esticar para preencher"},
        {"Clip", "Tamanho original (cortar)"}, {"RealSize", "Tamanho real"}, {"RealHeight", "Altura real"}};
    static final String[][] HALIGN = {{"Left", "Esquerda"}, {"Center", "Centro"}, {"Right", "Direita"}};
    static final String[] TIPOS_BARRAS = {"Code128", "Code128A", "Code128B", "Code128C", "EAN13", "UPCA", "Code39", "Int2of5", "Std2of5", "Codabar", "PDF417"};

    public PainelPropriedades(Designer d, Runnable configurarPagina) {
        super(new BorderLayout());
        this.d = d;
        this.configurarPagina = configurarPagina;
        corpo.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel topo = new Rolavel();
        topo.add(corpo, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(topo);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(16);
        add(sp);
        setPreferredSize(new Dimension(290, 400));
    }

    /** Reconstrói o painel (chamado ao mudar a seleção ou o relatório). */
    public void atualizar() {
        if (aplicando) return;
        corpo.removeAll();
        linha = 0;
        Relatorio rel = d.relatorio();
        if (rel == null || rel.formato7()) { titulo("Propriedades", null); dica("Nada para editar aqui."); }
        else if (d.selecionados().size() > 1) multiplos(rel, d.selecionados());
        else if (d.selecionado() != null) elemento(rel, d.selecionado());
        else if (d.bandaSelecionada() != null) banda(rel, d.bandaSelecionada());
        else relatorio(rel);
        corpo.revalidate();
        corpo.repaint();
    }

    // ------------------------------------------------------------------ telas

    private void relatorio(Relatorio rel) {
        titulo("Relatório", "pagina");
        JTextField nome = new JTextField(rel.nome());
        aoConfirmar(nome, () -> { if (!nome.getText().isBlank()) aplicar(() -> rel.renomear(nome.getText().trim())); });
        campo("Nome", nome, "Nome interno do relatório (sem espaços, de preferência).");
        secao("Página");
        texto(String.format("%s · %s", nomePapel(rel.larguraPagina(), rel.alturaPagina()), rel.paisagem() ? "Paisagem" : "Retrato"));
        texto(String.format("%.0f × %.0f mm", rel.larguraPagina() / Designer.MM, rel.alturaPagina() / Designer.MM));
        texto(String.format("Margens: %.0f · %.0f · %.0f · %.0f mm", rel.margem("left") / Designer.MM,
            rel.margem("right") / Designer.MM, rel.margem("top") / Designer.MM, rel.margem("bottom") / Designer.MM));
        texto("(esquerda · direita · superior · inferior)");
        JButton b = new JButton("Configurar página…", Icones.de("pagina", 16));
        b.addActionListener(e -> configurarPagina.run());
        largo(b);
        secao("Conteúdo");
        texto(rel.campos().size() + " campo(s)");
        texto(rel.parametros().size() + " parâmetro(s)");
        texto(rel.variaveis().size() + " variável(is)");
        texto(rel.consulta().isBlank() ? "Sem consulta SQL" : "Com consulta SQL");
        dica("Dica: clique numa seção (à esquerda da folha) ou em um elemento para editar as propriedades dele.");
    }

    private void banda(Relatorio rel, Element banda) {
        Faixa faixa = null;
        for (Faixa f : rel.faixas()) if (f.banda == banda) faixa = f;
        if (faixa == null) { relatorio(rel); return; }
        titulo(faixa.rotulo, "design");
        dica(Designer.dicaSecao(faixa.secao));
        int min = alturaMinima(banda);
        campo("Altura (mm)", mm(altura(banda), min, 2000, v -> aplicar(() -> {
            rel.antesDeAlterar("altura" + System.identityHashCode(banda));
            banda.setAttribute("height", "" + Math.max(min, pt(v)));
            rel.alterado();
        })), "A seção não pode ficar menor que o elemento mais baixo dentro dela.");
        texto(elementos(banda).size() + " elemento(s) nesta seção");
        String s = faixa.secao;
        if (!s.equals("detail") && !s.startsWith("group")) {
            JButton rem = new JButton("Remover esta seção");
            rem.addActionListener(e -> {
                if (elementos(banda).isEmpty() || JOptionPane.showConfirmDialog(this, "A seção tem elementos. Remover mesmo assim?",
                    "Remover seção", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) rel.removerSecao(s);
            });
            largo(rem);
        }
    }

    /** Vários elementos selecionados: alinhar, igualar e distribuir. */
    private void multiplos(Relatorio rel, java.util.List<Element> els) {
        titulo(els.size() + " elementos selecionados", "mesmo-tamanho");
        dica("A referência é o último elemento selecionado (contorno mais forte). Ctrl+clique ou Shift+clique acrescenta ou tira elementos.");
        secao("Alinhar");
        JPanel al = new JPanel(new GridLayout(2, 3, 6, 6));
        for (String[] a : new String[][]{{"esquerda", "al-esquerda", "Pela esquerda"}, {"centro", "al-centro", "Pelo centro"},
                                          {"direita", "al-direita", "Pela direita"}, {"topo", "al-topo", "Pelo topo"},
                                          {"meio", "al-meio", "Pelo meio"}, {"base", "al-base", "Pela base"}}) {
            JButton b = new JButton(Icones.de(a[1], 18));
            b.setToolTipText("Alinhar " + a[2].toLowerCase());
            b.addActionListener(e -> d.alinhar(a[0]));
            al.add(b);
        }
        largo(al);
        secao("Igualar e distribuir");
        JPanel ig = new JPanel(new GridLayout(0, 1, 0, 4));
        for (String[] a : new String[][]{{"largura", "Mesma largura"}, {"altura", "Mesma altura"}, {"tamanho", "Mesmo tamanho"},
                                          {"distribuirH", "Distribuir na horizontal"}, {"distribuirV", "Distribuir na vertical"}}) {
            JButton b = new JButton(a[1]);
            b.addActionListener(e -> d.alinhar(a[0]));
            ig.add(b);
        }
        largo(ig);
        boolean textos = els.stream().allMatch(Relatorio::ehTexto);
        if (textos) {
            secao("Texto (em todos)");
            JSpinner tam = new JSpinner(new SpinnerNumberModel(10, 4, 96, 1));
            tam.addChangeListener(e -> aplicar(() -> els.forEach(x -> rel.definirFonte(x, "size", "" + tam.getValue()))));
            campo("Tamanho da fonte", tam, null);
            JPanel estilos = new JPanel(new GridLayout(1, 3, 4, 0));
            for (String[] a : new String[][]{{"isBold", "<html><b>Negrito</b></html>"}, {"isItalic", "<html><i>Itálico</i></html>"}}) {
                JButton liga = new JButton(a[1]);
                liga.addActionListener(e -> aplicar(() -> {
                    boolean todos = els.stream().allMatch(x -> fonte(x) != null && "true".equals(fonte(x).getAttribute(a[0])));
                    els.forEach(x -> rel.definirFonte(x, a[0], todos ? null : "true"));
                }));
                estilos.add(liga);
            }
            largo(estilos);
        }
        secao("Ações");
        JPanel acoes = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton dup = new JButton("Duplicar"), exc = new JButton("Excluir");
        dup.addActionListener(e -> d.duplicarSelecionados());
        exc.addActionListener(e -> d.excluirSelecionados());
        acoes.add(dup); acoes.add(exc);
        largo(acoes);
    }

    private void elemento(Relatorio rel, Element el) {
        String tipo = tipo(el);
        titulo(tipoAmigavel(el), iconeDe(el));
        Element re = reportElement(el);
        if (ehTexto(el)) {
            boolean campo = tipo.equals("textField");
            if (campo) expressaoComAssistente("Expressão", conteudo(el), v -> rel.definirConteudo(el, v), "Expressão do campo",
                "Ex.: $F{NOME} (campo), $P{EMPRESA} (parâmetro), \"Total: \" + $V{TOTAL}. O botão fx abre o assistente.");
            else {
                JTextArea ta = new JTextArea(conteudo(el), 3, 20);
                ta.setLineWrap(true);
                ta.addFocusListener(new FocusAdapter() {
                    @Override public void focusLost(FocusEvent e) { if (!ta.getText().equals(conteudo(el))) aplicar(() -> rel.definirConteudo(el, ta.getText())); }
                });
                JScrollPane spTa = new JScrollPane(ta);
                spTa.setPreferredSize(new Dimension(100, 72));
                spTa.setMinimumSize(new Dimension(50, 72));
                campo("Texto", spTa, "Texto impresso exatamente como digitado (ou formatado, se a formatação for HTML).");
            }
            campo("Formatação do texto", combo(MARKUPS, markup(el), v -> rel.definirMarkup(el, v)),
                "HTML: o JasperReports interpreta <b>, <i>, <u>, <br>, <font>, listas e links. Sem formatação, as tags saem como texto.");
            if (campo) {
                JComboBox<String> padrao = new JComboBox<>();
                padrao.setEditable(true);
                for (String[] f : FORMATOS) padrao.addItem(f[0]);
                padrao.setRenderer(new DefaultListCellRenderer() {
                    @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                        super.getListCellRendererComponent(l, v, i, s, f);
                        for (String[] fm : FORMATOS) if (fm[0].equals(v)) setText(fm[0].isEmpty() ? fm[1] : "<html>" + fm[0] + " <font color='"
                            + Tema.hex(Tema.textoSecundario()) + "'>" + fm[1].substring(fm[1].indexOf(':') + 1) + "</font></html>");
                        return this;
                    }
                });
                padrao.setSelectedItem(el.getAttribute("pattern"));
                padrao.addActionListener(e -> aplicar(() -> rel.definirAtributo(el, "pattern", (String) padrao.getSelectedItem(), null)));
                campo("Formato", padrao, "Máscara de número ou data. Para CNPJ, CPF e CEP, use as máscaras do assistente (fx).");
            }
        }
        switch (tipo) {
            case "image": {
                secao("Imagem");
                expressaoComAssistente("Arquivo da imagem", expressao(el, "imageExpression"),
                    v -> rel.definirExpressao(el, "imageExpression", v), "Expressão da imagem (caminho do arquivo)",
                    "Ex.: \"logo.png\" (na mesma pasta do relatório) ou $P{LOGO}. No designer, a imagem aparece se o arquivo estiver na pasta do relatório.");
                campo("Ajuste", combo(ESCALAS, el.getAttribute("scaleImage").isEmpty() ? "RetainShape" : el.getAttribute("scaleImage"),
                    v -> rel.definirAtributo(el, "scaleImage", v, null)), null);
                JPanel al = new JPanel(new GridLayout(1, 2, 6, 0));
                al.add(combo(HALIGN, el.getAttribute("hAlign").isEmpty() ? "Left" : el.getAttribute("hAlign"), v -> rel.definirAtributo(el, "hAlign", v, null)));
                al.add(combo(VERTICAIS, el.getAttribute("vAlign").isEmpty() ? "Top" : el.getAttribute("vAlign"), v -> rel.definirAtributo(el, "vAlign", v, null)));
                campo("Alinhamento (horizontal · vertical)", al, null);
                break;
            }
            case "barcode": {
                secao("Código de barras");
                expressaoComAssistente("Conteúdo", codigo(el), v -> rel.definirCodigo(el, v), "Conteúdo do código de barras",
                    "Ex.: $F{CHAVE_ACESSO} para a chave da NF-e no DANFE (Code128C).");
                Element comp = componente(el);
                if (comp != null && comp.getTagName().endsWith("barbecue")) {
                    JComboBox<String> t = new JComboBox<>(TIPOS_BARRAS);
                    t.setEditable(true);
                    t.setSelectedItem(comp.getAttribute("type"));
                    t.addActionListener(e -> aplicar(() -> rel.definirAtributo(comp, "type", (String) t.getSelectedItem(), null)));
                    campo("Tipo", t, "Code128C é o usado na chave de acesso do DANFE.");
                    largo(caixa("Mostrar o texto abaixo das barras", "true".equals(comp.getAttribute("drawText")),
                        v -> rel.definirAtributo(comp, "drawText", v ? "true" : "false", null)));
                } else texto("Tipo: " + (comp == null ? "?" : comp.getTagName()) + " (Barcode4J)");
                dica("O desenho no designer é ilustrativo: as barras de verdade são geradas na impressão, a partir do conteúdo.");
                break;
            }
            case "qrcode": {
                secao("QR Code");
                expressaoComAssistente("Conteúdo", codigo(el), v -> rel.definirCodigo(el, v), "Conteúdo do QR Code",
                    "Ex.: $F{URL_CONSULTA} para o QR Code da NFC-e.");
                Element comp = componente(el);
                campo("Correção de erros", combo(new String[][]{{"L", "Baixa (L, 7%)"}, {"M", "Média (M, 15%)"}, {"Q", "Alta (Q, 25%)"}, {"H", "Máxima (H, 30%)"}},
                    comp.getAttribute("errorCorrectionLevel").isEmpty() ? "M" : comp.getAttribute("errorCorrectionLevel"),
                    v -> rel.definirAtributo(comp, "errorCorrectionLevel", v, null)), "Quanto maior, mais o código resiste a sujeira e dobras, e mais denso fica.");
                break;
            }
            case "break":
                secao("Quebra");
                campo("Tipo", combo(new String[][]{{"Page", "Quebra de página"}, {"Column", "Quebra de coluna"}},
                    el.getAttribute("type").isEmpty() ? "Page" : el.getAttribute("type"), v -> rel.definirAtributo(el, "type", v, null)),
                    "A partir deste ponto, o relatório continua na próxima página (ou coluna).");
                break;
            case "rectangle": case "ellipse": case "line": {
                secao("Linha");
                Element pen = filho(filho(el, "graphicElement"), "pen");
                double atual = 1;
                try { if (pen != null && !pen.getAttribute("lineWidth").isEmpty()) atual = Double.parseDouble(pen.getAttribute("lineWidth")); } catch (Exception ignorado) { }
                JSpinner esp = new JSpinner(new SpinnerNumberModel(atual, 0.0, 20.0, 0.25));
                esp.addChangeListener(e -> aplicar(() -> rel.definirEspessura(el, ((Number) esp.getValue()).doubleValue())));
                campo("Espessura (pt)", esp, null);
                if (tipo.equals("rectangle")) {
                    JSpinner raio = new JSpinner(new SpinnerNumberModel(num(el, "radius", 0), 0, 100, 1));
                    raio.addChangeListener(e -> aplicar(() -> rel.definirAtributo(el, "radius", ((Integer) raio.getValue()) == 0 ? null : "" + raio.getValue(), "raio" + System.identityHashCode(el))));
                    campo("Cantos arredondados (pt)", raio, null);
                }
                break;
            }
            case "frame":
                dica("Arraste elementos para dentro da moldura para movê-los juntos. A moldura cresce para caber o que está dentro.");
                break;
            default: break;
        }
        if (tipo.equals("subreport")) subrelatorio(rel, el);

        secao("Posição e tamanho (mm)");
        JPanel pos = new JPanel(new GridLayout(2, 2, 8, 4));
        for (String[] a : new String[][]{{"x", "X"}, {"y", "Y"}, {"width", "Largura"}, {"height", "Altura"}}) {
            String at = a[0];
            int minimo = at.equals("width") || (at.equals("height") && !el.getTagName().equals("line")) ? 1 : 0;
            JPanel celula = new JPanel(new BorderLayout(6, 0));
            celula.add(rotuloPequeno(a[1]), BorderLayout.WEST);
            celula.add(mm(num(re, at, 0), minimo, 3000, v -> aplicar(() -> {
                rel.antesDeAlterar(at + System.identityHashCode(el));
                re.setAttribute(at, "" + Math.max(minimo, pt(v)));
                ajustarContainers((Element) el.getParentNode());
                rel.alterado();
            })));
            ((JLabel) celula.getComponent(0)).setPreferredSize(new Dimension(44, 10));
            pos.add(celula);
        }
        largo(pos);

        if (ehTexto(el)) {
            secao("Fonte");
            Element f = fonte(el);
            JComboBox<String> nome = new JComboBox<>(FONTES);
            nome.setEditable(true);
            nome.setSelectedItem(f == null ? "" : f.getAttribute("fontName"));
            nome.addActionListener(e -> aplicar(() -> {
                String v = (String) nome.getSelectedItem();
                rel.definirFonte(el, "fontName", v == null || v.isBlank() ? null : v.trim());
            }));
            campo("Nome da fonte", nome, "Vazio = fonte padrão do JasperReports. A fonte precisa existir no computador que imprime (ou numa extensão de fontes).");
            JSpinner tam = new JSpinner(new SpinnerNumberModel(f != null && !f.getAttribute("size").isEmpty()
                ? (int) Float.parseFloat(f.getAttribute("size")) : 10, 4, 96, 1));
            tam.setPreferredSize(new Dimension(70, tam.getPreferredSize().height));
            tam.addChangeListener(e -> aplicar(() -> rel.definirFonte(el, "size", "" + tam.getValue())));
            campo("Tamanho", tam, null);
            JPanel estilos = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            estilos.add(alternar("<html><b>N</b></html>", "Negrito", f, "isBold", rel, el));
            estilos.add(alternar("<html><i>I</i></html>", "Itálico", f, "isItalic", rel, el));
            estilos.add(alternar("<html><u>S</u></html>", "Sublinhado", f, "isUnderline", rel, el));
            estilos.add(alternar("<html><s>T</s></html>", "Tachado", f, "isStrikeThrough", rel, el));
            campo("Estilo", estilos, null);
            Element te = filho(el, "textElement");
            campo("Alinhamento", combo(ALINHAMENTOS, te == null ? "Left" : te.getAttribute("textAlignment"), v -> rel.definirAlinhamento(el, v)), null);
            campo("Vertical", combo(VERTICAIS, te == null ? "Top" : te.getAttribute("verticalAlignment"), v -> {
                rel.antesDeAlterar(null); rel.textElement(el, true).setAttribute("verticalAlignment", v); rel.alterado();
            }), null);
            if (tipo.equals("textField")) {
                largo(caixa("Esticar se o texto não couber", "StretchHeight".equals(el.getAttribute("textAdjust")),
                    v -> rel.definirAtributo(el, "textAdjust", v ? "StretchHeight" : null, null)));
                largo(caixa("Em branco quando nulo", "true".equals(el.getAttribute("isBlankWhenNull")),
                    v -> rel.definirAtributo(el, "isBlankWhenNull", v ? "true" : null, null)));
            }
        }

        if (!tipo.equals("break")) {
            secao("Aparência");
            JPanel cores = new JPanel(new GridLayout(1, 2, 6, 0));
            cores.add(botaoCor("Cor", re, "forecolor", Color.BLACK, rel));
            cores.add(botaoCor("Fundo", re, "backcolor", Color.WHITE, rel));
            largo(cores);
            largo(caixa("Fundo preenchido", "Opaque".equals(re.getAttribute("mode")),
                v -> rel.definirAtributo(re, "mode", v ? "Opaque" : null, null)));
            if (!tipo.equals("line") && !tipo.equals("rectangle") && !tipo.equals("ellipse"))
                largo(caixa("Borda", temBorda(el), v -> rel.definirBorda(el, v)));
        }

        secao("Exibição");
        expressaoComAssistente("Imprimir quando", imprimirQuando(el), v -> rel.definirImprimirQuando(el, v), "Imprimir quando (condição)",
            "Condição para o elemento aparecer. Vazio = sempre. Ex.: $F{DESCONTO} != null");

        secao("Ações");
        JPanel acoes = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton dup = new JButton("Duplicar"), exc = new JButton("Excluir");
        dup.addActionListener(e -> d.duplicarSelecionados());
        exc.addActionListener(e -> d.excluirSelecionados());
        acoes.add(dup); acoes.add(exc);
        largo(acoes);
        dica("Arraste para mover, use as alças para redimensionar. Setas movem 1 pt (Shift: 10). Dois cliques editam o conteúdo.");
    }

    /** Campo de expressão com o botão fx, que abre o assistente. Aplica ao sair do campo. */
    private void expressaoComAssistente(String rotulo, String atual, java.util.function.Consumer<String> aplicarValor, String tituloAssistente, String ajuda) {
        JTextArea ta = new JTextArea(atual, 2, 20);
        ta.setLineWrap(true);
        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        ta.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { if (!ta.getText().trim().equals(atual.trim())) aplicar(() -> aplicarValor.accept(ta.getText().trim())); }
        });
        JScrollPane sp = new JScrollPane(ta);
        sp.setPreferredSize(new Dimension(100, 56));
        sp.setMinimumSize(new Dimension(50, 56));
        JButton fx = new JButton(Icones.de("expressao", 16));
        fx.setToolTipText("Abrir o assistente de expressões");
        fx.addActionListener(e -> {
            String novo = DialogoExpressao.editar(this, d.relatorio(), tituloAssistente, ta.getText());
            if (novo != null && !novo.equals(atual)) aplicar(() -> aplicarValor.accept(novo));
            atualizar();
        });
        JPanel linhaExpr = new JPanel(new BorderLayout(4, 0));
        linhaExpr.add(sp);
        linhaExpr.add(fx, BorderLayout.EAST);
        campo(rotulo, linhaExpr, ajuda);
    }

    private void subrelatorio(Relatorio rel, Element el) {
        secao("Sub-relatório");
        String arq = arquivoSubrelatorio(el);
        JLabel nome = new JLabel(arq != null ? arq : "(nome definido por expressão)");
        nome.setFont(nome.getFont().deriveFont(Font.BOLD, 13f));
        nome.setIcon(Icones.de("pagina", 16));
        campo("Arquivo usado", nome, "Arquivo .jasper que o sistema carrega na hora de imprimir");
        JButton abrir = new JButton("Abrir sub-relatório…", Icones.de("abrir", 16));
        abrir.setToolTipText("Abre o .jrxml do sub-relatório numa janela nova (dois cliques na caixa fazem o mesmo)");
        abrir.addActionListener(e -> d.aoAbrirSubrelatorio.accept(el));
        largo(abrir);

        expressaoComAssistente("Expressão do arquivo", expressao(el, "subreportExpression"),
            v -> rel.definirExpressao(el, "subreportExpression", v), "Arquivo do sub-relatório",
            "Ex.: $P{SUBREPORT_DIR} + \"itens.jasper\". O sistema procura o .jasper nesse caminho.");

        String[] origem = origemSubrelatorio(el);
        if (origem != null) {
            JLabel o = new JLabel("<html><div style='width:190px'>" + origem[0] + ": <code>" + html(origem[1]) + "</code></div></html>");
            campo("Dados", o, origem[0].equals("Conexão")
                ? "O sub-relatório roda a própria consulta SQL, usando esta conexão"
                : "O sub-relatório recebe os dados prontos desta expressão");
        }
        java.util.List<String[]> params = parametrosSubrelatorio(el);
        StringBuilder sb = new StringBuilder("<html><div style='width:190px'>");
        if (params.isEmpty()) sb.append("<i>nenhum</i>");
        for (String[] p : params) sb.append("<b>").append(html(p[0])).append("</b> = <code>").append(html(p[1])).append("</code><br>");
        campo("Parâmetros passados (" + params.size() + ")", new JLabel(sb.append("</div></html>").toString()),
            "Valores que o relatório principal envia ao sub-relatório.");
        JPanel bp = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton mais = new JButton("+ Parâmetro"), menos = new JButton("Remover…");
        mais.addActionListener(e -> {
            String nomeP = JOptionPane.showInputDialog(this, "Nome do parâmetro no sub-relatório:");
            if (nomeP == null || !nomeP.trim().matches("[A-Za-z_][A-Za-z0-9_]*")) return;
            String expr = DialogoExpressao.editar(this, rel, "Valor do parâmetro " + nomeP.trim(), "");
            if (expr != null) aplicar(() -> rel.novoParametroSubrelatorio(el, nomeP.trim(), expr));
            atualizar();
        });
        menos.setEnabled(!params.isEmpty());
        menos.addActionListener(e -> {
            Object escolhido = JOptionPane.showInputDialog(this, "Parâmetro a remover:", "Remover parâmetro", JOptionPane.PLAIN_MESSAGE, null,
                params.stream().map(p -> p[0]).toArray(), null);
            if (escolhido != null) aplicar(() -> rel.removerParametroSubrelatorio(el, escolhido.toString()));
            atualizar();
        });
        bp.add(mais); bp.add(menos);
        largo(bp);
    }

    private static String html(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    // ------------------------------------------------------------------ componentes

    private void aplicar(Runnable r) {
        aplicando = true;
        try { r.run(); } finally { aplicando = false; }
        d.atualizar();
    }

    private void titulo(String s, String icone) {
        JLabel l = new JLabel(s, icone == null ? null : Icones.de(icone, 18), SwingConstants.LEFT);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 15f));
        l.setBorder(new EmptyBorder(0, 0, 8, 0));
        largo(l);
    }

    private void secao(String s) {
        JLabel l = new JLabel(s.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 10.5f));
        l.setForeground(Tema.textoSecundario());
        l.setBorder(BorderFactory.createCompoundBorder(new EmptyBorder(12, 0, 4, 0),
            BorderFactory.createMatteBorder(0, 0, 1, 0, Tema.linha())));
        largo(l);
    }

    private void texto(String s) { largo(new JLabel("<html><div style='width:190px'>" + s + "</div></html>")); }

    private void dica(String s) {
        JLabel l = new JLabel("<html><div style='width:190px'>" + s + "</div></html>");
        l.setForeground(Tema.textoSecundario());
        l.setFont(l.getFont().deriveFont(11.5f));
        l.setBorder(new EmptyBorder(6, 0, 6, 0));
        largo(l);
    }

    private static JLabel rotuloPequeno(String s) {
        JLabel l = new JLabel(s);
        l.setFont(l.getFont().deriveFont(10.5f));
        l.setForeground(Tema.textoSecundario());
        return l;
    }

    private void campo(String rotulo, JComponent c, String ajuda) {
        JLabel l = new JLabel(rotulo);
        l.setBorder(new EmptyBorder(6, 0, 2, 0));
        largo(l);
        if (ajuda != null) c.setToolTipText(ajuda);
        largo(c);
    }

    private void largo(JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.gridy = linha++; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(1, 0, 1, 0);
        corpo.add(c, g);
    }

    private static int pt(double mm) { return (int) Math.round(mm * Designer.MM); }

    private JSpinner mm(int pontos, int minPt, int maxPt, DoubleConsumer aoMudar) {
        double v = Math.round(pontos / Designer.MM * 10) / 10.0;
        JSpinner s = new JSpinner(new SpinnerNumberModel(v, Math.min(v, minPt / Designer.MM), maxPt / Designer.MM, 0.5));
        s.setEditor(new JSpinner.NumberEditor(s, "0.0"));
        s.setPreferredSize(new Dimension(66, s.getPreferredSize().height));
        s.addChangeListener(e -> aoMudar.accept(((Number) s.getValue()).doubleValue()));
        return s;
    }

    private void aoConfirmar(JTextField t, Runnable r) {
        t.addActionListener(e -> r.run());
        t.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { r.run(); } });
    }

    private JToggleButton alternar(String rotulo, String dica, Element fonte, String attr, Relatorio rel, Element el) {
        JToggleButton b = new JToggleButton(rotulo, fonte != null && "true".equals(fonte.getAttribute(attr)));
        b.setToolTipText(dica);
        b.setMargin(new Insets(2, 10, 2, 10));
        b.addActionListener(e -> aplicar(() -> rel.definirFonte(el, attr, b.isSelected() ? "true" : null)));
        return b;
    }

    private JComboBox<String> combo(String[][] opcoes, String atual, java.util.function.Consumer<String> aoMudar) {
        JComboBox<String> c = new JComboBox<>();
        int sel = 0;
        for (int i = 0; i < opcoes.length; i++) { c.addItem(opcoes[i][1]); if (opcoes[i][0].equals(atual)) sel = i; }
        c.setSelectedIndex(sel);
        c.addActionListener(e -> aplicar(() -> aoMudar.accept(opcoes[c.getSelectedIndex()][0])));
        return c;
    }

    private JCheckBox caixa(String rotulo, boolean valor, java.util.function.Consumer<Boolean> aoMudar) {
        JCheckBox c = new JCheckBox(rotulo, valor);
        c.addActionListener(e -> aplicar(() -> aoMudar.accept(c.isSelected())));
        return c;
    }

    private JButton botaoCor(String rotulo, Element re, String attr, Color padrao, Relatorio rel) {
        Color atual;
        try { atual = re.getAttribute(attr).isEmpty() ? padrao : Color.decode(re.getAttribute(attr)); } catch (Exception e) { atual = padrao; }
        Color inicial = atual;
        JButton b = new JButton(rotulo, new Icon() {
            public int getIconWidth() { return 14; }
            public int getIconHeight() { return 14; }
            public void paintIcon(Component c, Graphics g, int x, int y) { g.setColor(inicial); g.fillRect(x, y, 14, 14); g.setColor(Color.GRAY); g.drawRect(x, y, 13, 13); }
        });
        b.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, rotulo, inicial);
            if (c != null) aplicar(() -> rel.definirAtributo(re, attr, String.format("#%06X", c.getRGB() & 0xFFFFFF), null));
            atualizar();
        });
        return b;
    }

    private static String iconeDe(Element el) {
        switch (tipo(el)) {
            case "staticText": return "texto";
            case "textField": return "campo";
            case "line": return "linha";
            case "ellipse": return "elipse";
            case "image": return "imagem";
            case "frame": return "moldura";
            case "subreport": return "subrelatorio";
            case "break": return "quebra";
            case "barcode": return "codigobarras";
            case "qrcode": return "qrcode";
            default: return "retangulo";
        }
    }

    /** Conteúdo que acompanha a largura do painel (sem rolagem horizontal). */
    private static final class Rolavel extends JPanel implements Scrollable {
        Rolavel() { super(new BorderLayout()); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    static String nomePapel(int w, int h) {
        int a = Math.min(w, h), b = Math.max(w, h);
        for (Object[] p : DialogoPagina.PAPEIS) if (Math.abs((int) p[1] - a) <= 2 && Math.abs((int) p[2] - b) <= 2) return (String) p[0];
        return "Personalizado";
    }
}
