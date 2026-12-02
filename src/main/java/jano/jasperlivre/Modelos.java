package jano.jasperlivre;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Relatórios prontos para começar (assistente de relatório novo) e os modelos guardados pelo usuário.
 *
 * Cada modelo é montado a partir das escolhas: página, título, campos (com tipo e total) e, conforme o modelo,
 * o campo de agrupamento ou o número de etiquetas por linha.
 */
public final class Modelos {

    private Modelos() {}

    public static final String LISTA = "lista", GRUPO = "grupo", ETIQUETAS = "etiquetas", FICHA = "ficha", BRANCO = "branco";
    /** Modelo, nome, descrição. */
    public static final String[][] TIPOS = {
        {LISTA, "Lista", "Uma linha por registro, com títulos das colunas, totais no fim e \"Página X de Y\"."},
        {GRUPO, "Lista com grupos", "Os registros separados por um campo (ex.: cliente), com subtotal em cada grupo e total geral."},
        {ETIQUETAS, "Etiquetas", "Vários registros lado a lado na página (etiquetas, crachás, cartões)."},
        {FICHA, "Ficha", "Um registro por página, com rótulo e valor de cada campo (cadastro, comprovante)."},
        {BRANCO, "Em branco", "Só a página e as seções básicas, para desenhar do zero."}};
    /** Tipo amigável → classe Java. */
    public static final String[][] TIPOS_CAMPO = {{"Texto", "java.lang.String"}, {"Inteiro", "java.lang.Integer"},
        {"Decimal", "java.math.BigDecimal"}, {"Data", "java.util.Date"}, {"Data e hora", "java.sql.Timestamp"}};
    /** Papel → {largura, altura} em pontos (retrato). */
    public static final Object[][] PAPEIS = {{"A4", 595, 842}, {"Carta", 612, 792}, {"Ofício", 612, 1008}, {"A5", 420, 595}};

    /** Um campo escolhido no assistente. */
    public static final class Campo {
        public final String nome, classe, rotulo;
        public final boolean total;
        public Campo(String nome, String classe, String rotulo, boolean total) { this.nome = nome; this.classe = classe; this.rotulo = rotulo; this.total = total; }
        boolean numero() { return classe.matches(".*(BigDecimal|Double|Float|Integer|Long|Short)"); }
        boolean decimal() { return classe.matches(".*(BigDecimal|Double|Float)"); }
        boolean data() { return classe.matches(".*(Date|Timestamp)"); }
    }

    public static final class Opcoes {
        public String modelo = LISTA, nome = "NovoRelatorio", titulo = "Relatório", sql = "", papel = "A4", agrupar;
        public boolean paisagem;
        public int colunasEtiqueta = 2, alturaEtiqueta = 90;
        public List<Campo> campos = new ArrayList<>();
    }

