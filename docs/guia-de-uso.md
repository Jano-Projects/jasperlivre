# JasperLivre

Versão 1.0.0 — editor livre de relatórios JasperReports (.jrxml → .jasper).

> Este guia é a mesma ajuda que o JasperLivre mostra na tecla **F1**, convertida para o GitHub.
> Gerado por `ferramentas/gerar_guia.py` a partir de `src/main/resources/jano/jasperlivre/ajuda.html`:
> **não edite à mão**; mude a ajuda e rode o script.

### Índice

1. [Primeiros passos](#primeiros-passos)
2. [A tela do JasperLivre](#a-tela-do-jasperlivre)
3. [Seções do relatório](#seções-do-relatório)
4. [Elementos: textos, campos, imagens, códigos de barras e mais](#elementos)
5. [Selecionar, alinhar, copiar e colar](#selecionar-alinhar-copiar-e-colar)
6. [Comportamento na impressão](#comportamento-na-impressão)
7. [Consulta ou fórmula? O caminho dos dados](#consulta-ou-fórmula-o-caminho-dos-dados)
8. [Fórmulas: criar, testar e validar](#fórmulas-criar-testar-e-validar)
9. [Tabelas e campos da consulta](#tabelas-e-campos-da-consulta)
10. [Condições da consulta: quais linhas vêm](#condições-da-consulta-quais-linhas-vêm)
11. [Mapa de dependências](#mapa-de-dependências)
12. [Campos, parâmetros, variáveis e expressões](#campos-parâmetros-variáveis-e-expressões)
13. [Variáveis, totais e grupos](#variáveis-totais-e-grupos)
14. [Estilos](#estilos)
15. [Conferir fórmulas](#conferir-fórmulas)
16. [Consulta SQL e banco de dados](#consulta-sql-e-banco-de-dados)
17. [Sub-relatórios](#sub-relatórios)
18. [Listas e conjuntos de dados](#listas-e-conjuntos-de-dados)
19. [Tabelas](#tabelas)
20. [Gráficos](#gráficos)
21. [Tabela cruzada](#tabela-cruzada)
22. [Relatório novo: modelos e assistente](#relatório-novo-modelos-e-assistente)
23. [Vários relatórios em abas](#vários-relatórios-em-abas)
24. [Perguntar ao Aprendiz](#perguntar-ao-aprendiz)
25. [Fontes no PDF](#fontes-no-pdf)
26. [Página, orientação e prévia de impressão](#página-orientação-e-prévia-de-impressão)
27. [Compilar e versões do JasperReports](#compilar-e-versões-do-jasperreports)
28. [Prévia real (PDF)](#prévia-real-pdf)
29. [Comparar versões](#comparar-versões)
30. [Recuperar o .jrxml de um .jasper](#recuperar-o-jrxml-de-um-jasper)
31. [Tema claro e escuro](#tema-claro-e-escuro)
32. [Atalhos de teclado](#atalhos-de-teclado)
33. [Dúvidas comuns](#dúvidas-comuns)

## Primeiros passos

Um relatório JasperReports tem dois arquivos:

|  |  |
|---|---|
| **.jrxml** | O **arquivo-fonte**, em XML. É ele que você edita no JasperLivre. |
| **.jasper** | O relatório **compilado**, usado pelo sistema que imprime. É gerado a partir do .jrxml. |

O caminho de sempre é:

1. **Abrir** o .jrxml (Ctrl+O) ou criar um novo com o [assistente](#relatório-novo-modelos-e-assistente) (Ctrl+N). Cada relatório abre numa [aba](#vários-relatórios-em-abas).
2. **Editar** no designer, arrastando e ajustando os elementos.
3. **Salvar** (Ctrl+S). Com a opção *Compilar ao salvar* ligada, o .jasper é gerado ao lado do .jrxml.
4. Copiar o .jasper para o sistema que usa o relatório.

> **Atenção:** **Faça sempre uma cópia** do .jrxml e do .jasper originais antes de alterar um relatório que já está em uso.

## A tela do JasperLivre

- **Barra de ferramentas** (topo): arquivo, desfazer, copiar e colar, alinhar, zoom, prévia, tema e compilação.
- **Paleta** (coluna estreita ao lado da folha): as ferramentas para criar elementos. Passe o mouse sobre um ícone para ver o nome.
- **Dados** (esquerda): consulta SQL e as condições dela, filtro do relatório, campos, parâmetros, fórmulas, totais, grupos e estilos. O botão *+ Novo* cria cada um; *Editar* (ou F2) altera o selecionado.
- **Estrutura** (aba ao lado de Dados): todas as seções e seus elementos, com busca. Um clique seleciona na folha, inclusive elementos escondidos atrás de outros.
- **Designer** (centro): a folha no tamanho real, com as seções empilhadas. Os nomes das seções ficam na faixa colorida à esquerda da folha.
- **Propriedades** (direita): o que estiver selecionado — o relatório, uma seção ou um elemento.
- **Mensagens** (embaixo): resultado da compilação e avisos.
- **Abas Designer / XML**: o mesmo relatório, visual ou em texto. As duas ficam sempre sincronizadas.

## Seções do relatório

O relatório é dividido em seções (faixas). Cada uma é impressa num momento diferente:

|  |  |
|---|---|
| **Título** | Uma vez, no início do relatório. |
| **Cabeçalho da página** | No topo de todas as páginas. |
| **Cabeçalho da coluna** | Títulos das colunas, no topo de cada página. |
| **Cabeçalho/Rodapé do grupo** | Sempre que o valor que define o grupo muda (ex.: por cliente). Bom para subtotais. |
| **Detalhe** | Uma vez **para cada linha** retornada pela consulta. |
| **Rodapé da coluna / da página** | No fim de cada página (ex.: número da página). |
| **Resumo** | Uma vez, no fim do relatório (totais gerais). |
| **Sem dados** | Só quando a consulta não retorna nada. |
| **Fundo** | Atrás de todo o conteúdo, em cada página (ex.: marca d'água). |

Para **mudar a altura** de uma seção, arraste a linha tracejada de baixo dela, ou clique na seção e ajuste a altura em Propriedades. Para **mostrar ou esconder seções**, use o menu *Relatório → Seções*.

## Elementos

|  |  |
|---|---|
| **Texto fixo** | Um texto que não muda (títulos, rótulos). |
| **Campo** | Uma **expressão** calculada na hora da impressão: um campo da consulta, um parâmetro, uma conta. Aparece em azul no designer. |
| **Linha / Retângulo / Elipse** | Elementos gráficos para separar e destacar áreas. Em Propriedades: espessura da linha, cantos arredondados e preenchimento. |
| **Imagem** | Um logotipo ou figura. A expressão é o caminho do arquivo entre aspas, por exemplo `"logo.png"` (relativo à pasta do relatório), ou um parâmetro. Quando o arquivo existe, o designer mostra a imagem de verdade. Em Propriedades: escala (manter proporção, preencher, cortar) e alinhamento. |
| **Moldura** | Uma caixa que agrupa elementos. Elementos soltos dentro dela passam a pertencer à moldura e se movem junto com ela. |
| **Lista** | Repete o que está dentro dela para cada linha de um **conjunto de dados** (ex.: as duplicatas de uma nota), sem precisar de sub-relatório. Veja [Listas e conjuntos de dados](#listas-e-conjuntos-de-dados). |
| **Tabela** | Colunas com título, uma linha por registro de um conjunto de dados e totais no rodapé. Veja [Tabelas](#tabelas). |
| **Tabela cruzada** | Totais cruzados: uma linha por valor de um campo, uma coluna por valor de outro. Veja [Tabela cruzada](#tabela-cruzada). |
| **Gráfico** | Pizza, barras, barras empilhadas, linhas ou área, com os dados do relatório ou de um conjunto. Veja [Gráficos](#gráficos). |
| **Código de barras** | Code128, EAN-13, Code39, Interleaved 2 of 5 e outros. A expressão é o valor codificado, por exemplo `$F{CHAVE_NFE}`. Opção de mostrar o texto embaixo. |
| **QR Code** | Um QR Code com o valor da expressão (um link, uma chave). Nível de correção: L, M, Q ou H. |
| **Sub-relatório** | Um relatório dentro de outro (veja [Sub-relatórios](#sub-relatórios)). |
| **Quebra de página** | Força uma página nova naquele ponto. Aparece como uma linha vermelha tracejada. |

Para criar, escolha a ferramenta na **paleta** e **clique na folha**, dentro da seção desejada (ou arraste para já definir o tamanho).

- **Mover:** arraste. Soltando sobre outra seção, o elemento passa para ela.
- **Redimensionar:** arraste as alças (quadradinhos) do elemento selecionado.
- **Ajuste fino:** setas do teclado (1 ponto) ou Shift+setas (10 pontos).
- **Editar o texto ou a expressão:** dois cliques no elemento, F2, ou pelo painel de Propriedades.
- **Imprimir quando:** em Propriedades, uma expressão que decide se o elemento sai na impressão, por exemplo `$F{DESCONTO} != null`.
- Com *Encaixar na grade* ligado, as posições andam de 5 em 5 pontos, o que facilita o alinhamento.

> **Dica:** Elementos com **contorno vermelho** passam da largura útil da página e farão a compilação falhar ou cortar a impressão.

### Textos com HTML

Em **Marcação** (Propriedades de um texto ou campo) escolha **html** para que tags como `<b>`, `<i>`, `<u>`, `<br>` e `<font color="red">` sejam interpretadas na impressão, em vez de saírem como texto. Também há **styled** (o formato próprio do JasperReports) e **rtf**. O designer já mostra o texto formatado.

> **Atenção:** O HTML aceito pelo JasperReports é simples: negrito, itálico, sublinhado, cor, fonte, tamanho e quebras de linha. Tabelas, imagens e CSS não são desenhados.

## Selecionar, alinhar, copiar e colar

- **Vários elementos:** Ctrl+clique ou Shift+clique adicionam e tiram da seleção; arrastar sobre uma área vazia seleciona tudo o que estiver dentro. Ctrl+A seleciona todos.
- O **último elemento selecionado** é a referência: os outros se alinham a ele.
- **Alinhar:** menu *Formatar*, botão *Alinhar* da barra, o painel Propriedades ou Ctrl+Shift+setas. Também é possível igualar largura, altura ou tamanho e distribuir os espaços na horizontal e na vertical.
- **Copiar, recortar e colar** (Ctrl+C, Ctrl+X, Ctrl+V) funcionam **entre relatórios**, mesmo em janelas diferentes: os campos e parâmetros usados pelos elementos vão junto e são criados no relatório de destino quando faltam.

## Comportamento na impressão

Em Propriedades, na parte **Na impressão** de cada elemento:

|  |  |
|---|---|
| **Posição: desce junto** | Quando um campo acima estica (uma descrição longa), este elemento desce junto, em vez de ficar por baixo do texto. |
| **Altura: acompanha** | Linhas e retângulos de grade crescem junto com o elemento mais alto ou com a seção. |
| **Remover o espaço quando vazio** | Se o elemento não sair (vazio ou "imprimir quando" falso), o espaço dele é retirado. |
| **Repetir valores iguais** | Desmarcado, um valor igual ao da linha anterior não é impresso de novo. |
| **Texto maior que a caixa** | Cortar, **esticar a altura** (o texto quebra linha e a seção cresce) ou diminuir a fonte. |
| **Avaliar** | Quando o campo é calculado. Para "Página 1 **de 5**" use dois campos: `"Página " + $V{PAGE_NUMBER} + " de"` (agora) e `" " + $V{PAGE_NUMBER}` (**no fim do relatório**). Totais no título ou no cabeçalho também precisam de "no fim do relatório" (ou do grupo). |

Clicando no fundo da folha (fora de seções e elementos), o painel mostra as opções do relatório: o que imprimir quando a consulta não traz dados, título e resumo em páginas separadas, colunas (etiquetas) e imports Java.

## Consulta ou fórmula? O caminho dos dados

Todo relatório passa por quatro etapas, nesta ordem. A faixa no alto das janelas do menu *Dados* mostra em qual você está, e um clique leva às outras.

| Etapa | Quem faz | O que decide | Onde |
|---|---|---|---|
| **1. Tabelas e colunas** | o banco | o que buscar | Ctrl+F7 |
| **2. Condições** | o banco | quais linhas vêm | Shift+F7 |
| **3. Fórmulas e filtro** | o relatório | o que fazer com as linhas que vieram: calcular, formatar, somar, esconder, descartar | F7 |
| **4. Folha** | o relatório | onde cada coisa é impressa | Designer |

**Dois lugares filtram, e não são iguais:**

- **Condição da consulta** (etapa 2): o banco nem envia as outras linhas. É o lugar para "só a nota 1234", "só este período", "só esta filial".
- **Filtro do relatório** (etapa 3): o banco envia tudo, e o relatório descarta. Serve quando a regra depende de uma fórmula, que só existe depois.

> **Atenção:** **Criar um parâmetro não filtra nada.** Ele só guarda o que o usuário informou. Para filtrar, use-o numa condição da consulta. Quem mostra a tela para o usuário preencher é o sistema que chama o relatório.

## Fórmulas: criar, testar e validar

*Dados → Fórmulas* (F7) reúne todas as fórmulas do relatório, separadas pelo que cada uma faz:

|  |  |
|---|---|
| **Filtro do relatório** | **Descarta linhas depois que o banco já as enviou**. As descartadas não aparecem nem contam nos totais. Se a regra puder ir para a consulta, a janela avisa. |
| **Fórmulas** | Calculam um **valor** em cada linha, para mostrar na folha ou usar em outra fórmula. |
| **Totais e contagens** | Somam, contam ou tiram a média das linhas, no relatório todo ou voltando a zero a cada grupo. |
| **Grupos** | Abrem um grupo novo quando o resultado muda. |
| **Imprimir quando** | Mostram ou escondem um elemento. Para criar uma, selecione o elemento na folha antes de abrir a janela. |

As fórmulas são escritas **em português**, e o JasperLivre traduz para o JasperReports:

- `se {VALOR} > 1000 então "Alto" senão "Normal"`
- `{VALOR} entre 100 e 500 e {UF} em ("SP"; "RJ")`
- `arredondar({VALOR} * 0,1; 2)`
- `dias_entre({VENCIMENTO}; hoje()) > 30 ou {SITUACAO} está vazio`
- `cnpj({CNPJ}), cpf({CPF}), cep({CEP}), telefone({FONE}), chave_nfe({CHAVE})`
- `"Pedido " & {NUMERO} & " de " & texto({DATA}; "dd/MM/yyyy")`

`{CAMPO}` é um campo, `{?PARAMETRO}` um parâmetro e `{@FORMULA}` outra fórmula ou total. Textos vão entre aspas, datas entre `#` (`#31/12/2026#`), decimais com vírgula, e os valores de uma função se separam com `;`. Dois cliques na lista da direita inserem o item no cursor, e a linha *Condição* monta uma comparação pelas listas, sem digitar.

**Campo vazio não derruba a fórmula**: numa conta de somar ou multiplicar vale zero, num texto não aparece nada, e numa comparação de igual, maior ou menor a condição não é atendida (a de *diferente* é). Dividir por zero dá vazio.

### Validar e testar

A fórmula é validada enquanto você escreve, com a explicação do erro. **Testar** (Ctrl+Enter) calcula a fórmula no próprio JasperReports, na versão escolhida, e mostra o resultado linha a linha ao lado dos campos usados: num filtro, quais linhas entram; num total, o acumulado. Os dados são de exemplo ou de um CSV seu, os mesmos da prévia real, e *Parâmetros…* define os valores dos parâmetros. Nada é gravado até *Salvar fórmula*.

Quem prefere Java marca *Java* e escreve a expressão como o JasperReports guarda. Uma fórmula escrita em Java não volta para o português, mas o quadro **O que ela faz, em português**, embaixo do código, diz o que ela calcula: *se {CNPJ} está preenchido: {CNPJ} no formato 00.000.000/0000-00; senão: {CPF} no formato 000.000.000-00*. É só leitura: a fórmula não muda. Quando ela usa um código que o JasperLivre não conhece, o quadro não aparece: ele não adivinha.

A fórmula em português fica guardada num comentário no começo da expressão: o `.jrxml` continua normal e abre em qualquer editor. Se a expressão for mudada por fora, ela passa a abrir em Java.

> **Atenção:** O filtro do relatório roda **depois** que o banco devolveu as linhas. Para tabelas grandes, prefira uma [condição da consulta](#condições-da-consulta-quais-linhas-vêm), que nem traz as linhas do banco. E o filtro não pode usar totais: eles só existem depois que as linhas foram escolhidas.

## Tabelas e campos da consulta

*Dados → Tabelas e campos* (Ctrl+F7) mostra o que o relatório busca no banco: as tabelas e as colunas de cada uma. Quais linhas vêm fica em [Condições da consulta](#condições-da-consulta-quais-linhas-vêm). Os comentários e a formatação do SQL são mantidos.

- **+ Tabela**: a tabela, o apelido e como ela se liga às outras (`c.id = p.id_cliente`).
- **+ Campo**: põe a coluna no `SELECT`, cria o campo com o tipo e, se marcado, a coluna na folha com o título.
- **Tirar**: antes de tirar uma tabela ou coluna, mostra o que sai junto e o que precisa de ajuste. Um Ctrl+Z traz tudo de volta.

O JasperLivre **não se conecta ao banco**. Para escolher as tabelas numa lista em vez de digitar, use *Importar tabelas…*: a janela traz a consulta pronta para Oracle, PostgreSQL, MySQL, SQL Server e Firebird; rode na ferramenta que você já usa, salve em CSV e importe. Também serve um `.sql` com os `CREATE TABLE`. Com as chaves estrangeiras no `.sql`, a ligação entre as tabelas já vem sugerida. Só ficam guardados nomes e tipos, no seu computador.

Consultas com `UNION`, procedimentos e as montadas por `$P!{...}` não são editadas por partes: a janela diz o motivo, e o botão *Editar o SQL…* abre o texto.

## Condições da consulta: quais linhas vêm

*Dados → Condições da consulta* (Shift+F7) mostra o `WHERE` em português, em grupos:

- **TODAS estas precisam valer**: a linha só vem se passar em cada uma (`AND`).
- **QUALQUER UMA destas basta**: são alternativas, numeradas como *Opção 1*, *Opção 2*… (`OR`).

Clique numa condição para ver o trecho dela marcado no SQL, embaixo.

- **+ E também**: mais uma exigência. **+ Ou então**: uma alternativa. As duas entram ao lado do que está selecionado; sem seleção, valem para a consulta inteira.
- Escolha a coluna, a comparação e com o que comparar: um **parâmetro**, que o usuário preenche, um valor fixo ou outra coluna. Se o parâmetro não existir, ele é criado junto.
- **Está no período (duas datas)**: cria a data inicial e a final e inclui o último dia inteiro, até 23:59. A hora que o sistema enviar junto da data é descartada. Escolha o **Banco**: a escrita muda no Oracle, no MySQL e no SQL Server.
- **O sistema envia a data como texto (31/12/2026)**: marque se o relatório falha no sistema ao informar a data. O parâmetro é criado como *Texto* e a consulta o converte em data, com a escrita do seu banco. Para mudar um parâmetro que já existe, troque antes o tipo dele no painel Dados.
- **Trocar todas / qualquer uma** muda o tipo do grupo. **Desfazer** volta a última mudança feita na janela.
- O que não couber nas listas se escreve em SQL e aparece com a marca *em SQL*.

**E se o parâmetro vier vazio?** Preencha os campos à direita como o usuário faria: a janela marca o que passa a filtrar, o que fica fora de uso e o que falta. Comparar com um parâmetro vazio não traz nenhuma linha; a exceção é *está na lista*, que sem lista traz todas.

> **Atenção:** Essa simulação não consulta o banco: ela mostra quais condições valem, não quais linhas existem. As prévias do JasperLivre também não: as condições só agem quando o sistema roda o relatório.

**Exemplo:** pedir o número da nota e o período. Em *+ Condição* (ou *+ Ou então*, se já houver outra forma de buscar), escolha a coluna do número, *é igual a*, e digite um nome para o parâmetro. Depois selecione essa condição, clique em *+ E também*, escolha a coluna da data e *está no período*.

## Mapa de dependências

*Dados → Mapa de dependências* mostra, para cada item, do que ele **depende** e por quem **é usado**, da tabela do banco até o texto na folha: tabela → coluna → campo → fórmula ou total → grupo, filtro ou elemento. Dois cliques num vizinho andam pelo mapa, *Mostrar no relatório* leva até o item e *Só o que nada usa* lista campos, parâmetros e fórmulas que podem sair sem mudar nada.

*Tirar do relatório…* (e o Excluir do painel Dados) mostra três listas: o que sai, o que só servia para isso e pode sair junto (você escolhe), e o que também usa e fica para ajustar.

## Campos, parâmetros, variáveis e expressões

|  |  |
|---|---|
| **`$F{NOME}`** | **Campo**: uma coluna retornada pela consulta SQL. O nome do campo precisa ser igual ao da coluna. |
| **`$P{EMPRESA}`** | **Parâmetro**: valor informado pelo sistema ao rodar o relatório (ex.: empresa, período). |
| **`$V{PAGE_NUMBER}`** | **Variável**: valor calculado pelo JasperReports (número da página, contagem, somas). |

Expressões são escritas em Java. Exemplos:

- `$F{NOME}` — o valor do campo.
- `"Página " + $V{PAGE_NUMBER}` — texto junto com variável.
- `$F{QTD} * $F{PRECO}` — conta (com campos numéricos).
- `$F{OBS} == null ? "-" : $F{OBS}` — valor alternativo quando vazio.

### Assistente de expressões

O botão **fx** ao lado de cada expressão (e os dois cliques num campo) abrem o assistente: à esquerda, os campos, parâmetros e variáveis do relatório; no meio, funções prontas (texto, lógica, números, datas e máscaras de CNPJ, CPF, CEP, telefone e chave da NF-e). **Dois cliques** inserem no ponto do cursor. O botão **Conferir** aponta parênteses e aspas sem par e campos, parâmetros ou variáveis que não existem no relatório.

Em **Formato** você define como números e datas aparecem: `#,##0.00` (1.234,56), `dd/MM/yyyy` (30/11/2026).

No painel Dados, **dois cliques num campo** criam a coluna no Detalhe e o título no Cabeçalho da coluna, ao lado das que já existem.

## Variáveis, totais e grupos

Em *Dados → Fórmulas* (F7), *+ Nova fórmula → Total ou contagem*. Um total calcula algo ao longo das linhas: **soma**, **contagem**, média, menor e maior valor.

- **Total geral**: soma de `$F{VALOR}`, tipo BigDecimal, "volta a zero" nunca. Mostre no Resumo como `$V{TOTAL}`.
- **Subtotal**: a mesma soma, voltando a zero a cada grupo. Mostre no rodapé do grupo.

*+ Novo → Grupo* agrupa as linhas por um campo (ex.: cliente): o cabeçalho do grupo sai sempre que o valor muda, e o rodapé fecha o grupo. A janela já pode criar o subtotal no rodapé. Nas opções do grupo: nova página para cada grupo, repetir o cabeçalho em cada página, reiniciar a numeração das páginas e manter o grupo junto.

> **Atenção:** A consulta SQL precisa vir **ordenada** pelo campo do grupo (`ORDER BY`). Senão, o mesmo cliente aparece em vários grupos.

Renomear um campo, parâmetro, variável ou grupo atualiza todas as expressões que o usam. Parâmetros podem ter um **valor padrão**, usado quando o sistema não informa o valor.

## Estilos

Um estilo reúne fonte, tamanho, negrito, cores, alinhamento e formato com um nome (ex.: *Titulo*, *Valor*). Crie em *+ Novo → Estilo* e aplique em Propriedades → Estilo, para um ou vários elementos selecionados. Mudando o estilo, todos os elementos que o usam mudam juntos. O **estilo padrão** vale para os elementos sem estilo.

O que for definido no próprio elemento tem prioridade sobre o estilo. O botão *Usar só o estilo* tira a formatação própria do elemento.

## Conferir fórmulas

*Compilar → Conferir fórmulas* (F8) confere **todas as expressões** do relatório antes de compilar, com o mesmo compilador Java que o JasperReports usa. Os problemas aparecem em *Mensagens*; **um clique na mensagem leva ao elemento**. Quando a compilação falha, a conferência roda sozinha.

|  |  |
|---|---|
| **✘ Erro** | A compilação vai falhar. Ex.: `$F{VALOR} * 2` com BigDecimal (use `$F{VALOR}.multiply(new BigDecimal(2))`); "imprimir quando" que não é uma condição; código de barras com número (use `String.valueOf(...)`); campo que não existe. |
| **⚠ Atenção** | Compila, mas pode sair errado ou parar na impressão. Ex.: texto comparado com `==` (use `"S".equals($F{X})`); `new DecimalFormat("0.00").format($F{X})` com campo que pode vir vazio (o relatório inteiro para); `Integer.parseInt($F{X})` com um texto que não é número; formato de número num texto; total no título sem "avaliar no fim". |
| **• Dica** | Melhorias, como evitar a palavra "null" num texto montado com `+` ou em `$F{X}.trim()` e `$F{QTD} * 2` com o campo vazio. |

A conferência também aplica as **regras de layout e de consulta** que o JasperReports aplica ao compilar, para o erro aparecer antes: elemento que passa do fim da seção, da largura da moldura ou do item da lista; largura negativa; seções que não cabem na página; `$P{...}` na consulta sem parâmetro declarado. E avisa o que compila mas sai feio: elemento fora do papel, texto fixo que não cabe na caixa, textos um por cima do outro e fontes que só saem iguais no PDF se estiverem instaladas (as DejaVu sempre funcionam).

O assistente de expressões (fx) faz a mesma conferência enquanto você escreve e mostra o **tipo do resultado**. Funções como `TRIM` e `IF` são conferidas quando há uma versão do JasperReports instalada.

## Consulta SQL e banco de dados

O relatório guarda a **consulta SQL** e a lista de campos, mas **não guarda conexão nem senha** do banco. Quem fornece a conexão é o sistema que executa o relatório (por exemplo, o visualizador de relatórios do seu ERP).

Ao rodar, o JasperReports executa a consulta, associa cada coluna ao campo de mesmo nome e imprime o **Detalhe** uma vez por linha.

- `$P{NOME}` dentro da consulta vira um parâmetro seguro (bind).
- `$P!{NOME}` é colado como texto no SQL (use só para trechos como `ORDER BY`).

O botão *Criar campos a partir do SELECT* lê os nomes das colunas da consulta e cria os campos que faltam.

## Sub-relatórios

Um sub-relatório é um relatório comum, com o próprio **.jrxml**, encaixado dentro de outro. O relatório principal guarda só a caixa do sub-relatório e o caminho do **.jasper** dele, por exemplo `$P{SUBREPORT_DIR} + "itens.jasper"`.

- A caixa mostra o arquivo usado e **o desenho do sub-relatório**, quando o .jrxml dele está na mesma pasta. O painel Dados lista todos em *Sub-relatórios*.
- Nas propriedades, os **parâmetros passados** mostram os que o sub-relatório não tem (⚠) e os que ficam sem valor. **+ Parâmetro** oferece os parâmetros dele; **Passar os de mesmo nome** liga de uma vez os que têm o mesmo nome de um campo ou parâmetro daqui.
- **Valores devolvidos** trazem um resultado do sub-relatório para cá (ex.: o total dos itens), numa variável com cálculo *Sistema*.
- Sub-relatório novo: escreva o nome na expressão (ex.: `$P{SUBREPORT_DIR} + "itens.jasper"`) e use **Criar o .jrxml…**.
- Na [prévia real](#prévia-real-pdf), o sub-relatório que ainda não foi compilado (ou mudou depois do .jasper) é compilado na hora, só para a prévia.
- Selecionando a caixa, o painel Propriedades mostra o arquivo, a expressão, de onde vêm os dados e os parâmetros que o principal envia.
- **Dois cliques** na caixa (ou na lista) abrem o .jrxml do sub-relatório **numa aba nova**, na mesma janela. O JasperLivre procura o arquivo na pasta do principal, com o mesmo nome do .jasper, e pergunta onde ele está se não achar.

> **Atenção:** Cada sub-relatório é **compilado separadamente**: depois de alterá-lo, salve e compile na janela dele, e copie o .jasper novo para a mesma pasta do sistema onde está o original. Use a mesma versão do JasperReports do relatório principal.

## Listas e conjuntos de dados

A **lista** é a forma mais simples de repetir linhas que vêm de outra consulta dentro do relatório, como as **duplicatas** ou as **observações** de uma nota, sem criar um sub-relatório. Ela usa um **conjunto de dados** (subDataset): uma consulta com os seus próprios campos, parâmetros e variáveis, guardada no mesmo .jrxml.

1. Escolha a ferramenta **Lista** na paleta e clique na seção (geralmente o Detalhe ou o Resumo). Se ainda não houver, o JasperLivre cria o conjunto *Conjunto1*.
2. No painel Dados, em **Conjuntos de dados**, dê dois cliques no conjunto: escreva a consulta (ex.: `SELECT PARCELA, VENCIMENTO, VALOR FROM DUPLICATAS WHERE NOTA = $P{NUMERO_NOTA}`), use *Criar campos a partir do SELECT* e ajuste os tipos. Variáveis do conjunto (ex.: soma das parcelas) também são criadas ali.
3. Com a lista selecionada, em Propriedades: **Parâmetros passados** liga o parâmetro do conjunto a um valor do relatório (ex.: `NUMERO_NOTA = $F{NUMERO}`); **Valores devolvidos** copia uma variável do conjunto para uma variável do relatório com cálculo *Sistema* (ex.: total das duplicatas no rodapé).
4. Arraste ou crie campos **dentro** da lista. Eles usam os campos do conjunto, e o assistente (fx) mostra os campos certos para cada lugar.
- A caixa da lista mostra **um item**: o que estiver dentro dela se repete uma vez por linha. Em *Tamanho de cada item* você ajusta a altura; marcando *Repetir na horizontal*, os itens ficam lado a lado até a largura da lista.
- *De onde vêm as linhas*: a consulta do conjunto, com a conexão do relatório (o normal), ou uma **expressão** que já devolve os dados prontos.
- Renomear um campo do conjunto só muda as expressões de dentro das listas desse conjunto, mesmo que o relatório tenha um campo com o mesmo nome.
- Na [prévia real](#prévia-real-pdf), sem banco, as listas, tabelas e gráficos com consulta própria mostram 3 linhas de exemplo.

## Tabelas

A **tabela** mostra as linhas de um [conjunto de dados](#listas-e-conjuntos-de-dados) em colunas, com título em cima e, se quiser, totais embaixo. É o jeito mais rápido de pôr itens, parcelas ou lançamentos dentro de um relatório.

1. Prepare o conjunto de dados (painel Dados → *Conjuntos de dados*): consulta, campos e parâmetros.
2. Escolha a ferramenta **Tabela** e clique na seção. A tabela já vem com uma coluna para cada campo do conjunto (até caber).
3. Nas propriedades: **Parâmetros passados** (ex.: `PEDIDO = $F{NUMERO}`) e, em **Colunas**, o título, o conteúdo (botão *fx*), a largura, o **Total** (soma no rodapé das colunas), ◀ ▶ para mudar a ordem e ✕ para remover. **+ Coluna** acrescenta um campo ou uma expressão.
4. Em **Linhas da tabela**, ligue o cabeçalho da tabela, o rodapé das colunas ou o rodapé da tabela e ajuste a altura de cada linha.
- Clique no texto de uma célula na folha para mudar fonte, formato (ex.: `#,##0.00`) e alinhamento. Elementos podem ser criados ou arrastados para dentro das células.
- Todas as células de uma linha têm a mesma altura: quando uma cresce, a linha inteira acompanha. Arrastar a borda da tabela redistribui as colunas.
- Tabelas com grupos de colunas (feitas no Jaspersoft Studio) aparecem e são conferidas, mas a estrutura delas se edita na aba XML.

## Gráficos

Escolha a ferramenta **Gráfico** e clique na seção. Nas propriedades:

|  |  |
|---|---|
| **Tipo** | **Pizza** (a parte de cada categoria no total), **barras**, **barras empilhadas**, **linhas** ou **área**. Trocar o tipo mantém o título e os dados. |
| **Categoria** | O que agrupa os valores: uma barra, ponto ou fatia para cada valor diferente (ex.: `$F{CLIENTE}`, `$F{MES}`). |
| **Série** | O nome na legenda (ex.: `"Total"`), ou um campo para ter uma série por valor (ex.: `$F{ANO}`: uma barra por ano em cada categoria). |
| **Valor** | O número somado em cada categoria (ex.: `$F{VALOR}`). Precisa ser número. |
| **Dados** | Os do relatório (as linhas da consulta principal) ou um conjunto de dados, com parâmetros passados. |
| **Desenhar** | No **resumo**, "na hora". No **título** ou num cabeçalho, "no fim do relatório", porque ali os dados ainda não foram lidos. Num **rodapé de grupo**, o gráfico soma só o grupo. |

## Tabela cruzada

A **tabela cruzada** (crosstab) resume os dados em duas direções: por exemplo, vendas por **cliente** (linhas) e por **mês** (colunas), com o total de cada linha, de cada coluna e o geral. As linhas e as colunas são criadas na impressão, uma para cada valor encontrado.

1. Escolha a ferramenta **Tabela cruzada** e clique no **Resumo** (é lá que todos os dados já foram lidos).
2. Nas propriedades: **Linhas → Agrupar por** (ex.: `$F{CLIENTE}`), **Colunas → Agrupar por** (ex.: `$F{MES}`), **Valor** (ex.: `$F{VALOR}`) e o **Cálculo** (soma, contagem, média, maior, menor).
3. Ligue ou desligue os totais e ajuste o tamanho das células e dos cabeçalhos.

Dentro das células só existem as variáveis da própria tabela cruzada: `$V{CLIENTE}` (o grupo), `$V{VALOR_SOMA}` (o valor; nas células de total, ele já é o total). Campos (`$F{...}`) não funcionam ali, e a conferência avisa.

## Relatório novo: modelos e assistente

*Arquivo → Novo…* (Ctrl+N) abre o assistente:

|  |  |
|---|---|
| **Lista** | Uma linha por registro, títulos das colunas, totais no fim e "Página X de Y". |
| **Lista com grupos** | Os registros separados por um campo (ex.: cliente), com subtotal por grupo e total geral. |
| **Etiquetas** | Vários registros lado a lado (etiquetas, crachás): escolha quantas por linha e a altura. |
| **Ficha** | Um registro por página, com rótulo e valor de cada campo. |
| **Em branco** | Só a página e as seções básicas. |

Cole o **SELECT** e clique em **Ler campos do SELECT**: os campos aparecem com um título legível e o tipo deduzido pelo nome (valor, total, preço → Decimal; data → Data; qtd, número → Inteiro). Ajuste título, tipo e quais têm **Total**. O relatório sai com a fonte DejaVu Sans (que sempre funciona no PDF), formatos de número e data e o "Emitido em".

*Arquivo → Salvar como modelo…* guarda o relatório aberto como modelo seu (★ no assistente), por exemplo um cabeçalho padrão da empresa. Os modelos ficam em `.jasperlivre/modelos`, na pasta do usuário.

## Vários relatórios em abas

Cada relatório aberto ganha uma aba acima do designer: o principal e os sub-relatórios ficam na mesma janela. Abrir um arquivo que já está aberto só volta para a aba dele. O **•** no nome mostra alterações não salvas; o **×** (ou Ctrl+W, ou o botão do meio do mouse) fecha a aba, perguntando antes de descartar. Arrastar vários arquivos para a janela abre todos. Cada aba lembra a versão do JasperReports escolhida para ela.

## Perguntar ao Aprendiz

O botão **Perguntar ao Aprendiz**, no canto direito da barra (e no menu *Ajuda*), abre o **Aprendiz** (2.10 ou mais novo) ao lado do editor; se ele não estiver instalado, o botão oferece **Instalar o Aprendiz**: o editor baixa o instalador oficial, confere o SHA-256 e o abre (no Windows, com a permissão de administrador; no Linux, com a sua senha). Com o assistente aberto, você pede em português e ele executa aqui, como você faria pelos menus. Tudo fica no computador, sem internet.

|  |  |
|---|---|
| **cria um relatório novo com grupos em paisagem** | Pergunta o título e os campos (separados por vírgula), monta o relatório pelo assistente de relatório novo e abre numa aba nova. Com grupos, pergunta por qual campo separar. Os tipos dos campos são deduzidos pelo nome. |
| **põe o relatório em retrato** | Troca a orientação da página do relatório aberto. |
| **qual o sql do relatório?** | Mostra a consulta SQL inteira, com as quebras de linha e os comentários. |
| **quais são os campos?** | Lista os campos com os tipos. Também vale para os *parâmetros* (com o valor padrão) e as *variáveis* (com a expressão), e para um só: *qual a expressão da variável V_TOTAL?* |
| **descreve o relatório aberto** | Resume a página, as margens, a consulta SQL, os campos, os parâmetros, os grupos, os sub-relatórios e a última compilação. |
| **por que a compilação falhou?** | Traz as mensagens do compilador e, nos erros comuns, a causa mais provável. |
| **quais condições tem a consulta?** | Diz em português quais linhas o banco envia, o que acontece se os parâmetros vierem vazios e se o relatório tem filtro próprio. |
| **explica a fórmula MARGEM** | Diz o que a fórmula faz, o que ela usa e quem a usa, mesmo se for em Java. *Quais fórmulas tem o relatório?* lista todas. |
| **onde o campo VALOR é usado?** | Mostra do que o campo (ou parâmetro, fórmula ou tabela) depende e quem o usa. *Quais campos não são usados?* lista o que sobra. |
| **filtra por período pelo campo DATA** | Acrescenta a condição à consulta e cria a data inicial e a final (pede confirmação). Também: *filtra pelo campo CIDADE*, *filtra cliente que contém* e *filtra a partir de DATA*. |
| **filtra por período pelo campo DATA no Oracle** | O mesmo, escrito para o seu banco. O JasperLivre lembra da escolha. |
| **filtra por período pelo campo DATA com datas como texto** | Para o sistema que envia a data como texto: o parâmetro é criado como Texto e a consulta faz a conversão. |
| **muda a fórmula: DOBRO = {VALOR} * 3** | Troca a conta de uma fórmula que já existe e mostra como era (pede confirmação). |
| **tira a condição do campo DATA** | Tira da consulta as condições que usam o campo ou o parâmetro (pede confirmação) e diz qual parâmetro ficou sem uso. |
| **cria a fórmula: DOBRO = {VALOR} * 2** | Cria a fórmula em português, depois de conferir. Se um campo não existir, sugere o nome certo. |
| **abre as condições** | Abre a janela pedida: *tabelas*, *condições*, *fórmulas* ou *dependências*. Essas janelas também têm o botão **Perguntar ao Aprendiz**. |
| **quais as novidades?** | Conta o que mudou na versão instalada. |
| **adiciona o campo valor decimal** | Cria o campo e a coluna na tabela, no estilo da primeira coluna e com o formato brasileiro; estreita as colunas se a nova não couber. |
| **remove o campo cidade** | Apaga o campo, a coluna e o título dela. Pede confirmação. |
| **usa esta consulta: select ...** | Troca a consulta SQL (pede confirmação) e avisa as colunas sem campo. |
| **agrupa o relatório por cidade** | Cria um grupo pelo valor do campo, com o valor no cabeçalho de cada grupo. Avisa se a consulta não está ordenada por esse campo (sem `ORDER BY`, o mesmo valor aparece em grupos separados). |
| **adiciona o total de valor** | Soma o campo no fim do relatório (Resumo), abaixo da coluna dele. Com *por grupo*, põe o subtotal no rodapé do grupo. Só soma campo numérico. |
| **numera as páginas** | Põe *Página X de Y* no rodapé da página, com os dois campos certos (o total de páginas é calculado no fim). |
| **muda o título para Vendas do mês** | Troca o texto do título do relatório (ou cria o título, se não houver). |
| **cria o parâmetro data_inicial do tipo data** | Cria o parâmetro, para usar na consulta como `$P{data_inicial}`. |
| **confere as fórmulas do relatório** | Roda a conferência (F8) e resume os erros e avisos, sem compilar. |
| **compila o relatório** | Pede confirmação, salva e compila o `.jasper` com a versão escolhida na barra. Um relatório novo, ainda sem arquivo, é salvo na pasta `JasperLivre`, dentro da pasta do usuário. |

## Fontes no PDF

No PDF, o JasperReports só usa a fonte de verdade quando ela vem numa **extensão de fonte**: um .jar com os arquivos .ttf, junto do sistema que gera o relatório. Sem ela, o texto sai em Helvetica, as larguras mudam e textos que cabiam passam a ser cortados. *Relatório → Fontes…* mostra:

- as fontes que o relatório usa, quantos textos usam cada uma e como ela sai no PDF (sempre funciona, extensão instalada, só na tela, não instalada);
- **Trocar por…**: troca uma fonte por outra no relatório inteiro, inclusive nos estilos. DejaVu Sans é a mais parecida com Arial e sempre funciona;
- **Criar extensão de fonte…**: escolha os arquivos .ttf da fonte (normal, negrito, itálico); o JasperLivre gera o .jar, com a fonte embutida no PDF, e instala nas versões do JasperReports dele (compilar, conferir e prévia). Para o sistema, copie o .jar para a pasta onde está o `jasperreports-X.Y.Z.jar` e reinicie o sistema ou o visualizador.

A conferência (F8) avisa sobre fontes sem extensão na versão escolhida.

## Página, orientação e prévia de impressão

Em *Relatório → Configurar página* você escolhe o papel (A4, Carta, Ofício…), a **orientação** (retrato ou paisagem) e as margens. O designer mostra a folha no tamanho real (zoom 100%), com as margens em cinza e a área útil delimitada em azul.

O botão **Prévia** (F5) mostra um **esboço rápido** da página: título, cabeçalhos, o detalhe repetido, os totais e o rodapé no fim da folha. Os campos aparecem com dados de exemplo, ou com o CSV e os parâmetros escolhidos na [prévia real](#prévia-real-pdf). O *Imprimir quando*, a rotação dos textos, as bordas de cada lado e as linhas vazias removidas são respeitados. Quando uma expressão usa algo que o esboço não sabe calcular, aparece o nome do campo (`‹NOME›`) e o elemento é mostrado.

> **Atenção:** O esboço é desenhado pelo editor. Textos que esticam, sub-relatórios que crescem, quebras de página e totais por grupo só aparecem como no sistema na [prévia real](#prévia-real-pdf) (F6), gerada pelo JasperReports.

## Compilar e versões do JasperReports

O .jasper precisa ser compilado com a **mesma versão** (ou compatível) do JasperReports usada pelo sistema que imprime. Escolha a versão na barra de ferramentas. Ao abrir um relatório, o JasperLivre lê a versão registrada no cabeçalho do .jrxml e seleciona a mesma, se estiver instalada.

Para descobrir a versão usada pelo seu sistema, procure o arquivo `jasperreports-X.Y.Z.jar` na pasta de instalação dele.

Em *Compilar → Gerenciar versões* você pode **importar** uma versão a partir de uma pasta que tenha o `jasperreports-X.Y.Z.jar` e suas dependências (por exemplo, a pasta do visualizador de relatórios do seu sistema).

**Formato do JasperReports 7.** Um relatório no formato 7 (`<element kind="...">`) abre no designer como qualquer outro e é gravado de volta no formato 7. Textos, campos, imagens, linhas, retângulos, elipses, molduras, sub-relatórios e quebras são editados normalmente. Gráficos, tabelas, listas, tabelas cruzadas e códigos de barras aparecem como caixas com o nome do tipo: dá para movê-los e redimensioná-los, e o conteúdo deles é editado pela aba XML. Nesses relatórios, as ferramentas que criam esses elementos ficam desligadas. Para compilar e gerar a prévia, escolha uma versão 7.x do JasperReports.

> **Atenção:** Se o relatório usar algo que o editor ainda não conhece fora dos elementos (por exemplo, partes de um livro de relatórios), ele abre só para editar pela aba XML, como antes, e a barra de status diz o que faltou.

**Compilar tudo** (Ctrl+F9) compila o relatório aberto e todos os sub-relatórios `.jrxml` que ele usa, inclusive os sub-relatórios dos sub-relatórios.

## Prévia real (PDF)

*Compilar → Prévia real* (F6) gera o relatório com o **JasperReports de verdade**, na versão escolhida, e mostra as páginas. Assim você vê, antes de levar ao sistema, como ficam as quebras de página, os campos que esticam, o HTML, os formatos de número e data, os códigos de barras e o QR Code. Dá para salvar ou abrir o PDF.

Não há conexão com banco de dados. Os dados vêm de:

- **Dados de exemplo**: valores inventados a partir do nome e do tipo de cada campo (CNPJ, CEP, chave de acesso, UF, valores, datas). Escolha quantas linhas.
- **Arquivo CSV**: exporte o resultado do SELECT no SQL Developer, DBeaver ou Excel. A primeira linha tem os nomes dos campos; o separador pode ser `;` ou `,`. Números como `1.234,56` ou `1234.56`, datas como `19/11/2026` ou `2026-11-19`. Célula vazia = valor nulo. O botão *CSV modelo* gera a planilha com as colunas certas.

*Parâmetros…* define os valores dos parâmetros (a pasta dos sub-relatórios já vem preenchida com a pasta do relatório). As escolhas ficam guardadas para cada relatório.

> **Atenção:** Consultas próprias de sub-relatórios e listas precisam do banco e saem vazias na prévia. Sub-relatório ou imagem não encontrado fica em branco (ou vira um ícone), com um aviso.

## Comparar versões

*Arquivo → Comparar com…* compara o relatório aberto com outra versão: um `.jrxml` ou um `.jasper` (recuperado na hora). A comparação é pelo **conteúdo**: a ordem dos atributos, a indentação e os metadados do Jaspersoft Studio não contam.

À esquerda ficam as mudanças por assunto (opções, consulta SQL, campos, parâmetros, variáveis, grupos, estilos, seções e elementos), marcadas como **+** adicionado, **−** removido, **≠** alterado e **↔** movido. À direita, o **antes e depois** de cada propriedade. *Ir para o elemento* seleciona na folha; *Salvar relatório HTML* gera um arquivo para anexar à homologação ou enviar por e-mail.

## Recuperar o .jrxml de um .jasper

Perdeu o .jrxml e só tem o .jasper? Use *Arquivo → Recuperar .jrxml de um .jasper*, ou simplesmente abra o .jasper. O JasperLivre tenta ler o arquivo com cada versão do JasperReports instalada, grava o `.jrxml` ao lado (ou `nome-recuperado.jrxml`, se já existir um) e o abre, já com a versão que conseguiu ler selecionada. Sub-relatórios que só têm o .jasper também podem ser recuperados ao abri-los.

> **Atenção:** O .jrxml recuperado é equivalente ao original, mas sem os comentários e com a formatação do XML refeita pelo JasperReports.

## Tema claro e escuro

Em *Exibir → Tema*, ou no botão da lua na barra, escolha o tema **claro** ou **escuro**. A escolha fica salva. A folha continua branca nos dois, como no papel.

## Atalhos de teclado

|  |  |
|---|---|
| **Ctrl+N / Ctrl+O / Ctrl+S** | Novo (assistente) / Abrir / Salvar |
| **Ctrl+W** | Fechar a aba |
| **Ctrl+PageDown / Ctrl+PageUp** | Próxima aba / Aba anterior |
| **Ctrl+Shift+S** | Salvar como |
| **Ctrl+Z / Ctrl+Y** | Desfazer / Refazer |
| **Ctrl+C / Ctrl+X / Ctrl+V** | Copiar / Recortar / Colar elementos (também entre relatórios) |
| **Ctrl+A** | Selecionar todos os elementos |
| **Ctrl+D** | Duplicar os elementos selecionados |
| **Delete** | Excluir os elementos selecionados |
| **F2** | Editar o texto ou a expressão do elemento (no painel Dados: editar o item) |
| **Ctrl+] / Ctrl+[** | Trazer para a frente / Mandar para o fundo |
| **Alt (arrastando)** | Mover sem as guias de alinhamento |
| **Ctrl+F7 / Shift+F7** | Consulta: tabelas e campos / condições (quais linhas vêm) |
| **F7** | Fórmulas e filtro (lá dentro, Ctrl+Enter testa e Ctrl+S salva) |
| **F8** | Conferir fórmulas |
| **F6** | Prévia real (PDF); na janela da prévia, F5 gera de novo e PageUp/PageDown trocam de página |
| **Ctrl+Shift+setas** | Alinhar à esquerda, direita, topo ou base |
| **Setas / Shift+setas** | Mover 1 / 10 pontos |
| **Esc** | Cancelar a ferramenta ou limpar a seleção |
| **Ctrl+= / Ctrl+- / Ctrl+0** | Aumentar zoom / Diminuir zoom / Tamanho real |
| **Ctrl+roda do mouse** | Zoom |
| **Ctrl+F / F3** | Buscar no XML / Próximo |
| **F5** | Alternar entre Designer e Prévia |
| **F9 / Ctrl+F9** | Compilar / Compilar tudo (com sub-relatórios) |
| **F1** | Esta ajuda |

## Dúvidas comuns

### "Element bottom reaches outside band area"

Algum elemento passa da altura da seção. O JasperLivre aumenta a seção automaticamente ao mover elementos; se o erro aparecer, aumente a altura da seção indicada.

### "Field not found" / "Parameter not found"

Uma expressão usa um campo ou parâmetro que não existe. Crie-o no painel Dados ou corrija o nome (maiúsculas e minúsculas fazem diferença).

### "Long cannot be cast to Date" ou "Erro ao converter o parâmetro"

O relatório funciona na prévia, mas falha no sistema: ele envia a data como **texto** e não consegue convertê-la para o tipo do parâmetro. O caminho mais curto: em [Condições da consulta](#condições-da-consulta-quais-linhas-vêm), crie a condição do período com **O sistema envia a data como texto** marcado. Se preferir escrever, deixe o parâmetro com o tipo **Texto**, sem valor padrão, e converta na consulta. No Oracle: `COLUNA >= TO_DATE($P{DATA_INI}, 'DD/MM/YYYY')` e, para incluir o último dia inteiro, `COLUNA < TO_DATE($P{DATA_FIM}, 'DD/MM/YYYY') + 1`. Alguns sistemas também leem a expressão do **valor padrão** como se fosse um texto digitado; se o erro mostrar a expressão, tire o valor padrão desse parâmetro.

### "O arquivo mudou no disco"

Outro programa (ou outra janela do JasperLivre) gravou o mesmo `.jrxml` depois que você o abriu. Para não perder o que foi feito lá, salve com outro nome e use *Comparar com…*; substitua só se tiver certeza.

### O sistema não abre o .jasper novo

Provavelmente a versão usada para compilar é diferente da versão do sistema. Compile com a mesma versão do `jasperreports-X.Y.Z.jar` do sistema.

### Onde ficam as versões importadas?

Na pasta do usuário: `%APPDATA%\JasperLivre` no Windows e `~/.config/jasperlivre` no Linux.

### O programa deu um erro: o que mando no relato?

Os erros ficam registrados, com os detalhes técnicos, no arquivo `erros.log` da mesma pasta. Ele abre pelo menu *Ajuda > Registro de erros*; anexe-o ao relato do problema no GitHub. O registro fica só no seu computador e nunca é enviado.

JasperLivre é software livre (licença MIT). JasperReports® é marca de seus respectivos donos; a biblioteca JasperReports é distribuída sob a licença LGPL. O visual usa o FlatLaf (Apache 2.0); códigos de barras e QR Code usam Barbecue (BSD) e ZXing (Apache 2.0).
