package jano.jasperlivre;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.undo.UndoManager;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * As ações que o Aprendiz pede ao editor pela Ponte Jano (criar relatório, adicionar ou remover campo, trocar a
 * consulta, compilar...). Cada ação roda na thread da interface e mexe na {@link Janela} em uso.
 */
final class AcoesDaPonte {

    private final Janela j;

    AcoesDaPonte(Janela j) { this.j = j; }

    /** Executa uma ação pedida pelo Aprendiz. Chamada pela thread da ponte, fora da thread da interface. */
    Ponte.Resposta executar(String acao, Map<String, Object> p, boolean confirmado) {
        return switch (acao) {
            case "criar_relatorio" -> naTela(() -> ponteCriar(p));
            case "mudar_orientacao" -> naTela(() -> ponteOrientacao(p));
            case "compilar" -> ponteCompilar();
            case "descrever_relatorio" -> consultar(this::ponteDescrever);
            case "mostrar_consulta" -> consultar(this::ponteMostrarConsulta);
            case "listar_campos" -> consultar(() -> ponteListarCampos(p));
            case "listar_parametros" -> consultar(() -> ponteListarParametros(p));
            case "listar_variaveis" -> consultar(() -> ponteListarVariaveis(p));
            case "adicionar_campo" -> naTela(() -> j.rel == null ? ponteAdicionarCampo(p) : j.rel.emUmPasso(() -> ponteAdicionarCampo(p)));
            case "remover_campo" -> naTela(() -> j.rel == null ? ponteRemoverCampo(p) : j.rel.emUmPasso(() -> ponteRemoverCampo(p)));
            case "definir_consulta" -> naTela(() -> j.rel == null ? ponteDefinirConsulta(p) : j.rel.emUmPasso(() -> ponteDefinirConsulta(p)));
            case "explicar_compilacao" -> ponteExplicarCompilacao();
            case "agrupar_por" -> naTela(() -> emUmPasso(() -> ponteAgrupar(p)));
            case "adicionar_total" -> naTela(() -> emUmPasso(() -> ponteTotal(p)));
            case "numerar_paginas" -> naTela(() -> emUmPasso(this::ponteNumerarPaginas));
            case "mudar_titulo" -> naTela(() -> emUmPasso(() -> ponteTitulo(p)));
            case "adicionar_parametro" -> naTela(() -> emUmPasso(() -> ponteParametro(p)));
            case "conferir_formulas" -> ponteConferir();
            default -> Ponte.Resposta.erro(400, "acao_desconhecida", "Ação não declarada.", null, null);
        };
    }

    /** Roda na thread da interface, com a janela na frente, e devolve o resultado para a ponte. */
    Ponte.Resposta naTela(java.util.function.Supplier<Ponte.Resposta> s) {
        return naInterface(() -> { j.toFront(); return s.get(); });
    }

