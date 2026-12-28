package jano.jasperlivre;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.w3c.dom.Element;

/**
 * Lê uma expressão Java de relatório e diz em português o que ela faz: "se {A} = "1": … senão: …".
 * Só explica: a fórmula continua como está no .jrxml. O que não souber ler devolve null, em vez de adivinhar.
 */
public final class LeituraJava {

    /** Um pedaço da expressão. t: ref, texto, num, nome, chamada, novo, op, nao, neg, se. */
    private record No(String t, String v, No alvo, List<No> f) {
        String chave() { return t + ":" + v + "(" + (alvo == null ? "" : alvo.chave()) + ";" + f.stream().map(No::chave).collect(Collectors.joining(",")) + ")"; }
        boolean eh(String tipo, String valor) { return t.equals(tipo) && v.equals(valor); }
    }
    private static final class NaoSei extends RuntimeException { NaoSei() { super(null, null, false, false); } }
    private record Tk(char t, String v) { }

    private final List<Tk> tk = new ArrayList<>();
    private final Element conjunto;
    private int p, fundo;

    private LeituraJava(Element conjunto) { this.conjunto = conjunto; }

    /** A leitura em português, em uma ou mais linhas; null se a expressão não puder ser lida. */
    public static String ler(String java, Element conjunto) {
        if (java == null || java.isBlank()) return null;
        LeituraJava l = new LeituraJava(conjunto);
        try {
            l.separar(FormulaSimples.soJava(java));
            No n = l.expressao();
            if (l.ver().t != 0) return null;
            StringBuilder s = new StringBuilder();
            l.linhas(n, 0, "", s);
            return s.toString().stripTrailing();
        } catch (NaoSei | StackOverflowError e) { return null; }
    }

    // ------------------------------------------------------------------ leitura do Java

    private static final String[] SIMBOLOS = {"==", "!=", "<=", ">=", "&&", "||", "+", "-", "*", "/", "%", "<", ">", "!", "?", ":", "(", ")", ",", "."};

    private void separar(String s) {
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if (s.startsWith("//", i)) { while (i < n && s.charAt(i) != '\n') i++; continue; }
            if (s.startsWith("/*", i)) { int j = s.indexOf("*/", i + 2); if (j < 0) throw new NaoSei(); i = j + 2; continue; }
            if (c == '$' && i + 2 < n && "FPV".indexOf(s.charAt(i + 1)) >= 0 && s.charAt(i + 2) == '{') {
                int j = s.indexOf('}', i);
                if (j < 0) throw new NaoSei();
                tk.add(new Tk('r', s.charAt(i + 1) + s.substring(i + 3, j)));
                i = j + 1; continue;
            }
            if (c == '"' || c == '\'') {
                StringBuilder b = new StringBuilder();
                int j = i + 1;
                for (; j < n && s.charAt(j) != c; j++) {
                    if (s.charAt(j) != '\\') { b.append(s.charAt(j)); continue; }
                    if (++j >= n) throw new NaoSei();
                    char x = s.charAt(j);
                    if (x == 'u') { if (j + 4 >= n) throw new NaoSei(); try { b.append((char) Integer.parseInt(s.substring(j + 1, j + 5), 16)); } catch (NumberFormatException e) { throw new NaoSei(); } j += 4; }
                    else if ("\"'\\ntrbf".indexOf(x) >= 0) b.append(x == 'n' ? '\n' : x == 't' ? '\t' : x == 'r' ? '\r' : x == 'b' || x == 'f' ? ' ' : x);
                    else throw new NaoSei();
                }
                if (j >= n) throw new NaoSei();
                tk.add(new Tk('s', b.toString()));
                i = j + 1; continue;
            }
            if (Character.isDigit(c)) {
                int j = i;
                while (j < n && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.' && j + 1 < n && Character.isDigit(s.charAt(j + 1)))) j++;
                tk.add(new Tk('n', s.substring(i, j)));
                if (j < n && "LlDdFf".indexOf(s.charAt(j)) >= 0) j++;
                if (j < n && Character.isJavaIdentifierPart(s.charAt(j))) throw new NaoSei();
                i = j; continue;
            }
            if (Character.isJavaIdentifierStart(c) && c != '$') {
                int j = i;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                tk.add(new Tk('p', s.substring(i, j)));
                i = j; continue;
            }
            String achado = null;
            // o "->" das funções anônimas não é uma conta
            if (!s.startsWith("->", i)) for (String x : SIMBOLOS) if (s.startsWith(x, i)) { achado = x; break; }
            if (achado == null) throw new NaoSei();
            tk.add(new Tk('o', achado));
            i += achado.length();
        }
    }

