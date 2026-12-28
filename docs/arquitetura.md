# Arquitetura

O JasperLivre é um programa Java 17 com interface **Swing** e **nenhuma dependência** em tempo de compilação. O visual moderno vem do **FlatLaf**, carregado por reflexão quando o jar está no classpath (nos instaladores, sempre); sem ele, o programa usa o visual padrão do Swing.
O JasperReports não faz parte do editor: cada versão da biblioteca fica numa pasta própria e só é
carregada na hora de compilar um relatório, numa JVM separada.

```
                    ┌────────────────────── JasperLivre (Swing) ──────────────────────┐
 relatorio.jrxml ──►│ Relatorio (DOM do .jrxml + desfazer/refazer)                    │
                    │   ▲            ▲                 ▲                ▲             │
                    │ Designer   PainelPropriedades  PainelDados     aba XML          │
                    │ (folha,    (fonte, posição,    (SQL, campos,   (texto, sempre    │
                    │  prévia)    cores, formato)     parâmetros)     sincronizado)    │
                    └──────────────────────────────┬──────────────────────────────────┘
                                                   │ salvar + compilar
                                                   ▼
             java -cp "jasperreports/6.21.3/*:jasperlivre.jar" App --compilar entrada.jrxml saida.jasper
                                                   │   (JVM separada, só com a versão escolhida)
                                                   ▼
                                     JasperCompileManager.compileReportToFile  →  relatorio.jasper
```

## O modelo: `Relatorio`

O modelo é uma classe só para quem usa (`Relatorio`), mas o código fica dividido em camadas, uma herdando da outra,
para nenhum arquivo passar de ~750 linhas:

| Camada | Assunto |
|---|---|
| `RelatorioBase` | documento, leitura e gravação do XML (e do formato 7), desfazer/refazer, página, seções, elementos |
| `RelatorioDados` | campos, parâmetros, variáveis, consulta, grupos, opções, estilos e todas as expressões |
| `RelatorioCriacao` | criação de elementos, sub-relatórios, molduras e listas (e os utilitários de tabela que eles usam) |
| `RelatorioTabelas` | listas, conjuntos de dados e tabelas |
| `RelatorioGraficos` | gráficos e tabelas cruzadas |
| `Relatorio` | sub-relatórios integrados, alinhar, copiar e colar, prévia |

Quando uma camada de baixo precisa de algo de cima, ela declara o método como `abstract` (com a nota "Definido em ...").

O `.jrxml` é lido como **DOM** (XML em árvore). Todas as telas leem e alteram essa mesma árvore,
o que traz três vantagens:

- **Nada se perde.** Tudo o que o editor não conhece (componentes, estilos, sub-relatórios, propriedades do Jaspersoft Studio) continua no arquivo, intacto.
- **Desfazer simples.** Antes de cada alteração, o XML inteiro vai para uma pilha (até 100 passos). Alterações seguidas do mesmo campo, como girar um *spinner*, viram um passo só.
- **Ordem do schema garantida.** O JRXML exige uma ordem fixa dos elementos (por exemplo, `parameter` antes de `queryString`, antes de `field`, antes de `title`). O `Relatorio` insere cada elemento novo na posição certa.

Ao gravar, os espaços em branco entre elementos são refeitos e o XML sai indentado. Os textos e as
expressões continuam em `CDATA`. Os atributos ficam em ordem alfabética, porque o DOM não guarda a
ordem original. O conteúdo não muda, mas o primeiro diff de um arquivo vindo do Studio fica maior.

## O designer

O `Designer` desenha a folha em **tamanho real**: 100% de zoom equivale a 96 pontos de tela por polegada,
e o JRXML usa 72 pontos por polegada. As seções (faixas) são empilhadas na ordem de impressão:

```
título → cabeçalho da página → cabeçalho da coluna → cabeçalhos dos grupos → detalhe
       → rodapés dos grupos (ordem inversa) → rodapé da coluna → rodapé da página → resumo
```

