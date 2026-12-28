package jano.jasperlivre;

import java.io.*;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.nio.charset.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prévia real: o relatório é preenchido e desenhado pelo próprio JasperReports, numa JVM separada
 * com a versão escolhida (como na compilação), com dados de exemplo ou de um arquivo CSV.
 * Não há conexão com banco de dados: consultas, sub-relatórios e listas que dependem da conexão
 * saem vazios. O resultado é um PDF e uma imagem PNG por página.
 */
public final class Previa {

    private Previa() {}

    /** Resultado da geração: páginas (PNG), PDF e mensagens. */
    public static final class Resultado {
        public final List<Path> paginas = new ArrayList<>();
        public Path pdf;
        Path pasta;
        public final List<String> avisos = new ArrayList<>();
        public String erro;
        public boolean ok() { return erro == null && pdf != null && Files.exists(pdf); }
    }

    /** Pastas com as páginas e o PDF gerados: podem ter dados reais (CSV), então saem do disco quando não são mais usadas. */
    private static final Set<Path> TEMPORARIAS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { for (Path p : TEMPORARIAS) apagar(p); }, "previa-limpeza"));
    }

    /** Apaga os arquivos de uma prévia que não está mais na tela. */
    static void descartar(Resultado r) {
        if (r != null && r.pasta != null) apagar(r.pasta);
    }

    static void apagar(Path pasta) {
        boolean[] sobrou = {false};
        try (java.util.stream.Stream<Path> s = Files.walk(pasta)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException aberto) { sobrou[0] = true; } });
        } catch (IOException | UncheckedIOException e) { sobrou[0] = Files.exists(pasta); }
        if (!sobrou[0]) TEMPORARIAS.remove(pasta);   // o que ficou preso (PDF aberto no leitor) é tentado de novo ao sair
    }

    /** Processo em andamento (para poder cancelar). */
    static volatile Process atual;

    public static void cancelar() {
        Process p = atual;
        if (p != null) p.destroyForcibly();
    }

    /** Uma JVM com a versão escolhida do JasperReports e o JasperLivre, na pasta do relatório. */
    static Process processo(Compilador.Versao v, Path pastaRelatorio, String... argumentos) throws IOException {
        String app = Paths.get(System.getProperty("jasperlivre.jar", Compilador.pastaDoApp().resolve("jasperlivre.jar").toString())).toString();
        String cp = v.pasta.toString() + File.separator + "*" + File.pathSeparator + (Files.exists(Paths.get(app)) ? app : Compilador.pastaDoApp().toString());
        List<String> c = new ArrayList<>(List.of(Compilador.java(), "-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8", "-cp", cp, App.class.getName()));
        c.addAll(List.of(argumentos));
        ProcessBuilder pb = new ProcessBuilder(c).redirectErrorStream(true);
        if (pastaRelatorio != null && Files.isDirectory(pastaRelatorio)) pb.directory(pastaRelatorio.toFile());
        return pb.start();
    }

    /**
     * Gera a prévia. dados: caminho de um CSV, ou "exemplo:N" (N linhas inventadas a partir dos tipos dos campos).
     * pastaRelatorio: diretório de trabalho do processo (caminhos relativos de imagens e sub-relatórios).
     */
    public static Resultado gerar(Compilador.Versao v, String xml, Path pastaRelatorio, String dados, Map<String, String> parametros,
                                  Consumer<String> log) throws IOException, InterruptedException {
        Path pasta = Files.createTempDirectory("jasperlivre-previa-");
        TEMPORARIAS.add(pasta);
        Path jrxml = pasta.resolve("relatorio.jrxml");
        Files.writeString(jrxml, xml, StandardCharsets.UTF_8);
        Path props = pasta.resolve("parametros.properties");
        Properties p = new Properties();
        p.putAll(parametros);
        try (Writer w = Files.newBufferedWriter(props, StandardCharsets.UTF_8)) { p.store(w, "JasperLivre: parametros da previa"); }
        Path saida = pasta.resolve("saida");
        Files.createDirectories(saida);

        Resultado r = new Resultado();
        r.pasta = pasta;
        Process proc = processo(v, pastaRelatorio, "--prever", jrxml.toString(), dados, saida.toString(), props.toString());
        atual = proc;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = in.readLine()) != null) {
                if (linha.startsWith("PAGINA: ")) r.paginas.add(Paths.get(linha.substring(8)));
                else if (linha.startsWith("PDF: ")) r.pdf = Paths.get(linha.substring(5));
                else if (linha.startsWith("AVISO: ")) { r.avisos.add(linha.substring(7)); log.accept("⚠ " + linha.substring(7)); }
                else if (linha.startsWith("ERRO: ")) { r.erro = linha.substring(6); log.accept("✘ " + r.erro); }
                else if (!linha.startsWith("Picked up")) log.accept(linha);
            }
        } finally { atual = null; }
        int rc = proc.waitFor();
        if (rc != 0 && r.erro == null) r.erro = rc == 137 || rc == 1 && r.pdf == null ? "A geração foi interrompida." : "A geração falhou (código " + rc + ").";
        return r;
    }

    /**
     * Ajustes só na cópia da prévia (o arquivo do usuário não muda): imagem que não for encontrada vira
     * um ícone em vez de interromper tudo, já que logotipos costumam estar em outro computador ou no banco.
     */
    static String prepararXml(String xml, Consumer<String> log) {
        try {
            Relatorio r = new Relatorio(xml);
            org.w3c.dom.NodeList imgs = r.raiz().getOwnerDocument().getElementsByTagName("image");
            int n = 0;
            for (int i = 0; i < imgs.getLength(); i++) {
                org.w3c.dom.Element img = (org.w3c.dom.Element) imgs.item(i);
                if (img.getAttribute("onErrorType").isEmpty() || img.getAttribute("onErrorType").equals("Error")) { img.setAttribute("onErrorType", "Icon"); n++; }
            }
            if (n > 0) log.accept("(na prévia, imagens não encontradas aparecem como um ícone, em vez de interromper a geração)");
            org.w3c.dom.NodeList subs = r.raiz().getOwnerDocument().getElementsByTagName("subreportExpression");
            for (int i = 0; i < subs.getLength(); i++) {
                org.w3c.dom.Element e = (org.w3c.dom.Element) subs.item(i);
                String t = e.getTextContent().trim();
                if (t.isEmpty()) continue;
                while (e.getFirstChild() != null) e.removeChild(e.getFirstChild());
                e.appendChild(e.getOwnerDocument().createCDATASection("jano.jasperlivre.Previa.subrelatorio(" + t + ")"));
                e.removeAttribute("class");
                n++;
            }
            // listas cujo conjunto de dados roda uma consulta: sem banco na prévia, recebem linhas de exemplo
            int listas = 0;
            org.w3c.dom.NodeList todos = r.raiz().getOwnerDocument().getElementsByTagName("*");
            List<org.w3c.dom.Element> runs = new ArrayList<>();
            for (int i = 0; i < todos.getLength(); i++)
                if (((org.w3c.dom.Element) todos.item(i)).getTagName().endsWith("datasetRun")) runs.add((org.w3c.dom.Element) todos.item(i));
            for (org.w3c.dom.Element run : runs) {
                org.w3c.dom.Element ds = r.conjunto(run.getAttribute("subDataset"));
                org.w3c.dom.Element con = Relatorio.filho(run, "connectionExpression");
                if (ds == null || con == null || Relatorio.consultaDe(ds).isEmpty()) continue;
                org.w3c.dom.Element fonte = run.getOwnerDocument().createElement("dataSourceExpression");
                fonte.appendChild(run.getOwnerDocument().createCDATASection("jano.jasperlivre.Previa.linhasDeExemplo(" + LINHAS_LISTA + ")"));
                run.replaceChild(fonte, con);
                listas++;
            }
            // sub-relatórios com conexão: sem banco, também recebem linhas de exemplo
            for (org.w3c.dom.Element sub : r.subrelatorios()) {
                org.w3c.dom.Element con = Relatorio.filho(sub, "connectionExpression");
                if (con == null) continue;
                org.w3c.dom.Element fonte = sub.getOwnerDocument().createElement("dataSourceExpression");
                fonte.appendChild(sub.getOwnerDocument().createCDATASection("jano.jasperlivre.Previa.linhasDeExemplo(" + LINHAS_LISTA + ")"));
                sub.replaceChild(fonte, con);
                listas++;
            }
            if (listas > 0) log.accept("(na prévia, listas, tabelas, gráficos e sub-relatórios com consulta própria mostram " + LINHAS_LISTA + " linhas de exemplo, já que não há banco)");
            return n + listas > 0 ? r.texto() : xml;
        } catch (Exception e) {
            return xml;
        }
    }

    static final int LINHAS_LISTA = 3;

    /** Usado na cópia da prévia (roda dentro do JasperReports): fonte de dados com linhas de exemplo para uma lista. */
    public static Object linhasDeExemplo(int n) throws ClassNotFoundException {
        Class<?> fonteC = Class.forName("net.sf.jasperreports.engine.JRDataSource");
        List<Map<String, String>> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(null);
        return Proxy.newProxyInstance(Previa.class.getClassLoader(), new Class<?>[]{fonteC}, new FonteDeDados(l, true));
    }

    private static final Set<String> subAvisados = new HashSet<>();
    private static final Object NADA = new Object();

    /**
     * Usado nas expressões de sub-relatório da cópia da prévia (roda dentro do JasperReports):
     * se o arquivo não existe, o sub-relatório fica em branco, com um aviso, em vez de interromper tudo.
     */
    private static final Map<String, Object> subCompilados = new HashMap<>();

    public static Object subrelatorio(Object fonte) {
        if (fonte instanceof String) {
            String caminho = (String) fonte;
            // o .jrxml ao lado, mais novo que o .jasper (ou sem .jasper): compila na hora, só para a prévia
            if (caminho.toLowerCase().endsWith(".jasper")) {
                File jasper = new File(caminho), jrxml = new File(caminho.substring(0, caminho.length() - 7) + ".jrxml");
                if (jrxml.isFile() && (!jasper.isFile() || jrxml.lastModified() > jasper.lastModified())) {
                    String chave = jrxml.getAbsolutePath() + "@" + jrxml.lastModified();
                    Object pronto = subCompilados.get(chave);
                    if (pronto != null) return pronto == NADA ? null : pronto;
                    try {
                        String xml = prepararXml(RelatorioBase.lerArquivo(jrxml.toPath()), m -> { });
                        Object compilado = Class.forName("net.sf.jasperreports.engine.JasperCompileManager").getMethod("compileReport", InputStream.class)
                            .invoke(null, new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
                        subCompilados.put(chave, compilado);
                        System.out.println("AVISO: sub-relatório " + jrxml.getName() + (jasper.isFile() ? " mudou depois do .jasper" : " ainda não foi compilado")
                            + ": compilado só para a prévia. Lembre de compilar tudo (Ctrl+F9) antes de levar ao sistema.");
                        return compilado;
                    } catch (InvocationTargetException e) {
                        Throwable c = e.getCause() == null ? e : e.getCause();
                        System.out.println("AVISO: o sub-relatório " + jrxml.getName() + " não compilou (" + String.valueOf(c.getMessage()).split("\n")[0]
                            + ") — fica em branco na prévia.");
                        subCompilados.put(chave, NADA);
                        return null;
                    } catch (Exception e) {
                        System.out.println("AVISO: não foi possível compilar o sub-relatório " + jrxml.getName() + ": " + e.getMessage());
                        return null;
                    }
                }
            }
            boolean existe = new File(caminho).isFile() || Previa.class.getClassLoader().getResource(caminho) != null;
            if (!existe) {
                if (subAvisados.add(caminho)) System.out.println("AVISO: sub-relatório não encontrado: " + caminho
                    + " — fica em branco na prévia. Compile os sub-relatórios (Ctrl+F9) e confira o parâmetro de caminho.");
                return null;
            }
        }
        return fonte;
    }

    /** CSV modelo: uma coluna por campo, com uma linha de exemplo, para preencher numa planilha. */
    public static String csvModelo(Relatorio rel) {
        StringBuilder cab = new StringBuilder(), lin = new StringBuilder();
        for (org.w3c.dom.Element f : rel.campos()) {
            String n = f.getAttribute("name"), c = f.getAttribute("class").isEmpty() ? "java.lang.String" : f.getAttribute("class");
            if (cab.length() > 0) { cab.append(';'); lin.append(';'); }
            cab.append(aspas(n));
            Object ex = exemplo(n, c, 0);
            lin.append(aspas(ex == null ? "" : formatarParaCsv(ex)));
        }
        return "﻿" + cab + "\r\n" + lin + "\r\n";
    }

    private static String formatarParaCsv(Object v) {
        if (v instanceof Date) return new SimpleDateFormat(v instanceof java.sql.Timestamp ? "dd/MM/yyyy HH:mm:ss" : "dd/MM/yyyy").format((Date) v);
        if (v instanceof BigDecimal || v instanceof Double || v instanceof Float) return v.toString().replace('.', ',');
        return String.valueOf(v);
    }

    private static String aspas(String s) {
        return s.matches(".*[;\"\\r\\n].*") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    // ================================================================== dentro da JVM da prévia

    /** Os valores dos parâmetros escolhidos na prévia, convertidos para o tipo declarado no relatório. */
    static Map<String, Object> parametrosDe(Object relatorio, String arquivo) throws Exception {
        Properties props = new Properties();
        if (arquivo != null && Files.exists(Paths.get(arquivo)))
            try (Reader r = Files.newBufferedReader(Paths.get(arquivo), StandardCharsets.UTF_8)) { props.load(r); }
        Map<String, Object> params = new HashMap<>();
        params.put("REPORT_LOCALE", new Locale("pt", "BR"));
        Object[] declarados = (Object[]) Class.forName("net.sf.jasperreports.engine.JasperReport").getMethod("getParameters").invoke(relatorio);
        for (Object pd : declarados) {
            String nome = (String) pd.getClass().getMethod("getName").invoke(pd);
            if (!props.containsKey(nome)) continue;
            Class<?> tipo = (Class<?>) pd.getClass().getMethod("getValueClass").invoke(pd);
            Object valor = converter(props.getProperty(nome), tipo);
            if (valor != null) params.put(nome, valor);
        }
        return params;
    }

    /** A fonte de dados: um CSV ou "exemplo:N". */
    static Object fonteDe(Object relatorio, String dados) throws Exception {
        Object[] campos = (Object[]) Class.forName("net.sf.jasperreports.engine.JasperReport").getMethod("getFields").invoke(relatorio);
        Set<String> nomesCampos = new LinkedHashSet<>();
        if (campos != null) for (Object f : campos) nomesCampos.add((String) f.getClass().getMethod("getName").invoke(f));
        List<Map<String, String>> linhas;
        boolean exemplo = dados.startsWith("exemplo:");
        if (exemplo) {
            int n = Math.max(1, Integer.parseInt(dados.substring(8)));
            linhas = new ArrayList<>();
            for (int i = 0; i < n; i++) linhas.add(null);
        } else linhas = lerCsv(Paths.get(dados), nomesCampos);
        return Proxy.newProxyInstance(Previa.class.getClassLoader(), new Class<?>[]{Class.forName("net.sf.jasperreports.engine.JRDataSource")}, new FonteDeDados(linhas, exemplo));
    }

    /** Executado na JVM separada (classpath = versão do JasperReports). Argumentos: jrxml dados saida parametros. */
    static void preverAqui(String[] args) {
        try {
            Path jrxml = Paths.get(args[0]), saida = Paths.get(args[2]);
            Class<?> ctxC = Class.forName("net.sf.jasperreports.engine.DefaultJasperReportsContext");
            Object ctx = ctxC.getMethod("getInstance").invoke(null);
            // fonte que falta não interrompe a prévia: o JasperReports usa uma parecida (e avisamos)
            ctxC.getMethod("setProperty", String.class, String.class).invoke(ctx, "net.sf.jasperreports.awt.ignore.missing.font", "true");
            // códigos de barras barcode4j (Code128, QR Code…) desenhados como imagem: o padrão (SVG) exige o Batik
            ctxC.getMethod("setProperty", String.class, String.class).invoke(ctx, "net.sf.jasperreports.components.barcode4j.image.producer", "image");
            avisarFontes(jrxml, ctx);

            Object relatorio;
            if (jrxml.toString().endsWith(".jasper"))
                relatorio = Class.forName("net.sf.jasperreports.engine.util.JRLoader").getMethod("loadObject", File.class).invoke(null, jrxml.toFile());
            else
            {
                String xml = prepararXml(RelatorioBase.lerArquivo(jrxml), System.out::println);
                relatorio = Class.forName("net.sf.jasperreports.engine.JasperCompileManager").getMethod("compileReport", InputStream.class)
                    .invoke(null, new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            }
            Class<?> jasperReport = Class.forName("net.sf.jasperreports.engine.JasperReport");

            Map<String, Object> params = parametrosDe(relatorio, args.length > 3 ? args[3] : null);
            Class<?> fonteC = Class.forName("net.sf.jasperreports.engine.JRDataSource");
            Object fonte = fonteDe(relatorio, args[1]);

            Object impresso = Class.forName("net.sf.jasperreports.engine.JasperFillManager")
                .getMethod("fillReport", jasperReport, Map.class, fonteC).invoke(null, relatorio, params, fonte);
            Class<?> jasperPrint = Class.forName("net.sf.jasperreports.engine.JasperPrint");
            Path pdf = saida.resolve("previa.pdf");
            Class.forName("net.sf.jasperreports.engine.JasperExportManager").getMethod("exportReportToPdfFile", jasperPrint, String.class)
                .invoke(null, impresso, pdf.toString());
            System.out.println("PDF: " + pdf);

            List<?> paginas = (List<?>) jasperPrint.getMethod("getPages").invoke(impresso);
            Method imagem = Class.forName("net.sf.jasperreports.engine.JasperPrintManager").getMethod("printPageToImage", jasperPrint, int.class, float.class);
            int total = paginas.size(), limite = Math.min(total, 300);
            for (int i = 0; i < limite; i++) {
                java.awt.Image img = (java.awt.Image) imagem.invoke(null, impresso, i, 2f);
                Path png = saida.resolve(String.format("pagina-%04d.png", i + 1));
                javax.imageio.ImageIO.write((java.awt.image.RenderedImage) img, "png", png.toFile());
                System.out.println("PAGINA: " + png);
            }
            if (total == 0) System.out.println("AVISO: o relatório não gerou nenhuma página. Veja \"Quando a consulta não traz dados\" nas opções do relatório.");
            if (total > limite) System.out.println("AVISO: mostrando as " + limite + " primeiras de " + total + " páginas (o PDF tem todas).");
            System.out.println("Prévia gerada: " + total + " página(s).");
        } catch (InvocationTargetException e) {
            Throwable fundo = e;
            String expressao = null;
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t.getMessage() != null && t.getMessage().contains("source text:"))
                    expressao = t.getMessage().replaceAll("(?s).*source text:\\s*", "").trim();
                fundo = t;
                if (t.getCause() == t) break;
            }
            String msg = explicar(fundo);
            if (expressao != null) msg += " Expressão: " + (expressao.length() > 160 ? expressao.substring(0, 159) + "…" : expressao);
            System.out.println("ERRO: " + msg);
            System.exit(1);
        } catch (ClassNotFoundException e) {
            System.out.println("ERRO: a biblioteca JasperReports não foi encontrada nesta versão (" + e.getMessage() + ").");
            System.exit(2);
        } catch (Throwable e) {
            System.out.println("ERRO: " + explicar(e));
            System.exit(3);
        }
    }

    private static Throwable raiz(Throwable t) {
        while ((t instanceof InvocationTargetException || t.getCause() != null && t.getCause() != t && t.getClass().getName().contains("JRRuntimeException")) && t.getCause() != null)
            t = t.getCause();
        return t;
    }

    /** Mensagem do erro com uma dica nos casos comuns. */
    static String explicar(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        String classe = t.getClass().getName();
        if (m.contains("Errors were encountered when compiling report expressions")) {
            java.util.regex.Matcher e = java.util.regex.Pattern.compile("(?m)^\\s*1\\.\\s*(.+)$").matcher(m);
            return "erro nas fórmulas" + (e.find() ? " (" + e.group(1).trim() + ")" : "") + ". Use Conferir fórmulas (F8) para ir direto ao elemento.";
        }
        if (classe.endsWith("NoClassDefFoundError") || classe.endsWith("ClassNotFoundException")) {
            String falta = m.replace('/', '.');
            String lib = falta.contains("krysalis.barcode4j") ? "barcode4j (códigos de barras Code128, QR Code…)"
                : falta.contains("google.zxing") ? "ZXing (QR Code)" : falta.contains("sourceforge.barbecue") ? "Barbecue (códigos de barras)"
                : falta.contains("functions") ? "jasperreports-functions (TRIM, IF…)" : falta;
            return "falta a biblioteca " + lib + " nesta versão do JasperReports. Reinstale o JasperLivre ou importe a versão com todos os jars.";
        }
        if (m.startsWith("Byte data not found at"))
            return "imagem não encontrada: " + m.replace("Byte data not found at:", "").trim() + " (caminho relativo à pasta do relatório).";
        if (classe.endsWith("StringIndexOutOfBoundsException"))
            return m + " — uma expressão usa substring() num texto menor que o esperado. Com dados de exemplo isso é comum "
                + "(CNPJ, chave de acesso…); use um CSV com dados reais ou proteja a expressão com .length().";
        if (classe.endsWith("NullPointerException"))
            return "NullPointerException — uma expressão usou um valor vazio (nulo). A conferência de fórmulas (F8) aponta onde. " + m;
        if (m.contains("Resource not found") || classe.endsWith("FileNotFoundException") || m.contains("Could not load object from location"))
            return m + " — arquivo não encontrado (sub-relatório ou imagem). Compile os sub-relatórios (Ctrl+F9) e confira os parâmetros de caminho.";
        if (classe.contains("Expression") || m.contains("evaluating expression"))
            return m + (t.getCause() != null ? " — " + t.getCause() : "");
        return classe.replaceAll(".*\\.", "") + ": " + m;
    }

    private static void avisarFontes(Path jrxml, Object ctx) {
        try {
            Set<String> usadas = new TreeSet<>();
            String xml = Files.readString(jrxml, StandardCharsets.ISO_8859_1);
            Matcher m = Pattern.compile("fontName=\"([^\"]+)\"").matcher(xml);
            while (m.find()) usadas.add(m.group(1));
            if (usadas.isEmpty()) return;
            Set<String> disponiveis = new HashSet<>(Arrays.asList(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            try {   // fontes que vêm em extensões do JasperReports (ex.: jasperreports-fonts: DejaVu)
                Class<?> fu = Class.forName("net.sf.jasperreports.engine.fonts.FontUtil");
                Class<?> jrc = Class.forName("net.sf.jasperreports.engine.JasperReportsContext");
                Object util = fu.getMethod("getInstance", jrc).invoke(null, ctx);
                Object nomes = fu.getMethod("getFontFamilyNames").invoke(util);
                if (nomes instanceof Collection) for (Object o : (Collection<?>) nomes) disponiveis.add(String.valueOf(o));
            } catch (Exception ignorado) { }
            for (String f : usadas)
                if (!disponiveis.contains(f))
                    System.out.println("AVISO: a fonte \"" + f + "\" não está instalada nem vem com esta versão do JasperReports; "
                        + "a prévia usa uma parecida e o PDF pode sair diferente do impresso pelo sistema.");
        } catch (Exception ignorado) { }
    }

    /** Fonte de dados (JRDataSource) feita por proxy: o JasperLivre não depende das classes do JasperReports. */
    private static final class FonteDeDados implements InvocationHandler {
        private final List<Map<String, String>> linhas;
        private final boolean exemplo;
        private int atual = -1;
        FonteDeDados(List<Map<String, String>> linhas, boolean exemplo) { this.linhas = linhas; this.exemplo = exemplo; }

        @Override public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
            switch (m.getName()) {
                case "next": return ++atual < linhas.size();
                case "getFieldValue": {
                    Object campo = a[0];
                    String nome = (String) campo.getClass().getMethod("getName").invoke(campo);
                    Class<?> tipo = (Class<?>) campo.getClass().getMethod("getValueClass").invoke(campo);
                    if (exemplo) return exemplo(nome, tipo.getName(), atual);
                    Map<String, String> l = linhas.get(atual);
                    return converter(l.get(nome.toUpperCase(Locale.ROOT)), tipo);
                }
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == a[0];
                case "toString": return "JasperLivre: dados da prévia";
                default: return null;
            }
        }
    }

    // ------------------------------------------------------------------ CSV

    /** Lê o CSV: separador ; , ou tab (detectado), aspas, UTF-8 (com ou sem BOM) ou Windows-1252. Chaves em maiúsculas. */
    public static List<Map<String, String>> lerCsv(Path arquivo, Set<String> campos) throws IOException {
        byte[] bytes = Files.readAllBytes(arquivo);
        String texto;
        try {
            texto = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            texto = new String(bytes, Charset.forName("windows-1252"));
        }
        if (texto.startsWith("﻿")) texto = texto.substring(1);
        String primeira = texto.split("\r?\n", 2)[0];
        char sep = ';';
        int nSemi = contar(primeira, ';'), nVirg = contar(primeira, ','), nTab = contar(primeira, '\t');
        if (nTab > nSemi && nTab > nVirg) sep = '\t'; else if (nVirg > nSemi) sep = ',';
        List<List<String>> registros = registros(texto, sep);
        List<Map<String, String>> l = new ArrayList<>();
        if (registros.isEmpty()) return l;
        List<String> cab = new ArrayList<>();
        for (String c : registros.get(0)) cab.add(c.trim().toUpperCase(Locale.ROOT));
        Set<String> camposMaiusc = new LinkedHashSet<>();
        for (String c : campos) camposMaiusc.add(c.toUpperCase(Locale.ROOT));
        List<String> sobrando = new ArrayList<>(), faltando = new ArrayList<>();
        for (String c : cab) if (!c.isEmpty() && !camposMaiusc.contains(c)) sobrando.add(c);
        for (String c : campos) if (!cab.contains(c.toUpperCase(Locale.ROOT))) faltando.add(c);
        if (!sobrando.isEmpty()) System.out.println("AVISO: colunas do CSV que não são campos do relatório (ignoradas): " + resumo(sobrando));
        if (!faltando.isEmpty()) System.out.println("AVISO: campos sem coluna no CSV (ficam vazios): " + resumo(faltando));
        for (int i = 1; i < registros.size(); i++) {
            List<String> r = registros.get(i);
            if (r.size() == 1 && r.get(0).isBlank()) continue;
            Map<String, String> m = new HashMap<>();
            for (int k = 0; k < cab.size() && k < r.size(); k++) m.put(cab.get(k), r.get(k));
            l.add(m);
        }
        System.out.println(l.size() + " linha(s) lidas do CSV (separador '" + (sep == '\t' ? "tab" : String.valueOf(sep)) + "').");
        return l;
    }

    private static String resumo(List<String> l) {
        return l.size() <= 8 ? String.join(", ", l) : String.join(", ", l.subList(0, 8)) + " e mais " + (l.size() - 8);
    }

    private static int contar(String s, char c) {
        int n = 0;
        boolean aspas = false;
        for (char x : s.toCharArray()) { if (x == '"') aspas = !aspas; else if (x == c && !aspas) n++; }
        return n;
    }

    /** Registros do CSV respeitando aspas (com quebras de linha dentro). */
    static List<List<String>> registros(String texto, char sep) {
        List<List<String>> l = new ArrayList<>();
        List<String> atual = new ArrayList<>();
        StringBuilder campo = new StringBuilder();
        boolean aspas = false;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (aspas) {
                if (c == '"') {
                    if (i + 1 < texto.length() && texto.charAt(i + 1) == '"') { campo.append('"'); i++; }
                    else aspas = false;
                } else campo.append(c);
            } else if (c == '"') aspas = true;
            else if (c == sep) { atual.add(campo.toString()); campo.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < texto.length() && texto.charAt(i + 1) == '\n') i++;
                atual.add(campo.toString()); campo.setLength(0);
                l.add(atual); atual = new ArrayList<>();
            } else campo.append(c);
        }
        if (campo.length() > 0 || !atual.isEmpty()) { atual.add(campo.toString()); l.add(atual); }
        return l;
    }

    // ------------------------------------------------------------------ conversão de tipos

    private static final String[] DATAS = {"dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss.S",
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd", "dd-MM-yyyy", "dd.MM.yyyy"};

    /** Converte o texto do CSV (ou de um parâmetro) para o tipo do campo. Vazio vira nulo. */
    public static Object converter(String v, Class<?> tipo) {
        if (v == null) return null;
        String s = v.trim();
        // célula vazia = valor nulo, como no banco (o SQL Developer exporta NULL assim)
        if (s.isEmpty() || s.equals("(null)") || s.equalsIgnoreCase("null")) return null;
        if (tipo == String.class || tipo == Object.class) return v;
        try {
            if (Number.class.isAssignableFrom(tipo) || tipo.isPrimitive() && tipo != boolean.class) {
                BigDecimal n = new BigDecimal(normalizarNumero(s));
                if (tipo == BigDecimal.class || tipo == Number.class) return n;
                if (tipo == Integer.class || tipo == int.class) return n.intValue();
                if (tipo == Long.class || tipo == long.class) return n.longValue();
                if (tipo == Double.class || tipo == double.class) return n.doubleValue();
                if (tipo == Float.class || tipo == float.class) return n.floatValue();
                if (tipo == Short.class || tipo == short.class) return n.shortValue();
                if (tipo == Byte.class || tipo == byte.class) return n.byteValue();
                if (tipo == java.math.BigInteger.class) return n.toBigInteger();
                return n;
            }
            if (tipo == Boolean.class || tipo == boolean.class)
                return s.matches("(?i)true|s|sim|1|y|yes|verdadeiro");
            if (Date.class.isAssignableFrom(tipo)) {
                Date d = data(s);
                if (d == null) return null;
                if (tipo == java.sql.Timestamp.class) return new java.sql.Timestamp(d.getTime());
                if (tipo == java.sql.Date.class) return new java.sql.Date(d.getTime());
                if (tipo == java.sql.Time.class) return new java.sql.Time(d.getTime());
                return d;
            }
            if (tipo == java.time.LocalDate.class) { Date d = data(s); return d == null ? null : new java.sql.Date(d.getTime()).toLocalDate(); }
            if (tipo == java.time.LocalDateTime.class) { Date d = data(s); return d == null ? null : new java.sql.Timestamp(d.getTime()).toLocalDateTime(); }
            if (tipo == Character.class) return s.charAt(0);
        } catch (RuntimeException e) {
            System.out.println("AVISO: \"" + v + "\" não é um valor válido para " + tipo.getSimpleName() + " (fica vazio).");
            return null;
        }
        return null;   // byte[], imagens e outros tipos não vêm de CSV
    }

    /** "1.234,56", "1234,56", "1,234.56" e "1234.56" viram "1234.56". */
    public static String normalizarNumero(String s) {
        s = s.replace(" ", "").replace(" ", "").replace("R$", "").replace("%", "");
        int ponto = s.lastIndexOf('.'), virgula = s.lastIndexOf(',');
        if (ponto >= 0 && virgula >= 0) {
            if (virgula > ponto) s = s.replace(".", "").replace(',', '.');
            else s = s.replace(",", "");
        } else if (virgula >= 0) {
            s = s.indexOf(',') == virgula ? s.replace(',', '.') : s.replace(",", "");
        } else if (ponto >= 0 && s.indexOf('.') != ponto) {
            s = s.replace(".", "");   // 1.234.567
        }
        return s;
    }

    private static Date data(String s) {
        for (String f : DATAS) {
            SimpleDateFormat fmt = new SimpleDateFormat(f);
            fmt.setLenient(false);
            java.text.ParsePosition pp = new java.text.ParsePosition(0);
            Date d = fmt.parse(s, pp);
            if (d != null && pp.getIndex() == s.length()) return d;
        }
        throw new IllegalArgumentException(s);
    }

    // ------------------------------------------------------------------ dados de exemplo

    /** Chave de acesso fictícia com 44 dígitos: UF, ano e mês, CNPJ, modelo 55, série, número, emissão, código e dígito verificador. */
    static String chaveDeAcesso(int numero) {
        String s = "3526" + "11" + "11222333000181" + "55" + "001" + String.format("%09d", numero) + "1" + String.format("%08d", 12345670 + numero % 1000);
        int soma = 0, peso = 2;
        for (int k = s.length() - 1; k >= 0; k--) { soma += (s.charAt(k) - '0') * peso; peso = peso == 9 ? 2 : peso + 1; }
        int resto = soma % 11;
        return s + (resto < 2 ? 0 : 11 - resto);
    }

    /** Parâmetro com a pasta dos sub-relatórios ou das imagens: vale a pasta do relatório. */
    static boolean ehParametroDePasta(String nome, String classe) {
        return classe.equals("java.lang.String") && nome.toUpperCase(Locale.ROOT).matches(".*(PATH|DIR|PASTA|CAMINHO).*");
    }

    /** Valor de exemplo coerente com o nome e o tipo do campo (CNPJ, CPF, CEP, chave de acesso, UF, datas…). */
    public static Object exemplo(String nome, String tipo, int linha) {
        String n = nome.toUpperCase(Locale.ROOT);
        int i = linha + 1;
        switch (tipo) {
            case "java.lang.String": {
                if (n.contains("CHAVE")) return chaveDeAcesso(i);
                if (n.contains("CNPJ")) return "11222333000181";
                if (n.contains("CPF")) return "12345678909";
                if (n.contains("CEP")) return "01001000";
                if (n.matches(".*(^|_)UF($|_|[A-Z]*$).*") && !n.contains("UFV")) return "SP";
                if (n.contains("FONE") || n.contains("TELEFONE")) return "1155550100";
                if (n.contains("EMAIL")) return "contato@exemplo.com.br";
                if (n.contains("_BO_") || n.startsWith("BO_") || n.contains("_CH_") || n.startsWith("CH_")) return "N";
                String r = nome.replaceAll("^[A-Z]+_[A-Z]+_|^[A-Z]{2,4}_(ST|IN|RE|DT|CH|BO)_", "").replace('_', ' ').toLowerCase(Locale.ROOT);
                r = r.isEmpty() ? nome : Character.toUpperCase(r.charAt(0)) + r.substring(1);
                return r + " " + i;
            }
            case "java.math.BigDecimal": return new BigDecimal(String.format(Locale.ROOT, "%d.%02d", 100 * i + 23, (37 * i) % 100));
            case "java.lang.Double": case "java.lang.Float": case "java.lang.Number":
                return Double.valueOf(100 * i + 23.45);
            case "java.lang.Integer": return i;
            case "java.lang.Long": return (long) i;
            case "java.lang.Short": return (short) i;
            case "java.math.BigInteger": return java.math.BigInteger.valueOf(i);
            case "java.lang.Boolean": return i % 2 == 1;
            case "java.util.Date": case "java.sql.Date": case "java.sql.Timestamp": case "java.sql.Time": {
                long t = System.currentTimeMillis() - (long) linha * 86_400_000L;
                if (tipo.equals("java.sql.Timestamp")) return new java.sql.Timestamp(t);
                if (tipo.equals("java.sql.Date")) return new java.sql.Date(t);
                if (tipo.equals("java.sql.Time")) return new java.sql.Time(t);
                return new Date(t);
            }
            case "java.time.LocalDate": return java.time.LocalDate.now().minusDays(linha);
            case "java.time.LocalDateTime": return java.time.LocalDateTime.now().minusDays(linha);
            default: return null;
        }
    }
}
