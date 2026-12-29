import java.nio.file.*;
import java.util.*;
import jano.jasperlivre.*;
import org.w3c.dom.Element;

/**
 * Fórmulas em português: a tradução, o valor que o JasperReports de verdade calcula (nas versões baixadas), os erros
 * explicados, os totais, o filtro e a ordem das variáveis. Uso: TestesFormulas [pasta com as versões do JasperReports]
 */
public class TestesFormulas {

    private static int falhas, total;

    static void conferir(String nome, boolean ok) {
        total++;
        if (!ok) falhas++;
        System.out.println((ok ? "  ✓ " : "  ✘ ") + nome);
    }

    /** {fórmula, valor na linha 1 (cheia), valor na linha 2 (tudo vazio)}. "" = vazio. */
    static final String[][] CASOS = {
        {"se {VALOR} > 1000 então \"Alto\" senão \"Normal\"", "Alto", "Normal"},
        {"Se {VALOR} >= 1234,56 Entao 1 Senao 0", "1", "0"},
        {"{VALOR} * 2", "2469,12", "0"},
        {"{VALOR} + {QTD}", "1237,56", "0"},
        {"{VALOR} / {QTD}", "411,52", ""},
        {"arredondar({VALOR} / 7; 2)", "176,37", "0,00"},
        {"arredondar({VALOR}, 1)", "1234,6", ""},
        {"-{QTD} + 10", "7", "10"},
        {"2 + 3 * 4 - (1 + 1)", "12", "12"},
        {"porcentagem({QTD}; {VALOR}) < 1", "true", "false"},
        {"\"Pedido \" & {NUMERO} & \": \" & {VALOR}", "Pedido 1001: 1.234,56", "Pedido : "},
        {"{CLIENTE} + \" (\" + {UF} + \")\"", "ACME Ltda (SP)", " ()"},
        {"maiusculas({CLIENTE})", "ACME LTDA", ""},
        {"esquerda({CLIENTE}; 4) + direita({CLIENTE}; 2)", "ACMEda", ""},
        {"parte({CLIENTE}; 6; 100)", "Ltda", ""},
        {"parte({CLIENTE}; 50; 3)", "", ""},
        {"tamanho({CLIENTE})", "9", "0"},
        {"substituir({CLIENTE}; \"Ltda\"; \"S.A.\")", "ACME S.A.", ""},
        {"cnpj({CNPJ})", "11.222.333/0001-81", ""},
        {"telefone(\"4733221100\")", "(47) 3322-1100", "(47) 3322-1100"},
        {"telefone(\"(47) 99988-7766\")", "(47) 99988-7766", "(47) 99988-7766"},
        {"telefone(\"1234\")", "1234", "1234"},
        {"chave_nfe(\"35261211222333000181550010000012341000012345\")", "3526 1211 2223 3300 0181 5500 1000 0012 3410 0001 2345", "3526 1211 2223 3300 0181 5500 1000 0012 3410 0001 2345"},
        {"numero({TEXTO_NUM}) * 2", "25,0", "0"},
        {"numero({CLIENTE})", "", ""},
        {"numero(\"1.234.567,89\") + numero(\" -12 \") + numero(\"0.5\")", "1234556,39", "1234556,39"},
        {"numero(\"12.34,5\")", "", ""},
        {"texto(somar_dias(#20/01/2018#; 30); \"dd/MM/yyyy\")", "19/02/2018", "19/02/2018"},   // cruza o fim do horário de verão
        {"texto({VALOR}; \"R$ #,##0.00\")", "R$ 1.234,56", ""},
        {"texto({DATA}; \"MM/yyyy\")", "11/2026", ""},
        {"ano({DATA}) * 100 + mes({DATA})", "202611", "0"},
        {"dia({DATA})", "19", ""},
        {"dias_entre(#01/11/2026#; {DATA})", "18", ""},
        {"dias_entre({DATA}; hoje()) > 100000", "false", "false"},
        {"texto(somar_dias({DATA}; 30); \"dd/MM/yyyy\")", "19/12/2026", ""},
        {"{DATA} = #19/11/2026#", "true", "false"},
        {"{DATA} <= #19/11/2026#", "true", "false"},
        {"{DATA} > #19/11/2026#", "false", "false"},
        {"#19/11/2026# >= {DATA}", "true", "false"},
        {"{DATA} entre #01/11/2026# e #19/11/2026#", "true", "false"},
        {"{DATA} < hoje() ou {DATA} >= hoje()", "true", "false"},
        {"{VALOR} entre 1000 e 2000 e {UF} = \"SP\"", "true", "false"},
        {"{UF} em (\"SP\"; \"RJ\")", "true", "false"},
        {"{UF} não em (\"SP\", \"RJ\")", "false", "true"},
        {"{CLIENTE} contém \"Ltda\" e não {CLIENTE} começa com \"Beta\"", "true", "false"},
        {"{CLIENTE} termina com \"Ltda\"", "true", "false"},
        {"{UF} <> \"SP\"", "false", "true"},
        {"{UF} está vazio", "false", "true"},
        {"{VALOR} não está vazio", "true", "false"},
        {"{NUMERO} = 1001", "true", "false"},
        {"{PESO} > 2,5", "true", "false"},
        {"{ATIVO} e {QTD} > 2", "true", "false"},
        {"se {ATIVO} então \"Ativo\"", "Ativo", ""},
        {"\"Ativo: \" & {ATIVO}", "Ativo: Sim", "Ativo: Não"},
        {"se {QTD} = 1 então \"um\" senão se {QTD} = 3 então \"três\" senão \"outro\"", "três", "outro"},
        {"{?MINIMO} está vazio ou {VALOR} >= {?MINIMO}", "true", "false"},
        {"{@DOBRO} + 1", "2470,12", "1"},
        {"\"aspas \\ e $F{X} e R$1\"", "aspas \\ e $F{X} e R$1", "aspas \\ e $F{X} e R$1"},
        {"hoje() <= agora()", "true", "true"},
    };