- **Mover entre seções**: ao soltar um elemento, o centro dele decide a seção de destino, e o `y` é recalculado.
- **A seção cresce sozinha** quando um elemento passa do limite de baixo, evitando o erro *element bottom reaches outside band area*.
- **Elementos fora da largura útil** ficam com contorno vermelho, porque o JasperReports recusaria compilar.
- **Prévia (esboço, F5)**: monta uma página com título, cabeçalhos, o detalhe repetido, os totais e o rodapé da página no fim da folha. O `Avaliador` calcula as expressões com os dados de exemplo da prévia real ou com o CSV e os parâmetros guardados nela, e decide o `printWhenExpression` de seções e elementos. Ele lê a sintaxe do Java, mas só executa uma lista fechada de operações: nada do relatório roda como código. O que ele não conhece vira `NaoSabe`: o elemento aparece, com o nome do campo (`‹NOME›`). `Designer.dispor` remove as linhas vazias (`isRemoveLineWhenBlank`) pela regra do JasperReports. Texto que estica, sub-relatório que cresce e quebra de página ficam para a prévia real.
- **Sub-relatórios**: o nome do arquivo sai da `subreportExpression` (o último texto entre aspas, sem a pasta). Dois cliques abrem o `.jrxml` de mesmo nome, da pasta do relatório principal, numa nova `Janela`. O programa conta as janelas abertas e só encerra quando a última fecha.
- **Seleção múltipla**: a lista de selecionados tem a referência no fim; alinhar e distribuir alteram todos num passo só de desfazer.
- **Molduras**: ao soltar, o elemento passa para a moldura (ou seção) que está sob o centro dele, e as coordenadas viram relativas a ela.
- **Copiar e colar**: a área de transferência recebe o XML dos elementos, marcado com um comentário, e as declarações dos campos e parâmetros usados. Ao colar, o que falta é criado no relatório de destino.
- **Código de barras e QR Code** são `componentElement` (`jr:barbecue` e `jr:QRCode`); o designer desenha uma imagem ilustrativa, e a compilação usa o Barbecue e o ZXing que vão junto com cada versão do JasperReports.
- **Texto com marcação** (`markup` html, styled ou rtf) é desenhado por um `JLabel` com HTML, que se aproxima do que o JasperReports imprime.
- **Formato 7 do JasperReports** (`<element kind="…">`): `Formato7` traduz o arquivo para o formato 6 ao abrir, e `Relatorio.texto()` o traduz de volta ao gravar, ao mostrar a aba XML e ao compilar. Todo o resto do editor (designer, painéis, conferência, desfazer) trabalha com o formato 6 na memória.
  - Um elemento que o tradutor não conhece por inteiro (gráfico, tabela cruzada, componentes, ou algum atributo novo) vira um **elemento reservado**: um `genericElement` com a posição, o tamanho e as propriedades comuns no `reportElement`, e o resto do XML do formato 7 guardado na propriedade `net.sf.jasperlivre.formato7`. Ele é desenhado como uma caixa, pode ser movido e redimensionado, e volta igual.
  - Fora dos elementos, algo desconhecido faz a tradução desistir (`Formato7.NaoConverte`): o relatório abre como antes, só pela aba XML (`Relatorio.soXml()` diz o motivo).
  - A volta segue a ordem em que o próprio JasperReports 7 grava os filhos (que não é a da documentação dele). O teste de ida e volta confere a tradução com os ~136 exemplos do formato 7 do JasperReports: abrir e gravar sem mexer dá o mesmo XML, mover todos os elementos chega ao formato 7, e o JasperReports 6 aceita a tradução.
  - Ferramentas que criariam elementos que a volta ainda não sabe gravar ficam desligadas nesses relatórios (`Designer.SO_FORMATO_6`).

## A conferência das fórmulas: `Conferencia`

