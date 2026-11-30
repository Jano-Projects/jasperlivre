package jano.jasperlivre;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import static jano.jasperlivre.Relatorio.*;

/**
 * Área de desenho: mostra o relatório no tamanho real da folha (retrato ou paisagem),
 * com as seções empilhadas como no Crystal Reports, e permite mover/redimensionar elementos e faixas.
 * Unidades do JRXML: pontos (1/72 pol). Na tela, 100% = tamanho real (96 dpi).
 */
public class Designer extends JComponent {

    static final int CALHA = 170, PAD = 24;
    static final double MM = 72 / 25.4;
    static final Color FUNDO = new Color(0xE4E7EB), SOMBRA = new Color(0, 0, 0, 40), DESTAQUE = new Color(0x2F6FB2),
        GRADE = new Color(0xD5DAE0), MARGEM = new Color(0xF3F5F7), CAMPO_FUNDO = new Color(0xEAF2FC), CAMPO_TEXTO = new Color(0x1F5FA8),
        CONTORNO = new Color(0xB8C2CC), ERRO = new Color(0xD64541);

    private Relatorio rel;
    private double zoom = 1.0;
    private boolean previa, grade = true, encaixar = true;
    private String ferramenta = "selecao";
    private Element selElemento, selBanda;
    private Point mouse;

    /** Posição de cada faixa, em pontos a partir do topo da folha. */
    private final List<Object[]> posFaixas = new ArrayList<>(); // {Faixa, Integer topo}

    // estado do arrasto
    private int modo; // 0 nada, 1 mover, 2 redimensionar, 3 altura da faixa
    private int alca, ox, oy, ow, oh;
    private double inicioX, inicioY;
    private boolean alterouNoArrasto;

    public Consumer<Designer> aoMudarSelecao = d -> { };
    public Consumer<String> aoMoverMouse = s -> { };
    public Runnable aoTrocarFerramenta = () -> { };
    public Supplier<String> expressaoPadrao = () -> "\"Expressão\"";
    public Consumer<Element> aoAbrirSubrelatorio = el -> { };

