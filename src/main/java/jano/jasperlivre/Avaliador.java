package jano.jasperlivre;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.*;
import org.w3c.dom.Element;
import static jano.jasperlivre.Relatorio.*;

/**
 * Calcula, sem o JasperReports, as expressões comuns de um relatório (contas, comparações, condições, textos,
 * formatos de número e data), com dados de exemplo ou de um CSV. É o que dá valor aos campos e ao "Imprimir quando"
 * na prévia da página (F5).
 *
 * Só conhece uma lista fechada de operações: nada do relatório é executado como código. O que não conhece
 * vira {@link NaoSabe}, e quem chama decide (a prévia mostra o elemento e o nome do campo).
 */
public final class Avaliador {

    /** A expressão usa algo que o avaliador não conhece, ou um valor que só existe com o banco. */
    static final class NaoSabe extends Exception {
        NaoSabe(String m) { super(m, null, false, false); }
    }

    /** Conta ou método com valor nulo: o JasperReports trata a expressão inteira como nula. */
    private static final class Nulo extends Exception {
        Nulo() { super("nulo", null, false, false); }
    }

    private interface No {
        Object valor(Contexto c) throws NaoSabe, Nulo;
        /** Declarado como texto: nulo + "a" é "nulla", como no Java (e não a expressão inteira nula). */
        default boolean texto(Contexto c) { return false; }
        /** Valor primitivo (1, a + b): comparar um nulo com ele para a expressão, em vez de dar falso. */
        default boolean primitivo() { return false; }
    }

    private static No marcado(No n, java.util.function.Predicate<Contexto> texto, boolean primitivo) {
        return new No() {
            @Override public Object valor(Contexto c) throws NaoSabe, Nulo { return n.valor(c); }
            @Override public boolean texto(Contexto c) { return texto.test(c); }
            @Override public boolean primitivo() { return primitivo; }
        };
    }

    /** Onde a expressão é avaliada: o conjunto de dados (campos, parâmetros e variáveis dele) e a linha (a partir de 1). */
    private record Contexto(Element dataset, int linha) { }

    static final Locale BR = new Locale("pt", "BR");

    private final Relatorio rel;
    /** Todas as linhas do CSV, e as que o filtro do relatório deixa passar (null = dados de exemplo). */
    private final List<Map<String, String>> todas;
    private List<Map<String, String>> csv;
    private final Map<String, String> parametros;
    private final Path pasta;
    private final Map<String, Object> compiladas = new HashMap<>();
    private final Map<List<Object>, Object> valores = new HashMap<>();
    private final Set<List<Object>> emCurso = new HashSet<>();

    /** csv: as linhas (chaves em maiúsculas), ou null para dados de exemplo; parametros: os valores escolhidos na prévia real. */
    public Avaliador(Relatorio rel, List<Map<String, String>> csv, Map<String, String> parametros, Path pasta) {
        this.rel = rel; this.todas = csv; this.parametros = parametros == null ? Map.of() : parametros; this.pasta = pasta;
        filtrar();
    }

    /** Tira as linhas que o filtro do relatório tira. Um filtro que o editor não sabe calcular deixa todas. */
    private void filtrar() {
        csv = todas;
        String filtro = expressao(rel.raiz(), "filterExpression");
        if (todas == null || filtro.isBlank()) return;
        List<Map<String, String>> passam = new ArrayList<>();
        try {
            for (int i = 1; i <= todas.size(); i++) if (Boolean.TRUE.equals(avaliar(filtro, rel.raiz(), i))) passam.add(todas.get(i - 1));
        } catch (NaoSabe e) { return; }
        finally { valores.clear(); }
        csv = passam;
    }

    /** O relatório mudou: calcula tudo de novo. */
    void esquecer() { valores.clear(); filtrar(); }

    public boolean usaCsv() { return csv != null; }
    /** Linhas do CSV; com dados de exemplo, quantas couberem na página. */
    public int linhas() { return csv == null ? Integer.MAX_VALUE : csv.size(); }

    // ------------------------------------------------------------------ para a prévia

    /** O valor da expressão no lugar onde ela está (contexto: o elemento ou a seção). */
    public Object avaliar(String expressao, Element contexto, int linha) throws NaoSabe {
        return avaliarEm(expressao, new Contexto(datasetDe(contexto), linha));
    }

    /** "Imprimir quando": nulo não imprime, como no JasperReports; o que não dá para saber imprime. */
    public boolean imprime(String quando, Element contexto, int linha) {
        if (quando == null || quando.isBlank()) return true;
        try { return Boolean.TRUE.equals(avaliar(quando, contexto, linha)); }
        catch (NaoSabe e) { return true; }
    }

    /** O texto de um elemento como sairia impresso, com o formato (pattern) dele. */
    public String texto(Element el, int linha) {
        if (el.getTagName().equals("staticText")) return conteudo(el);
        String ex = conteudo(el).trim();
        if (ex.isEmpty()) return vazio(el);
        try {
            Object v = avaliar(ex, el, linha);
            return v == null ? vazio(el) : formatar(v, formato(el));
        } catch (NaoSabe e) {
            return resumo(ex, el, linha);
        }
    }