    static final String[][] ERROS = {
        {"{VALOR} > \"10\"", "comparar número com texto"}, {"{VALOR", "Falta fechar a chave"}, {"{valor} > 1", "Você quis dizer {VALOR}"}, {"{VALR} > 1", "Você quis dizer {VALOR}"}, {"{XPTO} > 1", "Não achei o campo {XPTO}."},
        {"{MINIMO} > 1", "escreva {?MINIMO}"}, {"{@CLIENTE} = \"x\"", "escreva {CLIENTE}"}, {"{CLIENTE} * 2", "Use numero("}, {"se {VALOR} > 1 \"a\"", "então"},
        {"se {VALOR} > 1 então 1 senão \"a\"", "mesmo tipo"}, {"{VALOR} {QTD}", "Falta um operador"}, {"{DATA} > \"01/01/2026\"", "#31/12/2026#"},
        {"{DATA} > #31/02/2026#", "não existe"}, {"soma({VALOR})", "Total"}, {"xis({VALOR})", "Não conheço a função"}, {"VALOR > 1", "escreva {VALOR}"},
        {"esquerda({CLIENTE})", "precisa de 2 valores"}, {"{CLIENTE} e {ATIVO}", "sim ou não"}, {"(1 + 2", "Falta \")\""}, {"1 +", "termina no meio"},
        {"", "vazia"}, {"1.234,56 + 1", "sem separador"}, {"\"abc", "aspas"}, {"{FOTO} está vazio", "modo Java"},
    };

    static Relatorio base() throws Exception {
        Relatorio r = new Relatorio(Files.readString(Path.of("testes/relatorios/formulas.jrxml")));
        return r;
    }

    static String traduzir(Relatorio r, String t, boolean filtro) throws FormulaSimples.Erro { return FormulaSimples.traduzir(t, r.raiz(), filtro).java(); }

