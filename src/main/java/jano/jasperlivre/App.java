package jano.jasperlivre;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.swing.*;

/**
 * JasperLivre — editor livre de relatórios JasperReports.
 * Uso: jasperlivre [arquivo.jrxml]
 * Modo interno de compilação: --compilar entrada.jrxml saida.jasper (com a versão do JasperReports no classpath).
 * Versão instalada: --versao
 * Compilar como o botão Compilar faz: --compilar-arquivo entrada.jrxml saida.jasper [versão do JasperReports]
 * Recuperar o .jrxml de um .jasper: --recuperar-arquivo entrada.jasper saida.jrxml [versão preferida]
 */
public final class App {

    /** Versão do programa: vem do arquivo VERSAO, gravado em versao.txt na compilação (ferramentas/compilar.sh). */
    public static final String VERSAO = lerVersao();

    private static String lerVersao() {
        try (java.io.InputStream in = App.class.getResourceAsStream("versao.txt")) {
            return in == null ? "dev" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (java.io.IOException e) {
            return "dev";
        }
    }

    private App() {}

    public static void main(String[] args) {
        if (args.length == 3 && args[0].equals("--compilar")) { Compilador.compilarAqui(args[1], args[2]); return; }
        if (args.length == 1 && args[0].equals("--versao")) { System.out.println(VERSAO); return; }
        if (args.length == 3 && args[0].equals("--recuperar")) { Compilador.recuperarAqui(args[1], args[2]); return; }
        if ((args.length == 3 || args.length == 4) && args[0].equals("--recuperar-arquivo")) { recuperarArquivo(args); return; }
        if ((args.length == 3 || args.length == 4) && args[0].equals("--compilar-arquivo")) { compilarArquivo(args); return; }
        System.setProperty("awt.useSystemAAFontSettings", "lcd");
        System.setProperty("swing.aatext", "true");
        SwingUtilities.invokeLater(() -> {
            Tema.aplicarSalvo();
            Janela j = new Janela();
            j.setVisible(true);
            if (args.length > 0 && Files.isRegularFile(Paths.get(args[0]))) j.abrir(Paths.get(args[0]));
        });
    }

    /**
     * Compila pelo mesmo caminho do botão Compilar (versões encontradas pelo Compilador e JVM separada).
     * Usado na homologação dos instaladores e nos testes; sem versão, usa a mais nova instalada.
     */
    private static void compilarArquivo(String[] args) {
        java.util.List<Compilador.Versao> vs = Compilador.versoes();
        Compilador.Versao v = vs.stream().filter(x -> args.length < 4 || x.nome.equals(args[3])).findFirst().orElse(null);
        if (v == null) { System.out.println("ERRO: versão do JasperReports não encontrada: " + (args.length < 4 ? "(nenhuma)" : args[3])); System.exit(2); }
        try {
            int rc = Compilador.compilar(v, Paths.get(args[1]).toAbsolutePath(), Paths.get(args[2]).toAbsolutePath(), System.out::println);
            System.exit(rc);
        } catch (Exception e) {
            System.out.println("ERRO: " + e);
            System.exit(3);
        }
    }

    private static void recuperarArquivo(String[] args) {
        Compilador.Versao pref = args.length < 4 ? null
            : Compilador.versoes().stream().filter(v -> v.nome.equals(args[3])).findFirst().orElse(null);
        try {
            Compilador.Versao v = Compilador.recuperar(pref, Paths.get(args[1]).toAbsolutePath(), Paths.get(args[2]).toAbsolutePath(), System.out::println);
            if (v == null) { System.out.println("ERRO: nenhuma versão instalada conseguiu ler o arquivo."); System.exit(1); }
            System.out.println("Lido com JasperReports " + v.nome);
            System.exit(0);
        } catch (Exception e) {
            System.out.println("ERRO: " + e);
            System.exit(3);
        }
    }

    /** Ícone da janela, desenhado em código. */
    public static Image iconeJanela() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        Icones.de("logo", 64).paintIcon(null, g, 0, 0);
        g.dispose();
        return img;
    }
}
