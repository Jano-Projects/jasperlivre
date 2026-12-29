import java.util.*;
import jano.jasperlivre.CondicoesSql;
import jano.jasperlivre.CondicoesSql.*;
import jano.jasperlivre.ConsultaSql;

/** O WHERE em grupos: ler, descrever em português, simular os parâmetros e mudar sem alterar o sentido do resto. */
public class TestesCondicoes {

    private static int falhas, total;

    static void igual(String nome, Object saiu, Object esperado) {
        total++;
        boolean ok = Objects.equals(String.valueOf(saiu), String.valueOf(esperado));
        if (!ok) falhas++;
        System.out.println((ok ? "  ✓ " : "  ✘ ") + nome + (ok ? "" : "\n--- saiu:\n" + saiu + "\n--- esperado:\n" + esperado));
    }

    static final String S = "SELECT n.a FROM notas n WHERE ";
    static CondicoesSql c(String onde) { return new CondicoesSql(new ConsultaSql(S + onde)); }
    static String pt(String onde) { return c(onde).emPortugues(); }
    interface Acao { String faz() throws ConsultaSql.NaoDa; }
    static String ou(Acao a) { try { String s = a.faz(); return s.startsWith(S) ? s.substring(S.length()) : s; } catch (ConsultaSql.NaoDa e) { return "NÃO DÁ: " + e.getMessage(); } }

    static final String PEDIDOS = """
        SELECT n.COD AS COD
        FROM PEDIDOS n
        WHERE (n.VENDEDOR = $P{VENDEDOR}
            OR n.CIDADE = $P{CIDADE}
            OR (n.COD = $P{CODIGO}
                AND n.ENTREGA >= $P{DE}
                AND n.ENTREGA < CAST($P{ATE} AS DATE) + 1))
            ORDER BY n.VENDEDOR""";

    /** O valor verdade de uma condição só com letras (A, B, C…), para provar que uma mudança não alterou o sentido. */
    static boolean vale(No n, int bits) {
        return switch (n.tipo) {
            case TODAS -> n.filhos.stream().allMatch(f -> vale(f, bits));
            case QUALQUER -> n.filhos.stream().anyMatch(f -> vale(f, bits));
            case NAO -> !vale(n.filhos.get(0), bits);
            default -> (bits >> (n.coluna.charAt(0) - 'A') & 1) == 1;
        };
    }

