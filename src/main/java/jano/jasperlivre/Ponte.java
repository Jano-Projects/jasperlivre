package jano.jasperlivre;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Executors;

/**
 * Ponte Jano: o Aprendiz comandando o JasperLivre.
 *
 * Contrato: docs/referencia/ponte.md do Aprendiz. Ao abrir, o editor grava o manifesto
 * (~/.local/share/jano/ferramentas/jasperlivre.json, ou %LOCALAPPDATA%\Jano\ferramentas no Windows), abre um
 * canal só em 127.0.0.1, com token novo, e deixa porta e token num arquivo que só o usuário lê. Cada pedido
 * do Aprendiz vira uma chamada ao {@link Executor} (a janela ativa), que mexe na tela como uma pessoa faria.
 * Nada aqui impede o editor de abrir: se a ponte falhar, ela só fica desligada.
 */
public final class Ponte {

    private Ponte() {}

    public static final String ID = "jasperlivre";
    public static final String PAGINA_DO_APRENDIZ = "https://github.com/Jano-Projects/aprendiz-dev/releases/latest";
    static final int MAX_CORPO = 64 * 1024;

    /** Quem executa: a janela ativa do editor. */
    public interface Executor {
        Resposta executar(String acao, Map<String, Object> parametros, boolean confirmado);
    }

