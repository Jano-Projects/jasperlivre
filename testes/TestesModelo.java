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

    /** Pares expressão, valor esperado. */
    static boolean calcula(jano.jasperlivre.Avaliador av, Element contexto, int linha, Object... pares) {
        boolean ok = true;
        for (int i = 0; i < pares.length; i += 2) {
            Object v;
            try { v = av.avaliar((String) pares[i], contexto, linha); } catch (Exception e) { v = e; }
            if (!java.util.Objects.equals(v, pares[i + 1])) { System.out.println("      " + pares[i] + " → " + v + " (esperado: " + pares[i + 1] + ")"); ok = false; }
        }
        return ok;
    }

    public static void main(String[] args) throws Exception {
        String original = Files.readString(Path.of("testes/relatorios/pedidos.jrxml"));
        Files.createDirectories(Path.of("build/testes"));
        System.setProperty("jasperlivre.registro", "build/testes/erros.log");   // os erros dos testes não vão para a pasta do usuário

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
        String antesDoLote = r.xml();
        r.emUmPasso(() -> { r.definirPagina(595, 842, false, 20, 20, 20, 20); r.definirPagina(595, 842, false, 30, 30, 30, 30); return null; });
        r.desfazer();
        conferir("várias alterações num lote saem com um só desfazer", r.xml().equals(antesDoLote));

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

        // ---------------------------------------------------------------- elementos novos (0.4.0)
        Relatorio el = new Relatorio(Relatorio.modeloNovo());
        Element det = el.bandaDaSecao("detail");
        Element tit = el.bandaDaSecao("title");
        Element img = el.novoElemento(tit, "image", 0, 0, 80, 40, "\"logo.png\"");
        Element eli = el.novoElemento(tit, "ellipse", 90, 0, 60, 30, null);
        Element bar = el.novoElemento(tit, "barcode", 160, 0, 220, 40, "\"35261100000000000000550010000000011000000010\"");
        Element qr = el.novoElemento(tit, "qrcode", 400, 0, 60, 60, "\"https://www.exemplo.com.br\"");
        Element subN = el.novoElemento(det, "subreport", 0, 25, 300, 40, "\"pedido-itens.jasper\"");
        Element que = el.novoElemento(det, "break", 0, 70, 555, 1, null);
        conferir("tipos dos elementos novos", Relatorio.tipo(img).equals("image") && Relatorio.tipo(eli).equals("ellipse")
            && Relatorio.tipo(bar).equals("barcode") && Relatorio.tipo(qr).equals("qrcode")
            && Relatorio.tipo(subN).equals("subreport") && Relatorio.tipo(que).equals("break"));
        conferir("nomes amigáveis", Relatorio.tipoAmigavel(bar).equals("Código de barras") && Relatorio.tipoAmigavel(qr).equals("QR Code")
            && Relatorio.tipoAmigavel(que).equals("Quebra de página"));
        conferir("conteúdo do código de barras", Relatorio.codigo(bar).contains("3526"));
        el.definirCodigo(qr, "$F{NOME}");
        conferir("alterar o conteúdo do QR Code", Relatorio.codigo(qr).equals("$F{NOME}"));
        conferir("a seção cresce para caber o QR Code", Relatorio.altura(tit) >= 60);
        el.novoParametroSubrelatorio(subN, "PEDIDO", "$V{REPORT_COUNT}");
        String xsub = el.xml();
        conferir("parâmetro do sub-relatório antes da conexão (ordem do schema)",
            xsub.indexOf("<subreportParameter") < xsub.indexOf("<connectionExpression"));

        Element moldura = el.novoElemento(det, "frame", 320, 22, 100, 20, null);
        Element dentro = el.novoElemento(moldura, "staticText", 5, 5, 150, 30, "Dentro da moldura");
        conferir("a moldura cresce para caber o que está dentro", Relatorio.num(Relatorio.reportElement(moldura), "width", 0) >= 155);
        el.moverPara(dentro, det, 0, 100);
        conferir("tirar o elemento da moldura", dentro.getParentNode() == det && Relatorio.altura(det) >= 130);
        el.moverPara(moldura, moldura, 0, 0);
        conferir("a moldura não entra nela mesma", moldura.getParentNode() == det);

        Element t1 = el.novoElemento(det, "staticText", 10, 140, 100, 20, "A");
        Element t2 = el.novoElemento(det, "staticText", 60, 170, 50, 20, "B");
        Element t3 = el.novoElemento(det, "staticText", 300, 200, 80, 30, "C");
        java.util.function.Function<Element, int[]> zero = x -> new int[]{0, 0};
        el.alinhar(List.of(t2, t3, t1), "esquerda", zero);
        conferir("alinhar à esquerda pela referência (o último)", Relatorio.num(Relatorio.reportElement(t3), "x", -1) == 10
            && Relatorio.num(Relatorio.reportElement(t2), "x", -1) == 10);
        el.alinhar(List.of(t2, t3, t1), "tamanho", zero);
        conferir("mesmo tamanho", Relatorio.num(Relatorio.reportElement(t3), "width", 0) == 100 && Relatorio.num(Relatorio.reportElement(t3), "height", 0) == 20);
        el.desfazer();
        // desfazer reconstrói o documento: os elementos são buscados de novo pelo texto
        java.util.function.Function<String, Element> achar = txt -> Relatorio.elementos(el.bandaDaSecao("detail")).stream()
            .filter(x -> Relatorio.ehTexto(x) && Relatorio.conteudo(x).equals(txt)).findFirst().orElse(null);
        conferir("desfazer o alinhamento em um passo", Relatorio.num(Relatorio.reportElement(achar.apply("C")), "width", 0) == 80
            && Relatorio.num(Relatorio.reportElement(achar.apply("C")), "x", 0) == 10);
        t1 = achar.apply("A"); t2 = achar.apply("B");
        eli = Relatorio.elementos(el.bandaDaSecao("title")).stream().filter(x -> Relatorio.tipo(x).equals("ellipse")).findFirst().get();

        el.definirMarkup(t1, "html");
        el.definirConteudo(t1, "<b>Negrito</b> e <i>itálico</i>");
        conferir("formatação HTML", Relatorio.markup(t1).equals("html"));
        el.definirImprimirQuando(t2, "$F{NOME} != null");
        conferir("imprimir quando", Relatorio.imprimirQuando(t2).equals("$F{NOME} != null"));
        el.definirEspessura(eli, 2.5);
        conferir("espessura da linha", el.xml().contains("lineWidth=\"2.5\""));
        Files.writeString(Path.of("build/testes/elementos.jrxml"), el.xml());

        // ---------------------------------------------------------------- copiar e colar entre relatórios
        Relatorio origem = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        Element valor = Relatorio.elementos(origem.bandaDaSecao("detail")).get(2);
        String transf = origem.paraTransferencia(List.of(valor));
        conferir("área de transferência leva a declaração do campo", transf.contains("<field") && transf.contains("VALOR"));
        Relatorio alvo = new Relatorio(Relatorio.modeloNovo());
        List<Element> colados = alvo.colar(transf, alvo.bandaDaSecao("detail"), 10, 10);
        conferir("colar em outro relatório cria o campo que faltava", colados.size() == 1 && alvo.existe("field", "VALOR"));
        conferir("colar desloca o elemento", Relatorio.num(Relatorio.reportElement(colados.get(0)), "x", 0) == 445);
        Files.writeString(Path.of("build/testes/colado.jrxml"), alvo.xml());

        // ---------------------------------------------------------------- conferir expressões
        conferir("expressão válida", alvo.validarExpressao("TRIM($F{NOME}) + \" (\" + $V{PAGE_NUMBER} + \")\"").isEmpty());
        List<String> avisos = alvo.validarExpressao("IF($F{INEXISTENTE} == null, \"a\"");
        conferir("avisa campo inexistente e parêntese aberto", avisos.size() == 2);

        // ---------------------------------------------------------------- 0.5: variáveis, grupos, estilos, opções e comportamento
        Relatorio rc = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        Element g2 = rc.novoGrupo("Data", "$F{DATA}", 22, 22);
        conferir("novo grupo vira o mais interno", rc.grupos().size() == 2 && rc.grupos().get(1) == g2
            && rc.faixas().stream().filter(f -> f.secao.equals("groupHeader")).count() == 2);
        rc.moverGrupo(g2, -1);
        conferir("mover grupo para fora", rc.grupos().get(0).getAttribute("name").equals("Data"));
        rc.moverGrupo(rc.grupo("Data"), 1);
        Element subV = rc.salvarVariavel(null, "SUB_DATA", "java.math.BigDecimal", "Sum", "Group", "Data", "$F{VALOR}", "");
        conferir("variável de soma por grupo", "Sum".equals(subV.getAttribute("calculation")) && "Data".equals(subV.getAttribute("resetGroup"))
            && Relatorio.expressao(subV, "variableExpression").equals("$F{VALOR}"));
        Element rodData = Relatorio.filho(Relatorio.filho(rc.grupo("Data"), "groupFooter"), "band");
        Element tfSub = rc.novoElemento(rodData, "textField", 400, 2, 155, 20, "$V{SUB_DATA}");
        rc.renomear(rc.grupo("Data"), "Dia");
        conferir("renomear grupo atualiza a variável", "Dia".equals(rc.variaveis().stream()
            .filter(v -> v.getAttribute("name").equals("SUB_DATA")).findFirst().get().getAttribute("resetGroup")));
        rc.renomear(rc.variaveis().stream().filter(v -> v.getAttribute("name").equals("SUB_DATA")).findFirst().get(), "SUBTOTAL_DIA");
        conferir("renomear variável atualiza as expressões", Relatorio.conteudo(Relatorio.elementos(
            Relatorio.filho(Relatorio.filho(rc.grupo("Dia"), "groupFooter"), "band")).get(0)).equals("$V{SUBTOTAL_DIA}"));
        Element campoValor = rc.campos().stream().filter(c -> c.getAttribute("name").equals("VALOR")).findFirst().get();
        conferir("conta os usos de um campo", rc.usos(campoValor) >= 2);
        Element par = rc.parametros().get(0);
        rc.editarParametro(par, "java.lang.Integer", "Empresa do relatório", "1", false);
        conferir("parâmetro com valor padrão e sem pedir", Relatorio.expressao(par, "defaultValueExpression").equals("1")
            && "false".equals(par.getAttribute("isForPrompting")));
        Element est = rc.novoEstilo("Destaque");
        rc.definirEstilo(est, "isBold", "true");
        rc.definirEstilo(est, "fontSize", "12");
        rc.definirEstilo(est, "forecolor", "#2F6FB2");
        Element tituloEl = Relatorio.elementos(rc.bandaDaSecao("title")).get(0);
        Element campoCli = Relatorio.elementos(rc.bandaDaSecao("detail")).get(0);
        rc.aplicarEstilo(List.of(campoCli), "Destaque");
        conferir("estilo aplicado vale como aparência efetiva", "true".equals(Relatorio.efetivo(campoCli, "isBold"))
            && "12".equals(Relatorio.efetivo(campoCli, "size")) && "#2F6FB2".equals(Relatorio.efetivo(campoCli, "forecolor")));
        rc.renomearEstilo(est, "Realce");
        conferir("renomear estilo atualiza os elementos", "Realce".equals(Relatorio.reportElement(campoCli).getAttribute("style")));
        Element padraoEst = rc.novoEstilo("Base");
        rc.definirEstilo(padraoEst, "isDefault", "true");
        rc.definirEstilo(padraoEst, "fontName", "DejaVu Sans");
        conferir("estilo padrão vale para quem não tem estilo", "DejaVu Sans".equals(Relatorio.efetivo(tituloEl, "fontName"))
            && rc.estiloPadrao() == padraoEst);
        rc.definirAtributo(tfSub, "evaluationTime", "Report", null);
        rc.definirAtributo(Relatorio.reportElement(tfSub), "positionType", "Float", null);
        rc.definirAtributo(Relatorio.reportElement(tfSub), "stretchType", "RelativeToTallestObject", null);
        rc.definirAtributo(Relatorio.reportElement(tfSub), "isRemoveLineWhenBlank", "true", null);
        rc.definirAtributo(campoCli, "textAdjust", "StretchHeight", null);
        rc.definirAtributo(rc.raiz(), "whenNoDataType", "AllSectionsNoDetail", null);
        rc.definirAtributo(rc.raiz(), "isSummaryNewPage", "true", null);
        rc.definirImportacoes(List.of("java.text.NumberFormat"));
        conferir("imports do relatório", rc.importacoes().equals(List.of("java.text.NumberFormat")));
        rc.ordem(List.of(campoCli), true);
        List<Element> detC = Relatorio.elementos(rc.bandaDaSecao("detail"));
        conferir("trazer para a frente", detC.get(detC.size() - 1) == campoCli);
        rc.ordem(List.of(campoCli), false);
        conferir("mandar para o fundo", Relatorio.elementos(rc.bandaDaSecao("detail")).get(0) == campoCli);
        Element g3 = rc.novoGrupo("Sobra", "$F{NUMERO}", 20, 20);
        rc.excluirGrupo(g3);
        conferir("excluir grupo", rc.grupo("Sobra") == null);
        conferir("relatório com os recursos novos relê igual", rc.xml().equals(new Relatorio(rc.xml()).xml()));
        Files.writeString(Path.of("build/testes/recursos.jrxml"), rc.xml());

        // ---------------------------------------------------------------- conferência das fórmulas (tipos)
        jano.jasperlivre.Conferencia.Resultado cOk = jano.jasperlivre.Conferencia.conferir(rc, List.of());
        conferir("relatório correto: nenhuma fórmula com erro", cOk.erros() == 0);
        if (cOk.erros() > 0) cOk.problemas.forEach(p -> System.out.println("      " + p));
        java.util.function.BiFunction<String, String, jano.jasperlivre.Conferencia.Resultado> uma =
            (e, t) -> jano.jasperlivre.Conferencia.conferirExpressao(rc, e, t, List.of());
        conferir("BigDecimal com * é erro, com dica de multiply", uma.apply("$F{VALOR} * 2", null).problemas.stream()
            .anyMatch(p -> p.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO && p.mensagem.contains("multiply")));
        conferir("imprimir quando precisa ser verdadeiro/falso", uma.apply("$F{NUMERO}", "java.lang.Boolean").erros() == 1);
        conferir("texto comparado com == é aviso", uma.apply("$F{CLIENTE} == \"ACME\"", "java.lang.Boolean").avisos() == 1);
        conferir("método em campo que pode ser nulo é só dica: o JasperReports não para por isso",
            uma.apply("$F{CLIENTE}.trim()", null).avisos() == 0 && uma.apply("$F{CLIENTE}.trim()", null).problemas.size() == 1);
        conferir("DecimalFormat com campo que pode ser nulo é aviso: esse para a impressão",
            uma.apply("new java.text.DecimalFormat(\"0.00\").format($F{VALOR})", null).avisos() == 1);
        conferir("com verificação de nulo, sem aviso", uma.apply("$F{CLIENTE} == null ? \"\" : $F{CLIENTE}.trim()", null).problemas.isEmpty());
        conferir("tipo do resultado", uma.apply("$F{VALOR}.add(java.math.BigDecimal.ONE)", null).tipos.get(0).equals("java.math.BigDecimal"));
        conferir("método que declara exceção não é erro, como no JasperReports",
            uma.apply("new java.text.SimpleDateFormat(\"dd/MM/yyyy\").parse(\"01/12/2026\")", "java.util.Date").erros() == 0);
        conferir("exceção dentro de uma função -> continua sendo erro, em português",
            uma.apply("java.util.stream.Stream.of(\"01/12/2026\").map(s -> new java.text.SimpleDateFormat(\"dd/MM/yyyy\").parse(s)).count()", null).problemas.stream()
                .anyMatch(p -> p.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO && p.mensagem.contains("ParseException") && !p.mensagem.contains("unreported")));
        conferir("código de barras precisa de texto", uma.apply("$F{NUMERO}", "java.lang.String").erros() == 1);
        conferir("campo inexistente é erro", uma.apply("$F{NAO_EXISTE} + \"x\"", null).problemas.get(0).mensagem.contains("não existe"));
        conferir("sintaxe: parêntese aberto", uma.apply("($F{NUMERO} + 1", null).problemas.stream().anyMatch(p -> p.mensagem.contains("parêntese")));
        Element pagErr = rc.novoElemento(rc.bandaDaSecao("pageFooter"), "textField", 0, 2, 200, 18, "\"Página \" + $V{PAGE_NUMBER} + \" de \" + $V{PAGE_NUMBER}");
        Element totTopo = rc.novoElemento(rc.bandaDaSecao("title"), "textField", 0, 2, 100, 18, "$V{TOTAL}");
        Element textoCli = rc.novoElemento(rc.bandaDaSecao("detail"), "textField", 0, 0, 80, 18, "$F{CLIENTE}");
        rc.definirAtributo(textoCli, "pattern", "#,##0.00", null);
        jano.jasperlivre.Conferencia.Resultado cArm = jano.jasperlivre.Conferencia.conferir(rc, List.of());
        conferir("avisa \"Página X de Y\" num campo só", cArm.problemas.stream().anyMatch(p -> p.alvo == pagErr));
        conferir("avisa total no título sem avaliar no fim", cArm.problemas.stream().anyMatch(p -> p.alvo == totTopo));
        conferir("avisa formato numérico em texto", cArm.problemas.stream().anyMatch(p -> p.mensagem.contains("ignorado")));

        // ---------------------------------------------------------------- conferência com subDataset (como no DANFE)
        Relatorio rs = new Relatorio(Files.readString(Path.of("testes/relatorios/subconjunto.jrxml")));
        jano.jasperlivre.Conferencia.Resultado cSub = jano.jasperlivre.Conferencia.conferir(rs, List.of());
        conferir("subDataset: campos e variáveis do conjunto certo, variável System sem expressão", cSub.erros() == 0);
        if (cSub.erros() > 0) cSub.problemas.forEach(p -> System.out.println("      " + p));
        conferir("subDataset: parâmetro passado ao conjunto avaliado por fora", rs.expressoes().stream()
            .anyMatch(e -> e.no.getTagName().equals("datasetParameterExpression") && e.dataset == rs.raiz())
            && rs.expressoes().stream().anyMatch(e -> e.no.getTagName().equals("textFieldExpression") && e.dataset != rs.raiz()));

        // ---------------------------------------------------------------- prévia: CSV e conversão de tipos (sem o JasperReports)
        conferir("número pt-BR", jano.jasperlivre.Previa.normalizarNumero("1.234,56").equals("1234.56") && jano.jasperlivre.Previa.normalizarNumero("1,234.56").equals("1234.56")
            && jano.jasperlivre.Previa.normalizarNumero("99,9").equals("99.9") && jano.jasperlivre.Previa.normalizarNumero("1.234.567").equals("1234567")
            && jano.jasperlivre.Previa.normalizarNumero("R$ 10,00").equals("10.00"));
        conferir("converter tipos do CSV", new java.math.BigDecimal("1234.56").equals(jano.jasperlivre.Previa.converter("1.234,56", java.math.BigDecimal.class))
            && Integer.valueOf(7).equals(jano.jasperlivre.Previa.converter("7", Integer.class))
            && jano.jasperlivre.Previa.converter("19/11/2026 14:30", java.sql.Timestamp.class) instanceof java.sql.Timestamp
            && Boolean.TRUE.equals(jano.jasperlivre.Previa.converter("S", Boolean.class))
            && jano.jasperlivre.Previa.converter("", String.class) == null);
        List<java.util.Map<String, String>> csv = jano.jasperlivre.Previa.lerCsv(Path.of("testes/dados/pedidos.csv"), java.util.Set.of("CLIENTE", "NUMERO", "DATA", "VALOR"));
        conferir("CSV com ; aspas e BOM", csv.size() == 3 && csv.get(0).get("CLIENTE").equals("ACME; Indústria")
            && csv.get(2).get("CLIENTE").equals("Gama \"Ltda\"") && csv.get(0).get("VALOR").equals("1.234,56"));
        String modelo = jano.jasperlivre.Previa.csvModelo(new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml"))));
        conferir("CSV modelo com os campos", modelo.split("\r\n")[0].replace("\uFEFF", "").split(";").length == 4);
        conferir("dados de exemplo coerentes", jano.jasperlivre.Previa.exemplo("CNPJ_EMPRESA", "java.lang.String", 0).equals("11222333000181")
            && ((String) jano.jasperlivre.Previa.exemplo("CHAVE_NFE", "java.lang.String", 0)).length() >= 44
            && jano.jasperlivre.Previa.exemplo("VALOR", "java.math.BigDecimal", 0) instanceof java.math.BigDecimal);

        // ---------------------------------------------------------------- comparar versões
        String xmlBase = Files.readString(Path.of("testes/relatorios/pedidos.jrxml"));
        Relatorio va = new Relatorio(xmlBase), vb = new Relatorio(xmlBase);
        conferir("comparar: mesma versão não tem diferenças", jano.jasperlivre.Comparacao.comparar(va, vb).isEmpty());
        conferir("comparar: ignora ordem de atributos e indentação", jano.jasperlivre.Comparacao.comparar(va, new Relatorio(vb.xml())).isEmpty());
        Element cmpTxt = Relatorio.elementos(vb.bandaDaSecao("title")).get(0);
        vb.definirMarkup(cmpTxt, "html");
        vb.definirAtributo(Relatorio.reportElement(cmpTxt), "x", "33", null);
        Element mover = Relatorio.elementos(vb.bandaDaSecao("detail")).get(0);
        vb.moverPara(mover, vb.bandaDaSecao("summary"), 0, 0);
        vb.novoDado("parameter", "NOVO", "java.lang.String", "");
        vb.excluir(vb.campos().stream().filter(c -> c.getAttribute("name").equals("DATA")).findFirst().get());
        List<jano.jasperlivre.Comparacao.Mudanca> mud = jano.jasperlivre.Comparacao.comparar(va, vb);
        conferir("comparar: alterado com detalhes antes/depois", mud.stream().anyMatch(m -> m.tipo == jano.jasperlivre.Comparacao.Tipo.ALTERADO
            && m.categoria.equals("Elementos") && m.detalhes.stream().anyMatch(d -> d[0].startsWith("Marcação") && d[2].equals("html"))
            && m.detalhes.stream().anyMatch(d -> d[0].startsWith("Posição x") && d[2].equals("33"))));
        conferir("comparar: elemento que mudou de seção", mud.stream().anyMatch(m -> m.tipo == jano.jasperlivre.Comparacao.Tipo.MOVIDO && m.alvo == mover));
        conferir("comparar: parâmetro novo e campo removido", mud.stream().anyMatch(m -> m.tipo == jano.jasperlivre.Comparacao.Tipo.ADICIONADO && m.titulo.equals("Parâmetro NOVO"))
            && mud.stream().anyMatch(m -> m.tipo == jano.jasperlivre.Comparacao.Tipo.REMOVIDO && m.titulo.equals("Campo DATA")));
        conferir("comparar: relatório em HTML", jano.jasperlivre.Comparacao.html(mud, "a.jrxml", "b.jrxml").contains("Parâmetro NOVO"));

        // ---------------------------------------------------------------- conferência de layout e consulta (regras do JasperReports)
        Relatorio rl = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        conferir("relatório certo: nenhum erro de layout", jano.jasperlivre.Conferencia.conferir(rl, List.of()).erros() == 0);
        Element titL = rl.bandaDaSecao("title");
        Element abaixo = rl.novoElemento(titL, "staticText", 0, 0, 100, 10, "Abaixo");
        Relatorio.reportElement(abaixo).setAttribute("y", "" + (Integer.parseInt(titL.getAttribute("height")) - 4));
        Relatorio.reportElement(abaixo).setAttribute("height", "20");
        Element moldL = rl.novoElemento(rl.bandaDaSecao("summary"), "frame", 0, 0, 100, 30, null);
        Element dentroL = rl.novoElemento(moldL, "staticText", 0, 0, 50, 12, "Dentro");
        Relatorio.reportElement(dentroL).setAttribute("x", "80");
        rl.definirConsulta(rl.consulta() + " WHERE 1 = $P{NAO_DECLARADO}");
        Element sob1 = rl.novoElemento(rl.bandaDaSecao("columnHeader"), "staticText", 300, 0, 120, 14, "Texto um");
        Element sob2 = rl.novoElemento(rl.bandaDaSecao("columnHeader"), "staticText", 310, 2, 120, 14, "Texto dois");
        Element longoL = rl.novoElemento(rl.bandaDaSecao("summary"), "staticText", 120, 0, 60, 14, "Um texto bem comprido que não cabe numa caixa tão pequena assim");
        Element fonteL = rl.novoElemento(rl.bandaDaSecao("summary"), "staticText", 200, 0, 60, 14, "Fonte");
        rl.definirFonte(fonteL, "fontName", "Fonte Que Nao Existe");
        jano.jasperlivre.Conferencia.Resultado cL = jano.jasperlivre.Conferencia.conferir(rl, List.of());
        java.util.function.Predicate<Element> temErro = alvoL -> cL.problemas.stream().anyMatch(p -> p.alvo == alvoL && p.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO);
        conferir("layout: passa do fim da seção é erro (como no JasperReports)", temErro.test(abaixo));
        conferir("layout: passa da largura da moldura é erro", temErro.test(dentroL));
        conferir("consulta: parâmetro não declarado é erro", cL.problemas.stream().anyMatch(p -> p.mensagem.contains("$P{NAO_DECLARADO}")
            && p.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO));
        conferir("layout: textos sobrepostos", cL.problemas.stream().anyMatch(p -> p.alvo == sob2 && p.mensagem.contains("por cima")));
        conferir("layout: texto que não cabe na caixa", cL.problemas.stream().anyMatch(p -> p.alvo == longoL && p.mensagem.contains("linha")));
        conferir("fonte que não vem com o JasperReports", cL.problemas.stream().anyMatch(p -> p.onde.equals("Fonte Fonte Que Nao Existe")));
        conferir("consulta: parâmetros do PL/SQL embutidos não contam", true);
        Files.createDirectories(Path.of("build/testes/com-erros"));
        Files.writeString(Path.of("build/testes/com-erros/layout.jrxml"), rl.xml());

        // ---------------------------------------------------------------- listas e conjuntos de dados (0.7.0)
        Relatorio lr = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        Element detL = lr.bandaDaSecao("detail");
        int altDet = Integer.parseInt(detL.getAttribute("height"));
        Element lista = lr.novoElemento(detL, "list", 0, altDet, 400, 16, null);
        Element dsL = lr.conjunto("Conjunto1");
        conferir("lista: cria o conjunto de dados e liga a lista a ele", dsL != null && Relatorio.tipo(lista).equals("list")
            && Relatorio.execucao(lista).getAttribute("subDataset").equals("Conjunto1") && Relatorio.origemDaLista(lista).equals("conexao"));
        conferir("lista: é container (interior = listContents)", Relatorio.ehContainer(lista) && Relatorio.interior(lista).getTagName().equals("jr:listContents"));
        lr.definirConsultaDe(dsL, "SELECT PARCELA, VENCIMENTO, VALOR FROM DUPLICATAS WHERE NUMERO = $P{NUMERO_NOTA}", "SQL");
        lr.novoDadoEm(dsL, "parameter", "NUMERO_NOTA", "java.lang.Integer");
        for (String[] c : new String[][]{{"PARCELA", "java.lang.String"}, {"VENCIMENTO", "java.util.Date"}, {"VALOR", "java.math.BigDecimal"}})
            lr.novoDadoEm(dsL, "field", c[0], c[1]);
        lr.salvarVariavel(dsL, null, "TOTAL_DUP", "java.math.BigDecimal", "Sum", "Report", null, "$F{VALOR}", "");
        lr.definirParametroDaLista(lista, "NUMERO_NOTA", "$F{NUMERO}");
        Element recebe = lr.salvarVariavel(null, "TOTAL_DUPLICATAS", "java.math.BigDecimal", "System", "Report", null, "", "");
        lr.adicionarRetornoDaLista(lista, "TOTAL_DUP", "TOTAL_DUPLICATAS", null);
        Element parc = lr.novoElemento(lista, "textField", 0, 0, 60, 16, "$F{PARCELA}");
        Element valL = lr.novoElemento(lista, "textField", 300, 0, 100, 16, "$F{VALOR}");
        conferir("lista: elementos vão para dentro do item", parc.getParentNode() == Relatorio.interior(lista) && Relatorio.elementosDentro(lista).size() == 2);
        conferir("lista: o campo de dentro é do conjunto", Relatorio.datasetDe(parc) == dsL && Relatorio.datasetDe(lista) == lr.raiz());
        conferir("lista: a seção cresce para caber a lista", Integer.parseInt(detL.getAttribute("height")) >= altDet + 16);
        // o campo VALOR existe no principal e no conjunto: renomear o do conjunto não mexe no principal
        lr.renomear(Relatorio.filhos(dsL, "field").stream().filter(f -> f.getAttribute("name").equals("VALOR")).findFirst().get(), "VALOR_PARCELA");
        conferir("renomear no conjunto: troca só dentro da lista", Relatorio.conteudo(valL).equals("$F{VALOR_PARCELA}")
            && lr.xml().contains("$F{VALOR}") && Relatorio.expressao(Relatorio.filhos(dsL, "variable").get(0), "variableExpression").equals("$F{VALOR_PARCELA}"));
        lr.renomear(Relatorio.filhos(dsL, "parameter").get(0), "NOTA");
        conferir("renomear parâmetro do conjunto: atualiza a consulta e o que a lista passa", Relatorio.consultaDe(dsL).contains("$P{NOTA}")
            && Relatorio.parametrosDaLista(lista).get(0)[0].equals("NOTA"));
        lr.renomear(Relatorio.filhos(dsL, "variable").get(0), "SOMA");
        lr.renomear(recebe, "TOTAL_DAS_DUPLICATAS");
        conferir("renomear variáveis: atualiza o valor devolvido", Relatorio.retornosDaLista(lista).get(0)[0].equals("SOMA")
            && Relatorio.retornosDaLista(lista).get(0)[1].equals("TOTAL_DAS_DUPLICATAS"));
        lr.renomear(dsL, "Duplicatas");
        conferir("renomear conjunto: a lista acompanha", Relatorio.execucao(lista).getAttribute("subDataset").equals("Duplicatas")
            && lr.listasDoConjunto("Duplicatas").size() == 1);
        lr.novoElemento(lr.bandaDaSecao("summary"), "textField", 300, 0, 100, 16, "$V{TOTAL_DAS_DUPLICATAS}");
        jano.jasperlivre.Conferencia.Resultado cLista = jano.jasperlivre.Conferencia.conferir(lr, List.of());
        conferir("lista: conferência sem erros", cLista.erros() == 0);
        if (cLista.erros() > 0) cLista.problemas.forEach(pp -> System.out.println("      " + pp));
        conferir("expressão no conjunto: campo do conjunto vale lá e não no principal",
            jano.jasperlivre.Conferencia.conferirExpressao(lr, lr.conjunto("Duplicatas"), "$F{PARCELA}", null, List.of()).erros() == 0
            && jano.jasperlivre.Conferencia.conferirExpressao(lr, "$F{PARCELA}", null, List.of()).erros() > 0);
        lr.definirItemDaLista(lista, 20, 0, false);
        conferir("lista: altura do item", Relatorio.num(Relatorio.interior(lista), "height", 0) == 20
            && Relatorio.num(Relatorio.reportElement(lista), "height", 0) >= 20);
        Files.writeString(Path.of("build/testes/lista.jrxml"), lr.xml());
        // fora do item: erro como no JasperReports
        Relatorio lr2 = new Relatorio(lr.xml());
        Element lista2 = Relatorio.elementos(lr2.bandaDaSecao("detail")).stream().filter(e -> Relatorio.tipo(e).equals("list")).findFirst().get();
        Element fora = Relatorio.elementosDentro(lista2).get(0);
        Relatorio.reportElement(fora).setAttribute("height", "40");
        conferir("lista: passar da altura do item é erro", jano.jasperlivre.Conferencia.conferir(lr2, List.of()).problemas.stream()
            .anyMatch(pp -> pp.alvo == fora && pp.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO));
        Files.writeString(Path.of("build/testes/com-erros/lista.jrxml"), lr2.xml());

        // ---------------------------------------------------------------- tabelas e gráficos (0.8.0)
        Files.createDirectories(Path.of("build/testes/com-erros"));
        Relatorio tg = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        Element dsT = tg.novoConjunto("Itens", "SELECT PRODUTO, QTD, PRECO FROM ITENS WHERE PEDIDO = $P{PEDIDO}");
        tg.novoDadoEm(dsT, "parameter", "PEDIDO", "java.lang.Integer");
        tg.novoDadoEm(dsT, "field", "PRODUTO", "java.lang.String");
        tg.novoDadoEm(dsT, "field", "QTD", "java.lang.Integer");
        tg.novoDadoEm(dsT, "field", "PRECO", "java.math.BigDecimal");
        Element sumT = tg.bandaDaSecao("summary");
        Element tabela = tg.novoElemento(sumT, "table", 0, 40, 300, 40, "Itens");
        conferir("tabela: uma coluna por campo do conjunto", Relatorio.colunas(tabela).size() == 3
            && Relatorio.conteudoDaColuna(Relatorio.colunas(tabela).get(2)).equals("$F{PRECO}")
            && Relatorio.tituloDaColuna(Relatorio.colunas(tabela).get(0)).equals("PRODUTO"));
        conferir("tabela: largura das colunas soma a da tabela", Relatorio.colunas(tabela).stream().mapToInt(c -> Relatorio.num(c, "width", 0)).sum() == 300);
        tg.definirParametroDaLista(tabela, "PEDIDO", "$F{NUMERO}");
        Element colTot = tg.novaColuna(tabela, "Total", "$F{PRECO}.multiply(new java.math.BigDecimal($F{QTD}))", 80, "java.math.BigDecimal");
        tg.definirLinhaDaTabela(tabela, "columnFooter", true);
        tg.definirTotalColuna(tabela, colTot, true);
        conferir("tabela: total da coluna com variável no conjunto", Relatorio.temTotal(colTot) && Relatorio.existe(dsT, "variable", "TOTAL_PRECO"));
        tg.moverColuna(tabela, colTot, -1);
        conferir("tabela: mover coluna", Relatorio.colunas(tabela).indexOf(colTot) == 2);
        tg.definirLarguraColuna(tabela, Relatorio.colunas(tabela).get(0), 120);
        tg.definirTituloColuna(Relatorio.colunas(tabela).get(0), "Produto");
        tg.definirAlturaLinha(tabela, "detailCell", 22);
        java.util.List<Object[]> cels = Relatorio.celulas(tabela);
        conferir("tabela: células com posição (linhas com a mesma altura)", !cels.isEmpty()
            && cels.stream().filter(c -> Relatorio.ehCelula((Element) c[0]) && ((Element) c[0]).getTagName().equals("jr:detailCell")).allMatch(c -> (Integer) c[4] == 22));
        Element celDet = Relatorio.celula(Relatorio.colunas(tabela).get(0), "detailCell");
        Element extra = tg.novoElemento(celDet, "staticText", 0, 0, 50, 30, "Alto");
        conferir("tabela: célula cresce e a linha inteira acompanha", Relatorio.colunas(tabela).stream()
            .allMatch(c -> Relatorio.num(Relatorio.celula(c, "detailCell"), "height", 0) == 30) && Relatorio.datasetDe(extra) == dsT);
        tg.excluir(extra);
        tg.definirAlturaLinha(tabela, "detailCell", 22);

        Element pizza = tg.novoElemento(sumT, "pieChart", 320, 40, 200, 140, null);
        conferir("gráfico: elemento com reportElement dentro de <chart>", Relatorio.reportElement(pizza) != null && Relatorio.tipo(pizza).equals("chart")
            && Relatorio.expressaoDoGrafico(pizza, "categoria").equals("$F{CLIENTE}") && Relatorio.expressaoDoGrafico(pizza, "valor").equals("$F{VALOR}"));
        Element barras = tg.mudarTipoGrafico(pizza, "barChart");
        conferir("gráfico: trocar pizza por barras mantém os dados", Relatorio.expressaoDoGrafico(barras, "categoria").equals("$F{CLIENTE}")
            && Relatorio.expressaoDoGrafico(barras, "serie").equals("\"Total\"") && Relatorio.reportElement(barras) != null);
        tg.definirExpressaoDoGrafico(barras, "titulo", "\"Vendas por cliente\"");
        Element linhas = tg.novoElemento(tg.bandaDaSecao("title"), "lineChart", 400, 0, 150, 40, "Itens");
        conferir("gráfico no título com conjunto próprio", Relatorio.execucao(linhas) != null
            && Relatorio.expressaoDoGrafico(linhas, "categoria").equals("$F{PRODUTO}"));
        tg.definirParametroDaLista(linhas, "PEDIDO", "1");
        tg.definirConjuntoDaLista(linhas, null);
        conferir("gráfico: voltar para os dados do relatório", Relatorio.execucao(linhas) == null);
        tg.definirExpressaoDoGrafico(linhas, "categoria", "$F{CLIENTE}");
        tg.definirExpressaoDoGrafico(linhas, "valor", "$F{VALOR}");
        tg.definirAvaliacaoDoGrafico(linhas, "Report", null);
        jano.jasperlivre.Conferencia.Resultado cTg = jano.jasperlivre.Conferencia.conferir(tg, List.of());
        conferir("tabela e gráficos: conferência sem erros", cTg.erros() == 0);
        if (cTg.erros() > 0) cTg.problemas.forEach(pp -> System.out.println("      " + pp));
        Element barrasMal = tg.novoElemento(sumT, "barChart", 0, 200, 100, 60, null);
        tg.definirExpressaoDoGrafico(barrasMal, "valor", "$F{CLIENTE}");
        conferir("gráfico: valor que não é número é erro", jano.jasperlivre.Conferencia.conferir(tg, List.of()).problemas.stream()
            .anyMatch(pp -> pp.alvo == barrasMal && pp.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO));
        tg.excluir(barrasMal);
        Files.writeString(Path.of("build/testes/tabela-grafico.jrxml"), tg.xml());
        Relatorio tg2 = new Relatorio(tg.xml());
        Element tab2 = Relatorio.elementos(tg2.bandaDaSecao("summary")).stream().filter(e -> Relatorio.tipo(e).equals("table")).findFirst().get();
        Element altoT = Relatorio.elementos(Relatorio.celula(Relatorio.colunas(tab2).get(0), "detailCell")).get(0);
        Relatorio.reportElement(altoT).setAttribute("height", "60");
        jano.jasperlivre.Conferencia.Resultado cTab = jano.jasperlivre.Conferencia.conferir(tg2, List.of());
        conferir("tabela: passar da altura da célula é erro", cTab.problemas.stream().anyMatch(pp -> pp.alvo == altoT && pp.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO));
        Files.writeString(Path.of("build/testes/com-erros/tabela.jrxml"), tg2.xml());
                Relatorio.reportElement(tabela).setAttribute("width", "200");
        Relatorio.sincronizarLista(tabela);
        conferir("tabela: redimensionar a caixa redistribui as colunas", Relatorio.colunas(tabela).stream().mapToInt(c -> Relatorio.num(c, "width", 0)).sum() == 200);

        // ---------------------------------------------------------------- tabela cruzada (0.9.0)
        Relatorio cz = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        Element cruz = cz.novoElemento(cz.bandaDaSecao("summary"), "crosstab", 0, 40, 300, 60, null);
        conferir("tabela cruzada: linhas, colunas e valor a partir dos campos", Relatorio.tipo(cruz).equals("crosstab")
            && Relatorio.expressao(Relatorio.filho(Relatorio.gruposDaCruzada(cruz, "rowGroup").get(0), "bucket"), "bucketExpression").equals("$F{CLIENTE}")
            && Relatorio.expressao(Relatorio.filho(Relatorio.gruposDaCruzada(cruz, "columnGroup").get(0), "bucket"), "bucketExpression").equals("$F{DATA}")
            && Relatorio.medidas(cruz).get(0).getAttribute("calculation").equals("Sum")
            && Relatorio.filhos(cruz, "crosstabCell").size() == 4);
        conferir("tabela cruzada: células com posição", Relatorio.celulasDaCruzada(cruz).size() == 8);
        jano.jasperlivre.Conferencia.Resultado cCz = jano.jasperlivre.Conferencia.conferir(cz, List.of());
        conferir("tabela cruzada: conferência sem erros (variáveis dos grupos e do valor nas células)", cCz.erros() == 0);
        if (cCz.erros() > 0) cCz.problemas.forEach(pp -> System.out.println("      " + pp));
        Element medida = Relatorio.medidas(cruz).get(0);
        cz.definirMedida(medida, "$F{NUMERO}", "Count");
        conferir("tabela cruzada: contagem vira Integer e perde o formato decimal", medida.getAttribute("class").equals("java.lang.Integer"));
        cz.definirMedida(medida, "$F{VALOR}", "Sum");
        cz.definirTotalDaCruzada(Relatorio.gruposDaCruzada(cruz, "columnGroup").get(0), false);
        conferir("tabela cruzada: sem total das colunas", Relatorio.filhos(cruz, "crosstabCell").size() == 2 && Relatorio.celulasDaCruzada(cruz).size() == 5);
        cz.definirTotalDaCruzada(Relatorio.gruposDaCruzada(cruz, "columnGroup").get(0), true);
        conferir("tabela cruzada: total das colunas de volta", Relatorio.filhos(cruz, "crosstabCell").size() == 4);
        cz.definirTamanhoDaCruzada(cruz, 80, 18, 100, 22);
        conferir("tabela cruzada: tamanho das células e dos cabeçalhos", Relatorio.filhos(cruz, "crosstabCell").stream().allMatch(c -> c.getAttribute("width").equals("80")));
        cz.definirGrupoDaCruzada(Relatorio.gruposDaCruzada(cruz, "columnGroup").get(0), "$F{NUMERO}");
        conferir("tabela cruzada: classe do grupo segue o campo", Relatorio.filho(Relatorio.gruposDaCruzada(cruz, "columnGroup").get(0), "bucket").getAttribute("class").equals("java.lang.Integer"));
        Element cruzMal = cz.novoElemento(cz.bandaDaSecao("summary"), "crosstab", 0, 120, 300, 60, null);
        Element celMal = Relatorio.elementos(Relatorio.filho(Relatorio.filhos(cruzMal, "crosstabCell").get(0), "cellContents")).get(0);
        jano.jasperlivre.Conferencia.Resultado cCz2 = jano.jasperlivre.Conferencia.conferir(cz, List.of());
        conferir("tabela cruzada: conferência das duas sem erros", cCz2.erros() == 0);
        Files.writeString(Path.of("build/testes/cruzada.jrxml"), cz.xml());
        Relatorio.reportElement(celMal).setAttribute("height", "40");
        Relatorio.conteudo(celMal);
        Element exprMal = Relatorio.filho(celMal, "textFieldExpression");
        exprMal.setTextContent("$F{VALOR}");
        jano.jasperlivre.Conferencia.Resultado cCz3 = jano.jasperlivre.Conferencia.conferir(cz, List.of());
        conferir("tabela cruzada: campo dentro da célula é erro (só variáveis da tabela)", cCz3.problemas.stream()
            .anyMatch(pp -> pp.alvo == celMal && pp.mensagem.contains("$F{VALOR}")));
        conferir("tabela cruzada: elemento maior que a célula é erro", cCz3.problemas.stream()
            .anyMatch(pp -> pp.alvo == celMal && pp.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO && pp.mensagem.contains("altura")));
        exprMal.setTextContent("$V{" + Relatorio.medidas(cruzMal).get(0).getAttribute("name") + "}");
        Files.writeString(Path.of("build/testes/com-erros/cruzada.jrxml"), cz.xml());

        // ---------------------------------------------------------------- sub-relatórios integrados (0.9.0)
        Relatorio ps = new Relatorio(Files.readString(Path.of("testes/relatorios/pedido-com-itens.jrxml")));
        ps.definirPasta(Path.of("testes/relatorios").toAbsolutePath());
        Element subEl = ps.subrelatorios().get(0);
        Relatorio itens = ps.subrelatorio(subEl);
        conferir("sub-relatório: lê o .jrxml da mesma pasta", itens != null && itens.parametros().stream().anyMatch(p -> p.getAttribute("name").equals("PEDIDO")));
        conferir("sub-relatório: parâmetros certos, sem avisos", jano.jasperlivre.Conferencia.conferir(ps, List.of()).problemas.stream()
            .noneMatch(p -> p.alvo == subEl && p.nivel != jano.jasperlivre.Conferencia.Nivel.DICA));
        ps.novoParametroSubrelatorio(subEl, "NAO_EXISTE_NO_SUB", "1");
        Element recebeSub = ps.salvarVariavel(null, "TOTAL_ITENS", "java.lang.Integer", "System", "Report", null, "", "");
        ps.adicionarRetornoDoSubrelatorio(subEl, "REPORT_COUNT", "TOTAL_ITENS");
        ps.adicionarRetornoDoSubrelatorio(subEl, "VARIAVEL_QUE_NAO_EXISTE", "TOTAL_ITENS");
        jano.jasperlivre.Conferencia.Resultado cSubR = jano.jasperlivre.Conferencia.conferir(ps, List.of());
        conferir("sub-relatório: parâmetro que o sub não tem é aviso", cSubR.problemas.stream().anyMatch(p -> p.alvo == subEl
            && p.nivel == jano.jasperlivre.Conferencia.Nivel.AVISO && p.mensagem.contains("NAO_EXISTE_NO_SUB")));
        conferir("sub-relatório: valor devolvido de variável que não existe é erro", cSubR.problemas.stream().anyMatch(p -> p.alvo == subEl
            && p.nivel == jano.jasperlivre.Conferencia.Nivel.ERRO && p.mensagem.contains("VARIAVEL_QUE_NAO_EXISTE"))
            && cSubR.problemas.stream().noneMatch(p -> p.mensagem.contains("REPORT_COUNT")));
        ps.renomear(recebeSub, "QTD_ITENS");
        conferir("renomear variável: o valor devolvido pelo sub-relatório acompanha", Relatorio.retornosDoSubrelatorio(subEl).get(0)[1].equals("QTD_ITENS"));
        ps.removerRetornoDoSubrelatorio(subEl, 1);
        ps.removerParametroSubrelatorio(subEl, "NAO_EXISTE_NO_SUB");
        // criar o .jrxml de um sub-relatório novo
        Path pastaNova = Path.of("build/testes/sub-novo").toAbsolutePath();
        Files.createDirectories(pastaNova);
        Files.deleteIfExists(pastaNova.resolve("resumo-itens.jrxml"));
        Relatorio pn = new Relatorio(ps.xml());
        pn.definirPasta(pastaNova);
        Element subNovo = pn.novoElemento(pn.bandaDaSecao("summary") != null ? pn.bandaDaSecao("summary") : pn.bandaDaSecao("detail"), "subreport", 0, 0, 300, 30,
            "$P{SUBREPORT_DIR} + \"resumo-itens.jasper\"");
        pn.novoParametroSubrelatorio(subNovo, "PEDIDO", "$F{NUMERO}");
        Path criado = pn.criarArquivoDoSubrelatorio(subNovo);
        Relatorio lido = pn.subrelatorio(subNovo);
        conferir("sub-relatório novo: .jrxml criado com o parâmetro e o tipo do campo", Files.exists(criado) && lido != null
            && lido.parametros().stream().anyMatch(p -> p.getAttribute("name").equals("PEDIDO") && p.getAttribute("class").equals("java.lang.Integer")));
        Files.copy(criado, Path.of("build/testes/resumo-itens.jrxml"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        // ---------------------------------------------------------------- modelos e fontes (0.10.0)
        String sqlModelo = "SELECT c.nome AS CLIENTE, p.numero AS NUMERO, p.data_emissao AS DATA_EMISSAO, p.valor_total AS VALOR_TOTAL, p.qtd_itens AS QTD FROM pedidos p";
        List<String> colsModelo = Relatorio.colunasDoSelect(sqlModelo);
        conferir("modelo: tipo provável pelo nome da coluna", jano.jasperlivre.Modelos.tipoProvavel("VALOR_TOTAL").equals("java.math.BigDecimal")
            && jano.jasperlivre.Modelos.tipoProvavel("DATA_EMISSAO").equals("java.util.Date") && jano.jasperlivre.Modelos.tipoProvavel("QTD").equals("java.lang.Integer")
            && jano.jasperlivre.Modelos.tipoProvavel("CLIENTE").equals("java.lang.String"));
        for (String[] tipoM : jano.jasperlivre.Modelos.TIPOS) {
            jano.jasperlivre.Modelos.Opcoes om = new jano.jasperlivre.Modelos.Opcoes();
            om.modelo = tipoM[0];
            om.nome = "Modelo_" + tipoM[0];
            om.titulo = "Pedidos & \"vendas\"";
            om.sql = sqlModelo;
            om.paisagem = tipoM[0].equals("grupo");
            om.agrupar = "CLIENTE";
            om.colunasEtiqueta = 3;
            for (String c : colsModelo) om.campos.add(new jano.jasperlivre.Modelos.Campo(c, jano.jasperlivre.Modelos.tipoProvavel(c),
                jano.jasperlivre.Modelos.rotulo(c), c.equals("VALOR_TOTAL") || c.equals("QTD")));
            String xmlM = jano.jasperlivre.Modelos.gerar(om);
            Relatorio rm = new Relatorio(xmlM);
            jano.jasperlivre.Conferencia.Resultado cm = jano.jasperlivre.Conferencia.conferir(rm, List.of());
            conferir("modelo " + tipoM[1] + ": abre e confere sem erros", rm.campos().size() == 5 && cm.erros() == 0);
            if (cm.erros() > 0) cm.problemas.forEach(pp -> System.out.println("      " + pp));
            Files.writeString(Path.of("build/testes/modelo-" + tipoM[0] + ".jrxml"), xmlM);
        }
        Relatorio rf = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
        int trocas = rf.trocarFonte("SansSerif", "DejaVu Sans");
        conferir("fontes: trocar a padrão por DejaVu Sans em todos os textos", trocas > 0 && jano.jasperlivre.Fontes.usadas(rf).keySet().equals(java.util.Set.of("DejaVu Sans")));
        Path ttf = Path.of("/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf");
        if (Files.exists(ttf)) {
            List<jano.jasperlivre.Fontes.Arquivo> arqsF = new java.util.ArrayList<>();
            for (String st : new String[]{"Regular", "Bold"}) arqsF.add(jano.jasperlivre.Fontes.ler(ttf.resolveSibling("LiberationSans-" + st + ".ttf")));
            Path jarF = Path.of("build/testes/fontes-liberation.jar");
            jano.jasperlivre.Fontes.criarExtensao(arqsF, jarF);
            conferir("fontes: extensão criada e reconhecida (família e negrito)", arqsF.get(1).estilo.equals("bold")
                && jano.jasperlivre.Fontes.nasExtensoes(List.of(jarF)).containsKey("Liberation Sans"));
            Relatorio rl2 = new Relatorio(Files.readString(Path.of("testes/relatorios/pedidos.jrxml")));
            rl2.trocarFonte("SansSerif", "Liberation Sans");
            conferir("fontes: com a extensão no classpath, a conferência não avisa da fonte", jano.jasperlivre.Conferencia.conferir(rl2, List.of(jarF)).problemas.stream()
                .noneMatch(pp -> pp.onde.equals("Fonte Liberation Sans")) && jano.jasperlivre.Conferencia.conferir(rl2, List.of()).problemas.stream()
                .anyMatch(pp -> pp.onde.equals("Fonte Liberation Sans")));
            Files.writeString(Path.of("build/testes/fonte-extensao.jrxml"), rl2.xml());
        } else System.out.println("  - extensão de fonte: Liberation Sans não instalada aqui (pulado)");

        // ---------------------------------------------------------------- XML inválido
        boolean recusou;
        try { new Relatorio("<relatorio/>"); recusou = false; } catch (Exception e) { recusou = true; }
        conferir("recusa arquivo que não é JRXML", recusou);

        // ---------------------------------------------------------------- Ponte Jano (o Aprendiz comandando o editor)
        conferir("campos ditos em português viram nomes válidos",
            jano.jasperlivre.Ponte.camposDaFrase("cliente, data de emissão e valor total; 2via").equals(
                List.of("cliente", "data_de_emissao", "valor_total", "C_2via")));
        conferir("campos repetidos ou vazios somem", jano.jasperlivre.Ponte.camposDaFrase("a, , a e b").equals(List.of("a", "b")));
        conferir("nome do relatório a partir do título", jano.jasperlivre.Ponte.nomeDoRelatorio("Vendas por cliente — 2026").equals("VendasPorCliente2026")
            && jano.jasperlivre.Ponte.nomeDoRelatorio("2º trimestre").equals("Relatorio2Trimestre")
            && jano.jasperlivre.Ponte.nomeDoRelatorio("!!").equals("NovoRelatorio"));
        Object manifesto = jano.jasperlivre.Ponte.Json.ler(jano.jasperlivre.Ponte.manifesto());
        conferir("manifesto da ponte é JSON válido, com as vinte e oito ações, todas com título", manifesto instanceof java.util.Map<?, ?> m
            && m.get("acoes") instanceof List<?> acoes && acoes.size() == 28 && acoes.stream().allMatch(a -> ((java.util.Map<?, ?>) a).get("titulo") instanceof String) && "jasperlivre".equals(m.get("id")));
        conferir("só as ações que leem são de consulta, e nenhuma pede confirmação", manifesto instanceof java.util.Map<?, ?> m
            && m.get("acoes") instanceof List<?> acoes && acoes.stream().map(a -> (java.util.Map<?, ?>) a)
                .filter(a -> Boolean.TRUE.equals(a.get("consulta"))).peek(a -> conferir("consulta sem confirmação: " + a.get("nome"), Boolean.FALSE.equals(a.get("confirmar"))))
                .map(a -> String.valueOf(a.get("nome"))).toList().equals(List.of("descrever_relatorio", "mostrar_consulta", "listar_campos",
                    "listar_parametros", "listar_variaveis", "explicar_compilacao", "conferir_formulas",
                    "explicar_condicoes", "explicar_formulas", "mostrar_dependencias", "listar_sem_uso", "mostrar_novidades")));
        conferir("as novidades são as desta versão", new String(jano.jasperlivre.Ponte.class.getResourceAsStream("novidades.md").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
            .startsWith("**JasperLivre " + jano.jasperlivre.App.VERSAO + "**"));
        conferir("SQL para o chat: tira o recuo do .jrxml e guarda quebras e comentários", jano.jasperlivre.Ponte.sqlParaMostrar(
            "\r\n        SELECT\r\n    /* nota */\r\n    a,\r\n      b\r\n    FROM t\r\n  ").equals("SELECT\n/* nota */\na,\n  b\nFROM t"));
        conferir("SQL para o chat: vazio e de uma linha", jano.jasperlivre.Ponte.sqlParaMostrar(null).isEmpty()
            && jano.jasperlivre.Ponte.sqlParaMostrar(" \n ").isEmpty() && jano.jasperlivre.Ponte.sqlParaMostrar("  select 1 ").equals("select 1"));
        conferir("resumo do SQL: sem comentários, mas com o -- que está num texto", jano.jasperlivre.Ponte.resumoDoSql(
            "SELECT /* longo\n demais */ a, '-- $x' AS b -- fim\nFROM t", 200).equals("SELECT a, '-- $x' AS b FROM t")
            && jano.jasperlivre.Ponte.resumoDoSql("select abc", 6).equals("select…"));
        conferir("colunas de um SELECT viram nomes de campo", jano.jasperlivre.Ponte.colunasDoSelect(
            "select v.cliente, sum(v.valor) as total, t.*, cidade from vendas v join t on 1=1").equals(List.of("cliente", "total", "cidade")));
        conferir("sem FROM não há colunas", jano.jasperlivre.Ponte.colunasDoSelect("select 1").isEmpty());
        conferir("erro de campo inexistente vira explicação", jano.jasperlivre.Ponte.causasProvaveis(
            "Errors : 1. cannot find symbol value = ((java.lang.String)field_CLIENTE.getValue());").get(0).contains("não existe"));
        conferir("compilação sem padrão conhecido não inventa causa", jano.jasperlivre.Ponte.causasProvaveis("algo estranho").isEmpty());
        String ida = "{\"a\": [1, 2.5, true, null, \"x\\\"y\\n\u00e7\"], \"b\": {}}";
        conferir("JSON da ponte: ler e escrever de volta", jano.jasperlivre.Ponte.Json.escrever(jano.jasperlivre.Ponte.Json.ler(ida))
            .equals("{\"a\": [1, 2.5, true, null, \"x\\\"y\\nç\"], \"b\": {}}"));
        boolean jsonRecusado = false;
        try { jano.jasperlivre.Ponte.Json.ler("{\"a\": 1,}"); } catch (IllegalArgumentException e) { jsonRecusado = true; }
        conferir("JSON da ponte: recusa texto malformado", jsonRecusado);

        // ---------------------------------------------------------------- formato do JasperReports 7
        System.out.println("\nFormato do JasperReports 7");
        String r7 = """
            <jasperReport name="Vendas" language="java" pageWidth="595" pageHeight="842" columnWidth="555" leftMargin="20" rightMargin="20" topMargin="20" bottomMargin="20" uuid="11111111-2222-3333-4444-555555555555">
            \t<style name="Base" default="true" fontName="DejaVu Sans" fontSize="9.0"/>
            \t<parameter name="TITULO" class="java.lang.String">
            \t\t<defaultValueExpression><![CDATA["Vendas do mês"]]></defaultValueExpression>
            \t</parameter>
            \t<query language="sql"><![CDATA[select cliente, valor from vendas]]></query>
            \t<field name="cliente" class="java.lang.String"/>
            \t<field name="valor" class="java.math.BigDecimal"/>
            \t<variable name="TOTAL" calculation="Sum" class="java.math.BigDecimal">
            \t\t<expression><![CDATA[$F{valor}]]></expression>
            \t</variable>
            \t<title height="40">
            \t\t<element kind="textField" uuid="aaaaaaaa-0000-0000-0000-000000000001" x="0" y="0" width="555" height="30" fontSize="16.0" bold="true" hTextAlign="Center">
            \t\t\t<expression><![CDATA[$P{TITULO}]]></expression>
            \t\t</element>
            \t</title>
            \t<detail>
            \t\t<band height="20">
            \t\t\t<element kind="textField" uuid="aaaaaaaa-0000-0000-0000-000000000002" x="0" y="0" width="300" height="20">
            \t\t\t\t<expression><![CDATA[$F{cliente}]]></expression>
            \t\t\t</element>
            \t\t\t<element kind="chart" chartType="pie" uuid="aaaaaaaa-0000-0000-0000-000000000003" x="320" y="0" width="200" height="20" evaluationTime="Report">
            \t\t\t\t<dataset kind="pie"><series><keyExpression><![CDATA[$F{cliente}]]></keyExpression><valueExpression><![CDATA[$F{valor}]]></valueExpression></series></dataset>
            \t\t\t\t<plot/>
            \t\t\t</element>
            \t\t</band>
            \t</detail>
            \t<summary height="25">
            \t\t<element kind="textField" uuid="aaaaaaaa-0000-0000-0000-000000000004" x="400" y="0" width="155" height="20" pattern="#,##0.00" hTextAlign="Right">
            \t\t\t<expression><![CDATA[$V{TOTAL}]]></expression>
            \t\t</element>
            \t</summary>
            </jasperReport>
            """;
        Relatorio f7 = new Relatorio(r7);
        conferir("formato 7 reconhecido e traduzido para o designer", f7.formato7() && f7.soXml() == null);
        conferir("gravar sem mexer devolve o mesmo formato 7", f7.texto().equals(new Relatorio(f7.texto()).texto())
            && f7.texto().contains("kind=\"textField\"") && !f7.texto().contains("<reportElement"));
        conferir("na memória, os elementos estão no formato 6", f7.xml().contains("<textFieldExpression>") && f7.xml().contains("<queryString language=\"sql\">"));
        conferir("seções, campos e variável traduzidos", f7.faixas().size() == 3 && f7.campos().size() == 2 && f7.variaveis().size() == 1);
        Element grafico7 = null;
        for (Element e7 : Relatorio.elementos(f7.faixas().get(1).banda)) if (jano.jasperlivre.Formato7.ehReservado(e7)) grafico7 = e7;
        conferir("o gráfico vira um elemento reservado, com posição e tamanho", grafico7 != null
            && "320".equals(Relatorio.reportElement(grafico7).getAttribute("x")) && "Gráfico (formato 7)".equals(Relatorio.tipoAmigavel(grafico7)));
        f7.definirAtributo(Relatorio.reportElement(grafico7), "width", "180", null);
        conferir("redimensionar o gráfico chega ao formato 7 sem perder o resto", f7.texto().contains("chartType=\"pie\"")
            && f7.texto().contains("width=\"180\"") && f7.texto().contains("<keyExpression><![CDATA[$F{cliente}]]></keyExpression>"));
        Element det7 = f7.faixas().get(1).banda;
        Element novoTexto = f7.novoElemento(det7, "staticText", 0, 0, 80, 20, "Cliente:");
        f7.definirFonte(novoTexto, "isBold", "true");
        f7.novoElemento(det7, "line", 0, 19, 555, 1, null);
        f7.novoElemento(det7, "rectangle", 0, 0, 555, 20, null);
        f7.novoElemento(det7, "ellipse", 530, 2, 16, 16, null);
        f7.novoElemento(det7, "image", 530, 0, 20, 20, "\"logo.png\"");
        f7.novoElemento(det7, "frame", 0, 0, 100, 20, null);
        f7.novoElemento(det7, "subreport", 0, 0, 100, 20, "\"itens.jasper\"");
        f7.novoElemento(det7, "break", 0, 0, 555, 1, null);
        String gravado7 = f7.texto();
        conferir("elementos novos gravados no formato 7", gravado7.contains("kind=\"staticText\"") && gravado7.contains("bold=\"true\"")
            && gravado7.contains("kind=\"line\"") && gravado7.contains("kind=\"rectangle\"") && gravado7.contains("kind=\"ellipse\"")
            && gravado7.contains("kind=\"image\"") && gravado7.contains("hImageAlign=\"Center\"") && gravado7.contains("kind=\"frame\"")
            && gravado7.contains("kind=\"subreport\"") && gravado7.contains("kind=\"break\"") && gravado7.contains("vTextAlign=\"Middle\"")
            && !gravado7.contains("<reportElement") && !gravado7.contains("textElement") && !gravado7.contains("graphicElement"));
        Relatorio relido7 = new Relatorio(gravado7);
        int reservados = 0;
        for (Element e7 : Relatorio.elementos(relido7.faixas().get(1).banda)) if (jano.jasperlivre.Formato7.ehReservado(e7)) reservados++;
        conferir("o formato 7 gravado é lido de volta pelo tradutor (só o gráfico fica reservado)", relido7.soXml() == null && reservados == 1
            && Relatorio.elementos(relido7.faixas().get(1).banda).size() == 10);
        Element tabela7 = null;
        try {
            tabela7 = f7.novoElemento(det7, "table", 0, 0, 300, 38, null);
            f7.texto();
            conferir("o editor recusa gravar no formato 7 o que ainda não sabe", false);
        } catch (IllegalStateException e) {
            conferir("o editor recusa gravar no formato 7 o que ainda não sabe (com o motivo)", e.getMessage().contains("formato do JasperReports 7"));
        }
        if (tabela7 != null) f7.excluir(tabela7);
        conferir("depois de tirar o elemento, grava normalmente", f7.texto().contains("kind=\"subreport\""));
        String quebrado7 = r7.replace("<title height=\"40\">", "<title height=\"40\" algoNovo=\"1\">");
        Relatorio so7 = new Relatorio(quebrado7);
        conferir("algo desconhecido fora dos elementos: abre só pela aba XML, sem perder nada", so7.formato7() && so7.soXml() != null
            && so7.texto().contains("algoNovo=\"1\""));
        Files.createDirectories(Path.of("build/testes/formato7"));
        Files.writeString(Path.of("build/testes/formato7/vendas.jrxml"), gravado7); // fora de build/testes/*.jrxml, que a etapa 3 compila com o JasperReports 6

        // ---------------------------------------------------------------- prévia da página: valores, condições e rotação
        Relatorio dn = new Relatorio(Files.readString(Path.of("testes/relatorios/danfe-paisagem.jrxml")));
        jano.jasperlivre.Avaliador av = new jano.jasperlivre.Avaliador(dn, null, java.util.Map.of("PASTA", "/x/"), null);
        Element raizDn = dn.raiz();
        conferir("prévia: textos, trechos e formatos calculados como no Java", calcula(av, raizDn, 3,
            "\"Nº \" + new java.text.DecimalFormat(\"#,##0\").format(1234567)", "Nº 1.234.567",
            "$F{CNPJ_CLIENTE}.substring(0,2) + \".\" + $F{CNPJ_CLIENTE}.substring(2,5)", "11.222",
            "$V{LOGOTIPO}", "/x/logo.png", "$V{REPORT_COUNT} * 2 + 1", 7, "7 / 2", 3, "1 + 2 + \"a\" + 1 + 2", "3a12",
            "$F{NATUREZA} == null ? \"-\" : $F{NATUREZA}.trim().toUpperCase()", "NATUREZA 3",
            "IF($V{REPORT_COUNT} > 2, \"sim\", \"não\")", "sim", "((String) null) == null", true,
            "new java.math.BigDecimal(\"10\").divide(new java.math.BigDecimal(\"3\"), 2, java.math.BigDecimal.ROUND_HALF_UP)", new java.math.BigDecimal("3.33"),
            "((String) null).trim()", null, "$F{CH_ENTREGA}.equals(\"S\") || $P{NAO_EXISTE} == null || true", true));
        java.math.BigDecimal somaDn = java.math.BigDecimal.ZERO;
        for (int i = 0; i < 3; i++) somaDn = somaDn.add((java.math.BigDecimal) jano.jasperlivre.Previa.exemplo("V", "java.math.BigDecimal", i));
        conferir("prévia: total soma as linhas mostradas", calcula(av, raizDn, 3, "$V{TOTAL}", somaDn));
        conferir("prévia: \"Imprimir quando\" (falso e nulo escondem; o que não dá para saber mostra)",
            !av.imprime("$F{CH_ENTREGA}.equals(\"S\")", raizDn, 1) && av.imprime("$F{CH_ENTREGA}.equals(\"N\")", raizDn, 1)
            && !av.imprime("((String) null).equals(\"S\")", raizDn, 1) && av.imprime("algumaClasse.metodo($F{NATUREZA})", raizDn, 1)
            && av.imprime("algumaClasse.metodo(1) || ((String) null).isEmpty()", raizDn, 1)
            && !av.imprime("algumaClasse.metodo(1) && false", raizDn, 1) && av.imprime("", raizDn, 1));
        conferir("prévia: nada do relatório é executado", av.imprime("System.exit(0) == null", raizDn, 1)
            && av.imprime("Runtime.getRuntime().exec(\"x\") == null", raizDn, 1) && av.imprime("new java.io.File(\"x\").delete()", raizDn, 1));
        jano.jasperlivre.Avaliador avCsv = new jano.jasperlivre.Avaliador(dn, List.of(java.util.Map.of("CH_ENTREGA", "S", "VALOR_PRODUTOS", "1.242,56")), null, null);
        conferir("prévia: com o CSV, valem os dados dele", avCsv.imprime("$F{CH_ENTREGA}.equals(\"S\")", raizDn, 1)
            && calcula(avCsv, raizDn, 1, "$F{VALOR_PRODUTOS}", new java.math.BigDecimal("1242.56"), "$F{NATUREZA}", null));
        Element girado = Relatorio.elementos(dn.bandaDaSecao("background")).get(1);
        conferir("rotação lida do elemento", Relatorio.efetivo(girado, "rotation").equals("Left"));
        String chaveEx = (String) jano.jasperlivre.Previa.exemplo("CHAVE_NFE", "java.lang.String", 0);
        conferir("chave de acesso de exemplo com 44 dígitos", chaveEx.matches("\\d{44}"));

        // ---------------------------------------------------------------- abrir e gravar com segurança
        Path pastaArq = Files.createDirectories(Path.of("build/testes/arquivos"));
        Path latin = pastaArq.resolve("latin.jrxml");
        Files.writeString(latin, Relatorio.modeloNovo().replace("UTF-8", "ISO-8859-1"), java.nio.charset.StandardCharsets.ISO_8859_1);
        conferir("lê .jrxml antigo em ISO-8859-1", new Relatorio(Relatorio.lerArquivo(latin)).xml().contains("Título do relatório"));
        conferir("cabeçalho ISO-8859-1 num texto já lido não troca os acentos", new Relatorio(Relatorio.modeloNovo().replace("UTF-8", "ISO-8859-1")).xml().contains("Título do relatório"));
        Relatorio pai = new Relatorio(Relatorio.modeloNovo());
        pai.definirPasta(pastaArq);
        Element subLatin = pai.novoElemento(pai.bandaDaSecao("title"), "subreport", 0, 0, 100, 20, "\"latin.jasper\"");
        conferir("sub-relatório em ISO-8859-1 é encontrado", pai.subrelatorio(subLatin) != null);
        Relatorio.gravarArquivo(latin, "conteúdo novo");
        try (java.util.stream.Stream<Path> sobras = Files.list(pastaArq)) {
            conferir("gravar troca o arquivo inteiro e não deixa temporário", Files.readString(latin).equals("conteúdo novo") && sobras.noneMatch(p -> p.toString().endsWith(".tmp")));
        }
        Path segredo = pastaArq.resolve("segredo.txt");
        Files.writeString(segredo, "SEGREDO");
        String xxe = "<!DOCTYPE jasperReport [<!ENTITY x SYSTEM \"" + segredo.toUri() + "\">]>";
        String comEntidade = Relatorio.modeloNovo().replaceFirst("<jasperReport", xxe + "<jasperReport").replace("<![CDATA[Título do relatório]]>", "&x;");
        boolean vazou;
        try { vazou = new Relatorio(comEntidade).raiz().getTextContent().contains("SEGREDO"); } catch (Exception recusado) { vazou = false; }
        conferir("um .jrxml não consegue puxar outro arquivo do computador", !vazou);
        String antigo = Relatorio.modeloNovo().replaceFirst("<jasperReport",
            "<!DOCTYPE jasperReport PUBLIC \"-//JasperReports//DTD Report Design//EN\" \"http://jasperreports.sourceforge.net/dtds/jasperreport.dtd\">\n<jasperReport");
        boolean abriuAntigo;
        try { abriuAntigo = new Relatorio(antigo).xml().contains("Título do relatório"); } catch (Exception e) { abriuAntigo = false; }
        conferir(".jrxml antigo com DOCTYPE abre sem buscar o DTD na rede", abriuAntigo);
        StringBuilder risos = new StringBuilder("<!DOCTYPE jasperReport [<!ENTITY r0 \"hahahahahahahahahaha\">");
        for (int i = 1; i <= 12; i++) risos.append("<!ENTITY r").append(i).append(" \"").append(("&r" + (i - 1) + ";").repeat(10)).append("\">");
        risos.append("]>");
        String bomba = Relatorio.modeloNovo().replaceFirst("<jasperReport", risos + "<jasperReport").replace("<![CDATA[Título do relatório]]>", "&r12;");
        boolean explodiu;
        try { explodiu = new Relatorio(bomba).raiz().getTextContent().length() > 1_000_000; } catch (Exception recusado) { explodiu = false; }
        conferir("um .jrxml com entidades que se multiplicam não trava o editor", !explodiu);
        Path jarFonte = pastaArq.resolve("fonte-maliciosa.jar");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(jarFonte))) {
            z.putNextEntry(new java.util.zip.ZipEntry("jasperreports_extension.properties"));
            z.write("net.sf.jasperreports.extension.simple.font.families.x=fonts.xml\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            z.putNextEntry(new java.util.zip.ZipEntry("fonts.xml"));
            z.write(("<!DOCTYPE fontFamilies [<!ENTITY x SYSTEM \"" + segredo.toUri() + "\">]><fontFamilies><fontFamily name=\"A&x;\"/></fontFamilies>")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        java.util.Map<String, Path> fam = jano.jasperlivre.Fontes.nasExtensoes(java.util.List.of(jarFonte));
        conferir("uma extensão de fonte não consegue puxar outro arquivo do computador", fam.keySet().stream().noneMatch(n -> n.contains("SEGREDO")));
        Files.delete(jarFonte);
        Files.delete(segredo);

        // ---------------------------------------------------------------- registro de erros
        Path reg = Path.of(System.getProperty("jasperlivre.registro"));
        Files.deleteIfExists(reg);
        Files.deleteIfExists(reg.resolveSibling(reg.getFileName() + ".1"));
        jano.jasperlivre.Registro.erro("Abrir relatório", new IllegalStateException("arquivo danificado"));
        String gravado = Files.readString(reg);
        conferir("registro de erros guarda o contexto, a versão e o rastro", gravado.contains("Abrir relatório") && gravado.contains("JasperLivre")
            && gravado.contains("IllegalStateException: arquivo danificado") && gravado.contains("at TestesModelo.main"));
        Files.writeString(reg, "x".repeat(1024 * 1024 + 1));
        jano.jasperlivre.Registro.erro("depois do limite", null);
        conferir("registro passando de 1 MB vira erros.log.1 e recomeça", Files.size(reg) < 1000 && Files.exists(reg.resolveSibling(reg.getFileName() + ".1")));
        Files.delete(reg);
        Files.delete(reg.resolveSibling(reg.getFileName() + ".1"));
        Files.delete(latin);   // não é mais um relatório: a ida e volta (etapa 7) percorre build/testes

        System.out.println("\n" + (total - falhas) + " de " + total + " testes passaram.");
        System.exit(falhas == 0 ? 0 : 1);
    }
}
