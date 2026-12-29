package jano.jasperlivre;

import org.w3c.dom.*;

import java.math.*;
import java.nio.file.*;
import java.text.*;
import java.util.*;

/**
 * A prévia rápida contra o Java de verdade: milhares de expressões sorteadas, com valores vazios no
 * meio. O que a prévia mostra tem de ser o que o relatório imprime (ela pode dizer que não sabe,
 * mas não pode mostrar outra coisa). Uso: BateriaPrevia quantidade pasta semente
 */
public class BateriaPrevia {
    static Random g;

    static String p(String... o) {
        return o[g.nextInt(o.length)];
    }

    static String S(int d) {
        if (d <= 0)
            return p("$F{T}", "$F{U}", "\"ab\"", "\"\"", "\" Zé é \"", "$P{PT}", "\"1.234,50\"");
        switch (g.nextInt(20)) {
            case 0:
                return S(d - 1) + " + " + S(d - 1);
            case 1:
                return S(d - 1) + " + " + "(" + I(d - 1) + ")";
            case 2:
                return "(" + S(d - 1) + ").trim()";
            case 3:
                return "(" + S(d - 1) + ").toUpperCase()";
            case 4:
                return "(" + S(d - 1) + ").replace(\"a\", " + S(0) + ")";
            case 5:
                return "(" + S(d - 1) + ").substring(" + p("0", "1", "0, 2") + ")";
            case 6:
                return "(" + B(d - 1) + " ? " + S(d - 1) + " : " + S(d - 1) + ")";
            case 7:
                return "String.valueOf(" + N(d - 1) + ")";
            case 8:
                return "new java.text.DecimalFormat("
                        + p("\"#,##0.00\"", "\"0\"", "\"000\"", "\"#.#\"")
                        + ").format("
                        + p(N(d - 1), I(d - 1))
                        + ")";
            case 9:
                return "new java.text.SimpleDateFormat("
                        + p("\"dd/MM/yyyy\"", "\"MMMM\"", "\"HH:mm\"")
                        + ").format("
                        + D(d - 1)
                        + ")";
            case 10:
                return "(" + S(d - 1) + ").concat(" + S(d - 1) + ")";
            case 11:
                return "String.format(" + p("\"%05d\"", "\"%d\"") + ", " + I(d - 1) + ")";
            case 12:
                return "String.format(\"%.2f\", " + N(d - 1) + ")";
            case 13:
                return "(\"\" + " + p(N(d - 1), L(d - 1), DB(d - 1), B(d - 1)) + ")";
            case 14:
                return "(" + N(d - 1) + ").toString()";
            case 15:
                return "(" + S(d - 1) + ").replaceAll(\"[^0-9]\", \"\")";
            case 16:
                return "(" + I(d - 1) + " + " + S(d - 1) + ")";
            case 17:
                return S(d - 1) + " + " + I(d - 1) + " + " + I(d - 1);
            case 18:
                return "\"\" + (" + S(d - 1) + ").charAt(0)";
            default:
                return "(" + N(d - 1) + ").toPlainString()";
        }
    }

    static String I(int d) {
        if (d <= 0) return p("$F{I}", "$F{J}", "0", "1", "7", "-3", "$V{REPORT_COUNT}");
        switch (g.nextInt(10)) {
            case 0:
                return "(" + I(d - 1) + " + " + I(d - 1) + ")";
            case 1:
                return "(" + I(d - 1) + " - " + I(d - 1) + ")";
            case 2:
                return I(d - 1) + " * " + I(d - 1);
            case 3:
                return I(d - 1) + " / " + p("2", "3", "-2", "$F{J}");
            case 4:
                return I(d - 1) + " % " + p("2", "5");
            case 5:
                return "(" + S(d - 1) + ").length()";
            case 6:
                return "(" + N(d - 1) + ").intValue()";
            case 7:
                return "(" + S(d - 1) + ").indexOf(" + S(0) + ")";
            case 8:
                return "Math.max(" + I(d - 1) + ", " + I(d - 1) + ")";
            default:
                return "-(" + I(d - 1) + ")";
        }
    }

