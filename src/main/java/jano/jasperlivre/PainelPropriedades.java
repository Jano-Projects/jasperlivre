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
    /** Elemento em edição: as expressões do painel são avaliadas no conjunto de dados dele. */
    private Element contexto;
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
    static final String[][] POSICOES = {{"FixRelativeToTop", "Fixa (padrão)"}, {"Float", "Desce junto com o que estica acima"},
        {"FixRelativeToBottom", "Presa à base da seção"}};
    static final String[][] ESTICAR = {{"NoStretch", "Altura fixa (padrão)"}, {"RelativeToTallestObject", "Acompanha o elemento mais alto"},
        {"ContainerHeight", "Acompanha a altura da seção ou moldura"}, {"ContainerBottom", "Vai até a base da seção ou moldura"}};
    static final String[][] AJUSTE_TEXTO = {{"CutText", "Cortar o que não couber (padrão)"}, {"StretchHeight", "Esticar a altura"},
        {"ScaleFont", "Diminuir a fonte para caber"}};
    static final String[][] AVALIAR = {{"Now", "Agora (padrão)"}, {"Report", "No fim do relatório"}, {"Page", "No fim da página"},
        {"Column", "No fim da coluna"}, {"Group", "No fim do grupo…"}, {"Band", "Junto com a seção"}, {"Auto", "Automático (cada variável no seu momento)"}};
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
        contexto = null;
        Relatorio rel = d.relatorio();
        if (rel == null || rel.soXml() != null) { titulo("Propriedades", null); dica("Nada para editar aqui."); }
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
        secao("Impressão");
        campo("Quando a consulta não traz dados", combo(SEM_DADOS, rel.raiz().getAttribute("whenNoDataType").isEmpty() ? "NoPages"
            : rel.raiz().getAttribute("whenNoDataType"), v -> {
                rel.definirAtributo(rel.raiz(), "whenNoDataType", v.equals("NoPages") ? null : v, null);
                if (v.equals("NoDataSection") && !rel.temSecao("noData")) rel.criarSecao("noData", 30);
            }), "O padrão do JasperReports é não gerar nenhuma página, e o sistema pode mostrar um relatório vazio sem aviso.");
        for (String[] o : new String[][]{{"isTitleNewPage", "Título numa página separada"}, {"isSummaryNewPage", "Resumo começa numa página nova"},
                {"isSummaryWithPageHeaderAndFooter", "Resumo com cabeçalho e rodapé da página"},
                {"isFloatColumnFooter", "Rodapé da coluna logo abaixo do último detalhe"},
                {"isIgnorePagination", "Uma página contínua, sem quebras (bom para Excel)"}})
            largo(caixa(o[1], "true".equals(rel.raiz().getAttribute(o[0])), v -> rel.definirAtributo(rel.raiz(), o[0], v ? "true" : null, null)));
        secao("Colunas");
        int nCol = Math.max(1, num(rel.raiz(), "columnCount", 1));
        JSpinner colunas = new JSpinner(new SpinnerNumberModel(nCol, 1, 20, 1));
        JSpinner espaco = mm(num(rel.raiz(), "columnSpacing", 0), 0, 500, v -> { });
        JCheckBox horizontal = new JCheckBox("Preencher na horizontal (lado a lado)", "Horizontal".equals(rel.raiz().getAttribute("printOrder")));
        Runnable aplicarColunas = () -> aplicar(() -> rel.definirColunas((Integer) colunas.getValue(), pt(((Number) espaco.getValue()).doubleValue()), horizontal.isSelected()));
        colunas.addChangeListener(e -> aplicarColunas.run());
        espaco.addChangeListener(e -> aplicarColunas.run());
        horizontal.addActionListener(e -> aplicarColunas.run());
        JPanel col = new JPanel(new GridLayout(1, 2, 8, 0));
        JPanel c1 = new JPanel(new BorderLayout(4, 0)); c1.add(rotuloPequeno("Quantas"), BorderLayout.WEST); c1.add(colunas);
        JPanel c2 = new JPanel(new BorderLayout(4, 0)); c2.add(rotuloPequeno("Espaço mm"), BorderLayout.WEST); c2.add(espaco);
        col.add(c1); col.add(c2);
        campo("Colunas na página", col, "Para etiquetas ou listas em várias colunas. A largura de cada coluna é calculada sozinha.");
        largo(horizontal);
        if (nCol > 1) texto(String.format("Cada coluna: %.1f mm", rel.larguraColuna() / Designer.MM));
        secao("Java (imports)");
        JTextArea imps = new JTextArea(String.join("\n", rel.importacoes()), 3, 20);
        imps.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        imps.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                java.util.List<String> novos = java.util.Arrays.asList(imps.getText().split("\\s*\\n\\s*"));
                if (!String.join("\n", novos).trim().equals(String.join("\n", rel.importacoes()).trim())) aplicar(() -> rel.definirImportacoes(novos));
            }
        });
        JScrollPane spImps = new JScrollPane(imps);
        spImps.setPreferredSize(new Dimension(100, 60));
        campo("Um por linha", spImps, "Ex.: java.text.NumberFormat. Permite usar a classe nas expressões sem o nome completo.");
        secao("Conteúdo");
        texto(rel.campos().size() + " campo(s)");
        texto(rel.parametros().size() + " parâmetro(s)");
        texto(rel.variaveis().size() + " variável(is)");
        texto(rel.grupos().size() + " grupo(s) · " + rel.estilos().size() + " estilo(s)");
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
        secao("Estilo (em todos)");
        largo(comboEstilo(rel, els));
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
        contexto = el;
        String tipo = tipo(el);
        titulo(tipoAmigavel(el), iconeDe(el));
        Element re = reportElement(el);
        if (Formato7.ehReservado(el))
            dica("Elemento do formato do JasperReports 7 que o editor visual ainda não detalha: mova e redimensione aqui no designer, e edite o conteúdo pela aba XML. Ele é gravado de volta sem perder nada.");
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
                    "Ex.: $F{CHAVE_ACESSO} para a chave da NF-e no DANFE (Code128C). Precisa ser texto (String).", "java.lang.String");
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
                    "Ex.: $F{URL_CONSULTA} para o QR Code da NFC-e. Precisa ser texto (String).", "java.lang.String");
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
            case "list": lista(rel, el); break;
            case "table": tabela(rel, el); break;
            case "chart": grafico(rel, el); break;
            case "crosstab": cruzada(rel, el); break;
            default: break;
        }
        if (tipo.equals("subreport")) subrelatorio(rel, el);

        secao("Posição e tamanho (mm)");
        JPanel pos = new JPanel(new GridLayout(4, 1, 0, 4));
        for (String[] a : new String[][]{{"x", "X"}, {"y", "Y"}, {"width", "Largura"}, {"height", "Altura"}}) {
            String at = a[0];
            int minimo = at.equals("width") || (at.equals("height") && !el.getTagName().equals("line")) ? 1 : 0;
            JPanel celula = new JPanel(new BorderLayout(6, 0));
            celula.add(rotuloPequeno(a[1]), BorderLayout.WEST);
            celula.add(mm(num(re, at, 0), minimo, 3000, v -> aplicar(() -> {
                rel.antesDeAlterar(at + System.identityHashCode(el));
                re.setAttribute(at, "" + Math.max(minimo, pt(v)));
                sincronizarLista(el);
                ajustarContainers((Element) el.getParentNode());
                rel.alterado();
            })));
            ((JLabel) celula.getComponent(0)).setPreferredSize(new Dimension(70, 10));
            pos.add(celula);
        }
        largo(pos);

        if (ehTexto(el)) {
            secao("Fonte");
            JComboBox<String> nome = new JComboBox<>(FONTES);
            nome.setEditable(true);
            nome.setSelectedItem(efetivo(el, "fontName"));
            nome.addActionListener(e -> aplicar(() -> {
                String v = (String) nome.getSelectedItem();
                rel.definirFonte(el, "fontName", v == null || v.isBlank() ? null : v.trim());
            }));
            campo("Nome da fonte", nome, "Vazio = fonte padrão do JasperReports. A fonte precisa existir no computador que imprime (ou numa extensão de fontes).");
            int tamAtual = 10;
            try { if (!efetivo(el, "size").isEmpty()) tamAtual = (int) Float.parseFloat(efetivo(el, "size")); } catch (NumberFormatException ignorado) { }
            JSpinner tam = new JSpinner(new SpinnerNumberModel(tamAtual, 4, 96, 1));
            tam.setPreferredSize(new Dimension(70, tam.getPreferredSize().height));
            tam.addChangeListener(e -> aplicar(() -> rel.definirFonte(el, "size", "" + tam.getValue())));
            campo("Tamanho", tam, null);
            JPanel estilos = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            estilos.add(alternar("<html><b>N</b></html>", "Negrito", "isBold", rel, el));
            estilos.add(alternar("<html><i>I</i></html>", "Itálico", "isItalic", rel, el));
            estilos.add(alternar("<html><u>S</u></html>", "Sublinhado", "isUnderline", rel, el));
            estilos.add(alternar("<html><s>T</s></html>", "Tachado", "isStrikeThrough", rel, el));
            campo("Estilo", estilos, null);
            campo("Alinhamento", combo(ALINHAMENTOS, efetivo(el, "textAlignment"), v -> rel.definirAlinhamento(el, v)), null);
            campo("Vertical", combo(VERTICAIS, efetivo(el, "verticalAlignment"), v -> {
                rel.antesDeAlterar(null); rel.textElement(el, true).setAttribute("verticalAlignment", v); rel.alterado();
            }), null);
            if (tipo.equals("textField")) {
                String ajuste = !el.getAttribute("textAdjust").isEmpty() ? el.getAttribute("textAdjust")
                    : "true".equals(el.getAttribute("isStretchWithOverflow")) ? "StretchHeight" : "CutText";
                campo("Texto maior que a caixa", combo(AJUSTE_TEXTO, ajuste, v -> {
                    rel.antesDeAlterar(null);
                    el.removeAttribute("isStretchWithOverflow");
                    if (v.equals("CutText")) el.removeAttribute("textAdjust"); else el.setAttribute("textAdjust", v);
                    rel.alterado();
                }), "Esticar: descrições longas quebram linha e a seção cresce na impressão. Use com \"Desce junto\" nos elementos de baixo.");
                largo(caixa("Em branco quando nulo", "true".equals(el.getAttribute("isBlankWhenNull")),
                    v -> rel.definirAtributo(el, "isBlankWhenNull", v ? "true" : null, null)));
                avaliar(rel, el);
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

        if (!tipo.equals("break")) {
            secao("Estilo");
            largo(comboEstilo(rel, java.util.List.of(el)));
        }

        if (!tipo.equals("break")) {
            secao("Na impressão");
            campo("Posição", combo(POSICOES, re.getAttribute("positionType").isEmpty() ? "FixRelativeToTop" : re.getAttribute("positionType"),
                v -> rel.definirAtributo(re, "positionType", v.equals("FixRelativeToTop") ? null : v, null)),
                "\"Desce junto\": quando um campo acima estica (descrição longa), este elemento desce junto em vez de ficar por baixo.");
            campo("Altura", combo(ESTICAR, re.getAttribute("stretchType").isEmpty() ? "NoStretch" : re.getAttribute("stretchType"),
                v -> rel.definirAtributo(re, "stretchType", v.equals("NoStretch") ? null : v, null)),
                "Para linhas e retângulos de grade acompanharem um campo que estica.");
            largo(caixa("Remover o espaço quando estiver vazio", "true".equals(re.getAttribute("isRemoveLineWhenBlank")),
                v -> rel.definirAtributo(re, "isRemoveLineWhenBlank", v ? "true" : null, null)));
            largo(caixa("Repetir valores iguais da linha anterior", !"false".equals(re.getAttribute("isPrintRepeatedValues")),
                v -> rel.definirAtributo(re, "isPrintRepeatedValues", v ? null : "false", null)));
        }

        secao("Exibição");
        expressaoComAssistente("Imprimir quando", imprimirQuando(el), v -> rel.definirImprimirQuando(el, v), "Imprimir quando (condição)",
            "Condição para o elemento aparecer. Vazio = sempre. Ex.: $F{DESCONTO} != null", "java.lang.Boolean");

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
        expressaoComAssistente(rotulo, atual, aplicarValor, tituloAssistente, ajuda, null);
    }

    private void expressaoComAssistente(String rotulo, String atual, java.util.function.Consumer<String> aplicarValor, String tituloAssistente, String ajuda, String tipo) {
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
            String novo = DialogoExpressao.editar(this, d.relatorio(), contexto == null ? null : datasetDe(contexto), tituloAssistente, ta.getText(), tipo);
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
        Relatorio filho = rel.subrelatorio(el);
        java.nio.file.Path jrxml = rel.jrxmlDoSubrelatorio(el);
        if (jrxml != null) dica("Desenho lido de " + jrxml.getFileName() + " (na mesma pasta). Ele aparece dentro da caixa; para mudar, abra o sub-relatório.");
        else if (arq != null && rel.pasta() != null) {
            dica("Não encontrei " + arq.replaceAll("(?i)\\.jasper$", "") + ".jrxml na pasta do relatório.");
            JButton criar = new JButton("Criar o .jrxml…", Icones.de("novo", 16));
            criar.setToolTipText("Cria o sub-relatório na mesma pasta, na largura da caixa e com os parâmetros que ela já passa");
            criar.addActionListener(e -> {
                try {
                    java.nio.file.Path p = rel.criarArquivoDoSubrelatorio(el);
                    rel.alterado();
                    if (JOptionPane.showConfirmDialog(this, "Criado: " + p.getFileName() + "\n\nAbrir agora numa janela nova?", "Sub-relatório",
                        JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) d.aoAbrirSubrelatorio.accept(el);
                } catch (Exception ex) { JOptionPane.showMessageDialog(this, ex.getMessage(), "Sub-relatório", JOptionPane.WARNING_MESSAGE); }
                atualizar();
            });
            largo(criar);
        } else if (rel.pasta() == null) dica("Salve o relatório para o JasperLivre achar o sub-relatório na mesma pasta.");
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
        java.util.Set<String> declarados = new java.util.LinkedHashSet<>();
        if (filho != null) for (Element p : filho.parametros()) declarados.add(p.getAttribute("name"));
        StringBuilder sb = new StringBuilder("<html><div style='width:190px'>");
        if (params.isEmpty()) sb.append("<i>nenhum</i>");
        java.util.Set<String> passados = new java.util.HashSet<>();
        for (String[] p : params) {
            passados.add(p[0]);
            boolean falta = filho != null && !declarados.contains(p[0]);
            sb.append(falta ? "<font color='#B9770E'>⚠ " : "").append("<b>").append(html(p[0])).append("</b> = <code>").append(html(p[1])).append("</code>")
              .append(falta ? " (o sub-relatório não tem)</font>" : "").append("<br>");
        }
        java.util.List<String> semValor = new java.util.ArrayList<>();
        if (filho != null) for (Element p : filho.parametros())
            if (!passados.contains(p.getAttribute("name")) && !p.getAttribute("name").equals("SUBREPORT_DIR")) semValor.add(p.getAttribute("name"));
        if (!semValor.isEmpty()) sb.append("<font color='").append(Tema.hex(Tema.textoSecundario())).append("'>Não recebem: ").append(html(String.join(", ", semValor))).append("</font>");
        campo("Parâmetros passados (" + params.size() + ")", new JLabel(sb.append("</div></html>").toString()),
            "Valores que o relatório principal envia ao sub-relatório.");
        JPanel bp = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton mais = new JButton("+ Parâmetro"), menos = new JButton("Remover…");
        mais.addActionListener(e -> {
            Object escolhido;
            if (!semValor.isEmpty()) {
                java.util.List<String> ops = new java.util.ArrayList<>(semValor);
                ops.add("(outro nome…)");
                escolhido = JOptionPane.showInputDialog(this, "Parâmetro do sub-relatório:", "Passar parâmetro", JOptionPane.PLAIN_MESSAGE, null, ops.toArray(), ops.get(0));
                if (escolhido != null && escolhido.toString().startsWith("(")) escolhido = JOptionPane.showInputDialog(this, "Nome do parâmetro no sub-relatório:");
            } else escolhido = JOptionPane.showInputDialog(this, "Nome do parâmetro no sub-relatório:");
            if (escolhido == null || !escolhido.toString().trim().matches("[A-Za-z_][A-Za-z0-9_]*")) return;
            String nomeP = escolhido.toString().trim();
            String sugestao = existe(datasetDe(el), "field", nomeP) ? "$F{" + nomeP + "}" : existe(datasetDe(el), "parameter", nomeP) ? "$P{" + nomeP + "}" : "";
            String expr = DialogoExpressao.editar(this, rel, datasetDe(el), "Valor do parâmetro " + nomeP, sugestao, null);
            if (expr != null) aplicar(() -> rel.novoParametroSubrelatorio(el, nomeP, expr));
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
        if (filho != null && !semValor.isEmpty()) {
            JButton iguais = new JButton("Passar os de mesmo nome");
            iguais.setToolTipText("Para cada parâmetro do sub-relatório que também é campo ou parâmetro deste relatório, passa o valor daqui");
            iguais.addActionListener(e -> {
                java.util.List<String> feitos = new java.util.ArrayList<>();
                aplicar(() -> feitos.addAll(rel.passarParametrosIguais(el, filho)));
                JOptionPane.showMessageDialog(this, feitos.isEmpty() ? "Nenhum parâmetro do sub-relatório tem o mesmo nome de um campo ou parâmetro daqui."
                    : "Passados: " + String.join(", ", feitos) + ".", "Parâmetros", JOptionPane.INFORMATION_MESSAGE);
                atualizar();
            });
            largo(iguais);
        }

        java.util.List<String[]> rets = retornosDoSubrelatorio(el);
        StringBuilder sr = new StringBuilder("<html><div style='width:190px'>");
        if (rets.isEmpty()) sr.append("<i>nenhum</i>");
        for (String[] r : rets) sr.append(html(r[0])).append(" → <b>").append(html(r[1])).append("</b><br>");
        campo("Valores devolvidos (" + rets.size() + ")", new JLabel(sr.append("</div></html>").toString()),
            "Copia, no fim do sub-relatório, uma variável dele para uma variável daqui (ex.: total dos itens para o rodapé).");
        JPanel br = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton maisR = new JButton("+ Devolver"), menosR = new JButton("Remover…");
        maisR.addActionListener(e -> {
            java.util.List<String> de = new java.util.ArrayList<>(), para = new java.util.ArrayList<>();
            if (filho != null) for (Element v : filho.variaveis()) de.add(v.getAttribute("name"));
            de.add("REPORT_COUNT");
            for (Element v : filhos(datasetDe(el), "variable")) if ("System".equals(v.getAttribute("calculation"))) para.add(v.getAttribute("name"));
            if (para.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Crie antes, na aba Dados, uma variável com cálculo \"Sistema\" (valor recebido de fora) para receber o valor.",
                    "Devolver valor", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            JComboBox<String> cDe = new JComboBox<>(de.toArray(new String[0])), cPara = new JComboBox<>(para.toArray(new String[0]));
            cDe.setEditable(filho == null);
            JPanel f = new JPanel(new GridLayout(0, 1, 0, 4));
            f.add(new JLabel("Variável do sub-relatório:")); f.add(cDe);
            f.add(new JLabel("Variável deste relatório que recebe:")); f.add(cPara);
            if (JOptionPane.showConfirmDialog(this, f, "Devolver valor", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            aplicar(() -> rel.adicionarRetornoDoSubrelatorio(el, String.valueOf(cDe.getSelectedItem()).trim(), (String) cPara.getSelectedItem()));
            atualizar();
        });
        menosR.setEnabled(!rets.isEmpty());
        menosR.addActionListener(e -> {
            Object[] ops = new Object[rets.size()];
            for (int i = 0; i < ops.length; i++) ops[i] = (i + 1) + ". " + rets.get(i)[0] + " → " + rets.get(i)[1];
            Object escolhido = JOptionPane.showInputDialog(this, "Valor a deixar de devolver:", "Remover", JOptionPane.PLAIN_MESSAGE, null, ops, null);
            if (escolhido == null) return;
            int i = java.util.Arrays.asList(ops).indexOf(escolhido);
            aplicar(() -> rel.removerRetornoDoSubrelatorio(el, i));
            atualizar();
        });
        br.add(maisR); br.add(menosR);
        largo(br);
    }

    /** Lista: conjunto de dados, origem das linhas, parâmetros, valores devolvidos e o tamanho do item. */
    private void lista(Relatorio rel, Element el) {
        secao("Lista");
        dica("Repete o que está dentro dela para cada linha de um conjunto de dados. Os campos de dentro usam os campos desse conjunto.");
        conjuntoDeDados(rel, el, false);
        itemDaLista(rel, el);
    }

    private static final String PRINCIPAL = "(dados do relatório)";

    /**
     * Conjunto de dados de lista, tabela ou gráfico: qual conjunto, de onde vêm as linhas, parâmetros passados e
     * valores devolvidos. No gráfico, "dados do relatório" usa a consulta principal.
     */
    private void conjuntoDeDados(Relatorio rel, Element el, boolean permitePrincipal) {
        Element run = execucao(el);
        String atual = run == null ? (permitePrincipal ? PRINCIPAL : "") : run.getAttribute("subDataset");
        JComboBox<String> ds = new JComboBox<>();
        if (permitePrincipal) ds.addItem(PRINCIPAL);
        for (Element c : rel.conjuntos()) ds.addItem(c.getAttribute("name"));
        ds.addItem("+ Novo conjunto…");
        ds.setSelectedItem(atual);
        ds.addActionListener(e -> {
            String v = (String) ds.getSelectedItem();
            if (v == null || v.equals(atual)) return;
            if (v.equals(PRINCIPAL)) { aplicar(() -> rel.definirConjuntoDaLista(el, null)); atualizar(); return; }
            if (v.startsWith("+ ")) {
                String nome = JOptionPane.showInputDialog(this, "Nome do novo conjunto de dados:", "Conjunto" + (rel.conjuntos().size() + 1));
                if (nome == null || !nome.trim().matches("[A-Za-z_][A-Za-z0-9_]*") || rel.conjunto(nome.trim()) != null) { atualizar(); return; }
                aplicar(() -> { rel.novoConjunto(nome.trim(), null); rel.definirConjuntoDaLista(el, nome.trim()); });
            } else aplicar(() -> rel.definirConjuntoDaLista(el, v));
            atualizar();
        });
        campo("Conjunto de dados", ds, "Os conjuntos ficam na aba Dados, em \"Conjuntos de dados\": lá você define a consulta e os campos.");
        if (run == null) return;

        String[][] origens = {{"conexao", "Consulta do conjunto (conexão do relatório)"}, {"expressao", "Expressão (fonte de dados pronta)"}, {"nenhum", "Nenhuma"}};
        String origem = origemDaLista(el);
        campo("De onde vêm as linhas", combo(origens, origem, v -> rel.definirOrigemDaLista(el, v, expressao(execucao(el), "dataSourceExpression"))),
            "Com a conexão, o conjunto roda a própria consulta SQL. Com uma expressão, as linhas vêm prontas "
            + "(ex.: new net.sf.jasperreports.engine.data.JRBeanCollectionDataSource($F{ITENS})).");
        if (origem.equals("expressao")) {
            Element salvo = contexto;
            expressaoComAssistente("Fonte de dados", expressao(run, "dataSourceExpression"),
                v -> rel.definirOrigemDaLista(el, "expressao", v), "Fonte de dados da lista",
                "Avaliada no relatório principal. Deve devolver um JRDataSource.", "net.sf.jasperreports.engine.JRDataSource");
            contexto = salvo;
        }

        java.util.List<String[]> params = parametrosDaLista(el);
        StringBuilder sb = new StringBuilder("<html><div style='width:190px'>");
        if (params.isEmpty()) sb.append("<i>nenhum</i>");
        for (String[] p : params) sb.append("<b>").append(html(p[0])).append("</b> = <code>").append(html(p[1])).append("</code><br>");
        campo("Parâmetros passados (" + params.size() + ")", new JLabel(sb.append("</div></html>").toString()),
            "Valores do relatório principal enviados aos parâmetros do conjunto (ex.: o número da nota para filtrar a consulta).");
        Element conj = rel.conjunto(atual);
        JPanel bp = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton mais = new JButton("+ Parâmetro"), menos = new JButton("Remover…");
        mais.addActionListener(e -> {
            java.util.List<String> nomes = new java.util.ArrayList<>();
            if (conj != null) for (Element p : filhos(conj, "parameter")) nomes.add(p.getAttribute("name"));
            Object nomeP = nomes.isEmpty()
                ? JOptionPane.showInputDialog(this, "Nome do parâmetro no conjunto " + atual + ":")
                : JOptionPane.showInputDialog(this, "Parâmetro do conjunto " + atual + ":", "Passar parâmetro", JOptionPane.PLAIN_MESSAGE, null, nomes.toArray(), nomes.get(0));
            if (nomeP == null || !nomeP.toString().trim().matches("[A-Za-z_][A-Za-z0-9_]*")) return;
            String nome = nomeP.toString().trim();
            String expr = DialogoExpressao.editar(this, rel, datasetDe(el), "Valor do parâmetro " + nome, "", null);
            if (expr == null) return;
            aplicar(() -> {
                if (conj != null && !existe(conj, "parameter", nome)) rel.novoDadoEm(conj, "parameter", nome, "java.lang.Object");
                rel.definirParametroDaLista(el, nome, expr);
            });
            atualizar();
        });
        menos.setEnabled(!params.isEmpty());
        menos.addActionListener(e -> {
            Object escolhido = JOptionPane.showInputDialog(this, "Parâmetro a remover:", "Remover parâmetro", JOptionPane.PLAIN_MESSAGE, null,
                params.stream().map(p -> p[0]).toArray(), null);
            if (escolhido != null) aplicar(() -> rel.definirParametroDaLista(el, escolhido.toString(), null));
            atualizar();
        });
        bp.add(mais); bp.add(menos);
        largo(bp);

        java.util.List<String[]> rets = retornosDaLista(el);
        StringBuilder sr = new StringBuilder("<html><div style='width:190px'>");
        if (rets.isEmpty()) sr.append("<i>nenhum</i>");
        for (String[] r : rets) sr.append(html(r[0])).append(" → <b>").append(html(r[1])).append("</b>")
            .append(r[2].isEmpty() ? "" : " (" + html(r[2]) + ")").append("<br>");
        campo("Valores devolvidos (" + rets.size() + ")", new JLabel(sr.append("</div></html>").toString()),
            "Copia, no fim da lista, uma variável do conjunto para uma variável do relatório (ex.: total das duplicatas).");
        JPanel br = new JPanel(new GridLayout(1, 2, 6, 0));
        JButton maisR = new JButton("+ Devolver"), menosR = new JButton("Remover…");
        maisR.addActionListener(e -> {
            java.util.List<String> de = new java.util.ArrayList<>(), para = new java.util.ArrayList<>();
            if (conj != null) for (Element v : filhos(conj, "variable")) de.add(v.getAttribute("name"));
            de.add("REPORT_COUNT");
            for (Element v : rel.variaveis()) if ("System".equals(v.getAttribute("calculation"))) para.add(v.getAttribute("name"));
            if (para.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Crie antes, na aba Dados, uma variável do relatório com cálculo \"Sistema\" "
                    + "(valor recebido de fora) para receber o valor.", "Devolver valor", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            JComboBox<String> cDe = new JComboBox<>(de.toArray(new String[0])), cPara = new JComboBox<>(para.toArray(new String[0]));
            JPanel f = new JPanel(new GridLayout(0, 1, 0, 4));
            f.add(new JLabel("Variável do conjunto " + atual + ":")); f.add(cDe);
            f.add(new JLabel("Variável do relatório que recebe:")); f.add(cPara);
            if (JOptionPane.showConfirmDialog(this, f, "Devolver valor", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            aplicar(() -> rel.adicionarRetornoDaLista(el, (String) cDe.getSelectedItem(), (String) cPara.getSelectedItem(), null));
            atualizar();
        });
        menosR.setEnabled(!rets.isEmpty());
        menosR.addActionListener(e -> {
            Object[] ops = new Object[rets.size()];
            for (int i = 0; i < ops.length; i++) ops[i] = (i + 1) + ". " + rets.get(i)[0] + " → " + rets.get(i)[1];
            Object escolhido = JOptionPane.showInputDialog(this, "Valor a deixar de devolver:", "Remover", JOptionPane.PLAIN_MESSAGE, null, ops, null);
            if (escolhido == null) return;
            int i = java.util.Arrays.asList(ops).indexOf(escolhido);
            aplicar(() -> rel.removerRetornoDaLista(el, i));
            atualizar();
        });
        br.add(maisR); br.add(menosR);
        largo(br);

    }

    private void itemDaLista(Relatorio rel, Element el) {
        Element in = interior(el);
        boolean horizontal = "Horizontal".equals(componente(el).getAttribute("printOrder"));
        JCheckBox hz = new JCheckBox("Repetir na horizontal (lado a lado)", horizontal);
        JPanel item = new JPanel(new GridLayout(2, 1, 0, 4));
        JPanel ca = new JPanel(new BorderLayout(6, 0)), cl = new JPanel(new BorderLayout(6, 0));
        JLabel ra = rotuloPequeno("Altura"), rl = rotuloPequeno("Largura");
        ra.setPreferredSize(new Dimension(70, 10)); rl.setPreferredSize(new Dimension(70, 10));
        ca.add(ra, BorderLayout.WEST); cl.add(rl, BorderLayout.WEST);
        ca.add(mm(num(in, "height", 1), 1, 3000, v -> aplicar(() -> rel.definirItemDaLista(el, pt(v), num(interior(el), "width", 0), hz.isSelected()))));
        cl.add(mm(num(in, "width", num(reportElement(el), "width", 1)), 1, 3000,
            v -> aplicar(() -> rel.definirItemDaLista(el, num(interior(el), "height", 1), pt(v), hz.isSelected()))));
        item.add(ca); item.add(cl);
        campo("Tamanho de cada item (mm)", item, "Cada linha do conjunto imprime um item deste tamanho. Na horizontal, os itens ficam lado a lado até a largura da lista.");
        hz.addActionListener(e -> aplicar(() -> rel.definirItemDaLista(el, num(interior(el), "height", 1), num(interior(el), "width", 0), hz.isSelected())));
        largo(hz);
    }

    /** Tabela: conjunto de dados, colunas (título, conteúdo, largura, total) e as linhas (cabeçalho, rodapé…). */
    private void tabela(Relatorio rel, Element el) {
        secao("Tabela");
        if (tabelaAvancada(el)) { dica("Esta tabela tem grupos de colunas ou linhas de grupo: edite a estrutura na aba XML. Os elementos das células continuam editáveis na folha."); }
        else dica("Cada linha do conjunto de dados vira uma linha da tabela. Clique numa célula da folha para editar o texto dela; crie elementos dentro das células com a paleta.");
        conjuntoDeDados(rel, el, false);
        if (tabelaAvancada(el)) return;

        secao("Colunas");
        java.util.List<Element> cols = colunas(el);
        Element conj = rel.conjunto(execucao(el) == null ? "" : execucao(el).getAttribute("subDataset"));
        for (int i = 0; i < cols.size(); i++) {
            Element c = cols.get(i);
            JPanel p = new JPanel(new GridBagLayout());
            p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Tema.linha()), new EmptyBorder(4, 0, 6, 0)));
            GridBagConstraints g = new GridBagConstraints();
            g.gridx = 0; g.gridy = 0; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.insets = new Insets(1, 0, 1, 0);
            JTextField titulo = new JTextField(tituloDaColuna(c));
            titulo.setToolTipText("Título da coluna (no cabeçalho das colunas)");
            aoConfirmar(titulo, () -> aplicar(() -> rel.definirTituloColuna(c, titulo.getText())));
            JLabel n = rotuloPequeno((i + 1) + ".");
            JPanel l1 = new JPanel(new BorderLayout(4, 0)); l1.add(n, BorderLayout.WEST); l1.add(titulo);
            p.add(l1, g);
            JTextField expr = new JTextField(conteudoDaColuna(c));
            expr.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            expr.setToolTipText("Conteúdo da coluna (expressão do campo no detalhe)");
            aoConfirmar(expr, () -> aplicar(() -> rel.definirConteudoColuna(c, expr.getText().trim())));
            JButton fx = new JButton(Icones.de("expressao", 14));
            fx.setToolTipText("Assistente de expressões");
            fx.addActionListener(e -> {
                String novo = DialogoExpressao.editar(this, rel, conj, "Conteúdo da coluna " + tituloDaColuna(c), expr.getText(), null);
                if (novo != null) aplicar(() -> rel.definirConteudoColuna(c, novo));
                atualizar();
            });
            JPanel l2 = new JPanel(new BorderLayout(4, 0)); l2.add(expr); l2.add(fx, BorderLayout.EAST);
            g.gridy = 1; p.add(l2, g);
            JPanel l3 = new JPanel(new BorderLayout(4, 0));
            JSpinner larg = mm(num(c, "width", 1), 1, 3000, v -> aplicar(() -> rel.definirLarguraColuna(el, c, pt(v))));
            larg.setToolTipText("Largura da coluna (mm)");
            JPanel bts = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
            JCheckBox tot = new JCheckBox("Total", temTotal(c));
            tot.setToolTipText("Soma da coluna no rodapé das colunas");
            tot.addActionListener(e -> { aplicar(() -> rel.definirTotalColuna(el, c, tot.isSelected())); atualizar(); });
            JButton esq = new JButton("◀"), dir = new JButton("▶"), rem = new JButton("✕");
            esq.setToolTipText("Mover para a esquerda"); dir.setToolTipText("Mover para a direita"); rem.setToolTipText("Remover a coluna");
            esq.setEnabled(i > 0); dir.setEnabled(i < cols.size() - 1); rem.setEnabled(cols.size() > 1);
            for (JButton b : new JButton[]{esq, dir, rem}) b.setMargin(new Insets(1, 4, 1, 4));
            esq.addActionListener(e -> { aplicar(() -> rel.moverColuna(el, c, -1)); atualizar(); });
            dir.addActionListener(e -> { aplicar(() -> rel.moverColuna(el, c, 1)); atualizar(); });
            rem.addActionListener(e -> {
                if (JOptionPane.showConfirmDialog(this, "Remover a coluna " + tituloDaColuna(c) + "?", "Remover coluna", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                aplicar(() -> rel.removerColuna(el, c)); atualizar();
            });
            bts.add(tot); bts.add(esq); bts.add(dir); bts.add(rem);
            l3.add(larg); l3.add(bts, BorderLayout.EAST);
            g.gridy = 2; p.add(l3, g);
            largo(p);
        }
        JButton mais = new JButton("+ Coluna…");
        mais.addActionListener(e -> {
            java.util.List<String> opcoes = new java.util.ArrayList<>();
            if (conj != null) for (Element f : filhos(conj, "field")) opcoes.add(f.getAttribute("name"));
            opcoes.add("(expressão…)");
            Object esc = JOptionPane.showInputDialog(this, "Campo da coluna nova:", "Nova coluna", JOptionPane.PLAIN_MESSAGE, null, opcoes.toArray(), opcoes.get(0));
            if (esc == null) return;
            String nome = esc.toString(), expr, classe = null;
            if (nome.startsWith("(")) {
                expr = DialogoExpressao.editar(this, rel, conj, "Conteúdo da coluna nova", "", null);
                if (expr == null) return;
                nome = "Coluna " + (cols.size() + 1);
            } else {
                expr = "$F{" + nome + "}";
                for (Element f : filhos(conj, "field")) if (f.getAttribute("name").equals(esc.toString())) classe = f.getAttribute("class");
            }
            String t = nome, x = expr, cl = classe;
            aplicar(() -> rel.novaColuna(el, t, x, 80, cl));
            atualizar();
        });
        largo(mais);

        secao("Linhas da tabela");
        java.util.Map<String, Integer> alturas = new java.util.HashMap<>();
        for (Object[] l : linhasDaTabela(el)) alturas.put((String) l[0], (Integer) l[1]);
        for (String[] lt : LINHAS_TABELA) {
            boolean tem = alturas.containsKey(lt[0]);
            JPanel p = new JPanel(new BorderLayout(6, 0));
            JCheckBox cb = new JCheckBox(lt[1], tem);
            cb.setEnabled(!lt[0].equals("detailCell"));
            cb.addActionListener(e -> { aplicar(() -> rel.definirLinhaDaTabela(el, lt[0], cb.isSelected())); atualizar(); });
            p.add(cb);
            if (tem) {
                JSpinner h = mm(alturas.get(lt[0]), 0, 2000, v -> aplicar(() -> rel.definirAlturaLinha(el, lt[0], pt(v))));
                h.setPreferredSize(new Dimension(72, h.getPreferredSize().height));
                h.setToolTipText("Altura da linha (mm)");
                p.add(h, BorderLayout.EAST);
            }
            largo(p);
        }
    }

    /** Tabela cruzada: dados, grupo das linhas e das colunas (com total), valor e cálculo, tamanho das células. */
    private void cruzada(Relatorio rel, Element el) {
        secao("Tabela cruzada");
        dica("Cruza dois campos: uma linha para cada valor do primeiro, uma coluna para cada valor do segundo e, em cada célula, o valor somado (ou contado). "
            + "Fica bem no Resumo. Clique num texto de célula para mudar fonte e formato.");
        conjuntoDeDados(rel, el, true);
        Element salvo = contexto;
        java.util.List<Element> linhas = gruposDaCruzada(el, "rowGroup"), colunas = gruposDaCruzada(el, "columnGroup");
        java.util.List<Element> meds = medidas(el);
        if (linhas.isEmpty() || colunas.isEmpty() || meds.isEmpty()) { dica("Esta tabela cruzada está incompleta: edite na aba XML."); return; }
        for (Object[] g : new Object[][]{{"Linhas", linhas.get(0), linhas.size()}, {"Colunas", colunas.get(0), colunas.size()}}) {
            Element grupo = (Element) g[1];
            secao((String) g[0]);
            contexto = filho(grupo, "bucket");
            expressaoComAssistente("Agrupar por", expressao(filho(grupo, "bucket"), "bucketExpression"), v -> rel.definirGrupoDaCruzada(grupo, v),
                "Grupo " + grupo.getAttribute("name"), "Uma " + (g[0].equals("Linhas") ? "linha" : "coluna") + " para cada valor diferente (ex.: $F{CLIENTE}).", "java.lang.Comparable");
            boolean temTotal = !grupo.getAttribute("totalPosition").isEmpty() && !"None".equals(grupo.getAttribute("totalPosition"));
            largo(caixa("Total " + (g[0].equals("Linhas") ? "embaixo" : "à direita"), temTotal, v -> rel.definirTotalDaCruzada(grupo, v)));
            if ((Integer) g[2] > 1) dica("Há " + g[2] + " grupos de " + ((String) g[0]).toLowerCase() + ": aqui aparece o primeiro; os outros, na aba XML.");
        }
        Element m = meds.get(0);
        secao("Valor");
        contexto = m;
        expressaoComAssistente("Valor", expressao(m, "measureExpression"), v -> rel.definirMedida(m, v, null), "Valor da tabela cruzada",
            "O que é somado (ou contado) em cada célula (ex.: $F{VALOR}).", null);
        contexto = salvo;
        campo("Cálculo", combo(CALCULOS_CRUZADA, m.getAttribute("calculation").isEmpty() ? "Nothing" : m.getAttribute("calculation"),
            v -> rel.definirMedida(m, null, v)), "Contagem conta as linhas; Média, Maior e Menor usam o valor.");
        if (meds.size() > 1) dica("Há " + meds.size() + " valores: aqui aparece o primeiro; os outros, na aba XML.");

        secao("Tamanho das células (mm)");
        Element base = null;
        for (Element c : filhos(el, "crosstabCell")) if (c.getAttribute("rowTotalGroup").isEmpty() && c.getAttribute("columnTotalGroup").isEmpty()) base = c;
        int w0 = num(base, "width", 70), h0 = num(base, "height", 20), wc = num(linhas.get(0), "width", 90), hc = num(colunas.get(0), "height", 20);
        JPanel t = new JPanel(new GridLayout(4, 1, 0, 4));
        Object[][] campos = {{"Largura", w0, 0}, {"Altura", h0, 1}, {"Cab. linhas", wc, 2}, {"Cab. colunas", hc, 3}};
        for (Object[] c : campos) {
            JPanel cel = new JPanel(new BorderLayout(6, 0));
            JLabel rl = rotuloPequeno((String) c[0]); rl.setPreferredSize(new Dimension(70, 10));
            cel.add(rl, BorderLayout.WEST);
            int qual = (Integer) c[2];
            cel.add(mm((Integer) c[1], 1, 2000, v -> aplicar(() -> rel.definirTamanhoDaCruzada(el, qual == 0 ? pt(v) : 0, qual == 1 ? pt(v) : 0,
                qual == 2 ? pt(v) : 0, qual == 3 ? pt(v) : 0))));
            t.add(cel);
        }
        campo("Células de valor e cabeçalhos", t, "Largura e altura de cada célula de valor; largura da coluna dos nomes das linhas; altura da linha dos nomes das colunas.");
    }

    /** Gráfico: tipo, título, dados (conjunto ou relatório), categoria, série, valor, legenda e quando é desenhado. */
    private void grafico(Relatorio rel, Element el) {
        secao("Gráfico");
        JComboBox<String> tipoG = new JComboBox<>();
        for (String[] g : GRAFICOS) tipoG.addItem(g[1]);
        String tag = el.getTagName();
        boolean conhecido = false;
        for (int i = 0; i < GRAFICOS.length; i++) if (GRAFICOS[i][0].equals(tag)) { tipoG.setSelectedIndex(i); conhecido = true; }
        if (!conhecido) { tipoG.addItem("Outro (" + tag + ")"); tipoG.setSelectedIndex(GRAFICOS.length); tipoG.setEnabled(false); }
        tipoG.addActionListener(e -> {
            int i = tipoG.getSelectedIndex();
            if (i < 0 || i >= GRAFICOS.length || GRAFICOS[i][0].equals(el.getTagName())) return;
            Element[] novo = new Element[1];
            aplicar(() -> novo[0] = rel.mudarTipoGrafico(el, GRAFICOS[i][0]));
            d.selecionar(novo[0]);
        });
        campo("Tipo", tipoG, "Pizza mostra a parte de cada categoria no total; barras, linhas e área comparam valores por categoria.");
        if (!conhecido) { dica("Este tipo de gráfico é editado na aba XML."); return; }
        expressaoComAssistente("Título", expressaoDoGrafico(el, "titulo"), v -> rel.definirExpressaoDoGrafico(el, "titulo", v),
            "Título do gráfico", "Texto entre aspas, ou uma expressão (ex.: \"Vendas de \" + $P{ANO}).", "java.lang.String");

        secao("Dados do gráfico");
        conjuntoDeDados(rel, el, true);
        boolean pizza = tag.equals("pieChart");
        Element salvo = contexto;
        contexto = filho(filho(dadosDoGrafico(el), "dataset"), "datasetRun") != null ? serieDoGrafico(el) : el;
        if (contexto == null) contexto = el;
        expressaoComAssistente(pizza ? "Fatias (categoria)" : "Categoria (eixo horizontal)", expressaoDoGrafico(el, "categoria"),
            v -> rel.definirExpressaoDoGrafico(el, "categoria", v), "Categoria do gráfico",
            "Agrupa os valores: uma " + (pizza ? "fatia" : "barra ou ponto") + " para cada valor diferente (ex.: $F{CLIENTE}).", "java.lang.Comparable");
        if (!pizza) expressaoComAssistente("Série (legenda)", expressaoDoGrafico(el, "serie"), v -> rel.definirExpressaoDoGrafico(el, "serie", v),
            "Série do gráfico", "Nome da série na legenda (ex.: \"Total\"), ou um campo para uma série por valor (ex.: $F{ANO}).", "java.lang.Comparable");
        expressaoComAssistente("Valor", expressaoDoGrafico(el, "valor"), v -> rel.definirExpressaoDoGrafico(el, "valor", v),
            "Valor do gráfico", "Número somado em cada categoria (ex.: $F{VALOR}).", "java.lang.Number");
        contexto = salvo;
        if (seriesDoGrafico(el) > 1) dica("O gráfico tem " + seriesDoGrafico(el) + " séries: aqui aparece a primeira; as outras, na aba XML.");

        secao("Exibição");
        largo(caixa("Mostrar a legenda", legendaDoGrafico(el), v -> rel.definirLegendaDoGrafico(el, v)));
        Element ch = filho(el, "chart");
        String quando = ch.getAttribute("evaluationTime").isEmpty() ? "Now" : ch.getAttribute("evaluationTime");
        java.util.List<String[]> ops = new java.util.ArrayList<>();
        ops.add(new String[]{"Now|", "Na hora (detalhe, resumo)"});
        ops.add(new String[]{"Report|", "No fim do relatório (título, cabeçalhos)"});
        ops.add(new String[]{"Page|", "No fim da página"});
        for (Element g : rel.grupos()) ops.add(new String[]{"Group|" + g.getAttribute("name"), "No fim do grupo " + g.getAttribute("name")});
        String atualQ = quando + "|" + (quando.equals("Group") ? ch.getAttribute("evaluationGroup") : "");
        campo("Desenhar", combo(ops.toArray(new String[0][]), atualQ, v -> {
            String[] p = v.split("\\|", -1);
            rel.definirAvaliacaoDoGrafico(el, p[0], p[1].isEmpty() ? null : p[1]);
        }), "Gráfico no título ou num cabeçalho precisa ser desenhado no fim, quando todos os dados já foram lidos.");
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

    /** Momento em que o campo é calculado (evaluationTime): necessário para totais no topo e "Página X de Y". */
    private void avaliar(Relatorio rel, Element el) {
        String atual = el.getAttribute("evaluationTime").isEmpty() ? "Now" : el.getAttribute("evaluationTime");
        JComboBox<String> c = combo(AVALIAR, atual, v -> {
            rel.antesDeAlterar(null);
            if (v.equals("Now")) el.removeAttribute("evaluationTime"); else el.setAttribute("evaluationTime", v);
            if (!v.equals("Group")) el.removeAttribute("evaluationGroup");
            else if (el.getAttribute("evaluationGroup").isEmpty() && !rel.grupos().isEmpty()) el.setAttribute("evaluationGroup", rel.grupos().get(0).getAttribute("name"));
            rel.alterado();
        });
        campo("Avaliar", c, "Totais no título ou no cabeçalho e o \"de Y\" de \"Página X de Y\" precisam ser avaliados no fim do relatório (ou do grupo).");
        if (atual.equals("Group")) {
            java.util.List<Element> gs = rel.grupos();
            String[][] ops = new String[gs.size()][2];
            for (int i = 0; i < gs.size(); i++) ops[i] = new String[]{gs.get(i).getAttribute("name"), "Grupo " + gs.get(i).getAttribute("name")};
            if (ops.length == 0) texto("<font color='#D64541'>O relatório não tem grupos.</font>");
            else campo("Grupo", combo(ops, el.getAttribute("evaluationGroup"), v -> rel.definirAtributo(el, "evaluationGroup", v, null)), null);
        }
    }

    /** Escolha do estilo: (nenhum) ou um dos estilos do relatório, para um ou vários elementos. */
    private JComponent comboEstilo(Relatorio rel, java.util.List<Element> els) {
        java.util.List<Element> estilos = rel.estilos();
        String[][] ops = new String[estilos.size() + 1][2];
        Element padrao = rel.estiloPadrao();
        ops[0] = new String[]{"", padrao != null ? "(padrão: " + padrao.getAttribute("name") + ")" : "(nenhum)"};
        for (int i = 0; i < estilos.size(); i++) ops[i + 1] = new String[]{estilos.get(i).getAttribute("name"), estilos.get(i).getAttribute("name")};
        String atual = reportElement(els.get(els.size() - 1)).getAttribute("style");
        JComboBox<String> c = combo(ops, atual, v -> rel.aplicarEstilo(els, v));
        c.setToolTipText("Estilos são criados no painel Dados (Novo → Estilo). A fonte, as cores e o alinhamento do próprio elemento têm prioridade sobre o estilo.");
        JButton limpar = new JButton("Usar só o estilo");
        limpar.setToolTipText("Tira a fonte, as cores e o alinhamento próprios do elemento, para valer o que está no estilo");
        limpar.setEnabled(!atual.isEmpty() || padrao != null);
        limpar.addActionListener(e -> aplicar(() -> rel.limparFormatacaoPropria(els)));
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(c); p.add(limpar, BorderLayout.EAST);
        return p;
    }

    private JToggleButton alternar(String rotulo, String dica, String attr, Relatorio rel, Element el) {
        JToggleButton b = new JToggleButton(rotulo, "true".equals(efetivo(el, attr)));
        b.setToolTipText(dica);
        b.setMargin(new Insets(2, 10, 2, 10));
        b.addActionListener(e -> aplicar(() -> {
            rel.definirFonte(el, attr, b.isSelected() ? "true" : null);
            if (!b.isSelected() && "true".equals(efetivo(el, attr))) rel.definirFonte(el, attr, "false");   // o estilo liga; o elemento desliga
        }));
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
            case "list": return "lista";
            case "table": return "tabela";
            case "crosstab": return "cruzada";
            case "chart": return "grafico";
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
