package jano.jasperlivre;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Registro de erros (erros.log, na pasta do usuário do JasperLivre): os erros inesperados e os mostrados ao
 * usuário, com o rastro completo, para anexar a um relato de problema. Fica só no computador, nunca é enviado.
 * Passando de 1 MB, o registro atual vira erros.log.1 (o anterior é apagado).
 * Registrar nunca falha nem interrompe o editor.
 */
public final class Registro {

    static final long LIMITE = 1024 * 1024;
    private static final DateTimeFormatter QUANDO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Registro() {}

    /** O arquivo do registro (pode ainda não existir). Com -Djasperlivre.registro=caminho, usa outro (testes). */
    public static Path arquivo() {
        String outro = System.getProperty("jasperlivre.registro");
        return outro != null ? Path.of(outro) : Compilador.pastaDoUsuario().resolve("erros.log");
    }

    /** Registra um erro, com o que o usuário fazia (contexto) e o rastro da exceção. */
    public static void erro(String contexto, Throwable t) {
        StringBuilder s = new StringBuilder();
        s.append(LocalDateTime.now().format(QUANDO)).append("  JasperLivre ").append(App.VERSAO)
         .append(" · Java ").append(System.getProperty("java.version"))
         .append(" · ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
         .append('\n').append(contexto == null ? "erro" : contexto).append('\n');
        if (t != null) {
            StringWriter w = new StringWriter();
            t.printStackTrace(new PrintWriter(w));
            s.append(w);
        }
        s.append('\n');
        gravar(s.toString());
    }

    private static synchronized void gravar(String texto) {
        try {
            Path a = arquivo();
            if (a.getParent() != null) Files.createDirectories(a.getParent());
            if (Files.exists(a) && Files.size(a) > LIMITE)
                Files.move(a, a.resolveSibling(a.getFileName() + ".1"), StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(a, texto, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignorado) {
            System.err.print(texto);   // sem onde gravar: ao menos aparece no terminal
        }
    }

    /** Erros que escapam de qualquer tarefa (inclusive dos eventos da tela) vão para o registro. */
    static void capturarNaoTratados() {
        Thread.UncaughtExceptionHandler anterior = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, e) -> {
            erro("Erro não tratado (" + th.getName() + ")", e);
            if (anterior != null) anterior.uncaughtException(th, e);
            else e.printStackTrace();
        });
    }
}
