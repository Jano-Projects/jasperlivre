import java.util.*;
import jano.jasperlivre.ConsultaSql;

/** Edição da consulta por partes: ler, acrescentar e tirar tabelas, colunas e condições sem mexer no resto. */
public class TestesConsulta {

    private static int falhas, total;

    static void igual(String nome, Object saiu, Object esperado) {
        total++;
        boolean ok = Objects.equals(String.valueOf(saiu), String.valueOf(esperado));
        if (!ok) falhas++;
        System.out.println((ok ? "  ✓ " : "  ✘ ") + nome + (ok ? "" : "\n--- saiu:\n" + saiu + "\n--- esperado:\n" + esperado));
    }

    interface Acao { String faz() throws ConsultaSql.NaoDa; }
    static String ou(Acao a) { try { return a.faz(); } catch (ConsultaSql.NaoDa e) { return "NÃO DÁ: " + e.getMessage(); } }
    static void recusa(String nome, Acao a, String motivo) { String s = ou(a); igual(nome, s.startsWith("NÃO DÁ") && s.contains(motivo) ? "ok" : s, "ok"); }

    static final String GRANDE = """
        SELECT p.numero AS NUMERO, -- o número
               c.nome AS CLIENTE,
               c.uf UF,
               COALESCE(v.nome, 'sem, vendedor (x)') AS VENDEDOR,
               p.valor
          FROM vendas.pedidos p
          JOIN clientes c ON c.id = p.cliente AND c.ativo = 1
          LEFT JOIN cidades ci ON ci.id = c.cidade
          LEFT JOIN vendedores v ON v.id = p.vendedor
         WHERE p.empresa = $P{EMPRESA} -- só a empresa
           AND p.data BETWEEN $P{INI} AND $P{FIM}
           AND c.uf <> 'EX'
           AND $X{IN, v.id, VENDEDORES}
         ORDER BY c.nome, 1, 5 DESC""";

