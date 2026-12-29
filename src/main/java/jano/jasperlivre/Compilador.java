package jano.jasperlivre;

import java.io.*;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Versões do JasperReports disponíveis e compilação .jrxml -> .jasper.
 * Cada versão é uma pasta com todos os jars dela; a compilação roda numa JVM separada
 * só com essa pasta no classpath, para que versões diferentes nunca se misturem.
 */
public final class Compilador {

    public static final class Versao implements Comparable<Versao> {
        public final String nome; public final Path pasta; public final boolean doUsuario;
        Versao(String nome, Path pasta, boolean doUsuario) { this.nome = nome; this.pasta = pasta; this.doUsuario = doUsuario; }
        @Override public String toString() { return nome + (doUsuario ? " (importada)" : ""); }
        /** Mais nova primeiro; na mesma versão, a importada (bibliotecas do próprio sistema) vem antes. */
        @Override public int compareTo(Versao o) {
            int c = comparar(o.nome, nome);
            return c != 0 ? c : Boolean.compare(o.doUsuario, doUsuario);
        }
    }

    private static final Pattern JAR_PRINCIPAL = Pattern.compile("jasperreports-(\\d[\\d.]*\\d)\\.jar");

    private Compilador() {}

    static int comparar(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0, q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    /** Pasta onde está o jasperlivre.jar (no instalador: app/ ou lib/app/). */
    static Path pastaDoApp() {
        try {
            Path p = Paths.get(Compilador.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isDirectory(p) ? p : p.getParent();
        } catch (URISyntaxException | RuntimeException e) {
            return Paths.get(".").toAbsolutePath();
        }
    }

    /** Pasta de dados do usuário (versões importadas). */
    public static Path pastaDoUsuario() {
        String so = System.getProperty("os.name").toLowerCase();
        if (so.contains("win") && System.getenv("APPDATA") != null) return Paths.get(System.getenv("APPDATA"), "JasperLivre");
        if (so.contains("mac")) return Paths.get(System.getProperty("user.home"), "Library", "Application Support", "JasperLivre");
        String xdg = System.getenv("XDG_CONFIG_HOME");
        return (xdg != null && !xdg.isEmpty() ? Paths.get(xdg) : Paths.get(System.getProperty("user.home"), ".config")).resolve("jasperlivre");
    }

    /**
     * Onde procurar as versões que vêm com o programa: no instalador ficam ao lado da pasta do jar
     * (Linux: /opt/jasperlivre/lib/jasperreports; Windows: ...\JasperLivre\jasperreports;
     * macOS: JasperLivre.app/Contents/jasperreports, ou Contents/Resources/jasperreports);
     * em desenvolvimento, em build/conteudo/jasperreports.
     */
    static List<Path> pastasDeVersoes() {
        List<Path> l = new ArrayList<>();
        Path p = pastaDoApp();
        for (int i = 0; i < 4 && p != null; i++, p = p.getParent()) {
            l.add(p.resolve("jasperreports"));
            l.add(p.resolve("Resources/jasperreports"));
            l.add(p.resolve("build/conteudo/jasperreports"));
        }
        l.add(Paths.get("build/conteudo/jasperreports").toAbsolutePath());
        return l;
    }

    public static List<Versao> versoes() {
        Map<String, Versao> m = new LinkedHashMap<>();
        for (Path base : pastasDeVersoes()) coletar(base, false, m);
        coletar(pastaDoUsuario().resolve("jasperreports"), true, m);
        List<Versao> l = new ArrayList<>(m.values());
        Collections.sort(l);
        return l;
    }

    private static void coletar(Path base, boolean usuario, Map<String, Versao> m) {
        if (!Files.isDirectory(base)) return;
        try (Stream<Path> s = Files.list(base)) {
            s.filter(p -> Files.exists(p.resolve("jasperreports-" + p.getFileName() + ".jar")))
             // a chave separa instalada e importada: uma 6.21.3 importada não pode sumir atrás da instalada
             .forEach(p -> m.putIfAbsent(p.getFileName() + (usuario ? "/importada" : ""), new Versao(p.getFileName().toString(), p, usuario)));
        } catch (IOException ignored) { }
    }

    /** Procura jasperreports-X.Y.Z.jar numa pasta (até 3 níveis) e copia todos os jars daquela pasta. */
    public static Versao importar(Path pasta) throws IOException {
        Path jar;
        try (Stream<Path> s = Files.walk(pasta, 3)) {
            jar = s.filter(p -> JAR_PRINCIPAL.matcher(p.getFileName().toString()).matches()).findFirst()
                   .orElseThrow(() -> new IOException("Nenhum arquivo jasperreports-X.Y.Z.jar encontrado em " + pasta));
        }
        Matcher m = JAR_PRINCIPAL.matcher(jar.getFileName().toString());
        m.matches();
        String v = m.group(1);
        Path destino = pastaDoUsuario().resolve("jasperreports").resolve(v);
        Files.createDirectories(destino);
        try (Stream<Path> s = Files.list(jar.getParent())) {
            for (Path p : (Iterable<Path>) s.filter(p -> p.toString().toLowerCase().endsWith(".jar"))::iterator)
                Files.copy(p, destino.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.writeString(destino.resolve("ORIGEM.txt"), jar.getParent().toString());
        return new Versao(v, destino, true);
    }

    public static void remover(Versao v) throws IOException {
        if (!v.doUsuario) throw new IOException("Versões que vêm com o instalador não podem ser removidas.");
        try (Stream<Path> s = Files.walk(v.pasta)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) Files.delete(p);
        }
    }

    /** Executável java da mesma runtime em que o editor está rodando. */
    static String java() {
        Path bin = Paths.get(System.getProperty("java.home"), "bin");
        Path exe = bin.resolve(System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java");
        return Files.exists(exe) ? exe.toString() : "java";
    }

    /** Compila numa JVM separada. Retorna o código de saída (0 = sucesso). */
    public static int compilar(Versao v, Path jrxml, Path jasper, Consumer<String> saida) throws IOException, InterruptedException {
        String app = Paths.get(System.getProperty("jasperlivre.jar", pastaDoApp().resolve("jasperlivre.jar").toString())).toString();
        Path classes = pastaDoApp();
        // "pasta/*" (todos os jars da pasta) é texto do classpath, não um caminho: no Windows,
        // Path.resolve("*") lança InvalidPathException, porque * não é válido em nomes de arquivo.
        String cp = v.pasta.toString() + File.separator + "*" + File.pathSeparator + (Files.exists(Paths.get(app)) ? app : classes.toString());
        Process p = new ProcessBuilder(java(), "-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8", "-cp", cp,
            App.class.getName(), "--compilar", jrxml.toString(), jasper.toString()).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = r.readLine()) != null) saida.accept(linha);
        }
        return p.waitFor();
    }

    /**
     * Recupera o .jrxml de um .jasper compilado. Tenta a versão informada e, se ela não conseguir ler
     * o arquivo, as demais (mais novas primeiro). Devolve a versão que conseguiu, ou null.
     */
    public static Versao recuperar(Versao preferida, Path jasper, Path jrxml, Consumer<String> saida) throws IOException, InterruptedException {
        List<Versao> ordem = new ArrayList<>();
        if (preferida != null) ordem.add(preferida);
        for (Versao v : versoes()) if (ordem.stream().noneMatch(o -> o.pasta.equals(v.pasta))) ordem.add(v);
        for (Versao v : ordem) {
            List<String> linhas = new ArrayList<>();
            int rc = executar(v, "--recuperar", jasper, jrxml, linhas::add);
            if (rc == 0 && Files.exists(jrxml)) { linhas.forEach(saida); return v; }
            saida.accept("JasperReports " + v.nome + " não leu o arquivo" + (linhas.isEmpty() ? "." : ": " + linhas.get(linhas.size() - 1)));
        }
        return null;
    }

    private static int executar(Versao v, String modo, Path entrada, Path saidaArquivo, Consumer<String> saida) throws IOException, InterruptedException {
        String app = Paths.get(System.getProperty("jasperlivre.jar", pastaDoApp().resolve("jasperlivre.jar").toString())).toString();
        String cp = v.pasta.toString() + File.separator + "*" + File.pathSeparator + (Files.exists(Paths.get(app)) ? app : pastaDoApp().toString());
        Process p = new ProcessBuilder(java(), "-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8", "-cp", cp,
            App.class.getName(), modo, entrada.toString(), saidaArquivo.toString()).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = r.readLine()) != null) saida.accept(linha);
        }
        return p.waitFor();
    }

    /** Executado na JVM separada: lê o .jasper e grava o .jrxml (reflexão: 6.x e 7.x). */
    static void recuperarAqui(String in, String out) {
        try {
            Class<?> cm = Class.forName("net.sf.jasperreports.engine.JasperCompileManager");
            try {
                cm.getMethod("writeReportToXmlFile", String.class, String.class).invoke(null, in, out);
            } catch (NoSuchMethodException e) {
                Object rel = Class.forName("net.sf.jasperreports.engine.util.JRLoader").getMethod("loadObjectFromFile", String.class).invoke(null, in);
                Class<?> jr = Class.forName("net.sf.jasperreports.engine.JRReport");
                String xml = (String) cm.getMethod("writeReportToXml", jr).invoke(null, rel);
                Files.writeString(Paths.get(out), xml);
            }
            System.out.println("Relatório recuperado: " + out);
        } catch (java.lang.reflect.InvocationTargetException e) {
            System.out.println("ERRO: " + e.getCause());
            System.exit(1);
        } catch (Exception e) {
            System.out.println("ERRO: " + e);
            System.exit(3);
        }
    }

    /** Executado dentro da JVM de compilação (classpath = versão escolhida). Usa reflexão: serve para 6.x e 7.x. */
    static void compilarAqui(String in, String out) {
        try {
            Class<?> c = Class.forName("net.sf.jasperreports.engine.JasperCompileManager");
            c.getMethod("compileReportToFile", String.class, String.class).invoke(null, in, out);
            System.out.println("Relatório compilado: " + out);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause();
            System.out.println("ERRO: " + t.getMessage());
            System.exit(1);
        } catch (ClassNotFoundException e) {
            System.out.println("ERRO: a biblioteca JasperReports não foi encontrada nesta versão.");
            System.exit(2);
        } catch (Exception e) {
            System.out.println("ERRO: " + e);
            System.exit(3);
        }
    }
}