    /** Resposta de uma ação: status HTTP e o corpo (ok, mensagem, resultado ou erro). */
    public record Resposta(int status, Map<String, Object> corpo) {
        public static Resposta ok(String mensagem, Map<String, Object> resultado) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("ok", true);
            c.put("mensagem", mensagem);
            c.put("resultado", resultado == null ? Map.of() : resultado);
            return new Resposta(200, c);
        }
        public static Resposta erro(int status, String codigo, String mensagem, String campo, List<String> opcoes) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("codigo", codigo);
            e.put("mensagem", mensagem);
            if (campo != null) e.put("campo", campo);
            if (opcoes != null && !opcoes.isEmpty()) e.put("opcoes", opcoes);
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("ok", false);
            c.put("erro", e);
            return new Resposta(status, c);
        }
    }

    private static volatile Executor executor;
    private static volatile String token;
    private static volatile Path arquivoExecucao;

    public static void definirExecutor(Executor e) { executor = e; }

    /** Manifesto, canal e arquivo de execução. Só uma vez por processo. */
    public static synchronized void iniciar() {
        if (token != null) return;
        try {
            gravarManifesto();
            byte[] aleatorio = new byte[32];
            new SecureRandom().nextBytes(aleatorio);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(aleatorio);
            gravarExecucao(Canal.abrir());
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                Path a = arquivoExecucao;
                if (a != null) try { Files.deleteIfExists(a); } catch (IOException ignorado) { }
            }, "ponte-desligamento"));
        } catch (Exception | LinkageError e) {
            // LinkageError: um Java sem o módulo jdk.httpserver. O editor abre normalmente, só sem a ponte.
            token = null;
            System.err.println("Ponte Jano indisponível: " + e);
        }
    }

    // ------------------------------------------------------------------ pastas (as mesmas do Aprendiz)

    static boolean windows() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"); }

    static String env(String nome, String padrao) {
        String v = System.getenv(nome);
        return v == null || v.isBlank() ? padrao : v;
    }

    /** Pasta do usuário pela mesma regra do Python (variável HOME no Linux), para os dois lados se acharem. */
    static String casa() { return windows() ? System.getProperty("user.home") : env("HOME", System.getProperty("user.home")); }

    static List<Path> pastasFerramentas() {
        if (windows()) {
            return List.of(Paths.get(env("ProgramData", "C:\\ProgramData"), "Jano", "ferramentas"),
                Paths.get(env("LOCALAPPDATA", casa() + "\\AppData\\Local"), "Jano", "ferramentas"));
        }
        return List.of(Paths.get("/usr/share/jano/ferramentas"),
            Paths.get(env("XDG_DATA_HOME", casa() + "/.local/share"), "jano", "ferramentas"));
    }

    static Path pastaExecucao() {
        if (windows()) return Paths.get(env("LOCALAPPDATA", casa() + "\\AppData\\Local"), "Jano", "ponte");
        return Paths.get(env("XDG_STATE_HOME", casa() + "/.local/state"), "jano", "ponte");
    }

    public static String manifesto() {
        return """
            {
              "ponte": 1,
              "papel": "ferramenta",
              "id": "%s",
              "nome": "JasperLivre",
              "versao": "%s",
              "descricao": "Editor livre de relatórios JasperReports: cria, ajusta e compila .jrxml.",
              "addon_recomendado": "aplicacao-jasperlivre",
              "acoes": [
                {
                  "nome": "criar_relatorio",
                  "titulo": "Criar um relatório novo",
                  "descricao": "Cria um relatório novo pelo assistente, numa aba nova.",
                  "parametros": {
                    "titulo": {"tipo": "texto", "obrigatorio": true, "descricao": "Título do relatório"},
                    "campos": {"tipo": "texto", "obrigatorio": true, "descricao": "Campos, separados por vírgula (ex.: cliente, data_emissao, valor_total)"},
                    "modelo": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["grupos", "lista", "etiquetas", "ficha", "branco"], "descricao": "Modelo"},
                    "orientacao": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["retrato", "paisagem"], "descricao": "Orientação da página"},
                    "agrupar": {"tipo": "texto", "obrigatorio": false, "descricao": "Campo que separa os grupos (modelo com grupos)"}
                  },
                  "exemplos": [
                    "cria um relatório novo",
                    "monta um relatório de lista",
                    "quero um relatório com grupos em paisagem",
                    "faz um relatório novo de etiquetas",
                    "novo relatório em ficha"
                  ],
                  "palavras": ["relatório", "relatórios"],
                  "confirmar": false
                },
                {
                  "nome": "mudar_orientacao",
                  "titulo": "Mudar a orientação da página",
                  "descricao": "Troca a página do relatório aberto entre retrato e paisagem.",
                  "parametros": {
                    "orientacao": {"tipo": "escolha", "obrigatorio": true, "opcoes": ["retrato", "paisagem"], "descricao": "Orientação da página"}
                  },
                  "exemplos": ["põe o relatório em paisagem", "muda a página para retrato", "deixa a folha deitada em paisagem", "troca a orientação da página"],
                  "palavras": ["paisagem", "retrato", "orientação", "deitada", "em pé"],
                  "confirmar": false
                },
                {
                  "nome": "adicionar_campo",
                  "titulo": "Acrescentar um campo",
                  "descricao": "Adiciona um campo ao relatório aberto, com uma coluna (título no cabeçalho, valor no detalhe).",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": true, "descricao": "Nome do campo"},
                    "tipo": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["texto", "inteiro", "decimal", "data"], "descricao": "Tipo do campo"}
                  },
                  "exemplos": ["adiciona o campo", "inclui um campo no relatório", "põe uma coluna nova com o campo", "acrescenta o campo do tipo"],
                  "palavras": ["adiciona", "adicionar", "inclui", "incluir", "acrescenta", "coluna nova"],
                  "confirmar": false
                },
                {
                  "nome": "remover_campo",
                  "titulo": "Tirar um campo do relatório",
                  "descricao": "Remove um campo do relatório aberto e a coluna dele.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": true, "descricao": "Nome do campo"}
                  },
                  "exemplos": ["remove o campo", "tira o campo do relatório", "apaga a coluna do campo", "exclui o campo"],
                  "palavras": ["remove", "remover", "tira", "tirar", "apaga", "apagar", "exclui", "excluir"],
                  "confirmar": true
                },
                {
                  "nome": "definir_consulta",
                  "titulo": "Trocar a consulta SQL",
                  "descricao": "Troca a consulta SQL do relatório aberto (escreva a consulta depois de dois-pontos).",
                  "parametros": {
                    "sql": {"tipo": "texto", "obrigatorio": true, "descricao": "Consulta SQL, começando com SELECT"}
                  },
                  "exemplos": ["usa esta consulta sql", "troca a consulta do relatório", "define a sql do relatório", "muda o select do relatório"],
                  "palavras": ["consulta", "sql", "select"],
                  "confirmar": true
                },
                {
                  "nome": "descrever_relatorio",
                  "titulo": "Descrever o relatório",
                  "descricao": "Mostra o que tem no relatório aberto: página, consulta SQL, campos, parâmetros, grupos e a última compilação.",
                  "parametros": {},
                  "exemplos": [
                    "descreve o relatório aberto",
                    "o que tem nesse relatório",
                    "resume o relatório",
                    "fala do relatório aberto",
                    "do que se trata esse relatório",
                    "qual o nome do relatório aberto",
                    "qual relatório está aberto",
                    "o relatório está em paisagem ou retrato",
                    "qual a orientação da página",
                    "qual a margem do relatório",
                    "qual o tamanho da página do relatório",
                    "quais grupos tem o relatório",
                    "o relatório tem grupos",
                    "quais sub-relatórios ele usa",
                    "qual a versão do jasper do relatório"
                  ],
                  "palavras": ["relatório", "página", "folha", "margem", "margens", "grupos", "sub-relatórios"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "mostrar_consulta",
                  "titulo": "Mostrar a consulta SQL",
                  "descricao": "Mostra a consulta SQL completa do relatório aberto.",
                  "parametros": {},
                  "exemplos": [
                    "mostra o sql do relatório",
                    "qual a consulta sql do relatório",
                    "qual o sql do relatório aberto",
                    "mostra a consulta",
                    "mostra a query do relatório",
                    "qual o select do relatório",
                    "ver o sql",
                    "o que tem na consulta",
                    "quais tabelas o sql usa"
                  ],
                  "palavras": ["sql", "consulta", "query", "select"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "listar_campos",
                  "titulo": "Listar os campos",
                  "descricao": "Lista os campos do relatório aberto, com os tipos.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": false, "descricao": "Só o campo com este nome"}
                  },
                  "exemplos": [
                    "quais campos tem esse relatório",
                    "quais são os campos do relatório aberto",
                    "quantos campos tem o relatório",
                    "lista os campos",
                    "mostra os campos do relatório",
                    "qual o tipo do campo"
                  ],
                  "palavras": ["campo", "campos"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "listar_parametros",
                  "titulo": "Listar os parâmetros",
                  "descricao": "Lista os parâmetros do relatório aberto, com o tipo e o valor padrão.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": false, "descricao": "Só o parâmetro com este nome"}
                  },
                  "exemplos": [
                    "quais parâmetros tem esse relatório",
                    "quais são os parâmetros do relatório aberto",
                    "quais os parâmetros do relatório",
                    "quantos parâmetros tem o relatório",
                    "lista os parâmetros",
                    "mostra os parâmetros do relatório",
                    "qual o valor padrão do parâmetro"
                  ],
                  "palavras": ["parâmetro", "parâmetros"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "listar_variaveis",
                  "titulo": "Listar as variáveis",
                  "descricao": "Lista as variáveis do relatório aberto, com o cálculo e a expressão de cada uma.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": false, "descricao": "Só a variável com este nome"}
                  },
                  "exemplos": [
                    "quais variáveis tem o relatório",
                    "quais são as variáveis do relatório aberto",
                    "quantas variáveis tem o relatório",
                    "lista as variáveis",
                    "mostra as variáveis do relatório",
                    "qual a expressão da variável"
                  ],
                  "palavras": ["variável", "variáveis"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "explicar_compilacao",
                  "titulo": "Explicar a última compilação",
                  "descricao": "Explica o resultado da última compilação e a causa mais provável de um erro.",
                  "parametros": {},
                  "exemplos": ["por que a compilação falhou", "qual foi o erro da compilação", "deu erro ao compilar o que fazer", "explica o erro do compilador"],
                  "palavras": ["erro", "falhou", "falha", "problema", "deu errado"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "compilar",
                  "titulo": "Salvar e compilar",
                  "descricao": "Salva e compila o relatório aberto (.jasper) com a versão do JasperReports escolhida.",
                  "parametros": {},
                  "exemplos": ["compila o relatório", "gera o jasper", "salva e compila", "compile agora"],
                  "palavras": ["compila", "compile", "gera o jasper", "gere o jasper", "salva e compila"],
                  "confirmar": true
                },
                {
                  "nome": "agrupar_por",
                  "titulo": "Agrupar o relatório",
                  "descricao": "Separa o relatório aberto em grupos pelo valor de um campo, com o valor no cabeçalho de cada grupo.",
                  "parametros": {
                    "campo": {"tipo": "texto", "obrigatorio": true, "descricao": "Campo que separa os grupos"}
                  },
                  "exemplos": ["agrupa o relatório por um campo", "separa o relatório em grupos", "agrupa os registros", "quebra o relatório em grupos"],
                  "palavras": ["agrupa", "agrupar", "agrupado", "separa por", "quebra por"],
                  "confirmar": false
                },
                {
                  "nome": "adicionar_total",
                  "titulo": "Acrescentar um total",
                  "descricao": "Soma um campo numérico no fim do relatório ou no rodapé de cada grupo.",
                  "parametros": {
                    "campo": {"tipo": "texto", "obrigatorio": true, "descricao": "Campo numérico a somar"},
                    "onde": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["relatório", "grupo"], "descricao": "Total do relatório ou subtotal por grupo"}
                  },
                  "exemplos": ["adiciona o total de um campo", "soma o campo no fim do relatório", "põe o subtotal do campo por grupo", "totaliza a coluna"],
                  "palavras": ["total", "totais", "subtotal", "soma", "somar", "totaliza"],
                  "confirmar": false
                },
                {
                  "nome": "numerar_paginas",
                  "titulo": "Numerar as páginas",
                  "descricao": "Põe Página X de Y no rodapé da página do relatório aberto.",
                  "parametros": {},
                  "exemplos": ["numera as páginas", "põe página x de y no rodapé", "mostra o número da página", "coloca a numeração de páginas"],
                  "palavras": ["numera", "numerar", "numeração", "página x de y", "número da página"],
                  "confirmar": false
                },
                {
                  "nome": "mudar_titulo",
                  "titulo": "Mudar o título",
                  "descricao": "Troca o título do relatório aberto (o texto da faixa Título).",
                  "parametros": {
                    "titulo": {"tipo": "texto", "obrigatorio": true, "descricao": "Título novo"}
                  },
                  "exemplos": ["muda o título", "troca o título", "põe outro título"],
                  "palavras": ["título", "titulo"],
                  "confirmar": false
                },
                {
                  "nome": "adicionar_parametro",
                  "titulo": "Criar um parâmetro",
                  "descricao": "Cria um parâmetro no relatório aberto, para usar na consulta como $P{nome}.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": true, "descricao": "Nome do parâmetro"},
                    "tipo": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["texto", "inteiro", "decimal", "data"], "descricao": "Tipo do parâmetro"}
                  },
                  "exemplos": ["cria um parâmetro do tipo", "adiciona um parâmetro novo"],
                  "palavras": ["parâmetro", "parametro"],
                  "confirmar": false
                },
                {
                  "nome": "conferir_formulas",
                  "titulo": "Conferir as fórmulas",
                  "descricao": "Confere as fórmulas do relatório aberto sem compilar: erros de tipo, campos inexistentes e armadilhas.",
                  "parametros": {},
                  "exemplos": ["confere as fórmulas do relatório", "confere o relatório antes de compilar", "tem erro nas fórmulas", "verifica as expressões do relatório"],
                  "palavras": ["confere", "conferir", "verifica", "fórmulas", "expressões"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "explicar_condicoes",
                  "titulo": "Explicar as condições",
                  "descricao": "Explica em português quais linhas o banco envia (condições da consulta) e o que o filtro do relatório tira depois.",
                  "parametros": {},
                  "exemplos": [
                    "quais condições tem a consulta",
                    "quais são as condições da consulta",
                    "explica as condições do select",
                    "explica o where da consulta",
                    "quais filtros tem o relatório",
                    "o que filtra o relatório",
                    "quais linhas vêm do banco",
                    "quais linhas o banco envia",
                    "o que a consulta filtra",
                    "quais linhas a consulta traz",
                    "quantas condições tem a consulta",
                    "o relatório tem filtro",
                    "tem algum filtro no relatório",
                    "mostra as condições",
                    "mostra os filtros do relatório"
                  ],
                  "palavras": ["condição", "condições", "filtro", "filtros", "filtra", "where", "linhas"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "explicar_formulas",
                  "titulo": "Explicar as fórmulas",
                  "descricao": "Explica em português o que cada fórmula do relatório faz, mesmo as escritas em Java.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": false, "descricao": "Só a fórmula com este nome"}
                  },
                  "exemplos": [
                    "explica a fórmula",
                    "o que faz a fórmula",
                    "o que a fórmula faz",
                    "quais fórmulas tem o relatório",
                    "quais são as fórmulas do relatório",
                    "quantas fórmulas tem o relatório",
                    "lista as fórmulas",
                    "mostra as fórmulas do relatório",
                    "explica as fórmulas do relatório"
                  ],
                  "palavras": ["fórmula", "fórmulas"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "mostrar_dependencias",
                  "titulo": "Mostrar onde é usado",
                  "descricao": "Mostra de que um campo, parâmetro, fórmula ou tabela depende e onde ele é usado.",
                  "parametros": {
                    "nome": {"tipo": "texto", "obrigatorio": false, "descricao": "O campo, parâmetro, fórmula ou tabela"}
                  },
                  "exemplos": [
                    "onde o campo é usado",
                    "onde o parâmetro é usado",
                    "onde a fórmula é usada",
                    "onde a tabela é usada",
                    "quem usa o campo",
                    "quem usa o parâmetro",
                    "de que a fórmula depende",
                    "quais as dependências do campo",
                    "mostra as dependências do campo",
                    "o que usa a tabela"
                  ],
                  "palavras": ["usado", "usada", "usa", "depende", "dependência", "dependências"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "listar_sem_uso",
                  "titulo": "Listar o que nada usa",
                  "descricao": "Lista os campos, parâmetros, fórmulas e totais que nada no relatório usa.",
                  "parametros": {},
                  "exemplos": [
                    "quais campos não são usados",
                    "quais parâmetros não são usados",
                    "quais fórmulas não são usadas",
                    "o que está sem uso no relatório",
                    "lista os campos sem uso",
                    "tem campo sem uso",
                    "tem algum campo sem uso"
                  ],
                  "palavras": ["sem uso", "não são usados", "não são usadas", "não é usado"],
                  "consulta": true,
                  "confirmar": false
                },
                {
                  "nome": "adicionar_condicao",
                  "titulo": "Acrescentar uma condição à consulta",
                  "descricao": "Acrescenta uma condição à consulta: o banco só envia as linhas que passarem. Cria os parâmetros que o usuário vai preencher.",
                  "parametros": {
                    "campo": {"tipo": "texto", "obrigatorio": true, "descricao": "Campo da condição"},
                    "tipo": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["período", "igual", "contém", "a partir de", "até"], "descricao": "Como comparar (data: período; os outros: igual)"},
                    "banco": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["Oracle", "PostgreSQL", "Firebird", "MySQL", "MariaDB", "SQL Server"], "descricao": "Banco de dados"},
                    "datas": {"tipo": "escolha", "obrigatorio": false, "opcoes": ["como texto", "como data"], "descricao": "Como o sistema envia as datas"}
                  },
                  "exemplos": [
                    "filtra a consulta por um campo",
                    "filtra o relatório por um campo",
                    "quero filtrar pelo campo",
                    "adiciona uma condição pelo campo",
                    "filtra pelo período do campo",
                    "cria um filtro por parâmetro na consulta",
                    "cria um filtro por período",
                    "filtra por período com datas como texto",
                    "adiciona uma condição na consulta pelo campo",
                    "põe uma condição no select com o campo",
                    "traz só as linhas por período do campo"
                  ],
                  "palavras": ["filtra", "filtre", "filtrar", "cria um filtro", "crie um filtro", "adiciona um filtro", "filtro por", "uma condição pelo", "uma condição na", "uma condição no", "traz só"],
                  "confirmar": true
                },
                {
                  "nome": "remover_condicao",
                  "titulo": "Tirar uma condição da consulta",
                  "descricao": "Tira da consulta as condições que usam um campo ou parâmetro. Mais linhas podem vir do banco.",
                  "parametros": {
                    "campo": {"tipo": "texto", "obrigatorio": true, "descricao": "Campo ou parâmetro da condição"}
                  },
                  "exemplos": [
                    "tira a condição do campo",
                    "remove a condição do campo",
                    "remove a condição da consulta",
                    "tira o filtro do campo",
                    "remove o filtro por parâmetro",
                    "apaga a condição do parâmetro",
                    "para de filtrar pelo campo"
                  ],
                  "palavras": ["tira a condição", "remove a condição", "apaga a condição", "exclui a condição", "tirar a condição", "remover a condição", "tira o filtro", "remove o filtro", "apaga o filtro", "tirar o filtro", "remover o filtro", "para de filtrar"],
                  "confirmar": true
                },
                {
                  "nome": "criar_formula",
                  "titulo": "Criar uma fórmula",
                  "descricao": "Cria uma fórmula em português (escreva NOME = conta depois de dois-pontos, com os campos entre chaves).",
                  "parametros": {
                    "formula": {"tipo": "texto", "obrigatorio": true, "descricao": "Fórmula (NOME = conta, por exemplo: DOBRO = {VALOR} * 2)"}
                  },
                  "exemplos": ["cria a fórmula", "cria uma fórmula nova", "adiciona uma fórmula", "nova fórmula"],
                  "palavras": ["cria a fórmula", "cria uma fórmula", "crie a fórmula", "crie uma fórmula", "adiciona a fórmula", "adiciona uma fórmula", "nova fórmula"],
                  "confirmar": false
                },
                {
                  "nome": "mudar_formula",
                  "titulo": "Mudar uma fórmula",
                  "descricao": "Troca a conta de uma fórmula que já existe (escreva NOME = conta nova depois de dois-pontos).",
                  "parametros": {
                    "formula": {"tipo": "texto", "obrigatorio": true, "descricao": "Fórmula (NOME = conta nova, por exemplo: DOBRO = {VALOR} * 3)"}
                  },
                  "exemplos": ["muda a fórmula", "altera a fórmula", "corrige a fórmula", "troca a fórmula", "atualiza a fórmula"],
                  "palavras": ["muda a fórmula", "mude a fórmula", "altera a fórmula", "altere a fórmula", "corrige a fórmula", "troca a fórmula", "atualiza a fórmula"],
                  "confirmar": true
                },
                {
                  "nome": "abrir_tela",
                  "titulo": "Abrir uma janela",
                  "descricao": "Abre a janela certa do editor: condições, tabelas, fórmulas, filtro ou dependências.",
                  "parametros": {
                    "tela": {"tipo": "escolha", "obrigatorio": true, "opcoes": ["condições", "tabelas", "fórmulas", "filtro", "dependências"], "descricao": "Qual janela"}
                  },
                  "exemplos": ["abre as condições", "abre a tela de fórmulas", "abre as tabelas", "abre o filtro do relatório", "abre o mapa de dependências"],
                  "palavras": ["abre", "abra", "abrir"],
                  "confirmar": false
                },
                {
                  "nome": "mostrar_novidades",
                  "titulo": "Mostrar as novidades",
                  "descricao": "Conta o que há de novo nesta versão do JasperLivre.",
                  "parametros": {},
                  "exemplos": [
                    "quais as novidades do jasperlivre",
                    "o que há de novo no jasperlivre",
                    "o que tem de novo nesta versão",
                    "mostra as novidades",
                    "quais as novidades desta versão",
                    "o que há de novo",
                    "o que mudou nesta versão"
                  ],
                  "palavras": ["novidade", "novidades", "há de novo", "mudou nesta versão", "de novo no", "de novo nesta", "de novo nessa"],
                  "consulta": true,
                  "confirmar": false
                }
              ]
            }
            """.formatted(ID, App.VERSAO);
    }

    static void gravarManifesto() throws IOException {
        Path pasta = pastasFerramentas().get(1);
        Files.createDirectories(pasta);
        Path destino = pasta.resolve(ID + ".json");
        String m = manifesto();
        try { if (m.equals(Files.readString(destino, StandardCharsets.UTF_8))) return; } catch (IOException ignorado) { }
        Path tmp = pasta.resolve(ID + ".json.tmp");
        Files.writeString(tmp, m, StandardCharsets.UTF_8);
        Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static void gravarExecucao(int porta) throws IOException {
        Path pasta = pastaExecucao();
        Files.createDirectories(pasta);
        boolean posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
        if (posix) Files.setPosixFilePermissions(pasta, PosixFilePermissions.fromString("rwx------"));
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("ponte", 1);
        dados.put("id", ID);
        dados.put("porta", porta);
        dados.put("token", token);
        dados.put("pid", ProcessHandle.current().pid());
        dados.put("iniciado_em", LocalDateTime.now().withNano(0).toString());
        Path tmp = pasta.resolve(ID + ".json.tmp");
        Files.deleteIfExists(tmp);
        if (posix) Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(tmp, Json.escrever(dados), StandardCharsets.UTF_8);
        Path destino = pasta.resolve(ID + ".json");
        Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        arquivoExecucao = destino;
    }

    // ------------------------------------------------------------------ canal (127.0.0.1 + token)

    private static Map<String, Map<String, Object>> acoes;

    /** As ações declaradas no manifesto, pelo nome. */
    private static synchronized Map<String, Map<String, Object>> acoes() {
        if (acoes == null) {
            Map<String, Map<String, Object>> m = new LinkedHashMap<>();
            for (Object a : (List<?>) ((Map<?, ?>) Json.ler(manifesto())).get("acoes")) {
                Map<String, Object> o = Json.objeto((Map<?, ?>) a);
                m.put(String.valueOf(o.get("nome")), o);
            }
            acoes = m;
        }
        return acoes;
    }

    /**
     * O que o contrato da ponte manda conferir antes de executar: ação declarada, parâmetros obrigatórios, tipos,
     * escolhas da lista e a confirmação das ações que gravam ou apagam. Devolve a recusa, ou null se está tudo certo.
     * Uma escolha com outra caixa ou sem acento é trocada pela da lista.
     */
    static Resposta recusaDoManifesto(String nome, Map<String, Object> parametros, boolean confirmado) {
        Map<String, Object> acao = acoes().get(nome);
        if (acao == null) return Resposta.erro(400, "acao_desconhecida", "Ação não declarada.", null, null);
        for (Map.Entry<?, ?> d : ((Map<?, ?>) acao.get("parametros")).entrySet()) {
            String campo = String.valueOf(d.getKey());
            Map<?, ?> regra = (Map<?, ?>) d.getValue();
            Object v = parametros.get(campo);
            String descricao = String.valueOf(regra.get("descricao"));
            if (v == null || v instanceof String s && s.isBlank()) {
                if (Boolean.TRUE.equals(regra.get("obrigatorio"))) return Resposta.erro(400, "parametro_ausente", "Falta informar: " + descricao + ".", campo, null);
                continue;
            }
            if (v instanceof Map || v instanceof List) return Resposta.erro(400, "parametro_invalido", descricao + ": esperava um texto.", campo, null);
            if (v instanceof String s && s.indexOf('\0') >= 0) return Resposta.erro(400, "parametro_invalido", descricao + ": há caracteres que não dá para usar.", campo, null);
            if (regra.get("opcoes") instanceof List<?> opcoes && "escolha".equals(regra.get("tipo"))) {
                String dito = FormulaSimples.semAcento(v.toString().trim()).toLowerCase(Locale.ROOT);
                Object achada = opcoes.stream().filter(o -> FormulaSimples.semAcento(o.toString()).toLowerCase(Locale.ROOT).equals(dito)).findFirst().orElse(null);
                if (achada == null) return Resposta.erro(400, "parametro_invalido", descricao + ": não conheço **" + resumoDoSql(v.toString(), 60) + "**.", campo, opcoes.stream().map(String::valueOf).toList());
                parametros.put(campo, achada);
            }
        }
        if (Boolean.TRUE.equals(acao.get("confirmar")) && !confirmado)
            return Resposta.erro(409, "precisa_confirmacao", "Confirme antes: " + acao.get("titulo") + ".", null, null);
        return null;
    }

    static Resposta executarPedido(Map<String, Object> pedido) {
        // quem acabou de abrir o editor (o Aprendiz faz isso) já manda o pedido: espera a janela ficar pronta
        for (int i = 0; i < 100 && executor == null; i++) try { Thread.sleep(100); } catch (InterruptedException x) { Thread.currentThread().interrupt(); break; }
        Executor e = executor;
        if (e == null) return Resposta.erro(500, "falha_execucao", "O JasperLivre ainda está abrindo. Peça de novo em instantes.", null, null);
        Object p = pedido.get("parametros");
        if (p != null && !(p instanceof Map<?, ?>)) return Resposta.erro(400, "pedido_invalido", "Os parâmetros precisam vir como nome e valor.", null, null);
        Map<String, Object> parametros = p instanceof Map<?, ?> m ? Json.objeto(m) : new LinkedHashMap<>();
        try {
            Resposta recusa = recusaDoManifesto(String.valueOf(pedido.get("acao")), parametros, Boolean.TRUE.equals(pedido.get("confirmado")));
            if (recusa != null) return recusa;
            return e.executar(String.valueOf(pedido.get("acao")), parametros, Boolean.TRUE.equals(pedido.get("confirmado")));
        } catch (RuntimeException | StackOverflowError falha) {
            Registro.erro("ponte: " + pedido.get("acao"), falha);
            return Resposta.erro(500, "falha_execucao", "Erro no JasperLivre: " + falha.getMessage(), null, null);
        }
    }

    /**
     * O canal HTTP. Fica numa classe à parte porque é a única que usa o módulo jdk.httpserver: se o Java não o
     * tiver, só esta classe deixa de carregar, e o resto do editor (inclusive o botão do Aprendiz) continua.
     */
    static final class Canal {
        private Canal() {}

        /** Abre o canal em 127.0.0.1, numa porta escolhida pelo sistema. Devolve a porta. */
        static int abrir() throws IOException {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16);
            s.createContext("/ponte/", Canal::tratar);
            s.setExecutor(Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "ponte-jano"); t.setDaemon(true); return t; }));
            s.start();
            return s.getAddress().getPort();
        }

        static void tratar(HttpExchange ex) throws IOException {
            try (ex) {
                String caminho = ex.getRequestURI().getPath();
                if ("/ponte/saude".equals(caminho) && "GET".equals(ex.getRequestMethod())) {
                    responder(ex, 200, Map.of("ok", true, "id", ID, "versao", App.VERSAO, "ponte", 1));
                    return;
                }
                if (!"/ponte/acao".equals(caminho) || !"POST".equals(ex.getRequestMethod())) {
                    responder(ex, 404, Resposta.erro(404, "rota_desconhecida", "Rota não existe.", null, null).corpo());
                    return;
                }
                String recebido = Objects.requireNonNullElse(ex.getRequestHeaders().getFirst("Authorization"), "");
                if (!MessageDigest.isEqual(recebido.getBytes(StandardCharsets.UTF_8), ("Bearer " + token).getBytes(StandardCharsets.UTF_8))) {
                    responder(ex, 401, Resposta.erro(401, "nao_autorizado", "Token ausente ou inválido.", null, null).corpo());
                    return;
                }
                byte[] bruto = ex.getRequestBody().readNBytes(MAX_CORPO + 1);
                Map<String, Object> pedido;
                try {
                    if (bruto.length > MAX_CORPO) throw new IllegalArgumentException("grande demais");
                    Object lido = Json.ler(new String(bruto, StandardCharsets.UTF_8));
                    if (!(lido instanceof Map<?, ?> m)) throw new IllegalArgumentException("não é objeto");
                    pedido = Json.objeto(m);
                } catch (RuntimeException e) {
                    responder(ex, 400, Resposta.erro(400, "pedido_invalido", "JSON inválido.", null, null).corpo());
                    return;
                }
                Resposta r = executarPedido(pedido);
                Map<String, Object> corpo = new LinkedHashMap<>();
                corpo.put("id_pedido", pedido.get("id_pedido"));
                corpo.putAll(r.corpo());
                responder(ex, r.status(), corpo);
            }
        }

        static void responder(HttpExchange ex, int status, Map<String, Object> corpo) throws IOException {
            byte[] b = Json.escrever(corpo).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
        }
    }

    // ------------------------------------------------------------------ o Aprendiz (botão "Perguntar ao Aprendiz")

    /** Comando para abrir o Aprendiz em modo ferramenta, lido do manifesto aprendiz.json (o do usuário prevalece). */
    static ProcessBuilder comandoDoAprendiz() {
        List<Path> pastas = new ArrayList<>(pastasFerramentas());
        Collections.reverse(pastas);
        for (Path pasta : pastas) {
            Map<String, Object> m;
            try {
                Object lido = Json.ler(Files.readString(pasta.resolve("aprendiz.json"), StandardCharsets.UTF_8));
                if (!(lido instanceof Map<?, ?> mapa)) continue;
                m = Json.objeto(mapa);
            } catch (IOException | RuntimeException e) {
                continue;
            }
            if (!"assistente".equals(m.get("papel")) || !(m.get("executavel") instanceof String exe)) continue;
            if (!Files.isRegularFile(Paths.get(exe))) continue;
            List<String> comando = new ArrayList<>(List.of(exe));
            if (m.get("abrir_em_ferramenta") instanceof List<?> args) for (Object a : args) comando.add(String.valueOf(a).replace("{id}", ID));
            ProcessBuilder pb = new ProcessBuilder(comando);
            if (m.get("pasta_trabalho") instanceof String t && Files.isDirectory(Paths.get(t))) pb.directory(new File(t));
            return pb;
        }
        return null;
    }

    public static boolean aprendizInstalado() { return comandoDoAprendiz() != null; }

    /** Onde o aviso de instalação do Aprendiz é procurado (o do usuário primeiro), para explicar quando não acha. */
    public static List<String> ondeProcurei() {
        List<Path> pastas = new ArrayList<>(pastasFerramentas());
        Collections.reverse(pastas);
        List<String> r = new ArrayList<>();
        for (Path p : pastas) r.add(p.resolve("aprendiz.json").toString());
        return r;
    }

    /** Abre o Aprendiz ao lado. Devolve null se abriu, ou a mensagem do problema. */
    public static String abrirAprendiz() {
        ProcessBuilder pb = comandoDoAprendiz();
        if (pb == null) return "O Aprendiz não está instalado.";
        try {
            Path log = Files.createTempFile("jasperlivre-aprendiz", ".log");
            Process p = pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(log.toFile())).start();
            if (p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() != 0) {
                List<String> linhas = Files.readAllLines(log, StandardCharsets.UTF_8);
                return "O Aprendiz não abriu: " + String.join(" ", linhas.subList(Math.max(0, linhas.size() - 3), linhas.size())).strip();
            }
            return null;
        } catch (IOException e) {
            return "Não consegui abrir o Aprendiz: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    // ------------------------------------------------------------------ erros comuns do compilador → explicação

    /** Padrões de erro do compilador do JasperReports e a explicação em português (o primeiro que casar de cada). */
    private static final String[][] CAUSAS = {
        {"(?i)cannot find symbol|cannot be resolved|não pode ser resolvid",
         "Uma expressão usa um campo, parâmetro ou variável que **não existe** no relatório (ou com o nome escrito diferente, inclusive maiúsculas e minúsculas). Confira no painel Dados."},
        {"(?i)incompatible types|cannot be cast|tipos incompat",
         "**Tipo errado**: a expressão devolve um tipo diferente do que o elemento espera (por exemplo, número num texto). Ajuste a classe da expressão ou converta o valor."},
        {"(?i)ClassNotFoundException|NoClassDefFoundError|package .* does not exist",
         "Falta uma **biblioteca** (.jar) que o relatório usa, como uma classe do sistema ou um scriptlet. Importe as bibliotecas da pasta do sistema em Compilar → Bibliotecas."},
        {"(?i)Parse error|SAXParseException|cvc-|not allowed|Content is not allowed",
         "O **XML do relatório está inválido** (marca não fechada ou elemento fora do lugar). Abra a aba XML: a linha do erro aparece nas mensagens."},
        {"(?i)is not a valid|Unsupported (major|class|version)",
         "O relatório usa algo que **esta versão do JasperReports não aceita**. Confira se a versão escolhida na barra é a mesma do sistema que imprime."},
        {"(?i)duplicate|already defined|já definid",
         "Há um **nome repetido** (dois campos, parâmetros ou variáveis com o mesmo nome)."},
    };

    /** Maior consulta mostrada inteira no chat; acima disso, o resto fica no painel Dados. */
    static final int MAX_SQL_NO_CHAT = 20_000;

    // Textos entre aspas simples entram no grupo 1 e passam inteiros: um -- dentro deles não é comentário.
    private static final java.util.regex.Pattern COMENTARIO_SQL =
        java.util.regex.Pattern.compile("('[^']*')|/\\*(?s:.*?)\\*/|--[^\\n]*");

    /**
     * A consulta como está no relatório, pronta para o chat: sem as linhas vazias das pontas nem o recuo que o
     * .jrxml põe em todas as linhas. Os comentários e as quebras de linha ficam.
     */
    public static String sqlParaMostrar(String sql) {
        if (sql == null) return "";
        List<String> linhas = new ArrayList<>(sql.replace("\t", "    ").lines().map(String::stripTrailing).toList());
        while (!linhas.isEmpty() && linhas.get(0).isBlank()) linhas.remove(0);
        while (!linhas.isEmpty() && linhas.get(linhas.size() - 1).isBlank()) linhas.remove(linhas.size() - 1);
        if (linhas.isEmpty()) return "";
        // A primeira linha costuma vir com outro recuo (colada no CDATA): o recuo comum é o das outras.
        int comum = linhas.stream().skip(1).filter(l -> !l.isBlank()).mapToInt(l -> l.length() - l.stripLeading().length()).min().orElse(0);
        StringBuilder r = new StringBuilder(linhas.get(0).stripLeading());
        for (String l : linhas.subList(1, linhas.size())) r.append("\n").append(l.substring(Math.min(comum, l.length())));
        return r.toString();
    }

    /** O começo da consulta numa linha só, sem os comentários (que podem ocupar o resumo inteiro). */
    public static String resumoDoSql(String sql, int maximo) {
        String limpo = COMENTARIO_SQL.matcher(sql == null ? "" : sql)
            .replaceAll(m -> m.group(1) == null ? " " : java.util.regex.Matcher.quoteReplacement(m.group(1)));
        limpo = limpo.strip().replaceAll("\\s+", " ");
        return limpo.length() > maximo ? limpo.substring(0, maximo) + "…" : limpo;
    }

    /** Nomes das colunas de um SELECT simples ("select a, t.b, c as total from …" → a, b, total). Não é um parser de SQL. */
    public static List<String> colunasDoSelect(String sql) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?is)^\\s*select\\s+(?:distinct\\s+)?(.*?)\\s+from\\s").matcher(sql);
        List<String> r = new ArrayList<>();
        if (!m.find()) return r;
        int nivel = 0;
        StringBuilder atual = new StringBuilder();
        for (char ch : (m.group(1) + ",").toCharArray()) {
            if (ch == '(') nivel++;
            if (ch == ')') nivel--;
            if (ch == ',' && nivel == 0) {
                String col = atual.toString().strip();
                atual.setLength(0);
                if (col.equals("*") || col.endsWith(".*")) continue;
                java.util.regex.Matcher apelido = java.util.regex.Pattern.compile("(?is)\\s+(?:as\\s+)?\"?([\\w]+)\"?$").matcher(col);
                String nome = apelido.find() && col.contains(" ") ? apelido.group(1) : col.replaceAll("^.*\\.", "").replace("\"", "");
                if (nome.matches("\\w+")) r.add(nome);
            } else atual.append(ch);
        }
        return r;
    }

    public static List<String> causasProvaveis(String mensagens) {
        List<String> r = new ArrayList<>();
        for (String[] c : CAUSAS) if (java.util.regex.Pattern.compile(c[0]).matcher(mensagens).find()) r.add(c[1]);
        return r;
    }

    // ------------------------------------------------------------------ textos do Aprendiz → nomes do relatório

    /** "cliente, data de emissão e valor total" → [cliente, data_de_emissao, valor_total] (nomes de campo válidos). */
    public static List<String> camposDaFrase(String texto) {
        Set<String> nomes = new LinkedHashSet<>();
        for (String parte : texto.split("\\s*(?:[,;]|\\be\\b)\\s*")) {
            String n = java.text.Normalizer.normalize(parte, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("[^A-Za-z0-9_]+", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
            if (!n.isEmpty()) nomes.add(Character.isDigit(n.charAt(0)) ? "C_" + n : n);
        }
        return new ArrayList<>(nomes);
    }

    /** "Vendas por cliente" → VendasPorCliente (nome do relatório e do arquivo). */
    public static String nomeDoRelatorio(String titulo) {
        StringBuilder b = new StringBuilder();
        for (String palavra : java.text.Normalizer.normalize(titulo, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").split("[^A-Za-z0-9]+")) {
            if (!palavra.isEmpty()) b.append(Character.toUpperCase(palavra.charAt(0))).append(palavra.substring(1));
        }
        String n = b.toString();
        return n.isEmpty() ? "NovoRelatorio" : Character.isDigit(n.charAt(0)) ? "Relatorio" + n : n;
    }

    // ------------------------------------------------------------------ JSON mínimo (sem bibliotecas)

    /** Leitor e escritor de JSON só com o necessário para a ponte: objeto, lista, texto, número, true/false/null. */
    public static final class Json {
        private final String s;
        private int i, fundo;

        private Json(String s) { this.s = s; }

        public static Object ler(String texto) {
            Json j = new Json(texto);
            Object v = j.valor();
            j.espacos();
            if (j.i != j.s.length()) throw new IllegalArgumentException("sobrou texto na posição " + j.i);
            return v;
        }

        static Map<String, Object> objeto(Map<?, ?> m) {
            Map<String, Object> r = new LinkedHashMap<>();
            m.forEach((k, v) -> r.put(String.valueOf(k), v));
            return r;
        }

        private void espacos() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

        private char olhar() {
            espacos();
            if (i >= s.length()) throw new IllegalArgumentException("fim inesperado");
            return s.charAt(i);
        }

        private void esperar(char c) {
            if (olhar() != c) throw new IllegalArgumentException("esperava '" + c + "' na posição " + i);
            i++;
        }

        private Object valor() {
            if (++fundo > 64) throw new IllegalArgumentException("aninhado demais");
            try { return valorDeDentro(); } finally { fundo--; }
        }

        private Object valorDeDentro() {
            char c = olhar();
            if (c == '{') {
                i++;
                Map<String, Object> m = new LinkedHashMap<>();
                if (olhar() == '}') { i++; return m; }
                do {
                    espacos();
                    String k = texto();
                    esperar(':');
                    m.put(k, valor());
                } while (proximo('}'));
                return m;
            }
            if (c == '[') {
                i++;
                List<Object> l = new ArrayList<>();
                if (olhar() == ']') { i++; return l; }
                do { l.add(valor()); } while (proximo(']'));
                return l;
            }
            if (c == '"') return texto();
            for (String[] lit : new String[][]{{"true"}, {"false"}, {"null"}}) {
                if (s.startsWith(lit[0], i)) { i += lit[0].length(); return lit[0].equals("null") ? null : Boolean.valueOf(lit[0]); }
            }
            int ini = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (ini == i) throw new IllegalArgumentException("valor inválido na posição " + i);
            String n = s.substring(ini, i);
            return n.matches("-?\\d+") ? (Object) Long.valueOf(n) : (Object) Double.valueOf(n);
        }

        /** Depois de um item: vírgula (mais um) ou o fechamento (acabou). */
        private boolean proximo(char fecha) {
            char c = olhar();
            i++;
            if (c == ',') return true;
            if (c == fecha) return false;
            throw new IllegalArgumentException("esperava ',' ou '" + fecha + "' na posição " + (i - 1));
        }

        private String texto() {
            if (olhar() != '"') throw new IllegalArgumentException("esperava texto na posição " + i);
            i++;
            StringBuilder b = new StringBuilder();
            while (true) {
                if (i >= s.length()) throw new IllegalArgumentException("texto sem fim");
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'r' -> b.append('\r');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                    default -> b.append(e);
                }
            }
        }

        public static String escrever(Object v) {
            StringBuilder b = new StringBuilder();
            escrever(v, b);
            return b.toString();
        }

        private static void escrever(Object v, StringBuilder b) {
            if (v == null) b.append("null");
            else if (v instanceof Boolean || v instanceof Number) b.append(v);
            else if (v instanceof Map<?, ?> m) {
                b.append('{');
                boolean primeiro = true;
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (!primeiro) b.append(", ");
                    primeiro = false;
                    escrever(String.valueOf(e.getKey()), b);
                    b.append(": ");
                    escrever(e.getValue(), b);
                }
                b.append('}');
            } else if (v instanceof Collection<?> l) {
                b.append('[');
                boolean primeiro = true;
                for (Object o : l) { if (!primeiro) b.append(", "); primeiro = false; escrever(o, b); }
                b.append(']');
            } else {
                b.append('"');
                for (char c : v.toString().toCharArray()) {
                    switch (c) {
                        case '"' -> b.append("\\\"");
                        case '\\' -> b.append("\\\\");
                        case '\n' -> b.append("\\n");
                        case '\r' -> b.append("\\r");
                        case '\t' -> b.append("\\t");
                        default -> { if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c); }
                    }
                }
                b.append('"');
            }
        }
    }
}
