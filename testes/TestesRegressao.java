package jano.jasperlivre;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.w3c.dom.Element;

/** Um caso para cada erro consertado na preparação da 1.0.0: cada um falhava antes da correção. */
public class TestesRegressao {
    static int total, falhas;

    static void conferir(String o, boolean certo) {
        total++;
        if (!certo) falhas++;
        System.out.println((certo ? "  ✓ " : "  ✘ ") + o);
    }

    static final String MODELO = "<?xml version=\"1.0\" encoding=\"%s\"?>\n<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\" name=\"r\""
        + " pageWidth=\"595\" pageHeight=\"842\" columnWidth=\"555\" leftMargin=\"20\" rightMargin=\"20\" topMargin=\"20\" bottomMargin=\"20\">\n"
        + "    <parameter name=\"LISTA\" class=\"java.util.Collection\"/>\n"
        + "    <queryString><![CDATA[select nome, valor from pedidos where $X{IN, nome, LISTA}]]></queryString>\n"
        + "    <field name=\"nome\" class=\"java.lang.String\"/>\n    <field name=\"valor\" class=\"java.math.BigDecimal\"/>\n    <sortField name=\"nome\"/>\n"
        + "    <title><band height=\"40\"><staticText><reportElement x=\"0\" y=\"0\" width=\"200\" height=\"20\"/><text><![CDATA[%s]]></text></staticText></band></title>\n"
        + "</jasperReport>\n";

    public static void main(String[] a) throws Exception {
        Path pasta = Files.createTempDirectory("regressao");
        try {
            arquivos(pasta);
            edicao();
            ponte();
        } finally {
            try (var l = Files.list(pasta)) { for (Path p : l.toList()) Files.delete(p); }
            Files.delete(pasta);
        }
        System.out.println("\n" + (total - falhas) + " de " + total + " testes passaram.");
        System.exit(falhas == 0 ? 0 : 1);
    }

    static void arquivos(Path pasta) throws Exception {
        String texto = "Ação “prévia” – 10 €";
        String[][] casos = {{"UTF-8", "UTF-8"}, {"UTF-16", "UTF-16"}, {"ISO-8859-1", "windows-1252"}, {"windows-1252", "windows-1252"}};
        for (String[] c : casos) {
            Path p = pasta.resolve(c[0] + ".jrxml");
            Files.write(p, String.format(MODELO, c[0], texto).getBytes(Charset.forName(c[1])));
            Relatorio r = new Relatorio(Relatorio.lerArquivo(p));
            conferir("abre em " + c[0] + " sem trocar acentos, aspas curvas e €", r.texto().contains(texto));
            Relatorio.gravarArquivo(p, r.texto());
            conferir("grava em UTF-8 e reabre igual (" + c[0] + ")", new Relatorio(Relatorio.lerArquivo(p)).texto().equals(r.texto())
                && new String(Files.readAllBytes(p), StandardCharsets.UTF_8).contains(texto));
        }
        for (String quebra : new String[]{"\n", "\r\n"}) {
            Path p = pasta.resolve("quebra.jrxml");
            Files.writeString(p, String.format(MODELO, "UTF-8", "x").replace("\n", quebra));
            Relatorio.gravarArquivo(p, new Relatorio(Relatorio.lerArquivo(p)).texto());
            String g = Files.readString(p);
            conferir("mantém as quebras de linha " + (quebra.length() == 2 ? "do Windows" : "do Linux"),
                g.contains("\r\n") == (quebra.length() == 2) && !g.replace("\r\n", "").contains(quebra.length() == 2 ? "\n" : "\r"));
        }
        Path w = pasta.resolve("windows16.jrxml");
        Files.write(w, String.format(MODELO, "UTF-16", "x").replace("\n", "\r\n").getBytes(StandardCharsets.UTF_16));
        Relatorio.gravarArquivo(w, new Relatorio(Relatorio.lerArquivo(w)).texto());
        conferir("mantém as quebras de linha do Windows também em UTF-16", Files.readString(w).contains("\r\n"));
        Janela.Documento d = new Janela.Documento();
        d.arquivo = pasta.resolve("quebra.jrxml");
        d.marca = Janela.marcaDoArquivo(d.arquivo);
        conferir("arquivo intocado não dá aviso", !Janela.mudouNoDisco(d));
        Files.writeString(d.arquivo, "outro programa gravou aqui");
        conferir("arquivo alterado por outro programa é percebido", Janela.mudouNoDisco(d));

        conferir("arquivo que sumiu: mensagem em português", explicacao(() -> Relatorio.lerArquivo(pasta.resolve("nada.jrxml"))).contains("não existe mais"));
        conferir("não é XML: mensagem em português", explicacao(() -> new Relatorio("isto não é um relatório")).contains("não é um XML"));
        conferir("XML com defeito: diz a linha", explicacao(() -> new Relatorio("<jasperReport>\n<a>\n</b>\n</jasperReport>")).contains("linha 3"));
    }

    interface Tarefa { void fazer() throws Exception; }

    static String explicacao(Tarefa t) {
        try { t.fazer(); return ""; }
        catch (Exception e) { return Janela.explicar(e); }
    }

    static void edicao() throws Exception {
        Relatorio r = new Relatorio(String.format(MODELO, "UTF-8", "x"));
        String antes = r.texto();
        r.renomear(r.campos().get(0), "cliente");
        conferir("renomear o campo atualiza a ordenação", r.texto().contains("<sortField name=\"cliente\"/>"));
        Element lista = r.parametros().stream().filter(p -> p.getAttribute("name").equals("LISTA")).findFirst().orElseThrow();
        r.renomear(lista, "NOMES");
        conferir("renomear o parâmetro atualiza o $X{IN, …}", r.consulta().contains("$X{IN, nome, NOMES}"));
        r.desfazer();
        r.desfazer();
        conferir("desfazer as duas mudanças volta ao original", r.texto().equals(antes));

        conferir("ordenação por um campo que não existe é apontada antes de compilar",
            Conferencia.conferir(new Relatorio(antes.replace("<sortField name=\"nome\"", "<sortField name=\"sumiu\"")), List.of()).problemas.stream().anyMatch(p -> p.mensagem.contains("sumiu")));
    }

    static void ponte() {
        conferir("ponte: ação que não existe é recusada", recusa("apagar_tudo", Map.of(), true) == 400);
        conferir("ponte: parâmetro obrigatório que falta é recusado", recusa("adicionar_condicao", Map.of(), true) >= 400);
        conferir("ponte: escolha fora da lista é recusada", recusa("adicionar_condicao", Map.of("campo", "x", "datas", "como número"), true) >= 400);
        conferir("ponte: sem confirmação, o que muda a consulta é recusado", recusa("definir_consulta", Map.of("sql", "select 1"), false) >= 400);
        conferir("ponte: o pedido certo passa", recusa("definir_consulta", Map.of("sql", "select 1"), true) == 0);
        Map<String, Object> p = new HashMap<>(Map.of("campo", "x", "datas", "COMO TEXTO"));
        conferir("ponte: escolha com outra caixa vira a da lista", Ponte.recusaDoManifesto("adicionar_condicao", p, true) == null && "como texto".equals(p.get("datas")));
    }

    /** O status da recusa, ou 0 se o pedido passaria. */
    static int recusa(String acao, Map<String, Object> parametros, boolean confirmado) {
        Ponte.Resposta r = Ponte.recusaDoManifesto(acao, new HashMap<>(parametros), confirmado);
        return r == null ? 0 : r.status();
    }
}