    /** Rótulo legível a partir do nome do campo: NOME_CLIENTE → Nome cliente. */
    public static String rotulo(String campo) {
        String s = campo.replace('_', ' ').trim().toLowerCase(Locale.ROOT);
        return s.isEmpty() ? campo : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Tipo provável pelo nome da coluna (valor, total, preço → Decimal; data, dt_ → Data; qtd, numero, id → Inteiro). */
    public static String tipoProvavel(String campo) {
        String n = campo.toUpperCase(Locale.ROOT);
        if (n.matches(".*(VALOR|VLR|TOTAL|PRECO|PREÇO|SALDO|PRC|DESCONTO|ALIQ|PERC|PESO).*")) return "java.math.BigDecimal";
        if (n.matches("(DT|DATA)_.*|.*_(DT|DATA)|DATA|.*DATA.*|.*EMISSAO|.*VENCIMENTO")) return "java.util.Date";
        if (n.matches("(QTD|QTDE|QUANT|NUM|NUMERO|NRO|ID|COD|CODIGO|SEQ)(_.*)?|.*_(QTD|ID|NUM)")) return "java.lang.Integer";
        return "java.lang.String";
    }

    // ------------------------------------------------------------------ montagem

    public static String gerar(Opcoes o) {
        int pw = 595, ph = 842;
        for (Object[] p : PAPEIS) if (p[0].equals(o.papel)) { pw = (Integer) p[1]; ph = (Integer) p[2]; }
        if (o.paisagem) { int t = pw; pw = ph; ph = t; }
        int m = 20, cw = pw - 2 * m;
        boolean etiquetas = o.modelo.equals(ETIQUETAS);
        int colunas = etiquetas ? Math.max(1, o.colunasEtiqueta) : 1, larguraColuna = etiquetas ? (cw - (colunas - 1) * 10) / colunas : cw;
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        x.append("<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
         .append("xsi:schemaLocation=\"http://jasperreports.sourceforge.net/jasperreports http://jasperreports.sourceforge.net/xsd/jasperreport.xsd\" ")
         .append("name=\"").append(o.nome.replaceAll("[^A-Za-z0-9_]", "_")).append("\" pageWidth=\"").append(pw).append("\" pageHeight=\"").append(ph)
         .append("\" orientation=\"").append(o.paisagem ? "Landscape" : "Portrait").append("\" columnWidth=\"").append(larguraColuna)
         .append("\" leftMargin=\"").append(m).append("\" rightMargin=\"").append(m).append("\" topMargin=\"").append(m).append("\" bottomMargin=\"").append(m).append("\"");
        if (etiquetas && colunas > 1) x.append(" columnCount=\"").append(colunas).append("\" columnSpacing=\"10\" printOrder=\"Horizontal\"");
        x.append(" whenNoDataType=\"AllSectionsNoDetail\" uuid=\"").append(UUID.randomUUID()).append("\">\n");
        x.append("<style name=\"Padrao\" isDefault=\"true\" fontName=\"DejaVu Sans\" fontSize=\"9\"/>\n");
        if (!o.sql.isBlank()) x.append("<queryString language=\"SQL\"><![CDATA[").append(o.sql.trim().replace("]]>", "]]]]><![CDATA[>")).append("]]></queryString>\n");
        for (Campo c : o.campos) x.append("<field name=\"").append(c.nome).append("\" class=\"").append(c.classe).append("\"/>\n");
        List<Campo> totais = new ArrayList<>();
        for (Campo c : o.campos) if (c.total && c.numero()) totais.add(c);
        boolean grupo = o.modelo.equals(GRUPO) && o.agrupar != null && !o.agrupar.isEmpty();
        for (Campo c : totais) {
            x.append("<variable name=\"TOTAL_").append(c.nome).append("\" class=\"").append(c.classe).append("\" calculation=\"Sum\"><variableExpression><![CDATA[$F{")
             .append(c.nome).append("}]]></variableExpression></variable>\n");
            if (grupo) x.append("<variable name=\"SUBTOTAL_").append(c.nome).append("\" class=\"").append(c.classe).append("\" resetType=\"Group\" resetGroup=\"Grupo\" calculation=\"Sum\">")
                .append("<variableExpression><![CDATA[$F{").append(c.nome).append("}]]></variableExpression></variable>\n");
        }
        switch (o.modelo) {
            case BRANCO: branco(x, o, cw); break;
            case ETIQUETAS: etiquetas(x, o, larguraColuna); break;
            case FICHA: ficha(x, o, cw); break;
            default: lista(x, o, cw, grupo, totais);
        }
        return x.append("</jasperReport>\n").toString();
    }

    private static void branco(StringBuilder x, Opcoes o, int cw) {
        x.append("<title><band height=\"40\">").append(texto(0, 5, cw, 30, o.titulo, 16, true, "Center")).append("</band></title>\n");
        x.append("<columnHeader><band height=\"20\"/></columnHeader>\n<detail><band height=\"20\"/></detail>\n");
        x.append("<pageFooter><band height=\"20\">").append(rodapePagina(cw)).append("</band></pageFooter>\n");
    }

    private static void lista(StringBuilder x, Opcoes o, int cw, boolean grupo, List<Campo> totais) {
        List<Campo> colunas = new ArrayList<>();
        for (Campo c : o.campos) if (!(grupo && c.nome.equals(o.agrupar))) colunas.add(c);
        int[] larg = larguras(colunas, cw);
        if (grupo) {
            Campo g = null;
            for (Campo c : o.campos) if (c.nome.equals(o.agrupar)) g = c;
            x.append("<group name=\"Grupo\" keepTogether=\"true\"><groupExpression><![CDATA[$F{").append(o.agrupar).append("}]]></groupExpression>\n");
            x.append("<groupHeader><band height=\"24\">")
             .append("<textField><reportElement x=\"0\" y=\"2\" width=\"").append(cw).append("\" height=\"20\" mode=\"Opaque\" backcolor=\"#E7EDF5\" uuid=\"").append(UUID.randomUUID()).append("\"/>")
             .append("<box leftPadding=\"4\"/><textElement verticalAlignment=\"Middle\"><font isBold=\"true\"/></textElement><textFieldExpression><![CDATA[\"")
             .append(esc(g == null ? o.agrupar : g.rotulo)).append(": \" + ").append(valorComoTexto(g, o.agrupar)).append("]]></textFieldExpression></textField>")
             .append("</band></groupHeader>\n<groupFooter><band height=\"").append(totais.isEmpty() ? 6 : 24).append("\">");
            if (!totais.isEmpty()) {
                x.append(linha(0, 2, cw));
                x.append(totaisNaLinha(colunas, larg, totais, "SUBTOTAL_", 4, "Subtotal"));
            }
            x.append("</band></groupFooter>\n</group>\n");
        }
        x.append("<title><band height=\"50\">").append(texto(0, 4, cw, 26, o.titulo, 16, true, "Center"))
         .append("<textField pattern=\"dd/MM/yyyy HH:mm\"><reportElement x=\"0\" y=\"32\" width=\"").append(cw).append("\" height=\"14\" uuid=\"").append(UUID.randomUUID()).append("\"/>")
         .append("<textElement textAlignment=\"Center\"><font size=\"8\"/></textElement><textFieldExpression><![CDATA[\"Emitido em \" + new java.text.SimpleDateFormat(\"dd/MM/yyyy HH:mm\").format(new java.util.Date())]]></textFieldExpression></textField>")
         .append("</band></title>\n");
        x.append("<columnHeader><band height=\"22\">");
        int px = 0;
        for (int i = 0; i < colunas.size(); i++) {
            x.append(texto(px, 2, larg[i], 18, colunas.get(i).rotulo, 0, true, colunas.get(i).numero() ? "Right" : "Left"));
            px += larg[i];
        }
        x.append(linha(0, 21, cw)).append("</band></columnHeader>\n");
        x.append("<detail><band height=\"18\">");
        px = 0;
        for (int i = 0; i < colunas.size(); i++) { x.append(campo(px, 0, larg[i], 18, colunas.get(i), false)); px += larg[i]; }
        x.append("</band></detail>\n");
        x.append("<pageFooter><band height=\"20\">").append(rodapePagina(cw)).append("</band></pageFooter>\n");
        if (!totais.isEmpty()) {
            x.append("<summary><band height=\"26\">").append(linha(0, 2, cw)).append(totaisNaLinha(colunas, larg, totais, "TOTAL_", 6, "Total geral"))
             .append("</band></summary>\n");
        }
    }

    private static String totaisNaLinha(List<Campo> colunas, int[] larg, List<Campo> totais, String prefixo, int y, String rotulo) {
        StringBuilder x = new StringBuilder();
        int px = 0, primeiro = -1;
        for (int i = 0; i < colunas.size(); i++) if (totais.contains(colunas.get(i)) && primeiro < 0) primeiro = i;
        int larguraRotulo = 0;
        for (int i = 0; i < Math.max(0, primeiro); i++) larguraRotulo += larg[i];
        if (larguraRotulo >= 40) x.append(texto(0, y, larguraRotulo, 16, rotulo + ":", 0, true, "Right"));
        for (int i = 0; i < colunas.size(); i++) {
            Campo c = colunas.get(i);
            if (totais.contains(c))
                x.append("<textField pattern=\"").append(c.decimal() ? "#,##0.00" : "#,##0").append("\"><reportElement x=\"").append(px).append("\" y=\"").append(y)
                 .append("\" width=\"").append(larg[i]).append("\" height=\"16\" uuid=\"").append(UUID.randomUUID()).append("\"/>")
                 .append("<box rightPadding=\"3\"/><textElement textAlignment=\"Right\" verticalAlignment=\"Middle\"><font isBold=\"true\"/></textElement>")
                 .append("<textFieldExpression><![CDATA[$V{").append(prefixo).append(c.nome).append("}]]></textFieldExpression></textField>");
            px += larg[i];
        }
        return x.toString();
    }

    private static void etiquetas(StringBuilder x, Opcoes o, int larguraColuna) {
        int h = Math.max(30, o.alturaEtiqueta), y = 4, n = 0;
        StringBuilder corpo = new StringBuilder();
        corpo.append("<rectangle radius=\"4\"><reportElement x=\"0\" y=\"0\" width=\"").append(larguraColuna).append("\" height=\"").append(h - 6)
             .append("\" forecolor=\"#BFBFBF\" uuid=\"").append(UUID.randomUUID()).append("\"/><graphicElement><pen lineWidth=\"0.5\"/></graphicElement></rectangle>");
        for (Campo c : o.campos) {
            if (y + 14 > h - 8) break;
            boolean primeiro = n++ == 0;
            corpo.append(campo(6, y, larguraColuna - 12, primeiro ? 16 : 13, c, primeiro).replace(" textAdjust=\"StretchHeight\"", "").replace("textAlignment=\"Right\" ", ""));
            y += primeiro ? 17 : 14;
        }
        x.append("<detail><band height=\"").append(h).append("\">").append(corpo).append("</band></detail>\n");
    }

    private static void ficha(StringBuilder x, Opcoes o, int cw) {
        x.append("<group name=\"Registro\" isStartNewPage=\"true\"><groupExpression><![CDATA[$V{REPORT_COUNT}]]></groupExpression></group>\n");
        x.append("<title><band height=\"40\">").append(texto(0, 5, cw, 28, o.titulo, 16, true, "Left")).append(linha(0, 36, cw)).append("</band></title>\n");
        int y = 6;
        StringBuilder det = new StringBuilder();
        for (Campo c : o.campos) {
            det.append(texto(0, y, 150, 18, c.rotulo + ":", 0, true, "Left"));
            Campo semAlinhar = new Campo(c.nome, c.classe, c.rotulo, false);
            det.append(campo(155, y, Math.min(cw - 155, 320), 18, semAlinhar, false).replace("textAlignment=\"Right\" ", ""));
            y += 22;
        }
        x.append("<detail><band height=\"").append(Math.max(y + 4, 20)).append("\">").append(det).append("</band></detail>\n");
        x.append("<pageFooter><band height=\"20\">").append(rodapePagina(cw)).append("</band></pageFooter>\n");
    }

    /** Larguras das colunas: números e datas com largura fixa, textos dividem o resto. */
    static int[] larguras(List<Campo> cs, int total) {
        int[] l = new int[cs.size()];
        int fixo = 0, textos = 0;
        for (int i = 0; i < cs.size(); i++) {
            Campo c = cs.get(i);
            l[i] = c.data() ? 75 : c.decimal() ? 85 : c.numero() ? 60 : 0;
            if (l[i] == 0) textos++; else fixo += l[i];
        }
        if (fixo > total || textos == 0) {
            int cada = cs.isEmpty() ? total : total / cs.size();
            for (int i = 0; i < l.length; i++) l[i] = cada;
        } else for (int i = 0; i < l.length; i++) if (l[i] == 0) l[i] = (total - fixo) / textos;
        int soma = 0;
        for (int v : l) soma += v;
        if (l.length > 0) l[l.length - 1] += total - soma;
        return l;
    }

    private static String texto(int x, int y, int w, int h, String t, int tamanho, boolean negrito, String alinhar) {
        return "<staticText><reportElement x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"" + h + "\" uuid=\"" + UUID.randomUUID() + "\"/>"
            + "<box leftPadding=\"3\" rightPadding=\"3\"/><textElement textAlignment=\"" + alinhar + "\" verticalAlignment=\"Middle\">"
            + "<font" + (tamanho > 0 ? " size=\"" + tamanho + "\"" : "") + (negrito ? " isBold=\"true\"" : "") + "/></textElement>"
            + "<text><![CDATA[" + t.replace("]]>", "") + "]]></text></staticText>";
    }

    private static String campo(int x, int y, int w, int h, Campo c, boolean negrito) {
        String padrao = c.decimal() ? "#,##0.00" : c.data() ? (c.classe.endsWith("Timestamp") ? "dd/MM/yyyy HH:mm" : "dd/MM/yyyy") : "";
        return "<textField textAdjust=\"StretchHeight\"" + (padrao.isEmpty() ? "" : " pattern=\"" + padrao + "\"") + " isBlankWhenNull=\"true\">"
            + "<reportElement x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"" + h + "\" uuid=\"" + UUID.randomUUID() + "\"/>"
            + "<box leftPadding=\"3\" rightPadding=\"3\"/><textElement " + (c.numero() ? "textAlignment=\"Right\" " : "") + "verticalAlignment=\"Middle\">"
            + (negrito ? "<font isBold=\"true\"/>" : "") + "</textElement>"
            + "<textFieldExpression><![CDATA[$F{" + c.nome + "}]]></textFieldExpression></textField>";
    }

    private static String linha(int x, int y, int w) {
        return "<line><reportElement x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"1\" forecolor=\"#7F8C9A\" uuid=\"" + UUID.randomUUID() + "\"/>"
            + "<graphicElement><pen lineWidth=\"0.75\"/></graphicElement></line>";
    }

    private static String rodapePagina(int cw) {
        return "<textField><reportElement x=\"" + (cw - 200) + "\" y=\"2\" width=\"150\" height=\"16\" uuid=\"" + UUID.randomUUID() + "\"/>"
            + "<textElement textAlignment=\"Right\" verticalAlignment=\"Middle\"><font size=\"8\"/></textElement>"
            + "<textFieldExpression><![CDATA[\"Página \" + $V{PAGE_NUMBER} + \" de\"]]></textFieldExpression></textField>"
            + "<textField evaluationTime=\"Report\"><reportElement x=\"" + (cw - 50) + "\" y=\"2\" width=\"50\" height=\"16\" uuid=\"" + UUID.randomUUID() + "\"/>"
            + "<textElement verticalAlignment=\"Middle\"><font size=\"8\"/></textElement>"
            + "<textFieldExpression><![CDATA[\" \" + $V{PAGE_NUMBER}]]></textFieldExpression></textField>";
    }

    private static String valorComoTexto(Campo c, String nome) {
        if (c != null && c.data()) return "($F{" + nome + "} == null ? \"\" : new java.text.SimpleDateFormat(\"dd/MM/yyyy\").format($F{" + nome + "}))";
        return "String.valueOf($F{" + nome + "})";
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    // ------------------------------------------------------------------ modelos do usuário

    /** Pasta dos modelos guardados: ~/.jasperlivre/modelos. */
    public static Path pastaDoUsuario() { return Paths.get(System.getProperty("user.home"), ".jasperlivre", "modelos"); }

    public static List<Path> doUsuario() {
        List<Path> l = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(pastaDoUsuario(), "*.jrxml")) { for (Path p : ds) l.add(p); }
        catch (Exception ignorado) { }
        l.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)));
        return l;
    }

    public static Path guardar(String nome, String xml) throws java.io.IOException {
        Files.createDirectories(pastaDoUsuario());
        Path p = pastaDoUsuario().resolve(nome.replaceAll("[\\\\/:*?\"<>|]", "_") + ".jrxml");
        Files.writeString(p, xml, StandardCharsets.UTF_8);
        return p;
    }
}
