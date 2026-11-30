import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import jano.jasperlivre.Relatorio;
import org.w3c.dom.Element;

/**
 * Testes do modelo do relatório (sem interface): ler, editar, desfazer e gravar .jrxml.
 * Os relatórios gerados aqui (build/testes/*.jrxml) são compilados de verdade com o
 * JasperReports no passo 3 de ferramentas/testar.sh, o que prova que o XML gravado é aceito pela biblioteca.
 */
public class TestesModelo {

    private static int falhas, total;

    static void conferir(String nome, boolean condicao) {
        total++;
        if (condicao) System.out.println("  ✓ " + nome);
        else { falhas++; System.out.println("  ✘ " + nome); }
    }

    public static void main(String[] args) throws Exception {
        String original = Files.readString(Path.of("testes/relatorios/pedidos.jrxml"));
        Files.createDirectories(Path.of("build/testes"));

        // ---------------------------------------------------------------- leitura e gravação
        Relatorio r = new Relatorio(original);
        String x1 = r.xml();
        conferir("gravar e ler de novo dá o mesmo XML", x1.equals(new Relatorio(x1).xml()));
        conferir("textos e expressões continuam em CDATA", x1.contains("<![CDATA[$F{VALOR}]]>"));
        conferir("lê a versão do cabeçalho do Jaspersoft Studio", "6.21.3".equals(Relatorio.versaoDeclarada(original)));
        conferir("não confunde com o formato 7", !r.formato7());

        List<String> faixas = r.faixas().stream().map(f -> f.secao).toList();
        conferir("seções na ordem de impressão, com grupos", faixas.equals(List.of(
            "title", "columnHeader", "groupHeader", "detail", "groupFooter", "pageFooter", "summary")));

        // ---------------------------------------------------------------- página
        conferir("A4 retrato", r.larguraPagina() == 595 && r.alturaPagina() == 842 && !r.paisagem());
        r.definirPagina(842, 595, true, 20, 20, 20, 20);
        conferir("paisagem recalcula a largura útil", r.paisagem() && r.larguraColuna() == 802);
        r.desfazer();
        conferir("desfazer volta para retrato", !r.paisagem() && r.larguraColuna() == 555);
        r.refazer();
        conferir("refazer volta para paisagem", r.paisagem());

        // ---------------------------------------------------------------- elementos
        Element detalhe = r.bandaDaSecao("detail");
        int antes = Relatorio.elementos(detalhe).size();
        Element alto = r.novoElemento(detalhe, "staticText", 600, 30, 100, 20, "Observação");
        conferir("criar elemento", Relatorio.elementos(detalhe).size() == antes + 1);
        conferir("a seção cresce quando o elemento passa da altura", Relatorio.altura(detalhe) >= 50);
        r.definirFonte(alto, "isBold", "true");
        r.definirAlinhamento(alto, "Center");
        r.definirBorda(alto, true);
        String xmlEl = r.xml();
        int iRe = xmlEl.indexOf("Observação");
        conferir("borda, estilo e texto na ordem exigida pelo schema",
            xmlEl.lastIndexOf("<box>", iRe) < xmlEl.lastIndexOf("<textElement", iRe) && xmlEl.lastIndexOf("<textElement", iRe) < iRe);

        Element campo = r.novoElemento(detalhe, "textField", 710, 30, 90, 20, "$F{VALOR}");
        r.definirAtributo(campo, "pattern", "#,##0.00", null);
        r.definirAtributo(campo, "textAdjust", "StretchHeight", null);
        Element dup = r.duplicar(campo);
        conferir("duplicar desloca a cópia", Relatorio.num(Relatorio.reportElement(dup), "x", 0) == 720);
        r.excluir(dup);

        Element resumo = r.bandaDaSecao("summary");
        r.moverParaBanda(alto, resumo, 2);
        conferir("mover elemento para outra seção", alto.getParentNode() == resumo);
        r.alterado();

        r.novoElemento(r.bandaDaSecao("title"), "line", 0, 56, 802, 1, null);
        r.novoElemento(r.bandaDaSecao("summary"), "rectangle", 0, 0, 200, 30, null);

        // ---------------------------------------------------------------- seções
        r.criarSecao("pageHeader", 30);
        conferir("criar seção na posição certa", r.faixas().get(1).secao.equals("pageHeader"));
        r.criarSecao("noData", 20);
        r.removerSecao("noData");
        conferir("remover seção", !r.temSecao("noData"));

        // ---------------------------------------------------------------- dados
        conferir("colunas do SELECT (alias, tabela.coluna, alias sem AS)",
            Relatorio.colunasDoSelect(r.consulta()).equals(List.of("CLIENTE", "numero", "DATA", "VALOR")));
        conferir("SELECT com função e subconsulta",
            Relatorio.colunasDoSelect("select count(*) total, (select max(x) from t) maior, upper(nome) as NOME from a")
                .equals(List.of("total", "maior", "NOME")));
        r.novoDado("field", "OBS", "java.lang.String", "Observação do pedido");
        r.novoDado("parameter", "P_TITULO", "java.lang.String", null);
        conferir("criar campo e parâmetro", r.existe("field", "OBS") && r.existe("parameter", "P_TITULO"));
        r.definirConsulta(r.consulta() + " ORDER BY c.nome");
        conferir("alterar a consulta", r.consulta().endsWith("ORDER BY c.nome"));

        r.marcarVersao("teste", "6.21.3");
        String editado = r.xml();
        conferir("cabeçalho com a versão do JasperReports", "6.21.3".equals(Relatorio.versaoDeclarada(editado)));
        Files.writeString(Path.of("build/testes/editado.jrxml"), editado);

        // ---------------------------------------------------------------- relatório novo
        Relatorio novo = new Relatorio(Relatorio.modeloNovo());
        conferir("relatório novo tem título, cabeçalho, detalhe e rodapé",
            novo.temSecao("title") && novo.temSecao("columnHeader") && novo.temSecao("detail") && novo.temSecao("pageFooter"));
        Files.writeString(Path.of("build/testes/novo.jrxml"), novo.xml());

        // ---------------------------------------------------------------- sub-relatórios
        Relatorio comItens = new Relatorio(Files.readString(Path.of("testes/relatorios/pedido-com-itens.jrxml")));
        List<Element> subs = comItens.subrelatorios();
        conferir("encontra o sub-relatório", subs.size() == 1);
        Element sub = subs.get(0);
        conferir("nome do arquivo tirado da expressão", "pedido-itens.jasper".equals(Relatorio.arquivoSubrelatorio(sub)));
        conferir("parâmetros passados ao sub-relatório", Relatorio.parametrosSubrelatorio(sub).size() == 1
            && Relatorio.parametrosSubrelatorio(sub).get(0)[0].equals("PEDIDO"));
        conferir("origem dos dados (conexão)", "Conexão".equals(Relatorio.origemSubrelatorio(sub)[0]));
        comItens.definirExpressao(sub, "subreportExpression", "$P{SUBREPORT_DIR} + \"relatorios\\\\itens_v2.jasper\"");
        conferir("nome do arquivo sem a pasta (Windows)", "itens_v2.jasper".equals(Relatorio.arquivoSubrelatorio(sub)));
        comItens.definirExpressao(sub, "subreportExpression", "$P{SUB_ITENS}");
        conferir("expressão sem nome fixo", Relatorio.arquivoSubrelatorio(sub) == null);

        // ---------------------------------------------------------------- XML inválido
        boolean recusou;
        try { new Relatorio("<relatorio/>"); recusou = false; } catch (Exception e) { recusou = true; }
        conferir("recusa arquivo que não é JRXML", recusou);

        System.out.println("\n" + (total - falhas) + " de " + total + " testes passaram.");
        System.exit(falhas == 0 ? 0 : 1);
    }
}