    /** O que uma fórmula em Java faz, em português. null: não sabe ler, e não pode adivinhar. */
    static final String[][] LEITURAS = {
        {"$F{A} != null ? $F{A} : \"\"", "{A} (nada se vier vazio)"},
        {"$F{A} == null ? BigDecimal.ZERO : $F{A}", "{A} (0 se vier vazio)"},
        {"$F{A} != null && $F{A}.signum() > 0 ? $F{A} : null", "se {A} > 0: {A}\nsenão: nada"},
        {"$F{A} != null && $F{A}.signum() != 0", "{A} está preenchido e {A} é diferente de 0"},
        {"0 < $F{A}.compareTo($F{B})", "{A} > {B}"},
        {"$F{A}.substring(0,2) + \".\" + $F{A}.substring(2,5) + \"/\" + $F{A}.substring(5,9)", "{A} no formato 00.000/0000"},
        // pedaços fora de ordem não são um formato
        {"$F{A}.substring(2,4) + $F{A}.substring(0,2)", "{A} (do 3º ao 4º caractere) + {A} (os 2 primeiros caracteres)"},
        {"String.format(\"%08d\", $F{A}.longValue()).replaceFirst(\"(\\\\d{5})(\\\\d{3})\", \"$1-$2\")", "{A} com 8 dígitos (zeros à esquerda) no formato 00000-000"},
        {"!\"S\".equals($F{A})", "{A} é diferente de \"S\""},
        {"!($V{X} == true)", "não {@X}"},
        {"Boolean.TRUE.equals($F{A})", "{A}"},
        {"!($F{A} && $F{B})", "não ({A} e {B})"},
        {"($F{A} == null || $F{B} == null) && $P{C} != null", "({A} está vazio ou {B} está vazio) e {?C} está preenchido"},
        {"$F{A} != null || $F{B} != null || $F{C} != null", "pelo menos um destes está preenchido ({A}, {B}, {C})"},
        {"$F{A} != null || $F{B} != null", "{A} está preenchido ou {B} está preenchido"},
        {"java.util.Arrays.asList(\"1\",\"2\").contains($F{A})", "{A} está em (\"1\"; \"2\")"},
        {"new java.text.SimpleDateFormat(\"dd/MM/yyyy\").format($F{A})", "{A} no formato \"dd/MM/yyyy\""},
        {"$F{A}.multiply($F{B}.add($F{C}))", "{A} * ({B} + {C})"},
        {"$F{A} - ($F{B} - $F{C})", "{A} - ({B} - {C})"},
        {"\"1\".equals($F{A}) ? \"Um\" : \"2\".equals($F{A}) ? \"Dois\" : \"\"", "se {A} = \"1\": \"Um\"\nsenão, se {A} = \"2\": \"Dois\"\nsenão: nada"},
        {"\"S\".equals($F{A}) ? \"x\" : \"x\"", "\"x\""},
        {"(String) $F{A} /* nota */", "{A}"},
        {"$F{A} == null ? \"\" : String.format($F{A}.intValue() > 99999 ? \"%06d\" : \"%05d\", $F{A}.longValue()).replaceFirst(\"^(\\\\d{2,3})(\\\\d{3})$\", \"$1/$2\")", "{A} com 6 ou 5 dígitos (zeros à esquerda) no formato 00/000 ou 000/000 (nada se vier vazio)"},
        {"$F{A}.replace(\"\\r\",\"\").split(\"\\n\",-1).length > 3", "linhas({A}) > 3"},
        {"$F{A}.split(\";\").length > 3", null},
        {"new java.text.DecimalFormat(\"0.\" + \"0\".repeat($F{B})).format($F{A}).replaceFirst(\"[.,]$\", \"\")", "{A} como número, com o formato calculado por {B}, sem ponto ou vírgula no fim"},
        {"$F{A}.metodoDoSistema(1)", null},
        {"br.com.erp.Util.calcular($F{A})", null},
        {"java.util.stream.IntStream.range(0, 3).mapToObj(i -> $F{A})", null},
        {"$F{A} +", null},
        {"$F{A} \"x\"", null},
        {"", null},
    };

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        System.setProperty("jasperlivre.registro", "build/testes/erros.log");
        Files.createDirectories(Path.of("build/testes"));
        Relatorio r = base();

        // ------------------------------------------------ leitura do Java em português (0.23)
        for (String[] c : LEITURAS) {
            String lida = LeituraJava.ler(c[0], r.raiz());
            conferir("leitura: " + c[0].replaceAll("\\s+", " "), java.util.Objects.equals(lida, c[1]));
            if (!java.util.Objects.equals(lida, c[1])) System.out.println("      deu:      " + lida + "\n      esperado: " + c[1]);
        }