O JasperReports transforma cada expressão num método Java e compila tudo junto; um erro de tipo só aparece nessa hora, com o código gerado.
A `Conferencia` faz o mesmo antes, dentro do editor, com o **compilador Java embutido** (`javax.tools`, módulo `jdk.compiler`, que já vai no Java dos instaladores):

1. Cada `$F{X}`, `$P{X}` e `$V{X}` vira um identificador do **mesmo comprimento** (`$F0  `), declarado com a classe do campo, parâmetro ou variável. Assim a coluna do erro bate com o texto original.
2. Cada expressão vira `var xN = (expressão);` seguida de um *cast* para o tipo que o JasperReports espera ali (`Boolean` em "imprimir quando", `String` em códigos de barras, a classe da variável na expressão dela).
3. Os imports são os do JasperReports (`java.util.*`, `java.math.*`, `net.sf.jasperreports.engine.*`…), mais os do relatório e, se a versão escolhida tiver o `jasperreports-functions`, um `import static` de cada classe de funções (`TRIM`, `IF`…).
4. A análise (`JavacTask.analyze`, sem gerar classes) devolve os erros, traduzidos, e a árvore com tipos, que um `TreePathScanner` percorre atrás de armadilhas: `==` em texto, conta ou método com valor que pode ser nulo, divisão inteira, `BigDecimal.divide` sem escala.
5. Regras do relatório completam: formato × tipo do valor, cálculo × tipo da variável, momento de avaliação de totais e de "Página X de Y", campos fora do SELECT.

6. A `Layout` aplica as regras que o `JRVerifier` do JasperReports só aplica ao compilar (elemento além da seção, da moldura ou do item da lista,
   largura negativa, seções maiores que a página, `$P{...}` da consulta sem parâmetro declarado) e avisa sobre o que compila mas sai errado
   (fora do papel, texto fixo que não cabe na caixa, medido com `LineBreakMeasurer` e a fonte do elemento, textos sobrepostos, fontes sem extensão).

Cada expressão é conferida no **conjunto de dados** dela (`Relatorio.datasetDe`): dentro de uma lista, os campos, parâmetros e variáveis
são os do subDataset; os parâmetros passados à lista são avaliados no relatório de fora.

Os testes conferem que nenhum relatório compilado pelo JasperReports recebe "erro" da conferência, e que os erros de layout apontados são os mesmos que o JasperReports recusa.

## Fórmulas: `FormulaSimples`, `Formulas` e `TesteFormula`

- `FormulaSimples` traduz a linguagem em português para uma expressão Java 8 (o que o compilador do JasperReports aceita), já com os cuidados de nulo e de divisão por zero. A tradução é tipada: texto, número (sempre `BigDecimal`), data ou sim/não.
- O texto em português fica num comentário no começo da expressão: `/*= {VALOR} * 2 */`. O JasperReports ignora. Ao abrir, o texto é traduzido de novo: se o resultado não for igual ao Java gravado, alguém mudou a expressão por fora, e ela abre em Java.
- `Formulas` lista as expressões por função e grava. Duas armadilhas do JasperReports são resolvidas ali: variável sem cálculo com `resetType` padrão fica **nula no título** (vai `None`), e as variáveis são calculadas **na ordem do arquivo** (a que usa outra declarada depois pega o valor da linha anterior), então são reordenadas.
- `TesteFormula` monta um relatório mínimo com os campos, parâmetros, variáveis e grupos do conjunto e uma expressão que anota os valores de cada linha. Quem preenche é o JasperReports escolhido, na mesma JVM separada da prévia real (`App --testar-formula`).
- `LeituraJava` faz o caminho contrário, só para mostrar: lê o Java que alguém escreveu e o conta em português. Qualquer construção desconhecida devolve `null` (o quadro não aparece), porque uma leitura errada é pior que nenhuma. Ela nunca grava.

## Consulta e dependências: `ConsultaSql` e `Dependencias`