    public static void main(String[] args) {
        ConsultaSql q = new ConsultaSql(GRANDE);
        igual("colunas pelo nome", q.colunas.stream().map(ConsultaSql.Coluna::nome).toList(), "[NUMERO, CLIENTE, UF, VENDEDOR, valor]");
        igual("tabela de cada coluna", q.colunas.stream().map(q::tabelasDe).toList(), "[[P], [C], [C], [V], [P]]");
        igual("tabelas, apelidos e junções", q.tabelas.stream().map(t -> t.nome() + "/" + t.apelido() + "/" + t.juncao() + "/" + t.usa()).toList(),
            "[vendas.pedidos/p//[], clientes/c/JOIN/[P], cidades/ci/LEFT JOIN/[C], vendedores/v/LEFT JOIN/[P]]");
        igual("condições separadas (BETWEEN não divide)", q.condicoes.size() + " " + q.condicoes.stream().map(ConsultaSql.Parte::tabelas).toList(), "4 [[P], [P], [C], [V]]");
        igual("parâmetros, inclusive no $X{}", ConsultaSql.parametros(GRANDE), "[EMPRESA, INI, FIM, VENDEDORES]");
        igual("quem sai junto com a tabela", q.dependentes(q.tabela("c")).stream().map(ConsultaSql.Tabela::chave).toList(), "[c, ci]");

        String s = ou(() -> q.adicionarTabela("transportadoras", "t", "LEFT JOIN", "t.id = p.transportadora"));
        igual("acrescentar tabela", s, GRANDE.replace("v.id = p.vendedor\n", "v.id = p.vendedor\n  LEFT JOIN transportadoras t ON t.id = p.transportadora\n"));
        String s2 = ou(() -> new ConsultaSql(s).adicionarColuna("t.nome", "TRANSPORTADORA"));
        igual("acrescentar coluna, alinhada com as outras", s2, s.replace("       p.valor\n", "       p.valor,\n       t.nome AS TRANSPORTADORA\n"));
        igual("tirar a tabela volta ao que era", ou(() -> new ConsultaSql(s2).removerTabela(new ConsultaSql(s2).tabela("T"))), GRANDE);

        igual("tirar tabela leva colunas, junções, condições e ordem", ou(() -> q.removerTabela(q.tabela("c"))), """
            SELECT p.numero AS NUMERO, -- o número
                   COALESCE(v.nome, 'sem, vendedor (x)') AS VENDEDOR,
                   p.valor
              FROM vendas.pedidos p
              LEFT JOIN vendedores v ON v.id = p.vendedor
             WHERE p.empresa = $P{EMPRESA} -- só a empresa
               AND p.data BETWEEN $P{INI} AND $P{FIM}
               AND $X{IN, v.id, VENDEDORES}
             ORDER BY 1, 3 DESC""");
        igual("tirar a condição do $X{}", ou(() -> q.removerTabela(q.tabela("v"))).contains("VENDEDORES"), false);
        igual("tirar a primeira coluna acerta o ORDER BY por posição", ou(() -> q.removerColuna(q.colunas.get(0))).endsWith("ORDER BY c.nome, 4 DESC"), true);
        recusa("tirar a tabela principal é explicado", () -> q.removerTabela(q.tabela("p")), "não sobra nenhuma");
        igual("nova condição no fim do WHERE", ou(() -> q.adicionarCondicao("p.valor > 10")), GRANDE.replace("VENDEDORES}\n", "VENDEDORES}\n   AND p.valor > 10\n"));
        igual("tirar a primeira condição", ou(() -> q.removerCondicao(q.condicoes.get(0))).contains("WHERE p.data BETWEEN"), true);

        igual("AND alinhado com o WHERE", ou(() -> new ConsultaSql("SELECT a\n  FROM t\n WHERE a = 1").adicionarCondicao("b = 2")), "SELECT a\n  FROM t\n WHERE a = 1\n   AND b = 2");
        ConsultaSql u = new ConsultaSql("select a, b from t");
        igual("coluna sem dizer a tabela, com uma tabela só", u.colunas.stream().map(u::tabelasDe).toList(), "[[T], [T]]");
        String w = ou(() -> u.adicionarCondicao("a = 1 or b = 2"));
        igual("condição com OR vai entre parênteses", w, "select a, b from t WHERE (a = 1 or b = 2)");
        igual("e a última condição leva o WHERE junto", ou(() -> new ConsultaSql(w).removerCondicao(new ConsultaSql(w).condicoes.get(0))), "select a, b from t");
        igual("WHERE com OR ganha parênteses antes do AND", ou(() -> new ConsultaSql("select a from t where a=1 or a=2 order by a").adicionarCondicao("b = 3")), "select a from t where (a=1 or a=2) AND b = 3 order by a");
        igual("tirar coluna usada na ordem pelo nome", ou(() -> new ConsultaSql("select x.a, x.b as BB from x order by BB").removerColuna(new ConsultaSql("select x.a, x.b as BB from x order by BB").coluna("bb"))), "select x.a from x");
        ConsultaSql g = new ConsultaSql("SELECT c.uf, SUM(p.v) AS TOTAL FROM p JOIN c ON c.id = p.c GROUP BY c.uf HAVING SUM(p.v) > 0");
        igual("com GROUP BY, a coluna entra nos dois", ou(() -> g.adicionarColuna("c.cidade", "CIDADE")), "SELECT c.uf, SUM(p.v) AS TOTAL, c.cidade FROM p JOIN c ON c.id = p.c GROUP BY c.uf, c.cidade HAVING SUM(p.v) > 0");
        igual("menos a que é soma", ou(() -> g.adicionarColuna("COUNT(*)", "QTD")).contains("GROUP BY c.uf HAVING"), true);
        ConsultaSql v = new ConsultaSql("SELECT a.x, b.y FROM a, b WHERE a.id = b.id(+) AND a.k = 1");
        igual("FROM com vírgulas: tabela nova segue o estilo", ou(() -> v.adicionarTabela("c", "", "JOIN", "c.id = a.c")), "SELECT a.x, b.y FROM a, b, c WHERE a.id = b.id(+) AND a.k = 1 AND c.id = a.c");
        igual("FROM com vírgulas: tirar a primeira", ou(() -> v.removerTabela(v.tabela("a"))), "SELECT b.y FROM b");
        ConsultaSql o = new ConsultaSql("WITH x AS (SELECT id, nome FROM y WHERE k = 1) SELECT x.nome, (SELECT MAX(z.d) FROM z WHERE z.id = x.id) AS ULT FROM x LEFT JOIN (SELECT id FROM k) kk ON kk.id = x.id");
        igual("WITH e subconsultas", o.colunas.stream().map(ConsultaSql.Coluna::nome).toList() + " " + o.tabelas.stream().map(ConsultaSql.Tabela::chave).toList(), "[nome, ULT] [x, kk]");
        igual("tirar a subconsulta do FROM", ou(() -> o.removerTabela(o.tabela("kk"))).endsWith("AS ULT FROM x"), true);
        igual("colunas incertas", new ConsultaSql("select nome, a.*, b.k from a join b on a.i = b.i").colunasIncertas().size(), 2);
        igual("CASE, EXTRACT e nomes entre aspas", new ConsultaSql("select case when a.x = 1 then 'A' else 'B' end SIT, extract(year from a.d) ANO, a.\"Nome Fantasia\" from a").colunas.stream().map(ConsultaSql.Coluna::nome).toList(), "[SIT, ANO, Nome Fantasia]");
        igual("esquema.tabela.coluna", new ConsultaSql("select v.ped.num from v.ped join c on c.i = v.ped.c").colunas.get(0).tabelas(), "[PED]");
        igual("SELECT DISTINCT TOP", new ConsultaSql("select distinct top 10 a.x, a.y from a").colunas.size(), 2);

        // o que cada banco tem de seu
        ConsultaSql g1 = new ConsultaSql("SELECT c.nome, c.uf, SUM(c.v) total FROM c GROUP BY 1, 2 ORDER BY 2, 1");
        igual("GROUP BY pela posição: a coluna que saiu continua agrupando", ou(() -> g1.removerColuna(g1.colunas.get(0))), "SELECT c.uf, SUM(c.v) total FROM c GROUP BY c.nome, 1 ORDER BY 1");
        ConsultaSql nl = new ConsultaSql("SELECT c.nome FROM clientes c WITH (NOLOCK) INNER JOIN pedidos p (NOLOCK) ON p.c = c.id WHERE c.ativo = 1");
        igual("SQL Server: WITH (NOLOCK)", nl.tabelas.stream().map(t -> t.nome() + "/" + t.apelido() + "/" + t.ligacao()).toList(), "[clientes/c/, pedidos/p/p.c = c.id]");
        igual("SQL Server: tirar a tabela leva a dica dela", ou(() -> nl.removerTabela(nl.tabela("p"))), "SELECT c.nome FROM clientes c WITH (NOLOCK) WHERE c.ativo = 1");
        ConsultaSql or = new ConsultaSql("SELECT a.x FROM esq.tabela@link a WHERE a.t = q'[it's]' AND a.k = 1");
        igual("Oracle: tabela@link e q'[...]'", or.motivo + " " + or.tabelas.get(0).nome() + "/" + or.tabelas.get(0).apelido() + " " + or.condicoes.size(), "null esq.tabela@link/a 2");
        igual("PostgreSQL: coluna::tipo", new ConsultaSql("SELECT c.nome::text, d.uf::varchar(2), c.v::int AS v FROM c, d").colunas.stream().map(ConsultaSql.Coluna::nome).toList(), "[nome, uf, v]");

        for (String[] c : new String[][]{{"select a from t union all select b from u", "UNION"}, {"$P!{SQL}", "parâmetro"}, {"exec proc 1", "Não é um SELECT"}, {"", "vazia"},
            {"select a from $P!{TAB}", "vem de um parâmetro"}, {"select (a from t", "parêntese"}, {"select 'a from t", "aspas"}})
            igual("não edita por partes: " + c[1], String.valueOf(new ConsultaSql(c[0]).motivo).contains(c[1]), true);
        recusa("apelido repetido", () -> q.adicionarTabela("outra", "C", "JOIN", "C.id = p.x"), "Já existe");
        recusa("tabela sem ligação", () -> q.adicionarTabela("outra", "o", "JOIN", ""), "se liga");
        recusa("trecho que tenta emendar outro comando", () -> q.adicionarCondicao("1 = 1; delete from pedidos"), "sem \";\"");
        recusa("trecho com parênteses a mais", () -> q.adicionarColuna("a) FROM x (", "B"), ")");
        recusa("única coluna", () -> new ConsultaSql("select a from t").removerColuna(new ConsultaSql("select a from t").colunas.get(0)), "única coluna");
        System.out.println(falhas == 0 ? "\n" + total + " testes passaram." : "\n" + falhas + " de " + total + " testes falharam.");
        System.exit(falhas == 0 ? 0 : 1);
    }
}
