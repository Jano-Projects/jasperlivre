package jano.jasperlivre;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Base do modelo do relatório: o documento, a leitura e a gravação do XML, desfazer/refazer, página, seções e elementos. Parte de {@link Relatorio}, dividido em camadas por assunto. */
public abstract class RelatorioBase {

    /** Seções "simples" do relatório: nome no JRXML e nome mostrado ao usuário. */
    public static final String[][] SECOES = {
        {"background", "Fundo"}, {"title", "Título"}, {"pageHeader", "Cabeçalho da página"},
        {"columnHeader", "Cabeçalho da coluna"}, {"detail", "Detalhe"}, {"columnFooter", "Rodapé da coluna"},
        {"pageFooter", "Rodapé da página"}, {"lastPageFooter", "Rodapé da última página"},
        {"summary", "Resumo"}, {"noData", "Sem dados"}};

    /** Ordem exigida pelo schema do JRXML (6.x) para os filhos de &lt;jasperReport&gt;. */
    static final List<String> ORDEM_CONJUNTO = List.of("property", "scriptlet", "parameter", "queryString", "field",
        "sortField", "variable", "filterExpression", "group");
    static final List<String> ORDEM_RUN = List.of("propertyExpression", "datasetParameter", "parametersMapExpression",
        "connectionExpression", "dataSourceExpression", "returnValue");
    static final List<String> ORDEM_RAIZ = List.of("property", "import", "template", "reportFont", "style",
        "subDataset", "scriptlet", "parameter", "queryString", "field", "sortField", "variable", "filterExpression",
        "group", "background", "title", "pageHeader", "columnHeader", "detail", "columnFooter", "pageFooter",
        "lastPageFooter", "summary", "noData");

    public static final String[][] TIPOS_JAVA = {
        {"java.lang.String", "Texto"}, {"java.lang.Integer", "Inteiro"}, {"java.lang.Long", "Inteiro longo"},
        {"java.math.BigDecimal", "Decimal (valores)"}, {"java.lang.Double", "Decimal (double)"},
        {"java.util.Date", "Data"}, {"java.sql.Timestamp", "Data e hora"}, {"java.lang.Boolean", "Sim/Não"}};

    /** Uma faixa (band) visível no designer. */
    public static final class Faixa {
        public final String secao, rotulo;
        public final Element banda;
        Faixa(String secao, String rotulo, Element banda) { this.secao = secao; this.rotulo = rotulo; this.banda = banda; }
    }

    Document doc;
    final Deque<String> pilhaDesfazer = new ArrayDeque<>(), pilhaRefazer = new ArrayDeque<>();
    String ultimaChave; private long ultimoTempo;
    boolean modificado;
    final List<Runnable> ouvintes = new ArrayList<>();


    /** O arquivo está no formato do JasperReports 7 (o documento na memória é a tradução para o formato 6). */
    boolean origem7;
    /** Formato 7 que o tradutor não conseguiu traduzir: só a aba XML edita (o documento é o original). */
    String motivoSoXml;

    /** Guarda o documento lido; um relatório do formato 7 é traduzido para o formato 6 (ver {@link Formato7}). */
    void abrir(Document lido) {
        origem7 = Formato7.ehFormato7(lido);
        motivoSoXml = null;
        if (!origem7) { doc = lido; return; }
        try {
            doc = Formato7.para6(lido);
        } catch (Formato7.NaoConverte e) {
            doc = lido;
            motivoSoXml = e.getMessage();
        }
    }


    // ------------------------------------------------------------------ XML

