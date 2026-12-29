package jano.jasperlivre;

import java.nio.file.*;
import java.util.*;

/**
 * Todas as edições possíveis em cada consulta de testes/dados/consultas.sql: nenhuma pode estourar,
 * e o resultado tem de continuar sendo uma consulta que o editor entende. Uso: BateriaConsulta
 * arquivo.sql
 */
public class BateriaConsulta {
    static List<Object> saida = new ArrayList<>();
    static int exc = 0;
    static int ruins = 0;

    static void sai(String op, String antes, String depois) {
        if (!new ConsultaSql(depois).editavel()) {
            ruins++;
            System.out.println(
                    "NAO RELE " + op + ": " + depois + " -- " + new ConsultaSql(depois).motivo);
        }
        saida.add(new LinkedHashMap<>(Map.of("op", op, "antes", antes, "depois", depois)));
    }

    interface T {
        String r() throws Exception;
    }

    static void faz(String op, String s, T t) {
        try {
            String d = t.r();
            if (d != null) sai(op, s, d);
        } catch (ConsultaSql.NaoDa n) {
            naoda.merge(
                    op.replaceAll(" .*", "")
                            + ": "
                            + n.getMessage().replaceAll("\"[^\"]*\"|\\*\\*.*?\\*\\*", "X"),
                    1,
                    Integer::sum);
        } catch (Throwable e) {
            exc++;
            System.out.println(
                    "EXCECAO "
                            + op
                            + " "
                            + e
                            + " "
                            + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "")
                            + "\n   "
                            + s.replace("\n", " "));
        }
    }

    static Map<String, Integer> naoda = new TreeMap<>();

    public static void main(String[] a) throws Exception {
        String[] sqls = Files.readString(Path.of(a[0])).split("(?m)^;;;.*\\R");
        for (String s0 : sqls) {
            String s = s0.strip();
            if (s.isEmpty()) continue;
            ConsultaSql q;
            try {
                q = new ConsultaSql(s);
            } catch (Throwable e) {
                exc++;
                System.out.println("EXCECAO abrir " + e + " " + s);
                continue;
            }
            System.out.println(
                    (q.editavel() ? "edita " : "NAO   ")
                            + (q.editavel()
                                    ? "cols="
                                            + q.colunas.stream().map(c -> c.nome()).toList()
                                            + " tabs="
                                            + q.tabelas.stream()
                                                    .map(t -> t.nome() + "/" + t.apelido())
                                                    .toList()
                                    : q.motivo)
                            + "   <- "
                            + s.replace("\n", " ")
                                    .substring(0, Math.min(90, s.replace("\n", " ").length())));
            if (!q.editavel()) continue;
            faz(
                    "tabela+",
                    s,
                    () ->
                            q.adicionarTabela(
                                    "NOVA",
                                    "NV",
                                    "LEFT JOIN",
                                    "NV.ID = "
                                            + (q.tabelas.isEmpty()
                                                    ? "1"
                                                    : q.tabelas.get(0).apelido() + ".ID")));
            faz("coluna+", s, () -> q.adicionarColuna("COALESCE(1, 2)", "NOVACOL"));
            faz("condicao+", s, () -> q.adicionarCondicao("1 = $P{NOVO} OR 2 = 2"));
            for (var c : q.colunas) faz("coluna- " + c.nome(), s, () -> q.removerColuna(c));
            for (var t : q.tabelas)
                if (q.impedimento(t) == null)
                    faz("tabela- " + t.nome() + " " + t.apelido(), s, () -> q.removerTabela(t));
            CondicoesSql cs;
            try {
                cs = new CondicoesSql(q);
                String pt = cs.emPortugues();
                System.out.println("      " + pt.replace("\n", " | "));
            } catch (Throwable e) {
                exc++;
                System.out.println("EXCECAO cond " + e + " " + s);
                e.printStackTrace(System.out);
                continue;
            }
            for (var n : cs.folhas()) {
                faz("cond- " + n.texto.replace("\n", " "), s, () -> cs.remover(n));
                faz("condInv " + n.texto.replace("\n", " "), s, () -> cs.inverter(n));
                faz("condTroca", s, () -> cs.trocar(n, "X.NOVA >= $P{NOVO}"));
                faz("condE", s, () -> cs.acrescentar(n, true, "X.NOVA >= $P{NOVO}"));
                faz("condOU", s, () -> cs.acrescentar(n, false, "X.NOVA >= $P{NOVO}"));
            }
        }
        System.out.println("edicoes " + saida.size() + " excecoes " + exc);
        naoda.forEach((k, v) -> System.out.println(v + " " + k));
        System.exit(exc + ruins == 0 && saida.size() > 100 ? 0 : 1);
    }
}
