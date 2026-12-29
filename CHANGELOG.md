# Histórico de versões

## 1.0.0 (LTS) — 2026-12-29

A primeira versão de **suporte prolongado**. Traz poucas novidades: o trabalho foi procurar erros em tudo o que o programa já fazia, com baterias de testes que comparam cada resultado com o do próprio JasperReports, e consertá-los. A série 1.0 recebe só correções (veja [Versões](https://github.com/Jano-Projects/jasperlivre/blob/main/CONTRIBUTING.md#versões)).

### Novo
- **Datas que o sistema envia como texto**: nas *Condições da consulta*, a opção **O sistema envia a data como texto (31/12/2026)** cria o parâmetro como texto e faz a conversão no SQL, com a escrita de cada banco. É a saída para *Long cannot be cast to Date* e *Erro ao converter o parâmetro*.
- **Aviso quando o arquivo mudou no disco**: se outro programa alterou o `.jrxml` aberto, o editor pergunta antes de gravar por cima.
- **Mensagens em português** para arquivo que sumiu, sem permissão, disco cheio ou XML com defeito (com a linha). Os botões das janelas também ficam em português em qualquer sistema.
- Fórmulas em português aceitam `numero("1.234,56")`, com ponto de milhar.

### Conferência (F8)
- Diz que a impressão **para** só quando ela para mesmo. Um campo vazio em `$F{X}.trim()` ou `$F{QTD} * 2` não derruba o relatório: sai "null" ou em branco, e agora isso é uma dica.
- Aponta o que de fato derruba o relatório inteiro e passava em silêncio: `DecimalFormat.format` com o campo vazio, `Integer.parseInt` e `new BigDecimal` com um texto que não é número. Também dá a dica do `substring` maior que o texto.
- Sem alarme falso nas funções do JasperReports (`TODAY()`, `YEAR()`, `TEXT()`…), nas condições de estilos usados em tabelas cruzadas e listas e nos parâmetros que o JasperReports cria sozinho.
- O mesmo erro em várias expressões aparece em todas, e não só na primeira.
- Novas regras de layout conferidas antes de compilar: cabeçalho e rodapé de grupo que não cabem na página, e ordenação por um campo que não existe.

### Consulta e condições
- Tirar uma coluna de um `SELECT` com `GROUP BY 1` ou `ORDER BY 2` ajusta as posições. Antes, o agrupamento ou a ordem mudava sem aviso.
- Entende `WITH (NOLOCK)` do SQL Server, `tabela@link` e `q'[...]'` do Oracle, e `coluna::text` do PostgreSQL.

### Prévias e fórmulas
- A prévia rápida calcula como o JasperReports em casos de valor vazio, comparação, arredondamento e datas que saíam diferentes.
- `somar_dias` conta dias do calendário, sem errar por uma hora na troca do horário de verão.
- Fórmulas salvas por versões antigas continuam aparecendo em português.

### Arquivos e edição
- Abre `.jrxml` em UTF-16 e Windows-1252, com aspas curvas e €, sem trocar acentos.
- Mantém as quebras de linha do arquivo (Windows ou Linux), para o controle de versões não mostrar o arquivo inteiro como mudado.
- Se a gravação de *Salvar como* falhar, o relatório continua ligado ao arquivo de antes.
- Renomear um campo atualiza também a ordenação e as cláusulas `$X{IN, …}`. Copiar um mapa ou outro componente entre relatórios leva os prefixos do XML.

### Pelo Aprendiz (Ponte Jano)
- *filtra por período pelo campo DATA com datas como texto* cria a condição para os sistemas que enviam texto. Se a consulta já trabalha assim, a condição nova segue o mesmo jeito sozinha.
- O JasperLivre confere cada pedido antes de executar (ação, parâmetros, tipos, escolhas) e recusa sem confirmação o que grava ou apaga.
- Mais jeitos de perguntar: *quais linhas o banco envia?*, *o que a consulta filtra?*, *o que mudou nesta versão?*. *Remove a condição do campo NOME* não é mais confundido com tirar o campo. Para campos chamados DATA, use o Aprendiz 2.32 ou mais novo.
- Um pedido feito enquanto o programa abre espera a janela em vez de falhar.

### Testes
- Sete **baterias** em `testes/baterias/`: conferência × compilador, prévia × JasperReports, fórmulas sorteadas, edições com desfazer e refazer, consultas SQL de cinco bancos, ponte e uso ao acaso da tela.
- `ferramentas/testar.sh` roda as etapas em paralelo e isola a pasta de usuário de cada teste de tela.

## 0.23.1 — 2026-12-29

### Correções
- **Conferência sem alarme falso**: expressões que chamam métodos com exceção declarada, como `new java.text.SimpleDateFormat("dd/MM/yyyy").parse($P{DATA})`, apareciam com o erro *unreported exception*, embora o JasperReports as compile. Dentro de uma função `->` o erro é real e continua apontado, agora em português.

### Ajuda
- Nos problemas comuns: o que fazer quando o sistema envia a data como texto e o relatório falha com *Long cannot be cast to Date* ou *Erro ao converter o parâmetro*.

## 0.23.0 — 2026-12-28

### Consulta ou fórmula: o programa mostra a diferença
- **O caminho dos dados** aparece no alto das janelas de Dados: *1. Tabelas e colunas* e *2. Condições* rodam no banco, *3. Fórmulas e filtro* roda no relatório, *4. Folha* imprime. A etapa atual fica marcada, e um clique leva às outras.
- O menu **Dados** separa *No banco: o que vem* de *No relatório: o que fazer com o que veio*.
- O **filtro do relatório** avisa quando a regra poderia ir para a consulta, onde o banco nem envia as outras linhas, e quando o lugar certo é ali mesmo.
- Ao criar um parâmetro, a janela lembra que ele sozinho não filtra nada.

### Condições da consulta (Shift+F7)
- O `WHERE` em português, em grupos: **TODAS precisam valer** ou **QUALQUER UMA basta**, com as alternativas numeradas. A condição selecionada fica marcada no SQL.
- Acrescentar, editar e tirar pelas listas: coluna, comparação e parâmetro, valor fixo ou outra coluna. O parâmetro que não existe é criado junto.
- **Está no período**: cria as duas datas e inclui o último dia inteiro, com a escrita certa para cada banco. A hora que vier
  junto da data é descartada. Conferido em Oracle, PostgreSQL, Firebird, MariaDB e SQL Server, com o JasperReports 6.21.3.
- **E se o parâmetro vier vazio?** Uma simulação mostra o que filtra, o que fica fora de uso e o que falta preencher.
- **Desfazer** dentro da janela da consulta.
- O painel Dados lista as condições, e o mapa de dependências as mostra em português.

### Fórmulas em Java, lidas em português
- Em **Fórmulas** (F7), o quadro **O que ela faz, em português** traduz o código: *se {CNPJ} está preenchido: {CNPJ} no formato 00.000.000/0000-00; senão: …*. É só leitura, e o que ele não conhece fica só em Java, sem adivinhar.
- Funções novas em português: `telefone({FONE})`, com 10 ou 11 dígitos, e `chave_nfe({CHAVE})`, de quatro em quatro.

### Pelo Aprendiz
- **Entender o relatório**: *quais condições tem a consulta?*, *explica a fórmula MARGEM*, *quais fórmulas tem o relatório?*, *onde o campo VALOR é usado?* e *quais campos não são usados?*.
- **Criar**: *filtra por período pelo campo DATA* (cria a condição e os parâmetros, com confirmação) e `cria a fórmula: DOBRO = {VALOR} * 2` (confere antes de gravar).
- **Mudar fórmulas**: `muda a fórmula: DOBRO = {VALOR} * 3` mostra como era e como ficou.
- **Banco na frase**: *filtra por período pelo campo DATA no Oracle*.
- **Tirar condições**: *tira a condição do campo DATA* mostra o que saiu e qual parâmetro ficou sem uso.
- *abre as condições* (ou as tabelas, as fórmulas, as dependências) e *quais as novidades?*.
- O botão **Perguntar ao Aprendiz** também está nas janelas da consulta e das fórmulas. Com uma janela aberta que possa conflitar, o pedido é recusado com o motivo.

### Testes
- A leitura das fórmulas em Java, inclusive o que ela não pode adivinhar, e os pedidos novos do Aprendiz com as janelas abertas.
- Leitura, escrita e simulação das condições. Acrescentar, trocar e inverter são conferidos pela tabela verdade: nenhuma mudança altera o sentido do resto do `WHERE`.

## 0.22.0 — 2026-12-28

### Fórmulas (F7)
- **Janela de fórmulas** (*Dados › Fórmulas*): todas as fórmulas do relatório separadas pelo que fazem, como no Crystal Reports: o **filtro** que escolhe as linhas, os **valores** para mostrar, os **totais**, os **grupos** e o *imprimir quando*.
- **Fórmulas em português**: `se {VALOR} > 1000 então "Alto" senão "Normal"`, `{UF} em ("SP"; "RJ")`, `dias_entre({VENCIMENTO}; hoje())`. O editor traduz para o JasperReports e cuida dos campos vazios e da divisão por zero. A linha *Condição* monta comparações pelas listas. Quem prefere continua escrevendo em Java.
- **Validação enquanto se escreve**, com o erro explicado e o nome parecido sugerido (*Não achei o campo {VALR}. Você quis dizer {VALOR}?*).
- **Testar**: o próprio JasperReports, na versão escolhida, calcula a fórmula em cada linha dos dados de exemplo ou do CSV, antes de salvar.
- As fórmulas são gravadas na ordem em que precisam ser calculadas. Antes, uma variável que usava outra criada depois saía com o valor da linha anterior, sem aviso.

### Tabelas, campos e dependências
- **Tabelas e campos da consulta** (Ctrl+F7): acrescentar e tirar tabelas, colunas e condições do `SELECT`, mantendo os comentários e a formatação. O campo e a coluna na folha são criados junto.
- **Importar as tabelas do banco** de um CSV (com a consulta pronta para cinco bancos) ou de um `.sql` com os `CREATE TABLE`, para escolher na lista. O editor continua sem se conectar ao banco.
- **Mapa de dependências**: do que cada item depende e quem o usa, da tabela até a folha, e o que nada usa.
- **Tirar com segurança**: excluir um campo, parâmetro, fórmula, coluna ou tabela mostra antes o que sai junto e o que precisa de ajuste. Tudo volta com um Ctrl+Z.

### Melhorias
- O painel Dados separa as fórmulas dos totais e mostra o filtro do relatório.
- A prévia rápida (F5) aplica o filtro do relatório às linhas do CSV.
- A conferência (F8) avisa quando uma fórmula usa outra calculada depois, usa a si mesma por outro caminho, sai vazia no título ou quando o filtro usa um total.

### Testes
- 52 fórmulas calculadas pelo JasperReports 6.21.3 e 7.0.3 e comparadas com o valor esperado e com a prévia rápida; a edição do `SELECT`; o mapa e as remoções; as janelas novas.

## 0.21.0 — 2026-12-22

### Pelo Aprendiz (Ponte Jano)
- **Perguntas sobre o relatório aberto**: *qual o sql do relatório?* mostra a consulta inteira, com as quebras de linha e os comentários. *Quais são os campos?*, *os parâmetros?* e *as variáveis?* listam cada um com o tipo, o valor padrão ou a expressão; vale também para um só (*qual a expressão da variável V_TOTAL?*).
- *Descreve o relatório aberto* agora traz as margens, os sub-relatórios e a versão do JasperReports escolhida. O resumo da consulta pula os comentários, que antes podiam ocupar o espaço todo, e uma lista longa de campos é resumida.
- As perguntas não trazem mais o editor para a frente, por cima da resposta.
- As ações que só leem se declaram assim no manifesto (`"consulta": true`). Com o Aprendiz 2.27 ou mais novo, uma pergunta como *o relatório está em paisagem ou retrato?* é respondida, e não vira a ordem de mudar a página.

### Testes
- A consulta e as listas pedidas pela ponte, o recuo do SQL e o resumo sem comentários.

## 0.20.2 — 2026-12-21

### Novo
- **Registro de erros** (*Ajuda › Registro de erros*): os erros mostrados na tela e os inesperados ficam no arquivo `erros.log`, na pasta do usuário do JasperLivre, com os detalhes técnicos para anexar a um relato de problema. Fica só no computador, nunca é enviado. Passando de 1 MB, o registro recomeça e o anterior fica em `erros.log.1`.

### Segurança
- **Todo XML lido pelo editor passa pelas mesmas proteções.** A leitura do `fonts.xml` de uma extensão de fonte (.jar) e a dos trechos guardados do formato 7 não tinham todas elas: agora nenhum desses arquivos consegue incluir outros arquivos do computador, acessar a rede ou travar o editor com entidades que se multiplicam. Os `.jrxml` antigos, com o DOCTYPE do JasperReports 3, continuam abrindo, sem buscar o DTD na rede.

### Por dentro
- O `pom.xml` dizia 0.2.0; agora acompanha o arquivo `VERSAO`, e o `ferramentas/testar.sh` reprova se os dois forem diferentes.

### Testes
- Um `.jrxml` com entidades que se multiplicam, um `.jrxml` antigo com DOCTYPE, uma extensão de fonte que tenta ler outro arquivo e o registro de erros (conteúdo e limite de 1 MB).

## 0.20.1 — 2026-12-21

### Corrigido
- **F6 (prévia real) e F8 (conferir fórmulas)** não faziam nada depois de um clique na folha: as divisões da janela ficavam com essas teclas. O mesmo valia para **Ctrl+PageUp e Ctrl+PageDown** (trocar de aba), que rolavam a folha.
- **Delete, setas, Ctrl+A, Ctrl+C, Ctrl+X e Ctrl+V** agiam no campo de zoom, onde o cursor ficava ao abrir o programa, ou na área de mensagens, para onde ele ia depois do F5. Agora o cursor vai para a folha ao abrir, trocar de aba, ligar ou desligar a prévia e escolher o zoom.

## 0.20.0 — 2026-12-21

### Prévia da página (F5) mais fiel
- **Valores no lugar dos nomes dos campos**: as expressões são calculadas (trechos, condições, contas, formatos de número e data, variáveis e totais) com dados de exemplo, ou com o CSV e os parâmetros escolhidos na prévia real (F6).
- **"Imprimir quando" vale na prévia**, em seções e elementos: blocos condicionais (local de entrega e de retirada do DANFE, por exemplo) só aparecem quando a condição permite. Linhas marcadas para sumir quando vazias somem.
- **Textos girados** (canhoto do DANFE) aparecem girados, na prévia e no designer.
- **Imagens** com caminho calculado são carregadas. Quando não dá, aparece só um ícone, sem o X que cobria a página.
- **Bordas lado a lado**, com espessura, cor e traço de cada uma: antes, uma linha só embaixo virava uma caixa inteira. Linhas tracejadas saem tracejadas, e o espaço interno da caixa é respeitado.
- Os totais e o rodapé do grupo têm lugar garantido no fim da folha, e um aviso ao lado diz quando o conteúdo passa para a página seguinte.
- O texto ao lado da folha e a barra de status dizem que é um **esboço** e que o resultado real é o da F6.

### Corrigido
- **Acentos trocados em relatórios ISO-8859-1**: um `.jrxml` antigo, com essa codificação no cabeçalho, abria com "TÃ­tulo" no lugar de "Título" e seria gravado assim.
- **Gravação segura**: o relatório é gravado num arquivo temporário e só então substitui o anterior. Falta de espaço ou queda da rede no meio não deixa mais o `.jrxml` pela metade.
- **Sub-relatório em ISO-8859-1** era tratado como inexistente no desenho, na conferência, em *Compilar tudo* e na prévia real. Agora é lido, como já acontecia ao abrir o arquivo.
- **Sair com um erro na aba XML** podia fechar o programa sem perguntar sobre relatórios alterados em outras abas.
- **Chave de acesso de exemplo** tinha 45 dígitos; agora tem 44, com dígito verificador.

### Segurança e privacidade
- Os dados de exemplo usam CNPJ, telefone e CEP fictícios.
- As páginas e o PDF da prévia real, que podem ter dados do CSV, são apagados da pasta temporária ao gerar de novo, fechar a janela ou sair.
- Um `.jrxml` recebido de fora não consegue mais incluir outros arquivos do computador por entidades XML.

### Testes
- Relatório novo `testes/relatorios/danfe-paisagem.jrxml`, com dados fictícios: canhoto girado, blocos condicionais, linhas removidas e imagens calculadas.

## 0.19.0 — 2026-12-18

### Novo
- **Mais pedidos pelo Aprendiz** (Ponte Jano). Cada um se desfaz com um Ctrl+Z:
  - *agrupa o relatório por cidade*: cria o grupo, com o valor no cabeçalho, e avisa se a consulta não está ordenada por esse campo;
  - *adiciona o total de valor* (no fim do relatório) ou *o subtotal de valor por grupo* (no rodapé do grupo), abaixo da coluna do campo;
  - *numera as páginas*: *Página X de Y* no rodapé, com o total de páginas calculado no fim;
  - *muda o título para …* e *cria o parâmetro data_inicial do tipo data*;
  - *confere as fórmulas do relatório*: a conferência da tecla F8, resumida em português, sem compilar.
- Com o Aprendiz 2.25 e o addon *JasperLivre · dúvidas e uso* 2.0, as dúvidas sobre relatórios trazem um botão com o pedido pronto para o editor.

### Testes
- O teste de interface pede as ações novas à Ponte, como o Aprendiz faria, e grava o relatório montado em `build/testes/ponte-aprendiz.jrxml`, que a etapa 3 compila com cada versão do JasperReports.

## 0.18.0 — 2026-12-16

### Novo
- **Instalador do macOS** (`JasperLivre-…-macos-arm64.dmg`, para Macs com Apple Silicon), **experimental**.
  - Traz o Java, o editor e as versões do JasperReports. Abre os `.jrxml` em dois cliques, usa o menu na barra do sistema e os atalhos com Command (⌘).
  - O aplicativo não é assinado pela Apple: na primeira vez, abra pelo botão direito > Abrir (detalhes no README).
  - O `.dmg` abre direto, sem a janela de licença para aceitar.
  - O workflow de lançamento gera o `.dmg` num Mac, monta, confere arquivos, versão e associação do `.jrxml`, e compila um relatório com cada versão do JasperReports antes de publicar.
- No macOS, as versões do JasperReports importadas ficam em `~/Library/Application Support/JasperLivre`.

### Por dentro
- `Relatorio.java` (quase 3.000 linhas) foi dividido em seis camadas por assunto (`RelatorioBase`, `RelatorioDados`, `RelatorioCriacao`, `RelatorioTabelas`, `RelatorioGraficos` e `Relatorio`), e as ações da Ponte Jano saíram da `Janela` para `AcoesDaPonte`. Para quem usa, nada muda.
- O teste de interface passou a pedir à Ponte Jano, como o Aprendiz faria: criar um relatório, adicionar, descrever e remover um campo, e uma ação desconhecida.

## 0.17.0 — 2026-12-15

### Novo
- **Designer visual para o formato do JasperReports 7.** Um relatório no formato 7 (`<element kind="...">`) agora abre no designer, nos painéis e na conferência das fórmulas, como os do formato 6, e é gravado de volta no formato 7. Na memória, o editor trabalha com uma tradução para o formato 6. Ao gravar, mostrar a aba XML, compilar ou gerar a prévia, a tradução volta para o 7.
  - Textos, campos, imagens, linhas, retângulos, elipses, molduras, sub-relatórios, quebras, estilos, parâmetros, campos, variáveis, grupos e conjuntos de dados são editados normalmente.
  - Gráficos, tabelas, listas, tabelas cruzadas, códigos de barras e qualquer elemento com um detalhe que o editor ainda não conhece aparecem como caixas com o nome do tipo. Dá para movê-los e redimensioná-los, e o conteúdo é editado pela aba XML. Eles são gravados de volta sem perder nada.
  - Nesses relatórios, as ferramentas que criariam gráficos, tabelas, listas, tabelas cruzadas e códigos de barras ficam desligadas.
  - Se o relatório usar algo que o editor não conhece fora dos elementos (por exemplo, partes de um livro de relatórios), ele abre só pela aba XML, como antes, e a barra de status diz o que faltou.
- **Teste de ida e volta com relatórios reais**: os exemplos do próprio JasperReports (cerca de 140 do formato 6 e 136 do formato 7, das tags em `empacotar/exemplos-jasperreports.txt`) e os do projeto. Cada relatório é aberto, desenhado, gravado sem mexer, editado e desfeito. O teste confere que o XML gravado tem o mesmo conteúdo, que a comparação de versões não vê diferença, que o JasperReports chega ao mesmo relatório e que o gravado compila sempre que o original compila. No formato 7, confere também que o JasperReports 6 aceita a tradução. Dos 136 exemplos do formato 7, 134 abrem no designer. Os exemplos são LGPL e não entram no repositório: `ferramentas/baixar-exemplos-jasperreports.sh` os baixa do GitHub do JasperReports para `build/exemplos-jr/`, e a etapa 7 de `ferramentas/testar.sh` os usa.

## 0.16.0 — 2026-12-14

### Documentação
- **Guia de uso no GitHub** (`docs/guia-de-uso.md`): a mesma ajuda da tecla **F1**, para quem quer ler antes de instalar. É gerado da ajuda do programa por `ferramentas/gerar_guia.py`, e os testes reprovam se os dois ficarem diferentes.
- **Ajuda (F1) em ordem**: o índice e as seções estavam em ordens diferentes (*Campos, parâmetros, variáveis e expressões* aparecia depois de *Conferir fórmulas*, e só algumas seções tinham número). A seção foi para o lugar do índice e os números saíram dos títulos.
- Homologação manual: lista de **relatórios reais** para imprimir pelo sistema a cada versão (DANFE em retrato e paisagem, sub-relatórios encadeados, grupos e totais, códigos de barras, relatório de versão antiga).

## 0.15.2 — 2026-12-07

### Segurança
- **Instalar o Aprendiz** (alertas do CodeQL): o instalador baixado é gravado com um nome fixo, escolhido pelo editor, e não com o nome que vem da resposta do GitHub; é esse nome que entra no comando que abre o instalador. E o download só é aceito da página de versões do próprio Aprendiz (`github.com/Jano-Projects/aprendiz-dev/releases/download/`). O SHA-256 continua conferido antes.

## 0.15.1 — 2026-12-07

### Corrigido
- **Configurar página não abria.** O diálogo (Relatório → Configurar página e o botão do painel de propriedades) falhava ao montar os campos de medida, e nada aparecia.
- **Medidas digitadas à mão** passam a valer como estão:
  - o valor digitado conta mesmo sem Enter ao clicar em Aplicar;
  - 297 × 210 mm com "Retrato" marcado não vira mais 210 × 297: a orientação e o nome do papel acompanham as medidas digitadas;
  - margens que não deixam espaço na página são recusadas com um aviso, em vez de gerar um relatório que não compila.
- Num relatório do formato 7, Configurar página explica que a página se muda pela aba XML, em vez de não fazer nada.
- O teste de interface passa a abrir o diálogo de página e conferir as medidas digitadas.

## 0.15.0 — 2026-12-04

### Feedback das tarefas demoradas
- Uma **barra girando na linha de status** mostra que o editor está trabalhando, com o texto da tarefa, até ela terminar: compilar, compilar tudo, recuperar o .jrxml de um .jasper (que tenta cada versão do JasperReports), comparar com um .jasper, conferir as fórmulas, compilar a pedido do Aprendiz e instalar o Aprendiz. Antes, só o texto aparecia e sumia em 8 segundos, mesmo com a tarefa ainda rodando.
- A **prévia real** também mostra a barra enquanto o JasperReports gera as páginas.
- **Importar uma versão do JasperReports** (Compilar → Gerenciar versões) não trava mais a janela: a cópia das bibliotecas roda em segundo plano, com a barra girando e os botões desabilitados até terminar.

## 0.14.0 — 2026-12-04

### Perguntar ao Aprendiz
- **Instalar o Aprendiz pelo próprio editor.** Na primeira abertura sem o Aprendiz, o editor explica o que ele faz e oferece **Instalar o Aprendiz** (uma vez só; depois, pelo botão **Perguntar ao Aprendiz**). O JasperLivre baixa da página de versões do Aprendiz o instalador do sistema (.msi no Windows, .deb no Debian/Ubuntu, .rpm no Fedora), confere o SHA-256 publicado e abre o instalador oficial: no Windows, o Windows Installer pede o administrador; no Linux, o sistema pede a senha. Sem internet ou em outro sistema, a janela oferece a página para baixar.

## 0.13.1 — 2026-12-04

### Perguntar ao Aprendiz
- Dúvidas sobre compilação não são mais lidas como o pedido de compilar. *Deu field not found ao compilar* e *o sistema não abre o jasper que gerei* iam para a ação **compilar** (que pedia confirmação). Agora vão para as respostas, e o pedido de compilar é reconhecido por *compila*, *compile*, *gera o jasper* e *salva e compila*.
- Com o Aprendiz 2.13, o addon **JasperLivre · dúvidas e uso**, da loja oficial, é oferecido ao abrir o assistente pelo editor e tem prioridade nas respostas.

## 0.13.0 — 2026-12-04

### Perguntar ao Aprendiz
- **O Aprendiz edita o relatório aberto**:
  - *adiciona o campo valor decimal* cria o campo e a coluna na tabela, copiando a fonte, a borda e o alinhamento da primeira coluna; número e data já vêm com o formato brasileiro (`#,##0.00`, `dd/MM/yyyy`). Quando a nova coluna não cabe, as colunas são estreitadas para caber na largura da página.
  - *remove o campo cidade* apaga o campo, a coluna do detalhe e o título dela (pede confirmação).
  - *usa esta consulta: select nome, valor from vendas* troca a consulta SQL (pede confirmação) e avisa as colunas do SELECT que ainda não têm campo.
- Tudo pode ser desfeito com Ctrl+Z, como uma edição feita à mão.
- Com o Aprendiz 2.12, o texto depois de dois-pontos vai exatamente como foi escrito, então a consulta mantém vírgulas, aspas e `*`.

## 0.12.0 — 2026-12-04

### Perguntar ao Aprendiz
- **O Aprendiz responde sobre o relatório aberto**: *quais campos tem esse relatório?* mostra a página, a consulta SQL, os campos com os tipos, os parâmetros, os grupos e o resultado da última compilação.
- **E explica um erro de compilação**: *por que a compilação falhou?* traz as mensagens do compilador e, nos erros comuns (campo inexistente, tipo errado, biblioteca faltando, XML inválido, nome repetido), a causa mais provável em português. O editor passa a guardar o resultado da última compilação, do menu ou do Aprendiz.
- Com o Aprendiz 2.11, *o que posso pedir aqui?* lista as cinco ações, e as sugestões clicáveis aparecem acima da caixa de mensagem.

## 0.11.2 — 2026-12-04

### Perguntar ao Aprendiz
- O botão **Perguntar ao Aprendiz** fica sempre visível no canto direito da barra, e também entrou no menu *Ajuda*. Antes ele sumia quando o Aprendiz não era encontrado, sem dizer por quê. Agora, sem o Aprendiz, ele explica o que é, mostra onde procurou e abre a página para baixar.
- Com o Aprendiz 2.10.4 ou mais novo, o instalador dele avisa a máquina inteira: o botão funciona para todos os usuários do computador, mesmo quando quem instalou foi outra conta (a da TI, por exemplo).

## 0.11.1 — 2026-12-03

A 0.11.0 não chegou a ser publicada: a homologação do lançamento pegou o defeito abaixo antes da release.

### Corrigido
- **Os instaladores da 0.11.0 não abriam o editor.** O Java embutido não levava o módulo `jdk.httpserver`, que o canal da Ponte Jano usa, e a falta dele derrubava o programa inteiro, sem mensagem. O módulo entrou no Java dos instaladores e o canal ficou isolado numa classe própria: se um dia o módulo faltar de novo, o editor abre normalmente, só sem a ponte.

### Perguntar ao Aprendiz
- As ações da ponte declaram as palavras que as identificam (relatório; paisagem ou retrato; compilar ou jasper). Com o Aprendiz 2.10.2 ou mais novo, uma dúvida parecida com um comando não é mais executada como comando: vai para a base de conhecimento.

## 0.11.0 — 2026-12-03

### Perguntar ao Aprendiz (Ponte Jano)
- Com o [Aprendiz](https://github.com/Jano-Projects/aprendiz-dev) 2.10 ou mais novo instalado, a barra ganha o botão **Perguntar ao Aprendiz**, que abre o assistente ao lado. Ele executa os pedidos no editor, como você faria pelos menus, sem internet.
- **Criar um relatório conversando**: *cria um relatório novo com grupos em paisagem*. O Aprendiz pergunta o título e os campos, e o relatório sai do mesmo assistente do *Arquivo → Novo…* (tipos deduzidos pelo nome, totais nos decimais), numa aba nova. Com grupos, ele oferece os campos para escolher por qual separar.
- **Trocar a orientação** do relatório aberto (*põe em paisagem*).
- **Salvar e compilar** (*compila o relatório*), com confirmação antes. Um relatório novo vai para a pasta `JasperLivre` do usuário. Se a compilação falhar, as últimas mensagens do compilador voltam para o Aprendiz.
- O editor grava o manifesto da ponte e abre um canal só em `127.0.0.1`, com token renovado a cada abertura e guardado num arquivo que só o usuário lê. A ajuda ganhou a seção *Perguntar ao Aprendiz*.

## 0.10.0 — 2026-12-02

### Vários relatórios em abas
- Cada relatório aberto ganha uma **aba** acima do designer. O **sub-relatório abre numa aba da mesma janela** (antes, numa janela nova).
- Abrir um arquivo que já está aberto volta para a aba dele; **•** marca alterações não salvas; **×**, **Ctrl+W** ou o botão do meio fecham a aba, perguntando antes de descartar; **Ctrl+PageDown/PageUp** trocam de aba; arrastar vários arquivos abre todos.
- Cada aba lembra a versão do JasperReports escolhida; ao sair, o programa pergunta por cada aba com alterações.

### Relatório novo: modelos e assistente
- **Arquivo → Novo…** (Ctrl+N) abre o assistente: **lista**, **lista com grupos** (subtotal por grupo e total geral), **etiquetas** (várias por linha), **ficha** (um registro por página) ou **em branco**; papel (A4, Carta, Ofício, A5), retrato ou paisagem e título.
- **Ler campos do SELECT**: os campos vêm com título legível e tipo deduzido pelo nome (valor/total → Decimal, data → Data, qtd/número → Inteiro); escolha quais usar e quais têm total.
- O relatório gerado usa DejaVu Sans (funciona no PDF em qualquer computador), formatos de número e data, "Emitido em" e "Página X de Y".
- **Arquivo → Salvar como modelo…**: guarda o relatório como modelo seu (★ no assistente), em `.jasperlivre/modelos`.

### Fontes no PDF
- **Relatório → Fontes…**: as fontes que o relatório usa, quantos textos usam cada uma e como ela sai no PDF (sempre funciona, extensão instalada nesta versão, só na tela ou não instalada).
- **Trocar por…**: troca uma fonte por outra no relatório inteiro, inclusive nos estilos e nos textos sem fonte definida.
- **Criar extensão de fonte…**: a partir dos arquivos .ttf/.otf (normal, negrito, itálico), gera o .jar que o JasperReports usa, com a fonte embutida no PDF (Identity-H), e instala nas versões do JasperReports do JasperLivre. Basta copiar o .jar para a pasta do JasperReports do sistema.
- A conferência deixa de avisar sobre fontes que têm extensão na versão escolhida.

### Testes
- Os cinco modelos são gerados a partir de um SELECT, conferidos, compilados com o JasperReports e gerados na prévia real.
- Trocar fonte; extensão de fonte criada, reconhecida e usada (fonte embutida no PDF).
- Teste da interface: sub-relatório numa aba, voltar ao principal, abrir de novo sem duplicar, fechar a aba, assistente de relatório novo e diálogo de fontes.

## 0.9.0 — 2026-12-02

### Tabela cruzada (crosstab)
- Nova ferramenta **Tabela cruzada**: uma linha para cada valor de um campo, uma coluna para cada valor de outro e, em cada célula, o valor somado ou contado, com totais. Ao criar, já vem com um campo de texto nas linhas, uma data (ou outro campo) nas colunas e um valor somado.
- Propriedades: dados (do relatório ou de um conjunto), **agrupar linhas e colunas por** (o tipo acompanha o campo; datas saem como `dd/MM/aaaa`), **total embaixo e à direita**, **valor e cálculo** (soma, contagem, média, maior, menor, contagem de diferentes) e o **tamanho das células e dos cabeçalhos**.
- Desenhada na folha célula por célula; os textos das células podem ser selecionados para mudar fonte, formato e alinhamento.
- **Conferência**: as células enxergam só as variáveis da tabela cruzada (um por grupo, os valores e os totais `VALOR_GRUPO_ALL`) e os parâmetros dela — antes, toda tabela cruzada aparecia com erros falsos. Grupos e valores são conferidos no conjunto de dados certo, com o tipo declarado. Regras do JasperReports: elemento maior que a célula, gráfico ou tabela cruzada dentro de célula, "avaliar no fim" dentro de célula, tabela sem grupo ou sem valor.

### Sub-relatórios integrados
- A caixa do sub-relatório mostra **o desenho dele**, lido do `.jrxml` na mesma pasta.
- Propriedades: os parâmetros passados mostram os que **o sub-relatório não tem** (⚠) e os que **não recebem valor**; **+ Parâmetro** oferece os parâmetros do sub-relatório e já sugere o campo ou parâmetro de mesmo nome; **Passar os de mesmo nome** faz isso para todos.
- **Valores devolvidos**: uma variável do sub-relatório copiada para uma variável daqui (ex.: total dos itens no rodapé). Renomear a variável que recebe atualiza a ligação.
- **Criar o .jrxml…**: quando o arquivo do sub-relatório ainda não existe, cria na mesma pasta, na largura da caixa e com os parâmetros que ela passa (com o tipo do campo ou parâmetro).
- **Prévia real**: o sub-relatório que ainda não foi compilado, ou que mudou depois do `.jasper`, é compilado na hora (só para a prévia, com aviso); sub-relatórios com conexão recebem linhas de exemplo.
- **Conferência**: sub-relatório não encontrado na pasta, parâmetro passado que ele não tem, parâmetro dele sem valor, valor devolvido de variável que não existe (ou para variável que não existe aqui), consulta SQL sem a conexão passada.

### Testes
- Tabela cruzada: criar, conferir (sem erros falsos e com o erro de campo dentro da célula), totais, cálculo, tamanho, compilação, prévia real e o mesmo erro de célula recusado pelo JasperReports.
- Sub-relatórios: leitura do `.jrxml`, parâmetros e valores devolvidos na conferência, criação do `.jrxml` novo (compilado com o JasperReports) e prévia com o sub-relatório compilado na hora.
- Teste da interface com a tabela cruzada e com as propriedades do sub-relatório.

## 0.8.0 — 2026-12-02

### Tabelas
- Nova ferramenta **Tabela** na paleta: colunas com título, linhas vindas de um conjunto de dados e totais no rodapé. Ao criar, já vem uma coluna por campo do conjunto (números alinhados à direita, valores com `#,##0.00`).
- Propriedades da tabela: conjunto de dados, de onde vêm as linhas, parâmetros passados e valores devolvidos (como na lista); para cada coluna, **título, conteúdo (com o assistente *fx*), largura, total, mover e remover**; **+ Coluna** a partir de um campo ou de uma expressão.
- **Linhas da tabela**: ligar ou desligar o cabeçalho da tabela, o cabeçalho das colunas, o rodapé das colunas e o rodapé da tabela, e a altura de cada uma.
- **Total da coluna**: cria a variável de soma no conjunto e o campo no rodapé das colunas.
- As células são editáveis na folha: clique no texto de uma célula para mudar fonte, formato e alinhamento; crie ou arraste elementos para dentro delas. A célula cresce para caber o conteúdo e **a linha inteira acompanha** (o JasperReports exige a mesma altura em todas as células de uma linha). Redimensionar a caixa da tabela redistribui as colunas.
- Tabelas com grupos de colunas aparecem na folha e são conferidas, mas a estrutura delas é editada na aba XML.

### Gráficos
- Nova ferramenta **Gráfico**: **pizza, barras, barras empilhadas, linhas e área**, desenhados na folha com o tipo escolhido. Antes, gráficos existentes nem apareciam no designer.
- Propriedades: **tipo** (a troca mantém título, posição e dados), **título**, **categoria** (ou fatias), **série**, **valor**, **legenda** e **quando desenhar** (na hora, no fim do relatório, da página ou de um grupo).
- **Dados do gráfico**: os do relatório ou um conjunto de dados, com parâmetros passados.
- O gráfico novo já vem com um campo de texto como categoria e um valor numérico; num rodapé de grupo, soma o grupo; no título ou num cabeçalho, é desenhado no fim do relatório.

### Conferência
- Expressões de gráficos conferidas com o tipo certo: valor precisa ser número, categoria e série precisam ser comparáveis; o erro aponta o gráfico.
- Regras de tabela do JasperReports: elemento que passa da altura da célula ou da largura da coluna, células de uma linha com alturas diferentes, tabela sem colunas.

### Prévia real
- Tabelas e gráficos com conjunto de dados próprio recebem 3 linhas de exemplo; gráficos com os dados do relatório usam os dados da prévia (exemplo ou CSV).

### Testes
- Testes do modelo para tabelas (colunas, linhas, totais, alturas, redimensionar) e gráficos (criar, trocar o tipo, conjunto de dados, conferência); o relatório com tabela e gráficos é compilado, conferido e gerado na prévia real.
- O JasperReports recusa o elemento fora da célula da tabela, como a conferência.
- Teste da interface com a tabela e os cinco tipos de gráfico.

## 0.7.0 — 2026-12-02

### Listas e conjuntos de dados
- Nova ferramenta **Lista** na paleta: repete o que está dentro dela para cada linha de um **conjunto de dados** (subDataset), como as duplicatas ou as observações de uma nota, sem sub-relatório.
- Painel Dados → **Conjuntos de dados**: criar, renomear e excluir conjuntos; editar a **consulta** (SQL ou PL/SQL), **criar campos a partir do SELECT** (e os parâmetros usados nele) e editar campos, parâmetros e variáveis do conjunto.
- Propriedades da lista: conjunto de dados (ou um novo), **de onde vêm as linhas** (consulta com a conexão do relatório, expressão ou nenhuma), **parâmetros passados**, **valores devolvidos** a variáveis do relatório, tamanho de cada item e repetição na horizontal.
- Elementos podem ser criados, arrastados e colados **dentro** da lista; a lista aparece na Estrutura e no designer com o nome do conjunto.
- Expressões dentro da lista usam o conjunto certo: o assistente (fx) mostra os campos do conjunto e confere a expressão com eles; um campo novo criado dentro da lista já vem com um campo do conjunto.
- **Renomear** campo, parâmetro ou variável de um conjunto troca só as expressões daquele conjunto (o DANFE tem campos com o mesmo nome no principal e nos conjuntos) e atualiza os parâmetros passados e os valores devolvidos. Renomear o conjunto atualiza as listas que o usam.
- **Prévia real**: listas com consulta própria mostram 3 linhas de exemplo (não há banco na prévia).

### Conferência: regras de layout e de consulta do JasperReports
- Os erros que o JasperReports só mostra ao compilar aparecem antes, na conferência (F8), com clique para o elemento: elemento que passa do fim da seção, da largura da moldura ou da altura/largura do item da lista; largura negativa; seções que não cabem na altura da página; parâmetro usado na consulta (`$P{...}`) e não declarado.
- Avisos do que compila mas sai errado: elemento fora do papel, texto fixo que não cabe na caixa (medido com a fonte), seção de detalhe ou grupo maior que a página, textos sobrepostos.
- Dica para fontes que não vêm com o JasperReports (no PDF só saem iguais se o computador tiver a extensão da fonte; as DejaVu sempre funcionam).

### Testes
- Testes do modelo para listas, conjuntos e renomeação por conjunto; o relatório com lista é compilado, conferido e gerado na prévia real com o JasperReports.
- O JasperReports recusa os mesmos erros de layout que a conferência aponta (seção, moldura, item da lista e parâmetro da consulta).
- Teste da interface com a lista (propriedades, estrutura e conjuntos de dados).

## 0.6.0 — 2026-12-01

### Prévia real (F6)
- O relatório é **preenchido e desenhado pelo próprio JasperReports**, com a versão escolhida, e as páginas aparecem numa janela com zoom e navegação. **Salvar PDF** e **Abrir PDF**.
- **Sem banco de dados**: os dados vêm de um **CSV** (exportado do SQL Developer, DBeaver ou Excel: separador `;` ou `,`, com ou sem aspas, UTF-8 ou Windows-1252, números `1.234,56` ou `1234.56`, datas `dd/MM/aaaa` ou ISO) ou são **dados de exemplo** coerentes com o nome e o tipo de cada campo (CNPJ, CPF, CEP, chave de acesso, UF, valores, datas).
- **CSV modelo**: gera a planilha com uma coluna por campo, para preencher.
- **Parâmetros** da prévia (pasta dos sub-relatórios preenchida sozinha), lembrados por relatório.
- Sub-relatório ou imagem que não é encontrado não interrompe a prévia: fica em branco (ou vira um ícone), com um aviso dizendo qual. O arquivo do usuário não muda.
- Avisa quando uma fonte do relatório não está instalada e explica os erros comuns (`substring` em texto curto, valor nulo, arquivo não encontrado, erro nas fórmulas).
- Os instaladores passam a trazer as **fontes DejaVu** do JasperReports (`jasperreports-fonts`), para o PDF sair igual em qualquer computador.
- Os instaladores passam a trazer também o **barcode4j**, que o JasperReports usa ao gerar os componentes `Code128`, `QRCode` e afins (a chave de acesso do DANFE, por exemplo). A compilação não precisava dele; a geração precisa. Na prévia, esses códigos são desenhados como imagem (o padrão do JasperReports, SVG, exigiria também o Batik).
- Quando falta uma biblioteca na versão do JasperReports, a prévia diz qual.

### Comparar versões
- **Arquivo → Comparar com…**: compara o relatório aberto com outra versão (`.jrxml`, ou `.jasper`, recuperado na hora) **pelo conteúdo**: a ordem dos atributos, a indentação e os metadados do Jaspersoft Studio não contam.
- Mostra o que foi **adicionado, removido, alterado ou movido**: opções do relatório, consulta SQL (linhas que mudaram), campos, parâmetros, variáveis, grupos, estilos, conjuntos de dados, seções e elementos, com **antes e depois** de cada propriedade, com nomes em português.
- **Ir para o elemento** e **Salvar relatório HTML** (para anexar à homologação).
- Elementos são reconhecidos pelo `uuid`; sem ele, pelo tipo e pelo conteúdo, mesmo quando mudam de seção. Elementos criados, duplicados e colados no JasperLivre passam a ter `uuid`.
- Novo modo `--comparar antes.jrxml depois.jrxml [relatorio.html]`.

### Testes
- Testes da leitura de CSV, conversão de tipos, dados de exemplo e da comparação.
- Nova etapa: prévia real com cada versão do JasperReports (exemplo e CSV, código de barras, QR Code, grupos, estilos, subDataset).
- Teste da interface com a prévia real e a janela de comparação.

## 0.5.1 — 2026-12-01

### Correções na conferência das fórmulas
- Expressões de **subDatasets** (listas e tabelas com conjunto de dados próprio, como o logotipo e as casas decimais do DANFE) passam a ser conferidas com os campos, parâmetros e variáveis do próprio conjunto. Antes, apareciam como "campo não existe".
- Variáveis com cálculo **System** (preenchidas por sub-relatório ou lista, sem expressão) não são mais apontadas como erro.
- Referências a classes do JasperReports sem uma versão escolhida viram uma dica, não um erro.
- "A função TRIM não pôde ser conferida" aparece uma vez só, e não em cada uso.
- Variáveis não geram mais o aviso de valor nulo (costumam ser montadas para nunca vir nulas).
- Novo relatório de teste com subDataset, lista e variável System, compilado e conferido em cada versão do JasperReports.

## 0.5.0 — 2026-12-01

### Conferência das fórmulas
- **Conferir fórmulas (F8)**: todas as expressões do relatório são compiladas pelo compilador Java embutido, com os campos, parâmetros e variáveis nos tipos declarados, como o JasperReports faz. Os erros aparecem em português, com o trecho marcado e o lugar exato, e **um clique na mensagem leva ao elemento**. Exemplos: `BigDecimal` com `*` (indica `multiply`), condição de "imprimir quando" que não é verdadeiro/falso, código de barras com número em vez de texto, campo que não existe, parêntese aberto.
- Armadilhas que compilam mas saem erradas na impressão: texto comparado com `==`, método ou conta com campo que pode vir nulo (NullPointerException), "null" escrito no texto, divisão inteira, `BigDecimal.divide` sem arredondamento, formato de número num texto, total no título sem "avaliar no fim", "Página X de Y" num campo só, variável de soma com tipo não numérico, campo que não está no SELECT.
- Quando a compilação falha, a conferência roda sozinha para apontar o elemento com problema.
- O **assistente de expressões** confere enquanto você escreve, mostra o tipo do resultado e sabe o tipo esperado em cada lugar.
- Com uma versão do JasperReports instalada, funções como `TRIM` e `IF` também são conferidas.
- Novo modo `--conferir relatorio.jrxml [versão]`, sem abrir a janela.

### Variáveis, grupos, parâmetros e estilos
- **Variáveis**: criar e editar soma, contagem, média, menor, maior…, com o momento em que voltam a zero (relatório, página ou grupo).
- **Grupos**: criar (com subtotal pronto no rodapé, se quiser), editar a expressão, nova página por grupo, repetir o cabeçalho, reiniciar a numeração, manter junto, mudar a ordem e excluir.
- **Campos e parâmetros**: editar o tipo e a descrição; parâmetro com valor padrão e opção de pedir ao usuário. **Renomear atualiza todas as expressões** (e a consulta SQL).
- **Estilos**: criar e editar (fonte, cores, alinhamento, formato, estilo padrão, herança) e aplicar a um ou vários elementos. O designer desenha com o estilo.

### Impressão
- Em cada elemento: **posição** (desce junto com o que estica acima, ou presa à base), **altura** (acompanha o mais alto ou a seção), remover o espaço quando vazio e não repetir valores iguais.
- Em campos: **texto maior que a caixa** (cortar, esticar ou diminuir a fonte) e **avaliar** agora, no fim do relatório, da página ou do grupo (para "Página X de Y" e totais no topo).
- No relatório: o que fazer **sem dados**, título e resumo em páginas separadas, rodapé da coluna flutuante, sem paginação, **colunas** (etiquetas) e imports Java.

### Designer
- Aba **Estrutura** ao lado de Dados: todas as seções e elementos, com busca, sincronizada com a seleção, para achar elementos escondidos ou minúsculos.
- **Guias de alinhamento** ao arrastar (Alt desliga) e **trazer para a frente / mandar para o fundo** (Ctrl+] e Ctrl+[).
- Botões das caixas de diálogo em português em qualquer sistema.

### Testes
- Testes de variáveis, grupos, estilos, renomear, opções de impressão e da conferência (erros e armadilhas). O relatório com os recursos novos é compilado de verdade com cada versão do JasperReports.
- Nova etapa: todo relatório que o JasperReports compila não pode ter erro na conferência do editor (sem falsos alarmes, inclusive com `TRIM` e `IF`).
- Teste da interface com a aba Estrutura, as propriedades novas e a conferência clicável.

## 0.4.0 — 2026-12-01

### Elementos novos
- **Imagem, elipse e moldura** (frame). A imagem mostra o arquivo de verdade quando a expressão é um caminho entre aspas (relativo à pasta do relatório), com escala, alinhamento e expressão editáveis. Elementos soltos dentro de uma moldura passam a pertencer a ela.
- **Código de barras e QR Code** (componentes do JasperReports): Code128, EAN-13, Code39, Interleaved 2 of 5 e outros, com texto opcional; QR Code com nível de correção de erro.
- **Sub-relatório e quebra de página** criados direto pela paleta, com botões para adicionar e remover parâmetros do sub-relatório.
- Nova **paleta de ferramentas** vertical, ao lado da folha.

### Expressões
- **Assistente de expressões** (botão *fx* e dois cliques nos campos): campos, parâmetros e variáveis do relatório, funções prontas agrupadas (texto, lógica, números, datas, máscaras de CNPJ, CPF, CEP, telefone e chave da NF-e) e o botão *Conferir*, que aponta parênteses e aspas sem par e campos, parâmetros ou variáveis que não existem.
- **"Imprimir quando"** (printWhenExpression) em qualquer elemento.

### Formatação
- **Texto com marcação**: HTML, styled e RTF (`markup`), desenhados no designer como ficarão na impressão (negrito, itálico, quebra de linha, cores).
- **Formatos prontos** para campos (moeda, porcentagem, datas, horas, números com casas), com descrição de cada um, além de fonte, tachado e espessura de linha.
- **Seleção múltipla** (Ctrl/Shift+clique ou arrastando uma área): mover juntos, **alinhar** (esquerda, centro, direita, topo, meio, base), igualar largura/altura/tamanho e distribuir, pelo menu **Formatar**, pela barra de ferramentas ou por Ctrl+Shift+setas. O último elemento selecionado é a referência.
- **Copiar, recortar e colar** elementos (Ctrl+C/X/V), inclusive entre relatórios: os campos e parâmetros usados vão junto e são criados no destino quando faltam.

### Arquivos
- **Recuperar o .jrxml de um .jasper** (Arquivo → Recuperar .jrxml de um .jasper, ou abrindo um `.jasper`): tenta cada versão do JasperReports instalada até uma conseguir ler o arquivo. Sub-relatórios que só têm o `.jasper` podem ser recuperados na hora.
- **Compilar tudo** (Ctrl+F9): compila o relatório e todos os sub-relatórios `.jrxml` encontrados, recursivamente.
- **Busca no XML** (Ctrl+F, F3 para o próximo) com substituir todos.

### Aparência
- **Visual moderno com FlatLaf**, com **tema claro e escuro** (Exibir → Tema, ou o botão da lua na barra). Ícones, réguas e folha acompanham o tema. Sem o FlatLaf, o programa volta ao visual anterior.
- **Zoom com Ctrl+roda do mouse.**

### Instaladores
- Vão junto o FlatLaf 3.8 (Apache 2.0) e, em cada versão do JasperReports, as bibliotecas de código de barras e QR Code (barbecue 1.5-beta1, BSD; ZXing 3.5.3, Apache 2.0). A homologação confere o FlatLaf instalado.

### Testes
- Testes dos elementos novos, molduras, alinhamento, marcação, "imprimir quando", copiar e colar entre relatórios e conferência de expressões; um relatório com todos os elementos novos é compilado de verdade com cada versão do JasperReports, e um `.jasper` é recuperado e recompilado.
- Teste da interface com FlatLaf, elementos novos, seleção múltipla e troca de tema.

## 0.3.2 — 2026-11-30

### Correções
- **Relatórios com funções do Jaspersoft Studio não compilavam** (`The method TRIM(String) is undefined`). Funções como `TRIM`, `IF`, `LEN` e `DATE` ficam numa biblioteca à parte, a `jasperreports-functions`, que agora vai junto com cada versão do JasperReports nos instaladores.
- **Uma versão importada sumia quando o instalador já trazia o mesmo número** (por exemplo, a 6.21.3 importada da pasta do sistema). Agora as duas aparecem na lista, e a importada é a preferida ao abrir um relatório daquela versão, porque tem exatamente as bibliotecas do sistema que imprime.

### Testes
- Relatório de teste com `TRIM` e `IF` (`testes/relatorios/funcoes.jrxml`), compilado de verdade com cada versão do JasperReports.

## 0.3.1 — 2026-11-30

### Correções
- **Windows: compilar falhava com `InvalidPathException: Illegal char <*>`.** O classpath da compilação (`pasta\*`, todos os jars da versão) era montado como caminho de arquivo, e o Windows não aceita `*` em caminhos. Agora é montado como texto. No Linux funcionava, e a homologação do Windows chamava o Java direto, sem passar por esse código.

### Testes
- Novo modo `--compilar-arquivo entrada.jrxml saida.jasper [versão]`, que compila pelo **mesmo código do botão Compilar**. Os testes e a homologação (Windows, Debian, Ubuntu e Fedora) passam a usá-lo, com o programa instalado.

## 0.3.0 — 2026-11-30

### Sub-relatórios
- **A caixa do sub-relatório mostra o arquivo que ele usa** (ex.: *Sub-relatório · pedido-itens.jasper*), tirado da expressão do `.jasper`.
- **Lista de sub-relatórios** no painel Dados, com todos os sub-relatórios do arquivo, inclusive os que estão dentro de molduras e grupos.
- **Propriedades do sub-relatório**: o arquivo usado, a expressão (editável), de onde vêm os dados (conexão ou fonte de dados) e os parâmetros passados pelo relatório principal.
- **Abrir o sub-relatório**: dois cliques na caixa ou na lista, ou o botão *Abrir sub-relatório*, abrem o `.jrxml` dele **numa janela nova**, com o relatório principal ainda aberto. O programa procura o arquivo na pasta do relatório principal pelo nome do `.jasper` e pergunta onde ele está, se não achar. Fechar uma janela só encerra o programa quando ela é a última.

### Testes
- Relatório de exemplo com sub-relatório (`testes/relatorios/pedido-com-itens.jrxml` e `pedido-itens.jrxml`), compilados de verdade com cada versão do JasperReports, e testes do nome do arquivo, dos parâmetros, da origem dos dados e da abertura numa janela nova.

## 0.2.2 — 2026-11-30

### Correções
- **Windows: "GetMessage() failed. System error [1400]" ao abrir o programa.** O erro vinha do lançador gerado pelo `jpackage`: desde o JDK 21 ele se reinicia e deixa o processo pai esperando numa janela oculta, cujo identificador às vezes fica inválido. O instalador do Windows agora é gerado com o JDK 25 e com `win.norestart=true`, que inicia o Java no mesmo processo. A homologação confere a opção dentro do aplicativo.

## 0.2.1 — 2026-11-30

### Correções
- **O `.deb` e o `.rpm` não instalavam em máquinas sem a pasta de menus de um desktop** (servidores, WSL, instalações mínimas): o script de pós-instalação gerado pelo `jpackage` parava em `xdg-desktop-menu: No writable system menu directory found` e derrubava a instalação inteira. Agora os pacotes têm scripts próprios (`empacotar/linux/`): o atalho é instalado de qualquer jeito, e a homologação instala em contêineres sem essas pastas.
- **Criar campos a partir do SELECT** parava no primeiro `FROM`: com uma subconsulta na lista de colunas (`(select max(x) from t) maior`), só a primeira coluna era encontrada. Agora o `FROM` principal é procurado fora dos parênteses.
- **Mensagens da compilação com acento**: a saída do compilador chegava com `?` no lugar de letras acentuadas em sistemas que não usam UTF-8 por padrão.

### Repositório
- Estrutura no padrão do Projeto Jano: `empacotar/` (instaladores), `ferramentas/` (compilar, baixar o JasperReports, testar, notas da versão, configurar o GitHub), `testes/` e `docs/`.
- A versão do programa vem do arquivo `VERSAO`, e o `--versao` mostra a versão instalada.
- **Testes automáticos** a cada envio: modelo do relatório (ler, editar, desfazer e gravar), interface aberta numa tela virtual, e **compilação real** dos relatórios de exemplo e dos gerados pelos testes com cada versão do JasperReports incluída nos instaladores.
- **Homologação antes de publicar**: os pacotes são instalados em Debian, Ubuntu e Fedora limpos, que compilam um relatório com o Java e as bibliotecas instaladas e depois desinstalam o programa. No Windows, o aplicativo do instalador é conferido e compila o mesmo relatório. A página de Releases traz as notas desta lista e o `SHA256SUMS.txt`.
- README, documentação (arquitetura, desenvolvimento e homologação), capturas de tela, modelos de issue e de pull request, política de segurança, como contribuir, código de conduta e atualização mensal das *actions* pelo Dependabot.

## 0.2.0 — 2026-11-30

Primeira versão pública.

### O editor
- **Designer no formato da página**: a folha no tamanho real (A4, A3, A5, Carta, Ofício ou personalizado), em retrato ou paisagem, com margens, réguas em centímetros e as seções empilhadas como no Crystal Reports, inclusive cabeçalhos e rodapés de grupo.
- **Prévia da página**: título, cabeçalhos, o detalhe repetido até encher a folha e o rodapé no fim, com dados fictícios.
- **Elementos**: texto fixo, campo (expressão), linha e retângulo. Arrastar, redimensionar pelas alças, mover entre seções e ajustar com as setas. A seção cresce sozinha quando um elemento passa do limite.
- **Propriedades**: fonte, estilo, alinhamento, cores, fundo, borda, formato de números e datas, "esticar se não couber" e "em branco quando nulo".
- **Dados**: consulta SQL, campos, parâmetros e variáveis. Dois cliques num campo criam a coluna no detalhe e o título no cabeçalho.
- **Aba XML** sincronizada com o designer, com números de linha.
- **Compilar** com a versão escolhida do JasperReports, numa JVM separada. Ao abrir um relatório, a versão registrada no cabeçalho do `.jrxml` é selecionada sozinha. Outras versões podem ser importadas da pasta do seu sistema.
- Desfazer e refazer, arquivos recentes, arrastar e soltar, ajuda completa (F1) e dicas em todos os botões.

### Instalação
- Instaladores para **Windows** (.exe), **Debian/Ubuntu** (.deb) e **Fedora** (.rpm), com o Java e o JasperReports 6.21.3 e 6.20.0 embutidos. Instalam para todos os usuários, criam atalhos no menu (e na Área de Trabalho, no Windows) e associam os arquivos `.jrxml` ao programa.

### Como chegamos aqui

- **Pergunta de partida**: dá para editar e recompilar um `.jrxml` só com ferramentas livres, sabendo que o Jaspersoft Studio fechou o código na 6.21? Sim: a biblioteca JasperReports continua LGPL.
- **Compilador de linha de comando** — um programa de um arquivo só que chama o `JasperCompileManager` com a versão certa da biblioteca.
- **Primeiro editor** — abas de texto e visual, com instalador que baixava Java e bibliotecas na máquina do usuário.
- **Editor no formato da página** — folha em tamanho real, réguas, propriedades, dados, prévia, ajuda e instaladores nativos com tudo embutido.