    public static void main(String[] a) throws Exception {
        CondicoesSql d = new CondicoesSql(new ConsultaSql(PEDIDOS));
        igual("PEDIDOS em português", d.emPortugues(), """
            QUALQUER UMA destas basta:
                Opção 1: VENDEDOR é igual ao parâmetro VENDEDOR
                Opção 2: CIDADE é igual ao parâmetro CIDADE
                Opção 3: TODAS estas precisam valer:
                    COD é igual ao parâmetro CODIGO
                    ENTREGA é maior ou igual ao parâmetro DE
                    ENTREGA vai até o fim do dia do parâmetro ATE""");
        No g3 = d.raiz.filhos.get(2);
        igual("tudo vazio não traz nada", CondicoesSql.efeito(d.raiz, Set.of()), Efeito.NUNCA_VALE);
        igual("só o vendedor", CondicoesSql.efeito(d.raiz, Set.of("VENDEDOR")), Efeito.FILTRA);
        igual("código sem as datas", CondicoesSql.efeito(d.raiz, Set.of("CODIGO")), Efeito.NUNCA_VALE);
        igual("o que falta", CondicoesSql.vazios(g3, Set.of("CODIGO", "DE")), "[ATE]");
        igual("falta: a opção já começada", CondicoesSql.falta(d.raiz, Set.of("CODIGO", "DE")), "ATE");
        igual("falta: nada começado", CondicoesSql.falta(d.raiz, Set.of()), "uma das opções (VENDEDOR; ou CIDADE; ou CODIGO, DE e ATE)");
        igual("falta: exigência e alternativa juntas", CondicoesSql.falta(c("n.a = $P{A} AND (n.b = $P{B} OR n.c = $P{C} AND n.d = $P{D})").raiz, Set.of("C")), "A e D");
        igual("número e datas", CondicoesSql.efeito(d.raiz, Set.of("CODIGO", "DE", "ATE")), Efeito.FILTRA);
        igual("parâmetro opcional: vazio libera tudo", CondicoesSql.efeito(c("($P{X} IS NULL OR n.a = $P{X})").raiz, Set.of()), Efeito.VALE_SEMPRE);
        igual("$X{IN} sem lista não filtra", CondicoesSql.efeito(c("$X{IN, n.uf, UFS}").raiz, Set.of()), Efeito.VALE_SEMPRE);
        igual("negação de comparação vazia continua sem trazer", CondicoesSql.efeito(c("NOT (n.a = $P{X})").raiz, Set.of()), Efeito.NUNCA_VALE);

        String[][] frases = {
            {"n.a = 1", "a é igual a 1"}, {"n.a <> 'x''y'", "a é diferente de \"x'y\""}, {"n.a != $P{P}", "a é diferente do parâmetro P"}, {"n.a > $P{P}", "a é maior que o parâmetro P"},
            {"n.a IS NOT NULL", "a está preenchido"}, {"n.a IN (1, 2,3)", "a está na lista: 1; 2; 3"}, {"$X{NOTIN, n.uf, UFS}", "uf não está na lista do parâmetro UFS"},
            {"n.a BETWEEN 1 AND 2", "a está entre 1 e 2"}, {"n.d >= DATE '2026-12-01'", "d é maior ou igual a 01/12/2026"}, {"n.d < DATE_ADD($P{F}, INTERVAL 1 DAY)", "d vai até o fim do dia do parâmetro F"},
            {"n.d < DATEADD(DAY, 1, $P{F})", "d vai até o fim do dia do parâmetro F"}, {"n.d < TRUNC($P{F}) + 1", "d vai até o fim do dia do parâmetro F"}, {"n.d >= TRUNC($P{I})", "d vem a partir do dia do parâmetro I"}, {"n.d >= CAST($P{I} AS DATE)", "d vem a partir do dia do parâmetro I"}, {"n.d < DATEADD(DAY, 1, CAST($P{F} AS DATE))", "d vai até o fim do dia do parâmetro F"},
            {"UPPER(n.nome) LIKE '%A%'", "UPPER(n.nome) parece com \"%A%\""},
            {"EXISTS (SELECT 1 FROM x WHERE x.a = 1 AND x.b = 2)", "EXISTS (SELECT 1 FROM x WHERE x.a = 1 AND x.b = 2)"}, {"n.a IN (SELECT b FROM t)", "n.a IN (SELECT b FROM t)"},
            {"CASE WHEN n.a = 1 AND n.b = 2 THEN 1 ELSE 0 END = 1", "CASE WHEN n.a = 1 AND n.b = 2 THEN 1 ELSE 0 END é igual a 1"}, {"(n.a + 1) * 2 >= 10", "(n.a + 1) * 2 é maior ou igual a 10"}};
        for (String[] f : frases) igual(f[0], pt(f[0]), f[1]);

        // escrever e ler de volta dá a mesma comparação, em cada banco
        for (Banco b : Banco.values()) for (Op op : Op.values()) {
            if (op == Op.PERIODO) continue;
            List<String> v = op.semValor() ? List.of() : op == Op.ENTRE || op == Op.FORA_DO_INTERVALO ? List.of("$P{A}", "$P{B}") : List.of("$P{A}");
            No n = c(CondicoesSql.escrever("n.x", op, v, b)).raiz;
            if (n.op != op || !n.valores.equals(v) || !n.coluna.equals("n.x")) igual("ida e volta " + op + " " + b, n.op + " " + n.valores, op + " " + v);
        }
        igual("ida e volta das comparações em cada tipo de banco", "ok", "ok");
        // a data que o sistema envia como texto é convertida no SQL, e a tela continua entendendo a condição
        for (Banco b : Banco.values()) for (Op op : new Op[]{Op.INICIO_DO_DIA, Op.FIM_DO_DIA}) {
            String s = CondicoesSql.escrever("n.x", op, List.of(CondicoesSql.textoEmData("$P{A}", b)), b);
            No n = c(s).raiz;
            igual("data como texto " + op + " " + b, n.op + " " + n.valores + " " + CondicoesSql.dataComoTexto(s), op + " [$P{A}] true");
        }
        igual("data como texto no Oracle", CondicoesSql.escrever("n.d", Op.PERIODO, List.of(CondicoesSql.textoEmData("$P{I}", Banco.ORACLE), CondicoesSql.textoEmData("$P{F}", Banco.ORACLE)), Banco.ORACLE),
            "n.d >= TO_DATE(SUBSTR(TRIM($P{I}), 1, 10), 'DD/MM/YYYY') AND n.d < TO_DATE(SUBSTR(TRIM($P{F}), 1, 10), 'DD/MM/YYYY') + 1");
        igual("TO_DATE escrito à mão", pt("n.d < TO_DATE($P{F},'DD/MM/YYYY')+1"), "d vai até o fim do dia do parâmetro F");
        igual("data de verdade não é texto", CondicoesSql.dataComoTexto("n.d >= TRUNC($P{I})"), false);

        igual("período", CondicoesSql.escrever("n.d", Op.PERIODO, List.of("$P{I}", "$P{F}"), Banco.PADRAO), "n.d >= CAST($P{I} AS DATE) AND n.d < CAST($P{F} AS DATE) + 1");
        igual("período no Oracle", CondicoesSql.escrever("n.d", Op.PERIODO, List.of("$P{I}", "$P{F}"), Banco.ORACLE), "n.d >= TRUNC($P{I}) AND n.d < TRUNC($P{F}) + 1");
        igual("período com datas fixas", CondicoesSql.escrever("n.d", Op.PERIODO, List.of("DATE '2026-03-01'", "DATE '2026-03-31'"), Banco.ORACLE), "n.d >= DATE '2026-03-01' AND n.d < DATE '2026-03-31' + 1");
        String[][] bancos = {{"select nvl(a, 0) from t", "ORACLE"}, {"select a from t where d < sysdate", "ORACLE"}, {"select a from t, u where t.a = u.a(+)", "ORACLE"}, {"select a from t where d >= TRUNC($P{I})", "ORACLE"}, {"select ifnull(a, 0) from t", "MYSQL"},
            {"select top 10 a from t", "SQLSERVER"}, {"select isnull(a, 0) from t", "SQLSERVER"}, {"select a::text from t", "PADRAO"}, {"select a from t where b = 'sysdate' -- nvl(", "null"}, {"select a from t where d < sysdate()", "null"}};
        for (String[] b : bancos) igual("banco: " + b[0], String.valueOf(Banco.peloSql(b[0])), b[1]);
        igual("banco pelo nome", Banco.chamado("SQL Server") + " " + Banco.chamado("MariaDB") + " " + Banco.chamado("PostgreSQL") + " " + Banco.chamado("oracle") + " " + Banco.chamado("xyz"), "SQLSERVER MYSQL PADRAO ORACLE null");

        igual("alternativa nova entra no OR", ou(() -> d.acrescentar(null, false, "n.X = 1 AND n.Y = 2")), PEDIDOS.replace("+ 1))", "+ 1)\n    OR (n.X = 1 AND n.Y = 2))"));
        igual("mais uma exigência na opção 3", ou(() -> d.acrescentar(g3, true, "n.SERIE = $P{SERIE}")), PEDIDOS.replace("+ 1))", "+ 1\n        AND n.SERIE = $P{SERIE}))"));
        igual("exigência ao lado de uma comparação", ou(() -> d.acrescentar(d.raiz.filhos.get(0), true, "n.SERIE = 1")), PEDIDOS.replace("(n.VENDEDOR = $P{VENDEDOR}", "((n.VENDEDOR = $P{VENDEDOR} AND n.SERIE = 1)"));
        igual("exigência para a consulta inteira", ou(() -> d.acrescentar(null, true, "n.FILIAL = 1")), PEDIDOS.replace("+ 1))", "+ 1))\n  AND n.FILIAL = 1"));
        igual("tirar a opção 2", ou(() -> d.remover(d.raiz.filhos.get(1))), PEDIDOS.replace("n.CIDADE = $P{CIDADE}\n    OR ", ""));
        igual("trocar uma comparação", ou(() -> d.trocar(g3.filhos.get(0), "n.COD >= 10")), PEDIDOS.replace("n.COD = $P{CODIGO}", "n.COD >= 10"));
        igual("tirar a única condição tira o WHERE", ou(() -> c("n.a = 1").remover(c("n.a = 1").raiz)), S.replace(" WHERE ", ""));
        igual("não aceita emendar outro comando", ou(() -> d.trocar(g3, "1 = 1; DELETE FROM x")).startsWith("NÃO DÁ"), true);
        igual("não aceita fechar parêntese de fora", ou(() -> d.acrescentar(g3, true, "1 = 1) OR (1 = 1")).startsWith("NÃO DÁ"), true);

        // o sentido: em toda a tabela verdade, cada mudança faz o que diz e nada mais
        String[] formas = {"A.v=1", "A.v=1 AND B.v=1", "A.v=1 OR B.v=1", "A.v=1 AND B.v=1 OR C.v=1", "A.v=1 AND (B.v=1 OR C.v=1)", "(A.v=1 OR B.v=1) AND (C.v=1 OR D.v=1)", "NOT (A.v=1 AND B.v=1) OR C.v=1", "((A.v=1)) AND (B.v=1 AND C.v=1)", "NOT A.v=1 AND B.v=1"};
        int provas = 0;
        List<String> ruins = new ArrayList<>();
        for (String f : formas) {
            CondicoesSql x = c(f);
            List<No> nos = new ArrayList<>();
            juntar(x.raiz, nos);
            for (No alvo : nos) for (boolean e : new boolean[]{true, false}) for (String novo : new String[]{"E.v=1", "E.v=1 AND F.v=1", "E.v=1 OR F.v=1"}) {
                No r = new CondicoesSql(new ConsultaSql(x.acrescentar(alvo, e, novo))).raiz, nn = c(novo).raiz;
                for (int b = 0; b < 64; b++) { provas++; if (vale(r, b) != comTroca(x.raiz, alvo, b, e, vale(nn, b))) { ruins.add(f + " + " + e + " " + novo + " em " + alvo.texto); break; } }
            }
            for (No alvo : nos) if (alvo.grupo()) {
                No r = new CondicoesSql(new ConsultaSql(x.inverter(alvo))).raiz;
                for (int b = 0; b < 64; b++) { provas++; if (vale(r, b) != invertida(x.raiz, alvo, b)) { ruins.add("inverter " + f + " em " + alvo.texto); break; } }
            }
            for (No alvo : nos) for (String novo : new String[]{"E.v=1 AND F.v=1", "E.v=1 OR F.v=1"}) {
                No r = new CondicoesSql(new ConsultaSql(x.trocar(alvo, novo))).raiz, nn = c(novo).raiz;
                for (int b = 0; b < 64; b++) { provas++; if (vale(r, b) != trocada(x.raiz, alvo, b, vale(nn, b))) { ruins.add("trocar " + f + " em " + alvo.texto); break; } }
            }
        }
        igual("o sentido se mantém em " + provas + " combinações", ruins, "[]");
        System.out.println(falhas == 0 ? "\n" + total + " testes passaram." : "\n" + falhas + " de " + total + " testes falharam.");
        System.exit(falhas == 0 ? 0 : 1);
    }

    static void juntar(No n, List<No> l) { l.add(n); for (No f : n.filhos) juntar(f, l); }

    static boolean trocada(No n, No alvo, int b, boolean valor) {
        if (n == alvo) return valor;
        return switch (n.tipo) {
            case TODAS -> n.filhos.stream().allMatch(f -> trocada(f, alvo, b, valor));
            case QUALQUER -> n.filhos.stream().anyMatch(f -> trocada(f, alvo, b, valor));
            case NAO -> !trocada(n.filhos.get(0), alvo, b, valor);
            default -> vale(n, b);
        };
    }

    /** Ao lado de uma comparação, a nova entra no grupo dela quando ele já é do mesmo tipo: dá no mesmo que juntar só com ela. */
    static boolean comTroca(No raiz, No alvo, int b, boolean e, boolean novo) { return trocada(raiz, alvo, b, e ? vale(alvo, b) && novo : vale(alvo, b) || novo); }

    static boolean invertida(No raiz, No alvo, int b) {
        boolean v = alvo.tipo == Tipo.TODAS ? alvo.filhos.stream().anyMatch(f -> vale(f, b)) : alvo.filhos.stream().allMatch(f -> vale(f, b));
        return trocada(raiz, alvo, b, v);
    }
}
