import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * Teste de fumaça da interface: abre o JasperLivre com um relatório, desenha o designer,
 * seleciona um elemento, liga a prévia, abre a aba XML e a ajuda. Qualquer exceção reprova.
 * Precisa de tela (no CI, roda com xvfb-run).
 */
public class FumacaInterface {

    private static final List<Throwable> erros = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        vigia(90);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { synchronized (erros) { erros.add(e); } });
        System.setProperty("java.util.prefs.userRoot", Path.of("build/testes/prefs").toAbsolutePath().toString());
        System.setProperty("jasperlivre.teste", "true");   // sem a oferta do Aprendiz na primeira abertura
        jano.jasperlivre.App.main(new String[]{"testes/relatorios/pedidos.jrxml"});

        JFrame janela = esperarJanela();
        passo("título mostra o arquivo", () -> janela.getTitle().contains("pedidos.jrxml"));

        Object designer = campo(janela, "designer");
        jano.jasperlivre.Relatorio rel = (jano.jasperlivre.Relatorio) campo(janela, "rel");
        passo("relatório carregado no designer", () -> rel != null && rel.faixas().size() == 7);
        passo("desenhar o designer", () -> desenhar((JComponent) designer));
        passo("selecionar um elemento", () -> {
            ((jano.jasperlivre.Designer) designer).selecionar(
                jano.jasperlivre.Relatorio.elementos(rel.bandaDaSecao("detail")).get(0));
            return desenhar((JComponent) designer);
        });
        passo("prévia da página", () -> { chamar(janela, "alternarPrevia", true); return desenhar((JComponent) designer); });
        Thread.sleep(300);
        passo("o cursor começa na folha", () -> ((Component) designer).isFocusOwner());
        passo("F8 com o cursor na folha", () -> {
            ((javax.swing.text.JTextComponent) campo(janela, "mensagens")).setText("");
            ((Component) designer).dispatchEvent(new java.awt.event.KeyEvent((Component) designer, java.awt.event.KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_F8, java.awt.event.KeyEvent.CHAR_UNDEFINED));
            return true;
        });
        boolean[] conferiu = {false};
        for (int i = 0; i < 100 && !conferiu[0]; i++) {
            Thread.sleep(100);
            SwingUtilities.invokeAndWait(() -> {
                try { conferiu[0] = !((javax.swing.text.JTextComponent) campo(janela, "mensagens")).getText().isBlank(); } catch (Exception e) { synchronized (erros) { erros.add(e); } }
            });
        }
        passo("F8 confere as fórmulas", () -> {
            ((javax.swing.text.JTextComponent) campo(janela, "mensagens")).setText("");   // o teste da conferência, adiante, espera a mensagem dela
            return conferiu[0];
        });
        // ---- janelas de dados (0.22)
        passo("Fórmulas: escrever em português, validar, salvar e desfazer", () -> {
            JDialog d = new jano.jasperlivre.DialogoFormulas(janela, rel, null, () -> null, null, e -> { }, e -> { });
            boolean desenhou = desenhar((JComponent) d.getContentPane());
            invocar(d, "nova", jano.jasperlivre.Formulas.Tipo.VALOR);
            ((JTextField) campo(d, "nome")).setText("FAIXA");
            ((JTextArea) campo(d, "texto")).setText("se 2 > 1 então \"Alto\" senão \"Normal\"");
            boolean salvou = (Boolean) invocar(d, "salvar");
            boolean criou = rel.existe("variable", "FAIXA") && rel.xml().contains("/*= se 2 > 1");
            ((JTextArea) campo(d, "texto")).setText("se 2 > 1 \"Alto\"");
            boolean recusou = !(Boolean) invocar(d, "salvar") && ((JLabel) campo(d, "situacao")).getText().contains("então");
            d.dispose();
            rel.desfazer();
            return desenhou && salvou && criou && recusou && !rel.existe("variable", "FAIXA");
        });
        passo("Fórmulas: a condição pronta põe as aspas e abre o filtro", () -> {
            JDialog d = new jano.jasperlivre.DialogoFormulas(janela, rel, null, () -> null, null, e -> { }, e -> { });
            invocar(d, "nova", jano.jasperlivre.Formulas.Tipo.FILTRO);
            JComboBox<?> c = (JComboBox<?>) campo(d, "cCampo");
            String texto = null;
            for (org.w3c.dom.Element f : rel.campos()) if (f.getAttribute("class").equals("java.lang.String")) { texto = "{" + f.getAttribute("name") + "}"; break; }
            c.setSelectedItem(texto);
            ((JTextField) campo(d, "cValor")).setText("Beta");
            invocar(d, "acrescentarCondicao");
            String t = ((JTextArea) campo(d, "texto")).getText();
            boolean ok1 = t.equals(texto + " = \"Beta\"") && (Boolean) invocar(d, "salvar") && rel.xml().contains("<filterExpression>");
            d.dispose();
            rel.desfazer();
            return ok1 && !rel.xml().contains("<filterExpression>");
        });
        passo("Tabelas e campos: campo novo entra no SELECT, nos campos e na folha, num Ctrl+Z", () -> {
            String antes = rel.xml();
            jano.jasperlivre.DialogoTabelas d = new jano.jasperlivre.DialogoTabelas(janela, rel, n -> { try { chamar1(campo(janela, "dados"), "inserirColuna", n); } catch (Exception e) { throw new RuntimeException(e); } }, () -> { });
            boolean desenhou = desenhar((JComponent) d.getContentPane());
            jano.jasperlivre.ConsultaSql q = new jano.jasperlivre.ConsultaSql(rel.consulta());
            invocar(d, "aplicar", q.adicionarColuna("1", "CAMPO_NOVO"), "CAMPO_NOVO", "java.lang.Integer");
            d.dispose();
            boolean entrou = rel.consulta().contains("1 AS CAMPO_NOVO") && rel.existe("field", "CAMPO_NOVO") && rel.xml().contains("<![CDATA[$F{CAMPO_NOVO}]]>");
            rel.desfazer();
            return desenhou && entrou && rel.xml().equals(antes);
        });
        passo("Condições: a alternativa com período cria os dois parâmetros, e o Desfazer da janela volta tudo", () -> {
            String antes = rel.xml();
            jano.jasperlivre.DialogoTabelas d = new jano.jasperlivre.DialogoTabelas(janela, rel, n -> { }, () -> { });
            invocar(d, "mostrarCondicoes");
            boolean desenhou = desenhar((JComponent) d.getContentPane());
            jano.jasperlivre.CondicoesSql c = new jano.jasperlivre.CondicoesSql(new jano.jasperlivre.ConsultaSql(rel.consulta()));
            String periodo = jano.jasperlivre.CondicoesSql.escrever("p.data_emissao", jano.jasperlivre.CondicoesSql.Op.PERIODO, java.util.List.of("$P{D_INI}", "$P{D_FIM}"), jano.jasperlivre.CondicoesSql.Banco.PADRAO);
            invocar(d, "gravarCondicao", c.acrescentar(null, false, periodo), java.util.List.of(new String[]{"D_INI", "java.util.Date", "Data inicial"}, new String[]{"D_FIM", "java.util.Date", "Data final"}));
            Object painel = campo(d, "condicoes");
            java.util.Map<?, ?> valores = (java.util.Map<?, ?>) campo(painel, "valores");
            ((JTextField) valores.get("D_INI")).setText("01/12/2026");
            String falta = (String) invocar(painel, "resumo");
            ((JTextField) valores.get("D_FIM")).setText("31/12/2026");
            String filtra = (String) invocar(painel, "resumo");
            boolean criou = rel.existe("parameter", "D_INI") && rel.existe("parameter", "D_FIM") && desenhar((JComponent) d.getContentPane());
            ((JButton) campo(d, "desfazer")).doClick();
            d.dispose();
            return desenhou && criou && falta.contains("Falta D_FIM") && filtra.contains("busca pela opção 2") && rel.xml().equals(antes);
        });
        passo("Mapa de dependências e o aviso do que sai junto", () -> {
            JDialog d = new jano.jasperlivre.DialogoDependencias(janela, rel, rel.campos().get(0), e -> { });
            boolean desenhou = desenhar((JComponent) d.getContentPane());
            d.dispose();
            return desenhou;
        });
        passo("prévia de um DANFE: rotação, condições, bordas e imagens", () -> {
            java.nio.file.Path p = java.nio.file.Path.of("testes/relatorios/danfe-paisagem.jrxml").toAbsolutePath();
            jano.jasperlivre.Relatorio dn = new jano.jasperlivre.Relatorio(java.nio.file.Files.readString(p));
            jano.jasperlivre.Designer dz = new jano.jasperlivre.Designer();
            dz.setFont(janela.getFont());
            dz.setRelatorio(dn);
            dz.setPastaBase(p.getParent());
            dz.setPrevia(true);
            dz.setSize(dz.getPreferredSize());
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(dz.getWidth(), dz.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            dz.paint(img.getGraphics());
            // o canhoto girado escreve na vertical: o texto ocupa muito mais altura do que a palavra mais longa deitada
            double esc = 96 / 72.0;
            int x0 = (int) (194 + (20 + 738) * esc), y0 = (int) (24 + (9 + 120) * esc), escuros = 0;
            for (int y = y0; y < y0 + 440 * esc; y++)
                for (int x = x0; x < x0 + 14 * esc; x++) if ((img.getRGB(x, y) & 0xFF) < 120) { escuros++; break; }
            return escuros > 150;
        });
        passo("voltar ao designer", () -> { chamar(janela, "alternarPrevia", false); return true; });
        passo("aba XML", () -> { ((JTabbedPane) campo(janela, "abas")).setSelectedIndex(1); return true; });
        passo("voltar para o designer", () -> { ((JTabbedPane) campo(janela, "abas")).setSelectedIndex(0); return true; });
        passo("ajuda", () -> { jano.jasperlivre.Ajuda.mostrar(janela, "atalhos"); return true; });
        passo("visual moderno (FlatLaf), quando presente", () -> !jano.jasperlivre.Tema.temFlatLaf()
            || UIManager.getLookAndFeel().getName().contains("FlatLaf"));
        passo("elementos novos: criar, selecionar e desenhar", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            org.w3c.dom.Element tit = rel.bandaDaSecao("title");
            for (String t : new String[]{"image", "ellipse", "barcode", "qrcode", "frame", "subreport"}) {
                org.w3c.dom.Element novo = rel.novoElemento(tit, t, 0, 0, 80, 40, t.equals("image") ? "\"logo.png\"" : "\"123\"");
                dz.selecionar(novo);
                if (!desenhar(dz)) return false;
            }
            return true;
        });
        passo("seleção múltipla, alinhar, copiar e colar", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            java.util.List<org.w3c.dom.Element> det = jano.jasperlivre.Relatorio.elementos(rel.bandaDaSecao("detail"));
            dz.selecionarVarios(det);
            dz.alinhar("topo");
            String t = dz.copiar();
            return dz.colar(t).size() == det.size() && desenhar(dz);
        });
        passo("tema escuro e de volta ao claro", () -> {
            if (!jano.jasperlivre.Tema.temFlatLaf()) return true;
            chamar1(janela, "trocarTema", "escuro");
            boolean escuro = jano.jasperlivre.Tema.escuro() && desenhar((JComponent) designer);
            chamar1(janela, "trocarTema", "claro");
            return escuro && !jano.jasperlivre.Tema.escuro();
        });
        passo("estrutura: lista as seções e acompanha a seleção", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            Object est = campo(janela, "estrutura");
            JTree arvore = (JTree) campo(est, "arvore");
            org.w3c.dom.Element el = jano.jasperlivre.Relatorio.elementos(rel.bandaDaSecao("summary")).get(0);
            dz.selecionar(el);
            return arvore.getModel().getChildCount(arvore.getModel().getRoot()) == rel.faixas().size()
                && arvore.getSelectionCount() == 1;
        });
        passo("propriedades com estilo, impressão e avaliação", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            rel.novoEstilo("Teste");
            org.w3c.dom.Element tf = rel.novoElemento(rel.bandaDaSecao("summary"), "textField", 0, 0, 100, 20, "$V{TOTAL}");
            dz.selecionar(tf);
            JComponent props = (JComponent) campo(janela, "propriedades");
            return desenhar(props) && desenhar(dz);
        });
        passo("conferir fórmulas (F8)", () -> {
            rel.novoElemento(rel.bandaDaSecao("detail"), "textField", 0, 0, 100, 20, "$F{VALOR} * 2");
            Method m = janela.getClass().getDeclaredMethod("conferirRelatorio");
            m.setAccessible(true);
            m.invoke(janela);
            return true;
        });
        JTextArea msgs = (JTextArea) campo(janela, "mensagens");
        for (long fim = System.currentTimeMillis() + 30000; System.currentTimeMillis() < fim; Thread.sleep(200)) {
            String[] t = {""};
            SwingUtilities.invokeAndWait(() -> t[0] = msgs.getText());
            if (t[0].contains("Conferência das fórmulas")) break;
        }
        passo("problemas da conferência clicáveis nas mensagens", () -> {
            java.util.Map<?, ?> acoes = (java.util.Map<?, ?>) campo(janela, "acoesMensagem");
            return msgs.getText().contains("multiply") && !acoes.isEmpty();
        });
        passo("comparar versões: janela com as mudanças", () -> {
            jano.jasperlivre.Relatorio outra = new jano.jasperlivre.Relatorio(rel.xml());
            org.w3c.dom.Element t = jano.jasperlivre.Relatorio.elementos(outra.bandaDaSecao("title")).get(0);
            outra.definirMarkup(t, "html");
            jano.jasperlivre.DialogoComparacao dc = new jano.jasperlivre.DialogoComparacao(janela, outra, "antes", rel, "depois", e -> { });
            dc.setVisible(true);
            boolean ok = dc.mudancas().size() == 1 && desenhar((JComponent) dc.getContentPane());
            dc.dispose();
            return ok;
        });
        boolean temVersao = !jano.jasperlivre.Compilador.versoes().isEmpty();
        if (temVersao) {
            passo("prévia real (F6): abre e gera", () -> {
                // tira a fórmula com erro proposital do passo da conferência
                for (org.w3c.dom.Element el : jano.jasperlivre.Relatorio.elementos(rel.bandaDaSecao("detail")))
                    if (jano.jasperlivre.Relatorio.conteudo(el).contains("* 2")) rel.excluir(el);
                Method m = janela.getClass().getDeclaredMethod("previaReal");
                m.setAccessible(true);
                m.invoke(janela);
                return campo(janela, "dialogoPrevia") != null;
            });
            jano.jasperlivre.DialogoPrevia dp = (jano.jasperlivre.DialogoPrevia) campo(janela, "dialogoPrevia");
            for (long fim = System.currentTimeMillis() + 120000; System.currentTimeMillis() < fim; Thread.sleep(300)) {
                String[] st = {""};
                SwingUtilities.invokeAndWait(() -> st[0] = dp.status());
                if (st[0].startsWith("✔") || st[0].startsWith("✘")) break;
            }
            passo("prévia real: páginas geradas pelo JasperReports", () -> {
                boolean ok = dp.resultado() != null && dp.resultado().ok() && !dp.resultado().paginas.isEmpty() && desenhar((JComponent) dp.getContentPane());
                if (!ok) System.out.println("      status: " + dp.status());
                dp.dispose();
                return ok;
            });
        } else System.out.println("  - prévia real: nenhuma versão do JasperReports aqui (testada no CI)");
        passo("lista: ferramenta, propriedades, estrutura e conjuntos de dados", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            org.w3c.dom.Element sum = rel.bandaDaSecao("summary");
            org.w3c.dom.Element lista = rel.novoElemento(sum, "list", 0, 30, 300, 18, null);
            org.w3c.dom.Element ds = rel.conjuntos().get(0);
            rel.novoDadoEm(ds, "field", "PARCELA", "java.lang.String");
            org.w3c.dom.Element dentro = rel.novoElemento(lista, "textField", 0, 0, 80, 18, "$F{PARCELA}");
            dz.selecionar(lista);
            JComponent props = (JComponent) campo(janela, "propriedades");
            boolean secaoLista = false;
            for (Component c : ((Container) campo(props, "corpo")).getComponents())
                if (c instanceof JLabel && "LISTA".equals(((JLabel) c).getText())) secaoLista = true;
            dz.selecionar(dentro);
            JTree est = (JTree) campo(campo(janela, "estrutura"), "arvore");
            JTree dados = (JTree) campo(campo(janela, "dados"), "arvore");
            boolean temConjunto = false;
            for (int i = 0; i < dados.getRowCount(); i++) if (String.valueOf(dados.getPathForRow(i).getLastPathComponent()).startsWith("Conjuntos de dados")) temConjunto = true;
            return secaoLista && temConjunto && est.getSelectionCount() == 1 && desenhar(dz) && desenhar(props);
        });
        passo("tabela e gráfico: criar, propriedades e desenhar", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            org.w3c.dom.Element sum = rel.bandaDaSecao("summary");
            org.w3c.dom.Element tab = rel.novoElemento(sum, "table", 0, 60, 300, 38, null);
            dz.selecionar(tab);
            JComponent props = (JComponent) campo(janela, "propriedades");
            boolean secTabela = false;
            for (Component c : ((Container) campo(props, "corpo")).getComponents())
                if (c instanceof JLabel && "COLUNAS".equals(((JLabel) c).getText())) secTabela = true;
            if (!desenhar(dz) || !desenhar(props)) return false;
            org.w3c.dom.Element cel = jano.jasperlivre.Relatorio.celula(jano.jasperlivre.Relatorio.colunas(tab).get(0), "detailCell");
            dz.selecionar(jano.jasperlivre.Relatorio.elementos(cel).get(0));
            if (!desenhar(dz) || !desenhar(props)) return false;
            boolean ok = secTabela;
            for (String[] g : jano.jasperlivre.Relatorio.GRAFICOS) {
                org.w3c.dom.Element gr = rel.novoElemento(sum, g[0], 320, 60, 200, 120, null);
                dz.selecionar(gr);
                ok &= desenhar(dz) && desenhar(props);
            }
            return ok;
        });
        passo("tabela cruzada: criar, propriedades e desenhar", () -> {
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            org.w3c.dom.Element cz = rel.novoElemento(rel.bandaDaSecao("summary"), "crosstab", 0, 200, 250, 60, null);
            dz.selecionar(cz);
            JComponent props = (JComponent) campo(janela, "propriedades");
            boolean secao = false;
            for (Component c : ((Container) campo(props, "corpo")).getComponents())
                if (c instanceof JLabel && "VALOR".equals(((JLabel) c).getText())) secao = true;
            if (!desenhar(dz) || !desenhar(props)) return false;
            org.w3c.dom.Element cc = (org.w3c.dom.Element) jano.jasperlivre.Relatorio.celulasDaCruzada(cz).get(0)[0];
            dz.selecionar(jano.jasperlivre.Relatorio.elementos(cc).get(0));
            return secao && desenhar(dz) && desenhar(props);
        });
        passo("assistente de relatório novo: lista com grupos a partir de um SELECT", () -> {
            java.lang.reflect.Constructor<jano.jasperlivre.DialogoNovo> k = jano.jasperlivre.DialogoNovo.class.getDeclaredConstructor(Window.class);
            k.setAccessible(true);
            jano.jasperlivre.DialogoNovo dn = k.newInstance(janela);
            ((JTextArea) campo(dn, "sql")).setText("SELECT c.nome AS CLIENTE, p.valor_total AS VALOR_TOTAL, p.data AS DATA FROM pedidos p");
            Method ler = dn.getClass().getDeclaredMethod("lerCampos"); ler.setAccessible(true); ler.invoke(dn);
            ((JList<?>) campo(dn, "modelos")).setSelectedIndex(1);
            boolean desenhou = desenhar((JComponent) dn.getContentPane());
            Method criar = dn.getClass().getDeclaredMethod("criar"); criar.setAccessible(true); criar.invoke(dn);
            String xmlNovo = (String) campo(dn, "resultado");
            if (xmlNovo == null) return false;
            Method carregar = janela.getClass().getDeclaredMethod("carregar", String.class, Path.class);
            carregar.setAccessible(true);
            carregar.invoke(janela, xmlNovo, null);
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            return desenhou && r.grupos().size() == 1 && r.campos().size() == 3 && desenhar((JComponent) designer);
        });
        passo("fontes do relatório: lista e situação no PDF", () -> {
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            jano.jasperlivre.DialogoFontes df = new jano.jasperlivre.DialogoFontes(janela, r, null);
            JTable t = (JTable) campo(df, "tabela");
            boolean ok = t.getRowCount() >= 1 && desenhar((JComponent) df.getContentPane());
            df.dispose();
            return ok;
        });
        passo("configurar página: abre, aceita medidas digitadas sem Enter e recusa margens maiores que a página", () -> {
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            jano.jasperlivre.DialogoPagina dp = new jano.jasperlivre.DialogoPagina(janela, r);   // antes, nem abria
            JSpinner largura = (JSpinner) campo(dp, "largura"), altura = (JSpinner) campo(dp, "altura"),
                esq = (JSpinner) campo(dp, "esq"), dir = (JSpinner) campo(dp, "dir");
            ((JSpinner.DefaultEditor) largura.getEditor()).getTextField().setText("297");
            ((JSpinner.DefaultEditor) altura.getEditor()).getTextField().setText("210");
            Method validar = dp.getClass().getDeclaredMethod("validar");
            validar.setAccessible(true);
            boolean aceitou = (boolean) validar.invoke(dp);
            boolean digitado = Math.abs(((Number) largura.getValue()).doubleValue() - 297) < 0.01
                && Math.abs(((Number) altura.getValue()).doubleValue() - 210) < 0.01
                && ((JRadioButton) campo(dp, "paisagem")).isSelected();   // 297 × 210 mm: A4 deitado, paisagem
            esq.setValue(150.0); dir.setValue(150.0);
            javax.swing.Timer fecha = new javax.swing.Timer(300, e -> { for (Window w : Window.getWindows()) if (w instanceof JDialog j && w != dp && w.isShowing()) j.dispose(); });
            fecha.start();
            boolean recusou = !(boolean) validar.invoke(dp);
            fecha.stop();      // senão ele fecharia as janelas das próximas etapas
            dp.dispose();
            return aceitou && digitado && recusou;
        });
        passo("abrir relatório com sub-relatório", () -> {
            Method m = janela.getClass().getMethod("abrir", Path.class);
            m.invoke(janela, Path.of("testes/relatorios/pedido-com-itens.jrxml").toAbsolutePath());
            return ((jano.jasperlivre.Relatorio) campo(janela, "rel")).subrelatorios().size() == 1;
        });
        passo("sub-relatório: desenho dele na caixa e propriedades com parâmetros e valores devolvidos", () -> {
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) campo(janela, "designer");
            org.w3c.dom.Element sub = r.subrelatorios().get(0);
            dz.selecionar(sub);
            JComponent props = (JComponent) campo(janela, "propriedades");
            boolean devolvidos = false;
            for (Component c : ((Container) campo(props, "corpo")).getComponents())
                if (c instanceof JLabel && ((JLabel) c).getText().startsWith("Valores devolvidos")) devolvidos = true;
            return r.subrelatorio(sub) != null && devolvidos && desenhar(dz) && desenhar(props);
        });
        passo("abrir o sub-relatório numa aba da mesma janela", () -> {
            jano.jasperlivre.Relatorio r = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            JTabbedPane docs = (JTabbedPane) campo(janela, "abasDocumentos");
            int antes = docs.getTabCount();
            Method m = janela.getClass().getDeclaredMethod("abrirSubrelatorio", org.w3c.dom.Element.class);
            m.setAccessible(true);
            m.invoke(janela, r.subrelatorios().get(0));
            jano.jasperlivre.Relatorio agora = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            return docs.getTabCount() == antes + 1 && agora != r && agora.nome().toLowerCase().contains("itens") && desenhar((JComponent) designer);
        });
        passo("abas: voltar ao relatório principal, abrir de novo não duplica, fechar a aba", () -> {
            JTabbedPane docs = (JTabbedPane) campo(janela, "abasDocumentos");
            int n = docs.getTabCount();
            docs.setSelectedIndex(n - 2);
            jano.jasperlivre.Relatorio principal = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            boolean voltou = principal.subrelatorios().size() == 1;
            ((jano.jasperlivre.Janela) janela).abrir(Path.of("testes/relatorios/pedido-com-itens.jrxml").toAbsolutePath());
            boolean semDuplicar = docs.getTabCount() == n;
            docs.setSelectedIndex(n - 1);
            Method f = janela.getClass().getDeclaredMethod("fecharDocumento", Class.forName("jano.jasperlivre.Janela$Documento"));
            f.setAccessible(true);
            f.invoke(janela, campo(janela, "atual"));
            return voltou && semDuplicar && docs.getTabCount() == n - 1 && desenhar((JComponent) designer);
        });

        // Ponte Jano: as ações que o Aprendiz pede rodam fora da thread da interface (como na ponte de verdade)
        {
            Method ex = janela.getClass().getDeclaredMethod("executarPonte", String.class, java.util.Map.class, boolean.class);
            ex.setAccessible(true);
            java.util.function.BiFunction<String, java.util.Map<String, Object>, Integer> pedir = (acao, p) -> {
                try { return ((jano.jasperlivre.Ponte.Resposta) ex.invoke(janela, acao, p, false)).status(); }
                catch (Exception e) { synchronized (erros) { erros.add(e); } return -1; }
            };
            int criar = pedir.apply("criar_relatorio", java.util.Map.of("titulo", "Clientes da ponte", "campos", "nome, cidade"));
            int campo = pedir.apply("adicionar_campo", java.util.Map.of("nome", "valor"));
            int descrever = pedir.apply("descrever_relatorio", java.util.Map.of());
            int remover = pedir.apply("remover_campo", java.util.Map.of("nome", "valor"));
            int desconhecida = pedir.apply("voar", java.util.Map.of());
            boolean ok = criar == 200 && campo == 200 && descrever == 200 && remover == 200 && desconhecida == 400;
            System.out.println((ok ? "  ✓ " : "  ✘ ") + "Ponte Jano: criar relatório, adicionar e remover campo, descrever ("
                + criar + ", " + campo + ", " + descrever + ", " + remover + ", " + desconhecida + ")");
            if (!ok) synchronized (erros) { erros.add(new AssertionError("Ponte Jano")); }
            // consultas da 0.21: o que o Aprendiz mostra do relatório aberto
            java.util.function.BiFunction<String, java.util.Map<String, Object>, String> ler = (acao, p) -> {
                try { return String.valueOf(((jano.jasperlivre.Ponte.Resposta) ex.invoke(janela, acao, p, false)).corpo().get("mensagem")); }
                catch (Exception e) { synchronized (erros) { erros.add(e); } return ""; }
            };
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select nome,\n  cidade\nfrom clientes"));
            String sql = ler.apply("mostrar_consulta", java.util.Map.of()), campos = ler.apply("listar_campos", java.util.Map.of());
            String umCampo = ler.apply("listar_campos", java.util.Map.of("nome", "CIDADE")), nenhum = ler.apply("listar_campos", java.util.Map.of("nome", "xyz"));
            String params = ler.apply("listar_parametros", java.util.Map.of()), vars = ler.apply("listar_variaveis", java.util.Map.of());
            String resumo = ler.apply("descrever_relatorio", java.util.Map.of());
            boolean ok21 = sql.contains("```sql\nselect nome,\n  cidade\nfrom clientes\n```") && campos.contains("campos: 2") && campos.contains("**nome** (texto)")
                && umCampo.equals("- **cidade** (texto)") && nenhum.contains("Não achei **xyz**") && nenhum.contains("**cidade**")
                && params.contains("parâmetros") && vars.contains("variáveis") && resumo.contains("Margens") && resumo.contains("`select nome, cidade from clientes`");
            System.out.println((ok21 ? "  ✓ " : "  ✘ ") + "Ponte Jano 0.21: mostrar a consulta, listar campos, parâmetros e variáveis");
            if (!ok21) {
                System.out.println(String.join("\n---\n", sql, campos, umCampo, nenhum, params, vars, resumo));
                synchronized (erros) { erros.add(new AssertionError("Ponte Jano 0.21")); }
            }
            // 0.23: condições, fórmulas e dependências, em português
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select c.nome,\n  c.cidade,\n  c.dt_cad cadastro\nfrom clientes c where (c.ativo = 1 or c.nome = $P{NOME})"));
            pedir.apply("adicionar_campo", java.util.Map.of("nome", "cadastro", "tipo", "data"));
            int periodo = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "data"));      // o único campo de data
            int contem = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "cidad", "tipo", "contém"));
            int semCampo = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "xyz")), dataContem = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "cadastro", "tipo", "contém"));
            String sql23 = ler.apply("mostrar_consulta", java.util.Map.of()), condicoes = ler.apply("explicar_condicoes", java.util.Map.of());
            int formula = pedir.apply("criar_formula", java.util.Map.of("formula", "saudação = \"Sr. \" + {nome}")), repetida = pedir.apply("criar_formula", java.util.Map.of("formula", "SAUDACAO = 1"));
            int semIgual = pedir.apply("criar_formula", java.util.Map.of("formula", "margem")), semEsse = pedir.apply("criar_formula", java.util.Map.of("formula", "X = {nada}"));
            String explica = ler.apply("explicar_formulas", java.util.Map.of("nome", "Saudação")), deps = ler.apply("mostrar_dependencias", java.util.Map.of("nome", "nome"));
            String semUso = ler.apply("listar_sem_uso", java.util.Map.of()), novas = ler.apply("mostrar_novidades", java.util.Map.of());
            boolean ok23 = periodo == 200 && contem == 200 && semCampo == 409 && dataContem == 400 && formula == 200 && repetida == 400 && semIgual == 400 && semEsse == 400
                && sql23.contains("c.dt_cad >= CAST($P{cadastro_INI} AS DATE) AND c.dt_cad < CAST($P{cadastro_FIM} AS DATE) + 1");
            ok23 = ok23 && sql23.contains("c.cidade LIKE $P{cidade}") && sql23.contains("(c.ativo = 1 or c.nome = $P{NOME})")
                && condicoes.contains("    QUALQUER UMA destas basta:\n        Opção 1: ativo é igual a 1") && condicoes.contains("**nenhuma linha vem**")
                && explica.contains("\"Sr. \" + {nome}") && explica.contains("campo **nome**") && deps.contains("fórmula **saudacao**") && semUso.contains("saudacao") && novas.contains("JasperLivre " + jano.jasperlivre.App.VERSAO);
            // com a janela da consulta aberta, ela se atualiza; com a de fórmulas, a mudança é recusada
            int abre = pedir.apply("abrir_tela", java.util.Map.of("tela", "condições")), comJanela = -1, comFormulas = -1;
            String visto = "";
            for (int passo = 0; passo < 2; passo++) {
                Dialog d = null;
                for (int i = 0; i < 400 && d == null; i++) { Thread.sleep(50); for (Window w : Window.getWindows()) if (w instanceof Dialog x && x.isShowing() && x.isModal()) d = x; }
                if (d == null) break;
                if (passo == 0) {
                    comJanela = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "nome"));
                    visto = String.valueOf(((JTextArea) campo(d, "sql")).getText());
                } else comFormulas = pedir.apply("adicionar_condicao", java.util.Map.of("campo", "nome"));
                SwingUtilities.invokeAndWait(d::dispose);
                if (passo == 0) pedir.apply("abrir_tela", java.util.Map.of("tela", "fórmulas"));
            }
            ok23 = ok23 && abre == 200 && comJanela == 200 && visto.contains("c.nome = $P{nome}") && comFormulas == 400;
            System.out.println((ok23 ? "  ✓ " : "  ✘ ") + "Ponte Jano 0.23: condições, fórmulas, dependências e janelas abertas");
            if (!ok23) {
                System.out.println(String.join("\n---\n", periodo + " " + contem + " " + semCampo + " " + dataContem + " " + formula + " " + repetida + " " + semIgual + " " + semEsse + " " + abre + " " + comJanela + " " + comFormulas, sql23, condicoes, explica, deps, semUso, visto));
                synchronized (erros) { erros.add(new AssertionError("Ponte Jano 0.23")); }
            }
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select nome,\n  cidade\nfrom clientes"));
            // mudar uma fórmula, sem deixar que ela use a si mesma; e o banco dito na frase
            pedir.apply("criar_formula", java.util.Map.of("formula", "tratamento = \"Sr. \" + {nome}"));
            String mudou = ler.apply("mudar_formula", java.util.Map.of("formula", "tratamento = \"Dr. \" + {nome}")), explicou = ler.apply("explicar_formulas", java.util.Map.of("nome", "tratamento"));
            int laco = pedir.apply("mudar_formula", java.util.Map.of("formula", "tratamento = {@tratamento} + \"!\"")), semFormula = pedir.apply("mudar_formula", java.util.Map.of("formula", "nenhuma = 1"));
            java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userNodeForPackage(jano.jasperlivre.App.class);
            String bancoAntes = prefs.get("condicoes.banco.nome", null);
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select c.nome, c.cidade, c.dt_cad cadastro from clientes c"));
            String oracle = ler.apply("adicionar_condicao", java.util.Map.of("campo", "cadastro", "banco", "Oracle")), sqlOracle = ler.apply("mostrar_consulta", java.util.Map.of());
            // 1.0: o sistema que envia a data como texto; a condição seguinte segue o jeito da que já existe
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select c.nome, c.cidade, c.dt_cad cadastro, c.dt_ped pedido from clientes c"));
            pedir.apply("adicionar_campo", java.util.Map.of("nome", "pedido", "tipo", "data"));
            String emTexto = ler.apply("adicionar_condicao", java.util.Map.of("campo", "pedido", "banco", "Oracle", "datas", "como texto")), sqlTexto = ler.apply("mostrar_consulta", java.util.Map.of());
            String paramsTexto = ler.apply("listar_parametros", java.util.Map.of());
            if (bancoAntes == null) prefs.remove("condicoes.banco.nome"); else prefs.put("condicoes.banco.nome", bancoAntes);
            boolean okMudar = mudou.contains("Sr.") && mudou.contains("Dr.") && explicou.contains("Dr.") && !explicou.contains("Sr.") && laco == 400 && semFormula == 400 && oracle.contains("**Oracle**") && sqlOracle.contains(">= TRUNC($P{") && sqlOracle.contains("}) + 1")
                && emTexto.contains("**texto**") && sqlTexto.contains("c.dt_ped >= TO_DATE(SUBSTR(TRIM($P{pedido_INI})");
            System.out.println((okMudar ? "  ✓ " : "  ✘ ") + "Ponte Jano 0.23: mudar fórmula e escolher o banco");
            if (!okMudar) {
                System.out.println(String.join("\n---\n", mudou, explicou, laco + " " + semFormula, oracle, sqlOracle, emTexto, sqlTexto, paramsTexto));
                synchronized (erros) { erros.add(new AssertionError("Ponte Jano 0.23: mudar fórmula e escolher o banco")); }
            }
            // tirar condições: o período inteiro, uma opção do OU, o que não existe e a última
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select c.nome, c.cidade, c.dt_cad cadastro from clientes c where c.dt_cad >= $P{cadastro_INI} AND c.dt_cad < CAST($P{cadastro_FIM} AS DATE) + 1 and (c.ativo = 1 or c.cidade = $P{cidade})"));
            String tirou = ler.apply("remover_condicao", java.util.Map.of("campo", "cadastro")), sql1 = ler.apply("mostrar_consulta", java.util.Map.of());
            int nada = pedir.apply("remover_condicao", java.util.Map.of("campo", "nome"));
            String tirou2 = ler.apply("remover_condicao", java.util.Map.of("campo", "cidade")), tirou3 = ler.apply("remover_condicao", java.util.Map.of("campo", "ativo")), sql3 = ler.apply("mostrar_consulta", java.util.Map.of());
            boolean okTirar = tirou.contains("cadastro_INI** e **cadastro_FIM**") && !sql1.contains("cadastro_INI") && sql1.contains("c.ativo = 1 or c.cidade = $P{cidade}") && nada == 409
                && tirou2.contains("QUALQUER UMA") && tirou3.contains("sem condições") && !sql3.toLowerCase().contains("where");
            System.out.println((okTirar ? "  ✓ " : "  ✘ ") + "Ponte Jano 0.23: tirar condições");
            if (!okTirar) {
                System.out.println(String.join("\n---\n", tirou, sql1, nada + "", tirou2, tirou3, sql3));
                synchronized (erros) { erros.add(new AssertionError("Ponte Jano 0.23: tirar condições")); }
            }
            pedir.apply("definir_consulta", java.util.Map.of("sql", "select nome,\n  cidade\nfrom clientes"));
            // ações da 0.19: grupos, totais, numeração, título, parâmetro e conferência; o resultado tem de compilar (etapa 3)
            int[] r19 = {
                pedir.apply("adicionar_campo", java.util.Map.of("nome", "valor_total", "tipo", "decimal")),
                pedir.apply("agrupar_por", java.util.Map.of("campo", "cidade")),
                pedir.apply("agrupar_por", java.util.Map.of("campo", "cidade")),
                pedir.apply("adicionar_total", java.util.Map.of("campo", "valor_total")),
                pedir.apply("adicionar_total", java.util.Map.of("campo", "valor_total", "onde", "grupo")),
                pedir.apply("adicionar_total", java.util.Map.of("campo", "nome")),
                pedir.apply("agrupar_por", java.util.Map.of("campo", "inexistente")),
                pedir.apply("numerar_paginas", java.util.Map.of()),
                pedir.apply("numerar_paginas", java.util.Map.of()),
                pedir.apply("mudar_titulo", java.util.Map.of("titulo", "Clientes por cidade")),
                pedir.apply("adicionar_parametro", java.util.Map.of("nome", "data_inicial", "tipo", "data")),
                pedir.apply("conferir_formulas", java.util.Map.of())};
            int[] esperado = {200, 200, 200, 200, 200, 400, 409, 200, 200, 200, 200, 200};
            boolean ok19 = java.util.Arrays.equals(r19, esperado);
            System.out.println((ok19 ? "  ✓ " : "  ✘ ") + "Ponte Jano 0.19: agrupar, totais, numerar páginas, título, parâmetro e conferir "
                + java.util.Arrays.toString(r19));
            if (!ok19) synchronized (erros) { erros.add(new AssertionError("Ponte Jano 0.19")); }
            passo("Ponte Jano 0.19: gravar o relatório montado pelo Aprendiz para a compilação real", () -> {
                Object atual = campo(janela, "atual");
                java.lang.reflect.Field mod = atual.getClass().getDeclaredField("rel");
                mod.setAccessible(true);
                String xml = ((jano.jasperlivre.Relatorio) mod.get(atual)).texto();
                java.nio.file.Files.createDirectories(java.nio.file.Paths.get("build/testes"));
                java.nio.file.Files.writeString(java.nio.file.Paths.get("build/testes/ponte-aprendiz.jrxml"), xml);
                return xml.contains("Grupo_cidade") && xml.contains("TOTAL_valor_total") && xml.contains("evaluationTime=\"Report\"")
                    && xml.contains("data_inicial") && xml.contains("Clientes por cidade");
            });
            passo("Ponte Jano: fechar o relatório criado", () -> {
                JTabbedPane docs = (JTabbedPane) campo(janela, "abasDocumentos");
                Object atual = campo(janela, "atual");
                java.lang.reflect.Field mod = atual.getClass().getDeclaredField("rel");
                mod.setAccessible(true);
                ((jano.jasperlivre.Relatorio) mod.get(atual)).marcarSalvo();
                Method f = janela.getClass().getDeclaredMethod("fecharDocumento", Class.forName("jano.jasperlivre.Janela$Documento"));
                f.setAccessible(true);
                int n = docs.getTabCount();
                f.invoke(janela, atual);
                return docs.getTabCount() == n - 1;
            });
        }

        passo("formato do JasperReports 7: designer, elemento reservado, ferramentas e aba XML", () -> {
            // build/testes/formato7/vendas.jrxml é gravado pelo TestesModelo (etapa 1)
            Path f7 = Path.of("build/testes/formato7/vendas.jrxml").toAbsolutePath();
            if (!java.nio.file.Files.exists(f7)) return true;
            ((jano.jasperlivre.Janela) janela).abrir(f7);
            jano.jasperlivre.Relatorio r7 = (jano.jasperlivre.Relatorio) campo(janela, "rel");
            if (r7 == null || !r7.formato7() || r7.soXml() != null) return false;
            jano.jasperlivre.Designer dz = (jano.jasperlivre.Designer) designer;
            if (!desenhar(dz)) return false;
            org.w3c.dom.Element reservado = null;
            for (jano.jasperlivre.Relatorio.Faixa fx : r7.faixas())
                for (org.w3c.dom.Element el : jano.jasperlivre.Relatorio.elementos(fx.banda))
                    if (jano.jasperlivre.Formato7.ehReservado(el)) reservado = el;
            if (reservado == null) return false;
            dz.selecionar(reservado);
            if (!desenhar(dz)) return false;
            @SuppressWarnings("unchecked")
            java.util.Map<String, JToggleButton> fer = (java.util.Map<String, JToggleButton>) campo(janela, "ferramentas");
            boolean bloqueadas = !fer.get("grafico").isEnabled() && !fer.get("tabela").isEnabled() && fer.get("texto").isEnabled();
            JTabbedPane abas = (JTabbedPane) campo(janela, "abas");
            abas.setSelectedIndex(1);
            String xml = ((javax.swing.text.JTextComponent) campo(janela, "xml")).getText();
            abas.setSelectedIndex(0);
            boolean xml7 = xml.contains("kind=\"chart\"") && !xml.contains("<reportElement");
            JTabbedPane docs = (JTabbedPane) campo(janela, "abasDocumentos");
            Method f = janela.getClass().getDeclaredMethod("fecharDocumento", Class.forName("jano.jasperlivre.Janela$Documento"));
            f.setAccessible(true);
            int n = docs.getTabCount();
            f.invoke(janela, campo(janela, "atual"));
            return bloqueadas && xml7 && docs.getTabCount() == n - 1;
        });

        Thread.sleep(1500);
        SwingUtilities.invokeAndWait(() -> { });
        synchronized (erros) {
            for (Throwable e : erros) { System.out.println("  ✘ exceção: " + e); e.printStackTrace(System.out); }
            System.out.println(erros.isEmpty() ? "\nInterface sem erros." : "\nA interface lançou exceções.");
            System.exit(erros.isEmpty() ? 0 : 1);
        }
    }

    /**
     * Se o teste não terminar em N segundos, mostra as janelas abertas (um diálogo modal esquecido
     * trava tudo) e onde cada thread está parada, e encerra com erro, em vez de travar o CI.
     */
    private static void vigia(int segundos) {
        Thread t = new Thread(() -> {
            try { Thread.sleep(segundos * 1000L); } catch (InterruptedException e) { return; }
            System.out.println("\n  ✘ o teste da interface passou de " + segundos + " s: provavelmente travou.");
            System.out.println("  Janelas abertas:");
            for (Window w : Window.getWindows())
                if (w.isShowing()) System.out.println("    - " + w.getClass().getSimpleName() + ": "
                    + (w instanceof Frame ? ((Frame) w).getTitle() : w instanceof Dialog ? ((Dialog) w).getTitle() : ""));
            System.out.println("  Threads:");
            Thread.getAllStackTraces().forEach((th, pilha) -> {
                if (!th.getName().startsWith("AWT") && !th.getName().equals("main") && !th.getName().startsWith("Java2D")) return;
                System.out.println("    " + th.getName() + " (" + th.getState() + ")");
                for (int i = 0; i < Math.min(pilha.length, 12); i++) System.out.println("        at " + pilha[i]);
            });
            System.out.flush();
            Runtime.getRuntime().halt(1);
        }, "vigia");
        t.setDaemon(true);
        t.start();
    }

    interface Passo { boolean executar() throws Exception; }

    private static void passo(String nome, Passo p) throws Exception {
        boolean[] ok = {false};
        SwingUtilities.invokeAndWait(() -> {
            try { ok[0] = p.executar(); } catch (Exception e) { synchronized (erros) { erros.add(e); } }
        });
        System.out.println((ok[0] ? "  ✓ " : "  ✘ ") + nome);
        if (!ok[0]) synchronized (erros) { erros.add(new AssertionError(nome)); }
    }

    private static JFrame esperarJanela() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            for (Frame f : Frame.getFrames()) if (f instanceof JFrame && f.isShowing()) { Thread.sleep(800); return (JFrame) f; }
            Thread.sleep(100);
        }
        throw new IllegalStateException("a janela não abriu");
    }

    private static boolean desenhar(JComponent c) {
        Dimension d = c.getPreferredSize();
        BufferedImage img = new BufferedImage(Math.max(1, d.width), Math.max(1, d.height), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.setSize(d);
        c.paint(g);
        g.dispose();
        return img.getRGB(d.width / 2, d.height / 2) != 0;
    }

    /** Chama um método pelo nome e pela quantidade de argumentos. */
    private static Object invocar(Object o, String nome, Object... args) throws Exception {
        for (Method m : o.getClass().getDeclaredMethods()) if (m.getName().equals(nome) && m.getParameterCount() == args.length) { m.setAccessible(true); return m.invoke(o, args); }
        throw new NoSuchMethodException(nome);
    }

    private static Object campo(Object o, String nome) throws Exception {
        Field f = o.getClass().getDeclaredField(nome);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void chamar1(Object o, String nome, String valor) throws Exception {
        Method m = o.getClass().getDeclaredMethod(nome, String.class);
        m.setAccessible(true);
        m.invoke(o, valor);
    }

    private static void chamar(Object o, String nome, boolean valor) throws Exception {
        Method m = o.getClass().getDeclaredMethod(nome, boolean.class);
        m.setAccessible(true);
        m.invoke(o, valor);
    }
}