    static String L(int d) {
        if (d <= 0) return p("$F{L}", "5L", "Long.valueOf(9)");
        switch (g.nextInt(4)) {
            case 0:
                return "(" + L(d - 1) + " + " + I(d - 1) + ")";
            case 1:
                return L(d - 1) + " * " + L(d - 1);
            case 2:
                return "Math.round(" + DB(d - 1) + ")";
            default:
                return "Math.max(" + L(d - 1) + ", 3L)";
        }
    }

    static String DB(int d) {
        if (d <= 0) return p("$F{D}", "2.5", "0.1", "3d");
        switch (g.nextInt(6)) {
            case 0:
                return "(" + DB(d - 1) + " + " + DB(d - 1) + ")";
            case 1:
                return DB(d - 1) + " * " + DB(d - 1);
            case 2:
                return "(" + N(d - 1) + ").doubleValue()";
            case 3:
                return DB(d - 1) + " / " + p("2", "3.0", "0");
            case 4:
                return "Math.max(" + DB(d - 1) + ", 1.5)";
            default:
                return "(" + DB(d - 1) + " - " + I(d - 1) + ")";
        }
    }

    static String N(int d) {
        if (d <= 0)
            return p(
                    "$F{N}",
                    "$F{M}",
                    "java.math.BigDecimal.ZERO",
                    "new java.math.BigDecimal(\"10.50\")",
                    "new BigDecimal(3)",
                    "BigDecimal.valueOf(2)");
        switch (g.nextInt(12)) {
            case 0:
            case 1:
                return "(" + N(d - 1) + ").add(" + N(d - 1) + ")";
            case 2:
                return "(" + N(d - 1) + ").subtract(" + N(d - 1) + ")";
            case 3:
                return "(" + N(d - 1) + ").multiply(" + N(d - 1) + ")";
            case 4:
                return "(" + N(d - 1) + ").divide(" + N(d - 1) + ", 2, RoundingMode.HALF_UP)";
            case 5:
                return "(" + N(d - 1) + ").setScale(2, java.math.RoundingMode.HALF_UP)";
            case 6:
                return "(" + B(d - 1) + " ? " + N(d - 1) + " : " + N(d - 1) + ")";
            case 7:
                return "(" + N(d - 1) + ").max(" + N(d - 1) + ")";
            case 8:
                return "(" + N(d - 1) + ").abs()";
            case 9:
                return "new BigDecimal(" + p(I(d - 1), DB(d - 1)) + ")";
            case 10:
                return "BigDecimal.valueOf(" + p(L(d - 1), DB(d - 1)) + ")";
            default:
                return "(" + N(d - 1) + " == null ? BigDecimal.ZERO : " + N(d - 1) + ")";
        }
    }

    static String D(int d) {
        return d <= 0 || g.nextBoolean()
                ? p("$F{A}", "$F{E}")
                : "(" + B(d - 1) + " ? " + D(d - 1) + " : " + D(d - 1) + ")";
    }

    static String B(int d) {
        if (d <= 0) return p("$F{B}", "true", "$F{T} == null", "$F{N} != null", "Boolean.TRUE");
        switch (g.nextInt(12)) {
            case 0:
                return "(" + B(d - 1) + " && " + B(d - 1) + ")";
            case 1:
                return "(" + B(d - 1) + " || " + B(d - 1) + ")";
            case 2:
                return "!(" + B(d - 1) + ")";
            case 3:
                return "(" + S(d - 1) + ").equals(" + S(d - 1) + ")";
            case 4:
                return "(" + S(d - 1) + ").isEmpty()";
            case 5:
                return "("
                        + N(d - 1)
                        + ").compareTo("
                        + N(d - 1)
                        + ") "
                        + p(">", "<", "==", "!=", ">=")
                        + " 0";
            case 6:
                return "("
                        + I(d - 1)
                        + " "
                        + p(">", "<", "<=", ">=")
                        + " "
                        + p(I(d - 1), L(d - 1), DB(d - 1))
                        + ")";
            case 7:
                return "(" + I(d - 1) + " == " + p("0", "1", "7") + ")";
            case 8:
                return "(" + D(d - 1) + ").after(" + D(d - 1) + ")";
            case 9:
                return "(" + S(d - 1) + ").equalsIgnoreCase(" + S(d - 1) + ")";
            case 10:
                return "(" + S(d - 1) + ").contains(" + S(0) + ")";
            default:
                return "(" + N(d - 1) + " == null)";
        }
    }

