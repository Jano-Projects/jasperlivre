package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import static jano.jasperlivre.Relatorio.*;

/**
 * Área de desenho: mostra o relatório no tamanho real da folha (retrato ou paisagem),
 * com as seções empilhadas como no Crystal Reports. Seleciona um ou vários elementos
 * (Ctrl/Shift+clique ou arrastando uma área), move, redimensiona, põe elementos dentro
 * de molduras e ajusta a altura das seções.
 * Unidades do JRXML: pontos (1/72 pol). Na tela, 100% = tamanho real (96 dpi).
 */
public class Designer extends JComponent {

    static final int CALHA = 170, PAD = 24;
    static final double MM = 72 / 25.4;
    static final Color SOMBRA = new Color(0, 0, 0, 50), DESTAQUE = new Color(0x2F6FB2),
        GRADE = new Color(0xD5DAE0), MARGEM = new Color(0xF3F5F7), CAMPO_FUNDO = new Color(0xEAF2FC), CAMPO_TEXTO = new Color(0x1F5FA8),
        CONTORNO = new Color(0xB8C2CC), ERRO = new Color(0xD64541);

    private Relatorio rel;
    private Path pastaBase;
    private double zoom = 1.0;
    private boolean previa, grade = true, encaixar = true;
    private String ferramenta = "selecao";
    private final List<Element> sel = new ArrayList<>();
    private Element selBanda;
    private Point mouse;
    private final Map<String, BufferedImage> imagens = new HashMap<>();

    /** Posição de cada faixa, em pontos a partir do topo da folha. */
    private final List<Object[]> posFaixas = new ArrayList<>(); // {Faixa, Integer topo}

    // estado do arrasto
    private int modo; // 0 nada, 1 mover, 2 redimensionar, 3 altura da faixa, 4 seleção por área
    private int alca, oh;
    private final Map<Element, int[]> originais = new HashMap<>();
    private double inicioX, inicioY;
    private Point inicioTela;
    private Rectangle area;
    private boolean alterouNoArrasto, somarSelecao;
    /** Guias de alinhamento mostradas durante o arrasto: {1 = vertical / 0 = horizontal, posição em pontos}. */
    private final List<int[]> guias = new ArrayList<>();

    public Consumer<Designer> aoMudarSelecao = d -> { };
    public Consumer<String> aoMoverMouse = s -> { };
    public Runnable aoTrocarFerramenta = () -> { };
    public Supplier<String> expressaoPadrao = () -> "\"Expressão\"";
    public Consumer<Element> aoAbrirSubrelatorio = el -> { };
    /** Editar a expressão principal de um elemento (o assistente de expressões). */
    public Consumer<Element> aoEditarExpressao = el -> { };
    public DoubleConsumer aoZoom = z -> { };

