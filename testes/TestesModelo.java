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
        conferir("método em campo que pode ser nulo é aviso", uma.apply("$F{CLIENTE}.trim()", null).avisos() == 1);
        conferir("com verificação de nulo, sem aviso", uma.apply("$F{CLIENTE} == null ? \"\" : $F{CLIENTE}.trim()", null).problemas.isEmpty());
        conferir("tipo do resultado", uma.apply("$F{VALOR}.add(java.math.BigDecimal.ONE)", null).tipos.get(0).equals("java.math.BigDecimal"));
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
        conferir("dados de exemplo coerentes", jano.jasperlivre.Previa.exemplo("NOT_ST_CNPJEMIT", "java.lang.String", 0).equals("43238138000136")
            && ((String) jano.jasperlivre.Previa.exemplo("NOT_ST_CHAVEACESSO", "java.lang.String", 0)).length() >= 44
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

        // ---------------------------------------------------------------- XML inválido
        boolean recusou;
        try { new Relatorio("<relatorio/>"); recusou = false; } catch (Exception e) { recusou = true; }
        conferir("recusa arquivo que não é JRXML", recusou);

        System.out.println("\n" + (total - falhas) + " de " + total + " testes passaram.");
        System.exit(falhas == 0 ? 0 : 1);
    }
}