- `ConsultaSql` separa o `SELECT` em partes guardando a **posição** de cada uma. Cada mudança troca só aquele trecho do texto e lê o resultado de novo antes de devolver; o que não é seguro (`UNION`, consulta vinda de parâmetro) é recusado com o motivo.
- `CondicoesSql` lê o `WHERE` como árvore (TODAS, QUALQUER, NÃO, comparação, texto), descreve em português, simula parâmetros vazios e muda só o trecho pedido. `TestesCondicoes` prova pela tabela verdade que o resto mantém o sentido. `PainelCondicoes` é a tela; `FaixaFluxo`, a faixa das etapas no alto das janelas.
- `Dependencias` monta o mapa tabela → coluna → campo → fórmula, total ou grupo → elemento, e planeja as remoções: *sai*, *só servia para isso* e *também usa*. O SQL é mudado primeiro, porque pode recusar; depois tudo é aplicado num só passo de desfazer.
- `DicionarioTabelas` lê as tabelas do banco de um CSV ou de `CREATE TABLE` e guarda só nomes, tipos e chaves em `dicionario-tabelas.csv`, na pasta do usuário.

## Listas e conjuntos de dados

A lista é um `componentElement` com `jr:list`: um `datasetRun` (conjunto, parâmetros, conexão ou fonte de dados, valores devolvidos) e um
`jr:listContents` com os elementos de um item. No modelo, `Relatorio.ehContainer` e `Relatorio.interior` tratam molduras e listas do mesmo jeito
(o interior da lista é o `listContents`), e `ajustarContainers` faz o item crescer para caber o conteúdo e a lista para caber o item.
Renomear um item de um conjunto troca só os textos cujo conjunto (`datasetDe`) é o mesmo, e atualiza `datasetParameter@name`,
`returnValue@fromVariable`/`toVariable` e `datasetRun@subDataset`.

## Tabelas e gráficos

A tabela é um `componentElement` com `jr:table`: um `datasetRun` (como a lista) e colunas (`jr:column`, com `width`) cujas células
(`tableHeader`, `columnHeader`, `detailCell`, `columnFooter`, `tableFooter`) têm altura e elementos. `Relatorio.celulas` calcula a posição de cada célula
(linhas na ordem de impressão, colunas da esquerda para a direita); o designer usa isso para desenhar, achar o container num clique e
coletar os elementos das células. `ajustarTabela` mantém a regra do JasperReports: todas as células de uma linha com a mesma altura.
Tabelas com `columnGroup` ou linhas de grupo não são reorganizadas pelo editor.

Os gráficos guardam o `reportElement` dentro de `<chart>` (`Relatorio.reportElement` procura nos dois lugares). Os dados ficam em
`categoryDataset`/`pieDataset` (com um `dataset` que pode ter `datasetRun`) e numa série (`categorySeries`/`pieSeries`); `datasetDe` reconhece esse
`datasetRun`, então a conferência e o assistente usam o conjunto certo. Trocar o tipo recria o elemento com o mesmo `chart`, os mesmos dados e um plot novo.

## Tabela cruzada e sub-relatórios

A tabela cruzada (`crosstab`) tem `crosstabDataset` (com o `datasetRun` opcional), grupos de linhas e colunas (`bucket` com a expressão e a classe),
medidas e as células de valor (`crosstabCell`, com `rowTotalGroup`/`columnTotalGroup` nas de total). `Relatorio.celulasDaCruzada` calcula a posição
de cada célula e cabeçalho. Para a conferência, `datasetDe` devolve a própria tabela cruzada quando a expressão está numa célula (`cellContents`),
e `Conferencia.escopo` monta um conjunto só com as variáveis dela (grupos, medidas, `MEDIDA_GRUPO_ALL`) e os `crosstabParameter`.

O relatório sabe a pasta do próprio arquivo (`definirPasta`) e lê o `.jrxml` de cada sub-relatório pelo nome do `.jasper` na expressão
(`subrelatorio(el)`, guardado enquanto o arquivo não muda). O designer desenha o sub-relatório dentro da caixa; a conferência compara os
parâmetros e os valores devolvidos com o que ele declara.

