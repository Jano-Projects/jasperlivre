package jano.jasperlivre;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Fontes do relatório e extensões de fonte do JasperReports.
 *
 * No PDF, o JasperReports só usa a fonte de verdade quando ela vem numa "extensão de fonte" (um .jar com os arquivos
 * .ttf e um fonts.xml) no classpath de quem gera o relatório; sem ela, cai na Helvetica e as larguras mudam.
 * Aqui: quais fontes o relatório usa, de onde cada uma vem, trocar uma fonte por outra e criar a extensão a partir dos .ttf.
 */
public final class Fontes {

    private Fontes() {}

    /** Fontes que sempre funcionam: as lógicas do Java e as DejaVu do jasperreports-fonts. */
    public static final Set<String> SEMPRE = Layout.FONTES_SEMPRE;

    /** Fonte → quantos elementos de texto a usam (com o estilo aplicado; vazio = a padrão, SansSerif). */
    public static Map<String, Integer> usadas(Relatorio rel) {
        Map<String, Integer> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        NodeList todos = rel.raiz().getOwnerDocument().getElementsByTagName("*");
        for (int i = 0; i < todos.getLength(); i++) {
            Element e = (Element) todos.item(i);
            if (!Relatorio.ehTexto(e)) continue;
            String f = Relatorio.efetivo(e, "fontName");
            m.merge(f.isEmpty() ? "SansSerif" : f, 1, Integer::sum);
        }
        for (Element s : Relatorio.filhos(rel.raiz(), "style"))
            if (!s.getAttribute("fontName").isEmpty()) m.putIfAbsent(s.getAttribute("fontName"), 0);
        return m;
    }