    private Tk ver() { return p < tk.size() ? tk.get(p) : new Tk((char) 0, ""); }
    private boolean op(String v) { if (ver().t != 'o' || !ver().v.equals(v)) return false; p++; return true; }
    private void exige(String v) { if (!op(v)) throw new NaoSei(); }

    private static No no(String t, String v, No alvo, No... f) { return new No(t, v, alvo, List.of(f)); }

    private No expressao() {
        if (++fundo > 200) throw new NaoSei();
        No c = binario(0);
        if (op("?")) {
            No a = expressao();
            exige(":");
            No b = expressao();
            c = a.chave().equals(b.chave()) ? a : no("se", "", null, c, a, b);     // os dois casos dão o mesmo resultado
        }
        fundo--;
        return c;
    }

    private static final String[][] NIVEIS = {{"||"}, {"&&"}, {"==", "!="}, {"<", ">", "<=", ">="}, {"+", "-"}, {"*", "/", "%"}};

    private No binario(int nivel) {
        if (nivel == NIVEIS.length) return unario();
        No a = binario(nivel + 1);
        laco:
        while (true) {
            for (String o : NIVEIS[nivel]) if (op(o)) { a = no("op", o, null, a, binario(nivel + 1)); continue laco; }
            return a;
        }
    }

    private No unario() {
        if (op("!")) return no("nao", "", null, unario());
        if (op("-")) return no("neg", "", null, unario());
        // uma conversão de tipo, (BigDecimal) x, não muda o que se lê
        if (ver().t == 'o' && ver().v.equals("(")) {
            int k = p + 1;
            StringBuilder nome = new StringBuilder();
            while (k < tk.size() && (tk.get(k).t == 'p' || tk.get(k).v.equals(".") && tk.get(k).t == 'o')) nome.append(tk.get(k++).v);
            if (nome.toString().matches("([a-z]\\w*\\.)*[A-Z]\\w*") && k + 1 < tk.size() && tk.get(k).t == 'o' && tk.get(k).v.equals(")")
                && (tk.get(k + 1).t != 'o' || tk.get(k + 1).v.equals("("))) { p = k + 1; return unario(); }
        }
        return sufixo(primario());
    }

    private No sufixo(No a) {
        while (op(".")) {
            if (ver().t != 'p') throw new NaoSei();
            String nome = tk.get(p++).v;
            if (op("(")) a = new No("chamada", nome, a, argumentos());
            else if (a.t.equals("nome")) a = no("nome", a.v + "." + nome, null);
            // texto.split("\n", -1).length: quantas linhas ele tem (o -1 conta também as vazias do fim)
            else if (nome.equals("length") && a.eh("chamada", "split") && a.f.size() == 2 && a.f.get(0).eh("texto", "\n") && a.f.get(1).t.equals("neg")) a = no("chamada", "linhas", semCr(a.alvo));
            else throw new NaoSei();
        }
        return a;
    }

    /** Tirar o \\r antes de separar as linhas não muda quantas são. */
    private static No semCr(No n) {
        return n.eh("chamada", "replace") && n.f.size() == 2 && n.f.get(0).eh("texto", "\r") && n.f.get(1).eh("texto", "") ? n.alvo : n;
    }

    private List<No> argumentos() {
        List<No> l = new ArrayList<>();
        if (op(")")) return l;
        do l.add(expressao()); while (op(","));
        exige(")");
        return l;
    }

    private No primario() {
        Tk k = ver();
        if (op("(")) { No n = expressao(); exige(")"); return n; }
        p++;
        switch (k.t) {
            case 'r': return no("ref", k.v, null);
            case 's': return no("texto", k.v, null);
            case 'n': return no("num", k.v, null);
            case 'p':
                if (k.v.equals("new")) {
                    if (ver().t != 'p') throw new NaoSei();
                    String nome = tk.get(p++).v;
                    while (op(".")) { if (ver().t != 'p') throw new NaoSei(); nome = tk.get(p++).v; }
                    exige("(");
                    return new No("novo", nome, null, argumentos());
                }
                if (op("(")) return new No("chamada", k.v, null, argumentos());
                return no("nome", k.v, null);
            default: throw new NaoSei();
        }
    }