## Abas, modelos e fontes

A janela tem um editor só (designer, painéis, XML); cada aba é um `Documento` (relatório, arquivo e versão escolhida), e trocar de aba
troca o relatório do editor (`Janela.ativar`). O XML pendente é aplicado antes de trocar; um ouvinte por documento atualiza a aba (o •) e,
se for o atual, os painéis.

`Modelos` monta o .jrxml de cada modelo do assistente a partir das escolhas (campos com tipo e total, papel, agrupamento) e guarda os modelos do
usuário em `~/.jasperlivre/modelos`. `Fontes` lista as fontes usadas, lê as famílias declaradas nas extensões (`jasperreports_extension.properties`
→ `simple.font.families` → `fontFamily@name`) dos jars da versão e cria a extensão: um .jar com os .ttf e o `fontes-jasperlivre.xml`
(`pdfEncoding` Identity-H, `pdfEmbedded` true).

## A prévia real: `Previa`

Como a compilação, roda numa **JVM separada** com a versão escolhida no classpath (modo `--prever`), com o diretório de trabalho na pasta do relatório
(caminhos relativos de imagens e sub-relatórios). Tudo por reflexão: o JasperLivre continua sem depender do JasperReports para compilar.

1. A cópia do `.jrxml` é ajustada só para a prévia: imagens com `onErrorType="Icon"` e expressões de sub-relatório passando por
   `Previa.subrelatorio(...)`, que devolve `null` (sub-relatório em branco, com aviso) quando o arquivo não existe. Listas, tabelas, gráficos e tabelas cruzadas cujo
   conjunto tem consulta, e sub-relatórios com conexão, recebem `Previa.linhasDeExemplo(3)` no lugar da conexão. `Previa.subrelatorio` compila na hora
   o `.jrxml` do sub-relatório que ainda não tem `.jasper` (ou que mudou depois dele).
2. A fonte de dados é um `JRDataSource` criado com `java.lang.reflect.Proxy`: cada valor do CSV (ou de exemplo) é convertido para a classe do campo.
3. `JasperFillManager.fillReport`, `JasperExportManager.exportReportToPdfFile` e `JasperPrintManager.printPageToImage` (zoom 2) geram o PDF e um PNG por página.
4. A janela lê as linhas `PDF:`, `PAGINA:`, `AVISO:` e `ERRO:` da saída do processo.

## A comparação: `Comparacao`

Cada item vira um mapa caminho → valor (atributos e textos), sem `uuid`, sem `xmlns` e sem propriedades `com.jaspersoft.studio.*`; a diferença entre os mapas
são as propriedades alteradas. Elementos são pareados pelo `uuid` do `reportElement` (ou, sem ele, por tipo e conteúdo); campos, parâmetros, variáveis,
grupos, estilos e conjuntos de dados, pelo nome; seções, pela posição (`detail[0]`, `group:Cliente/groupHeader[0]`). A consulta SQL é comparada linha a linha (LCS).

## A compilação: `Compilador`

1. **Onde estão as versões.** Pastas `jasperreports/<versão>/` ao lado da pasta do programa (nos instaladores), em `build/conteudo/jasperreports/` (em desenvolvimento) e na pasta do usuário (versões importadas).
2. **Qual usar.** A que o usuário escolher na barra. Ao abrir um arquivo, o editor lê o comentário `JasperReports Library version X` (escrito pelo Studio e pelo JasperLivre) e seleciona a mesma versão, se estiver instalada.
3. **Como compilar.** O editor executa o **Java embutido** com `-cp "<pasta da versão>/*:jasperlivre.jar"` e o modo `--compilar`, que chama `JasperCompileManager.compileReportToFile` por **reflexão**. Por isso o mesmo código serve para 6.x e 7.x, e versões diferentes nunca se misturam no mesmo processo.
4. **Recuperar um `.jrxml`**: o modo `--recuperar` chama `JasperCompileManager.writeReportToXmlFile` (com `JRLoader` como alternativa) na JVM separada. O editor tenta a versão preferida e depois as outras, até uma conseguir ler o `.jasper`.
5. **Importar uma versão** copia todos os `.jar` da pasta onde estiver o `jasperreports-X.Y.Z.jar`, por exemplo a pasta do visualizador de relatórios do seu ERP.