    public Designer() {
        setFocusable(true);
        setOpaque(true);
        setToolTipText("");
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { pressionar(e); }
            @Override public void mouseDragged(MouseEvent e) { arrastar(e); }
            @Override public void mouseReleased(MouseEvent e) { soltar(e); }
            @Override public void mouseMoved(MouseEvent e) { mover(e); }
            @Override public void mouseExited(MouseEvent e) { mouse = null; aoMoverMouse.accept(""); repaintReguas(); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) { roda(e); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(m);
        teclas();
    }

    // ------------------------------------------------------------------ API

    public void setRelatorio(Relatorio r) { rel = r; dados = null; dadosDosSubs.clear(); sel.clear(); selBanda = null; imagens.clear(); atualizar(); }
    /** Pasta do relatório: as imagens com caminho relativo ("logo.png") são procuradas nela. */
    public void setPastaBase(Path p) { pastaBase = p; dados = null; imagens.clear(); repaint(); }
    public Relatorio relatorio() { return rel; }
    public double zoom() { return zoom; }
    public void setZoom(double z) { zoom = Math.max(0.25, Math.min(4, z)); atualizar(); }
    public boolean isPrevia() { return previa; }
    public void setPrevia(boolean p) { previa = p; if (p) { sel.clear(); selBanda = null; aoMudarSelecao.accept(this); } atualizar(); }
    public boolean isGrade() { return grade; }
    public void setGrade(boolean g) { grade = g; repaint(); }
    public boolean isEncaixar() { return encaixar; }
    public void setEncaixar(boolean e) { encaixar = e; }
    public String ferramenta() { return ferramenta; }
    public void setFerramenta(String f) { ferramenta = f; setCursor(Cursor.getPredefinedCursor(f.equals("selecao") ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR)); aoTrocarFerramenta.run(); }

    /** O elemento de referência (o último selecionado), ou null. */
    public Element selecionado() { limparInvalidos(); return sel.isEmpty() ? null : sel.get(sel.size() - 1); }
    public List<Element> selecionados() { limparInvalidos(); return new ArrayList<>(sel); }
    public Element bandaSelecionada() { return valido(selBanda) ? selBanda : null; }

    public void selecionar(Element el) { sel.clear(); if (el != null) sel.add(el); selBanda = null; aoMudarSelecao.accept(this); repaint(); }
    public void selecionarVarios(List<Element> els) { sel.clear(); sel.addAll(els); selBanda = null; aoMudarSelecao.accept(this); repaint(); }
    public void selecionarBanda(Element b) { selBanda = b; sel.clear(); aoMudarSelecao.accept(this); repaint(); }
    public void selecionarTudo() {
        if (previa) return;
        List<Element> todos = new ArrayList<>();
        for (Object[] a : alvos()) if (((Element) ((Element) a[0]).getParentNode()).getTagName().equals("band")) todos.add((Element) a[0]);
        selecionarVarios(todos);
    }

    /** Rola a folha até o elemento (ou seção) e pisca o contorno. */
    public void mostrar(Element el) {
        if (el == null) return;
        Rectangle r = null;
        if (el.getTagName().equals("band")) {
            int topo = topoDaBanda(el);
            r = new Rectangle(telaX(0), telaY(topo), 10, telaY(topo + altura(el)) - telaY(topo));
        } else {
            Object[] a = alvoDe(el);
            if (a != null) r = retanguloTela(a);
        }
        if (r == null) return;
        r.grow(60, 60);
        scrollRectToVisible(r);
    }

    /** Recalcula posições depois de qualquer alteração no relatório. */
    public void atualizar() {
        limparInvalidos();
        if (dados != null) dados.esquecer();   // os valores podem ter mudado com a alteração
        dadosDosSubs.clear();
        if (!valido(selBanda)) selBanda = null;
        calcularFaixas();
        revalidate();
        repaint();
        repaintReguas();
    }

    private void limparInvalidos() { sel.removeIf(e -> !valido(e)); }

    private boolean valido(Element e) {
        if (e == null || rel == null) return false;
        Node n = e;
        while (n != null && n != rel.raiz()) n = n.getParentNode();
        return n == rel.raiz();
    }

    double escala() { return zoom * 96 / 72; }
    int telaX(double pt) { return (int) Math.round(CALHA + PAD + pt * escala()); }
    int telaY(double pt) { return (int) Math.round(PAD + pt * escala()); }
    double ptX(int x) { return (x - CALHA - PAD) / escala(); }
    double ptY(int y) { return (y - PAD) / escala(); }

    private void calcularFaixas() {
        posFaixas.clear();
        if (rel == null || rel.soXml() != null) return;
        int y = rel.margem("top");
        Object[] fundo = null;
        for (Faixa f : rel.faixas()) {
            if (f.secao.equals("background")) { fundo = new Object[]{f, y}; continue; }
            posFaixas.add(new Object[]{f, y});
            y += altura(f.banda);
        }
        // a faixa de fundo ocupa a área de impressão: mostrada no topo para poder ser editada
        if (fundo != null) {
            int hFundo = altura(((Faixa) fundo[0]).banda);
            for (Object[] p : posFaixas) p[1] = (Integer) p[1] + hFundo;
            fundo[1] = rel.margem("top");
            posFaixas.add(0, fundo);
        }
    }

    public int alturaFolhaPt() {
        if (rel == null) return 842;
        if (previa) return rel.alturaPagina();
        int y = rel.margem("top");
        for (Object[] p : posFaixas) y = Math.max(y, (Integer) p[1] + altura(((Faixa) p[0]).banda));
        return y + rel.margem("bottom");
    }

    @Override public Dimension getPreferredSize() {
        if (rel == null) return new Dimension(800, 600);
        return new Dimension(CALHA + PAD * 2 + (int) (rel.larguraPagina() * escala()), PAD * 2 + (int) (alturaFolhaPt() * escala()));
    }

    // ------------------------------------------------------------------ localização

    private Object[] faixaEm(double y) {
        for (int i = posFaixas.size() - 1; i >= 0; i--) {
            Object[] p = posFaixas.get(i);
            int topo = (Integer) p[1], h = altura(((Faixa) p[0]).banda);
            if (y >= topo && y < topo + Math.max(h, 4)) return p;
        }
        return null;
    }

    private int topoDaBanda(Element banda) {
        for (Object[] p : posFaixas) if (((Faixa) p[0]).banda == banda) return (Integer) p[1];
        return 0;
    }

    /** Alvos clicáveis: {elemento, origemX, origemY} em pontos absolutos da folha. Molduras são percorridas. */
    private List<Object[]> alvos() {
        List<Object[]> l = new ArrayList<>();
        if (rel == null) return l;
        for (Object[] p : posFaixas) coletar(((Faixa) p[0]).banda, rel.margem("left"), (Integer) p[1], l);
        return l;
    }

    private void coletar(Element container, int ox, int oy, List<Object[]> l) {
        for (Element el : elementos(container)) {
            l.add(new Object[]{el, ox, oy});
            if (!celulasDe(el).isEmpty()) {
                Element re = reportElement(el);
                for (Object[] c : celulasDe(el))
                    coletar((Element) c[0], ox + num(re, "x", 0) + (Integer) c[1], oy + num(re, "y", 0) + (Integer) c[2], l);
            }
            if (ehContainer(el)) {
                Element re = reportElement(el);
                coletar(interior(el), ox + num(re, "x", 0), oy + num(re, "y", 0), l);
            }
        }
    }

    private Object[] alvoDe(Element el) {
        for (Object[] a : alvos()) if (a[0] == el) return a;
        return null;
    }

    /** Posição absoluta (pontos) da banda ou moldura que contém o elemento. */
    int[] origem(Element el) {
        Object[] a = alvoDe(el);
        return a == null ? new int[]{0, 0} : new int[]{(Integer) a[1], (Integer) a[2]};
    }

    /** Origem absoluta do interior de um container (banda ou moldura). */
    private int[] origemDoContainer(Element c) {
        if (ehCelula(c)) {
            Element t = tabelaDaCelula(c);
            int[] o = origem(t), p = posicaoDaCelula(c);
            Element re = reportElement(t);
            return new int[]{o[0] + num(re, "x", 0) + p[0], o[1] + num(re, "y", 0) + p[1]};
        }
        c = donoDoInterior(c);
        if (c.getTagName().equals("band")) return new int[]{rel.margem("left"), topoDaBanda(c)};
        int[] o = origem(c);
        Element re = reportElement(c);
        return new int[]{o[0] + num(re, "x", 0), o[1] + num(re, "y", 0)};
    }

    /**
     * Container (moldura mais interna ou banda) num ponto da folha, ignorando um elemento
     * (e o que está dentro dele). Devolve null fora das seções.
     */
    private Element containerEm(double px, double py, Element ignorar) {
        List<Object[]> al = alvos();
        for (int i = al.size() - 1; i >= 0; i--) {
            Element el = (Element) al.get(i)[0];
            if (tipo(el).matches("table|crosstab") && el != ignorar && (ignorar == null || !contem(ignorar, el))) {
                Element re = reportElement(el);
                double tx = (Integer) al.get(i)[1] + num(re, "x", 0), ty = (Integer) al.get(i)[2] + num(re, "y", 0);
                for (Object[] c : celulasDe(el))
                    if (px >= tx + (Integer) c[1] && px < tx + (Integer) c[1] + (Integer) c[3] && py >= ty + (Integer) c[2] && py < ty + (Integer) c[2] + (Integer) c[4])
                        return (Element) c[0];
                continue;
            }
            if (!ehContainer(el) || el == ignorar || (ignorar != null && contem(ignorar, el))) continue;
            Element re = reportElement(el);
            double x = (Integer) al.get(i)[1] + num(re, "x", 0), y = (Integer) al.get(i)[2] + num(re, "y", 0);
            if (px >= x && px < x + num(re, "width", 0) && py >= y && py < y + num(re, "height", 0)) return el;
        }
        Object[] f = faixaEm(py);
        return f == null || ((Faixa) f[0]).secao.equals("background") && faixaEmSemFundo(py) != null ? (f == null ? null : ((Faixa) f[0]).banda) : ((Faixa) f[0]).banda;
    }

    private Object[] faixaEmSemFundo(double y) {
        for (int i = posFaixas.size() - 1; i >= 0; i--) {
            Object[] p = posFaixas.get(i);
            if (((Faixa) p[0]).secao.equals("background")) continue;
            int topo = (Integer) p[1], h = altura(((Faixa) p[0]).banda);
            if (y >= topo && y < topo + Math.max(h, 4)) return p;
        }
        return null;
    }

    private Rectangle retanguloTela(Object[] alvo) {
        Element re = reportElement((Element) alvo[0]);
        double x = (Integer) alvo[1] + num(re, "x", 0), y = (Integer) alvo[2] + num(re, "y", 0);
        int x1 = telaX(x), y1 = telaY(y);
        return new Rectangle(x1, y1, Math.max(telaX(x + num(re, "width", 0)) - x1, 1), Math.max(telaY(y + num(re, "height", 0)) - y1, 1));
    }

    private int alcaEm(Point p) {
        if (sel.size() != 1) return -1;
        Object[] a = alvoDe(sel.get(0));
        if (a == null) return -1;
        Point[] al = alcas(retanguloTela(a));
        for (int i = 0; i < al.length; i++) if (Math.abs(p.x - al[i].x) <= 5 && Math.abs(p.y - al[i].y) <= 5) return i;
        return -1;
    }

    private static Point[] alcas(Rectangle r) {
        int x0 = r.x, x1 = r.x + r.width / 2, x2 = r.x + r.width, y0 = r.y, y1 = r.y + r.height / 2, y2 = r.y + r.height;
        return new Point[]{new Point(x0, y0), new Point(x1, y0), new Point(x2, y0), new Point(x2, y1),
                           new Point(x2, y2), new Point(x1, y2), new Point(x0, y2), new Point(x0, y1)};
    }

    private Object[] bordaDeFaixaEm(Point p) {
        if (p.x > telaX(rel.larguraPagina()) || p.x < CALHA) return null;
        for (Object[] f : posFaixas) {
            int base = telaY((Integer) f[1] + altura(((Faixa) f[0]).banda));
            if (Math.abs(p.y - base) <= 3 && !((Faixa) f[0]).secao.equals("background")) return f;
        }
        return null;
    }

    private int encaixe(double v) { return encaixar ? (int) Math.round(v / 5) * 5 : (int) Math.round(v); }

    // ------------------------------------------------------------------ mouse

    private void pressionar(MouseEvent e) {
        requestFocusInWindow();
        if (rel == null || previa || rel.soXml() != null || !SwingUtilities.isLeftMouseButton(e)) return;
        Point p = e.getPoint();
        double px = ptX(p.x), py = ptY(p.y);
        inicioX = px; inicioY = py; inicioTela = p; alterouNoArrasto = false; modo = 0;
        boolean somar = e.isShiftDown() || e.isControlDown() || e.isMetaDown();

        if (!ferramenta.equals("selecao")) { criarElemento(px, py); return; }

        int a = alcaEm(p);
        if (a >= 0) { modo = 2; alca = a; guardarOriginais(); return; }

        Object[] borda = bordaDeFaixaEm(p);
        if (borda != null && !somar) { modo = 3; selecionarBanda(((Faixa) borda[0]).banda); oh = altura(selBanda); return; }

        List<Object[]> al = alvos();
        for (int i = al.size() - 1; i >= 0; i--) {
            if (!retanguloTela(al.get(i)).contains(p)) continue;
            Element el = (Element) al.get(i)[0];
            if (somar) {
                if (sel.contains(el)) sel.remove(el); else sel.add(el);
                selBanda = null;
                aoMudarSelecao.accept(this);
                repaint();
                if (!sel.contains(el)) return;
            } else if (!sel.contains(el)) {
                selecionar(el);
            } else {
                sel.remove(el); sel.add(el);   // vira a referência
                aoMudarSelecao.accept(this);
            }
            if (e.getClickCount() == 2 && sel.size() == 1) { abrirEdicao(el); return; }
            modo = 1; guardarOriginais(); return;
        }
        if (p.x < CALHA) {
            Object[] f = faixaEm(py);
            if (f != null) selecionarBanda(((Faixa) f[0]).banda);
            return;
        }
        // espaço vazio: seleção por área (ou seleção da seção, se for só um clique)
        modo = 4; somarSelecao = somar; area = new Rectangle(p);
    }

    /** Dois cliques: o que faz sentido para cada tipo de elemento. */
    private void abrirEdicao(Element el) {
        switch (tipo(el)) {
            case "staticText": editarConteudo(el); break;
            case "subreport": aoAbrirSubrelatorio.accept(el); break;
            case "textField": case "image": case "barcode": case "qrcode": aoEditarExpressao.accept(el); break;
            default: break;
        }
    }

    private void guardarOriginais() {
        originais.clear();
        for (Element el : sel) {
            Element re = reportElement(el);
            originais.put(el, new int[]{num(re, "x", 0), num(re, "y", 0), num(re, "width", 0), num(re, "height", 0)});
        }
    }

    private void arrastar(MouseEvent e) {
        if (modo == 0 || rel == null) return;
        mouse = e.getPoint();
        if (modo == 4) {
            area = new Rectangle(Math.min(inicioTela.x, e.getX()), Math.min(inicioTela.y, e.getY()),
                Math.abs(e.getX() - inicioTela.x), Math.abs(e.getY() - inicioTela.y));
            repaint();
            return;
        }
        double dx = ptX(e.getX()) - inicioX, dy = ptY(e.getY()) - inicioY;
        if (!alterouNoArrasto && Math.abs(dx) < 1 && Math.abs(dy) < 1) return;
        if (!alterouNoArrasto) { rel.antesDeAlterar(null); alterouNoArrasto = true; }

        if (modo == 3) {
            int h = Math.max(alturaMinima(selBanda), encaixe(oh + dy));
            selBanda.setAttribute("height", "" + h);
            calcularFaixas(); revalidate();
        } else if (modo == 1) {
            int ix = encaixe(dx), iy = encaixe(dy);
            guias.clear();
            if (!e.isAltDown()) { int[] g = guiar(dx, dy); if (g[0] != Integer.MIN_VALUE) ix = g[0]; if (g[1] != Integer.MIN_VALUE) iy = g[1]; }
            for (Element el : sel) {
                int[] o = originais.get(el);
                if (o == null) continue;
                Element re = reportElement(el);
                boolean naBanda = ((Element) el.getParentNode()).getTagName().equals("band");
                int limite = naBanda ? rel.larguraColuna() : Integer.MAX_VALUE;
                int x = Math.max(0, Math.min(o[0] + ix, limite - o[2]));
                int y = o[1] + iy;
                if (sel.size() > 1 || !naBanda) y = Math.max(0, y);
                re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
            }
        } else {
            Element el = sel.get(0);
            int[] o = originais.get(el);
            Element re = reportElement(el);
            boolean naBanda = ((Element) el.getParentNode()).getTagName().equals("band");
            int limiteX = naBanda ? rel.larguraColuna() : Integer.MAX_VALUE;
            int x = o[0], y = o[1], w = o[2], h = o[3], ix = encaixe(dx), iy = encaixe(dy);
            if (alca == 0 || alca == 6 || alca == 7) { x = Math.max(0, Math.min(o[0] + ix, o[0] + o[2] - 1)); w = o[0] + o[2] - x; }
            if (alca == 2 || alca == 3 || alca == 4) w = Math.max(1, Math.min(o[2] + ix, limiteX - o[0]));
            if (alca == 0 || alca == 1 || alca == 2) { y = Math.max(0, Math.min(o[1] + iy, o[1] + o[3] - 1)); h = o[1] + o[3] - y; }
            if (alca == 4 || alca == 5 || alca == 6) h = Math.max(el.getTagName().equals("line") ? 0 : 1, o[3] + iy);
            re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
            re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
        }
        aoMoverMouse.accept(posicao(e.getPoint()));
        repaint(); repaintReguas();
    }

    private void soltar(MouseEvent e) {
        if (modo == 4) {
            if (area != null && (area.width > 3 || area.height > 3)) {
                List<Element> dentro = new ArrayList<>();
                for (Object[] a : alvos()) if (area.intersects(retanguloTela(a))) dentro.add((Element) a[0]);
                // dentro de uma moldura selecionada inteira, basta a moldura
                dentro.removeIf(el -> dentro.stream().anyMatch(o -> o != el && contem(o, el)));
                List<Element> nova = new ArrayList<>(somarSelecao ? sel : List.of());
                for (Element el : dentro) if (!nova.contains(el)) nova.add(el);
                selecionarVarios(nova);
            } else if (!somarSelecao) {
                Object[] f = faixaEm(inicioY);
                if (f != null) selecionarBanda(((Faixa) f[0]).banda); else selecionar(null);
            }
            area = null; modo = 0; repaint();
            return;
        }
        guias.clear();
        if (alterouNoArrasto && rel != null) {
            if (modo == 1 && sel.size() == 1) reposicionar(sel.get(0));
            else for (Element el : sel) {
                Element re = reportElement(el);
                if (num(re, "y", 0) < 0) re.setAttribute("y", "0");
                if (modo != 1) sincronizarLista(el);
                ajustarContainers((Element) el.getParentNode());
            }
            rel.alterado();
        }
        modo = 0; alterouNoArrasto = false;
    }

    /**
     * Guias: encosta a seleção nas bordas e no centro dos outros elementos (e nas margens) quando
     * passa perto. Devolve o deslocamento {dx, dy} já encaixado, ou MIN_VALUE onde não encaixou.
     */
    private int[] guiar(double dx, double dy) {
        int[] r = {Integer.MIN_VALUE, Integer.MIN_VALUE};
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        Element banda = null;
        for (Element el : sel) {
            int[] o = originais.get(el), og = origem(el);
            if (o == null) continue;
            x0 = Math.min(x0, og[0] + o[0]); y0 = Math.min(y0, og[1] + o[1]);
            x1 = Math.max(x1, og[0] + o[0] + o[2]); y1 = Math.max(y1, og[1] + o[1] + o[3]);
            for (Node n = el.getParentNode(); n instanceof Element; n = n.getParentNode())
                if (((Element) n).getTagName().equals("band")) { banda = (Element) n; break; }
        }
        if (x0 == Double.MAX_VALUE) return r;
        double tol = 5 / escala();
        List<Double> xs = new ArrayList<>(), ys = new ArrayList<>();
        int esq = rel.margem("left");
        xs.add((double) esq); xs.add((double) esq + rel.larguraColuna()); xs.add(esq + rel.larguraColuna() / 2.0);
        int topoBanda = banda == null ? -1 : topoDaBanda(banda), baseBanda = banda == null ? -1 : topoBanda + altura(banda);
        if (banda != null) { ys.add((double) topoBanda); ys.add((double) baseBanda); }
        for (Object[] a : alvos()) {
            Element el = (Element) a[0];
            if (sel.contains(el) || sel.stream().anyMatch(s -> contem(s, el))) continue;
            Element re = reportElement(el);
            double ax = (Integer) a[1] + num(re, "x", 0), ay = (Integer) a[2] + num(re, "y", 0), w = num(re, "width", 0), h = num(re, "height", 0);
            xs.add(ax); xs.add(ax + w); xs.add(ax + w / 2);
            if (banda != null && ay >= topoBanda && ay <= baseBanda) { ys.add(ay); ys.add(ay + h); ys.add(ay + h / 2); }
        }
        double[] bordasX = {x0 + dx, (x0 + x1) / 2 + dx, x1 + dx}, bordasY = {y0 + dy, (y0 + y1) / 2 + dy, y1 + dy};
        double melhor = tol + 1;
        for (double c : xs) for (int i = 0; i < 3; i++) {
            double d = Math.abs(c - bordasX[i]);
            if (d < melhor) { melhor = d; r[0] = (int) Math.round(dx + c - bordasX[i]); guias.removeIf(g -> g[0] == 1); guias.add(new int[]{1, (int) Math.round(c)}); }
        }
        melhor = tol + 1;
        for (double c : ys) for (int i = 0; i < 3; i++) {
            double d = Math.abs(c - bordasY[i]);
            if (d < melhor) { melhor = d; r[1] = (int) Math.round(dy + c - bordasY[i]); guias.removeIf(g -> g[0] == 0); guias.add(new int[]{0, (int) Math.round(c)}); }
        }
        return r;
    }

    /** Depois de mover um elemento: ele passa para a moldura ou seção onde o centro dele caiu. */
    private void reposicionar(Element el) {
        Element pai = (Element) el.getParentNode();
        int[] o = origem(el);
        Element re = reportElement(el);
        int ax = o[0] + num(re, "x", 0), ay = o[1] + num(re, "y", 0);
        double cx = ax + num(re, "width", 0) / 2.0, cy = ay + num(re, "height", 0) / 2.0;
        Element destino = el.getTagName().equals("break") ? bandaEm(cy) : containerEm(cx, cy, el);
        if (destino != null && interior(destino) != pai) {
            int[] od = origemDoContainer(destino);
            rel.moverPara(el, destino, encaixe(ax - od[0]), encaixe(ay - od[1]));
        } else {
            if (num(re, "y", 0) < 0) re.setAttribute("y", "0");
            ajustarContainers(pai);
        }
    }

    private Element bandaEm(double py) { Object[] f = faixaEmSemFundo(py); return f == null ? null : ((Faixa) f[0]).banda; }

    private void mover(MouseEvent e) {
        mouse = e.getPoint();
        if (rel == null) return;
        aoMoverMouse.accept(posicao(e.getPoint()));
        repaintReguas();
        if (previa || !ferramenta.equals("selecao")) return;
        int a = alcaEm(e.getPoint());
        int[] cursores = {Cursor.NW_RESIZE_CURSOR, Cursor.N_RESIZE_CURSOR, Cursor.NE_RESIZE_CURSOR, Cursor.E_RESIZE_CURSOR,
                          Cursor.SE_RESIZE_CURSOR, Cursor.S_RESIZE_CURSOR, Cursor.SW_RESIZE_CURSOR, Cursor.W_RESIZE_CURSOR};
        if (a >= 0) setCursor(Cursor.getPredefinedCursor(cursores[a]));
        else if (bordaDeFaixaEm(e.getPoint()) != null) setCursor(Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR));
        else setCursor(Cursor.getDefaultCursor());
    }