    // ------------------------------------------------------------------ o que se reconhece

    private static boolean nulo(No n) { return n.eh("nome", "null"); }
    private static boolean vazio(No n) { return nulo(n) || n.eh("texto", ""); }
    private static String simples(No n) { return n.t.equals("nome") ? n.v.substring(n.v.lastIndexOf('.') + 1) : ""; }

    /** De quem se testa se está preenchido (!= null) ou vazio (== null); null se não é esse teste. */
    private static No testeDeNulo(No n, String op) {
        if (!n.eh("op", op)) return null;
        return nulo(n.f.get(1)) ? n.f.get(0) : nulo(n.f.get(0)) ? n.f.get(1) : null;
    }

    /** Usa o valor (um método dele): sem isso, "X != null &&" antes ainda diz alguma coisa. */
    private static boolean chama(No n, String chave) {
        return n.alvo != null && n.alvo.chave().equals(chave) || n.alvo != null && chama(n.alvo, chave) || n.f.stream().anyMatch(x -> chama(x, chave));
    }

    /** Falso sempre que o valor falta: a comparação "é igual a um texto" ou uma conta com ele. */
    private static boolean jaExige(No n, String chave) {
        if (n.t.equals("nao")) return false;
        if (n.eh("op", "||")) return n.f.stream().allMatch(x -> jaExige(x, chave));
        if (n.eh("op", "&&")) return n.f.stream().anyMatch(x -> jaExige(x, chave));
        return n.t.equals("op") && n.v.matches("==|<|>|<=|>=") && chama(n, chave) || n.eh("chamada", "equals") && (n.f.size() == 1 && n.f.get(0).chave().equals(chave) || chama(n, chave));
    }

    private static List<No> partes(No n, String op) {
        if (!n.eh("op", op)) return new ArrayList<>(List.of(n));
        List<No> l = partes(n.f.get(0), op);
        l.addAll(op.equals("+") ? List.of(n.f.get(1)) : partes(n.f.get(1), op));
        return l;
    }

    private String classe(No n) {
        if (!n.t.equals("ref") || conjunto == null) return "";
        String tag = n.v.charAt(0) == 'F' ? "field" : n.v.charAt(0) == 'P' ? "parameter" : "variable";
        for (Element e : RelatorioBase.filhos(conjunto, tag)) if (e.getAttribute("name").equals(n.v.substring(1))) return e.getAttribute("class");
        return "";
    }

    // ------------------------------------------------------------------ escrita em português

    /** Uma decisão ocupa várias linhas: cada caso numa, com recuo; o resto cabe numa só. */
    private void linhas(No n, int recuo, String antes, StringBuilder s) {
        String r = "    ".repeat(recuo);
        if (!n.t.equals("se") || curta(n) != null) { s.append(r).append(antes).append(valor(n)).append('\n'); return; }
        for (boolean primeiro = true; ; primeiro = false) {
            caso(r + (primeiro ? antes + "se " : "senão, se ") + cond(n.f.get(0)), n.f.get(1), recuo, s);
            No resto = n.f.get(2);
            if (resto.t.equals("se") && curta(resto) == null) { n = resto; continue; }
            caso(r + "senão", resto, recuo, s);
            return;
        }
    }

    private void caso(String cabeca, No n, int recuo, StringBuilder s) {
        if (n.t.equals("se") && curta(n) == null) { s.append(cabeca).append(":\n"); linhas(n, recuo + 1, "", s); }
        else s.append(cabeca).append(": ").append(saida(n)).append('\n');
    }