    /** Famílias de fonte declaradas nas extensões (.jar) da lista: nome → jar. */
    public static Map<String, Path> nasExtensoes(List<Path> jars) {
        Map<String, Path> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Path jar : jars) {
            if (!jar.getFileName().toString().endsWith(".jar")) continue;
            try (ZipFile z = new ZipFile(jar.toFile())) {
                ZipEntry pe = z.getEntry("jasperreports_extension.properties");
                if (pe == null) continue;
                Properties p = new Properties();
                try (InputStream in = z.getInputStream(pe)) { p.load(in); }
                for (String k : p.stringPropertyNames()) {
                    if (!k.startsWith("net.sf.jasperreports.extension.simple.font.families.")) continue;
                    ZipEntry xe = z.getEntry(p.getProperty(k).trim().replaceFirst("^/", ""));
                    if (xe == null) continue;
                    try (InputStream in = z.getInputStream(xe)) {
                        NodeList fs = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in).getElementsByTagName("fontFamily");
                        for (int i = 0; i < fs.getLength(); i++) m.putIfAbsent(((Element) fs.item(i)).getAttribute("name"), jar);
                    }
                }
            } catch (Exception ignorado) { }
        }
        return m;
    }

    /** A fonte está instalada neste computador (o designer e a prévia na tela a usam; o PDF, só com extensão)? */
    public static boolean instalada(String familia) {
        try {
            for (String f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
                if (f.equalsIgnoreCase(familia)) return true;
        } catch (Exception ignorado) { }
        return false;
    }

    /** Situação da fonte no PDF, em português. */
    public static String situacao(String familia, Map<String, Path> extensoes) {
        if (SEMPRE.contains(familia)) return familia.startsWith("DejaVu") ? "Sempre funciona (vem com o JasperReports)" : "Sempre funciona (vira Helvetica, Times ou Courier no PDF)";
        if (extensoes.containsKey(familia)) return "Extensão " + extensoes.get(familia).getFileName() + " (nesta versão do JasperReports)";
        return instalada(familia) ? "Só na tela: sem extensão, o PDF usa Helvetica" : "Não instalada: a tela e o PDF usam outra";
    }

    /** Um arquivo .ttf/.otf com a família e o estilo (normal, bold, italic, boldItalic) que ele declara. */
    public static final class Arquivo {
        public final Path caminho;
        public final String familia, estilo;
        Arquivo(Path caminho, String familia, String estilo) { this.caminho = caminho; this.familia = familia; this.estilo = estilo; }
        @Override public String toString() { return familia + " · " + estilo + " · " + caminho.getFileName(); }
    }

    /** Lê família e estilo de um .ttf ou .otf. */
    public static Arquivo ler(Path p) throws IOException {
        try {
            Font f = Font.createFont(Font.TRUETYPE_FONT, p.toFile());
            String familia = f.getFamily(Locale.ROOT), nome = f.getFontName(Locale.ROOT).toLowerCase(Locale.ROOT);
            boolean negrito = nome.matches(".*\\b(bold|black|heavy|semibold|demibold)\\b.*") || nome.contains("-bold"),
                italico = nome.contains("italic") || nome.contains("oblique");
            // famílias como "Arial Black" ou "Roboto Medium": o nome da família já diz o peso
            String estilo = negrito && italico ? "boldItalic" : negrito ? "bold" : italico ? "italic" : "normal";
            return new Arquivo(p, familia, estilo);
        } catch (java.awt.FontFormatException e) {
            throw new IOException(p.getFileName() + " não é um arquivo de fonte TrueType/OpenType válido.");
        }
    }

    /**
     * Cria a extensão de fonte: um .jar com os arquivos e o fonts.xml que o JasperReports lê, com a fonte
     * embutida no PDF (Identity-H, acentos e qualquer caractere).
     */
    public static void criarExtensao(List<Arquivo> arquivos, Path destino) throws IOException {
        Map<String, Map<String, Arquivo>> porFamilia = new TreeMap<>();
        for (Arquivo a : arquivos) porFamilia.computeIfAbsent(a.familia, k -> new LinkedHashMap<>()).putIfAbsent(a.estilo, a);
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<fontFamilies>\n");
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        mf.getMainAttributes().putValue("Created-By", "JasperLivre " + App.VERSAO);
        Path tmp = Files.createTempFile("fontes", ".jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(tmp), mf)) {
            Set<String> nomes = new HashSet<>();
            for (Map.Entry<String, Map<String, Arquivo>> fam : porFamilia.entrySet()) {
                String pasta = "fonts/" + fam.getKey().replaceAll("[^A-Za-z0-9]+", "_").toLowerCase(Locale.ROOT) + "/";
                xml.append("  <fontFamily name=\"").append(escapar(fam.getKey())).append("\">\n");
                for (String estilo : new String[]{"normal", "bold", "italic", "boldItalic"}) {
                    Arquivo a = fam.getValue().get(estilo);
                    if (a == null) continue;
                    String nome = pasta + a.caminho.getFileName().toString().replaceAll("[^A-Za-z0-9._-]+", "_");
                    if (!nomes.add(nome)) continue;
                    jar.putNextEntry(new JarEntry(nome));
                    Files.copy(a.caminho, jar);
                    jar.closeEntry();
                    xml.append("    <").append(estilo).append(">").append(nome).append("</").append(estilo).append(">\n");
                }
                if (!fam.getValue().containsKey("normal")) {
                    // sem o arquivo normal, o JasperReports não registra a família: usa o primeiro estilo como normal
                    Arquivo a = fam.getValue().values().iterator().next();
                    String nome = pasta + a.caminho.getFileName().toString().replaceAll("[^A-Za-z0-9._-]+", "_");
                    xml.append("    <normal>").append(nome).append("</normal>\n");
                }
                xml.append("    <pdfEncoding>Identity-H</pdfEncoding>\n    <pdfEmbedded>true</pdfEmbedded>\n  </fontFamily>\n");
            }
            xml.append("</fontFamilies>\n");
            jar.putNextEntry(new JarEntry("fonts/fontes-jasperlivre.xml"));
            jar.write(xml.toString().getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            String props = "net.sf.jasperreports.extension.registry.factory.fonts=net.sf.jasperreports.engine.fonts.SimpleFontExtensionsRegistryFactory\n"
                + "net.sf.jasperreports.extension.simple.font.families.jasperlivre=fonts/fontes-jasperlivre.xml\n";
            jar.putNextEntry(new JarEntry("jasperreports_extension.properties"));
            jar.write(props.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String escapar(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;"); }
}