    /** Ctrl + roda do mouse: zoom. Sem Ctrl, a rolagem normal da área. */
    private void roda(MouseWheelEvent e) {
        if (e.isControlDown() || e.isMetaDown()) {
            aoZoom.accept(e.getWheelRotation() < 0 ? zoom * 1.1 : zoom / 1.1);
            return;
        }
        JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
        if (sp != null) sp.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, sp));
    }

    private String posicao(Point p) {
        double x = ptX(p.x) / MM / 10, y = ptY(p.y) / MM / 10;
        if (x < 0 || y < 0) return "";
        Object[] f = faixaEm(ptY(p.y));
        return String.format("x %.1f cm · y %.1f cm%s", x, y, f == null ? "" : " · " + ((Faixa) f[0]).rotulo);
    }

    @Override public String getToolTipText(MouseEvent e) {
        if (rel == null || previa) return null;
        if (e.getX() < CALHA) {
            Object[] f = faixaEm(ptY(e.getY()));
            return f == null ? null : "<html><b>" + ((Faixa) f[0]).rotulo + "</b><br>" + dicaSecao(((Faixa) f[0]).secao) + "</html>";
        }
        return null;
    }

    static String dicaSecao(String s) {
        switch (s) {
            case "title": return "Impresso uma vez, no início do relatório.";
            case "pageHeader": return "Impresso no topo de cada página.";
            case "columnHeader": return "Títulos das colunas, no topo de cada página.";
            case "detail": return "Repetido uma vez para cada linha de dados.";
            case "columnFooter": return "Impresso no fim de cada coluna/página.";
            case "pageFooter": return "Impresso no rodapé de cada página.";
            case "lastPageFooter": return "Substitui o rodapé na última página.";
            case "summary": return "Impresso uma vez, no fim do relatório (totais).";
            case "noData": return "Impresso quando a consulta não retorna dados.";
            case "background": return "Fica atrás de todo o conteúdo de cada página.";
            case "groupHeader": return "Impresso sempre que o valor do grupo muda (início).";
            case "groupFooter": return "Impresso sempre que o valor do grupo muda (fim, subtotais).";
            default: return "";
        }
    }

    // ------------------------------------------------------------------ criar elementos

    /** Tamanho inicial (pontos) e conteúdo de cada ferramenta. */
    private Object[] modelo(String f) {
        switch (f) {
            case "texto": return new Object[]{"staticText", 120, 20, "Texto"};
            case "campo": return new Object[]{"textField", 120, 20, expressaoPadrao.get()};
            case "linha": return new Object[]{"line", 150, 1, null};
            case "retangulo": return new Object[]{"rectangle", 150, 40, null};
            case "elipse": return new Object[]{"ellipse", 80, 40, null};
            case "imagem": return new Object[]{"image", 100, 60, "\"logo.png\""};
            case "moldura": return new Object[]{"frame", 220, 60, null};
            case "lista": return new Object[]{"list", 300, 20, null};
            case "tabela": return new Object[]{"table", 400, 38, null};
            case "cruzada": return new Object[]{"crosstab", 250, 60, null};
            case "grafico": return new Object[]{"barChart", 260, 160, null};
            case "subrelatorio": return new Object[]{"subreport", 300, 50, "\"subrelatorio.jasper\""};
            case "quebra": return new Object[]{"break", 0, 1, null};
            case "codigobarras": return new Object[]{"barcode", 220, 40, "\"35261100000000000000550010000000011000000010\""};
            case "qrcode": return new Object[]{"qrcode", 72, 72, "\"https://www.exemplo.com.br\""};
            default: return null;
        }
    }

    /** Ferramentas que criam elementos que o editor ainda não sabe gravar no formato do JasperReports 7. */
    public static final java.util.Set<String> SO_FORMATO_6 = java.util.Set.of("lista", "tabela", "cruzada", "grafico", "codigobarras", "qrcode");

    private void criarElemento(double px, double py) {
        if (rel.formato7() && SO_FORMATO_6.contains(ferramenta)) { Toolkit.getDefaultToolkit().beep(); setFerramenta("selecao"); return; }
        Object[] m = modelo(ferramenta);
        boolean quebra = ferramenta.equals("quebra");
        Element container = quebra ? bandaEm(py) : containerEm(px, py, null);
        if (m == null || container == null || px < 0 || px > rel.larguraPagina()) { Toolkit.getDefaultToolkit().beep(); return; }
        int[] o = origemDoContainer(container);
        boolean naBanda = container.getTagName().equals("band");
        int largura = naBanda ? rel.larguraColuna() : ehCelula(container) ? tamanhoDaCelula(container)[0]
            : num(reportElement(container), "width", 100);
        int x = quebra ? 0 : Math.max(0, Math.min(encaixe(px - o[0]), largura - 10));
        int y = Math.max(0, encaixe(py - o[1]));
        int w = quebra ? rel.larguraColuna() : Math.max(10, Math.min((Integer) m[1], largura - x));
        String conteudo = (String) m[3];
        if (ferramenta.equals("campo") && conteudo != null) {
            // dentro de lista, o campo é do conjunto de dados dela: troca por um que exista lá
            Element ds = datasetDe(interior(container));
            java.util.regex.Matcher mf = java.util.regex.Pattern.compile("\\$F\\{([^}]*)\\}").matcher(conteudo);
            if (ds != null && mf.find() && !existe(ds, "field", mf.group(1)))
                conteudo = filhos(ds, "field").isEmpty() ? "\"Texto\"" : "$F{" + filhos(ds, "field").get(0).getAttribute("name") + "}";
        }
        Element novo = rel.novoElemento(container, (String) m[0], x, y, w, (Integer) m[2], conteudo);
        setFerramenta("selecao");
        selecionar(novo);
    }

    public void editarConteudo(Element el) {
        if (!el.getTagName().equals("staticText")) { aoEditarExpressao.accept(el); return; }
        JTextArea ta = new JTextArea(conteudo(el), 5, 40);
        ta.setLineWrap(true);
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(new JLabel(markup(el).equals("none") ? "Texto que será impresso:"
            : "<html>Texto que será impresso (formatação <b>" + markup(el) + "</b>: use &lt;b&gt;, &lt;i&gt;, &lt;br&gt;…):</html>"), BorderLayout.NORTH);
        p.add(new JScrollPane(ta));
        SwingUtilities.invokeLater(ta::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(this, p, "Editar texto", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) rel.definirConteudo(el, ta.getText());
    }

    // ------------------------------------------------------------------ alinhar, copiar e colar

    public void alinhar(String modoAlinhar) {
        if (rel == null || sel.isEmpty()) return;
        rel.alinhar(selecionados(), modoAlinhar, this::origem);
    }

    /** Texto para a área de transferência com os elementos selecionados, ou null. */
    public String copiar() { return rel == null || sel.isEmpty() ? null : rel.paraTransferencia(selecionados()); }

    /** Cola os elementos: na seção selecionada, ou na seção/moldura do elemento selecionado, ou no Detalhe. */
    public List<Element> colar(String texto) throws Exception {
        if (rel == null || previa || !Relatorio.ehTransferencia(texto)) return List.of();
        Element destino = bandaSelecionada();
        if (destino == null && selecionado() != null) destino = (Element) selecionado().getParentNode();
        if (destino == null) destino = rel.bandaDaSecao("detail");
        if (destino == null && !rel.faixas().isEmpty()) destino = rel.faixas().get(0).banda;
        if (destino == null) return List.of();
        List<Element> novos = rel.colar(texto, destino, 10, 10);
        selecionarVarios(novos);
        return novos;
    }

    public void excluirSelecionados() {
        List<Element> l = selecionados();
        if (l.isEmpty()) return;
        rel.antesDeAlterar(null);
        for (Element el : l) {
            Node pai = el.getParentNode();
            if (pai != null) pai.removeChild(el);
        }
        sel.clear();
        rel.alterado();
        aoMudarSelecao.accept(this);
    }

    public void duplicarSelecionados() {
        List<Element> l = selecionados(), novos = new ArrayList<>();
        if (l.isEmpty()) return;
        String t = rel.paraTransferencia(l);
        try {
            Element destino = (Element) l.get(l.size() - 1).getParentNode();
            novos.addAll(rel.colar(t, destino, 10, 10));
        } catch (Exception e) { return; }
        selecionarVarios(novos);
    }

    // ------------------------------------------------------------------ teclado

    private void teclas() {
        acao("ESCAPE", () -> { if (!ferramenta.equals("selecao")) setFerramenta("selecao"); else selecionar(null); });
        for (int passo : new int[]{1, 10}) {
            String mod = passo == 10 ? "shift " : "";
            acao(mod + "LEFT", () -> deslocar(-passo, 0));
            acao(mod + "RIGHT", () -> deslocar(passo, 0));
            acao(mod + "UP", () -> deslocar(0, -passo));
            acao(mod + "DOWN", () -> deslocar(0, passo));
        }
    }

    private void acao(String tecla, Runnable r) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(tecla), tecla);
        getActionMap().put(tecla, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    private void deslocar(int dx, int dy) {
        if (sel.isEmpty() || previa) return;
        rel.antesDeAlterar("teclado");
        for (Element el : selecionados()) {
            Element re = reportElement(el);
            boolean naBanda = ((Element) el.getParentNode()).getTagName().equals("band");
            int x = Math.max(0, num(re, "x", 0) + dx), y = Math.max(0, num(re, "y", 0) + dy);
            if (naBanda) x = Math.min(x, Math.max(0, rel.larguraColuna() - num(re, "width", 0)));
            re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
            ajustarContainers((Element) el.getParentNode());
        }
        rel.alterado();
    }

    // ------------------------------------------------------------------ desenho

    private void repaintReguas() {
        JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
        if (sp != null) {
            if (sp.getColumnHeader() != null) sp.getColumnHeader().repaint();
            if (sp.getRowHeader() != null) sp.getRowHeader().repaint();
        }
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(Tema.fundoDaFolha());
        g.fillRect(0, 0, getWidth(), getHeight());
        if (rel == null) { g.dispose(); return; }
        if (rel.soXml() != null) { avisoFormato7(g); g.dispose(); return; }

        int fx = telaX(0), fy = telaY(0), fw = telaX(rel.larguraPagina()) - fx, fh = telaY(alturaFolhaPt()) - fy;
        for (int i = 1; i <= 4; i++) { g.setColor(new Color(0, 0, 0, 14)); g.fillRoundRect(fx - i + 3, fy - i + 4, fw + 2 * i, fh + 2 * i, 6, 6); }
        g.setColor(Color.WHITE); g.fillRect(fx, fy, fw, fh);
        g.setColor(MARGEM);
        int ml = telaX(rel.margem("left")) - fx, mr = fx + fw - telaX(rel.larguraPagina() - rel.margem("right"));
        g.fillRect(fx, fy, ml, fh); g.fillRect(fx + fw - mr, fy, mr, fh);
        g.fillRect(fx, fy, fw, telaY(rel.margem("top")) - fy);
        g.fillRect(fx, fy + fh - (int) (rel.margem("bottom") * escala()), fw, (int) (rel.margem("bottom") * escala()));

        if (previa) desenharPrevia(g); else desenharDesign(g);

        g.setColor(new Color(0x9AA5B1)); g.drawRect(fx, fy, fw, fh);
        if (area != null) {
            g.setColor(new Color(0x2F, 0x6F, 0xB2, 40)); g.fill(area);
            g.setColor(DESTAQUE); g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{4, 3}, 0)); g.draw(area);
        }
        g.dispose();
    }

    private void desenharDesign(Graphics2D g) {
        int esq = rel.margem("left"), larg = rel.larguraColuna();
        boolean alterna = false;
        for (Object[] p : posFaixas) {
            Faixa f = (Faixa) p[0];
            int topo = (Integer) p[1], h = altura(f.banda);
            int x = telaX(esq), y = telaY(topo), w = telaX(esq + larg) - x, ht = telaY(topo + h) - y;
            g.setColor(alterna ? new Color(0xFBFCFE) : Color.WHITE); alterna = !alterna;
            if (f.banda == selBanda) g.setColor(new Color(0xEEF4FB));
            g.fillRect(x, y, w, ht);
            if (grade && zoom >= 0.75) {
                g.setColor(GRADE);
                for (int gy = 0; gy <= h; gy += 10) for (int gx = 0; gx <= larg; gx += 10) g.fillRect(telaX(esq + gx), telaY(topo + gy), 1, 1);
            }
            // rótulo da seção na calha
            boolean selec = f.banda == selBanda;
            int hr = Math.max(ht - 2, 4);
            g.setColor(selec ? DESTAQUE : corSecao(f.secao));
            g.fillRoundRect(6, y + 1, CALHA - 12, hr, 8, 8);
            g.setColor(Color.WHITE);
            Shape clip = g.getClip();
            g.clipRect(6, y + 1, CALHA - 14, hr);
            float tamFonte = hr >= 16 ? 11.5f : Math.max(7f, hr - 3f);
            g.setFont(getFont().deriveFont(Font.BOLD, tamFonte));
            g.drawString(f.rotulo, 14, y + 1 + Math.min(14, (int) (hr / 2 + tamFonte / 2.6)));
            g.setFont(getFont().deriveFont(10.5f));
            if (hr >= 28) g.drawString(String.format("altura %.1f mm", h / MM), 14, y + 27);
            g.setClip(clip);
            g.setColor(new Color(0xA9B4C0));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{4, 3}, 0));
            g.drawLine(telaX(0), y + ht, telaX(rel.larguraPagina()), y + ht);
            g.setStroke(new BasicStroke(1f));
        }
        g.setColor(new Color(0x9DC3E6));
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{2, 3}, 0));
        g.drawLine(telaX(esq), telaY(0), telaX(esq), telaY(alturaFolhaPt()));
        g.drawLine(telaX(esq + larg), telaY(0), telaX(esq + larg), telaY(alturaFolhaPt()));
        g.setStroke(new BasicStroke(1f));

        for (Object[] a : alvos()) {
            Element el = (Element) a[0];
            Rectangle r = retanguloTela(a);
            desenharElemento(g, el, r, false, 1);
            if (((Element) el.getParentNode()).getTagName().equals("band")
                && num(reportElement(el), "x", 0) + num(reportElement(el), "width", 0) > larg) {
                g.setColor(ERRO);
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{4, 2}, 0));
                g.draw(r);
                g.setStroke(new BasicStroke(1f));
            }
        }
        if (!guias.isEmpty()) {
            g.setColor(new Color(0xE0338A));
            for (int[] gu : guias)
                if (gu[0] == 1) g.drawLine(telaX(gu[1]), telaY(0), telaX(gu[1]), telaY(alturaFolhaPt()));
                else g.drawLine(telaX(0), telaY(gu[1]), telaX(rel.larguraPagina()), telaY(gu[1]));
        }
        List<Element> s = selecionados();
        for (Element el : s) {
            Object[] a = alvoDe(el);
            if (a == null) continue;
            Rectangle r = retanguloTela(a);
            boolean ref = el == s.get(s.size() - 1);
            g.setColor(DESTAQUE);
            g.setStroke(new BasicStroke(ref ? 2f : 1.2f));
            g.drawRect(r.x - 1, r.y - 1, r.width + 2, r.height + 2);
            if (s.size() == 1) for (Point p : alcas(r)) {
                g.setColor(Color.WHITE); g.fillRect(p.x - 3, p.y - 3, 7, 7);
                g.setColor(DESTAQUE); g.drawRect(p.x - 3, p.y - 3, 7, 7);
            }
            g.setStroke(new BasicStroke(1f));
        }
    }

    static Color corSecao(String s) {
        switch (s) {
            case "title": case "summary": return new Color(0x5B6B7F);
            case "pageHeader": case "pageFooter": case "lastPageFooter": return new Color(0x6C7A89);
            case "columnHeader": case "columnFooter": return new Color(0x7C8A99);
            case "detail": return new Color(0x3E7D5A);
            case "groupHeader": case "groupFooter": return new Color(0x8A6D3B);
            default: return new Color(0x95A1AD);
        }
    }

    // ------------------------------------------------------------------ prévia da página

    private Avaliador dados;
    private final Map<Document, Avaliador> dadosDosSubs = new HashMap<>();
    private boolean continua;

    /** De onde vêm os valores da prévia: exemplo, ou o CSV e os parâmetros escolhidos na prévia real. */
    public void setDadosDaPrevia(Avaliador a) { dados = a; repaint(); }
    public String origemDosDados() { return dados != null && dados.usaCsv() ? "os dados do CSV" : "dados de exemplo"; }

    /** O avaliador do relatório a que o elemento pertence (este ou um sub-relatório desenhado dentro dele). */
    private Avaliador dadosDe(Element el) {
        if (dados == null) dados = new Avaliador(rel, null, null, pastaBase);
        return dadosDosSubs.getOrDefault(el.getOwnerDocument(), dados);
    }

    private String textoImpresso(Element el, int linha) { return previa ? dadosDe(el).texto(el, linha) : textoPrevia(el, linha); }

    /** Um elemento que será impresso, já na posição em que sai: {elemento, y, altura}. */
    private record Impresso(Element el, int y, int altura) { }
    /** O que sobra de uma seção (ou moldura) depois do "Imprimir quando" e das linhas vazias removidas. */
    private record Disposicao(List<Impresso> itens, int altura) { }

    private Disposicao dispor(Element container, int altura, int linha) {
        List<Impresso> visiveis = new ArrayList<>();
        List<int[]> vazios = new ArrayList<>();
        for (Element el : elementos(container)) {
            Element re = reportElement(el);
            int y = num(re, "y", 0), h = num(re, "height", 0);
            boolean remover = "true".equals(re.getAttribute("isRemoveLineWhenBlank"));
            boolean sai = dadosDe(el).imprime(imprimirQuando(el), el, linha)
                && !(remover && tipo(el).equals("textField") && textoImpresso(el, linha).isEmpty());
            if (sai) visiveis.add(new Impresso(el, y, h));
            else if (remover && h > 0) vazios.add(new int[]{y, y + h});
        }
        // só some a faixa em que nada mais é impresso (a regra do JasperReports)
        vazios.removeIf(v -> visiveis.stream().anyMatch(i -> i.y < v[1] && i.y + i.altura > v[0]));
        vazios.sort(Comparator.comparingInt(v -> v[0]));
        List<int[]> faixas = new ArrayList<>();
        for (int[] v : vazios) {
            int[] u = faixas.isEmpty() ? null : faixas.get(faixas.size() - 1);
            if (u != null && v[0] <= u[1]) u[1] = Math.max(u[1], v[1]); else faixas.add(v);
        }
        if (faixas.isEmpty()) return new Disposicao(visiveis, altura);
        List<Impresso> l = new ArrayList<>();
        for (Impresso i : visiveis) l.add(new Impresso(i.el, i.y - acima(faixas, i.y), i.altura));
        return new Disposicao(l, Math.max(0, altura - acima(faixas, Integer.MAX_VALUE)));
    }

    private static int acima(List<int[]> faixas, int y) {
        int t = 0;
        for (int[] f : faixas) if (f[1] <= y) t += f[1] - f[0];
        return t;
    }

    /** A seção como sai impressa na linha, ou null se a condição dela não deixa imprimir. */
    private Disposicao disporBanda(Element banda, int linha) {
        if (banda == null) return null;
        Element q = filho(banda, "printWhenExpression");
        if (q != null && !dadosDe(banda).imprime(q.getTextContent().trim(), banda, linha)) return null;
        return dispor(banda, altura(banda), linha);
    }

    private static int alturaDe(Disposicao d) { return d == null ? 0 : d.altura; }

    /**
     * Esboço de uma página: valores de exemplo (ou do CSV), "Imprimir quando", linhas vazias removidas e o detalhe
     * repetido. O que depende do JasperReports (texto que estica, quebra de página, totais por grupo) só a prévia real mostra.
     */
    private void desenharPrevia(Graphics2D g) {
        int esq = rel.margem("left"), topo = rel.margem("top"), fim = rel.alturaPagina() - rel.margem("bottom");
        continua = false;
        List<Element> detalhes = new ArrayList<>(), cabGrupos = new ArrayList<>(), rodGrupos = new ArrayList<>();
        for (Faixa f : rel.faixas()) {
            if (f.secao.equals("detail")) detalhes.add(f.banda);
            if (f.secao.equals("groupHeader")) cabGrupos.add(f.banda);
            if (f.secao.equals("groupFooter")) rodGrupos.add(f.banda);
        }
        Shape clip = g.getClip();
        g.clipRect(telaX(0), telaY(0), telaX(rel.larguraPagina()) - telaX(0), telaY(rel.alturaPagina()) - telaY(0));
        desenharBanda(g, disporBanda(rel.bandaDaSecao("background"), 1), esq, topo, 1);
        int y = topo;
        for (String s : new String[]{"title", "pageHeader", "columnHeader"}) y = desenharBanda(g, disporBanda(rel.bandaDaSecao(s), 1), esq, y, 1);
        Disposicao rodCol = disporBanda(rel.bandaDaSecao("columnFooter"), 1), rodPag = disporBanda(rel.bandaDaSecao("pageFooter"), 1);
        int limite = fim - alturaDe(rodPag) - alturaDe(rodCol);

        Shape corpo = g.getClip();
        g.clipRect(telaX(0), telaY(0), telaX(rel.larguraPagina()) - telaX(0), Math.max(0, telaY(limite) - telaY(0)));
        for (Element b : cabGrupos) y = desenharBanda(g, disporBanda(b, 1), esq, y, 1);
        if (y > limite) continua = true;
        // com dados de exemplo, o detalhe enche a página mas deixa lugar para os totais do fim
        int reserva = 0;
        for (Element b : rodGrupos) reserva += alturaDe(disporBanda(b, 1));
        reserva += alturaDe(disporBanda(rel.bandaDaSecao("summary"), 1));
        int total = Math.min(dadosDe(rel.raiz()).linhas(), 200), linha = 0;
        boolean csv = dadosDe(rel.raiz()).usaCsv();
        while (!detalhes.isEmpty() && linha < total) {
            List<Disposicao> ds = new ArrayList<>();
            int h = 0;
            for (Element b : detalhes) { Disposicao d = disporBanda(b, linha + 1); ds.add(d); h += alturaDe(d); }
            if (y + h > limite) { if (csv || linha == 0) continua = true; break; }
            if (!csv && linha > 0 && y + h > limite - reserva) break;
            linha++;
            for (Disposicao d : ds) y = desenharBanda(g, d, esq, y, linha);
            if (h == 0 && !csv) break;   // nada a repetir
        }
        int ultima = Math.max(1, linha);
        List<Element> finais = new ArrayList<>(rodGrupos);
        finais.add(rel.bandaDaSecao("summary"));
        for (Element b : finais) {
            Disposicao d = disporBanda(b, ultima);
            if (continua || y + alturaDe(d) > limite) { if (alturaDe(d) > 0) continua = true; break; }
            y = desenharBanda(g, d, esq, y, ultima);
        }
        g.setClip(corpo);
        // o rodapé da coluna fica no fim dela, a não ser que o relatório peça que ele suba
        desenharBanda(g, rodCol, esq, "true".equals(rel.raiz().getAttribute("isFloatColumnFooter")) ? Math.min(y, limite) : limite, ultima);
        desenharBanda(g, rodPag, esq, fim - alturaDe(rodPag), ultima);
        g.setClip(clip);

        g.setColor(Tema.textoSecundario());
        int ty = telaY(0) + 16;
        g.setFont(getFont().deriveFont(Font.BOLD, 12f));
        g.drawString("Esboço da página", 10, ty);
        g.setFont(getFont().deriveFont(11f));
        List<String> notas = new ArrayList<>(List.of(dadosDe(rel.raiz()).usaCsv() ? "dados do CSV" : "dados de exemplo",
            (rel.paisagem() ? "Paisagem" : "Retrato") + String.format(" · %.0f × %.0f mm", rel.larguraPagina() / MM, rel.alturaPagina() / MM), "",
            "Para o resultado real,", "do JasperReports: F6"));
        if (continua) notas.addAll(List.of("", "O restante vai para", "a próxima página."));
        for (String n : notas) { ty += 16; g.drawString(n, 10, ty); }
    }

    /** Desenha a seção em y e devolve onde ela termina. */
    private int desenharBanda(Graphics2D g, Disposicao d, int ox, int oy, int linha) {
        if (d == null) return oy;
        for (Impresso i : d.itens) desenharRecursivo(g, i, ox, oy, linha);
        return oy + d.altura;
    }

    private void desenharRecursivo(Graphics2D g, Impresso i, int ox, int oy, int linha) {
        Element el = i.el, re = reportElement(el);
        int x = ox + num(re, "x", 0), y = oy + i.y, w = num(re, "width", 0), h = i.altura;
        Disposicao dentro = ehContainer(el) ? dispor(interior(el), h, linha) : null;
        if (dentro != null) h = dentro.altura;
        desenharElemento(g, el, new Rectangle(telaX(x), telaY(y), telaX(x + w) - telaX(x), telaY(y + h) - telaY(y)), true, linha);
        if (dentro != null) for (Impresso c : dentro.itens) desenharRecursivo(g, c, x, y, linha);
        for (Object[] c : celulasDe(el))
            for (Impresso f : dispor((Element) c[0], (Integer) c[4], linha).itens) desenharRecursivo(g, f, x + (Integer) c[1], y + (Integer) c[2], linha);
    }

    private static Color cor(String s, Color padrao) {
        try { return s == null || s.isEmpty() ? padrao : Color.decode(s); } catch (Exception e) { return padrao; }
    }

    private static Element caneta(Element el) { return filho(filho(el, "graphicElement"), "pen"); }

    private static float espessura(Element el) {
        Element ge = filho(el, "graphicElement"), pen = caneta(el);
        String v = pen == null ? "" : pen.getAttribute("lineWidth");
        if (v.isEmpty() && ge != null) switch (ge.getAttribute("pen")) {   // forma antiga
            case "None": return 0f;
            case "Thin": return 0.5f;
            case "2Point": return 2f;
            case "4Point": return 4f;
            default:
        }
        try { return v.isEmpty() ? 1f : Float.parseFloat(v); } catch (NumberFormatException e) { return 1f; }
    }

    /** Traço da caneta (contínuo, tracejado ou pontilhado) na escala da tela. */
    private static BasicStroke traco(float largura, String estilo, float esc) {
        float w = Math.max(0.5f, largura * esc);
        float[] t = "Dashed".equals(estilo) ? new float[]{5 * esc, 3 * esc} : "Dotted".equals(estilo) ? new float[]{w, w} : null;
        return t == null ? new BasicStroke(w) : new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, t, 0);
    }

    private static String estiloDaCaneta(Element el) {
        Element pen = caneta(el), ge = filho(el, "graphicElement");
        return pen != null ? pen.getAttribute("lineStyle") : ge != null ? ge.getAttribute("pen") : "";
    }

    /** Um atributo da borda de um lado: o do lado, senão o geral (pen), na caixa do elemento e depois nos estilos. */
    private static String borda(Element el, String lado, String attr) {
        List<Element> donos = new ArrayList<>(List.of(el));
        donos.addAll(estilosDe(el));
        for (Element d : donos) {
            Element box = filho(d, "box");
            for (String p : new String[]{lado + "Pen", "pen"}) {
                Element pen = filho(box, p);
                if (pen != null && !pen.getAttribute(attr).isEmpty()) return pen.getAttribute(attr);
            }
        }
        return "";
    }

    /** As bordas, lado a lado: um relatório pode ter só a linha de baixo, ou só a da direita. */
    private static void desenharBordas(Graphics2D g, Element el, Rectangle r, Color frente, float esc) {
        int x2 = r.x + r.width, y2 = r.y + r.height;
        Object[][] lados = {{"top", r.x, r.y, x2, r.y}, {"left", r.x, r.y, r.x, y2}, {"bottom", r.x, y2, x2, y2}, {"right", x2, r.y, x2, y2}};
        for (Object[] l : lados) {
            String lado = (String) l[0];
            float w;
            try { w = Float.parseFloat(borda(el, lado, "lineWidth")); } catch (NumberFormatException semBorda) { continue; }
            if (w <= 0) continue;
            g.setColor(cor(borda(el, lado, "lineColor"), frente));
            g.setStroke(traco(w, borda(el, lado, "lineStyle"), esc));
            g.drawLine((Integer) l[1], (Integer) l[2], (Integer) l[3], (Integer) l[4]);
        }
        g.setStroke(new BasicStroke(1f));
    }

    /** Espaço interno da caixa, em pontos: o do lado, senão o geral, no elemento e depois nos estilos. */
    private static int espaco(Element el, String lado) {
        List<Element> donos = new ArrayList<>(List.of(el));
        donos.addAll(estilosDe(el));
        for (Element d : donos) {
            Element box = filho(d, "box");
            if (box == null) continue;
            for (String a : new String[]{lado + "Padding", "padding"}) if (!box.getAttribute(a).isEmpty()) return num(box, a, 0);
        }
        return 0;
    }

    void desenharElemento(Graphics2D g, Element el, Rectangle r, boolean modoPrevia, int linha) {
        Element re = reportElement(el);
        Color frente = cor(efetivo(el, "forecolor"), Color.BLACK);
        boolean opaco = "Opaque".equals(efetivo(el, "mode"));
        String tipo = tipo(el);
        // retângulos e elipses são opacos quando o relatório não diz nada: na impressão, cobrem o que está atrás
        if (modoPrevia && previa && tipo.matches("rectangle|ellipse") && !"Transparent".equals(efetivo(el, "mode"))) {
            g.setColor(cor(efetivo(el, "backcolor"), Color.WHITE));
            int raio = (int) (num(el, "radius", 0) * escala() * 2);
            if (tipo.equals("ellipse")) g.fillOval(r.x, r.y, r.width, r.height); else g.fillRoundRect(r.x, r.y, r.width, r.height, raio, raio);
        } else if (opaco) { g.setColor(cor(efetivo(el, "backcolor"), Color.WHITE)); g.fill(r); }
        float esc = (float) escala();
        switch (tipo) {
            case "staticText": case "textField": {
                boolean campo = tipo.equals("textField");
                if (campo && !modoPrevia && !opaco) { g.setColor(CAMPO_FUNDO); g.fill(r); }
                String texto = modoPrevia ? textoImpresso(el, linha) : FormulaSimples.legivel(conteudo(el));
                String mk = markup(el);
                Color c = campo && !modoPrevia ? CAMPO_TEXTO : frente;
                if (!mk.equals("none") && (!campo || modoPrevia)) desenharHtml(g, el, r, texto, mk, c);
                else desenharTexto(g, el, r, texto, c);
                break;
            }
            case "line": {
                if (previa && espessura(el) <= 0) break;
                g.setColor(cor(caneta(el) == null ? "" : caneta(el).getAttribute("lineColor"), frente));
                g.setStroke(traco(espessura(el), estiloDaCaneta(el), esc));
                boolean subindo = "BottomUp".equals(re.getAttribute("direction")) || "BottomUp".equals(el.getAttribute("direction"));
                if (r.height <= 2) g.drawLine(r.x, r.y, r.x + r.width, r.y);
                else if (r.width <= 2) g.drawLine(r.x, r.y, r.x, r.y + r.height);
                else if (subindo) g.drawLine(r.x, r.y + r.height, r.x + r.width, r.y);
                else g.drawLine(r.x, r.y, r.x + r.width, r.y + r.height);
                g.setStroke(new BasicStroke(1f));
                break;
            }
            case "rectangle": case "ellipse": {
                if (previa && espessura(el) <= 0) break;
                g.setColor(cor(caneta(el) == null ? "" : caneta(el).getAttribute("lineColor"), frente));
                g.setStroke(traco(espessura(el), estiloDaCaneta(el), esc));
                int raio = (int) (num(el, "radius", 0) * esc * 2);
                if (tipo.equals("ellipse")) g.drawOval(r.x, r.y, r.width, r.height); else g.drawRoundRect(r.x, r.y, r.width, r.height, raio, raio);
                g.setStroke(new BasicStroke(1f));
                break;
            }
            case "frame":
                if (!modoPrevia) {
                    g.setColor(new Color(0x8FA3B8));
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{5, 3}, 0));
                    g.draw(r); g.setStroke(new BasicStroke(1f));
                    if (elementos(el).isEmpty()) rotulo(g, r, "Moldura (vazia)", new Color(0x8FA3B8));
                }
                break;
            case "list":
                if (!modoPrevia) {
                    Element in = interior(el);
                    int hItem = num(in, "height", 0);
                    Rectangle item = new Rectangle(r.x, r.y, r.width, Math.min(r.height, Math.round(hItem * esc)));
                    g.setColor(new Color(0xEEF4EA)); g.fill(item);
                    g.setColor(new Color(0x6E9A5B));
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{5, 3}, 0));
                    g.draw(r); g.setStroke(new BasicStroke(1f));
                    Element run = execucao(el);
                    String ds = run == null ? "?" : run.getAttribute("subDataset");
                    if (elementosDentro(el).isEmpty()) rotulo(g, r, "Lista · " + ds + " (arraste campos para dentro)", new Color(0x4F7A3E));
                    else {
                        g.setColor(new Color(0x4F7A3E));
                        g.setFont(getFont().deriveFont(Math.max(7f, 8.5f * (float) zoom)));
                        String t = "Lista · " + ds;
                        g.drawString(t, r.x + r.width - g.getFontMetrics().stringWidth(t) - 3, r.y + r.height + g.getFontMetrics().getAscent());
                    }
                }
                break;
            case "table": desenharTabela(g, el, r, modoPrevia); break;
            case "crosstab": desenharCruzada(g, el, r, modoPrevia); break;
            case "chart": desenharGrafico(g, el, r); break;
            case "image": desenharImagem(g, el, r, linha); break;
            case "break": {
                g.setColor(ERRO);
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{6, 4}, 0));
                int yy = r.y + r.height / 2;
                g.drawLine(r.x, yy, r.x + Math.max(r.width, 40), yy);
                g.setStroke(new BasicStroke(1f));
                if (!modoPrevia) {
                    g.setFont(getFont().deriveFont(Math.max(8f, 9.5f * (float) zoom)));
                    g.drawString(tipoAmigavel(el), r.x + 4, yy - 3);
                }
                break;
            }
            case "barcode": desenharCodigoDeBarras(g, el, r); break;
            case "qrcode": desenharQr(g, el, r); break;
            default: {
                g.setColor(new Color(0xF4F1E8)); g.fill(r);
                if (tipo.equals("subreport") && desenharConteudoDoSub(g, el, r)) {
                    if (previa) break;
                    g.setColor(new Color(0xB5A77F));
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{5, 3}, 0));
                    g.draw(r); g.setStroke(new BasicStroke(1f));
                    if (!modoPrevia) {
                        String arq = arquivoSubrelatorio(el);
                        g.setColor(new Color(0x6F6345));
                        g.setFont(getFont().deriveFont(Math.max(7f, 8.5f * (float) zoom)));
                        String t = "Sub-relatório · " + arq;
                        g.drawString(t, r.x + r.width - g.getFontMetrics().stringWidth(t) - 3, r.y - 3);
                    }
                    break;
                }
                g.setColor(new Color(0xB5A77F)); g.draw(r);
                String rot = tipoAmigavel(el);
                if (tipo.equals("subreport")) {
                    String arq = arquivoSubrelatorio(el);
                    rot += " · " + (arq != null ? arq : expressao(el, "subreportExpression"));
                }
                rotulo(g, r, rot, new Color(0x6F6345));
            }
        }
        if (!tipo.matches("line|rectangle|ellipse|break")) desenharBordas(g, el, r, frente, esc);
        if (temBorda(el)) return;
        if (!modoPrevia && !tipo.equals("line") && !tipo.equals("break") && !tipo.equals("frame") && !tipo.equals("list") && !tipo.equals("table") && !tipo.equals("crosstab")) {
            g.setColor(CONTORNO);
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{1, 2}, 0));
            g.draw(r); g.setStroke(new BasicStroke(1f));
        }
    }

    /** Tabela: as células (com a borda da célula), o cabeçalho sombreado e, no designer, o nome do conjunto. */
    private void desenharTabela(Graphics2D g, Element el, Rectangle r, boolean modoPrevia) {
        double esc = escala();
        if (tabelaAvancada(el)) {
            g.setColor(new Color(0xF1F4F8)); g.fill(r);
            g.setColor(new Color(0x8FA3B8)); g.draw(r);
            rotulo(g, r, "Tabela com grupos de colunas (edite na aba XML)", new Color(0x4A6078));
            return;
        }
        for (Object[] c : celulas(el)) {
            Element cel = (Element) c[0];
            Rectangle rc = new Rectangle(r.x + (int) Math.round((Integer) c[1] * esc), r.y + (int) Math.round((Integer) c[2] * esc),
                (int) Math.round((Integer) c[3] * esc), (int) Math.round((Integer) c[4] * esc));
            String linha = cel.getTagName().substring(cel.getTagName().indexOf(':') + 1);
            if (!modoPrevia && !linha.equals("detailCell")) { g.setColor(new Color(0xEEF2F7)); g.fill(rc); }
            if (!modoPrevia && linha.equals("detailCell")) { g.setColor(new Color(0xF7FAF5)); g.fill(rc); }
            Element box = filho(cel, "box");
            boolean borda = box != null && (filho(box, "pen") != null || filho(box, "topPen") != null);
            g.setColor(borda ? cor(filho(box, "pen") == null ? "" : filho(box, "pen").getAttribute("lineColor"), new Color(0xBFBFBF)) : new Color(0xD5DCE4));
            g.draw(rc);
        }
        if (!modoPrevia) {
            Element run = execucao(el);
            g.setColor(new Color(0x4A6078));
            g.setFont(getFont().deriveFont(Math.max(7f, 8.5f * (float) zoom)));
            String t = "Tabela · " + (run == null ? "?" : run.getAttribute("subDataset"));
            g.drawString(t, r.x + r.width - g.getFontMetrics().stringWidth(t) - 3, r.y - 3);
            if (colunas(el).isEmpty()) rotulo(g, r, "Tabela sem colunas: use + Coluna nas propriedades", new Color(0x4A6078));
        }
    }

    /** Tabela cruzada: cada célula (fundo e borda) com o rótulo do que ela mostra; o conteúdo é desenhado depois. */
    private void desenharCruzada(Graphics2D g, Element el, Rectangle r, boolean modoPrevia) {
        double esc = escala();
        if (!modoPrevia) {
            g.setColor(new Color(0xFAFBFD)); g.fill(r);
            g.setColor(new Color(0xD5DCE4)); g.draw(r);
        }
        for (Object[] c : celulasDaCruzada(el)) {
            Element cc = (Element) c[0];
            Rectangle rc = new Rectangle(r.x + (int) Math.round((Integer) c[1] * esc), r.y + (int) Math.round((Integer) c[2] * esc),
                (int) Math.round((Integer) c[3] * esc), (int) Math.round((Integer) c[4] * esc));
            if ("Opaque".equals(cc.getAttribute("mode"))) { g.setColor(cor(cc.getAttribute("backcolor"), Color.WHITE)); g.fill(rc); }
            Element pen = filho(filho(cc, "box"), "pen");
            g.setColor(pen != null ? cor(pen.getAttribute("lineColor"), new Color(0xBFBFBF)) : new Color(0xD5DCE4));
            g.draw(rc);
        }
        if (!modoPrevia) {
            Element run = execucao(el);
            g.setColor(new Color(0x4A6078));
            g.setFont(getFont().deriveFont(Math.max(7f, 8.5f * (float) zoom)));
            String t = "Tabela cruzada" + (run == null ? "" : " · " + run.getAttribute("subDataset")) + " (repete linhas e colunas ao imprimir)";
            g.drawString(t, r.x + 2, r.y - 3);
        }
    }

    private static final Color[] CORES_GRAFICO = {new Color(0x4E79A7), new Color(0xF28E2B), new Color(0x59A14F), new Color(0xE15759), new Color(0x76B7B2)};

    /** Gráfico: um desenho de exemplo do tipo escolhido, com o título. */
    private void desenharGrafico(Graphics2D g, Element el, Rectangle r) {
        g.setColor(Color.WHITE); g.fill(r);
        Shape clip = g.getClip(); g.clip(r);
        String titulo = expressaoDoGrafico(el, "titulo");
        if (titulo.matches("\"[^\"]*\"")) titulo = titulo.substring(1, titulo.length() - 1);
        g.setFont(getFont().deriveFont(Math.max(7f, 10f * (float) zoom)));
        FontMetrics fm = g.getFontMetrics();
        int topo = r.y + 4;
        if (!titulo.isEmpty()) { g.setColor(Color.DARK_GRAY); g.drawString(titulo, r.x + (r.width - fm.stringWidth(titulo)) / 2, topo + fm.getAscent()); topo += fm.getHeight() + 2; }
        Rectangle a = new Rectangle(r.x + 8, topo + 2, r.width - 16, r.y + r.height - topo - 8);
        if (a.width > 6 && a.height > 6) {
            Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double[] v = {0.45, 0.8, 0.6, 0.95};
            switch (el.getTagName()) {
                case "pieChart": {
                    int d = Math.min(a.width, a.height);
                    int ang = 90, x = a.x + (a.width - d) / 2;
                    int[] fatias = {130, 90, 80, 60};
                    for (int i = 0; i < fatias.length; i++) { g.setColor(CORES_GRAFICO[i]); g.fillArc(x, a.y, d, d, ang, fatias[i]); ang += fatias[i]; }
                    break;
                }
                case "lineChart": case "areaChart": {
                    int n = v.length;
                    Polygon p = new Polygon();
                    for (int i = 0; i < n; i++) p.addPoint(a.x + i * a.width / (n - 1), a.y + a.height - (int) (v[i] * a.height));
                    g.setColor(new Color(0x999999)); g.drawLine(a.x, a.y + a.height, a.x + a.width, a.y + a.height);
                    if (el.getTagName().equals("areaChart")) {
                        p.addPoint(a.x + a.width, a.y + a.height); p.addPoint(a.x, a.y + a.height);
                        g.setColor(new Color(0x4E, 0x79, 0xA7, 170)); g.fillPolygon(p);
                    } else {
                        g.setColor(CORES_GRAFICO[0]); g.setStroke(new BasicStroke(Math.max(1f, 2f * (float) zoom)));
                        g.drawPolyline(p.xpoints, p.ypoints, n); g.setStroke(new BasicStroke(1f));
                    }
                    break;
                }
                default: {   // barras e barras empilhadas
                    int n = v.length, bw = Math.max(2, a.width / (n * 2));
                    g.setColor(new Color(0x999999)); g.drawLine(a.x, a.y + a.height, a.x + a.width, a.y + a.height);
                    for (int i = 0; i < n; i++) {
                        int h = (int) (v[i] * a.height), x = a.x + bw / 2 + i * a.width / n;
                        if (el.getTagName().equals("stackedBarChart")) {
                            g.setColor(CORES_GRAFICO[0]); g.fillRect(x, a.y + a.height - h * 6 / 10, bw, h * 6 / 10);
                            g.setColor(CORES_GRAFICO[1]); g.fillRect(x, a.y + a.height - h, bw, h - h * 6 / 10);
                        } else { g.setColor(CORES_GRAFICO[0]); g.fillRect(x, a.y + a.height - h, bw, h); }
                    }
                }
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
        }
        g.setClip(clip);
        g.setColor(new Color(0xB5BFCA)); g.draw(r);
    }

    private int profundidadeSub;

    /**
     * Dentro da caixa do sub-relatório, o desenho dele (título, cabeçalhos, um detalhe e o resumo), lido do .jrxml
     * na pasta do relatório. Devolve false se o .jrxml não foi encontrado.
     */
    private boolean desenharConteudoDoSub(Graphics2D g, Element el, Rectangle r) {
        if (profundidadeSub > 2 || rel == null) return false;
        Relatorio sub = rel.subrelatorio(el);
        if (sub == null || sub.soXml() != null) return false;
        double esc = escala();
        Shape clip = g.getClip();
        g.clip(r);
        g.setColor(Color.WHITE); g.fill(r);
        profundidadeSub++;
        if (previa) dadosDosSubs.computeIfAbsent(sub.raiz().getOwnerDocument(), d -> new Avaliador(sub, null, null, sub.pasta()));
        try {
            int y = 0, x0 = sub.margem("left");
            for (Relatorio.Faixa f : sub.faixas()) {
                if (f.secao.matches("background|pageFooter|lastPageFooter|noData|pageHeader") || f.banda == null) continue;
                if (previa) {
                    Disposicao d = disporBanda(f.banda, 1);
                    if (d == null) continue;
                    for (Impresso i : d.itens) desenharMini(g, i, x0, y, r, esc);
                    y += d.altura;
                } else {
                    for (Element e : elementos(f.banda)) desenharMini(g, new Impresso(e, num(reportElement(e), "y", 0), num(reportElement(e), "height", 0)), x0, y, r, esc);
                    y += altura(f.banda);
                }
                if (y * esc > r.height) break;
            }
        } finally { profundidadeSub--; g.setClip(clip); }
        // um véu leve: o conteúdo é do outro arquivo (editado lá)
        if (!previa) { g.setColor(new Color(255, 250, 235, 70)); g.fill(r); }
        return true;
    }

    private void desenharMini(Graphics2D g, Impresso i, int ox, int oy, Rectangle r, double esc) {
        Element e = i.el, re = reportElement(e);
        int x = ox + num(re, "x", 0), y = oy + i.y;
        Rectangle rr = new Rectangle(r.x + (int) Math.round(x * esc), r.y + (int) Math.round(y * esc),
            Math.max(1, (int) Math.round(num(re, "width", 0) * esc)), Math.max(1, (int) Math.round(i.altura * esc)));
        desenharElemento(g, e, rr, true, 1);
        if (!ehContainer(e)) return;
        List<Impresso> dentro = new ArrayList<>();
        if (previa) dentro.addAll(dispor(interior(e), i.altura, 1).itens);
        else for (Element c : elementosDentro(e)) dentro.add(new Impresso(c, num(reportElement(c), "y", 0), num(reportElement(c), "height", 0)));
        for (Impresso c : dentro) desenharMini(g, c, x, y, r, esc);
    }

    private void rotulo(Graphics2D g, Rectangle r, String texto, Color c) {
        g.setColor(c);
        g.setFont(getFont().deriveFont(Math.max(8f, 10 * (float) zoom)));
        Shape clip = g.getClip(); g.clip(r);
        g.drawString(texto, r.x + 4, r.y + g.getFontMetrics().getAscent() + 2);
        g.setClip(clip);
    }

    // ------------------------------------------------------------------ imagem, código de barras, QR

    /** A imagem do caminho (relativo à pasta do relatório ou completo), ou null se não existe ou não é uma imagem. */
    private BufferedImage carregarImagem(String caminho) {
        if (caminho == null || caminho.isBlank() || caminho.contains("://") || pastaBase == null) return null;
        if (imagens.containsKey(caminho)) return imagens.get(caminho);
        BufferedImage img = null;
        try {
            Path p = pastaBase.resolve(caminho);
            if (Files.isRegularFile(p)) img = ImageIO.read(p.toFile());
        } catch (Exception ignorado) { }
        imagens.put(caminho, img);
        return img;
    }

    private void desenharImagem(Graphics2D g, Element el, Rectangle r, int linha) {
        String expr = expressao(el, "imageExpression"), caminho = expr.matches("\"[^\"]+\"") ? expr.substring(1, expr.length() - 1) : null;
        if (previa && caminho == null)
            try {
                Object v = dadosDe(el).avaliar(expr, el, linha);
                if (v == null) return;   // sem imagem para imprimir
                caminho = String.valueOf(v);
            } catch (Avaliador.NaoSabe e) { /* imagem do banco ou de um parâmetro sem valor: só o lugar dela */ }
        BufferedImage img = carregarImagem(caminho);
        if (img == null) {
            if (previa) {   // só o lugar da imagem: um desenho cobrindo a página esconderia o relatório
                int lado = Math.min(28, Math.min(r.width, r.height) - 4);
                if (lado >= 10) Icones.de("imagem", lado).paintIcon(this, g, r.x + (r.width - lado) / 2, r.y + (r.height - lado) / 2);
            } else {
                g.setColor(new Color(0xF2F6F9)); g.fill(r);
                g.setColor(new Color(0xA9B8C6)); g.drawLine(r.x, r.y, r.x + r.width, r.y + r.height); g.drawLine(r.x, r.y + r.height, r.x + r.width, r.y);
                Icon ic = Icones.de("imagem", Math.max(12, Math.min(28, Math.min(r.width, r.height) - 4)));
                ic.paintIcon(this, g, r.x + (r.width - ic.getIconWidth()) / 2, r.y + (r.height - ic.getIconHeight()) / 2);
                rotulo(g, r, expressao(el, "imageExpression"), new Color(0x5F6B78));
            }
            return;
        }
        String escala = el.getAttribute("scaleImage");
        Shape clip = g.getClip();
        g.clip(r);
        int iw = img.getWidth(), ih = img.getHeight();
        if (escala.equals("FillFrame")) g.drawImage(img, r.x, r.y, r.width, r.height, null);
        else if (escala.equals("Clip") || escala.equals("RealSize") || escala.equals("RealHeight")) {
            int w = (int) (iw * escala()), h = (int) (ih * escala());
            g.drawImage(img, posicaoH(el, r, w), posicaoV(el, r, h), w, h, null);
        } else { // RetainShape (padrão)
            double f = Math.min(r.width / (double) iw, r.height / (double) ih);
            int w = (int) (iw * f), h = (int) (ih * f);
            g.drawImage(img, posicaoH(el, r, w), posicaoV(el, r, h), w, h, null);
        }
        g.setClip(clip);
    }

    private static int posicaoH(Element el, Rectangle r, int w) {
        String a = el.getAttribute("hAlign");
        return a.equals("Center") ? r.x + (r.width - w) / 2 : a.equals("Right") ? r.x + r.width - w : r.x;
    }

    private static int posicaoV(Element el, Rectangle r, int h) {
        String a = el.getAttribute("vAlign");
        return a.equals("Middle") ? r.y + (r.height - h) / 2 : a.equals("Bottom") ? r.y + r.height - h : r.y;
    }

    /** Barras ilustrativas (o desenho real é feito pelo JasperReports na impressão). */
    private void desenharCodigoDeBarras(Graphics2D g, Element el, Rectangle r) {
        g.setColor(Color.WHITE); g.fill(r);
        String cod = codigo(el);
        boolean texto = "true".equals(componente(el) == null ? "" : componente(el).getAttribute("drawText"));
        int hb = texto ? (int) (r.height * 0.75) : r.height - 2;
        g.setColor(Color.BLACK);
        Random rnd = new Random(cod.hashCode());
        int x = r.x + 2;
        while (x < r.x + r.width - 3) {
            int w = 1 + rnd.nextInt(3);
            g.fillRect(x, r.y + 1, w, hb);
            x += w + 1 + rnd.nextInt(3);
        }
        if (texto) {
            g.setFont(getFont().deriveFont(Math.max(7f, 8f * (float) zoom)));
            String t = cod.replace("\"", "");
            if (previa) try { t = String.valueOf(dadosDe(el).avaliar(cod, el, 1)); } catch (Avaliador.NaoSabe e) { /* fica a expressão */ }
            g.drawString(t.length() > 50 ? t.substring(0, 50) : t, r.x + 2, r.y + r.height - 2);
        }
    }

    private void desenharQr(Graphics2D g, Element el, Rectangle r) {
        g.setColor(Color.WHITE); g.fill(r);
        int lado = Math.min(r.width, r.height) - 4, n = 21;
        if (lado < n) return;
        double m = lado / (double) n;
        int x0 = r.x + (r.width - lado) / 2, y0 = r.y + (r.height - lado) / 2;
        Random rnd = new Random(codigo(el).hashCode());
        g.setColor(Color.BLACK);
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            boolean finder = (i < 7 && j < 7) || (i < 7 && j >= n - 7) || (i >= n - 7 && j < 7);
            if (finder) {
                int a = i < 7 ? i : i - (n - 7), b = j < 7 ? j : j - (n - 7);
                boolean preto = a == 0 || a == 6 || b == 0 || b == 6 || (a >= 2 && a <= 4 && b >= 2 && b <= 4);
                if (!preto) continue;
            } else if (!rnd.nextBoolean()) continue;
            g.fillRect(x0 + (int) (j * m), y0 + (int) (i * m), (int) Math.ceil(m), (int) Math.ceil(m));
        }
    }

    // ------------------------------------------------------------------ texto

    private Font fonteDe(Element el) {
        float tam = 10f;
        try { if (!efetivo(el, "size").isEmpty()) tam = Float.parseFloat(efetivo(el, "size")); } catch (NumberFormatException ignorado) { }
        int estilo = ("true".equals(efetivo(el, "isBold")) ? Font.BOLD : 0) | ("true".equals(efetivo(el, "isItalic")) ? Font.ITALIC : 0);
        String nome = efetivo(el, "fontName").toLowerCase();
        String familia = nome.contains("mono") || nome.contains("courier") ? Font.MONOSPACED
                       : nome.contains("serif") && !nome.contains("sans") || nome.contains("times") ? Font.SERIF : Font.SANS_SERIF;
        return new Font(familia, estilo, 10).deriveFont(tam * (float) escala());
    }

    /** Desenha dentro da caixa já girada, como o "rotation" do elemento pede: (0, 0) é o canto de cima à esquerda do texto. */
    private void comRotacao(Graphics2D g, Element el, Rectangle r, java.util.function.BiConsumer<Graphics2D, Rectangle> desenho) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.clip(r);
        boolean deitado = false;
        switch (efetivo(el, "rotation")) {
            case "Left": g2.translate(r.x, r.y + r.height); g2.rotate(-Math.PI / 2); deitado = true; break;
            case "Right": g2.translate(r.x + r.width, r.y); g2.rotate(Math.PI / 2); deitado = true; break;
            case "UpsideDown": g2.translate(r.x + r.width, r.y + r.height); g2.rotate(Math.PI); break;
            default: g2.translate(r.x, r.y);
        }
        int e = pt(espaco(el, "left")), d = pt(espaco(el, "right")), c = pt(espaco(el, "top")), b = pt(espaco(el, "bottom"));
        Rectangle dentro = new Rectangle(e, c, (deitado ? r.height : r.width) - e - d, (deitado ? r.width : r.height) - c - b);
        desenho.accept(g2, dentro);
        g2.dispose();
    }

    private int pt(int pontos) { return (int) Math.round(pontos * escala()); }

    private void desenharTexto(Graphics2D g, Element el, Rectangle r, String texto, Color c) {
        comRotacao(g, el, r, (g2, dentro) -> desenharLinhas(g2, el, dentro, texto, c));
    }

    private void desenharLinhas(Graphics2D g, Element el, Rectangle r, String texto, Color c) {
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);   // mesma quebra em qualquer zoom
        g.setFont(fonteDe(el));
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        String ha = efetivo(el, "textAlignment"), va = efetivo(el, "verticalAlignment");
        boolean sublinhado = "true".equals(efetivo(el, "isUnderline"));
        List<String> linhas = quebrar(texto, fm, r.width);
        // o JasperReports não imprime meia linha: a que não cabe na altura fica de fora
        if (previa) {
            int cabem = Math.max(1, (int) ((r.height + pt(1)) / (double) fm.getHeight()));
            if (linhas.size() > cabem) linhas = linhas.subList(0, cabem);
        }
        int alturaTexto = linhas.size() * fm.getHeight();
        int y = va.equals("Middle") ? r.y + (r.height - alturaTexto) / 2 : va.equals("Bottom") ? r.y + r.height - alturaTexto : r.y;
        for (String l : linhas) {
            int w = fm.stringWidth(l);
            int x = ha.equals("Center") ? r.x + (r.width - w) / 2 : ha.equals("Right") ? r.x + r.width - w : r.x;
            g.drawString(l, x, y + fm.getAscent());
            if (sublinhado) g.drawLine(x, y + fm.getAscent() + 1, x + w, y + fm.getAscent() + 1);
            y += fm.getHeight();
        }
    }

    private final JLabel html = new JLabel();

    /** Texto com formatação (markup html ou styled): desenhado já formatado, como sai na impressão. */
    private void desenharHtml(Graphics2D g, Element el, Rectangle r, String texto, String markup, Color c) {
        String corpo = texto;
        if (markup.equals("styled"))
            corpo = corpo.replaceAll("<style[^>]*isBold=\"true\"[^>]*>(.*?)</style>", "<b>$1</b>")
                         .replaceAll("<style[^>]*isItalic=\"true\"[^>]*>(.*?)</style>", "<i>$1</i>")
                         .replaceAll("</?style[^>]*>", "");
        if (markup.equals("rtf")) corpo = corpo.replaceAll("\\\\[a-z]+-?\\d* ?|[{}]", "");
        corpo = corpo.replace("\n", "<br>");
        String ha = efetivo(el, "textAlignment"), va = efetivo(el, "verticalAlignment");
        String alinhar = ha.equals("Center") ? "center" : ha.equals("Right") ? "right" : "left";
        html.setFont(fonteDe(el));
        html.setForeground(c);
        html.setVerticalAlignment(va.equals("Middle") ? SwingConstants.CENTER : va.equals("Bottom") ? SwingConstants.BOTTOM : SwingConstants.TOP);
        String pronto = corpo;
        comRotacao(g, el, r, (g2, dentro) -> {
            html.setText("<html><div style='text-align:" + alinhar + ";width:" + Math.max(10, dentro.width - 2) + "px'>" + pronto + "</div></html>");
            html.setBounds(0, 0, Math.max(1, dentro.width), Math.max(1, dentro.height));
            g2.translate(dentro.x, dentro.y);
            html.paint(g2);
        });
    }

    private static List<String> quebrar(String texto, FontMetrics fm, int largura) {
        List<String> l = new ArrayList<>();
        for (String par : texto.split("\n", -1)) {
            StringBuilder atual = new StringBuilder();
            for (String palavra : par.split(" ", -1)) {
                String teste = atual.length() == 0 ? palavra : atual + " " + palavra;
                if (fm.stringWidth(teste) > largura && atual.length() > 0) { l.add(atual.toString()); atual = new StringBuilder(palavra); }
                else atual = new StringBuilder(teste);
            }
            l.add(atual.toString());
        }
        return l;
    }

    private void avisoFormato7(Graphics2D g) {
        g.setColor(Color.WHITE);
        g.fillRoundRect(40, 40, 620, 150, 16, 16);
        g.setColor(Icones.LARANJA);
        g.setFont(getFont().deriveFont(Font.BOLD, 16f));
        g.drawString("Relatório no formato do JasperReports 7", 64, 80);
        g.setColor(Color.DARK_GRAY);
        g.setFont(getFont().deriveFont(13f));
        g.drawString("O editor visual ainda não conhece tudo o que este arquivo usa: " + rel.soXml() + ".", 64, 110);
        g.drawString("Você pode editar este arquivo na aba \"XML\" e compilá-lo normalmente", 64, 132);
        g.drawString("com uma versão 7.x do JasperReports.", 64, 152);
    }

    // ------------------------------------------------------------------ réguas

    /** Régua em centímetros, sincronizada com o zoom e com a posição do mouse. */
    public static final class Regua extends JComponent {
        private final Designer d; private final boolean horizontal;
        public Regua(Designer d, boolean horizontal) { this.d = d; this.horizontal = horizontal; }

        @Override public Dimension getPreferredSize() {
            Dimension p = d.getPreferredSize();
            return horizontal ? new Dimension(p.width, 22) : new Dimension(22, p.height);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Tema.regua()); g.fillRect(0, 0, getWidth(), getHeight());
            if (d.rel == null) return;
            double esc = d.escala();
            int origem = horizontal ? d.telaX(0) : d.telaY(0);
            double comprimento = (horizontal ? d.rel.larguraPagina() : d.alturaFolhaPt()) * esc;
            g.setColor(Tema.reguaUtil());
            if (horizontal) g.fillRect(d.telaX(d.rel.margem("left")), 0, (int) (d.rel.larguraColuna() * esc), getHeight());
            else g.fillRect(0, origem, getWidth(), (int) comprimento);
            g.setColor(Tema.reguaTexto());
            g.setFont(getFont().deriveFont(9.5f));
            double pxMm = MM * esc;
            int passo = pxMm >= 4 ? 1 : pxMm >= 2 ? 5 : 10;
            for (int mm = 0; mm * pxMm <= comprimento; mm += passo) {
                int pos = origem + (int) Math.round(mm * pxMm);
                int t = mm % 10 == 0 ? 10 : mm % 5 == 0 ? 6 : 3;
                if (horizontal) g.drawLine(pos, getHeight() - t, pos, getHeight());
                else g.drawLine(getWidth() - t, pos, getWidth(), pos);
                if (mm % 10 == 0 && mm > 0 && (pxMm >= 2 || mm % 20 == 0)) {
                    String s = "" + mm / 10;
                    if (horizontal) g.drawString(s, pos + 2, 10);
                    else g.drawString(s, 2, pos + 10);
                }
            }
            if (d.mouse != null) {
                g.setColor(DESTAQUE);
                if (horizontal) g.drawLine(d.mouse.x, 0, d.mouse.x, getHeight()); else g.drawLine(0, d.mouse.y, getWidth(), d.mouse.y);
            }
            g.setColor(Tema.linha());
            if (horizontal) g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1); else g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
        }
    }
}