    /**
     * UTF-16 pela marca do começo; UTF-8; e, se não for, a codificação do cabeçalho. ISO-8859-1 é lido como
     * Windows-1252, que tem os mesmos acentos e também as aspas curvas, o travessão e o € que os programas do Windows gravam.
     */
    private static String decodificar(byte[] b) {
        if (b.length > 1 && (b[0] == (byte) 0xFF && b[1] == (byte) 0xFE || b[0] == (byte) 0xFE && b[1] == (byte) 0xFF)) return new String(b, StandardCharsets.UTF_16);
        if (b.length > 3 && b[0] == '<' && b[1] == 0) return new String(b, StandardCharsets.UTF_16LE);
        if (b.length > 3 && b[0] == 0 && b[1] == '<') return new String(b, StandardCharsets.UTF_16BE);
        try { return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString(); }
        catch (java.nio.charset.CharacterCodingException naoEhUtf8) { /* segue pelo cabeçalho */ }
        java.nio.charset.Charset windows = java.nio.charset.Charset.forName("windows-1252"), c = windows;
        Matcher m = Pattern.compile("^\\s*<\\?xml[^>]*?encoding=[\"']([^\"']+)").matcher(new String(b, 0, Math.min(b.length, 300), StandardCharsets.ISO_8859_1));
        if (m.find()) try { c = java.nio.charset.Charset.forName(m.group(1).trim()); } catch (IllegalArgumentException desconhecida) { c = windows; }
        return new String(b, c.equals(StandardCharsets.ISO_8859_1) || c.equals(StandardCharsets.US_ASCII) || c.name().startsWith("UTF") ? windows : c);
    }

    /** O texto de um .jrxml, em qualquer codificação comum. Ao gravar, ele sempre sai em UTF-8. */
    public static String lerArquivo(java.nio.file.Path p) throws java.io.IOException {
        String s = decodificar(java.nio.file.Files.readAllBytes(p));
        if (s.startsWith("\uFEFF")) s = s.substring(1);
        // daqui em diante o texto segue como UTF-8: o cabeçalho antigo trocaria os acentos
        return s.replaceFirst("^(\\s*<\\?xml[^>]*?encoding=)([\"'])[^\"']*\\2", "$1$2UTF-8$2");
    }