    private static String vazio(Element el) {
        return "true".equals(atributoOuEstilo(el, "isBlankWhenNull")) ? "" : "null";
    }

    private static String formato(Element el) { return atributoOuEstilo(el, "pattern"); }

    private static String atributoOuEstilo(Element el, String nome) {
        return el.hasAttribute(nome) ? el.getAttribute(nome) : doEstilo(el, nome);
    }

    /** Expressão que não deu para calcular: legível se for simples; senão, só o primeiro campo dela. */
    static String resumo(String ex, Element el, int linha) {
        String simples = Relatorio.textoPrevia(el, linha);
        if (!simples.matches("(?s).*([?(){};]|==|!=|&&|\\|\\|).*")) return simples;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$[FPV]\\{([^}]+)\\}").matcher(ex);
        return m.find() ? "‹" + m.group(1) + "…›" : "‹fórmula›";
    }

    static String formatar(Object v, String pattern) {
        try {
            if (v instanceof Number && !pattern.isEmpty()) {
                DecimalFormat f = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(BR));
                return f.format(v);
            }
            if (v instanceof Date && !pattern.isEmpty()) return new SimpleDateFormat(pattern, BR).format((Date) v);
            if (v.getClass() == Date.class) return new SimpleDateFormat("dd/MM/yyyy HH:mm", BR).format((Date) v);
        } catch (IllegalArgumentException ignorado) { /* formato inválido: o valor sem formato (a conferência avisa) */ }
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------ avaliação

    private Object avaliarEm(String expressao, Contexto c) throws NaoSabe {
        List<Object> chave = Arrays.asList(expressao, c.dataset, c.linha);
        Object r = valores.get(chave);
        if (r == null && !valores.containsKey(chave)) {
            try { r = compilar(expressao).valor(c); }
            catch (Nulo e) { r = null; }
            catch (NaoSabe e) { r = e; }
            catch (RuntimeException | StackOverflowError e) { r = new NaoSabe(String.valueOf(e)); }
            valores.put(chave, r);
        }
        if (r instanceof NaoSabe) throw (NaoSabe) r;
        return r;
    }

    private No compilar(String expressao) throws NaoSabe {
        Object n = compiladas.get(expressao);
        if (n == null) {
            try { n = new Leitor(expressao).tudo(); } catch (NaoSabe e) { n = e; }
            compiladas.put(expressao, n);
        }
        if (n instanceof NaoSabe) throw (NaoSabe) n;
        return (No) n;
    }

    private static Element declaracao(Contexto c, String tag, String nome) {
        for (Element e : filhos(c.dataset, tag)) if (e.getAttribute("name").equals(nome)) return e;
        return null;
    }

    private static boolean ehTexto(Contexto c, String tag, String nome) {
        Element d = declaracao(c, tag, nome);
        return d != null && classeOu(d, "java.lang.String").equals("java.lang.String");
    }

    private Object campo(String nome, Contexto c) throws NaoSabe {
        Element f = declaracao(c, "field", nome);
        if (f == null) throw new NaoSabe("campo " + nome);
        String classe = classeOu(f, "java.lang.String");
        if (csv != null && c.dataset == rel.raiz()) {
            if (c.linha > csv.size()) return null;
            Map<String, String> l = csv.get(Math.max(0, c.linha - 1));
            Class<?> tipo;
            try { tipo = Class.forName(classe, false, Avaliador.class.getClassLoader()); } catch (ClassNotFoundException | LinkageError e) { throw new NaoSabe(classe); }
            return Previa.converter(l.get(nome.toUpperCase(Locale.ROOT)), tipo);
        }
        Object v = Previa.exemplo(nome, classe, c.linha - 1);
        if (v == null) throw new NaoSabe("sem exemplo para " + classe);
        return v;
    }

    private Object parametro(String nome, Contexto c) throws NaoSabe {
        if (nome.equals("REPORT_LOCALE")) return BR;
        Element p = declaracao(c, "parameter", nome);
        if (p == null) throw new NaoSabe("parâmetro " + nome);
        String classe = classeOu(p, "java.lang.String");
        if (c.dataset == rel.raiz() && parametros.containsKey(nome)) {
            try { return Previa.converter(parametros.get(nome), Class.forName(classe, false, Avaliador.class.getClassLoader())); }
            catch (ClassNotFoundException | LinkageError e) { throw new NaoSabe(classe); }
        }
        Element d = filho(p, "defaultValueExpression");
        if (d != null && !d.getTextContent().isBlank()) return protegido(p, c, d.getTextContent().trim());
        if (pasta != null && Previa.ehParametroDePasta(nome, classe)) return pasta + java.io.File.separator;
        throw new NaoSabe("parâmetro " + nome + " sem valor");
    }

    /** Avalia a expressão de um parâmetro ou variável sem entrar em laço quando ela cita a si mesma. */
    private Object protegido(Element dono, Contexto c, String expressao) throws NaoSabe {
        List<Object> chave = List.of(dono, c.linha);
        if (!emCurso.add(chave)) throw new NaoSabe("referência circular");
        try { return avaliarEm(expressao, c); } finally { emCurso.remove(chave); }
    }

    private Object variavel(String nome, Contexto c) throws NaoSabe {
        switch (nome) {
            case "PAGE_NUMBER": case "COLUMN_NUMBER": case "MASTER_CURRENT_PAGE": case "MASTER_TOTAL_PAGES": return 1;
            case "REPORT_COUNT": case "PAGE_COUNT": case "COLUMN_COUNT": return c.linha;
            default:
        }
        Element v = declaracao(c, "variable", nome);
        if (v == null) {
            if (nome.endsWith("_COUNT")) return c.linha;   // contador de grupo
            throw new NaoSabe("variável " + nome);
        }
        String ex = expressao(v, "variableExpression"), inicial = expressao(v, "initialValueExpression");
        String calculo = v.getAttribute("calculation");
        if (ex.isEmpty()) {
            if (inicial.isEmpty()) throw new NaoSabe("variável " + nome + " sem expressão");
            return protegido(v, c, inicial);
        }
        if (calculo.isEmpty() || calculo.equals("Nothing")) return protegido(v, c, ex);
        return calculada(v, c, ex, calculo);
    }

    /** Totais: a conta sobre as linhas já mostradas (o recomeço por grupo não é considerado: a prévia tem um grupo só). */
    private Object calculada(Element v, Contexto c, String ex, String calculo) throws NaoSabe {
        BigDecimal soma = BigDecimal.ZERO, maior = null, menor = null;
        Set<Object> distintos = new HashSet<>();
        Object primeiro = null;
        int n = 0;
        for (int i = 1; i <= Math.min(c.linha, linhas()); i++) {
            Object x = protegido(v, new Contexto(c.dataset, i), ex);
            if (x == null) continue;
            if (n++ == 0) primeiro = x;
            distintos.add(x);
            if (x instanceof Number) {
                BigDecimal b = decimal(x);
                soma = soma.add(b);
                maior = maior == null ? b : maior.max(b);
                menor = menor == null ? b : menor.min(b);
            }
        }
        BigDecimal r;
        switch (calculo) {
            case "Count": r = BigDecimal.valueOf(n); break;
            case "DistinctCount": r = BigDecimal.valueOf(distintos.size()); break;
            case "First": return primeiro;
            case "Sum": r = n == 0 ? null : soma; break;
            case "Average": r = n == 0 ? null : soma.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_UP).stripTrailingZeros(); break;
            case "Highest": r = maior; break;
            case "Lowest": r = menor; break;
            default: throw new NaoSabe("cálculo " + calculo);
        }
        if (r == null) return null;
        switch (classeOu(v, "java.lang.String")) {
            case "java.lang.Integer": return r.intValue();
            case "java.lang.Long": return r.longValue();
            case "java.lang.Double": return r.doubleValue();
            default: return r;
        }
    }

    // ------------------------------------------------------------------ operações

    private static BigDecimal decimal(Object o) {
        if (o instanceof BigDecimal) return (BigDecimal) o;
        if (o instanceof Double || o instanceof Float) return BigDecimal.valueOf(((Number) o).doubleValue());
        return new BigDecimal(String.valueOf(o));
    }

    private static boolean logico(Object o) throws NaoSabe, Nulo {
        if (o == null) throw new Nulo();
        if (o instanceof Boolean) return (Boolean) o;
        throw new NaoSabe("esperava verdadeiro ou falso");
    }

    private static Object conta(char op, Object a, Object b) throws NaoSabe, Nulo {
        if (op == '+' && (a instanceof String || b instanceof String)) return emTexto(a) + emTexto(b);
        if (a == null || b == null) throw new Nulo();
        if (a instanceof Character) a = (int) (Character) a;
        if (b instanceof Character) b = (int) (Character) b;
        if (!(a instanceof Number) || !(b instanceof Number) || a instanceof BigDecimal || b instanceof BigDecimal) throw new NaoSabe("conta");
        if (a instanceof Double || b instanceof Double || a instanceof Float || b instanceof Float) {
            double x = ((Number) a).doubleValue(), y = ((Number) b).doubleValue();
            switch (op) { case '+': return x + y; case '-': return x - y; case '*': return x * y; case '/': return x / y; default: return x % y; }
        }
        long x = ((Number) a).longValue(), y = ((Number) b).longValue(), r;
        if (y == 0 && (op == '/' || op == '%')) throw new NaoSabe("divisão por zero");
        switch (op) { case '+': r = x + y; break; case '-': r = x - y; break; case '*': r = x * y; break; case '/': r = x / y; break; default: r = x % y; }
        if (a instanceof Long || b instanceof Long) return r;
        return (int) r;
    }

    private static String emTexto(Object o) { return String.valueOf(o); }

    private static boolean igual(Object a, Object b) throws NaoSabe {
        if (a == null || b == null) return a == b;
        if (a instanceof Character || b instanceof Character) return a.equals(b);
        if (a instanceof Number && b instanceof Number && !(a instanceof BigDecimal) && !(b instanceof BigDecimal))
            return decimal(a).compareTo(decimal(b)) == 0;
        if (a instanceof Boolean && b instanceof Boolean) return a.equals(b);
        // == entre textos, datas ou BigDecimal compara o objeto, não o valor: no JasperReports quase sempre dá falso.
        // Aqui não se decide: a conferência (F8) é que aponta esse erro.
        throw new NaoSabe("== entre objetos");
    }

    private static boolean menor(String op, Object a, Object b) throws NaoSabe, Nulo {
        if (a == null || b == null) throw new Nulo();
        if (a instanceof Character) a = (int) (Character) a;
        if (b instanceof Character) b = (int) (Character) b;
        if (!(a instanceof Number) || !(b instanceof Number) || a instanceof BigDecimal || b instanceof BigDecimal) throw new NaoSabe("comparação");
        int c = decimal(a).compareTo(decimal(b));
        switch (op) { case "<": return c < 0; case ">": return c > 0; case "<=": return c <= 0; default: return c >= 0; }
    }

    private static int inteiro(Object o) throws NaoSabe, Nulo {
        if (o == null) throw new Nulo();
        if (o instanceof Integer || o instanceof Long || o instanceof Short) return ((Number) o).intValue();
        throw new NaoSabe("esperava inteiro");
    }

    private static Object metodo(Object o, String nome, Object[] a) throws NaoSabe, Nulo {
        if (o == null) throw new Nulo();
        int n = a.length;
        switch (nome) {
            case "equals": if (n == 1) return o.equals(a[0]); break;
            case "toString": if (n == 0) return emTexto(o); break;
            case "compareTo":
                if (n == 1) {
                    if (a[0] == null) throw new Nulo();
                    if (o instanceof String && a[0] instanceof String) return ((String) o).compareTo((String) a[0]);
                    if (o instanceof Number && a[0] instanceof Number && o.getClass() == a[0].getClass()) return decimal(o).compareTo(decimal(a[0]));
                    if (o instanceof Date && a[0] instanceof Date) return Long.compare(((Date) o).getTime(), ((Date) a[0]).getTime());
                }
                break;
            default:
        }
        if (o instanceof String) return deTexto((String) o, nome, a);
        if (o instanceof Boolean && nome.equals("booleanValue") && n == 0) return o;
        if (o instanceof Number) return deNumero((Number) o, nome, a);
        if (o instanceof java.time.LocalDateTime && nome.equals("plusDays") && n == 1) {
            if (a[0] == null) throw new Nulo();
            return ((java.time.LocalDateTime) o).plusDays(((Number) a[0]).longValue());
        }
        if (o instanceof Date) {
            if (o instanceof java.sql.Timestamp && nome.equals("toLocalDateTime") && n == 0) return ((java.sql.Timestamp) o).toLocalDateTime();
            if (nome.equals("getTime") && n == 0) return ((Date) o).getTime();
            if (n == 1 && a[0] == null && nome.matches("before|after")) throw new Nulo();
            if (n == 1 && a[0] instanceof Date) {
                if (nome.equals("before")) return ((Date) o).before((Date) a[0]);
                if (nome.equals("after")) return ((Date) o).after((Date) a[0]);
            }
        }
        if (o instanceof java.text.Format && nome.equals("format") && n == 1) {
            // DecimalFormat com valor vazio não dá vazio: derruba a impressão, e a prévia não pode dizer que sai em branco
            if (a[0] == null && o instanceof java.text.NumberFormat) throw new NaoSabe("formatar um valor vazio para a impressão");
            if (a[0] == null) throw new Nulo();
            return ((java.text.Format) o).format(a[0]);
        }
        throw new NaoSabe("método " + nome);
    }

    private static Object deTexto(String s, String nome, Object[] a) throws NaoSabe, Nulo {
        int n = a.length;
        for (Object x : a) if (x == null && !nome.equals("equalsIgnoreCase")) throw new Nulo();
        if (n == 0) switch (nome) {
            case "trim": return s.trim();
            case "strip": return s.strip();
            case "length": return s.length();
            case "isEmpty": return s.isEmpty();
            case "isBlank": return s.isBlank();
            case "toUpperCase": return s.toUpperCase(BR);
            case "toLowerCase": return s.toLowerCase(BR);
            default: throw new NaoSabe("método " + nome);
        }
        boolean txt = a[0] instanceof String;
        if (n == 1) switch (nome) {
            case "equalsIgnoreCase": if (a[0] == null || txt) return s.equalsIgnoreCase((String) a[0]); break;
            case "startsWith": if (txt) return s.startsWith((String) a[0]); break;
            case "endsWith": if (txt) return s.endsWith((String) a[0]); break;
            case "contains": if (txt) return s.contains((String) a[0]); break;
            case "concat": if (txt) return s.concat((String) a[0]); break;
            case "indexOf": return s.indexOf(emTexto(a[0]));
            case "lastIndexOf": return s.lastIndexOf(emTexto(a[0]));
            case "matches": if (txt) return s.matches((String) a[0]); break;
            case "substring": return s.substring(inteiro(a[0]));
            case "charAt": return s.charAt(inteiro(a[0]));
            default:
        }
        if (n == 2) switch (nome) {
            case "substring": return s.substring(inteiro(a[0]), inteiro(a[1]));
            case "replace": return s.replace(emTexto(a[0]), emTexto(a[1]));
            case "replaceAll": return s.replaceAll(emTexto(a[0]), emTexto(a[1]));
            case "replaceFirst": return s.replaceFirst(emTexto(a[0]), emTexto(a[1]));
            case "indexOf": return s.indexOf(emTexto(a[0]), inteiro(a[1]));
            default:
        }
        throw new NaoSabe("método " + nome);
    }

    private static Object deNumero(Number x, String nome, Object[] a) throws NaoSabe, Nulo {
        int n = a.length;
        if (n == 0) switch (nome) {
            case "intValue": return x.intValue();
            case "longValue": return x.longValue();
            case "doubleValue": return x.doubleValue();
            case "floatValue": return x.floatValue();
            default:
        }
        if (!(x instanceof BigDecimal)) throw new NaoSabe("método " + nome);
        BigDecimal b = (BigDecimal) x;
        if (n == 0) switch (nome) {
            case "abs": return b.abs();
            case "negate": return b.negate();
            case "signum": return b.signum();
            case "scale": return b.scale();
            case "toPlainString": return b.toPlainString();
            case "stripTrailingZeros": return b.stripTrailingZeros();
            default: throw new NaoSabe("método " + nome);
        }
        if (a[0] == null) throw new Nulo();
        if (nome.equals("setScale")) return b.setScale(inteiro(a[0]), n > 1 ? modo(a[1]) : RoundingMode.UNNECESSARY);
        if (!(a[0] instanceof BigDecimal)) throw new NaoSabe("método " + nome);
        BigDecimal c = (BigDecimal) a[0];
        if (n == 1) switch (nome) {
            case "add": return b.add(c);
            case "subtract": return b.subtract(c);
            case "multiply": return b.multiply(c);
            case "divide": return b.divide(c);
            case "max": return b.max(c);
            case "min": return b.min(c);
            default:
        }
        if (nome.equals("divide")) return n == 2 ? b.divide(c, modo(a[1])) : b.divide(c, inteiro(a[1]), modo(a[2]));
        throw new NaoSabe("método " + nome);
    }

    private static RoundingMode modo(Object o) throws NaoSabe {
        if (o instanceof RoundingMode) return (RoundingMode) o;
        if (o instanceof Integer) return RoundingMode.valueOf((Integer) o);
        throw new NaoSabe("arredondamento");
    }

    private static Object novo(String classe, Object[] a) throws NaoSabe, Nulo {
        int n = a.length;
        for (Object x : a) if (x == null) throw new Nulo();
        switch (curto(classe)) {
            case "Date": if (n == 0) return new Date(); if (n == 1 && a[0] instanceof Long) return new Date((Long) a[0]); break;
            case "String": if (n == 0) return ""; if (n == 1 && a[0] instanceof String) return a[0]; break;
            case "BigDecimal": if (n == 1 && (a[0] instanceof String || a[0] instanceof Number)) {
                // new BigDecimal(0.1) guarda o double inteiro (0.1000000000000000055…), como no Java
                if (a[0] instanceof String) return new BigDecimal((String) a[0]);
                return a[0] instanceof Double || a[0] instanceof Float ? new BigDecimal(((Number) a[0]).doubleValue()) : decimal(a[0]);
            } break;
            case "java.sql.Timestamp": if (n == 1 && a[0] instanceof Long) return new java.sql.Timestamp((Long) a[0]); break;
            case "Integer": if (n == 1) return a[0] instanceof String ? (Object) Integer.valueOf((String) a[0]) : (Object) inteiro(a[0]); break;
            case "Long": if (n == 1) return new BigDecimal(emTexto(a[0])).longValueExact(); break;
            case "Double": if (n == 1) return Double.valueOf(emTexto(a[0])); break;
            case "Boolean": if (n == 1) return Boolean.valueOf(emTexto(a[0])); break;
            case "SimpleDateFormat": if (n >= 1 && a[0] instanceof String) return new SimpleDateFormat((String) a[0], n > 1 && a[1] instanceof Locale ? (Locale) a[1] : BR); break;
            case "DecimalFormat":
                if (n >= 1 && a[0] instanceof String)
                    return new DecimalFormat((String) a[0], n > 1 && a[1] instanceof DecimalFormatSymbols ? (DecimalFormatSymbols) a[1] : DecimalFormatSymbols.getInstance(BR));
                break;
            case "DecimalFormatSymbols": return n == 1 && a[0] instanceof Locale ? DecimalFormatSymbols.getInstance((Locale) a[0]) : DecimalFormatSymbols.getInstance(BR);
            case "Locale": if (n == 1) return new Locale(emTexto(a[0])); if (n == 2) return new Locale(emTexto(a[0]), emTexto(a[1])); break;
            default:
        }
        throw new NaoSabe("new " + classe);
    }

    private static String curto(String classe) { return classe.replaceFirst("^java\\.(lang|util|math|text)\\.", ""); }

    /** Constantes: Boolean.TRUE, BigDecimal.ZERO, RoundingMode.HALF_UP… */
    private static Object constante(String nome) throws NaoSabe {
        String s = curto(nome);
        switch (s) {
            case "Boolean.TRUE": return true;
            case "Boolean.FALSE": return false;
            case "BigDecimal.ZERO": return BigDecimal.ZERO;
            case "BigDecimal.ONE": return BigDecimal.ONE;
            case "BigDecimal.TEN": return BigDecimal.TEN;
            default:
        }
        if (s.startsWith("RoundingMode.") || s.startsWith("BigDecimal.ROUND_"))
            try { return RoundingMode.valueOf(s.replaceFirst("^(RoundingMode\\.|BigDecimal\\.ROUND_)", "")); } catch (IllegalArgumentException ignorado) { }
        throw new NaoSabe(nome);
    }

    /** Math.min e Math.max, com o tipo que o Java daria: o mais largo dos dois. */
    private static Object extremo(boolean maior, Object a, Object b) throws NaoSabe, Nulo {
        if (a == null || b == null) throw new Nulo();
        if (!(a instanceof Number x) || !(b instanceof Number y) || a instanceof BigDecimal || b instanceof BigDecimal) throw new NaoSabe("Math.max");
        if (a instanceof Double || b instanceof Double || a instanceof Float || b instanceof Float)
            return maior ? Math.max(x.doubleValue(), y.doubleValue()) : Math.min(x.doubleValue(), y.doubleValue());
        long r = maior ? Math.max(x.longValue(), y.longValue()) : Math.min(x.longValue(), y.longValue());
        if (a instanceof Long || b instanceof Long) return r;
        return (int) r;
    }

    /** Métodos de classe (String.valueOf…) e as funções do JasperReports mais usadas (IF é tratada à parte, por ser condicional). */
    private static Object funcao(String nome, Object[] a) throws NaoSabe, Nulo {
        int n = a.length;
        Object p = n > 0 ? a[0] : null;
        switch (curto(nome)) {
            case "String.valueOf": if (n == 1) return emTexto(p); break;
            case "String.format":
                if (n >= 1 && p instanceof String) return String.format(BR, (String) p, Arrays.copyOfRange(a, 1, n));
                break;
            case "Integer.valueOf": case "Integer.parseInt": if (n == 1) return novo("Integer", a); break;
            case "Long.valueOf": case "Long.parseLong": if (n == 1) return novo("Long", a); break;
            case "Double.valueOf": case "Double.parseDouble": if (n == 1) return novo("Double", a); break;
            case "Boolean.valueOf": if (n == 1) return novo("Boolean", a); break;
            case "java.sql.Date.valueOf": if (n == 1 && p instanceof String) return java.sql.Date.valueOf((String) p); break;
            case "Math.min": case "Math.max": if (n == 2) return extremo(curto(nome).endsWith("max"), p, a[1]); break;
            case "Math.abs":
                if (n == 1 && p instanceof Integer) return Math.abs((Integer) p);
                if (n == 1 && p instanceof Long) return Math.abs((Long) p);
                if (n == 1 && p instanceof Double) return Math.abs((Double) p);
                if (n == 1 && p == null) throw new Nulo();
                break;
            case "Math.round": if (n == 1 && p == null) throw new Nulo(); if (n == 1 && p instanceof Number) return Math.round(((Number) p).doubleValue()); break;
            case "java.sql.Timestamp.valueOf": if (n == 1 && p instanceof java.time.LocalDateTime) return java.sql.Timestamp.valueOf((java.time.LocalDateTime) p); break;
            case "BigDecimal.valueOf": if (n == 1 && p == null) throw new Nulo(); if (n == 1 && p instanceof Number) return decimal(p); break;
            case "Integer.toString": case "Objects.toString": if (n == 1) return emTexto(p); break;
            case "TRIM": if (n == 1) return p == null ? null : emTexto(p).trim(); break;
            case "UPPER": if (n == 1) return p == null ? null : emTexto(p).toUpperCase(BR); break;
            case "LOWER": if (n == 1) return p == null ? null : emTexto(p).toLowerCase(BR); break;
            case "LEN": if (n == 1) return p == null ? null : (Object) emTexto(p).length(); break;
            case "NOW": case "TODAY": if (n == 0) return new Date(); break;
            default:
        }
        throw new NaoSabe("função " + nome);
    }

    // ------------------------------------------------------------------ leitura da expressão (sintaxe do Java)

    private final class Leitor {
        private final String s;
        private int p;
        Leitor(String s) { this.s = s; }

        No tudo() throws NaoSabe {
            No n = ternario();
            espacos();
            if (p < s.length()) throw falha();
            return n;
        }

        private NaoSabe falha() { return new NaoSabe("não entendi a partir de: " + s.substring(Math.min(p, s.length()))); }

        private void espacos() {
            while (p < s.length()) {
                if (Character.isWhitespace(s.charAt(p))) p++;
                else if (s.startsWith("//", p)) { while (p < s.length() && s.charAt(p) != '\n') p++; }
                else if (s.startsWith("/*", p)) { int f = s.indexOf("*/", p + 2); p = f < 0 ? s.length() : f + 2; }
                else break;
            }
        }

        private boolean come(String t) {
            espacos();
            if (!s.startsWith(t, p)) return false;
            p += t.length();
            return true;
        }

        private void exige(String t) throws NaoSabe { if (!come(t)) throw falha(); }

        private boolean ve(String t) { espacos(); return s.startsWith(t, p); }

        private No ternario() throws NaoSabe {
            No c = ou();
            if (!come("?")) return c;
            No sim = ternario();
            exige(":");
            No nao = ternario();
            return marcado(x -> logico(c.valor(x)) ? sim.valor(x) : nao.valor(x), x -> sim.texto(x) || nao.texto(x), sim.primitivo() || nao.primitivo());
        }

        /** Um lado desconhecido não atrapalha quando o outro já decide (verdadeiro num "ou", falso num "e"). */
        private No junta(No a, No b, boolean decide) {
            return x -> {
                boolean va;
                try { va = logico(a.valor(x)); }
                catch (NaoSabe e) {
                    try { if (logico(b.valor(x)) == decide) return decide; } catch (Nulo tambemNao) { /* continua sem saber */ }
                    throw e;
                }
                return va == decide ? decide : logico(b.valor(x));
            };
        }

        private No ou() throws NaoSabe {
            No a = e();
            while (come("||")) a = junta(a, e(), true);
            return a;
        }

        private No e() throws NaoSabe {
            No a = igualdade();
            while (come("&&")) a = junta(a, igualdade(), false);
            return a;
        }

        private No igualdade() throws NaoSabe {
            No a = relacao();
            while (true) {
                boolean eq = come("==");
                if (!eq && !come("!=")) return a;
                No x = a, y = relacao();
                a = c -> {
                    Object vx = x.valor(c), vy = y.valor(c);
                    if (vx == null && y.primitivo() && !y.texto(c) || vy == null && x.primitivo() && !x.texto(c)) throw new Nulo();
                    return igual(vx, vy) == eq;
                };
            }
        }

        private No relacao() throws NaoSabe {
            No a = soma();
            while (true) {
                String op = come("<=") ? "<=" : come(">=") ? ">=" : come("<") ? "<" : come(">") ? ">" : null;
                if (op == null) return a;
                No x = a, y = soma();
                a = c -> menor(op, x.valor(c), y.valor(c));
            }
        }

        private No soma() throws NaoSabe {
            No a = produto();
            while (true) {
                char op = come("+") ? '+' : come("-") ? '-' : 0;
                if (op == 0) return a;
                No x = a, y = produto();
                a = marcado(c -> {
                    Object vx = x.valor(c), vy = y.valor(c);
                    return op == '+' && (vx == null || vy == null) && (x.texto(c) || y.texto(c)) ? emTexto(vx) + emTexto(vy) : conta(op, vx, vy);
                }, c -> op == '+' && (x.texto(c) || y.texto(c)), true);
            }
        }

        private No produto() throws NaoSabe {
            No a = unario();
            while (true) {
                char op = come("*") ? '*' : come("/") ? '/' : come("%") ? '%' : 0;
                if (op == 0) return a;
                No x = a, y = unario();
                a = marcado(c -> conta(op, x.valor(c), y.valor(c)), c -> false, true);
            }
        }

        private No unario() throws NaoSabe {
            espacos();
            if (!ve("!=") && come("!")) { No a = unario(); return c -> !logico(a.valor(c)); }
            if (come("-")) { No a = unario(); return marcado(c -> conta('-', 0, a.valor(c)), c -> false, true); }
            // conversão: (String) $F{X}, (java.math.BigDecimal) … — só as que não mudam o valor
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(\\s*((?:[a-z]+\\.)*[A-Z]\\w*)\\s*\\)\\s*(?=[$\\w(\"])").matcher(s).region(p, s.length());
            if (m.lookingAt()) { p = m.end(); return unario(); }
            return sufixos(primario());
        }

        private No sufixos(No a) throws NaoSabe {
            while (true) {
                espacos();
                if (!come(".")) return a;
                String nome = nome();
                No dono = a;
                No[] args = argumentos();
                a = c -> metodo(dono.valor(c), nome, valores(args, c));
            }
        }

        private Object[] valores(No[] args, Contexto c) throws NaoSabe, Nulo {
            Object[] v = new Object[args.length];
            for (int i = 0; i < v.length; i++) v[i] = args[i].valor(c);
            return v;
        }

        private No[] argumentos() throws NaoSabe {
            exige("(");
            List<No> l = new ArrayList<>();
            if (!come(")")) {
                do l.add(ternario()); while (come(","));
                exige(")");
            }
            return l.toArray(new No[0]);
        }

        private String nome() throws NaoSabe {
            espacos();
            int i = p;
            while (p < s.length() && Character.isJavaIdentifierPart(s.charAt(p)) && s.charAt(p) != '$') p++;
            if (p == i) throw falha();
            return s.substring(i, p);
        }

        private No primario() throws NaoSabe {
            espacos();
            if (p >= s.length()) throw falha();
            char ch = s.charAt(p);
            if (ch == '(') { p++; No a = ternario(); exige(")"); return a; }
            if (ch == '"') { String t = literal('"'); return marcado(c -> t, c -> true, false); }
            if (ch == '\'') { String t = literal('\''); if (t.length() != 1) throw falha(); char k = t.charAt(0); return c -> k; }
            if (ch == '$') return referencia();
            if (Character.isDigit(ch)) return numero();
            String n = nome();
            switch (n) {
                case "true": return c -> true;
                case "false": return c -> false;
                case "null": return c -> null;
                case "new": {
                    StringBuilder cl = new StringBuilder(nome());
                    while (come(".")) cl.append('.').append(nome());
                    No[] args = argumentos();
                    return c -> novo(cl.toString(), valores(args, c));
                }
                default:
            }
            // nome qualificado: função (TRIM(…), String.valueOf(…)) ou constante (BigDecimal.ZERO)
            StringBuilder q = new StringBuilder(n);
            while (!ve("(") && come(".")) {
                q.append('.').append(nome());
                if (!ve("(")) try { Object k = constante(q.toString()); return c -> k; } catch (NaoSabe continua) { /* ainda é o pacote ou a classe */ }
            }
            if (!ve("(")) throw falha();
            No[] args = argumentos();
            String f = q.toString();
            if (f.equals("IF") && args.length == 3) return c -> logico(args[0].valor(c)) ? args[1].valor(c) : args[2].valor(c);
            return c -> funcao(f, valores(args, c));
        }

        private No referencia() throws NaoSabe {
            int f = s.indexOf('}', p);
            if (f < 0 || p + 2 >= s.length() || s.charAt(p + 2) != '{') throw falha();
            char t = s.charAt(p + 1);
            String nome = s.substring(p + 3, f);
            p = f + 1;
            switch (t) {
                case 'F': return marcado(c -> campo(nome, c), c -> ehTexto(c, "field", nome), false);
                case 'P': return marcado(c -> parametro(nome, c), c -> ehTexto(c, "parameter", nome), false);
                case 'V': return marcado(c -> variavel(nome, c), c -> ehTexto(c, "variable", nome), false);
                default: throw new NaoSabe("$" + t);
            }
        }

        private No numero() throws NaoSabe {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(\\.\\d*)?([eE][+-]?\\d+)?)([lLdDfF]?)").matcher(s).region(p, s.length());
            if (!m.lookingAt()) throw falha();
            p = m.end();
            String suf = m.group(4).toLowerCase(Locale.ROOT);
            Object v;
            try {
                if (suf.equals("l")) v = Long.parseLong(m.group(1));
                else if (m.group(2) != null || m.group(3) != null || !suf.isEmpty()) v = Double.parseDouble(m.group(1));
                else v = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) { throw falha(); }
            return marcado(c -> v, c -> false, true);
        }

        private String literal(char fim) throws NaoSabe {
            StringBuilder b = new StringBuilder();
            for (p++; p < s.length(); p++) {
                char c = s.charAt(p);
                if (c == fim) { p++; return b.toString(); }
                if (c != '\\') { b.append(c); continue; }
                if (++p >= s.length()) break;
                c = s.charAt(p);
                switch (c) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': break;
                    case 'u':
                        try { b.append((char) Integer.parseInt(s.substring(p + 1, p + 5), 16)); p += 4; } catch (RuntimeException e) { throw falha(); }
                        break;
                    default: if (Character.isDigit(c)) throw falha(); b.append(c);
                }
            }
            throw falha();
        }
    }
}
