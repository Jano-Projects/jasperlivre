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
            case "explicar_condicoes" -> consultar(this::ponteExplicarCondicoes);
            case "explicar_formulas" -> consultar(() -> ponteExplicarFormulas(p));
            case "mostrar_dependencias" -> consultar(() -> ponteDependencias(p));
            case "listar_sem_uso" -> consultar(this::ponteSemUso);
            case "adicionar_condicao" -> naTela(() -> emUmPasso(() -> ponteCondicao(p)));
            case "remover_condicao" -> naTela(() -> emUmPasso(() -> ponteTirarCondicao(p)));
            case "criar_formula" -> naTela(() -> emUmPasso(() -> ponteCriarFormula(p)));
            case "mudar_formula" -> naTela(() -> emUmPasso(() -> ponteMudarFormula(p)));
            case "abrir_tela" -> ponteAbrirTela(p);
            case "mostrar_novidades" -> Ponte.Resposta.ok(novidades(), Map.of("versao", App.VERSAO));
            default -> Ponte.Resposta.erro(400, "acao_desconhecida", "Ação não declarada.", null, null);
        };
    }

    /** Roda na thread da interface, com a janela na frente, e devolve o resultado para a ponte. */
    Ponte.Resposta naTela(java.util.function.Supplier<Ponte.Resposta> s) {
        return naInterface(() -> {
            Dialog d = dialogoAberto();
            // a janela da consulta se atualiza; as outras guardam o que a pessoa está escrevendo
            if (d != null && !(d instanceof DialogoTabelas)) return Ponte.Resposta.erro(400, "falha_execucao",
                "A janela **" + d.getTitle() + "** está aberta no JasperLivre. Feche-a e peça de novo.", null, null);
            String antes = d == null || j.rel == null ? null : j.rel.texto();
            if (d == null) j.toFront(); else d.toFront();
            Ponte.Resposta r = s.get();
            if (antes != null && !antes.equals(j.rel.texto())) ((DialogoTabelas) d).mudouPorFora();
            return r;
        });
    }

    /** Ação que só lê: não traz a janela para a frente, para não cobrir a resposta no Aprendiz. */
    Ponte.Resposta consultar(java.util.function.Supplier<Ponte.Resposta> s) {
        return naInterface(() -> j.rel == null
            ? Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null) : s.get());
    }

    /** O diálogo que está segurando a janela do editor, ou null. */
    private Dialog dialogoAberto() {
        for (Window w : Window.getWindows()) if (w instanceof Dialog d && d.isShowing() && d.isModal() && Janela.de(d) == j) return d;
        return null;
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
        CondicoesSql cond = new CondicoesSql(new ConsultaSql(j.rel.consulta()));
        if (cond.raiz != null) t.append("- Condições da consulta: ").append(cond.folhas().size()).append(" (*quais condições tem a consulta?*)\n");
        String filtro = Relatorio.expressao(j.rel.raiz(), "filterExpression");
        if (!filtro.isBlank()) t.append("- Filtro do relatório: ").append(emPortugues(filtro, j.rel.raiz(), true)).append("\n");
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
        Ponte.Resposta preparo = naInterface(() -> {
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

    // ------------------------------------------------------------------ ações da 0.23: condições, fórmulas e dependências

    /** Como a fórmula aparece para quem lê: o português em que foi escrita, a leitura do Java, ou o próprio código. */
    static String emPortugues(String expressao, Element conjunto, boolean filtro) {
        String s = FormulaSimples.emPortugues(expressao, conjunto, filtro);
        if (s == null) s = LeituraJava.ler(expressao, conjunto);
        return s != null && !s.contains("\n") ? emCodigo(s) : s != null ? "\n```\n" + s.replace("```", "` ` `") + "\n```" : emCodigo(FormulaSimples.soJava(expressao)) + " (em Java)";
    }

    /** Os parâmetros que têm valor padrão: valem mesmo que o usuário não preencha. */
    private Set<String> comPadrao() {
        Set<String> s = new HashSet<>();
        for (Element e : j.rel.parametros()) {
            String v = Relatorio.expressao(e, "defaultValueExpression").trim();
            if (!v.isEmpty() && !v.equals("null")) s.add(e.getAttribute("name"));
        }
        return s;
    }

    /** Ação de consulta: quais linhas o banco envia, e o que o filtro do relatório tira depois. */
    Ponte.Resposta ponteExplicarCondicoes() {
        ConsultaSql q = new ConsultaSql(j.rel.consulta());
        StringBuilder t = new StringBuilder();
        Map<String, Object> dados = new LinkedHashMap<>();
        if (j.rel.consulta().isBlank()) t.append("O relatório **").append(j.rel.nome()).append("** não tem consulta SQL.\n");
        else if (!q.editavel()) t.append("Não consigo separar as condições desta consulta: ").append(q.motivo).append(" Peça: *mostra o sql do relatório*.\n");
        else {
            CondicoesSql c = new CondicoesSql(q);
            dados.put("condicoes", c.folhas().size());
            if (c.raiz == null) t.append("A consulta de **").append(j.rel.nome()).append("** não tem condições: o banco envia **todas** as linhas.\n");
            else {
                t.append("**Na consulta** de ").append(j.rel.nome()).append(", o banco só envia as linhas que passam por aqui:\n");
                // o recuo mostra quem está dentro de quem
                t.append("```\n").append(c.emPortugues().replace("```", "` ` `")).append("\n```\n");
                String falta = CondicoesSql.falta(c.raiz, comPadrao());
                if (!falta.isEmpty()) t.append("\nSe os parâmetros vierem vazios, **nenhuma linha vem**. O usuário precisa preencher ").append(falta).append(".\n");
            }
        }
        String filtro = Relatorio.expressao(j.rel.raiz(), "filterExpression");
        t.append(filtro.isBlank() ? "\nO relatório não tem filtro próprio: imprime tudo o que o banco envia."
            : "\n**No relatório**, depois que as linhas chegam, o filtro só deixa passar: " + emPortugues(filtro, j.rel.raiz(), true));
        t.append("\n\nPara ver e mudar pela tela: *abre as condições* (Shift+F7).");
        return Ponte.Resposta.ok(t.toString(), dados);
    }

    private static final int MAX_FORMULAS_NO_CHAT = 20;

    /** Ação de consulta: o que cada fórmula faz, em português, ou só a que foi pedida pelo nome. */
    Ponte.Resposta ponteExplicarFormulas(Map<String, Object> p) {
        List<Formulas.Formula> todas = Formulas.todas(j.rel);
        if (todas.isEmpty()) return Ponte.Resposta.ok("O relatório **" + j.rel.nome() + "** não tem fórmulas: só mostra o que veio do banco. Para criar uma, peça: `cria a fórmula: DOBRO = {VALOR} * 2`.", Map.of("total", 0));
        String nome = semMarcas(textoDe(p, "nome"));
        StringBuilder t = new StringBuilder();
        if (!nome.isEmpty()) {
            List<Formulas.Formula> l = todas.stream().filter(f -> mesmoNome(f.nome(), nome)).toList();
            if (!l.isEmpty()) {
                Dependencias mapa = new Dependencias(j.rel);
                for (Formulas.Formula f : l) {
                    t.append("**").append(f.nome()).append("** (").append(f.tipo().titulo.toLowerCase(Locale.ROOT)).append("): ").append(f.tipo() == Formulas.Tipo.TOTAL ? CALCULOS.getOrDefault(f.dono().getAttribute("calculation"), "total") + " de " : "")
                        .append(emPortugues(f.texto(), f.conjunto(), f.tipo() == Formulas.Tipo.FILTRO)).append("\n");
                    Dependencias.Item i = mapa.de(f.dono());
                    if (i != null) t.append("- Usa: ").append(nomes(i.usa)).append("\n- É usada por: ").append(nomes(i.usadoPor)).append("\n");
                }
                return Ponte.Resposta.ok(t.append("\nPara testar com dados: *abre as fórmulas* (F7).").toString(), Map.of("total", l.size()));
            }
            t.append("Não achei a fórmula **").append(nome).append("**. Estas são as do relatório:\n\n");
        }
        t.append("**").append(j.rel.nome()).append("** · fórmulas: ").append(todas.size()).append("\n");
        int n = 0;
        for (Formulas.Tipo tipo : Formulas.Tipo.values()) {
            List<Formulas.Formula> l = todas.stream().filter(f -> f.tipo() == tipo).toList();
            if (l.isEmpty()) continue;
            t.append("\n**").append(tipo.titulo).append("** (").append(l.size()).append(")\n");
            if (n >= MAX_FORMULAS_NO_CHAT) continue;
            for (Formulas.Formula f : l) {
                if (n++ >= MAX_FORMULAS_NO_CHAT) { t.append("- … (todas: *abre as fórmulas*)\n"); break; }
                String s = emPortugues(f.texto(), f.conjunto(), tipo == Formulas.Tipo.FILTRO);
                t.append("- ").append(f.nome()).append(": ").append(s.startsWith("\n") ? "uma decisão com vários casos (*explica a fórmula " + f.nome() + "*)" : s.length() > 160 ? s.substring(0, 158) + "…`" : s).append("\n");
            }
        }
        return Ponte.Resposta.ok(t.toString().strip(), Map.of("total", todas.size()));
    }

    private static String semMarcas(String s) { return s.replaceAll("^\\$[FPV]\\{|^\\{[@?]?|}$", "").trim(); }

    /** Sem acentos, maiúsculas nem pontuação: "cnpj emitente" acha "CNPJ_EMITENTE". */
    private static boolean mesmoNome(String a, String b) { return chave(a).equals(chave(b)); }
    private static String chave(String s) { return FormulaSimples.semAcento(s).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    private static String nomes(Collection<Dependencias.Item> l) {
        if (l.isEmpty()) return "nada";
        List<String> s = l.stream().map(i -> switch (i.tipo) {
            case CONDICAO -> "a condição \"" + CondicoesSql.de(i.nome).emPortugues().replaceAll("\\s+", " ") + "\"";
            case ELEMENTO, SECAO -> i.nome;
            default -> i.tipo.nome.toLowerCase(Locale.ROOT) + " **" + i.nome + "**";
        }).distinct().toList();
        StringBuilder t = new StringBuilder();
        String antes = "";
        for (String x : s.subList(0, Math.min(8, s.size()))) {
            // "campo **A**, **B**": o tipo só aparece quando muda
            String tipo = x.contains(" **") ? x.substring(0, x.indexOf(" **")) : "";
            t.append(t.isEmpty() ? "" : ", ").append(!tipo.isEmpty() && tipo.equals(antes) ? x.substring(tipo.length() + 1) : x);
            antes = tipo;
        }
        return t + (s.size() > 8 ? " e mais " + (s.size() - 8) : "");
    }

    /** Ação de consulta: de onde vem e quem usa um campo, parâmetro, fórmula ou tabela. */
    Ponte.Resposta ponteDependencias(Map<String, Object> p) {
        String nome = semMarcas(textoDe(p, "nome"));
        if (nome.isEmpty()) return Ponte.Resposta.ok("Diga o nome, por exemplo: *onde o campo " + (j.rel.campos().isEmpty() ? "VALOR" : j.rel.campos().get(0).getAttribute("name")) + " é usado?* Para ver tudo: *abre o mapa de dependências*.", Map.of());
        Dependencias mapa = new Dependencias(j.rel);
        List<Dependencias.Item> l = mapa.itens.stream().filter(i -> i.tipo != Dependencias.Tipo.CONDICAO && i.tipo != Dependencias.Tipo.ELEMENTO && i.tipo != Dependencias.Tipo.SECAO)
            .filter(i -> mesmoNome(i.nome, nome) || i.tipo == Dependencias.Tipo.TABELA && mesmoNome(i.nome.split("\\s")[0], nome)).toList();
        // a coluna do SELECT e o campo têm o mesmo nome: quem interessa é o campo
        if (l.stream().anyMatch(i -> i.tipo == Dependencias.Tipo.CAMPO)) l = l.stream().filter(i -> i.tipo != Dependencias.Tipo.COLUNA).toList();
        if (l.isEmpty()) return Ponte.Resposta.ok("Não achei **" + nome + "** entre as tabelas, os campos, os parâmetros e as fórmulas de **" + j.rel.nome() + "**.", Map.of("achados", 0));
        StringBuilder t = new StringBuilder();
        for (Dependencias.Item i : l) {
            int n = Dependencias.alcance(i).size();
            t.append(i.tipo.nome).append(" **").append(i.nome).append("**\n- Depende de: ").append(nomes(i.usa)).append("\n- É usado por: ").append(nomes(i.usadoPor))
                .append("\n- ").append(n == 0 ? "Pode sair sem afetar nada." : "Mudar ou tirar afeta " + n + (n == 1 ? " item." : " itens, direta ou indiretamente.")).append("\n");
        }
        return Ponte.Resposta.ok(t.append("\nO mapa completo: *abre as dependências*.").toString(), Map.of("achados", l.size()));
    }

    /** Ação de consulta: o que existe e ninguém usa. */
    Ponte.Resposta ponteSemUso() {
        List<Dependencias.Item> l = new Dependencias(j.rel).semUso();
        if (l.isEmpty()) return Ponte.Resposta.ok("Tudo o que existe em **" + j.rel.nome() + "** é usado em algum lugar.", Map.of("total", 0));
        StringBuilder t = new StringBuilder("Nada em **" + j.rel.nome() + "** usa estes itens:\n");
        for (Dependencias.Tipo tipo : Dependencias.Tipo.values()) {
            List<String> s = l.stream().filter(i -> i.tipo == tipo).map(i -> i.nome).toList();
            if (!s.isEmpty()) t.append("- ").append(tipo.nome).append(" (").append(s.size()).append("): ").append(String.join(", ", s.subList(0, Math.min(25, s.size())))).append(s.size() > 25 ? " e mais " + (s.size() - 25) : "").append("\n");
        }
        return Ponte.Resposta.ok(t.append("\nCuidado: um parâmetro pode ser usado só pelo sistema que chama o relatório.").toString(), Map.of("total", l.size()));
    }

    /** Uma condição nova na consulta, com os parâmetros que o usuário vai preencher. */
    Ponte.Resposta ponteCondicao(Map<String, Object> p) {
        ConsultaSql q = new ConsultaSql(j.rel.consulta());
        if (j.rel.consulta().isBlank()) return Ponte.Resposta.erro(400, "falha_execucao", "O relatório não tem consulta SQL. Para pôr uma, peça: *usa esta consulta: select ...*", null, null);
        if (!q.editavel()) return Ponte.Resposta.erro(400, "falha_execucao", "Não consigo mudar esta consulta por partes: " + q.motivo + " Edite o SQL em Dados → Consulta SQL.", null, null);
        String dito = semMarcas(textoDe(p, "campo"));
        Element campo = campoCitado(dito);
        if (campo == null && !chave(dito).isEmpty()) {
            List<Element> l = j.rel.campos().stream().filter(e -> chave(e.getAttribute("name")).contains(chave(dito))).toList();
            if (l.size() == 1) campo = l.get(0);
            else if (l.size() > 1) return Ponte.Resposta.erro(409, "ambiguo", "Mais de um campo tem \"" + dito + "\" no nome. Qual deles?", "campo", l.stream().map(e -> e.getAttribute("name")).toList());
        }
        // "filtra as notas por data": nenhum campo se chama assim, mas há os que guardam data
        if (campo == null && chave(dito).equals("data")) {
            List<Element> l = j.rel.campos().stream().filter(e -> e.getAttribute("class").matches("java\\.(util\\.Date|sql\\.(Date|Timestamp))")).toList();
            if (l.size() == 1) campo = l.get(0);
            else if (l.size() > 1) return Ponte.Resposta.erro(409, "ambiguo", "O relatório tem mais de um campo de data. Qual deles?", "campo", l.stream().map(e -> e.getAttribute("name")).toList());
        }
        if (campo == null) return campoFaltando(dito);
        String nome = campo.getAttribute("name"), classe = campo.getAttribute("class");
        ConsultaSql.Coluna col = q.coluna(nome);
        if (col == null || col.expressao().matches("(?is).*\\b(sum|count|avg|min|max)\\s*\\(.*") || ConsultaSql.parametros(col.expressao()).size() > 0)
            return Ponte.Resposta.erro(400, "falha_execucao", "O campo **" + nome + "** " + (col == null ? "não vem direto de uma coluna da consulta" : "é calculado pela consulta") + ", então ela não pode filtrar por ele. Use o filtro do relatório: *abre o filtro*.", null, null);
        boolean data = classe.matches("java\\.(util\\.Date|sql\\..*)"), numero = numerico(classe);
        String como = textoDe(p, "tipo");
        if (como.isEmpty()) como = data ? "período" : "igual";
        if (como.equals("contém") && (data || numero)) return Ponte.Resposta.erro(400, "parametro_invalido", "O campo " + nome + " é do tipo " + tipoCurto(classe) + ": \"contém\" só serve para texto.", "tipo", null);
        boolean duas = como.equals("período");
        CondicoesSql.Op op = switch (como) {
            case "período" -> data ? CondicoesSql.Op.PERIODO : CondicoesSql.Op.ENTRE;
            case "contém" -> CondicoesSql.Op.PARECE;
            case "a partir de" -> data ? CondicoesSql.Op.INICIO_DO_DIA : CondicoesSql.Op.MAIOR_IGUAL;
            case "até" -> data ? CondicoesSql.Op.FIM_DO_DIA : CondicoesSql.Op.MENOR_IGUAL;
            default -> data ? CondicoesSql.Op.PERIODO : CondicoesSql.Op.IGUAL;     // uma coluna de data guarda também a hora: "é igual" só acharia a meia-noite
        };
        // há sistemas que só sabem enviar o texto da data: quem já tem uma condição assim quer a próxima igual
        String datas = textoDe(p, "datas");
        boolean emTexto = data && (datas.isEmpty() ? CondicoesSql.dataComoTexto(j.rel.consulta()) : datas.endsWith("texto"));
        Set<String> usados = ConsultaSql.parametros(j.rel.consulta());
        // sem a tabela na frente: SERIE, e não PEDIDOS_SERIE; mas CLIENTE continua CLIENTE, mesmo vindo de c.nome
        String coluna = CondicoesSql.nomeDaColuna(col.expressao()), base = (coluna.matches("[A-Za-z_]\\w*") && coluna.length() < nome.length() && nome.toLowerCase(Locale.ROOT).endsWith("_" + coluna.toLowerCase(Locale.ROOT)) ? coluna : nome).replaceAll("\\W", "_"), tipoParam = emTexto ? "java.lang.String" : data ? "java.util.Date" : classe.isEmpty() ? "java.lang.String" : classe;
        List<String> nomes = new ArrayList<>(), novos = new ArrayList<>();
        for (String sufixo : duas ? new String[]{"_INI", "_FIM"} : new String[]{""}) {
            String n = base + sufixo;
            for (int k = 2; ; k++) {
                String este = n;
                Element ja = j.rel.parametros().stream().filter(e -> e.getAttribute("name").equals(este)).findFirst().orElse(null);
                if (ja == null) { novos.add(n); break; }
                // um parâmetro do mesmo tipo que ninguém usa na consulta foi criado para isto
                if (!usados.contains(n) && ja.getAttribute("class").equals(tipoParam)) break;
                n = base + sufixo + "_" + k;
            }
            nomes.add(n);
        }
        List<String> v = new ArrayList<>(nomes.stream().map(n -> "$P{" + n + "}").toList());
        CondicoesSql.Banco pedido = CondicoesSql.Banco.chamado(textoDe(p, "banco")), banco = pedido != null ? pedido : PainelCondicoes.bancoPadrao(j.rel.consulta());
        if (emTexto) v.replaceAll(x -> CondicoesSql.textoEmData(x, banco));
        if (op == CondicoesSql.Op.PERIODO && v.size() == 1) v.add(v.get(0));
        String sql;
        try { sql = new CondicoesSql(q).acrescentar(null, true, CondicoesSql.escrever(col.expressao(), op, v, banco)); }
        catch (ConsultaSql.NaoDa e) { return Ponte.Resposta.erro(400, "falha_execucao", "Não consegui acrescentar a condição: " + e.getMessage(), null, null); }
        for (String n : novos) {
            Element e = j.rel.novoDadoEm(j.rel.raiz(), "parameter", n, tipoParam);
            j.rel.editarParametro(e, tipoParam, Modelos.rotulo(nome) + (n.contains("_INI") && duas ? ": inicial" : n.contains("_FIM") && duas ? ": final" : ""), "", true);
        }
        if (pedido != null) PainelCondicoes.lembrarBanco(pedido);
        j.rel.definirConsulta(sql);
        j.status("Condição sobre " + nome + " acrescentada (Aprendiz).");
        String lista = String.join("** e **", nomes);
        return Ponte.Resposta.ok("Acrescentei uma condição à **consulta**: " + (duas ? "**" + nome + "** entre **" + lista + "**" : "**" + nome + "** " + (data && op == CondicoesSql.Op.PERIODO ? "no dia" : como.equals("igual") ? "igual a" : como) + " **" + lista + "**")
            + (data && op != CondicoesSql.Op.INICIO_DO_DIA ? (v.get(0).equals(v.get(v.size() - 1)) && !como.equals("até") ? " (o dia inteiro)" : " (o último dia entra inteiro)") : "") + ". Ela vale junto com as que já existiam.\n"
            + (novos.isEmpty() ? "- Usei " + (nomes.size() == 1 ? "o parâmetro que já existia" : "os parâmetros que já existiam") : "- Criei " + (novos.size() == 1 ? "o parâmetro **" : "os parâmetros **") + String.join("** e **", novos) + "**, que o sistema pede ao usuário")
            + ".\n- Se vier vazio, a condição não traz nenhuma linha." + (emTexto ? "\n- A data chega como **texto** (31/12/2026) e a própria consulta a converte." : "") + (como.equals("contém") ? "\n- Use % no lugar de qualquer texto: Maria%." : "")
            + (data ? "\n- Escrita para **" + banco.nome + "**." + (pedido != null ? " Vou lembrar disso." : " Se o seu banco é outro, desfaça e peça com o nome dele: *filtra pelo campo " + nome + (banco == CondicoesSql.Banco.ORACLE ? " no PostgreSQL*." : " no Oracle*.")) : "")
            + "\n\nCtrl+Z desfaz. Para ver: *quais condições tem a consulta?*", Map.of("parametros", nomes));
    }

    /** Tira da consulta as condições sobre um campo, uma coluna ou um parâmetro. */
    Ponte.Resposta ponteTirarCondicao(Map<String, Object> p) {
        String dito = semMarcas(textoDe(p, "campo")), sql = j.rel.consulta();
        ConsultaSql q = new ConsultaSql(sql);
        if (sql.isBlank() || !q.editavel()) return Ponte.Resposta.erro(400, "falha_execucao", sql.isBlank() ? "O relatório não tem consulta SQL." : "Não consigo mudar esta consulta por partes: " + q.motivo + " Edite o SQL em Dados → Consulta SQL.", null, null);
        CondicoesSql c = new CondicoesSql(q);
        if (c.raiz == null) return Ponte.Resposta.erro(400, "falha_execucao", "A consulta não tem condições: o banco envia todas as linhas.", null, null);
        Element campo = campoCitado(dito);
        ConsultaSql.Coluna col = campo == null ? null : q.coluna(campo.getAttribute("name"));
        String expressao = col == null ? "" : chave(col.expressao());
        java.util.function.Predicate<CondicoesSql.No> alvo = n -> !expressao.isEmpty() && chave(n.coluna).equals(expressao)
            || expressao.isEmpty() && !n.coluna.isEmpty() && mesmoNome(CondicoesSql.nomeDaColuna(n.coluna), dito)
            || ConsultaSql.parametros(n.texto).stream().anyMatch(x -> mesmoNome(x, dito));
        List<String> tiradas = new ArrayList<>();
        Set<String> antes = ConsultaSql.parametros(sql);
        boolean opcao = false;
        try {
            for (int k = 0; k < 50; k++) {
                CondicoesSql.No n = c.folhas().stream().filter(alvo).findFirst().orElse(null);
                if (n == null) break;
                for (CondicoesSql.No x = n.pai; x != null; x = x.pai) opcao |= x.tipo == CondicoesSql.Tipo.QUALQUER;
                tiradas.add(CondicoesSql.frase(n));
                sql = c.remover(n);
                c = new CondicoesSql(new ConsultaSql(sql));
                if (c.raiz == null) break;
            }
        } catch (ConsultaSql.NaoDa e) { return Ponte.Resposta.erro(400, "falha_execucao", "Não consegui tirar a condição: " + e.getMessage(), null, null); }
        if (tiradas.isEmpty()) {
            List<String> l = c.folhas().stream().map(n -> CondicoesSql.nomeDaColuna(n.coluna)).filter(x -> x.matches("[\\w.]+")).distinct().toList();
            String m = "Nenhuma condição da consulta usa \"" + dito + "\".";
            return l.isEmpty() ? Ponte.Resposta.erro(400, "falha_execucao", m + " Veja: *quais condições tem a consulta?*", null, null) : Ponte.Resposta.erro(409, "ambiguo", m + " Qual destas?", "campo", l);
        }
        j.rel.definirConsulta(sql);
        j.status("Condição sobre " + dito + " tirada (Aprendiz).");
        antes.removeAll(ConsultaSql.parametros(sql));
        Set<String> soltos = new Dependencias(j.rel).semUso().stream().filter(i -> i.tipo == Dependencias.Tipo.PARAMETRO).map(i -> i.nome).collect(java.util.stream.Collectors.toSet());
        antes.retainAll(soltos);
        return Ponte.Resposta.ok("Tirei da **consulta**:\n" + tiradas.stream().map(x -> "- " + x + "\n").collect(java.util.stream.Collectors.joining())
            + (c.raiz == null ? "\nA consulta ficou **sem condições**: o banco envia todas as linhas." : opcao ? "\nEra uma das opções de *QUALQUER UMA destas basta*: confira o que ficou." : "\nAgora mais linhas podem vir do banco.")
            + (antes.isEmpty() ? "" : "\nNada mais usa " + (antes.size() == 1 ? "o parâmetro **" : "os parâmetros **") + String.join("** e **", antes) + "**. Deixei no relatório, porque o sistema pode enviá-" + (antes.size() == 1 ? "lo" : "los") + ".")
            + "\n\nCtrl+Z desfaz. Para ver: *quais condições tem a consulta?*", Map.of("tiradas", tiradas.size()));
    }

    /** "NOME = fórmula": cria a fórmula em português, já conferida. */
    Ponte.Resposta ponteCriarFormula(Map<String, Object> p) {
        String dito = textoDe(p, "formula");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?s)\\s*([\\p{L}_][\\p{L}\\p{N}_ ]*?)\\s*=\\s*(.+)").matcher(dito);
        String exemplo = "Escreva o nome, um igual e a conta, assim: `cria a fórmula: SITUACAO = se {VALOR} > 1000 então \"Alto\" senão \"Normal\"`";
        if (!m.matches()) return Ponte.Resposta.erro(400, "parametro_invalido", exemplo, null, null);
        List<String> l = Ponte.camposDaFrase(m.group(1));
        if (l.size() != 1) return Ponte.Resposta.erro(400, "parametro_invalido", exemplo, null, null);
        String nome = l.get(0), texto = m.group(2).trim();
        if (j.rel.variaveis().stream().anyMatch(v -> mesmoNome(v.getAttribute("name"), nome))) return Ponte.Resposta.erro(400, "parametro_invalido", "Já existe uma fórmula ou total com o nome **" + nome + "**. Para mudar a que existe: `muda a fórmula: " + nome + " = …`. Para criar outra, escolha outro nome.", null, null);
        FormulaSimples.Traducao t;
        try { t = FormulaSimples.traduzir(texto, j.rel.raiz(), false); }
        catch (FormulaSimples.Erro e) { return Ponte.Resposta.erro(400, "parametro_invalido", "Não criei a fórmula. " + e.getMessage() + "\nOs campos vão entre chaves, com o nome certo: *lista os campos*.", null, null); }
        Formulas.salvarValor(j.rel, j.rel.raiz(), null, nome, t.classe(), FormulaSimples.guardar(texto, t));
        j.status("Fórmula " + nome + " criada (Aprendiz).");
        return Ponte.Resposta.ok("Criei a fórmula **" + nome + "** (resultado: " + t.tipo().nome + "):\n```\n" + texto.replace("```", "` ` `") + "\n```\nEla calcula um valor em cada linha; não muda quais linhas vêm. "
            + "Para testar com dados ou pôr na folha: *abre as fórmulas* (F7). Ctrl+Z desfaz.", Map.of("nome", nome, "classe", t.classe()));
    }

    /** "NOME = fórmula": troca a conta de uma fórmula que já existe, e mostra como era. */
    Ponte.Resposta ponteMudarFormula(Map<String, Object> p) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?s)\\s*(?:\\{@)?([\\p{L}_][\\p{L}\\p{N}_ ]*?)}?\\s*=\\s*(.+)").matcher(textoDe(p, "formula"));
        if (!m.matches()) return Ponte.Resposta.erro(400, "parametro_invalido", "Escreva o nome da fórmula, um igual e a conta nova, assim: `muda a fórmula: DOBRO = {VALOR} * 2`", null, null);
        String dito = m.group(1).trim(), texto = m.group(2).trim();
        Element v = j.rel.variaveis().stream().filter(x -> mesmoNome(x.getAttribute("name"), dito.replace(' ', '_')) || mesmoNome(x.getAttribute("name"), dito)).findFirst().orElse(null);
        List<String> ha = j.rel.variaveis().stream().filter(Formulas::ehFormula).map(x -> x.getAttribute("name")).toList();
        if (v == null) return Ponte.Resposta.erro(400, "parametro_invalido", "Não achei a fórmula **" + dito + "**. " + (ha.isEmpty() ? "O relatório ainda não tem fórmulas; para criar: `cria a fórmula: " + dito.replace(' ', '_') + " = …`" : "As que existem: " + String.join(", ", ha) + "."), null, null);
        String nome = v.getAttribute("name");
        if (!Formulas.ehFormula(v)) return Ponte.Resposta.erro(400, "parametro_invalido", "**" + nome + "** é um total, e não uma fórmula de cada linha. Mude em *abre as fórmulas* (F7).", null, null);
        FormulaSimples.Traducao t;
        try { t = FormulaSimples.traduzir(texto, j.rel.raiz(), false); }
        catch (FormulaSimples.Erro e) { return Ponte.Resposta.erro(400, "parametro_invalido", "Não mudei a fórmula. " + e.getMessage() + "\nOs campos vão entre chaves, com o nome certo: *lista os campos*.", null, null); }
        String volta = Formulas.circular(j.rel.raiz(), nome, t.java());
        if (volta != null) return Ponte.Resposta.erro(400, "parametro_invalido", "Não mudei: a fórmula acabaria usando a si mesma (" + volta + ").", null, null);
        String antes = emPortugues(Relatorio.filho(v, "variableExpression").getTextContent(), j.rel.raiz(), false), classe = v.getAttribute("class");
        Formulas.salvarValor(j.rel, j.rel.raiz(), v, nome, t.classe(), FormulaSimples.guardar(texto, t));
        j.status("Fórmula " + nome + " mudada (Aprendiz).");
        return Ponte.Resposta.ok("Mudei a fórmula **" + nome + "** (resultado: " + t.tipo().nome + "). Era:\n```\n" + antes.replace("`", "").strip() + "\n```\nAgora é:\n```\n" + texto.replace("```", "` ` `") + "\n```\n"
            + (classe.equals(t.classe()) ? "" : "O tipo do resultado mudou. Confira quem a usa: *onde a fórmula " + nome + " é usada?*\n") + "Ctrl+Z desfaz.", Map.of("nome", nome, "classe", t.classe()));
    }

    /** Leva a pessoa à janela certa. Responde antes de abrir: a janela segura a tela até ser fechada. */
    Ponte.Resposta ponteAbrirTela(Map<String, Object> p) {
        String tela = textoDe(p, "tela");
        Map<String, Runnable> telas = new LinkedHashMap<>();
        telas.put("condições", () -> j.abrirTabelas(true));
        telas.put("tabelas", () -> j.abrirTabelas(false));
        telas.put("fórmulas", () -> j.abrirFormulas(null));
        telas.put("filtro", () -> j.abrirFormulas(Formulas.Tipo.FILTRO));
        telas.put("dependências", () -> j.abrirMapa(null));
        Runnable abre = telas.get(tela);
        if (abre == null) return Ponte.Resposta.erro(409, "ambiguo", "Qual tela?", "tela", List.copyOf(telas.keySet()));
        return naTela(() -> {
            if (j.rel == null) return Ponte.Resposta.erro(400, "falha_execucao", "Nenhum relatório aberto.", null, null);
            if (dialogoAberto() != null) return Ponte.Resposta.erro(400, "falha_execucao", "A janela **" + dialogoAberto().getTitle() + "** já está aberta. As etapas no alto dela levam às outras.", null, null);
            SwingUtilities.invokeLater(abre);
            return Ponte.Resposta.ok(switch (tela) {
                case "condições" -> "Abri as **condições da consulta** (Shift+F7): quais linhas o banco envia.";
                case "tabelas" -> "Abri as **tabelas e campos** (Ctrl+F7): o que buscar no banco.";
                case "fórmulas" -> "Abri as **fórmulas** (F7): o que fazer com o que veio do banco.";
                case "filtro" -> "Abri o **filtro do relatório** (F7): o que descartar depois que as linhas chegam. Se a regra só usa colunas do banco, prefira *abre as condições*.";
                default -> "Abri o **mapa de dependências**: quem usa o quê no relatório.";
            }, Map.of("tela", tela));
        });
    }

    /** O que mudou nesta versão, para o Aprendiz contar sem depender de um addon atualizado. */
    static String novidades() {
        try (java.io.InputStream e = AcoesDaPonte.class.getResourceAsStream("novidades.md")) {
            return new String(e.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException | NullPointerException e) { return "JasperLivre " + App.VERSAO + ". As novidades estão no menu Ajuda."; }
    }
}