    /** "X != null ? f(X) : padrão" numa linha: f(X) (se vazio: padrão). null quando é uma decisão de verdade. */
    private String curta(No n) {
        No c = n.f.get(0), sim = n.f.get(1), nao = n.f.get(2);
        boolean trocado = false;
        List<No> testes = partes(c, "&&");
        if (testes.stream().allMatch(x -> testeDeNulo(x, "==") != null) && testes.size() == 1) { No t = sim; sim = nao; nao = t; trocado = true; }
        else if (!testes.stream().allMatch(x -> testeDeNulo(x, "!=") != null)) return null;
        if (sim.t.equals("se") || nao.t.equals("se")) return null;
        List<String> usados = new ArrayList<>();
        for (No x : testes) {
            No q = testeDeNulo(x, trocado ? "==" : "!=");
            if (!sim.chave().contains(q.chave())) return null;
            usados.add(valor(q));
        }
        if (nulo(nao)) return usados.size() == 1 && valor(sim).equals(usados.get(0)) ? usados.get(0) : valor(sim) + " (só se " + String.join(" e ", usados) + (usados.size() == 1 ? " estiver preenchido)" : " estiverem preenchidos)");
        String v = valor(sim);
        // com um dado só, não há dúvida de quem é que vem vazio
        boolean soUm = usados.size() == 1 && refs(sim, new HashSet<>()).size() == 1 && refs(nao, new HashSet<>()).isEmpty();
        return (v.contains(" + ") && !v.endsWith(")") ? "(" + v + ")" : v) + " (" + saida(nao) + " se " + (soUm ? "" : String.join(" ou ", usados) + " ") + "vier vazio)";
    }

    private static Set<String> refs(No n, Set<String> s) { if (n.t.equals("ref")) s.add(n.v); if (n.alvo != null) refs(n.alvo, s); n.f.forEach(x -> refs(x, s)); return s; }

    /** O resultado de um caso: um texto vazio não imprime nada. */
    private String saida(No n) { return n.eh("texto", "") ? "nada" : valor(n); }

    private static String texto(String s) { return "\"" + s.replace("\r\n", "↵").replace("\n", "↵").replace("\r", "↵") + "\""; }

    private String valor(No n) {
        switch (n.t) {
            case "ref": return "{" + (n.v.charAt(0) == 'P' ? "?" : n.v.charAt(0) == 'V' ? "@" : "") + n.v.substring(1) + "}";
            case "texto": return texto(n.v);
            case "num": return n.v.replace('.', ',');
            case "neg": return "-" + junto(n.f.get(0));
            case "nome":
                return switch (simples(n)) { case "null" -> "nada"; case "true", "TRUE" -> "sim"; case "false", "FALSE" -> "não"; case "ZERO" -> "0"; case "ONE" -> "1"; case "TEN" -> "10"; default -> throw new NaoSei(); };
            case "se": { String c = curta(n); return c != null ? c : "(se " + cond(n.f.get(0)) + ": " + saida(n.f.get(1)) + "; senão: " + saida(n.f.get(2)) + ")"; }
            case "novo": return novo(n);
            case "chamada": return chamada(n);
            case "nao": return cond(n);
            default:
        }
        if (n.v.matches("&&|\\|\\||==|!=|<|>|<=|>=")) return cond(n);
        if (!n.v.equals("+")) return junto(n.f.get(0)) + " " + (n.v.equals("%") ? "resto da divisão por" : n.v) + " " + junto(n.f.get(1));
        List<No> l = partes(n, "+");
        String m = mascara(l);
        if (m != null) return m;
        if (l.size() > 2 || l.stream().anyMatch(x -> x.t.equals("texto") && !x.v.isEmpty())) l.removeIf(x -> x.eh("texto", ""));     // juntar um texto vazio não muda nada
        return l.stream().map(x -> x.t.equals("se") || x.t.equals("op") ? junto(x) : valor(x)).collect(Collectors.joining(" + "));
    }

    private String junto(No n) {
        String s = valor(n);
        return (n.t.equals("op") || n.t.equals("se")) && !(s.startsWith("(") && s.endsWith(")") && fechaNoFim(s)) ? "(" + s + ")" : s;
    }

