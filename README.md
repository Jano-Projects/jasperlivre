<div align="center">

<img src="empacotar/icone/jasperlivre.png" width="112" alt="Ícone do JasperLivre: uma folha de relatório azul">

# JasperLivre

**Editor livre de relatórios JasperReports.**

Edita o `.jrxml` **no formato da página impressa**, como no Crystal Reports,
e compila o `.jasper` com **a mesma versão da biblioteca usada pelo seu sistema**.

[![Testes](https://github.com/Jano-Projects/jasperlivre/actions/workflows/testes.yml/badge.svg)](https://github.com/Jano-Projects/jasperlivre/actions/workflows/testes.yml)
[![Lançamento](https://github.com/Jano-Projects/jasperlivre/actions/workflows/lancamento.yml/badge.svg)](https://github.com/Jano-Projects/jasperlivre/actions/workflows/lancamento.yml)
[![Versão](https://img.shields.io/github/v/release/Jano-Projects/jasperlivre?label=vers%C3%A3o&color=2f6fb2)](https://github.com/Jano-Projects/jasperlivre/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Jano-Projects/jasperlivre/total?label=downloads&color=1c2b33)](https://github.com/Jano-Projects/jasperlivre/releases)
![Plataformas](https://img.shields.io/badge/plataformas-Windows%20%7C%20Debian%20%7C%20Ubuntu%20%7C%20Fedora-6b7280)
![Java](https://img.shields.io/badge/Java-17%2B%20(embutido)-ED8B00?logo=openjdk&logoColor=white)
![Offline](https://img.shields.io/badge/execu%C3%A7%C3%A3o-100%25%20offline-0e6b5a)
[![Licença: MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-2f6fb2)](LICENSE)

[**Baixar**](https://github.com/Jano-Projects/jasperlivre/releases/latest) · [Como usar](#como-usar) · [Como funciona](docs/arquitetura.md) · [Desenvolver](docs/desenvolvimento.md)

<img src="docs/capturas/designer.png" width="760" alt="O designer do JasperLivre: a folha A4 com as seções Título, Cabeçalho da coluna, grupo, Detalhe, Rodapé e Resumo, um campo selecionado e o painel de propriedades">

</div>

---

## Sumário

- [A ideia](#a-ideia) · [O que ele faz](#o-que-ele-faz) · [Como instalar](#como-instalar) · [Como usar](#como-usar)
- [Versões do JasperReports](#versões-do-jasperreports) · [Como funciona](#como-funciona) · [Estrutura do repositório](#estrutura-do-repositório)
- [Desenvolver](#desenvolver) · [Documentação](#documentação) · [Autor](#autor) · [Licença](#licença)

---

> **1.0 é a versão LTS**, de suporte prolongado: recebe só correções, sem mudar o que já funciona. É a indicada para o uso no dia a dia. [O que mudou](CHANGELOG.md) · [Como funcionam as versões](CONTRIBUTING.md#versões)

## A ideia

Muitos ERPs e sistemas internos imprimem com **JasperReports**: o relatório é um `.jrxml` (o fonte, em XML)
compilado num `.jasper`. A ferramenta oficial para editar esses arquivos, o Jaspersoft Studio, **fechou o código
a partir da versão 6.21**. Já a biblioteca JasperReports continua livre (LGPL).

O JasperLivre resolve o dia a dia de quem mantém esses relatórios: abrir o `.jrxml`, ajustar o layout vendo a
página como ela vai sair na impressora e gerar o `.jasper` com **a mesma versão** que o sistema usa, para que
ele abra sem surpresas. Tudo com software livre, rodando no seu computador.

## O que ele faz

- **Página no formato de impressão**: a folha em tamanho real (A4, A3, A5, Carta, Ofício ou personalizado), **retrato ou paisagem**, com margens, réguas em centímetros e as seções empilhadas: título, cabeçalhos, grupos, detalhe, rodapés e resumo.
- **Prévia da página** (F5): um esboço rápido, com dados de exemplo ou do CSV, que respeita o *Imprimir quando*, a rotação dos textos e as bordas. O resultado exato é o da prévia real (F6).
- **Elementos**: textos, campos, linhas, retângulos, elipses, **imagens** (mostradas de verdade), **molduras**, **listas**, **tabelas**, **tabelas cruzadas**, **gráficos**, **código de barras**, **QR Code**, **sub-relatórios** e **quebras de página**, numa paleta ao lado da folha. Dá para mover entre seções e para dentro de molduras, redimensionar pelas alças, e a seção cresce sozinha quando o elemento não cabe.
- **Seleção múltipla**: alinhar, igualar tamanhos e distribuir (menu *Formatar*, Ctrl+Shift+setas), e **copiar e colar entre relatórios**, levando junto os campos e parâmetros usados.
- **Prévia real** (F6): o relatório gerado pelo próprio JasperReports, com dados de exemplo ou de um **CSV** (sem banco), páginas na tela e PDF.
- **Comparar versões**: o que mudou entre dois relatórios (`.jrxml` ou `.jasper`), com antes e depois de cada propriedade e relatório em HTML para a homologação.
- **Fórmulas em português** (F7): filtro do relatório, valores, totais e *imprimir quando* numa janela só, como no Crystal Reports. Escreva `se {VALOR} > 1000 então "Alto" senão "Normal"`, veja a validação na hora e **teste linha a linha no próprio JasperReports** antes de salvar.
- **Tabelas e campos da consulta** (Ctrl+F7): acrescente e tire tabelas, colunas e condições do `SELECT` sem escrever SQL; o campo e a coluna na folha são criados junto.
- **Condições da consulta** (Shift+F7): quais linhas o banco envia, em português e em grupos (*todas precisam valer* ou *qualquer uma basta*). Monte pelas listas, crie os parâmetros junto e **simule o que acontece quando um deles vem vazio**. Serve também para o sistema que envia a data como texto.
- **O caminho dos dados** no alto de cada janela: o que roda no banco, o que roda no relatório e onde cada regra deve ficar.
- **Mapa de dependências**: quem usa o quê, da tabela do banco até o texto na folha, e o que sai junto antes de tirar qualquer coisa.
- **Conferir fórmulas** (F8): todas as expressões compiladas com os tipos dos campos, como o JasperReports faz, com erros em português e um clique para ir ao elemento. Pega também armadilhas que só aparecem na impressão (campo nulo, texto com `==`, total no título, "Página X de Y") e os erros de layout que o JasperReports só mostra ao compilar (elemento fora da seção, da moldura ou da lista, parâmetro da consulta não declarado).
- **Variáveis, grupos e estilos**: somas, contagens e subtotais por grupo, grupos com nova página e cabeçalho repetido, estilos aplicados a vários elementos. Renomear um campo atualiza todas as expressões.
- **Impressão**: campos que esticam, elementos que descem junto, "avaliar no fim do relatório", o que fazer sem dados, colunas para etiquetas.
- **Assistente de expressões** (*fx*): campos, parâmetros, variáveis e funções prontas (texto, datas, números, máscaras de CNPJ, CPF, CEP e chave da NF-e), com conferência de parênteses, aspas e nomes.
- **Texto com HTML** (e *styled* e RTF), desenhado no designer como sai na impressão, e **"imprimir quando"** em qualquer elemento.
- **Propriedades**: fonte, estilo, alinhamento, cores, borda e formatos prontos de moeda, porcentagem, números e datas, em milímetros.
- **Dados**: consulta SQL, campos, parâmetros e variáveis. Dois cliques num campo criam a coluna, e os campos podem ser gerados a partir do `SELECT`.
- **Pelo Aprendiz** (Ponte Jano): com o [Aprendiz](https://github.com/Jano-Projects/aprendiz-dev) instalado, o botão *Perguntar ao Aprendiz* abre o assistente ao lado, e você pede em português:
  - *cria um relatório novo com grupos em paisagem*: ele pergunta o título e os campos e monta o relatório pelo mesmo assistente do *Arquivo → Novo…*;
  - *qual o sql do relatório?*, *quais são os campos?* (ou os parâmetros, ou as variáveis), *descreve o relatório aberto* e *por que a compilação falhou?*: consulta o relatório aberto, sem mudar nada, e explica os erros comuns em português;
  - *quais condições tem a consulta?*, *explica a fórmula MARGEM*, *onde o campo VALOR é usado?*, *quais campos não são usados?* e *quais as novidades?*: explica o relatório, mesmo com fórmulas em Java;
  - *filtra por período pelo campo DATA*, *tira a condição do campo DATA* e `cria a fórmula: DOBRO = {VALOR} * 2`: cria a condição com os parâmetros, ou a fórmula já conferida;
  - *adiciona o campo valor decimal*, *remove o campo cidade* e *usa esta consulta: select ...*: edita o relatório aberto (cada pedido se desfaz com um Ctrl+Z);
  - *agrupa por cidade*, *adiciona o total de valor por grupo*, *numera as páginas*, *muda o título para Vendas do mês* e *cria o parâmetro data_inicial do tipo data*;
  - *confere as fórmulas do relatório*, *põe o relatório em paisagem* e *salva e compila*.

  O que grava, apaga ou troca a consulta pede confirmação antes, e *o que posso pedir aqui?* lista as ações.
- **Listas e conjuntos de dados**: repita linhas de outra consulta dentro do relatório (duplicatas, observações) sem sub-relatório. A consulta, os campos e as variáveis do conjunto ficam no painel Dados; os parâmetros passados e os valores devolvidos, nas propriedades da lista.
- **Tabelas**: colunas com título, conteúdo, largura e total no rodapé, editadas nas propriedades; as células também são editáveis na folha.
- **Gráficos**: pizza, barras, barras empilhadas, linhas e área, com os dados do relatório ou de um conjunto, desenhados na folha com o tipo escolhido.
- **Tabela cruzada**: totais por linha e coluna (cliente × mês), com soma, contagem ou média, conferida com as variáveis próprias dela.
- **Sub-relatórios**: a caixa mostra o desenho do sub-relatório e o arquivo usado, as propriedades mostram os parâmetros e a origem dos dados, e dois cliques abrem o `.jrxml` dele numa aba da mesma janela.
- **Relatório novo com assistente**: lista, lista com grupos e subtotais, etiquetas, ficha ou em branco, com os campos lidos do `SELECT`; e modelos seus (*Salvar como modelo*).
- **Vários relatórios em abas**, com o sub-relatório aberto na mesma janela.
- **Fontes no PDF**: quais fontes o relatório usa e como saem no PDF, trocar uma fonte por outra e **criar a extensão de fonte** (.jar) a partir dos arquivos .ttf.
- **Aba Estrutura** com todas as seções e elementos, guias de alinhamento ao arrastar e frente/fundo.
- **Aba XML** sempre sincronizada com o designer, com busca e substituição (Ctrl+F).
- **Recuperar o `.jrxml` de um `.jasper`**: abra o `.jasper` e o programa tenta cada versão instalada até conseguir ler.
- **Compilar** (F9, ou ao salvar) com a versão escolhida, ou **compilar tudo** com os sub-relatórios (Ctrl+F9). Ao abrir, a versão com que o relatório foi feito é **selecionada sozinha**.
- **Visual moderno** (FlatLaf) com **tema claro e escuro**.
- **Ajuda completa** (F1), dicas em todos os botões, desfazer e refazer.

<table>
<tr>
<td><img src="docs/capturas/previa-paisagem.png" alt="Prévia de uma página em paisagem, com o detalhe repetido e o rodapé no fim da folha"></td>
<td><img src="docs/capturas/designer-escuro.png" alt="O designer no tema escuro, com logotipo, QR Code, código de barras e texto em HTML"></td>
</tr>
<tr>
<td><img src="docs/capturas/formulas.png" alt="A janela de fórmulas: uma condição em português, válida, e o resultado de cada linha calculado pelo JasperReports"></td>
<td><img src="docs/capturas/tabelas-campos.png" alt="Tabelas e campos: as tabelas do banco à esquerda, as da consulta com as colunas à direita e o SQL embaixo"></td>
</tr>
<tr>
<td><img src="docs/capturas/condicoes.png" alt="Condições da consulta em português, em grupos, com a simulação dos parâmetros ao lado e o trecho marcado no SQL"></td>
<td><img src="docs/capturas/dependencias.png" alt="Mapa de dependências: do que um item depende e quem o usa"></td>
</tr>
<tr>
<td><img src="docs/capturas/previa-real.png" alt="Prévia real: o relatório gerado pelo JasperReports com dados de exemplo"></td>
<td><img src="docs/capturas/comparar.png" alt="Comparar versões: as mudanças entre duas versões de um relatório de pedidos, com antes e depois"></td>
</tr>
<tr>
<td><img src="docs/capturas/novo-relatorio.png" alt="O assistente de relatório novo: modelo lista com grupos, campos lidos do SELECT com título, tipo e total"></td>
<td><img src="docs/capturas/fontes.png" alt="Fontes do relatório: cada fonte, quantos textos a usam e como sai no PDF, com Trocar por e Criar extensão de fonte"></td>
</tr>
<tr>
<td colspan="2"><img src="docs/capturas/tabela-grafico.png" alt="Uma tabela de itens com total no rodapé e um gráfico de pizza no resumo, com as propriedades do gráfico: tipo, título, conjunto de dados, categoria e valor"></td>
</tr>
<tr>
<td><img src="docs/capturas/tabela-cruzada.png" alt="Uma tabela cruzada no resumo, com cliente nas linhas, data nas colunas e totais, e as propriedades dela"></td>
<td><img src="docs/capturas/subrelatorio.png" alt="A caixa do sub-relatório mostrando o desenho dele, com os parâmetros passados e os valores devolvidos nas propriedades"></td>
</tr>
<tr>
<td colspan="2"><img src="docs/capturas/lista.png" alt="Uma lista com as duplicatas no detalhe: o conjunto de dados no painel Dados e, nas propriedades, o parâmetro passado, o valor devolvido e o tamanho de cada item"></td>
</tr>
<tr>
<td colspan="2"><img src="docs/capturas/conferencia.png" alt="Conferência das fórmulas: a aba Estrutura à esquerda e, nas mensagens, os erros e avisos de cada expressão com o trecho marcado"></td>
</tr>
</table>

## Como instalar

Baixe o instalador do seu sistema na [página de lançamentos](https://github.com/Jano-Projects/jasperlivre/releases/latest):

| Sistema | Arquivo | Como instalar |
|---|---|---|
| **Windows 10/11** | `JasperLivre-…-instalador-windows.exe` | Dois cliques e siga as telas. Instala para todos os usuários, com atalhos no Menu Iniciar e na Área de Trabalho. |
| **Debian / Ubuntu / Mint** | `jasperlivre_…_amd64.deb` | Dois cliques, ou `sudo apt install ./jasperlivre_…_amd64.deb` |
| **Fedora** | `jasperlivre-…-1.x86_64.rpm` | Dois cliques, ou `sudo dnf install ./jasperlivre-…-1.x86_64.rpm` |
| **macOS** (Apple Silicon, experimental) | `JasperLivre-…-macos-arm64.dmg` | Abra o `.dmg` e arraste o JasperLivre para **Aplicativos**. Na primeira vez, clique nele com o botão direito (ou Control + clique) e escolha **Abrir** (veja abaixo). |

**macOS:** o aplicativo ainda não é assinado nem autenticado pela Apple (isso exige uma conta paga de desenvolvedor),
então o macOS avisa que não pode verificar o desenvolvedor. Abrir pelo botão direito > **Abrir** libera o programa
uma vez; se o aviso disser que o aplicativo "está danificado", rode no Terminal
`xattr -dr com.apple.quarantine /Applications/JasperLivre.app`. O instalador é testado automaticamente (o `.dmg` é
montado, os arquivos e a versão são conferidos e um relatório é compilado com cada versão do JasperReports), mas
ainda não foi usado num Mac de verdade: por isso, "experimental". Relatos são bem-vindos nas issues.

O instalador traz **tudo**: o Java, o editor e as versões do JasperReports. Não é preciso instalar nada antes,
e o programa funciona **sem internet**. Os arquivos `.jrxml` passam a abrir com o JasperLivre em dois cliques.

## Como usar

1. **Abra** o `.jrxml` (Ctrl+O, dois cliques no arquivo ou arrastando para a janela). Antes de mexer num relatório em produção, guarde uma cópia do `.jrxml` e do `.jasper`.
2. **Edite** no designer: clique num elemento para ver as propriedades à direita, arraste para mover e use as alças para redimensionar. Para criar, escolha o elemento na paleta na barra e clique na folha.
3. **Confira** na prévia (F5). Para mudar para paisagem: *Relatório › Configurar página*.
4. **Salve** (Ctrl+S). Com *Compilar ao salvar* ligado, o `.jasper` é gerado ao lado do `.jrxml`.
5. **Copie o `.jasper`** para o sistema que imprime o relatório.

| Atalho | Faz |
|---|---|
| `Ctrl+S` / `F9` | Salvar / Compilar |
| `F5` | Designer ↔ Prévia da página |
| `Ctrl+Z` / `Ctrl+Y` | Desfazer / Refazer |
| `Setas` / `Shift+Setas` | Mover 1 / 10 pontos |
| `Ctrl+C` / `Ctrl+X` / `Ctrl+V` | Copiar / Recortar / Colar (também entre relatórios) |
| `Ctrl+D` / `Delete` | Duplicar / Excluir |
| `Ctrl+Shift+Setas` | Alinhar os selecionados |
| `F8` | Conferir fórmulas |
| `F6` | Prévia real (PDF) |
| `Ctrl+F9` | Compilar com os sub-relatórios |
| `Ctrl+9` / `Ctrl+0` | Página inteira na janela / Tamanho real |
| `F1` | Guia completo |

## Versões do JasperReports

O `.jasper` precisa ser compilado com a mesma versão (ou compatível) do JasperReports usada pelo sistema que
imprime. Para descobrir qual é, procure o arquivo `jasperreports-X.Y.Z.jar` na pasta de instalação do sistema.

- O instalador já traz as versões listadas em [`empacotar/versoes-jasperreports.txt`](empacotar/versoes-jasperreports.txt).
- Qualquer outra pode ser **importada** em *Compilar › Gerenciar versões*, a partir da pasta onde está o `jasperreports-X.Y.Z.jar`. Todas as bibliotecas daquela pasta são copiadas.
- Relatórios no **formato 7.x** abrem no designer e são gravados de volta no formato 7. Textos, campos, imagens, formas, molduras, sub-relatórios e quebras são editados normalmente. Gráficos, tabelas, listas, tabelas cruzadas e códigos de barras desse formato são movidos e redimensionados no designer, e o conteúdo deles é editado na aba XML. Para compilar, use uma versão 7.x.

## Como funciona

```
 relatorio.jrxml ──► modelo (XML em árvore) ◄── designer · propriedades · dados · aba XML
                                │
                                │ salvar + compilar
                                ▼
     Java embutido, numa JVM separada, só com a versão escolhida do JasperReports no classpath
                                │
                                ▼
            JasperCompileManager.compileReportToFile ──► relatorio.jasper
```

- **Nada se perde**: o que o editor não conhece (estilos, componentes, sub-relatórios) continua intacto no arquivo.
- **Versões isoladas**: cada versão do JasperReports fica numa pasta. Por isso várias convivem sem conflito, e o mesmo editor compila para 6.x e 7.x.
- **Sem banco de dados**: o relatório guarda a consulta SQL, mas quem conecta no banco é o sistema que imprime.

Detalhes e decisões em [docs/arquitetura.md](docs/arquitetura.md).

## Estrutura do repositório

```
src/main/java/jano/jasperlivre/
├── App.java                  ponto de entrada (--compilar, --recuperar, --conferir, --prever, --comparar, --versao)
├── Janela.java               janela principal: menus, barra, abas, arquivos
├── AcoesDaPonte.java         o que o Aprendiz pede ao editor pela Ponte Jano
├── LeituraJava.java          conta em português o que uma fórmula em Java faz (só leitura)
├── Designer.java             a folha: seções, elementos, réguas, prévia
├── Relatorio.java            modelo do .jrxml (XML em árvore) + desfazer/refazer, em camadas:
│   RelatorioBase → Dados → Criacao → Tabelas → Graficos → Relatorio
├── Formato7.java             tradução do formato 7 do JasperReports (ida e volta)
├── PainelPropriedades.java   painel da direita (um ou vários elementos)
├── DialogoExpressao.java     assistente de expressões
├── Conferencia.java          conferência das fórmulas (compilador Java embutido)
├── Previa.java               prévia real: dados (CSV/exemplo) e geração com o JasperReports
├── DialogoPrevia.java        janela da prévia real
├── Comparacao.java           comparação de versões pelo conteúdo
├── DialogoComparacao.java    janela da comparação
├── PainelEstrutura.java      aba Estrutura: seções e elementos
├── PainelDados.java          painel da esquerda: SQL, campos, parâmetros, variáveis, grupos, estilos
├── Compilador.java           versões do JasperReports e compilação
├── DialogoPagina.java        papel, orientação e margens
├── DialogoVersoes.java       importar e remover versões
├── Ajuda.java                janela de ajuda (ajuda.html, em resources/)
├── Tema.java                 FlatLaf, tema claro e escuro e cores da folha
└── Icones.java               ícones desenhados em código
ferramentas/
├── compilar.sh               gera build/entrada/jasperlivre.jar (versão do arquivo VERSAO)
├── baixar-dependencias.sh    baixa o FlatLaf para build/dependencias/
├── baixar-jasperreports.sh   baixa as versões da biblioteca para build/conteudo/
├── baixar-exemplos-jasperreports.sh  exemplos do JasperReports para o teste de ida e volta
├── testar.sh                 modelo, interface, compilação real e ida e volta
├── notas-da-versao.py        texto da página de Releases, tirado do CHANGELOG.md
└── configurar-github.sh      proteções, segurança e rótulos do repositório no GitHub
testes/                       testes do modelo, fumaça da interface e relatórios de exemplo
empacotar/                    ícone e instaladores (linux.sh: .deb e .rpm · windows.ps1: .exe · macos.sh: .dmg)
.github/                      testes a cada envio; instaladores, homologação e release a cada tag;
                              modelos de issue e de pull request; Dependabot
docs/                         arquitetura, desenvolvimento, homologação e capturas
```

## Desenvolver

```sh
bash ferramentas/baixar-dependencias.sh          # uma vez: FlatLaf (Maven)
bash ferramentas/compilar.sh                     # gera build/entrada/jasperlivre.jar (JDK 17+)
bash ferramentas/baixar-jasperreports.sh         # uma vez: versões do JasperReports (Maven)
java -jar build/entrada/jasperlivre.jar          # abre o editor
bash ferramentas/baixar-exemplos-jasperreports.sh  # uma vez: exemplos do JasperReports (git)
bash ferramentas/testar.sh                       # modelo, interface, compilação real e ida e volta
```

Empacotar, publicar uma versão e o passo a passo completo: [docs/desenvolvimento.md](docs/desenvolvimento.md).

## Documentação

O [índice da documentação](docs/README.md) indica por onde começar conforme o que você quer fazer.

| Para quem usa | Técnico |
|---|---|
| [Como usar](#como-usar) e o [guia de uso](docs/guia-de-uso.md) (o mesmo da tecla **F1**) | [Arquitetura](docs/arquitetura.md): o modelo, o designer e a compilação |
| [Versões do JasperReports](#versões-do-jasperreports) | [Desenvolvimento](docs/desenvolvimento.md): compilar, testar, empacotar e publicar |
| [Mudanças](CHANGELOG.md) | [Homologação](docs/homologacao.md): como cada versão é conferida |
| [Segurança](SECURITY.md): o que o programa faz no seu computador | [Como contribuir](CONTRIBUTING.md) · [Código de conduta](CODE_OF_CONDUCT.md) |

## Autor

**Victor Hugo dos Santos Correa**, desenvolvedor Oracle PL/SQL. [LinkedIn](https://www.linkedin.com/in/victor-hsc) · [GitHub @Jano-Projects](https://github.com/Jano-Projects)

## Licença

Copyright © 2026 Victor Hugo dos Santos Correa.

[MIT](LICENSE): você pode usar, estudar, modificar e redistribuir, inclusive em projetos comerciais, mantendo o aviso de copyright.

Componentes de terceiros, distribuídos com os instaladores:
[JasperReports Library](https://github.com/TIBCOSoftware/jasperreports) (LGPL-3.0, © Cloud Software Group; JasperReports® é marca de seus donos, e este projeto não é afiliado a eles) e
o Java embutido, [Eclipse Temurin / OpenJDK](https://adoptium.net) (GPL-2.0 com Classpath Exception),
o visual [FlatLaf](https://github.com/JFormDesigner/FlatLaf) (Apache-2.0) e, para códigos de barras e QR Code,
[Barbecue](https://barbecue.sourceforge.net) (BSD) e [ZXing](https://github.com/zxing/zxing) (Apache-2.0);
as fontes DejaVu do pacote `jasperreports-fonts` (licença livre da DejaVu).