    public static void main(String[] a) throws Exception {
        Locale.setDefault(new Locale("pt", "BR"));
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        int por = Integer.parseInt(a[0]);
        Path dir = Files.createDirectories(Path.of(a[1]));
        String[][] cs = {
            {"T", "java.lang.String"},
            {"U", "java.lang.String"},
            {"I", "java.lang.Integer"},
            {"J", "java.lang.Integer"},
            {"L", "java.lang.Long"},
            {"D", "java.lang.Double"},
            {"N", "java.math.BigDecimal"},
            {"M", "java.math.BigDecimal"},
            {"A", "java.util.Date"},
            {"E", "java.sql.Timestamp"},
            {"B", "java.lang.Boolean"}
        };
        String[][] ls = {
            {
                "Ana",
                "abc",
                "5",
                "2",
                "12",
                "1.5",
                "1234.50",
                "0.005",
                "15/03/2026",
                "16/03/2026 10:20:30",
                "true"
            },
            {
                "",
                "á",
                "0",
                "-7",
                "0",
                "0",
                "0",
                "-10",
                "31/12/2025",
                "01/01/2026 00:00:00",
                "false"
            },
            {null, "x", null, "3", null, null, null, "3", null, "02/02/2024 23:59:59", null},
            {
                "12,5",
                "AB",
                "1000",
                "130",
                "99999999999",
                "1000000",
                "99999999.999",
                "2.50",
                "29/02/2024",
                null,
                "true"
            }
        };
        StringBuilder x =
                new StringBuilder(
                        "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\""
                            + " name=\"b\"><import value=\"java.math.*\"/><parameter name=\"PT\""
                            + " class=\"java.lang.String\"><defaultValueExpression><![CDATA[\"par\"]]></defaultValueExpression></parameter>");
        for (String[] c : cs) x.append("<field name=\"" + c[0] + "\" class=\"" + c[1] + "\"/>");
        x.append("<title><band height=\"20\"/></title></jasperReport>");
        Relatorio r = new Relatorio(x.toString());
        List<Map<String, String>> csv = new ArrayList<>();
        for (String[] l : ls) {
            Map<String, String> m = new HashMap<>();
            for (int i = 0; i < cs.length; i++) m.put(cs[i][0], l[i]);
            csv.add(m);
        }
        g = new Random(Long.parseLong(a[2]));
        List<String> ex = new ArrayList<>();
        Set<String> vis = new HashSet<>();
        while (ex.size() < por) {
            int d = 1 + g.nextInt(3);
            String e =
                    switch (g.nextInt(7)) {
                        case 0, 1 -> S(d);
                        case 2 -> I(d);
                        case 3 -> N(d);
                        case 4 -> DB(d);
                        case 5 -> L(d);
                        default -> B(d);
                    };
            if (e.length() < 400 && vis.add(e)) ex.add(e);
        }
        javax.tools.JavaCompiler jc = javax.tools.ToolProvider.getSystemJavaCompiler();
        Set<Integer> ruins = new HashSet<>();
        String nome = "G" + a[2];
        URLClassLoaderH:
        for (int volta = 0; volta < 6; volta++) {
            StringBuilder s =
                    new StringBuilder(
                            "import java.math.*; import java.util.*;\npublic class "
                                    + nome
                                    + " {\n");
            for (int i = 0; i < ex.size(); i++) {
                if (ruins.contains(i)) {
                    s.append("//\n");
                    continue;
                }
                String j = ex.get(i);
                for (String[] c : cs) j = j.replace("$F{" + c[0] + "}", "f" + c[0]);
                j = j.replace("$P{PT}", "pPT").replace("$V{REPORT_COUNT}", "vRC");
                StringBuilder ps = new StringBuilder();
                for (String[] c : cs) ps.append(c[1] + " f" + c[0] + ", ");
                s.append(
                        "public static Object e"
                                + i
                                + "("
                                + ps
                                + "String pPT, Integer vRC) throws Throwable { return "
                                + j
                                + "; }\n");
            }
            Path src = dir.resolve(nome + ".java");
            Files.writeString(src, s + "}\n");
            var ds = new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
            var fm = jc.getStandardFileManager(ds, null, java.nio.charset.StandardCharsets.UTF_8);
            boolean ok =
                    jc.getTask(
                                    null,
                                    fm,
                                    ds,
                                    List.of(
                                            "-d",
                                            dir.toString(),
                                            "-encoding",
                                            "UTF-8",
                                            "-Xmaxerrs",
                                            "0"),
                                    null,
                                    fm.getJavaFileObjects(src))
                            .call();
            if (ok) break;
            for (var d : ds.getDiagnostics())
                if (d.getKind() == javax.tools.Diagnostic.Kind.ERROR)
                    ruins.add((int) d.getLineNumber() - 3);
        }
        Class<?> cl =
                new java.net.URLClassLoader(new java.net.URL[] {dir.toUri().toURL()})
                        .loadClass(nome);
        java.lang.reflect.Method[] ms = new java.lang.reflect.Method[ex.size()];
        for (var m : cl.getMethods())
            if (m.getName().matches("e\\d+")) ms[Integer.parseInt(m.getName().substring(1))] = m;
        int iguais = 0, naosabe = 0, dif = 0, falhaJ = 0;
        Map<String, Integer> porque = new TreeMap<>();
        Avaliador av = new Avaliador(r, csv, null, null);
        for (int i = 0; i < ex.size(); i++)
            if (ms[i] != null)
                for (int l = 0; l < ls.length; l++) {
                    Object[] ar = new Object[cs.length + 2];
                    for (int k = 0; k < cs.length; k++)
                        ar[k] = Previa.converter(ls[l][k], Class.forName(cs[k][1]));
                    ar[cs.length] = "par";
                    ar[cs.length + 1] = l + 1;
                    Object real;
                    boolean ex2 = false;
                    try {
                        real = ms[i].invoke(null, ar);
                    } catch (java.lang.reflect.InvocationTargetException t) {
                        real = null;
                        ex2 = !(t.getCause() instanceof NullPointerException);
                    }
                    Object meu;
                    try {
                        meu = av.avaliar(ex.get(i), r.raiz(), l + 1);
                    } catch (Avaliador.NaoSabe n) {
                        naosabe++;
                        if (!ex2)
                            porque.merge(
                                    n.getMessage()
                                            .replaceAll("a partir de:.*", "")
                                            .replaceAll("\\d+", "#"),
                                    1,
                                    Integer::sum);
                        continue;
                    }
                    if (ex2) {
                        falhaJ++;
                        if (falhaJ < 4)
                            System.out.println(
                                    "JAVA FALHA, previa mostra " + meu + ": " + ex.get(i));
                        continue;
                    }
                    boolean ig =
                            real instanceof BigDecimal x1 && meu instanceof BigDecimal x2
                                    ? x1.equals(x2)
                                    : Objects.equals(real, meu);
                    if (ig) iguais++;
                    else if (dif++ < 14)
                        System.out.println(
                                "DIF linha "
                                        + (l + 1)
                                        + " real="
                                        + real
                                        + (real == null
                                                ? ""
                                                : ":" + real.getClass().getSimpleName())
                                        + " previa="
                                        + meu
                                        + (meu == null ? "" : ":" + meu.getClass().getSimpleName())
                                        + "  "
                                        + ex.get(i));
                }
        System.out.println(
                "compiladas "
                        + (ex.size() - ruins.size())
                        + " iguais "
                        + iguais
                        + " naosabe "
                        + naosabe
                        + " diferentes "
                        + dif
                        + " javafalha "
                        + falhaJ);
        System.out.println(porque);
        System.exit(dif == 0 && iguais > por ? 0 : 1);
    }
}
