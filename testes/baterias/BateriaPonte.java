package jano.jasperlivre;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import javax.swing.*;

/**
 * A Ponte de verdade, por HTTP: pedidos certos, errados, malformados e simultâneos. Nenhum pode dar
 * erro interno, uma recusa não pode mudar nada, e o que muda tem de continuar compilando. Uso:
 * BateriaPonte pasta semente pedidos
 */
public class BateriaPonte {
    static HttpClient h = HttpClient.newHttpClient();
    static String base, tok;

    static HttpResponse<String> ped(String corpo, String t) throws Exception {
        return h.send(
                HttpRequest.newBuilder(URI.create(base + "acao"))
                        .timeout(java.time.Duration.ofSeconds(60))
                        .header("Authorization", "Bearer " + t)
                        .POST(HttpRequest.BodyPublishers.ofString(corpo))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    static int falhas = 0;

    static void t(String n, boolean ok) {
        if (!ok) falhas++;
        System.out.println((ok ? "ok    " : "FALHA ") + n);
    }

    /** O relatório como está agora, lido na mesma thread que o muda. */
    static String xml(Janela j) throws Exception {
        String[] x = {null};
        SwingUtilities.invokeAndWait(() -> x[0] = j.rel.xml());
        return x[0];
    }

    static String diferenca(String a, String b) {
        int i = 0;
        while (i < Math.min(a.length(), b.length()) && a.charAt(i) == b.charAt(i)) i++;
        return a.substring(Math.max(0, i - 60), Math.min(a.length(), i + 120)) + "\n   => " + b.substring(Math.max(0, i - 60), Math.min(b.length(), i + 120));
    }

    public static void main(String[] a) throws Exception {
        Path casa = Files.createDirectories(Path.of(a[0]).toAbsolutePath());
        System.setProperty("java.util.prefs.userRoot", casa.resolve("prefs").toString());
        System.setProperty("jasperlivre.teste", "true");
        Path rel = casa.resolve("pedidos.jrxml");
        Files.copy(
                Path.of("testes/relatorios/pedidos.jrxml"),
                rel,
                StandardCopyOption.REPLACE_EXISTING);
        App.main(new String[] {rel.toString()});
        Janela j = null;
        for (int i = 0; i < 200 && (j == null || j.rel == null); i++) {
            Thread.sleep(100);
            for (var w : java.awt.Window.getWindows())
                if (w instanceof Janela x && x.isShowing()) j = x;
        }
        Path ex = Ponte.pastaExecucao().resolve("jasperlivre.json");
        for (int i = 0; i < 50 && !Files.exists(ex); i++) Thread.sleep(100);
        Map<?, ?> d = (Map<?, ?>) Ponte.Json.ler(Files.readString(ex));
        base = "http://127.0.0.1:" + d.get("porta") + "/ponte/";
        tok = (String) d.get("token");
        t("sem token", ped("{}", "x").statusCode() == 401);
        for (String c :
                new String[] {
                    "",
                    "{",
                    "[]",
                    "null",
                    "\"x\"",
                    "{\"acao\":}",
                    "{\"acao\":\"compilar\"",
                    "{\"a\":\"\\u12\"}",
                    "[".repeat(30000),
                    "{\"a\":".repeat(9000),
                    "x".repeat(70000),
                    "{\"acao\":\"compilar\",\"parametros\":[1]}",
                    "{\"a\":\"\\"
                }) {
            int s;
            try {
                s = ped(c, tok).statusCode();
            } catch (Exception e) {
                s = -1;
            }
            t("malformado " + c.substring(0, Math.min(22, c.length())) + " -> " + s, s == 400);
        }
        t("acao desconhecida", ped("{\"acao\":\"nada\"}", tok).statusCode() == 400);
        t(
                "sem confirmar",
                ped("{\"acao\":\"remover_campo\",\"parametros\":{\"nome\":\"CLIENTE\"}}", tok)
                                .statusCode()
                        == 409);
        Map<?, ?> man = (Map<?, ?>) Ponte.Json.ler(Ponte.manifesto());
        List<?> ac = (List<?>) man.get("acoes");
        Random g = new Random(Long.parseLong(a[1]));
        int n = Integer.parseInt(a[2]);
        List<String> valores =
                new ArrayList<>(
                        List.of(
                                "CLIENTE",
                                "VALOR",
                                "cliente",
                                "Não Existe",
                                "TOTAL",
                                "ção é ü",
                                "a\"b<c>&d",
                                "]]>",
                                "$F{X}",
                                "${x}",
                                "\n\t",
                                "'; DROP TABLE x; --",
                                "😀 emoji",
                                "   ",
                                "0",
                                "-1",
                                "x".repeat(3000),
                                "NOME = conta",
                                "DOBRO = {VALOR} * 2",
                                "F = se {VALOR} > 1 então \"a\" senão \"b\"",
                                "DOBRO = {VALOR} * 3",
                                "G = {",
                                "= 1",
                                "SELECT A.CODIGO, A.CLIENTE, SUM(A.VALOR) TOTAL FROM PEDIDOS A"
                                    + " WHERE A.DATA >= $P{DATA_INI} GROUP BY A.CODIGO, A.CLIENTE",
                                "SELECT * FROM T",
                                "select",
                                "SELECT 'a--b' X, /* c */ Y FROM T1, T2 WHERE T1.A = T2.B(+)",
                                "WITH q AS (SELECT 1 a FROM dual) SELECT a FROM q",
                                "DATA",
                                "data, cliente, valor",
                                "1abc",
                                "class",
                                "PEDIDO"));
        for (String c : new String[] {"campo", "1"}) valores.add(c);
        j.rel.campos().forEach(f -> valores.add(f.getAttribute("name")));
        j.rel.parametros().forEach(f -> valores.add(f.getAttribute("name")));
        Map<String, Integer> st = new TreeMap<>();
        final Janela jj = j;
        int invalidos = 0;
        long t0 = System.currentTimeMillis();
        for (int k = 0; k < n; k++) {
            Map<?, ?> x = (Map<?, ?>) ac.get(g.nextInt(ac.size()));
            String nome = (String) x.get("nome");
            if (nome.equals("abrir_tela")
                    || nome.matches("compilar|explicar_compilacao") && g.nextInt(4) > 0) continue;
            Map<String, Object> ps = new LinkedHashMap<>();
            for (var e : ((Map<?, ?>) x.get("parametros")).entrySet()) {
                if (g.nextInt(7) == 0) continue;
                Map<?, ?> r = (Map<?, ?>) e.getValue();
                Object v =
                        r.get("opcoes") instanceof List<?> o && g.nextInt(8) > 0
                                ? o.get(g.nextInt(o.size()))
                                : valores.get(g.nextInt(valores.size()));
                if (g.nextInt(40) == 0) v = List.of(1, 2);
                if (g.nextInt(40) == 0) v = 12.5;
                ps.put(e.getKey().toString(), v);
            }
            Map<String, Object> pd = new LinkedHashMap<>();
            pd.put("id_pedido", "p" + k);
            pd.put("acao", nome);
            pd.put("parametros", ps);
            pd.put("confirmado", g.nextInt(10) > 0);
            String corpo = Ponte.Json.escrever(pd);
            String antes = xml(jj);
            HttpResponse<String> r = ped(corpo, tok);
            Map<?, ?> o = (Map<?, ?>) Ponte.Json.ler(r.body());
            String cod =
                    o.get("erro") instanceof Map<?, ?> e ? String.valueOf(e.get("codigo")) : "ok";
            st.merge(nome + " " + r.statusCode() + " " + cod, 1, Integer::sum);
            if (r.statusCode() >= 500
                    || (o.get("mensagem") != null
                                    ? "" + o.get("mensagem")
                                    : "" + ((Map<?, ?>) o.get("erro")).get("mensagem"))
                            .matches("(?s).*(Exception|java\\.lang|\\bnull\\b).*")) {
                falhas++;
                System.out.println(
                        "FALHA "
                                + corpo.substring(0, Math.min(330, corpo.length()))
                                + "\n   -> "
                                + r.body().substring(0, Math.min(500, r.body().length())));
            }
            if (!"p".concat("" + k).equals(o.get("id_pedido"))) t("id do pedido", false);
            if (r.statusCode() != 200 && !antes.equals(xml(jj))) {
                falhas++;
                System.out.println(
                        "FALHA recusou mas mudou: "
                                + corpo.substring(0, Math.min(300, corpo.length()))
                                + "\n   " + diferenca(antes, xml(jj)));
            }
            String xml = xml(jj);
            if (!xml.equals(antes))
                try {
                    if (!new Relatorio(xml).xml().equals(xml))
                        throw new Exception("releitura difere");
                    try {
                        net.sf.jasperreports.engine.JasperCompileManager.compileReport(
                                new java.io.ByteArrayInputStream(xml.getBytes("UTF-8")));
                    } catch (Throwable e) {
                        if (invalidos++ < 12) {
                            falhas++;
                            System.out.println(
                                    "NAO COMPILA depois de "
                                            + corpo.substring(0, Math.min(300, corpo.length()))
                                            + "\n   "
                                            + String.valueOf(e.getMessage())
                                                    .replace("\n", " ")
                                                    .substring(
                                                            0,
                                                            Math.min(
                                                                    260,
                                                                    String.valueOf(e.getMessage())
                                                                            .length())));
                        }
                        SwingUtilities.invokeAndWait(() -> jj.rel.desfazer());
                        if (!xml(jj).equals(antes))
                            System.out.println("   (desfazer nao voltou)");
                    }
                } catch (Exception e) {
                    falhas++;
                    System.out.println("FALHA " + e + " " + corpo);
                }
        }
        System.out.println(n + " pedidos em " + (System.currentTimeMillis() - t0) + " ms");
        st.forEach((k, v) -> System.out.println("  " + v + " " + k));
        ExecutorService p = Executors.newFixedThreadPool(12);
        List<Future<Integer>> fs = new ArrayList<>();
        for (int k = 0; k < 60; k++) {
            int q = k;
            fs.add(
                    p.submit(
                            () ->
                                    ped(
                                                    q % 2 == 0
                                                            ? "{\"acao\":\"descrever_relatorio\"}"
                                                            : "{\"acao\":\"adicionar_campo\",\"parametros\":{\"nome\":\"C"
                                                                    + q
                                                                    + "\"}}",
                                                    tok)
                                            .statusCode()));
        }
        int bons = 0;
        for (var f : fs) if (f.get() == 200) bons++;
        t("60 pedidos juntos: " + bons, bons == 60);
        System.out.println("falhas " + falhas);
        Runtime.getRuntime().halt(falhas == 0 ? 0 : 1);
    }
}