    /** Ação que só lê: não traz a janela para a frente, para não cobrir a resposta no Aprendiz. */
    Ponte.Resposta consultar(java.util.function.Supplier<Ponte.Resposta> s) {
        return naInterface(() -> j.rel == null
            ? Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null) : s.get());
    }

    private static Ponte.Resposta naInterface(java.util.function.Supplier<Ponte.Resposta> s) {
        Ponte.Resposta[] r = new Ponte.Resposta[1];
        try {
            SwingUtilities.invokeAndWait(() -> r[0] = s.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Ponte.Resposta.erro(500, "falha_execucao", "O JasperLivre foi interrompido.", null, null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Erro no JasperLivre: " + e.getCause().getMessage(), null, null);
        }
        return r[0];
    }

    static String textoDe(Map<String, Object> p, String chave) {
        Object v = p.get(chave);
        return v == null ? "" : v.toString().trim();
    }

    Ponte.Resposta ponteCriar(Map<String, Object> p) {
        String titulo = textoDe(p, "titulo");
        List<String> nomes = Ponte.camposDaFrase(textoDe(p, "campos"));
        if (titulo.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o título.", "titulo", null);
        if (nomes.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Faltam os campos.", "campos", null);
        String modelo = switch (textoDe(p, "modelo")) {
            case "grupos" -> Modelos.GRUPO;
            case "etiquetas" -> Modelos.ETIQUETAS;
            case "ficha" -> Modelos.FICHA;
            case "branco" -> Modelos.BRANCO;
            default -> Modelos.LISTA;
        };
        Modelos.Opcoes o = new Modelos.Opcoes();
        o.modelo = modelo;
        o.titulo = titulo;
        o.nome = Ponte.nomeDoRelatorio(titulo);
        o.paisagem = "paisagem".equals(textoDe(p, "orientacao"));
        boolean comTotais = modelo.equals(Modelos.LISTA) || modelo.equals(Modelos.GRUPO);
        for (String n : nomes) {
            String classe = Modelos.tipoProvavel(n);
            o.campos.add(new Modelos.Campo(n, classe, Modelos.rotulo(n), comTotais && classe.endsWith("BigDecimal")));
        }
        if (modelo.equals(Modelos.GRUPO)) {
            String pedido = Ponte.camposDaFrase(textoDe(p, "agrupar")).stream().findFirst().orElse("");
            o.agrupar = nomes.stream().filter(n -> n.equalsIgnoreCase(pedido)).findFirst().orElse(null);
            if (o.agrupar == null) {
                return Ponte.Resposta.erro(409, "ambiguo", pedido.isEmpty() ? "Separar os grupos por qual campo?"
                    : "O campo \"" + pedido + "\" não está na lista. Separar os grupos por qual?", "agrupar", nomes);
            }
        }
        try {
            j.carregar(Modelos.gerar(o), null);
            j.rel.alterado();
        } catch (Exception e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui montar o relatório: " + e.getMessage(), null, null);
        }
        String nomeModelo = Arrays.stream(Modelos.TIPOS).filter(t -> t[0].equals(modelo)).map(t -> t[1].toLowerCase(Locale.ROOT)).findFirst().orElse(modelo);
        StringBuilder campos = new StringBuilder();
        for (Modelos.Campo c : o.campos) {
            String tipo = Arrays.stream(Modelos.TIPOS_CAMPO).filter(t -> t[1].equals(c.classe)).map(t -> t[0].toLowerCase(Locale.ROOT)).findFirst().orElse(c.classe);
            campos.append("\n- ").append(c.nome).append(" (").append(tipo).append(c.total ? ", com total" : "").append(")");
        }
        j.status("Relatório criado pelo Aprendiz: " + o.nome);
        return Ponte.Resposta.ok("Criei o relatório **" + titulo + "** (" + nomeModelo + ", " + (o.paisagem ? "paisagem" : "retrato")
            + (o.agrupar != null ? ", agrupado por " + o.agrupar : "") + ") numa aba nova do JasperLivre, com os campos:" + campos
            + "\nOs tipos foram deduzidos pelo nome; ajuste no painel Dados, se precisar. Para gerar o .jasper, peça: compila o relatório.",
            Map.of("nome", o.nome, "modelo", modelo, "campos", nomes));
    }

    /** Nome de campo citado pelo usuário → o campo do relatório (sem diferença de maiúsculas, acentos e espaços). */
    Element campoCitado(String dito) {
        List<String> nomes = Ponte.camposDaFrase(dito);
        if (nomes.isEmpty()) return null;
        for (Element c : j.rel.campos()) if (c.getAttribute("name").equalsIgnoreCase(nomes.get(0))) return c;
        return null;
    }

    List<String> nomesDosCampos() {
        List<String> r = new ArrayList<>();
        for (Element c : j.rel.campos()) r.add(c.getAttribute("name"));
        return r;
    }

    /** Cria o campo e uma coluna: o valor no Detalhe e o título no Cabeçalho da coluna, à direita das que já existem. */
    Ponte.Resposta ponteAdicionarCampo(Map<String, Object> p) {
        if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto. Peça antes: cria um relatório novo.", null, null);
        if (j.rel.soXml() != null) return Ponte.Resposta.erro(400, "falha_execucao", "Relatório no formato do JasperReports 7 que só a aba XML edita: adicione o campo pelo painel Dados.", null, null);
        List<String> nomes = Ponte.camposDaFrase(textoDe(p, "nome"));
        if (nomes.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o nome do campo.", "nome", null);
        String nome = nomes.get(0);
        if (j.rel.existe("field", nome) || campoCitado(nome) != null)
            return Ponte.Resposta.erro(400, "parametro_invalido", "O relatório já tem o campo " + nome + ".", "nome", null);
        String tipo = textoDe(p, "tipo");
        String classe = Modelos.tipoProvavel(nome);
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[0].equalsIgnoreCase(tipo)) classe = t[1];
        j.rel.novoDado("field", nome, classe, null);
        String onde = "";
        Element detalhe = j.rel.bandaDaSecao("detail");
        if (detalhe != null) {
            int x = 0;
            for (Element e : Relatorio.elementos(detalhe)) {
                Element re = Relatorio.reportElement(e);
                x = Math.max(x, Integer.parseInt(re.getAttribute("x").isEmpty() ? "0" : re.getAttribute("x"))
                    + Integer.parseInt(re.getAttribute("width").isEmpty() ? "0" : re.getAttribute("width")));
            }
            int largura = 100, util = j.rel.larguraPagina() - j.rel.margem("left") - j.rel.margem("right");
            int altura = Math.max(16, Math.min(20, Relatorio.altura(detalhe)));
            boolean numero = classe.endsWith("BigDecimal") || classe.endsWith("Integer") || classe.endsWith("Long") || classe.endsWith("Double");
            String padrao = classe.endsWith("BigDecimal") || classe.endsWith("Double") ? "#,##0.00"
                : classe.endsWith("Timestamp") ? "dd/MM/yyyy HH:mm" : classe.endsWith("Date") ? "dd/MM/yyyy" : "";
            // a coluna nova copia o estilo da primeira coluna (fonte, bordas, altura): só muda texto, posição e formato
            Element valor = colunaModelo(detalhe, "textField");
            if (valor != null) valor = j.rel.duplicar(valor);
            else valor = j.rel.novoElemento(detalhe, "textField", x, 0, largura, altura, "$F{" + nome + "}");
            posicionarCopia(valor, x, largura, numero);
            j.rel.definirConteudo(valor, "$F{" + nome + "}");
            if (padrao.isEmpty()) valor.removeAttribute("pattern"); else valor.setAttribute("pattern", padrao);
            Element cabecalho = j.rel.bandaDaSecao("columnHeader");
            if (cabecalho != null) {
                Element titulo = colunaModelo(cabecalho, "staticText");
                if (titulo != null) titulo = j.rel.duplicar(titulo);
                else titulo = j.rel.novoElemento(cabecalho, "staticText", x, 0, largura, Math.max(16, Math.min(20, Relatorio.altura(cabecalho))), Modelos.rotulo(nome));
                posicionarCopia(titulo, x, largura, numero);
                j.rel.definirConteudo(titulo, Modelos.rotulo(nome));
            }
            boolean apertou = x + largura > util && encaixarColunas(util, x + largura);
            onde = " e uma coluna" + (cabecalho != null ? " (título no Cabeçalho da coluna, valor no Detalhe)" : " no Detalhe")
                + (apertou ? ". Para caber na página, estreitei as colunas na mesma proporção; se ficarem apertadas, peça: põe o relatório em paisagem" : "");
        }
        j.rel.alterado();
        j.designer.repaint();
        j.status("Campo " + nome + " adicionado pelo Aprendiz.");
        return Ponte.Resposta.ok("Adicionei o campo **" + nome + "** (" + tipoCurto(classe) + ")" + onde + ". Ctrl+Z desfaz.",
            Map.of("nome", nome, "classe", classe));
    }

    /** A coluna mais à esquerda daquele tipo na faixa: o modelo de estilo da coluna nova (null se não houver). */
    static Element colunaModelo(Element banda, String tag) {
        Element melhor = null;
        int menor = Integer.MAX_VALUE;
        for (Element e : Relatorio.elementos(banda)) {
            if (!tag.equals(e.getTagName())) continue;
            String x = Relatorio.reportElement(e).getAttribute("x");
            int v = x.isEmpty() ? 0 : Integer.parseInt(x);
            if (v < menor) { menor = v; melhor = e; }
        }
        return melhor;
    }

    /** Põe a cópia na posição da coluna nova (o duplicar desloca 10 pt) e alinha números à direita. */
    void posicionarCopia(Element el, int x, int largura, boolean numero) {
        Element re = Relatorio.reportElement(el);
        String y = re.getAttribute("y");
        re.setAttribute("x", String.valueOf(x));
        re.setAttribute("y", String.valueOf(Math.max(0, (y.isEmpty() ? 10 : Integer.parseInt(y)) - 10)));
        re.setAttribute("width", String.valueOf(largura));
        j.rel.textElement(el, true).setAttribute("textAlignment", numero ? "Right" : "Left");
    }

    /**
     * Estreita na mesma proporção as colunas das faixas de tabela (cabeçalho da coluna, detalhe, rodapé da coluna e
     * resumo) para caberem na largura útil. Título, cabeçalho e rodapé da página não mudam.
     */
    boolean encaixarColunas(int util, int direita) {
        double f = (double) util / direita;
        boolean mudou = false;
        for (String secao : new String[]{"columnHeader", "detail", "columnFooter", "summary"}) {
            Element banda = j.rel.bandaDaSecao(secao);
            if (banda == null) continue;
            for (Element e : Relatorio.elementos(banda)) {
                Element re = Relatorio.reportElement(e);
                int x = re.getAttribute("x").isEmpty() ? 0 : Integer.parseInt(re.getAttribute("x"));
                int w = re.getAttribute("width").isEmpty() ? 0 : Integer.parseInt(re.getAttribute("width"));
                re.setAttribute("x", String.valueOf((int) Math.floor(x * f)));
                re.setAttribute("width", String.valueOf(Math.max(10, (int) Math.floor(w * f))));
                mudou = true;
            }
        }
        return mudou;
    }

    /** Tira o campo e as colunas que mostram só ele (o valor no Detalhe e o título na mesma posição do Cabeçalho). */
    Ponte.Resposta ponteRemoverCampo(Map<String, Object> p) {
        if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        Element campo = campoCitado(textoDe(p, "nome"));
        if (campo == null) return Ponte.Resposta.erro(409, "ambiguo", "Não achei esse campo no relatório. Qual deles?", "nome", nomesDosCampos());
        String nome = campo.getAttribute("name");
        String expr = "$F{" + nome + "}";
        List<String> posicoes = new ArrayList<>();
        Element detalhe = j.rel.bandaDaSecao("detail");
        int colunas = 0;
        if (detalhe != null) {
            for (Element e : Relatorio.elementos(detalhe)) {
                if (!"textField".equals(e.getTagName()) || !expr.equals(Relatorio.expressao(e, "textFieldExpression").strip())) continue;
                Element re = Relatorio.reportElement(e);
                posicoes.add(re.getAttribute("x") + "/" + re.getAttribute("width"));
                j.rel.excluir(e);
                colunas++;
            }
            Element cabecalho = j.rel.bandaDaSecao("columnHeader");
            if (cabecalho != null) for (Element e : Relatorio.elementos(cabecalho)) {
                Element re = Relatorio.reportElement(e);
                if ("staticText".equals(e.getTagName()) && posicoes.contains(re.getAttribute("x") + "/" + re.getAttribute("width"))) j.rel.excluir(e);
            }
        }
        j.rel.removerDado(campo);
        j.rel.alterado();
        j.designer.repaint();
        j.status("Campo " + nome + " removido pelo Aprendiz.");
        return Ponte.Resposta.ok("Removi o campo **" + nome + "**" + (colunas > 0 ? " e a coluna dele" : "")
            + ". Se alguma fórmula, total ou grupo usava esse campo, a compilação vai apontar. Ctrl+Z desfaz.", Map.of("nome", nome));
    }

    /** Troca a consulta SQL e avisa quais colunas do SELECT ainda não têm campo no relatório. */
    Ponte.Resposta ponteDefinirConsulta(Map<String, Object> p) {
        if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        String sql = textoDe(p, "sql");
        if (sql.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta a consulta.", "sql", null);
        if (!sql.matches("(?is)\\s*(select|with)\\b.*"))
            return Ponte.Resposta.erro(400, "parametro_invalido", "A consulta precisa começar com SELECT (ou WITH). Escreva depois de dois-pontos: usa esta consulta SQL: select ...", "sql", null);
        j.rel.definirConsulta(sql);
        j.designer.repaint();
        List<String> semCampo = new ArrayList<>();
        for (String coluna : Ponte.colunasDoSelect(sql)) if (campoCitado(coluna) == null) semCampo.add(coluna);
        j.status("Consulta SQL trocada pelo Aprendiz.");
        return Ponte.Resposta.ok("Troquei a consulta SQL do relatório **" + j.rel.nome() + "**. Ctrl+Z desfaz."
            + (semCampo.isEmpty() ? "" : "\nColunas da consulta que ainda não são campos do relatório: " + String.join(", ", semCampo)
                + ". Para mostrar uma delas, peça: adiciona o campo " + semCampo.get(0) + "."),
            Map.of("sem_campo", semCampo));
    }

    /** Ação de consulta: o que tem no relatório aberto (só lê, não muda nada). */
    Ponte.Resposta ponteDescrever() {
        StringBuilder t = new StringBuilder("Relatório **" + j.rel.nome() + "**");
        t.append(j.arquivo == null ? " (ainda não salvo)" : " (" + j.arquivo + ")").append(":\n");
        t.append("- Página: ").append(j.rel.paisagem() ? "paisagem" : "retrato")
         .append(", ").append(j.rel.larguraPagina()).append(" × ").append(j.rel.alturaPagina()).append(" pt\n");
        t.append("- Margens: ").append(j.rel.margem("left")).append(" (esquerda), ").append(j.rel.margem("right")).append(" (direita), ")
         .append(j.rel.margem("top")).append(" (cima) e ").append(j.rel.margem("bottom")).append(" (baixo) pt\n");
        String sql = Ponte.resumoDoSql(j.rel.consulta(), 220);
        t.append("- Consulta SQL: ").append(sql.isEmpty() ? "nenhuma" : "`" + sql.replace('`', '\'') + "` (inteira: *mostra o sql do relatório*)").append("\n");
        List<String> campos = new ArrayList<>();
        for (Element c : j.rel.campos()) campos.add(c.getAttribute("name") + " (" + tipoCurto(c.getAttribute("class")) + ")");
        int mostrados = campos.size() > MAX_CAMPOS_NO_RESUMO + 5 ? MAX_CAMPOS_NO_RESUMO : campos.size();
        t.append("- Campos (").append(campos.size()).append("): ").append(campos.isEmpty() ? "nenhum" : String.join(", ", campos.subList(0, mostrados)))
         .append(mostrados < campos.size() ? " e mais " + (campos.size() - mostrados) + " (todos: *lista os campos*)" : "").append("\n");
        List<String> params = new ArrayList<>();
        for (Element pa : j.rel.parametros()) params.add(pa.getAttribute("name"));
        t.append("- Parâmetros: ").append(params.isEmpty() ? "nenhum" : String.join(", ", params)).append("\n");
        List<String> grupos = new ArrayList<>();
        for (Element g : j.rel.grupos()) grupos.add(g.getAttribute("name"));
        t.append("- Grupos: ").append(grupos.isEmpty() ? "nenhum" : String.join(", ", grupos)).append("\n");
        t.append("- Variáveis: ").append(j.rel.variaveis().size()).append("\n");
        List<String> subs = new ArrayList<>();
        for (Element s : j.rel.subrelatorios()) {
            String nome = Relatorio.arquivoSubrelatorio(s);
            subs.add(nome == null ? "um sem nome fixo (vem de uma expressão)" : nome);
        }
        t.append("- Sub-relatórios: ").append(subs.isEmpty() ? "nenhum" : String.join(", ", new LinkedHashSet<>(subs))).append("\n");
        t.append("- JasperReports escolhido na barra: ").append(Objects.requireNonNullElse(j.versao.getSelectedItem(), "nenhum")).append("\n");
        Janela.Compilacao c = j.ultimaCompilacao;
        t.append("- Última compilação: ").append(c == null ? "nenhuma nesta sessão"
            : (c.ok() ? "concluída" : "**falhou** (peça: por que a compilação falhou?)") + " com JasperReports " + c.versao());
        return Ponte.Resposta.ok(t.toString(), Map.of("nome", j.rel.nome(), "campos", campos, "grupos", grupos));
    }

    private static final int MAX_CAMPOS_NO_RESUMO = 25;

    /** Ação de consulta: o SQL inteiro, como está no relatório. */
    Ponte.Resposta ponteMostrarConsulta() {
        String sql = Ponte.sqlParaMostrar(j.rel.consulta());
        if (sql.isEmpty()) return Ponte.Resposta.ok("O relatório **" + j.rel.nome() + "** não tem consulta SQL. Para pôr uma, peça: "
            + "*usa esta consulta: select ...*", Map.of("cortada", false));
        boolean cortada = sql.length() > Ponte.MAX_SQL_NO_CHAT;
        // Três crases fechariam o bloco de código no chat.
        String mostrada = (cortada ? sql.substring(0, Ponte.MAX_SQL_NO_CHAT) : sql).replace("```", "` ` `");
        long linhas = sql.lines().count();
        return Ponte.Resposta.ok("Consulta SQL de **" + j.rel.nome() + "** (" + linhas + (linhas == 1 ? " linha" : " linhas") + "):\n```sql\n" + mostrada + "\n```"
            + (cortada ? "\nA consulta é muito longa e foi cortada aqui: veja o resto em **Dados → Consulta SQL**." : ""), Map.of("cortada", cortada));
    }

    /** "- **NOME** (tipo): detalhe" de cada item, ou só do que foi pedido pelo nome; se ele não existe, avisa e lista todos. */
    private Ponte.Resposta listar(String plural, List<Element> todos, Map<String, Object> p, java.util.function.Function<Element, String> detalhe) {
        if (todos.isEmpty()) return Ponte.Resposta.ok("O relatório **" + j.rel.nome() + "** não tem " + plural + ".", Map.of("total", 0));
        String nome = textoDe(p, "nome").replaceAll("^\\$[FPV]\\{|\\}$", "");
        List<Element> escolhidos = todos.stream().filter(e -> e.getAttribute("name").equalsIgnoreCase(nome)).toList();
        StringBuilder t = new StringBuilder();
        if (escolhidos.isEmpty()) {
            escolhidos = todos;
            if (!nome.isEmpty()) t.append("Não achei **").append(nome).append("** na lista de ").append(plural).append(". Estes são todos:\n\n");
            t.append("**").append(j.rel.nome()).append("** · ").append(plural).append(": ").append(todos.size()).append("\n");
        }
        for (Element e : escolhidos)
            t.append("- **").append(e.getAttribute("name")).append("** (").append(tipoCurto(e.getAttribute("class"))).append(")").append(detalhe.apply(e)).append("\n");
        return Ponte.Resposta.ok(t.toString().strip(), Map.of("total", todos.size(), "nomes", escolhidos.stream().map(e -> e.getAttribute("name")).toList()));
    }

    /** Uma expressão do relatório numa linha, para caber num item de lista. */
    private static String emCodigo(String expressao) {
        String s = expressao.strip().replaceAll("\\s+", " ").replace('`', '\'');
        return "`" + (s.length() > 300 ? s.substring(0, 300) + "…" : s) + "`";
    }

    Ponte.Resposta ponteListarCampos(Map<String, Object> p) { return listar("campos", j.rel.campos(), p, e -> ""); }

    Ponte.Resposta ponteListarParametros(Map<String, Object> p) {
        return listar("parâmetros", j.rel.parametros(), p, e -> {
            String padrao = Relatorio.expressao(e, "defaultValueExpression");
            return padrao.isBlank() ? "" : ": padrão " + emCodigo(padrao);
        });
    }

    Ponte.Resposta ponteListarVariaveis(Map<String, Object> p) {
        return listar("variáveis", j.rel.variaveis(), p, e -> {
            String expressao = Relatorio.expressao(e, "variableExpression"), calculo = e.getAttribute("calculation");
            return (calculo.isEmpty() || "Nothing".equals(calculo) ? "" : ", " + CALCULOS.getOrDefault(calculo, calculo))
                + (expressao.isBlank() ? "" : ": " + emCodigo(expressao));
        });
    }

    private static final Map<String, String> CALCULOS = Map.of("Sum", "soma", "Count", "contagem", "DistinctCount", "contagem sem repetir",
        "Average", "média", "Lowest", "menor", "Highest", "maior", "First", "primeiro", "System", "calculada pelo sistema");

    static String tipoCurto(String classe) {
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[1].equals(classe)) return t[0].toLowerCase(Locale.ROOT);
        return classe == null || classe.isEmpty() ? "texto" : classe.substring(classe.lastIndexOf('.') + 1);
    }

    /** Ação de consulta: as mensagens da última compilação e a causa mais provável dos erros comuns. */
    Ponte.Resposta ponteExplicarCompilacao() {
        Janela.Compilacao c = j.ultimaCompilacao;
        if (c == null) return Ponte.Resposta.ok("Nenhum relatório foi compilado nesta sessão. Peça: compila o relatório.", Map.of());
        if (c.ok()) return Ponte.Resposta.ok("A última compilação (" + c.arquivo().getFileName() + ", JasperReports " + c.versao()
            + ") terminou **sem erro**.", Map.of("ok", true));
        List<String> uteis = c.mensagens().stream().filter(l -> !l.isBlank() && !l.startsWith("Picked up ")).toList();
        String todas = String.join("\n", uteis);
        List<String> causas = Ponte.causasProvaveis(todas);
        StringBuilder t = new StringBuilder("A compilação de **" + c.arquivo().getFileName() + "** com JasperReports " + c.versao() + " falhou.\n");
        if (!causas.isEmpty()) {
            t.append("\nCausa mais provável:\n");
            for (String causa : causas) t.append("- ").append(causa).append("\n");
        }
        t.append("\nÚltimas mensagens do compilador:\n```\n")
         .append(String.join("\n", uteis.subList(Math.max(0, uteis.size() - 8), uteis.size()))).append("\n```");
        return Ponte.Resposta.ok(t.toString(), Map.of("ok", false, "causas", causas));
    }

    Ponte.Resposta ponteOrientacao(Map<String, Object> p) {
        if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
        if (j.rel.soXml() != null) return Ponte.Resposta.erro(400, "falha_execucao", "Relatório no formato do JasperReports 7 que só a aba XML edita: mude a página por lá.", null, null);
        String pedido = textoDe(p, "orientacao");
        if (!pedido.equals("paisagem") && !pedido.equals("retrato"))
            return Ponte.Resposta.erro(400, "parametro_invalido", "Use retrato ou paisagem.", "orientacao", List.of("retrato", "paisagem"));
        boolean paisagem = pedido.equals("paisagem");
        if (j.rel.paisagem() == paisagem) return Ponte.Resposta.ok("A página já está em " + pedido + ".", Map.of("orientacao", pedido));
        int w = j.rel.larguraPagina(), h = j.rel.alturaPagina();
        int largura = paisagem ? Math.max(w, h) : Math.min(w, h), altura = paisagem ? Math.min(w, h) : Math.max(w, h);
        j.rel.definirPagina(largura, altura, paisagem, j.rel.margem("left"), j.rel.margem("right"), j.rel.margem("top"), j.rel.margem("bottom"));
        j.designer.repaint();
        j.status("Página em " + pedido + ".");
        return Ponte.Resposta.ok("Pronto: a página de **" + j.rel.nome() + "** agora está em " + pedido + " ("
            + largura + " × " + altura + " pt). Confira se as colunas cabem na largura nova.", Map.of("orientacao", pedido));
    }

    /** Salva (numa pasta padrão, se for um relatório novo) e compila, esperando o resultado para responder. */
    Ponte.Resposta ponteCompilar() {
        Object[] alvo = new Object[3]; // arquivo, destino, versão
        Ponte.Resposta preparo = naTela(() -> {
            if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
            Compilador.Versao v = (Compilador.Versao) j.versao.getSelectedItem();
            if (v == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhuma versão do JasperReports instalada (menu Compilar).", null, null);
            if (j.arquivo == null) {
                Path pasta = Paths.get(System.getProperty("user.home"), "JasperLivre");
                try { Files.createDirectories(pasta); } catch (IOException e) {
                    return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui criar " + pasta + ": " + e.getMessage(), null, null);
                }
                Path p = pasta.resolve(j.rel.nome() + ".jrxml");
                for (int n = 2; Files.exists(p); n++) p = pasta.resolve(j.rel.nome() + "-" + n + ".jrxml");
                j.arquivo = p;
                j.atual.arquivo = p;
                j.rel.definirPasta(p.getParent());
                j.designer.setPastaBase(p.getParent());
            }
            boolean antes = j.compilarAoSalvar.isSelected();
            j.compilarAoSalvar.setSelected(false); // a ponte compila e espera o resultado
            try { if (!j.salvar(false)) return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui j.salvar o relatório.", null, null); }
            finally { j.compilarAoSalvar.setSelected(antes); }
            alvo[0] = j.arquivo;
            alvo[1] = Paths.get(j.arquivo.toString().replaceAll("(?i)\\.jrxml$", "") + ".jasper");
            alvo[2] = v;
            j.log("Compilando " + j.arquivo.getFileName() + " com JasperReports " + v.nome + " (pedido pelo Aprendiz)…");
            j.status("Compilando…");
            return null;
        });
        if (preparo != null) return preparo;
        Path jrxml = (Path) alvo[0], jasper = (Path) alvo[1];
        Compilador.Versao v = (Compilador.Versao) alvo[2];
        List<String> saida = Collections.synchronizedList(new ArrayList<>());
        int rc;
        Runnable fim = j.ocupado("Compilando " + jrxml.getFileName() + " (pedido pelo Aprendiz)…");
        try {
            rc = Compilador.compilar(v, jrxml, jasper, linha -> { saida.add(linha); SwingUtilities.invokeLater(() -> j.log(linha)); });
        } catch (IOException e) {
            return Ponte.Resposta.erro(500, "falha_execucao", "Erro ao executar o compilador: " + e.getMessage(), null, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Ponte.Resposta.erro(500, "falha_execucao", "A compilação foi interrompida.", null, null);
        } finally {
            fim.run();
        }
        j.ultimaCompilacao = new Janela.Compilacao(rc == 0, v.nome, jrxml, List.copyOf(saida));
        if (rc == 0) {
            SwingUtilities.invokeLater(() -> { j.log("✔ Concluído: " + jasper); j.status("Compilado: " + jasper.getFileName()); });
            return Ponte.Resposta.ok("Compilado com JasperReports " + v.nome + ":\n- relatório: " + jrxml + "\n- compilado: " + jasper,
                Map.of("jrxml", jrxml.toString(), "jasper", jasper.toString(), "versao", v.nome));
        }
        SwingUtilities.invokeLater(() -> { j.log("✘ A compilação falhou. Veja as mensagens acima."); j.status("A compilação falhou."); j.mostrarMensagens(); });
        // só o que o compilador disse (sem avisos da própria JVM, como "Picked up JAVA_TOOL_OPTIONS")
        List<String> uteis = saida.stream().filter(l -> !l.isBlank() && !l.startsWith("Picked up ")).toList();
        List<String> ultimas = uteis.subList(Math.max(0, uteis.size() - 4), uteis.size());
        return Ponte.Resposta.erro(500, "falha_execucao", "A compilação falhou (o relatório foi salvo em " + jrxml + "). Últimas mensagens:\n"
            + String.join("\n", ultimas), null, null);
    }

    // ------------------------------------------------------------------ ações da 0.19

    /** Roda a alteração como um passo só de desfazer; sem relatório aberto, ou só na aba XML, responde o erro. */
    Ponte.Resposta emUmPasso(java.util.function.Supplier<Ponte.Resposta> s) {
        if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto. Peça antes: cria um relatório novo.", null, null);
        if (j.rel.soXml() != null) return Ponte.Resposta.erro(400, "falha_execucao", "Relatório no formato do JasperReports 7 que só a aba XML edita: faça a mudança por lá.", null, null);
        Ponte.Resposta r = j.rel.emUmPasso(s);
        if (r.status() == 200) { j.rel.alterado(); j.designer.repaint(); }
        return r;
    }

    int larguraUtil() { return j.rel.larguraPagina() - j.rel.margem("left") - j.rel.margem("right"); }

    static boolean numerico(String classe) {
        return classe.endsWith("BigDecimal") || classe.endsWith("Integer") || classe.endsWith("Long")
            || classe.endsWith("Double") || classe.endsWith("Float") || classe.endsWith("Short");
    }

    /** Aumenta a faixa, se preciso, para caber um elemento que termina em "fim". */
    void caber(Element banda, int fim) {
        if (Relatorio.altura(banda) < fim) { j.rel.antesDeAlterar(null); banda.setAttribute("height", String.valueOf(fim)); }
    }

    /** O primeiro y livre na faixa entre x e x + largura (abaixo do que já está ali). */
    static int yLivre(Element banda, int x, int largura) {
        int y = 0;
        for (Element e : Relatorio.elementos(banda)) {
            Element re = Relatorio.reportElement(e);
            int ex = Relatorio.num(re, "x", 0), ew = Relatorio.num(re, "width", 0);
            if (ex < x + largura && x < ex + ew) y = Math.max(y, Relatorio.num(re, "y", 0) + Relatorio.num(re, "height", 0));
        }
        return y;
    }

    /** A coluna do campo no Detalhe ({x, largura}), ou null. */
    int[] colunaDoCampo(String nome) {
        Element detalhe = j.rel.bandaDaSecao("detail");
        if (detalhe == null) return null;
        for (Element e : Relatorio.elementos(detalhe)) {
            if ("textField".equals(e.getTagName()) && ("$F{" + nome + "}").equals(Relatorio.expressao(e, "textFieldExpression").strip())) {
                Element re = Relatorio.reportElement(e);
                return new int[]{Relatorio.num(re, "x", 0), Relatorio.num(re, "width", 100)};
            }
        }
        return null;
    }

    Ponte.Resposta campoFaltando(String dito) {
        return Ponte.Resposta.erro(409, "ambiguo", (dito.isEmpty() ? "Qual campo?" : "Não achei o campo \"" + dito + "\" no relatório. Qual deles?"),
            "campo", nomesDosCampos());
    }

    /** Separa o relatório em grupos pelo valor de um campo, com o valor no cabeçalho do grupo. */
    Ponte.Resposta ponteAgrupar(Map<String, Object> p) {
        String dito = textoDe(p, "campo");
        Element campo = campoCitado(dito);
        if (campo == null) return campoFaltando(dito);
        String nome = campo.getAttribute("name"), expr = "$F{" + nome + "}";
        for (Element g : j.rel.grupos())
            if (expr.equals(Relatorio.expressao(g, "groupExpression").strip()))
                return Ponte.Resposta.ok("O relatório já está agrupado por **" + nome + "** (grupo " + g.getAttribute("name") + ").", Map.of("grupo", g.getAttribute("name")));
        String nomeGrupo = "Grupo_" + nome;
        for (int n = 2; j.rel.grupo(nomeGrupo) != null; n++) nomeGrupo = "Grupo_" + nome + "_" + n;
        Element g = j.rel.novoGrupo(nomeGrupo, expr, 22, 6);
        Element cab = Relatorio.filho(Relatorio.filho(g, "groupHeader"), "band");
        String classe = campo.getAttribute("class");
        String valor = classe.endsWith("Date") || classe.endsWith("Timestamp")
            ? "(" + expr + " == null ? \"\" : new java.text.SimpleDateFormat(\"dd/MM/yyyy\").format(" + expr + "))"
            : "String.valueOf(" + expr + ")";
        Element t = j.rel.novoElemento(cab, "textField", 0, 2, larguraUtil(), 18, "\"" + Modelos.rotulo(nome) + ": \" + " + valor);
        j.rel.definirFonte(t, "isBold", "true");
        String sql = Objects.requireNonNullElse(j.rel.consulta(), "");
        boolean ordenado = sql.toLowerCase(Locale.ROOT).matches("(?s).*order\\s+by\\s+[^;]*\\b" + nome.toLowerCase(Locale.ROOT) + "\\b.*");
        j.status("Relatório agrupado por " + nome + " (Aprendiz).");
        return Ponte.Resposta.ok("Agrupei o relatório por **" + nome + "**: cada valor abre um grupo, com o valor no cabeçalho (grupo "
            + nomeGrupo + ")." + (sql.isBlank() || ordenado ? "" : "\n**Atenção:** a consulta precisa vir ordenada por esse campo (ORDER BY "
            + nome + "), senão o mesmo valor aparece em grupos separados.")
            + "\nPara somar por grupo, peça: adiciona o total de <campo> por grupo. Ctrl+Z desfaz.",
            Map.of("grupo", nomeGrupo, "ordenado", ordenado));
    }

    /** Soma um campo numérico no fim do relatório (Resumo) ou no rodapé do grupo mais interno. */
    Ponte.Resposta ponteTotal(Map<String, Object> p) {
        String dito = textoDe(p, "campo");
        Element campo = campoCitado(dito);
        if (campo == null) return campoFaltando(dito);
        String nome = campo.getAttribute("name"), classe = campo.getAttribute("class");
        if (!numerico(classe)) return Ponte.Resposta.erro(400, "parametro_invalido", "O campo " + nome + " é do tipo " + tipoCurto(classe)
            + ": só dá para somar campo numérico (decimal ou inteiro). Mude o tipo no painel Dados, se for o caso.", "campo", null);
        boolean porGrupo = textoDe(p, "onde").startsWith("grupo");
        List<Element> grupos = j.rel.grupos();
        if (porGrupo && grupos.isEmpty()) return Ponte.Resposta.erro(400, "falha_execucao",
            "O relatório não tem grupos. Peça antes: agrupa o relatório por <campo>.", null, null);
        Element g = porGrupo ? grupos.get(grupos.size() - 1) : null;
        String var = porGrupo ? "SUBTOTAL_" + nome + "_" + g.getAttribute("name") : "TOTAL_" + nome;
        if (j.rel.existe("variable", var)) return Ponte.Resposta.ok("O relatório já tem esse total ($V{" + var + "}).", Map.of("variavel", var));
        j.rel.salvarVariavel(null, var, classe, "Sum", porGrupo ? "Group" : "Report", porGrupo ? g.getAttribute("name") : null, "$F{" + nome + "}", null);
        Element banda;
        if (porGrupo) {
            j.rel.definirSecaoGrupo(g, "groupFooter", true);
            banda = Relatorio.filho(Relatorio.filho(g, "groupFooter"), "band");
        } else {
            j.rel.criarSecao("summary", 24);
            banda = j.rel.bandaDaSecao("summary");
        }
        int[] col = colunaDoCampo(nome);
        int largura = col == null ? 100 : col[1], x = col == null ? Math.max(0, larguraUtil() - largura) : col[0];
        int y = yLivre(banda, x, largura) + 2;
        caber(banda, y + 18);
        Element t = j.rel.novoElemento(banda, "textField", x, y, largura, 18, "$V{" + var + "}");
        if (classe.endsWith("BigDecimal") || classe.endsWith("Double")) t.setAttribute("pattern", "#,##0.00");
        j.rel.textElement(t, true).setAttribute("textAlignment", "Right");
        j.rel.definirFonte(t, "isBold", "true");
        if (x >= 80 && yLivre(banda, 0, 80) <= y) {
            Element r = j.rel.novoElemento(banda, "staticText", 0, y, Math.min(x, 120), 18, porGrupo ? "Subtotal" : "Total");
            j.rel.definirFonte(r, "isBold", "true");
        }
        j.status("Total de " + nome + " adicionado (Aprendiz).");
        return Ponte.Resposta.ok("Adicionei o " + (porGrupo ? "subtotal de **" + nome + "** no rodapé do grupo " + g.getAttribute("name")
            : "total de **" + nome + "** no fim do relatório (Resumo)") + ", com a variável $V{" + var + "} (soma). Ctrl+Z desfaz.",
            Map.of("variavel", var));
    }

    /** "Página X de Y" no rodapé da página: o Y é calculado no fim do relatório (evaluationTime Report). */
    Ponte.Resposta ponteNumerarPaginas() {
        j.rel.criarSecao("pageFooter", 20);
        Element banda = j.rel.bandaDaSecao("pageFooter");
        for (Element e : Relatorio.elementos(banda))
            if ("textField".equals(e.getTagName()) && Relatorio.expressao(e, "textFieldExpression").contains("PAGE_NUMBER"))
                return Ponte.Resposta.ok("O rodapé da página já mostra o número da página.", Map.of());
        int util = larguraUtil(), y = yLivre(banda, util - 200, 200) + 2;
        caber(banda, y + 16);
        Element a = j.rel.novoElemento(banda, "textField", util - 200, y, 150, 16, "\"Página \" + $V{PAGE_NUMBER} + \" de\"");
        j.rel.textElement(a, true).setAttribute("textAlignment", "Right");
        Element b = j.rel.novoElemento(banda, "textField", util - 50, y, 50, 16, "\" \" + $V{PAGE_NUMBER}");
        b.setAttribute("evaluationTime", "Report");
        j.status("Numeração de páginas adicionada (Aprendiz).");
        return Ponte.Resposta.ok("Pus **Página X de Y** no rodapé da página. O total de páginas é calculado no fim do relatório"
            + " (o segundo campo avalia em \"Report\"). Ctrl+Z desfaz.", Map.of());
    }

    /** Troca o texto do título (o maior texto fixo da faixa Título), criando o título se faltar. */
    Ponte.Resposta ponteTitulo(Map<String, Object> p) {
        String titulo = textoDe(p, "titulo");
        if (titulo.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o título.", "titulo", null);
        j.rel.criarSecao("title", 40);
        Element banda = j.rel.bandaDaSecao("title"), alvo = null;
        int maior = -1;
        for (Element e : Relatorio.elementos(banda)) {
            if (!"staticText".equals(e.getTagName())) continue;
            Element f = Relatorio.fonte(e);
            int tam = f == null ? 10 : Relatorio.num(f, "size", 10);
            if (tam > maior) { maior = tam; alvo = e; }
        }
        if (alvo == null) {
            caber(banda, 34);
            alvo = j.rel.novoElemento(banda, "staticText", 0, 4, larguraUtil(), 26, titulo);
            j.rel.definirFonte(alvo, "size", "16");
            j.rel.definirFonte(alvo, "isBold", "true");
            j.rel.textElement(alvo, true).setAttribute("textAlignment", "Center");
        } else j.rel.definirConteudo(alvo, titulo);
        j.status("Título trocado (Aprendiz).");
        return Ponte.Resposta.ok("O título agora é **" + titulo + "**. Ctrl+Z desfaz.", Map.of("titulo", titulo));
    }

    /** Cria um parâmetro (o filtro que o sistema passa ao relatório), para usar na consulta como $P{nome}. */
    Ponte.Resposta ponteParametro(Map<String, Object> p) {
        List<String> nomes = Ponte.camposDaFrase(textoDe(p, "nome"));
        if (nomes.isEmpty()) return Ponte.Resposta.erro(400, "parametro_ausente", "Falta o nome do parâmetro.", "nome", null);
        String nome = nomes.get(0);
        for (Element pa : j.rel.parametros())
            if (pa.getAttribute("name").equalsIgnoreCase(nome)) return Ponte.Resposta.erro(400, "parametro_invalido", "O relatório já tem o parâmetro " + nome + ".", "nome", null);
        String tipo = textoDe(p, "tipo"), classe = Modelos.tipoProvavel(nome);
        for (String[] t : Modelos.TIPOS_CAMPO) if (t[0].equalsIgnoreCase(tipo)) classe = t[1];
        j.rel.novoDado("parameter", nome, classe, null);
        j.status("Parâmetro " + nome + " criado (Aprendiz).");
        return Ponte.Resposta.ok("Criei o parâmetro **" + nome + "** (" + tipoCurto(classe) + "). Na consulta, use $P{" + nome
            + "}, por exemplo: WHERE coluna = $P{" + nome + "}. Quem chama o relatório (o sistema ou a prévia) passa o valor. Ctrl+Z desfaz.",
            Map.of("nome", nome, "classe", classe));
    }

    /** Ação de consulta: confere as fórmulas do relatório aberto sem compilar (erros de tipo, campos que não existem…). */
    Ponte.Resposta ponteConferir() {
        Object[] alvo = new Object[2];
        Ponte.Resposta preparo = naTela(() -> {
            if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
            try { alvo[0] = new Relatorio(j.rel.texto()); } catch (Exception e) {
                return Ponte.Resposta.erro(500, "falha_execucao", "Não consegui ler o relatório: " + e.getMessage(), null, null);
            }
            if (j.arquivo != null) ((Relatorio) alvo[0]).definirPasta(j.arquivo.getParent());
            alvo[1] = j.versao.getSelectedItem();
            return null;
        });
        if (preparo != null) return preparo;
        Conferencia.Resultado r = Conferencia.conferir((Relatorio) alvo[0], Conferencia.classpath((Compilador.Versao) alvo[1]));
        StringBuilder t = new StringBuilder("Conferi " + r.tipos.size() + " fórmula(s) de **" + ((Relatorio) alvo[0]).nome() + "**: ");
        t.append(r.erros()).append(" erro(s) e ").append(r.avisos()).append(" aviso(s).");
        List<String> itens = new ArrayList<>();
        for (Conferencia.Problema pr : r.problemas) {
            if (pr.nivel == Conferencia.Nivel.DICA) continue;
            if (itens.size() == 8) { itens.add("… e mais " + (r.erros() + r.avisos() - 8) + " (veja na Conferência, menu Compilar)"); break; }
            itens.add((pr.nivel == Conferencia.Nivel.ERRO ? "**Erro**" : "Atenção") + " · " + pr.onde + ": " + pr.mensagem.split("\n")[0]);
        }
        for (String i : itens) t.append("\n- ").append(i);
        if (r.erros() == 0) t.append(r.avisos() == 0 ? "\nPode compilar." : "\nCompila, mas confira os avisos.");
        if (!r.tiposConferidos) t.append("\n(Conferência simples: sem o compilador Java do JDK, os tipos não foram conferidos.)");
        return Ponte.Resposta.ok(t.toString(), Map.of("erros", r.erros(), "avisos", r.avisos()));
    }
}