        // ------------------------------------------------ tradução e guarda
        List<String> ruins = new ArrayList<>();
        for (String[] c : CASOS) {
            FormulaSimples.Traducao t;
            try { t = FormulaSimples.traduzir(c[0], r.raiz(), false); } catch (FormulaSimples.Erro e) { ruins.add(c[0] + " → " + e.getMessage()); continue; }
            Conferencia.Resultado cr = Conferencia.conferirExpressao(r, FormulaSimples.guardar(c[0], t), t.classe(), List.of());
            if (cr.erros() > 0) ruins.add(c[0] + " → " + cr.problemas);
            if (!c[0].contains("$") && !c[0].equals(FormulaSimples.emPortugues(FormulaSimples.guardar(c[0], t), r.raiz(), false))) ruins.add("não volta: " + c[0]);
        }
        ruins.forEach(x -> System.out.println("      " + x));
        conferir(CASOS.length + " fórmulas em português traduzidas, sem erro de tipo e voltando iguais", ruins.isEmpty());
        ruins.clear();
        for (String[] c : ERROS) {
            try { ruins.add(c[0] + " passou: " + traduzir(r, c[0], false)); }
            catch (FormulaSimples.Erro e) { if (!e.getMessage().contains(c[1])) ruins.add(c[0] + " → " + e.getMessage()); }
        }
        ruins.forEach(x -> System.out.println("      " + x));
        conferir(ERROS.length + " fórmulas erradas explicadas em português", ruins.isEmpty());

        String guardada = FormulaSimples.guardar("{VALOR} * 2", FormulaSimples.traduzir("{VALOR} * 2", r.raiz(), false));
        // gravada por uma versão anterior à 1.0.0, quando o Java destas funções era outro
        String antigaTexto = "somar_dias({DATA}; 30)";
        String antigaJava = "($F{DATA} != null ? new java.util.Date($F{DATA}.getTime() + new BigDecimal(\"30\").longValue() * 86400000L) : null)";
        conferir("fórmula de versão anterior continua em português", antigaTexto.equals(FormulaSimples.emPortugues("/*= " + antigaTexto + " */\n" + antigaJava, r.raiz(), false)));
        conferir("Java alterado por fora não volta como português", FormulaSimples.emPortugues(guardada + ".negate()", r.raiz(), false) == null);
        try { traduzir(r, "{@TOTAL} > 10", true); conferir("total no filtro é recusado", false); }
        catch (FormulaSimples.Erro e) { conferir("total no filtro é recusado", e.getMessage().contains("depois que as linhas")); }
        try { traduzir(r, "{VALOR}", true); conferir("filtro que não é condição é recusado", false); }
        catch (FormulaSimples.Erro e) { conferir("filtro que não é condição é recusado", e.getMessage().contains("condição")); }

        // ------------------------------------------------ gravar, renomear, ordenar
        Formulas.salvarValor(r, r.raiz(), null, "EM_DOBRO", "java.math.BigDecimal", guardada);
        r.renomear(r.campos().stream().filter(f -> f.getAttribute("name").equals("VALOR")).findFirst().get(), "VALOR_TOTAL");
        Element dobro = r.variaveis().stream().filter(v -> v.getAttribute("name").equals("EM_DOBRO")).findFirst().get();
        conferir("renomear o campo acompanha o texto em português", "{VALOR_TOTAL} * 2".equals(FormulaSimples.emPortugues(Relatorio.expressao(dobro, "variableExpression"), r.raiz(), false)));
        r = base();
        String antes = r.xml();
        Formulas.salvarValor(r, r.raiz(), null, "DEPOIS", "java.math.BigDecimal", "$F{VALOR}");
        Element d = r.variaveis().stream().filter(v -> v.getAttribute("name").equals("DOBRO")).findFirst().get();
        Formulas.gravar(r, Relatorio.filho(d, "variableExpression"), "$V{DEPOIS}.add($V{DEPOIS})");
        List<String> nomes = r.variaveis().stream().map(v -> v.getAttribute("name")).toList();
        conferir("a fórmula usada é calculada antes de quem usa", nomes.indexOf("DEPOIS") < nomes.indexOf("DOBRO"));
        r.desfazer(); r.desfazer();
        conferir("cada gravação se desfaz com um Ctrl+Z", r.xml().equals(antes));
        conferir("fórmula circular é apontada", "DOBRO → X → DOBRO".equals(Formulas.circular(circ(r), "DOBRO", "$V{X}")));
        r = base();
        conferir("separa filtro, fórmula, total, grupo e condição", Formulas.todas(r).stream().map(f -> f.tipo().name() + " " + f.nome().split(" ")[0]).toList().toString()
            .equals("[FILTRO Filtro, VALOR DOBRO, TOTAL TOTAL, GRUPO PorUF, QUANDO Campo]"));