    /**
     * Grava num arquivo temporário ao lado e só então o põe no lugar do antigo: se faltar espaço, cair a rede ou
     * o computador desligar no meio, o relatório que já existia continua inteiro. As quebras de linha seguem as do
     * arquivo que já existe (Windows ou Linux), para o controle de versões não mostrar o arquivo inteiro como mudado.
     */
    public static void gravarArquivo(java.nio.file.Path destino, String texto) throws java.io.IOException {
        java.nio.file.Path real = java.nio.file.Files.exists(destino) ? destino.toRealPath() : destino.toAbsolutePath();
        if (java.nio.file.Files.exists(real) && !java.nio.file.Files.isWritable(real)) throw new java.nio.file.AccessDeniedException(real.toString());
        texto = texto.replace("\r\n", "\n");
        if (java.nio.file.Files.exists(real) && usaQuebraDoWindows(real)) texto = texto.replace("\n", "\r\n");
        java.nio.file.Path tmp = real.resolveSibling("." + real.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try { java.nio.file.Files.createFile(tmp); }
        catch (java.io.IOException semPermissaoNaPasta) { java.nio.file.Files.writeString(real, texto, StandardCharsets.UTF_8); return; }
        try {
            java.nio.file.Files.writeString(tmp, texto, StandardCharsets.UTF_8);
            if (java.nio.file.Files.exists(real) && java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
                try { java.nio.file.Files.setPosixFilePermissions(tmp, java.nio.file.Files.getPosixFilePermissions(real)); }
                catch (java.io.IOException | UnsupportedOperationException ignorado) { /* pasta de rede sem permissões do Linux */ }
            try { java.nio.file.Files.move(tmp, real, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException e) { java.nio.file.Files.move(tmp, real, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        } finally { java.nio.file.Files.deleteIfExists(tmp); }
    }

    private static boolean usaQuebraDoWindows(java.nio.file.Path p) throws java.io.IOException {
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(p)) {
            byte[] b = in.readNBytes(64 * 1024);
            for (int i = 0; i < b.length; i++) if (b[i] == '\n') return i > 0 && (b[i - 1] == '\r' || i > 1 && b[i - 1] == 0 && b[i - 2] == '\r');   // em UTF-16 há um zero entre os dois
            return false;
        }
    }

    static Document parse(String xml) throws Exception {
        // um .jrxml recebido de fora não pode fazer o editor ler outros arquivos do computador (nem da rede)
        Document d = Xml.leitor().parse(new org.xml.sax.InputSource(new java.io.StringReader(xml.startsWith("\uFEFF") ? xml.substring(1) : xml)));   // já é texto: a codificação do cabeçalho não vale mais
        if (!"jasperReport".equals(d.getDocumentElement().getTagName()))
            throw new IllegalArgumentException("o elemento raiz não é <jasperReport>");
        return d;
    }

    /**
     * O texto do arquivo, no formato em que ele foi aberto: é o que se grava, o que a aba XML mostra e o que vai
     * para a compilação e a prévia. Num relatório do formato 7, é a tradução de volta do documento editado.
     */
    public String texto() {
        if (!origem7 || motivoSoXml != null) return xml();
        return serializar(Formato7.para7(doc));
    }

    /** Serializa o documento da memória (no formato 6, mesmo para os relatórios do formato 7). */
    public String xml() { return serializar(doc); }

    /** Serializa um documento com indentação limpa. */
    static String serializar(Document doc) {
        try {
            limparEspacos(doc.getDocumentElement());
            doc.setXmlStandalone(true);
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            t.setOutputProperty(OutputKeys.INDENT, "yes");
            t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
            if (doc.getDoctype() != null && doc.getDoctype().getSystemId() != null) {
                t.setOutputProperty(OutputKeys.DOCTYPE_SYSTEM, doc.getDoctype().getSystemId());
                if (doc.getDoctype().getPublicId() != null) t.setOutputProperty(OutputKeys.DOCTYPE_PUBLIC, doc.getDoctype().getPublicId());
            }
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(doc), new StreamResult(w));
            return w.toString().replace("\r\n", "\n").replaceFirst("\\?><", "?>\n<").replaceAll("--><", "-->\n<");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void limparEspacos(Element e) {
        boolean temFilhoElemento = false;
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element) { temFilhoElemento = true; break; }
        for (Node n = e.getFirstChild(); n != null; ) {
            Node prox = n.getNextSibling();
            if (temFilhoElemento && n.getNodeType() == Node.TEXT_NODE && n.getNodeValue().isBlank()) e.removeChild(n);
            else if (n instanceof Element) limparEspacos((Element) n);
            n = prox;
        }
    }

    /** Substitui todo o conteúdo (ex.: edição na aba XML, no formato do arquivo). */
    public void substituir(String xml) throws Exception {
        Document novo = parse(xml);
        antesDeAlterar(null);
        boolean era7 = origem7;
        String eraSoXml = motivoSoXml;
        abrir(novo);
        // desfazer volta ao documento anterior, que é do formato de antes
        if (era7 != origem7 || (eraSoXml == null) != (motivoSoXml == null)) { pilhaDesfazer.clear(); pilhaRefazer.clear(); }
        alterado();
    }

    /** Atualiza (ou cria) o comentário de cabeçalho com a versão do JasperReports usada. */
    public void marcarVersao(String versaoApp, String versaoJr) {
        if (versaoJr == null) return;
        for (Node n = doc.getFirstChild(); n != null; n = n.getNextSibling())
            if (n.getNodeType() == Node.COMMENT_NODE && n.getNodeValue().contains("JasperReports Library version")) { doc.removeChild(n); break; }
        doc.insertBefore(doc.createComment(" Created with JasperLivre " + versaoApp + " using JasperReports Library version " + versaoJr + " "),
            doc.getDocumentElement());
    }

    /** Lê a versão do JasperReports registrada no comentário de cabeçalho (Jaspersoft Studio ou JasperLivre). */
    public static String versaoDeclarada(String xml) {
        Matcher m = Pattern.compile("JasperReports Library version ([0-9][0-9.]*[0-9])").matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    /** O arquivo está no formato do JasperReports 7 (&lt;element kind="..."&gt;): é gravado de volta nesse formato. */
    public boolean formato7() { return origem7; }

    /**
     * Relatório do formato 7 com algo que o tradutor não conhece fora dos elementos: o designer e os painéis não
     * editam, só a aba XML. Devolve o motivo, ou null quando o designer edita normalmente.
     */
    public String soXml() { return motivoSoXml; }

    /** Há elementos do formato 7 que o editor só move e redimensiona (gráficos, tabelas, componentes...)? */
    public boolean temReservados() {
        org.w3c.dom.NodeList l = doc.getElementsByTagName("genericElement");
        for (int i = 0; i < l.getLength(); i++) if (Formato7.ehReservado((Element) l.item(i))) return true;
        return false;
    }


    // ------------------------------------------------------------------ desfazer / ouvintes

    /** Chamar antes de qualquer alteração. Alterações seguidas com a mesma chave (ex.: girar um spinner) viram um só passo. */
    public void antesDeAlterar(String chave) {
        if (emLote) return;                       // dentro de um lote, só o primeiro estado é guardado
        long agora = System.currentTimeMillis();
        if (chave != null && chave.equals(ultimaChave) && agora - ultimoTempo < 1200) { ultimoTempo = agora; return; }
        ultimaChave = chave; ultimoTempo = agora;
        pilhaDesfazer.push(xml());
        while (pilhaDesfazer.size() > 100) pilhaDesfazer.removeLast();
        pilhaRefazer.clear();
    }

    boolean emLote;

    /** Executa várias alterações como um só passo de desfazer (ex.: uma ação do Aprendiz que cria o campo e a coluna). */
    public <T> T emUmPasso(java.util.function.Supplier<T> alteracoes) {
        if (emLote) return alteracoes.get();
        String antes = xml();
        emLote = true;
        try {
            T r = alteracoes.get();
            if (!xml().equals(antes)) {
                pilhaDesfazer.push(antes);
                while (pilhaDesfazer.size() > 100) pilhaDesfazer.removeLast();
                pilhaRefazer.clear();
                ultimaChave = null;
            }
            return r;
        } finally {
            emLote = false;
        }
    }

    public void alterado() { modificado = true; ouvintes.forEach(Runnable::run); }
    public void aoAlterar(Runnable r) { ouvintes.add(r); }
    public boolean isModificado() { return modificado; }
    public void marcarSalvo() { modificado = false; }
    public boolean podeDesfazer() { return !pilhaDesfazer.isEmpty(); }
    public boolean podeRefazer() { return !pilhaRefazer.isEmpty(); }

    public void desfazer() { trocar(pilhaDesfazer, pilhaRefazer); }
    public void refazer() { trocar(pilhaRefazer, pilhaDesfazer); }
    void trocar(Deque<String> de, Deque<String> para) {
        if (de.isEmpty()) return;
        try { para.push(xml()); doc = parse(de.pop()); ultimaChave = null; alterado(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }


    // ------------------------------------------------------------------ utilidades DOM

    public Document doc() { return doc; }
    public Element raiz() { return doc.getDocumentElement(); }

    public static int num(Element e, String attr, int padrao) {
        if (e == null) return padrao;
        try { return (int) Math.round(Double.parseDouble(e.getAttribute(attr))); } catch (Exception x) { return padrao; }
    }

    public static List<Element> filhos(Element p, String nome) {
        List<Element> l = new ArrayList<>();
        if (p == null) return l;
        for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && (nome == null || nome.equals(((Element) n).getTagName()))) l.add((Element) n);
        return l;
    }

    public static Element filho(Element p, String nome) {
        List<Element> l = filhos(p, nome);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Insere 'novo' em 'pai' respeitando a ordem de nomes informada. */
    static void inserirOrdenado(Element pai, Element novo, List<String> ordem) {
        int idx = ordem.indexOf(novo.getTagName());
        for (Element f : filhos(pai, null)) {
            int i = ordem.indexOf(f.getTagName());
            if (i > idx) { pai.insertBefore(novo, f); return; }
        }
        pai.appendChild(novo);
    }

    Element criar(String nome) { return doc.createElement(nome); }


    // ------------------------------------------------------------------ página

    public String nome() { return raiz().getAttribute("name"); }
    public int larguraPagina() { return num(raiz(), "pageWidth", 595); }
    public int alturaPagina() { return num(raiz(), "pageHeight", 842); }
    public int margem(String lado) { return num(raiz(), lado + "Margin", 20); }
    public boolean paisagem() {
        String o = raiz().getAttribute("orientation");
        return o.isEmpty() ? larguraPagina() > alturaPagina() : o.equalsIgnoreCase("Landscape");
    }
    public int larguraColuna() {
        int c = num(raiz(), "columnWidth", -1);
        return c > 0 ? c : larguraPagina() - margem("left") - margem("right");
    }

    public void definirPagina(int largura, int altura, boolean paisagem, int esq, int dir, int topo, int base) {
        antesDeAlterar(null);
        Element r = raiz();
        r.setAttribute("pageWidth", "" + largura);
        r.setAttribute("pageHeight", "" + altura);
        r.setAttribute("orientation", paisagem ? "Landscape" : "Portrait");
        r.setAttribute("leftMargin", "" + esq); r.setAttribute("rightMargin", "" + dir);
        r.setAttribute("topMargin", "" + topo); r.setAttribute("bottomMargin", "" + base);
        int colunas = Math.max(1, num(r, "columnCount", 1));
        int espaco = num(r, "columnSpacing", 0);
        r.setAttribute("columnWidth", "" + Math.max(1, (largura - esq - dir - espaco * (colunas - 1)) / colunas));
        alterado();
    }

    public void renomear(String nome) { antesDeAlterar("nome"); raiz().setAttribute("name", nome); alterado(); }


    // ------------------------------------------------------------------ seções e faixas

    public static String rotuloSecao(String secao) {
        for (String[] s : SECOES) if (s[0].equals(secao)) return s[1];
        return secao;
    }

    /** Faixas na ordem em que aparecem na impressão (inclui grupos). */
    public List<Faixa> faixas() {
        List<Faixa> l = new ArrayList<>();
        Element r = raiz();
        List<Element> grupos = filhos(r, "group");
        for (String s : new String[]{"background", "title", "pageHeader", "columnHeader"}) adicionarSecao(l, r, s);
        for (Element g : grupos) for (Element b : filhos(filho(g, "groupHeader"), "band"))
            l.add(new Faixa("groupHeader", "Cabeçalho do grupo " + g.getAttribute("name"), b));
        adicionarSecao(l, r, "detail");
        for (int i = grupos.size() - 1; i >= 0; i--) for (Element b : filhos(filho(grupos.get(i), "groupFooter"), "band"))
            l.add(new Faixa("groupFooter", "Rodapé do grupo " + grupos.get(i).getAttribute("name"), b));
        for (String s : new String[]{"columnFooter", "pageFooter", "lastPageFooter", "summary", "noData"}) adicionarSecao(l, r, s);
        return l;
    }

    void adicionarSecao(List<Faixa> l, Element r, String s) {
        List<Element> bandas = filhos(filho(r, s), "band");
        for (int i = 0; i < bandas.size(); i++)
            l.add(new Faixa(s, rotuloSecao(s) + (bandas.size() > 1 ? " " + (i + 1) : ""), bandas.get(i)));
    }

    public boolean temSecao(String secao) { return filho(raiz(), secao) != null; }

    public void criarSecao(String secao, int altura) {
        if (temSecao(secao)) return;
        antesDeAlterar(null);
        Element s = criar(secao), b = criar("band");
        b.setAttribute("height", "" + altura);
        s.appendChild(b);
        inserirOrdenado(raiz(), s, ORDEM_RAIZ);
        alterado();
    }

    public void removerSecao(String secao) {
        Element s = filho(raiz(), secao);
        if (s == null) return;
        antesDeAlterar(null);
        raiz().removeChild(s);
        alterado();
    }

    public Element bandaDaSecao(String secao) { return filho(filho(raiz(), secao), "band"); }

    public static int altura(Element banda) { return num(banda, "height", 0); }


    // ------------------------------------------------------------------ elementos

    public static Element reportElement(Element el) {
        Element re = filho(el, "reportElement");
        if (re == null && el != null && el.getTagName().endsWith("Chart")) re = filho(filho(el, "chart"), "reportElement");   // gráficos: <chart><reportElement/>
        return re;
    }

    /** Elementos gráficos diretos de uma banda ou frame. */
    public static List<Element> elementos(Element container) {
        List<Element> l = new ArrayList<>();
        for (Element e : filhos(container, null)) if (reportElement(e) != null) l.add(e);
        return l;
    }

    /** Maior "base" (y + altura) dos elementos de uma banda: a banda não pode ser menor que isso. */
    public static int alturaMinima(Element banda) {
        int m = 0;
        for (Element e : elementos(banda)) { Element re = reportElement(e); m = Math.max(m, num(re, "y", 0) + num(re, "height", 0)); }
        return m;
    }

    /** Nome, para a tela, de um elemento do formato 7 que o editor só move e redimensiona. */
    static String nomeReservado(String kind) {
        switch (kind) {
            case "chart": return "Gráfico (formato 7)";
            case "crosstab": return "Tabela cruzada (formato 7)";
            case "component": return "Componente (formato 7)";
            case "generic": return "Elemento genérico (formato 7)";
            default: return "Elemento do formato 7 (" + kind + ")";
        }
    }

    public static String tipoAmigavel(Element el) {
        switch (tipo(el)) {
            case "staticText": return "Texto fixo";
            case "textField": return "Campo (expressão)";
            case "line": return "Linha";
            case "rectangle": return "Retângulo";
            case "ellipse": return "Elipse";
            case "image": return "Imagem";
            case "frame": return "Moldura";
            case "subreport": return "Sub-relatório";
            case "break": return "Column".equals(el.getAttribute("type")) ? "Quebra de coluna" : "Quebra de página";
            case "barcode": return "Código de barras";
            case "qrcode": return "QR Code";
            case "table": return "Tabela";
            case "list": return "Lista";
            case "crosstab": return "Tabela cruzada";
            case "chart": return nomeGrafico(el.getTagName());
            case "component": return "Componente";
            case "genericElement": return Formato7.ehReservado(el) ? nomeReservado(Formato7.tipoReservado(el)) : "Elemento genérico";
            default: return el.getTagName();
        }
    }


    // ------------------------------------------------------------------ ordem (frente e fundo)

    /** Traz para a frente (último no container) ou manda para o fundo (primeiro). */
    public void ordem(List<Element> els, boolean frente) {
        antesDeAlterar(null);
        List<Element> lista = new ArrayList<>(els);
        if (!frente) Collections.reverse(lista);
        for (Element el : lista) {
            Element pai = (Element) el.getParentNode();
            if (frente) pai.appendChild(el);
            else {
                Node primeiro = null;
                for (Element c : elementos(pai)) { primeiro = c; break; }
                if (primeiro != null && primeiro != el) pai.insertBefore(el, primeiro);
            }
        }
        alterado();
    }

    public static String nomeGrafico(String tag) {
        for (String[] g : GRAFICOS) if (g[0].equals(tag)) return "Gráfico de " + g[1].toLowerCase();
        return "Gráfico";
    }

    /** Tipo lógico do elemento (o componente de código de barras e o QR Code são componentElement no XML). */
    public static String tipo(Element el) {
        if (el.getTagName().endsWith("Chart")) return "chart";
        if (!el.getTagName().equals("componentElement")) return el.getTagName();
        Element c = componente(el);
        if (c == null) return "component";
        String nome = c.getTagName().substring(c.getTagName().indexOf(':') + 1);
        if (nome.equals("QRCode")) return "qrcode";
        if (nome.equals("table")) return "table";
        if (nome.equals("list")) return "list";
        if (nome.equals("barbecue") || nome.matches("Codabar|Code128|Code39|EAN128|EAN13|EAN8|UPCA|UPCE|Interleaved2Of5|Royal\\w*|USPS\\w*|POSTNET|PDF417|DataMatrix|Code\\w*"))
            return "barcode";
        return "component";
    }

    /** Conteúdo editável de um elemento de texto (texto fixo ou expressão). */
    public static String conteudo(Element el) {
        Element c = filho(el, el.getTagName().equals("staticText") ? "text" : "textFieldExpression");
        return c == null ? "" : c.getTextContent();
    }

    public static boolean ehTexto(Element el) { return el.getTagName().equals("staticText") || el.getTagName().equals("textField"); }

    /** O componente dentro de um componentElement (o primeiro filho depois do reportElement). */
    public static Element componente(Element el) {
        for (Element f : filhos(el, null)) if (!f.getTagName().equals("reportElement")) return f;
        return null;
    }

    /** Tipos de gráfico editáveis: tag, nome. */
    public static final String[][] GRAFICOS = {{"pieChart", "Pizza"}, {"barChart", "Barras"}, {"stackedBarChart", "Barras empilhadas"},
        {"lineChart", "Linhas"}, {"areaChart", "Área"}};
}