    public Designer() {
        setFocusable(true);
        setOpaque(true);
        setToolTipText("");
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { pressionar(e); }
            @Override public void mouseDragged(MouseEvent e) { arrastar(e); }
            @Override public void mouseReleased(MouseEvent e) { soltar(); }
            @Override public void mouseMoved(MouseEvent e) { mover(e); }
            @Override public void mouseExited(MouseEvent e) { mouse = null; aoMoverMouse.accept(""); repaintReguas(); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        teclas();
    }

    // ------------------------------------------------------------------ API

    public void setRelatorio(Relatorio r) { rel = r; selElemento = null; selBanda = null; atualizar(); }
    public Relatorio relatorio() { return rel; }
    public double zoom() { return zoom; }
    public void setZoom(double z) { zoom = Math.max(0.25, Math.min(4, z)); atualizar(); }
    public boolean isPrevia() { return previa; }
    public void setPrevia(boolean p) { previa = p; if (p) { selElemento = null; selBanda = null; aoMudarSelecao.accept(this); } atualizar(); }
    public boolean isGrade() { return grade; }
    public void setGrade(boolean g) { grade = g; repaint(); }
    public boolean isEncaixar() { return encaixar; }
    public void setEncaixar(boolean e) { encaixar = e; }
    public String ferramenta() { return ferramenta; }
    public void setFerramenta(String f) { ferramenta = f; setCursor(Cursor.getPredefinedCursor(f.equals("selecao") ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR)); aoTrocarFerramenta.run(); }
    public Element selecionado() { return valido(selElemento) ? selElemento : null; }
    public Element bandaSelecionada() { return valido(selBanda) ? selBanda : null; }

    public void selecionar(Element el) { selElemento = el; selBanda = null; aoMudarSelecao.accept(this); repaint(); }
    public void selecionarBanda(Element b) { selBanda = b; selElemento = null; aoMudarSelecao.accept(this); repaint(); }

    /** Recalcula posições depois de qualquer alteração no relatório. */
    public void atualizar() {
        if (!valido(selElemento)) selElemento = null;
        if (!valido(selBanda)) selBanda = null;
        calcularFaixas();
        revalidate();
        repaint();
        repaintReguas();
    }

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
        if (rel == null || rel.formato7()) return;
        int y = rel.margem("top");
        for (Faixa f : rel.faixas()) {
            if (f.secao.equals("background")) { posFaixas.add(new Object[]{f, y}); continue; }
            posFaixas.add(new Object[]{f, y});
            y += altura(f.banda);
        }
        // a faixa de fundo ocupa a área de impressão: mostrada no topo para poder ser editada
        if (!posFaixas.isEmpty() && ((Faixa) posFaixas.get(0)[0]).secao.equals("background")) {
            Object[] bg = posFaixas.remove(0);
            int topo = rel.margem("top");
            for (Object[] p : posFaixas) p[1] = (Integer) p[1] + altura(((Faixa) bg[0]).banda);
            bg[1] = topo;
            posFaixas.add(0, bg);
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

    /** Alvos clicáveis: {elemento, origemX, origemY} em pontos absolutos da folha. Frames são percorridos. */
    private List<Object[]> alvos() {
        List<Object[]> l = new ArrayList<>();
        if (rel == null) return l;
        for (Object[] p : posFaixas) coletar(((Faixa) p[0]).banda, rel.margem("left"), (Integer) p[1], l);
        return l;
    }

    private void coletar(Element container, int ox, int oy, List<Object[]> l) {
        for (Element el : elementos(container)) {
            l.add(new Object[]{el, ox, oy});
            if (el.getTagName().equals("frame")) {
                Element re = reportElement(el);
                coletar(el, ox + num(re, "x", 0), oy + num(re, "y", 0), l);
            }
        }
    }

    private Object[] alvoDe(Element el) {
        for (Object[] a : alvos()) if (a[0] == el) return a;
        return null;
    }

    private Rectangle retanguloTela(Object[] alvo) {
        Element re = reportElement((Element) alvo[0]);
        double x = (Integer) alvo[1] + num(re, "x", 0), y = (Integer) alvo[2] + num(re, "y", 0);
        int x1 = telaX(x), y1 = telaY(y);
        return new Rectangle(x1, y1, Math.max(telaX(x + num(re, "width", 0)) - x1, 1), Math.max(telaY(y + num(re, "height", 0)) - y1, 1));
    }

    private int alcaEm(Point p) {
        Object[] a = selecionado() == null ? null : alvoDe(selElemento);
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
        if (rel == null || previa || rel.formato7()) return;
        Point p = e.getPoint();
        double px = ptX(p.x), py = ptY(p.y);
        inicioX = px; inicioY = py; alterouNoArrasto = false; modo = 0;

        if (!ferramenta.equals("selecao")) { criarElemento(px, py); return; }

        int a = alcaEm(p);
        if (a >= 0) { modo = 2; alca = a; guardarOriginal(); return; }

        Object[] borda = bordaDeFaixaEm(p);
        if (borda != null) { modo = 3; selecionarBanda(((Faixa) borda[0]).banda); oh = altura(selBanda); return; }

        List<Object[]> al = alvos();
        for (int i = al.size() - 1; i >= 0; i--) {
            if (retanguloTela(al.get(i)).contains(p)) {
                selecionar((Element) al.get(i)[0]);
                if (e.getClickCount() == 2 && ehTexto(selElemento)) { editarConteudo(selElemento); return; }
                if (e.getClickCount() == 2 && selElemento.getTagName().equals("subreport")) { aoAbrirSubrelatorio.accept(selElemento); return; }
                modo = 1; guardarOriginal(); return;
            }
        }
        Object[] f = faixaEm(py);
        if (f != null) selecionarBanda(((Faixa) f[0]).banda);
        else { selElemento = null; selBanda = null; aoMudarSelecao.accept(this); repaint(); }
    }

    private void guardarOriginal() {
        Element re = reportElement(selElemento);
        ox = num(re, "x", 0); oy = num(re, "y", 0); ow = num(re, "width", 0); oh = num(re, "height", 0);
    }

    private void arrastar(MouseEvent e) {
        if (modo == 0 || rel == null) return;
        mouse = e.getPoint();
        double dx = ptX(e.getX()) - inicioX, dy = ptY(e.getY()) - inicioY;
        if (!alterouNoArrasto && Math.abs(dx) < 1 && Math.abs(dy) < 1) return;
        if (!alterouNoArrasto) { rel.antesDeAlterar(null); alterouNoArrasto = true; }

        if (modo == 3) {
            int h = Math.max(alturaMinima(selBanda), encaixe(oh + dy));
            selBanda.setAttribute("height", "" + h);
            calcularFaixas(); revalidate();
        } else {
            Element re = reportElement(selElemento);
            boolean naBanda = ((Element) selElemento.getParentNode()).getTagName().equals("band");
            int limiteX = naBanda ? rel.larguraColuna() : Integer.MAX_VALUE;
            int x = ox, y = oy, w = ow, h = oh;
            if (modo == 1) {
                x = encaixe(ox + dx); y = encaixe(oy + dy);
                x = Math.max(0, Math.min(x, limiteX - w));
                if (!naBanda) y = Math.max(0, y);
            } else {
                int ix = encaixe(dx), iy = encaixe(dy);
                if (alca == 0 || alca == 6 || alca == 7) { x = Math.max(0, Math.min(ox + ix, ox + ow - 1)); w = ox + ow - x; }
                if (alca == 2 || alca == 3 || alca == 4) w = Math.max(1, Math.min(ow + ix, limiteX - ox));
                if (alca == 0 || alca == 1 || alca == 2) { y = Math.max(0, Math.min(oy + iy, oy + oh - 1)); h = oy + oh - y; }
                if (alca == 4 || alca == 5 || alca == 6) h = Math.max(selElemento.getTagName().equals("line") ? 0 : 1, oh + iy);
            }
            re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
            re.setAttribute("width", "" + w); re.setAttribute("height", "" + h);
        }
        aoMoverMouse.accept(posicao(e.getPoint()));
        repaint(); repaintReguas();
    }

    private void soltar() {
        if (alterouNoArrasto && rel != null) {
            if ((modo == 1 || modo == 2) && selElemento != null) {
                Element pai = (Element) selElemento.getParentNode();
                if (pai.getTagName().equals("band")) {
                    Element re = reportElement(selElemento);
                    int topoAtual = topoDaBanda(pai);
                    double centro = topoAtual + num(re, "y", 0) + num(re, "height", 0) / 2.0;
                    Object[] destino = modo == 1 ? faixaEm(centro) : null;
                    if (destino != null && ((Faixa) destino[0]).banda != pai) {
                        int novoY = topoAtual + num(re, "y", 0) - (Integer) destino[1];
                        rel.moverParaBanda(selElemento, ((Faixa) destino[0]).banda, encaixe(novoY));
                    } else {
                        if (num(re, "y", 0) < 0) re.setAttribute("y", "0");
                        garantirAltura(pai);
                    }
                }
            }
            rel.alterado();
        }
        modo = 0; alterouNoArrasto = false;
    }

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

    private void criarElemento(double px, double py) {
        Object[] f = faixaEm(py);
        if (f == null || px < rel.margem("left") || px > rel.larguraPagina() - rel.margem("right")) {
            Toolkit.getDefaultToolkit().beep(); return;
        }
        Element banda = ((Faixa) f[0]).banda;
        int x = Math.max(0, encaixe(px - rel.margem("left"))), y = Math.max(0, encaixe(py - (Integer) f[1]));
        Element novo;
        switch (ferramenta) {
            case "texto": novo = rel.novoElemento(banda, "staticText", x, y, Math.min(120, rel.larguraColuna() - x), 20, "Texto"); break;
            case "campo": novo = rel.novoElemento(banda, "textField", x, y, Math.min(120, rel.larguraColuna() - x), 20, expressaoPadrao.get()); break;
            case "linha": novo = rel.novoElemento(banda, "line", x, y, Math.min(150, rel.larguraColuna() - x), 1, null); break;
            default: novo = rel.novoElemento(banda, "rectangle", x, y, Math.min(150, rel.larguraColuna() - x), 40, null); break;
        }
        setFerramenta("selecao");
        selecionar(novo);
    }

    public void editarConteudo(Element el) {
        boolean campo = el.getTagName().equals("textField");
        JTextArea ta = new JTextArea(conteudo(el), 5, 40);
        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        ta.setLineWrap(true);
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(new JLabel(campo ? "<html>Expressão Java do campo. Ex.: <code>$F{NOME}</code>, <code>\"Total: \" + $V{TOTAL}</code></html>"
                               : "Texto que será impresso:"), BorderLayout.NORTH);
        p.add(new JScrollPane(ta));
        SwingUtilities.invokeLater(ta::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(this, p, campo ? "Editar expressão" : "Editar texto", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) rel.definirConteudo(el, ta.getText());
    }

    // ------------------------------------------------------------------ teclado

    private void teclas() {
        acao("ESCAPE", () -> { if (!ferramenta.equals("selecao")) setFerramenta("selecao"); else { selElemento = null; selBanda = null; aoMudarSelecao.accept(this); repaint(); } });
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
        Element el = selecionado();
        if (el == null || previa) return;
        rel.antesDeAlterar("teclado");
        Element re = reportElement(el);
        boolean naBanda = ((Element) el.getParentNode()).getTagName().equals("band");
        int x = Math.max(0, num(re, "x", 0) + dx), y = Math.max(0, num(re, "y", 0) + dy);
        if (naBanda) x = Math.min(x, Math.max(0, rel.larguraColuna() - num(re, "width", 0)));
        re.setAttribute("x", "" + x); re.setAttribute("y", "" + y);
        if (naBanda) garantirAltura((Element) el.getParentNode());
        rel.alterado();
    }

    // ------------------------------------------------------------------ desenho

    private void repaintReguas() {
        Container c = getParent() == null ? null : getParent().getParent();
        if (c instanceof JScrollPane) {
            JScrollPane sp = (JScrollPane) c;
            if (sp.getColumnHeader() != null) sp.getColumnHeader().repaint();
            if (sp.getRowHeader() != null) sp.getRowHeader().repaint();
        }
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(FUNDO);
        g.fillRect(0, 0, getWidth(), getHeight());
        if (rel == null) { g.dispose(); return; }
        if (rel.formato7()) { avisoFormato7(g); g.dispose(); return; }

        int fx = telaX(0), fy = telaY(0), fw = telaX(rel.larguraPagina()) - fx, fh = telaY(alturaFolhaPt()) - fy;
        g.setColor(SOMBRA); g.fillRect(fx + 4, fy + 4, fw, fh);
        g.setColor(Color.WHITE); g.fillRect(fx, fy, fw, fh);
        // margens (área não imprimível)
        g.setColor(MARGEM);
        int ml = telaX(rel.margem("left")) - fx, mr = fx + fw - telaX(rel.larguraPagina() - rel.margem("right"));
        g.fillRect(fx, fy, ml, fh); g.fillRect(fx + fw - mr, fy, mr, fh);
        g.fillRect(fx, fy, fw, telaY(rel.margem("top")) - fy);
        g.fillRect(fx, fy + fh - (int) (rel.margem("bottom") * escala()), fw, (int) (rel.margem("bottom") * escala()));

        if (previa) desenharPrevia(g); else desenharDesign(g);

        g.setColor(new Color(0x9AA5B1)); g.drawRect(fx, fy, fw, fh);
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
            boolean sel = f.banda == selBanda;
            int hr = Math.max(ht - 2, 4);
            g.setColor(sel ? DESTAQUE : corSecao(f.secao));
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
            // linha que separa as faixas (arrastável)
            g.setColor(new Color(0xA9B4C0));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{4, 3}, 0));
            g.drawLine(telaX(0), y + ht, telaX(rel.larguraPagina()), y + ht);
            g.setStroke(new BasicStroke(1f));
        }
        // limites da área de impressão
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
        Element sel = selecionado();
        if (sel != null) {
            Object[] a = alvoDe(sel);
            if (a != null) {
                Rectangle r = retanguloTela(a);
                g.setColor(DESTAQUE);
                g.setStroke(new BasicStroke(1.5f));
                g.drawRect(r.x - 1, r.y - 1, r.width + 2, r.height + 2);
                for (Point p : alcas(r)) {
                    g.setColor(Color.WHITE); g.fillRect(p.x - 3, p.y - 3, 7, 7);
                    g.setColor(DESTAQUE); g.drawRect(p.x - 3, p.y - 3, 7, 7);
                }
                g.setStroke(new BasicStroke(1f));
            }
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

    /** Prévia: uma página "impressa", com o detalhe repetido e dados fictícios. */
    private void desenharPrevia(Graphics2D g) {
        int esq = rel.margem("left"), topo = rel.margem("top"), fim = rel.alturaPagina() - rel.margem("bottom");
        Element titulo = rel.bandaDaSecao("title"), cabPag = rel.bandaDaSecao("pageHeader"), cabCol = rel.bandaDaSecao("columnHeader"),
            rodCol = rel.bandaDaSecao("columnFooter"), rodPag = rel.bandaDaSecao("pageFooter"), resumo = rel.bandaDaSecao("summary"),
            fundo = rel.bandaDaSecao("background");
        List<Element> detalhes = new ArrayList<>(), cabGrupos = new ArrayList<>(), rodGrupos = new ArrayList<>();
        for (Faixa f : rel.faixas()) {
            if (f.secao.equals("detail")) detalhes.add(f.banda);
            if (f.secao.equals("groupHeader")) cabGrupos.add(f.banda);
            if (f.secao.equals("groupFooter")) rodGrupos.add(f.banda);
        }
        if (fundo != null) desenharBanda(g, fundo, esq, topo, 1);
        int y = topo;
        for (Element b : new Element[]{titulo, cabPag, cabCol}) if (b != null) { desenharBanda(g, b, esq, y, 1); y += altura(b); }
        for (Element b : cabGrupos) { desenharBanda(g, b, esq, y, 1); y += altura(b); }
        int reservado = altura(rodCol) + altura(rodPag);
        int hDet = detalhes.stream().mapToInt(Relatorio::altura).sum();
        int linha = 1;
        while (hDet > 0 && y + hDet <= fim - reservado && linha <= 200) {
            for (Element b : detalhes) { desenharBanda(g, b, esq, y, linha); y += altura(b); }
            linha++;
        }
        for (Element b : rodGrupos) if (y + altura(b) <= fim - reservado) { desenharBanda(g, b, esq, y, linha); y += altura(b); }
        if (resumo != null && y + altura(resumo) <= fim - reservado) { desenharBanda(g, resumo, esq, y, linha); y += altura(resumo); }
        if (rodCol != null) desenharBanda(g, rodCol, esq, y, 1);
        if (rodPag != null) desenharBanda(g, rodPag, esq, fim - altura(rodPag), 1);

        g.setColor(new Color(0x5B6B7F));
        g.setFont(getFont().deriveFont(Font.BOLD, 12f));
        g.drawString("Prévia da página", 10, telaY(0) + 16);
        g.setFont(getFont().deriveFont(11f));
        g.drawString("dados fictícios", 10, telaY(0) + 32);
        g.drawString(rel.paisagem() ? "Paisagem" : "Retrato", 10, telaY(0) + 48);
        g.drawString(String.format("%.0f × %.0f mm", rel.larguraPagina() / MM, rel.alturaPagina() / MM), 10, telaY(0) + 64);
    }

    private void desenharBanda(Graphics2D g, Element banda, int ox, int oy, int linha) {
        if (banda == null) return;
        for (Element el : elementos(banda)) desenharRecursivo(g, el, ox, oy, linha);
    }

    private void desenharRecursivo(Graphics2D g, Element el, int ox, int oy, int linha) {
        Element re = reportElement(el);
        int x = ox + num(re, "x", 0), y = oy + num(re, "y", 0);
        Rectangle r = new Rectangle(telaX(x), telaY(y), telaX(x + num(re, "width", 0)) - telaX(x), telaY(y + num(re, "height", 0)) - telaY(y));
        desenharElemento(g, el, r, true, linha);
        if (el.getTagName().equals("frame")) for (Element c : elementos(el)) desenharRecursivo(g, c, x, y, linha);
    }

    private static Color cor(String s, Color padrao) {
        try { return s == null || s.isEmpty() ? padrao : Color.decode(s); } catch (Exception e) { return padrao; }
    }

    private static float espessura(Element el) {
        Element ge = filho(el, "graphicElement");
        Element pen = filho(ge, "pen");
        try { return pen == null || pen.getAttribute("lineWidth").isEmpty() ? 1f : Float.parseFloat(pen.getAttribute("lineWidth")); }
        catch (Exception e) { return 1f; }
    }

    void desenharElemento(Graphics2D g, Element el, Rectangle r, boolean modoPrevia, int linha) {
        Element re = reportElement(el);
        Color frente = cor(re.getAttribute("forecolor"), Color.BLACK);
        boolean opaco = "Opaque".equals(re.getAttribute("mode"));
        if (opaco) { g.setColor(cor(re.getAttribute("backcolor"), Color.WHITE)); g.fill(r); }
        String tag = el.getTagName();
        float esc = (float) escala();
        switch (tag) {
            case "staticText": case "textField": {
                boolean campo = tag.equals("textField");
                if (campo && !modoPrevia && !opaco) { g.setColor(CAMPO_FUNDO); g.fill(r); }
                String texto = modoPrevia ? textoPrevia(el, linha) : conteudo(el);
                desenharTexto(g, el, r, texto, campo && !modoPrevia ? CAMPO_TEXTO : (modoPrevia && campo ? frente.brighter() : frente));
                break;
            }
            case "line": {
                g.setColor(frente);
                g.setStroke(new BasicStroke(Math.max(0.5f, espessura(el) * esc)));
                boolean subindo = "BottomUp".equals(re.getAttribute("direction"));
                if (r.height <= 2) g.drawLine(r.x, r.y, r.x + r.width, r.y);
                else if (r.width <= 2) g.drawLine(r.x, r.y, r.x, r.y + r.height);
                else if (subindo) g.drawLine(r.x, r.y + r.height, r.x + r.width, r.y);
                else g.drawLine(r.x, r.y, r.x + r.width, r.y + r.height);
                g.setStroke(new BasicStroke(1f));
                break;
            }
            case "rectangle": case "ellipse": {
                g.setColor(frente);
                g.setStroke(new BasicStroke(Math.max(0.5f, espessura(el) * esc)));
                int raio = (int) (num(el, "radius", 0) * esc * 2);
                if (tag.equals("ellipse")) g.drawOval(r.x, r.y, r.width, r.height); else g.drawRoundRect(r.x, r.y, r.width, r.height, raio, raio);
                g.setStroke(new BasicStroke(1f));
                break;
            }
            case "frame":
                if (!modoPrevia) {
                    g.setColor(new Color(0x8FA3B8));
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{5, 3}, 0));
                    g.draw(r); g.setStroke(new BasicStroke(1f));
                }
                break;
            default: {
                g.setColor(new Color(0xF4F1E8)); g.fill(r);
                g.setColor(new Color(0xB5A77F)); g.draw(r);
                if (tag.equals("image")) { g.drawLine(r.x, r.y, r.x + r.width, r.y + r.height); g.drawLine(r.x, r.y + r.height, r.x + r.width, r.y); }
                g.setColor(new Color(0x6F6345));
                g.setFont(getFont().deriveFont(Math.max(8f, 10 * (float) zoom)));
                Shape c = g.getClip(); g.clip(r);
                String rotulo = tipoAmigavel(el);
                if (tag.equals("subreport")) {
                    String arq = arquivoSubrelatorio(el);
                    rotulo += " · " + (arq != null ? arq : expressao(el, "subreportExpression"));
                }
                g.drawString(rotulo, r.x + 4, r.y + g.getFontMetrics().getAscent() + 2);
                g.setClip(c);
            }
        }
        if (temBorda(el)) { g.setColor(frente); g.draw(r); }
        else if (!modoPrevia && !tag.equals("line")) {
            g.setColor(CONTORNO);
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{1, 2}, 0));
            g.draw(r); g.setStroke(new BasicStroke(1f));
        }
    }

    private void desenharTexto(Graphics2D g, Element el, Rectangle r, String texto, Color c) {
        Element te = filho(el, "textElement"), f = fonte(el);
        float tam = f != null && !f.getAttribute("size").isEmpty() ? Float.parseFloat(f.getAttribute("size")) : 10f;
        int estilo = (f != null && "true".equals(f.getAttribute("isBold")) ? Font.BOLD : 0)
                   | (f != null && "true".equals(f.getAttribute("isItalic")) ? Font.ITALIC : 0);
        String nome = f == null ? "" : f.getAttribute("fontName").toLowerCase();
        String familia = nome.contains("mono") || nome.contains("courier") ? Font.MONOSPACED
                       : nome.contains("serif") && !nome.contains("sans") || nome.contains("times") ? Font.SERIF : Font.SANS_SERIF;
        Font fonte = new Font(familia, estilo, 10).deriveFont(tam * (float) escala());
        g.setFont(fonte);
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        String ha = te == null ? "" : te.getAttribute("textAlignment"), va = te == null ? "" : te.getAttribute("verticalAlignment");
        List<String> linhas = quebrar(texto, fm, r.width - 4);
        int alturaTexto = linhas.size() * fm.getHeight();
        int y = va.equals("Middle") ? r.y + (r.height - alturaTexto) / 2 : va.equals("Bottom") ? r.y + r.height - alturaTexto : r.y + 1;
        Shape clip = g.getClip();
        g.clip(r);
        for (String l : linhas) {
            int w = fm.stringWidth(l);
            int x = ha.equals("Center") ? r.x + (r.width - w) / 2 : ha.equals("Right") ? r.x + r.width - w - 2 : r.x + 2;
            g.drawString(l, x, y + fm.getAscent());
            if (f != null && "true".equals(f.getAttribute("isUnderline"))) g.drawLine(x, y + fm.getAscent() + 1, x + w, y + fm.getAscent() + 1);
            y += fm.getHeight();
        }
        g.setClip(clip);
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
        g.drawString("O editor visual ainda trabalha somente com o formato 6.x.", 64, 110);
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
            g.setColor(new Color(0xF5F6F8)); g.fillRect(0, 0, getWidth(), getHeight());
            if (d.rel == null) return;
            double esc = d.escala();
            int origem = horizontal ? d.telaX(0) : d.telaY(0);
            double comprimento = (horizontal ? d.rel.larguraPagina() : d.alturaFolhaPt()) * esc;
            // área útil (dentro das margens) mais clara
            g.setColor(Color.WHITE);
            if (horizontal) g.fillRect(d.telaX(d.rel.margem("left")), 0, (int) (d.rel.larguraColuna() * esc), getHeight());
            else g.fillRect(0, origem, getWidth(), (int) comprimento);
            g.setColor(new Color(0x8792A0));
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
            g.setColor(new Color(0xC9CFD6));
            if (horizontal) g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1); else g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
        }
    }
}