## Ponte Jano: o Aprendiz comandando o editor

`Ponte` segue o contrato da [Ponte Jano](https://github.com/Jano-Projects/aprendiz-dev/blob/main/docs/referencia/ponte.md):

1. **Ao abrir** (`App.main`), grava o manifesto `jasperlivre.json` (ações como `criar_relatorio`, `explicar_condicoes`, `criar_formula`, `agrupar_por`, `adicionar_total`, `conferir_formulas` e `compilar`) em `~/.local/share/jano/ferramentas/` (Windows: `%LOCALAPPDATA%\Jano\ferramentas\`) e abre um canal HTTP só em `127.0.0.1`, numa porta escolhida pelo sistema, com um token novo. Porta e token ficam num arquivo privado (`~/.local/state/jano/ponte/`, permissão 600), apagado ao fechar. Se algo falhar, o editor abre normalmente, só sem a ponte.
2. **Quem executa** é a janela ativa (`Janela.executarPonte`, registrada ao ganhar o foco, que repassa para `AcoesDaPonte`): as ações mexem na tela pela thread do Swing (`invokeAndWait`), como o usuário faria. `criar_relatorio` usa o mesmo `Modelos.gerar` do assistente de relatório novo; `compilar` usa o mesmo `Compilador.compilar` do menu e espera o resultado para responder; `conferir_formulas` usa a mesma `Conferencia` da tecla F8, fora da thread da interface. Cada ação que muda o relatório roda em `Relatorio.emUmPasso`, e um Ctrl+Z a desfaz inteira. As ações que só leem (`mostrar_consulta`, `listar_campos`…) levam `"consulta": true` no manifesto e não trazem a janela para a frente, para não cobrir a resposta no Aprendiz.
3. **O JSON** do pedido é lido por `Ponte.Json`, um leitor mínimo (o editor não leva biblioteca de JSON). Os textos ditos ao Aprendiz viram nomes válidos em `Ponte.camposDaFrase` e `Ponte.nomeDoRelatorio`.
4. **O botão Perguntar ao Aprendiz** só aparece se existir o manifesto `aprendiz.json`; ele roda o comando que o Aprendiz declarou, na pasta de trabalho dele, e mostra o motivo se o Aprendiz não abrir.

## Instaladores

Gerados pelo `jpackage` do JDK:

- `jlink` monta um **Java reduzido** com os módulos de [`empacotar/modulos-java.txt`](../empacotar/modulos-java.txt): o Java SE completo, mais o compilador, o suporte a locais (datas e números em português) e conjuntos de caracteres.
- O editor (`jasperlivre.jar`) e o FlatLaf são os únicos itens no *classpath* do programa (o manifesto do `jasperlivre.jar` também lista o FlatLaf, para `java -jar`). As versões do JasperReports entram como **conteúdo extra** (`--app-content`), fora do classpath.
- Windows: o lançador é configurado com `win.norestart=true` (JDK 24+). Sem isso, o lançador do `jpackage` se reinicia e às vezes mostra "GetMessage() failed. System error [1400]" ao abrir.
- Linux: `/opt/jasperlivre`, atalho no menu e `.jrxml` associado. Os scripts de instalação e remoção são próprios ([`empacotar/linux/`](../empacotar/linux/)): os do `jpackage` usam só o `xdg-desktop-menu`, que falha sem a pasta de menus e derrubava a instalação. Windows: *Arquivos de Programas*, para todos os usuários, com atalhos no Menu Iniciar e na Área de Trabalho.