        // ------------------------------------------------ armadilhas na conferência
        r = new Relatorio(Files.readString(Path.of("testes/relatorios/formulas.jrxml")).replace("resetType=\"None\"", "").replace("<![CDATA[$F{NUMERO} == null || $F{NUMERO} > 0]]>", "<![CDATA[$V{TOTAL} != null]]>"));
        String avisos = Conferencia.conferir(r, List.of()).problemas.toString();
        conferir("conferência avisa: fórmula vazia no título e total no filtro", avisos.contains("sai vazia no começo") && avisos.contains("um total ou contador"));

        r = base();
        Avaliador av = new Avaliador(r, Previa.lerCsv(Path.of("testes/dados/formulas.csv"), Set.of()), Map.of(), null);
        int semFiltro = av.linhas();
        Formulas.definirFiltro(r, r.raiz(), traduzir(r, "{VALOR} > 100", true));
        av = new Avaliador(r, Previa.lerCsv(Path.of("testes/dados/formulas.csv"), Set.of()), Map.of(), null);
        conferir("a prévia rápida (F5) aplica o filtro, também no total", semFiltro == 4 && av.linhas() == 2 && "1434.56".equals(String.valueOf(av.avaliar("$V{TOTAL}", r.raiz(), 2))));

        // ------------------------------------------------ o JasperReports de verdade
        if (args.length > 0) for (Compilador.Versao v : versoes(Path.of(args[0]))) comJasper(v);
        System.out.println(falhas == 0 ? "\n" + total + " testes passaram." : "\n" + falhas + " de " + total + " testes falharam.");
        System.exit(falhas == 0 ? 0 : 1);
    }

    static Element circ(Relatorio r) {
        Formulas.salvarValor(r, r.raiz(), null, "X", "java.math.BigDecimal", "$V{DOBRO}");
        return r.raiz();
    }

    static List<Compilador.Versao> versoes(Path pasta) throws Exception {
        List<Compilador.Versao> l = new ArrayList<>();
        for (Compilador.Versao v : Compilador.versoes()) if (v.pasta.toAbsolutePath().startsWith(pasta.toAbsolutePath())) l.add(v);
        if (l.isEmpty()) throw new IllegalStateException("nenhuma versão do JasperReports em " + pasta);
        return l;
    }

    static TesteFormula.Resultado testar(Compilador.Versao v, Relatorio r, Formulas.Tipo tipo, String nome, String texto, String classe, String calculo, String grupo) {
        return TesteFormula.testar(v, r, r.raiz(), new TesteFormula.Pedido(tipo, nome, texto, classe, calculo, grupo), Path.of("testes/dados/formulas.csv").toAbsolutePath().toString(), Map.of("MINIMO", "100"), null);
    }

    static void comJasper(Compilador.Versao v) throws Exception {
        Relatorio r = base();
        // todas as fórmulas numa só rodada: cada uma vira uma variável, e a última junta os valores
        StringBuilder junta = new StringBuilder("\"\"");
        for (int i = 0; i < CASOS.length; i++) {
            FormulaSimples.Traducao t = FormulaSimples.traduzir(CASOS[i][0], r.raiz(), false);
            Formulas.salvarValor(r, r.raiz(), null, "T" + i, t.classe(), FormulaSimples.guardar(CASOS[i][0], t));
            junta.append(" + \"|\" + ").append(t.tipo() == FormulaSimples.Tipo.NUMERO ? "($V{T" + i + "} == null ? \"\" : $V{T" + i + "}.scale() > 2 ? $V{T" + i + "}.stripTrailingZeros().toPlainString() : $V{T" + i + "}.toPlainString())" : "($V{T" + i + "} == null ? \"\" : String.valueOf($V{T" + i + "}))");
        }
        TesteFormula.Resultado x = testar(v, r, Formulas.Tipo.VALOR, null, junta.toString(), "java.lang.String", null, null);
        int ruins = 0;
        Avaliador av = new Avaliador(r, Previa.lerCsv(Path.of("testes/dados/formulas.csv"), Set.of()), Map.of("MINIMO", "100"), null);
        int semResposta = 0;
        if (x.ok()) for (int linha = 0; linha < 2; linha++) {
            String[] c = x.linhas.get(linha).valores().get(x.linhas.get(linha).valores().size() - 1).split("\\|", -1);
            for (int i = 0; i < CASOS.length; i++) {
                boolean num = FormulaSimples.traduzir(CASOS[i][0], r.raiz(), false).tipo() == FormulaSimples.Tipo.NUMERO;
                String saiu = num ? c[i + 1].replace('.', ',') : c[i + 1];
                if (!saiu.equals(CASOS[i][linha + 1])) { ruins++; System.out.println("      " + CASOS[i][0] + " na linha " + (linha + 1) + " → " + saiu + " (esperado: " + CASOS[i][linha + 1] + ")"); }
                // a prévia rápida (F5) calcula igual, ou diz que não sabe
                try {
                    Object o = av.avaliar("$V{T" + i + "}", r.raiz(), linha + 1);
                    String s = o == null ? "" : o instanceof java.math.BigDecimal b ? (b.scale() > 2 ? b.stripTrailingZeros() : b).toPlainString().replace('.', ',') : String.valueOf(o);
                    if (!s.equals(saiu)) { ruins++; System.out.println("      prévia rápida: " + CASOS[i][0] + " na linha " + (linha + 1) + " → " + s + " (JasperReports: " + saiu + ")"); }
                } catch (Exception e) { semResposta++; System.out.println("      prévia rápida não sabe: " + CASOS[i][0] + " (" + e.getMessage() + ")"); }
            }
        } else System.out.println("      " + x.erro);
        conferir(v.nome + ": " + CASOS.length + " fórmulas com o valor esperado, na linha cheia e na vazia", x.ok() && ruins == 0);
        conferir(v.nome + ": a prévia rápida (F5) calcula todas igual ao JasperReports", semResposta == 0);

        r = base();
        x = testar(v, r, Formulas.Tipo.FILTRO, null, traduzir(r, "{VALOR} > 100", true), "java.lang.Boolean", null, null);
        conferir(v.nome + ": testar o filtro mostra todas as linhas e quais entram", x.ok() && x.linhas.size() == 4 && x.passaram() == 2);
        x = testar(v, r, Formulas.Tipo.TOTAL, "TOTAL", "$F{VALOR}", "java.math.BigDecimal", "Sum", null);
        conferir(v.nome + ": testar um total mostra o acumulado", x.ok() && x.linhas.get(x.linhas.size() - 1).valores().get(1).equals("1484,56"));
        x = testar(v, r, Formulas.Tipo.TOTAL, null, "$F{VALOR}", "java.math.BigDecimal", "Sum", "PorUF");
        conferir(v.nome + ": total por grupo recomeça no grupo", x.ok() && x.linhas.get(x.linhas.size() - 1).valores().get(2).equals("200,00"));
        x = testar(v, r, Formulas.Tipo.VALOR, null, "new BigDecimal(1).divide(new BigDecimal($F{QTD} == null ? 0 : 1))", "java.math.BigDecimal", null, null);
        conferir(v.nome + ": erro de execução diz a linha e o motivo", !x.ok() && x.erro.contains("linha 2") && x.erro.contains("divisão por zero"));
        if (!x.ok() && !x.erro.contains("linha 2")) System.out.println("      " + x.erro);
    }
}
