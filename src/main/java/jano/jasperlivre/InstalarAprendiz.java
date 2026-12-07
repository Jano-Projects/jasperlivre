package jano.jasperlivre;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Instala o Aprendiz a pedido da pessoa: pega a última versão publicada no GitHub, baixa o instalador do sistema
 * (.msi no Windows, .deb no Debian/Ubuntu, .rpm no Fedora), confere o SHA-256 com o SHA256SUMS.txt da mesma versão
 * e abre o instalador oficial. No Windows, o próprio Windows Installer pede o administrador; no Linux, o pkexec
 * pede a senha (sem ele, o arquivo abre no instalador do sistema). O instalador do Aprendiz registra o aviso dele
 * na máquina, e o botão "Perguntar ao Aprendiz" passa a abri-lo.
 */
final class InstalarAprendiz {
    // JASPERLIVRE_RELEASE_APRENDIZ: outro endereço, só para testar sem o GitHub (desenvolvimento)
    static final String RELEASE_OFICIAL = "https://api.github.com/repos/Jano-Projects/aprendiz-dev/releases/latest";
    static final String RELEASE = System.getenv().getOrDefault("JASPERLIVRE_RELEASE_APRENDIZ", RELEASE_OFICIAL);
    static final String ORIGEM = "https://github.com/Jano-Projects/aprendiz-dev/releases/download/";

    private InstalarAprendiz() {}

    static boolean windows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }

    /** Há instalador do Aprendiz para este sistema? (Windows, Debian/Ubuntu ou Fedora, em 64 bits x86.) */
    static boolean suportado() {
        String arq = System.getProperty("os.arch", "");
        if (!arq.equals("amd64") && !arq.equals("x86_64")) return false;
        return windows() || Files.exists(Paths.get("/usr/bin/dpkg")) || Files.exists(Paths.get("/usr/bin/rpm"));
    }

    /** Baixa, confere e abre o instalador. Devolve a mensagem final; `progresso` recebe cada passo. */
    static String instalar(Consumer<String> progresso) throws Exception {
        if (System.getProperty("java.net.useSystemProxies") == null) System.setProperty("java.net.useSystemProxies", "true");
        progresso.accept("Procurando a última versão do Aprendiz…");
        String json = new String(abrir(RELEASE), StandardCharsets.UTF_8);
        List<String> urls = new ArrayList<>();
        Matcher m = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (m.find()) urls.add(m.group(1));
        String sufixo = windows() ? "-instalador-windows.msi"
                : Files.exists(Paths.get("/usr/bin/dpkg")) ? "_amd64.deb" : ".x86_64.rpm";
        String url = urls.stream().filter(u -> u.endsWith(sufixo)).findFirst()
                .orElseThrow(() -> new IOException("a versão publicada não tem instalador " + sufixo));
        String somas = urls.stream().filter(u -> u.endsWith("/SHA256SUMS.txt")).findFirst()
                .orElseThrow(() -> new IOException("a versão publicada não tem SHA256SUMS.txt"));
        String nome = url.substring(url.lastIndexOf('/') + 1);
        if (!nome.matches("[A-Za-z0-9._-]+")) throw new IOException("nome de arquivo inesperado: " + nome);
        // Só baixa da página de versões do próprio Aprendiz (o endereço vem da resposta do GitHub).
        if (RELEASE.equals(RELEASE_OFICIAL) && !(url.startsWith(ORIGEM) && somas.startsWith(ORIGEM)))
            throw new IOException("endereço de download fora da página de versões do Aprendiz");

        progresso.accept("Baixando " + nome + "…");
        Path pasta = Files.createTempDirectory("aprendiz-");
        // O nome do arquivo local é fixo, escolhido aqui (não vem do que foi baixado): ele entra no comando que
        // abre o instalador.
        Path arquivo = pasta.resolve(windows() ? "aprendiz.msi" : sufixo.endsWith(".deb") ? "aprendiz.deb" : "aprendiz.rpm");
        byte[] dados = abrir(url);
        Files.write(arquivo, dados);
        String esperado = new String(abrir(somas), StandardCharsets.UTF_8).lines().map(String::trim)
                .filter(l -> l.endsWith(" " + nome) || l.endsWith("*" + nome)).map(l -> l.split("\\s+")[0])
                .findFirst().orElseThrow(() -> new IOException(nome + " não está no SHA256SUMS.txt"));
        String obtido = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        if (!obtido.equalsIgnoreCase(esperado)) throw new IOException("o arquivo baixado não confere com o SHA-256 publicado");

        List<String> cmd;
        if (windows()) {
            progresso.accept("Abrindo o instalador do Aprendiz: confirme a permissão de administrador e siga as telas.");
            cmd = List.of("msiexec", "/i", arquivo.toString());
        } else if (Files.isExecutable(Paths.get("/usr/bin/pkexec"))) {
            progresso.accept("Instalando o Aprendiz: o sistema vai pedir a sua senha.");
            cmd = sufixo.endsWith(".deb") ? List.of("pkexec", "apt-get", "install", "-y", arquivo.toString())
                    : List.of("pkexec", "dnf", "install", "-y", arquivo.toString());
        } else {
            new ProcessBuilder("xdg-open", arquivo.toString()).start();
            return "Abri o arquivo no instalador do sistema: conclua a instalação por lá.";
        }
        Path log = pasta.resolve("instalacao.log");
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        int codigo = p.waitFor();
        if (codigo == 0) return "O Aprendiz foi instalado. Clique em Perguntar ao Aprendiz.";
        if (codigo == 1602 || codigo == 126) return "A instalação foi cancelada.";   // msiexec: cancelado; pkexec: senha recusada
        throw new IOException("o instalador terminou com o código " + codigo + " (detalhes em " + log + ")");
    }

    private static byte[] abrir(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setConnectTimeout(20_000);
        c.setReadTimeout(120_000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "jasperlivre");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        int status = c.getResponseCode();
        if (status != 200) throw new IOException("o servidor respondeu HTTP " + status + " (" + url + ")");
        try (InputStream in = c.getInputStream()) {
            return in.readAllBytes();
        }
    }
}
