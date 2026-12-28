import java.nio.file.*;
import java.util.*;
import jano.jasperlivre.*;
import org.w3c.dom.Element;

/** Mapa de dependências, remoção planejada e dicionário de tabelas. */
public class TestesDependencias {

    private static int falhas, total;

    static void conferir(String nome, boolean ok, Object saiu) {
        total++;
        if (!ok) falhas++;
        System.out.println((ok ? "  ✓ " : "  ✘ ") + nome + (ok ? "" : " → " + saiu));
    }
    static void igual(String nome, Object saiu, Object esperado) { conferir(nome, String.valueOf(saiu).equals(String.valueOf(esperado)), saiu); }

    static Relatorio base() throws Exception { return new Relatorio(Files.readString(Path.of("testes/relatorios/formulas.jrxml"))); }

    static Dependencias.Item item(Dependencias d, Dependencias.Tipo t, String nome) {
        return d.itens.stream().filter(i -> i.tipo == t && i.nome.equals(nome)).findFirst().orElseThrow(() -> new IllegalStateException(t + " " + nome + " não está em " + d.itens));
    }
    static String nomes(Collection<Dependencias.Item> l) { return l.stream().map(i -> i.tipo + " " + i.nome).sorted().toList().toString(); }

    public static void main(String[] args) throws Exception {
        Relatorio r = base();
        Dependencias d = new Dependencias(r);
        Dependencias.Item pedidos = item(d, Dependencias.Tipo.TABELA, "pedidos p"), clientes = item(d, Dependencias.Tipo.TABELA, "clientes c"), valor = item(d, Dependencias.Tipo.CAMPO, "VALOR");
        conferir("a tabela alcança a coluna, o campo, o total e a folha", Dependencias.alcance(pedidos).containsAll(List.of(valor, item(d, Dependencias.Tipo.TOTAL, "TOTAL"), item(d, Dependencias.Tipo.FORMULA, "DOBRO"))), nomes(Dependencias.alcance(pedidos)));
        igual("o campo é usado pela fórmula e pelo total", nomes(valor.usadoPor), "[FORMULA DOBRO, TOTAL TOTAL]");
        igual("o parâmetro é usado na condição da consulta", nomes(item(d, Dependencias.Tipo.PARAMETRO, "MINIMO").usadoPor), "[CONDICAO p.valor >= $P{MINIMO}]");
        igual("o grupo usa o campo", nomes(item(d, Dependencias.Tipo.CAMPO, "UF").usadoPor), "[GRUPO PorUF]");
        igual("o filtro usa o campo", nomes(item(d, Dependencias.Tipo.CAMPO, "NUMERO").usadoPor), "[FILTRO Filtro do relatório]");
        igual("campos que nada usa", nomes(d.semUso()), "[CAMPO CNPJ, CAMPO DATA, CAMPO FOTO, CAMPO PESO, CAMPO QTD, CAMPO TEXTO_NUM]");
        igual("sem dúvidas nesta consulta", d.duvidas, "[]");

        Dependencias.Plano p = d.planejar(valor);
        igual("tirar VALOR leva a coluna", nomes(p.alvos), "[CAMPO VALOR, COLUNA VALOR]");
        conferir("e a fórmula, o total e o texto que só mostram ele", nomes(p.juntos).contains("FORMULA DOBRO") && nomes(p.juntos).contains("TOTAL TOTAL") && p.juntos.stream().filter(i -> i.tipo == Dependencias.Tipo.ELEMENTO).count() == 2, nomes(p.juntos));
        String antes = r.xml();
        d.remover(p, p.juntos, p.titulos);
        conferir("depois de tirar, a conferência não acha erro", Conferencia.conferir(r, List.of()).erros() == 0, Conferencia.conferir(r, List.of()).problemas);
        conferir("a coluna saiu do SELECT e do relatório", !r.consulta().contains("AS VALOR") && !r.xml().contains("$F{VALOR}"), r.consulta());
        r.desfazer();
        conferir("e volta com um Ctrl+Z", r.xml().equals(antes), "");

        d = new Dependencias(r);
        p = d.planejar(item(d, Dependencias.Tipo.CAMPO, "UF"));
        igual("o que muda o relatório inteiro fica para revisar", nomes(p.revisar), "[GRUPO PorUF]");
        p = d.planejar(item(d, Dependencias.Tipo.TABELA, "clientes c"));
        conferir("tirar a tabela leva os campos dela", nomes(p.juntos).contains("CAMPO CLIENTE") && nomes(p.juntos).contains("CAMPO FOTO") && !nomes(p.juntos).contains("CAMPO VALOR"), nomes(p.juntos));
        conferir("as colunas dela saem sempre, não são escolha", nomes(p.alvos).contains("COLUNA CLIENTE") && !nomes(p.juntos).contains("COLUNA"), nomes(p.alvos));
        d.remover(p, p.juntos, p.titulos);
        conferir("a consulta fica só com pedidos", new ConsultaSql(r.consulta()).tabelas.size() == 1 && new ConsultaSql(r.consulta()).editavel() && !r.consulta().contains("c."), r.consulta());
        r.desfazer();
        d = new Dependencias(r);
        conferir("a tabela principal diz por que não sai", d.planejar(item(d, Dependencias.Tipo.TABELA, "pedidos p")).impedimento != null, "");

        // relatórios de exemplo: o mapa não pode falhar em nenhum
        int n = 0; String ruim = "";
        try (var s = Files.walk(Path.of("testes/relatorios"))) {
            for (Path f : s.filter(x -> x.toString().endsWith(".jrxml")).toList()) try {
                Dependencias m = new Dependencias(new Relatorio(Files.readString(f)));
                for (Dependencias.Item i : m.itens) if (i.conjunto != null && i.tipo.ordinal() <= Dependencias.Tipo.TOTAL.ordinal()) m.planejar(i);
                n++;
            } catch (Exception e) { ruim += f.getFileName() + ": " + e + " " + e.getStackTrace()[0] + "\n"; }
        }
        conferir("mapa de " + n + " relatórios de exemplo", ruim.isEmpty() && n > 0, ruim);

        // ------------------------------------------------ dicionário
        System.setProperty("jasperlivre.dicionario", Path.of("build/testes/dicionario.csv").toAbsolutePath().toString());
        Files.deleteIfExists(Path.of("build/testes/dicionario.csv"));
        Path sql = Path.of("build/testes/esquema.sql"), csv = Path.of("build/testes/tabelas.csv");
        Files.writeString(sql, """
            -- clientes; do sistema
            CREATE TABLE IF NOT EXISTS vendas.clientes (id INTEGER NOT NULL PRIMARY KEY, nome VARCHAR(60) DEFAULT 'a, (b', limite NUMERIC(15,2), criado TIMESTAMP, CONSTRAINT uk UNIQUE (nome));
            create table "pedidos" (id bigint, id_cliente int references vendas.clientes(id), vendedor NUMBER(9), emissao date,
              ativo boolean, FOREIGN KEY (vendedor) REFERENCES vendedores (id));
            """);
        Files.writeString(csv, "TABELA;COLUNA;TIPO\nvendedores;id;NUMBER(9,0)\nvendedores;nome;VARCHAR2\nitens;id_pedido;NUMBER(10)\n");
        DicionarioTabelas x = new DicionarioTabelas();
        igual("importa CREATE TABLE", x.importar(sql), 2);
        igual("e CSV, juntando", x.importar(csv) + " " + x.tabelas.keySet(), "2 [itens, pedidos, vendas.clientes, vendedores]");
        x.gravar();
        x = DicionarioTabelas.carregar();
        igual("guarda e lê de volta", x.colunas("CLIENTES").stream().map(c -> c.nome() + ":" + c.tipo()).toList(), "[id:INTEGER, nome:VARCHAR(60), limite:NUMERIC(15,2), criado:TIMESTAMP]");
        List<ConsultaSql.Tabela> atuais = new ConsultaSql("select p.id from pedidos p").tabelas;
        igual("sugere a ligação pela chave estrangeira", x.sugerirLigacao("vendas.clientes", "c", atuais), "c.id = p.id_cliente");
        igual("inclusive a declarada no fim da tabela", x.sugerirLigacao("vendedores", "v", atuais), "v.id = p.vendedor");
        igual("e pelo nome da coluna", x.sugerirLigacao("pedidos", "p", new ConsultaSql("select i.id_pedido from itens i").tabelas), "p.id = i.id_pedido");
        igual("tipos do banco viram tipos Java", List.of("NUMERIC(15,2)", "NUMBER(9)", "NUMBER", "bigint", "date", "timestamp with time zone", "boolean", "varchar(10)", "double precision", "bit").stream().map(t -> DicionarioTabelas.tipoJava(t).replaceAll(".*\\.", "")).toList(),
            "[BigDecimal, Integer, BigDecimal, Long, Date, Timestamp, Boolean, String, Double, Boolean]");
        Path ruimCsv = Path.of("build/testes/ruim.csv");
        Files.writeString(ruimCsv, "a;b\n1;2\n");
        try { x.importar(ruimCsv); conferir("arquivo que não serve é explicado", false, "passou"); }
        catch (IllegalArgumentException e) { conferir("arquivo que não serve é explicado", e.getMessage().contains("tabela, coluna e tipo"), e.getMessage()); }

        System.out.println(falhas == 0 ? "\n" + total + " testes passaram." : "\n" + falhas + " de " + total + " testes falharam.");
        System.exit(falhas == 0 ? 0 : 1);
    }
}