    private static boolean fechaNoFim(String s) {
        int n = 0;
        boolean aspas = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') aspas = !aspas;
            if (!aspas && c == '(') n++;
            if (!aspas && c == ')' && --n == 0 && i < s.length() - 1) return false;
        }
        return true;
    }

    private String novo(No n) {
        if (n.v.equals("BigDecimal") && n.f.size() == 1) return n.f.get(0).t.equals("texto") ? n.f.get(0).v.replace('.', ',') : valor(n.f.get(0));
        if (n.v.equals("Date") && n.f.isEmpty()) return "agora";
        if (n.v.matches("DecimalFormat|SimpleDateFormat") && !n.f.isEmpty() && n.f.get(0).t.equals("texto")) return "o formato " + texto(n.f.get(0).v);
        if (n.v.equals("DecimalFormat") && n.f.size() == 1) return "o formato calculado";
        throw new NaoSei();
    }

    /** {início, fim} de um substring com números fixos sobre a mesma base; null se não for. */
    private static int[] fatia(No n) {
        if (!n.eh("chamada", "substring") || n.alvo == null || n.f.isEmpty() || !n.f.stream().allMatch(x -> x.t.equals("num") && x.v.matches("\\d{1,4}"))) return null;
        return new int[]{Integer.parseInt(n.f.get(0).v), n.f.size() == 1 ? -1 : Integer.parseInt(n.f.get(1).v)};
    }

    /** Pedaços seguidos do mesmo valor com pontuação no meio: "{CNPJ} no formato 00.000.000/0000-00". */
    private String mascara(List<No> l) {
        List<No> pedacos = l.stream().filter(x -> fatia(x) != null).toList();
        if (pedacos.size() < 2 || l.stream().anyMatch(x -> fatia(x) == null && !x.t.equals("texto"))) return null;
        String base = pedacos.get(0).alvo.chave();
        StringBuilder m = new StringBuilder();
        int fim = fatia(pedacos.get(0))[0], ini = fim;
        for (No x : l) {
            int[] c = fatia(x);
            if (c == null) { m.append(x.v); continue; }
            if (!x.alvo.chave().equals(base) || c[0] != fim) return null;
            if (c[1] < 0) { if (x != l.get(l.size() - 1)) return null; m.append("…"); fim = -1; }
            else { if (c[1] <= c[0]) return null; m.append("0".repeat(c[1] - c[0])); fim = c[1]; }
        }
        return valor(pedacos.get(0).alvo) + (ini > 0 ? " a partir do " + (ini + 1) + "º caractere," : "") + " no formato " + m.toString().strip();
    }

    private String chamada(No n) {
        List<No> f = n.f;
        No a = n.alvo;
        if (n.v.equals("equals") && a != null) return cond(n);
        String estatico = a != null && a.t.equals("nome") ? simples(a) : null;
        Function<Integer, String> v = i -> valor(f.get(i));
        // funções soltas do JasperReports e estáticas do Java
        if (a == null || estatico != null) {
            String nome = (estatico == null ? "" : estatico + ".") + n.v;
            switch (nome) {
                case "String.valueOf": case "BigDecimal.valueOf": case "Integer.valueOf": case "Long.valueOf": case "Double.valueOf": case "Boolean.valueOf": if (f.size() == 1) return v.apply(0); break;
                case "TRIM": if (f.size() == 1) return "aparar(" + v.apply(0) + ")"; break;
                case "UPPER": if (f.size() == 1) return "maiusculas(" + v.apply(0) + ")"; break;
                case "LOWER": if (f.size() == 1) return "minusculas(" + v.apply(0) + ")"; break;
                case "TODAY": if (f.isEmpty()) return "hoje"; break;
                case "NOW": if (f.isEmpty()) return "agora"; break;
                case "Math.min": if (f.size() == 2) return "o menor entre " + v.apply(0) + " e " + v.apply(1); break;
                case "Math.max": if (f.size() == 2) return "o maior entre " + v.apply(0) + " e " + v.apply(1); break;
                case "Math.abs": if (f.size() == 1) return "absoluto(" + v.apply(0) + ")"; break;
                case "String.format": {
                    int i = f.size() > 1 && f.get(0).t.equals("novo") && f.get(0).v.equals("Locale") ? 1 : 0;
                    if (f.size() == i + 2 && f.get(i).t.equals("se") && f.get(i).f.get(1).v.matches("%0\\d+d") && f.get(i).f.get(2).v.matches("%0\\d+d")) {
                        No x = f.get(i + 1);
                        return (x.t.equals("chamada") && x.v.matches("intValue|longValue") && x.alvo != null ? junto(x.alvo) : v.apply(i + 1)) + " com " + f.get(i).f.get(1).v.replaceAll("%0|d", "") + " ou " + f.get(i).f.get(2).v.replaceAll("%0|d", "") + " dígitos (zeros à esquerda)";
                    }
                    if (f.size() != i + 2 || !f.get(i).t.equals("texto")) break;
                    String fmt = f.get(i).v;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("%0(\\d+)d").matcher(fmt);
                    // %d só recebe número inteiro: não precisa dizer
                    String num = f.get(i + 1).t.equals("chamada") && f.get(i + 1).v.matches("intValue|longValue") && f.get(i + 1).alvo != null ? junto(f.get(i + 1).alvo) : v.apply(i + 1);
                    if (m.matches()) return num + " com " + m.group(1) + " dígitos (zeros à esquerda)";
                    return fmt.equals("%,d") ? num + " com ponto de milhar" : v.apply(i + 1) + " no formato " + texto(fmt);
                }
                case "Arrays.asList": case "List.of": return "(" + f.stream().map(this::valor).collect(Collectors.joining("; ")) + ")";
                default:
            }
            throw new NaoSei();
        }
        String de = valor(a);
        boolean composto = a.t.equals("op") || a.t.equals("se");
        String alvo = composto ? junto(a) : de;
        switch (n.v) {
            case "toString": if (f.isEmpty()) return alvo; break;
            case "intValue": case "longValue":
                if (f.isEmpty()) return classe(a).matches("java\\.lang\\.(Integer|Long|Short)") ? alvo : "inteiro(" + de + ")";
                break;
            case "doubleValue": case "floatValue": if (f.isEmpty()) return alvo; break;
            case "trim": case "strip": if (f.isEmpty()) return "aparar(" + de + ")"; break;
            case "toUpperCase": if (f.isEmpty()) return "maiusculas(" + de + ")"; break;
            case "toLowerCase": if (f.isEmpty()) return "minusculas(" + de + ")"; break;
            case "linhas": return "linhas(" + de + ")";
            case "length": if (f.isEmpty()) return "tamanho(" + de + ")"; break;
            case "abs": if (f.isEmpty()) return "absoluto(" + de + ")"; break;
            case "negate": if (f.isEmpty()) return "-" + alvo; break;
            case "add": if (f.size() == 1) return alvo + " + " + junto(f.get(0)); break;
            case "subtract": if (f.size() == 1) return alvo + " - " + junto(f.get(0)); break;
            case "multiply": if (f.size() == 1) return parcela(a) + " * " + parcela(f.get(0)); break;
            case "divide": if (!f.isEmpty()) return parcela(a) + " / " + parcela(f.get(0)) + (f.size() == 3 && f.get(1).t.equals("num") ? " (com " + f.get(1).v + " casas)" : ""); break;
            case "setScale": if (!f.isEmpty() && f.get(0).t.equals("num")) return "arredondar(" + de + "; " + f.get(0).v + ")"; break;
            case "concat": if (f.size() == 1) return alvo + " + " + v.apply(0); break;
            case "format": {
                if (f.size() != 1) break;
                if (a.t.equals("novo") && a.v.matches("DecimalFormat|SimpleDateFormat") && a.f.get(0).t.equals("texto")) return junto(f.get(0)) + " no formato " + texto(a.f.get(0).v);
                if (a.t.equals("novo") && a.v.equals("DecimalFormat")) {
                    Set<String> usa = new LinkedHashSet<>();
                    citados(a.f.get(0), usa);
                    if (!usa.isEmpty()) return junto(f.get(0)) + " como número, com o formato calculado por " + String.join(" e ", usa);
                }
                if (a.t.equals("ref")) return junto(f.get(0)) + " no formato de " + de;
                break;
            }
            case "replace": if (f.size() == 2) return n(alvo, f); break;
            case "replaceAll": case "replaceFirst": {
                if (f.size() != 2 || !f.get(0).t.equals("texto") || !f.get(1).t.equals("texto")) break;
                String padrao = f.get(0).v, por = f.get(1).v;
                if (n.v.equals("replaceAll") && padrao.matches("\\\\D\\+?|\\[\\^0-9]\\+?") && por.isEmpty()) return "digitos(" + de + ")";
                if (padrao.equals("[.,]$") && por.isEmpty()) return alvo + ", sem ponto ou vírgula no fim";
                String m = mascaraDeGrupos(padrao, por);
                return m != null ? alvo + " no formato " + m : alvo + (por.isEmpty() ? " sem " : " trocando ") + (n.v.equals("replaceFirst") ? "o primeiro trecho" : "os trechos") + " no padrão " + texto(padrao) + (por.isEmpty() ? "" : " por " + texto(por));
            }
            case "repeat": if (f.size() == 1) return de + " repetido (" + v.apply(0) + " vezes)"; break;
            case "substring": {
                int[] c = fatia(n);
                if (c == null) break;
                return alvo + (c[1] < 0 ? " a partir do " + (c[0] + 1) + "º caractere" : c[0] == 0 ? " (" + (c[1] == 1 ? "1º caractere" : "os " + c[1] + " primeiros caracteres") + ")"
                    : c[1] == c[0] + 1 ? " (" + c[1] + "º caractere)" : " (do " + (c[0] + 1) + "º ao " + c[1] + "º caractere)");
            }
            case "equalsIgnoreCase": case "isEmpty": case "isBlank": case "contains": case "startsWith": case "endsWith": case "booleanValue": return cond(n);
            default:
        }
        throw new NaoSei();
    }

    private void citados(No n, Set<String> l) {
        if (n.t.equals("ref")) l.add(valor(n));
        if (n.alvo != null) citados(n.alvo, l);
        for (No x : n.f) citados(x, l);
    }

    private String n(String alvo, List<No> f) {
        return alvo + (f.get(1).eh("texto", "") ? " sem " + valor(f.get(0)) : " trocando " + valor(f.get(0)) + " por " + valor(f.get(1)));
    }

    /** (\d{3})(\d{3})… → $1.$2…: o formato que resulta. */
    private static String mascaraDeGrupos(String padrao, String por) {
        // (\d{4,5}): dois formatos possíveis
        java.util.regex.Matcher dois = java.util.regex.Pattern.compile("\\\\d\\{(\\d),(\\d)}").matcher(padrao);
        if (dois.find() && Integer.parseInt(dois.group(2)) == Integer.parseInt(dois.group(1)) + 1) {
            String a = mascaraDeGrupos(padrao.replace(dois.group(), "\\d{" + dois.group(1) + "}"), por), b = mascaraDeGrupos(padrao.replace(dois.group(), "\\d{" + dois.group(2) + "}"), por);
            return a == null || b == null ? null : a + " ou " + b;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(\\\\d(?:\\{(\\d+)}|(\\+))?\\)").matcher(padrao);
        List<String> g = new ArrayList<>();
        int fim = padrao.startsWith("^") ? 1 : 0;
        while (m.find()) { if (m.start() != fim) return null; g.add(m.group(2) != null ? "…" : "0".repeat(m.group(1) == null ? 1 : Math.min(60, Integer.parseInt(m.group(1))))); fim = m.end(); }
        if (g.size() < 2 || !padrao.substring(fim).matches("\\$?")) return null;
        for (int i = g.size(); i > 0; i--) por = por.replace("$" + i, g.get(i - 1));
        return por.contains("$") ? null : por;
    }

    private String parcela(No n) {
        String s = junto(n);
        return n.t.equals("chamada") && n.v.matches("add|subtract") ? "(" + s + ")" : s;
    }

    private static final Map<String, String> OPOSTO = Map.of("<", ">", ">", "<", "<=", ">=", ">=", "<=", "==", "==", "!=", "!=");

    /** Uma condição: "{A} = "1" e {B} > 0". */
    private String cond(No n) {
        switch (n.t) {
            case "nao": return negada(n.f.get(0));
            case "ref": return valor(n);
            case "nome": return valor(n);
            case "se": return valor(n);
            case "chamada": {
                List<No> f = n.f;
                if (n.alvo != null && n.v.equals("equals") && f.size() == 1 && simples(n.alvo).matches("TRUE|FALSE")) return simples(n.alvo).equals("TRUE") ? cond(f.get(0)) : negada(f.get(0));
                if (n.alvo == null || n.alvo.t.equals("nome")) return valorDeFuncao(n);
                String a = junto(n.alvo);
                switch (n.v) {
                    case "booleanValue": if (f.isEmpty()) return cond(n.alvo); break;
                    case "equals": case "equalsIgnoreCase": if (f.size() == 1) return n.alvo.t.matches("texto|nome") ? comparar(f.get(0), "=", n.alvo) : comparar(n.alvo, "=", f.get(0)); break;
                    case "isEmpty": case "isBlank": if (f.isEmpty()) return a + " está em branco"; break;
                    case "contains": if (f.size() == 1) return n.alvo.t.equals("chamada") && n.alvo.v.matches("asList|of") ? junto(f.get(0)) + " está em " + a : a + " contém " + valor(f.get(0)); break;
                    case "startsWith": if (f.size() == 1) return a + " começa com " + valor(f.get(0)); break;
                    case "endsWith": if (f.size() == 1) return a + " termina com " + valor(f.get(0)); break;
                    default:
                }
                throw new NaoSei();
            }
            case "op": break;
            default: throw new NaoSei();
        }
        No a = n.f.get(0), b = n.f.get(1);
        if (n.v.equals("&&") || n.v.equals("||")) return muitas(n);
        if (!OPOSTO.containsKey(n.v)) return valor(n);
        No q = testeDeNulo(n, "!=");
        if (q != null) return valor(q) + " está preenchido";
        q = testeDeNulo(n, "==");
        if (q != null) return valor(q) + " está vazio";
        for (int i = 0; i < 2; i++) {     // V == true, V != false
            No x = n.f.get(i), y = n.f.get(1 - i);
            String s = simples(y).toLowerCase(Locale.ROOT);
            if (n.v.matches("==|!=") && s.matches("true|false")) return s.equals("true") == n.v.equals("==") ? cond(x) : negada(x);
        }
        // x.signum() > 0 e x.compareTo(y) > 0 são as comparações de números em Java
        String op = n.v;
        if (b.t.equals("chamada") && b.v.matches("signum|compareTo")) { No t = a; a = b; b = t; op = OPOSTO.get(op); }
        if (a.t.equals("chamada") && a.alvo != null && b.eh("num", "0")) {
            if (a.v.equals("signum") && a.f.isEmpty()) return comparar(a.alvo, op, b);
            if (a.v.equals("compareTo") && a.f.size() == 1) return comparar(a.alvo, op, a.f.get(0));
        }
        return comparar(a, op, b);
    }

    private String valorDeFuncao(No n) { return chamada(n); }

    private String comparar(No a, String op, No b) {
        String o = switch (op) { case "==", "=" -> "="; case "!=" -> "é diferente de"; case ">=" -> "≥"; case "<=" -> "≤"; default -> op; };
        return junto(a) + " " + o + " " + (vazio(b) ? "vazio" : junto(b));
    }

    private String negada(No n) {
        if (n.t.equals("nao")) return cond(n.f.get(0));
        if (n.t.equals("chamada") && n.alvo != null && !n.alvo.t.equals("nome")) {
            if (n.v.equals("equals") && n.f.size() == 1) return n.alvo.t.matches("texto|nome") ? comparar(n.f.get(0), "!=", n.alvo) : comparar(n.alvo, "!=", n.f.get(0));
            if (n.v.matches("isEmpty|isBlank")) return junto(n.alvo) + " não está em branco";
        }
        String s = cond(n);
        return s.startsWith("{") && s.indexOf('}') == s.length() - 1 ? "não " + s : "não (" + s + ")";
    }

    private String muitas(No n) {
        boolean e = n.v.equals("&&");
        List<No> l = new ArrayList<>(partes(n, n.v));
        // "X está preenchido e X > 0": o segundo já diz o primeiro
        if (e) for (int i = l.size() - 1; i >= 0; i--) {
            No q = testeDeNulo(l.get(i), "!=");
            if (q == null) continue;
            No este = l.get(i);
            if (l.stream().anyMatch(x -> x != este && jaExige(x, q.chave()))) l.remove(i);
        }
        List<String> s = new ArrayList<>();
        for (No x : l) {
            String t = cond(x);
            // só outro E ou OU precisa de parênteses; o que sobrou de um grupo pode ser uma comparação só
            boolean grupo = x.t.equals("op") && x.v.matches("&&|\\|\\|") && !x.v.equals(n.v) && t.contains(x.v.equals("&&") ? " e " : " ou ");
            t = grupo ? "(" + t + ")" : t;
            if (!s.contains(t)) s.add(t);
        }
        if (s.size() == 1) return s.get(0);
        // três ou mais testes iguais em campos diferentes viram uma lista
        if (s.size() >= 3) for (String fim : new String[]{" está preenchido", " > 0", " está vazio", " não está em branco"}) if (s.stream().allMatch(x -> x.endsWith(fim) && x.matches("(aparar\\()?\\{[^{}]*}\\)?" + java.util.regex.Pattern.quote(fim))))
            return (e ? "todos estes" : "pelo menos um destes") + fim + " (" + s.stream().map(x -> x.substring(0, x.length() - fim.length()).replaceAll("^aparar\\((.*)\\)$", "$1")).collect(Collectors.joining(", ")) + ")";
        return String.join(e ? " e " : " ou ", s);
    }
}
