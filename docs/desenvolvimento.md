# Desenvolvimento

## Requisitos

| Para | Precisa de |
|---|---|
| Compilar e rodar o editor | JDK 17 ou mais novo |
| Baixar as versões do JasperReports | Maven 3.6+ e internet |
| Testar a interface sem tela | `xvfb-run` (pacote `xvfb`) |
| Gerar os pacotes Linux | JDK 21+, `fakeroot` (.deb) e `rpm` (.rpm) |
| Gerar o instalador do Windows | JDK 24+ (recomendado: 25) e WiX Toolset 3, 4 ou 5 (no Windows) |

No Debian/Ubuntu: `sudo apt install openjdk-21-jdk maven xvfb fakeroot rpm`.

## Compilar e abrir

```bash
bash ferramentas/baixar-dependencias.sh      # uma vez: FlatLaf em build/dependencias/
bash ferramentas/compilar.sh                 # gera build/entrada/jasperlivre.jar (+ FlatLaf ao lado)
bash ferramentas/baixar-jasperreports.sh     # uma vez: versões em build/conteudo/jasperreports/
bash ferramentas/baixar-exemplos-jasperreports.sh  # uma vez: exemplos do JasperReports em build/exemplos-jr/ (git)
java -jar build/entrada/jasperlivre.jar testes/relatorios/pedidos.jrxml
```

Também dá para abrir o `pom.xml` numa IDE (IntelliJ, Eclipse, VS Code) e rodar `jano.jasperlivre.App`.
Sem o FlatLaf no classpath, o programa abre com o visual padrão do Swing. Nesse caso a versão aparece como `dev`, porque o `versao.txt` é gerado pelo `compilar.sh` a partir do arquivo `VERSAO`.

## Testar

```bash
bash ferramentas/testar.sh
```

| Etapa | O que confere |
|---|---|
| 1. Modelo | `testes/TestesModelo.java`: ler, editar, desfazer e gravar `.jrxml`; ordem do schema; seções, grupos, campos e consulta; elementos novos, molduras, listas, tabelas, gráficos, tabelas cruzadas, sub-relatórios e conjuntos de dados, alinhar, copiar e colar, conferência de expressões e de layout. Grava `build/testes/*.jrxml` (e `build/testes/com-erros/`, com erros de propósito) |
| 2. Interface | `testes/FumacaInterface.java`: abre a janela com um relatório, desenha o designer, cria os elementos novos, seleciona vários, alinha, copia e cola, troca o tema, liga a prévia, abre a aba XML e a ajuda. Qualquer exceção reprova |
| 3. Compilação real | Compila `testes/relatorios/*.jrxml` e os gerados na etapa 1 (inclusive código de barras e QR Code) com **cada versão** do JasperReports baixada |
| 4. Recuperação | Recupera o `.jrxml` de um `.jasper` compilado na etapa 3 e o compila de novo |
| 5. Conferência × compilação | Todo relatório compilado na etapa 3 passa pela conferência das fórmulas (`--conferir`) sem nenhum erro |
| 5b. Erros de layout | O JasperReports recusa os relatórios de `build/testes/com-erros/` com os mesmos erros que a conferência aponta (seção, moldura, item da lista, célula da tabela e da tabela cruzada, parâmetro da consulta) |
| 6. Prévia real | Gera PDF e páginas (`--prever`) com cada versão: dados de exemplo, CSV (`testes/dados/pedidos.csv`), código de barras, QR Code, grupos, subDataset, lista, tabela, gráficos, tabela cruzada, sub-relatório compilado na hora, os modelos do assistente e uma fonte com extensão (se a Liberation Sans estiver instalada) |
| 7. Ida e volta | `testes/IdaEVolta.java` com os relatórios do projeto e com os **exemplos do próprio JasperReports** (`demo/samples`, ~140 do formato 6 e ~136 do formato 7, tags em `empacotar/exemplos-jasperreports.txt`): abre no editor, desenha a folha, grava sem mexer e confere que o XML tem o mesmo conteúdo, que gravar de novo dá o mesmo texto, que a comparação de versões não vê diferença e que editar tudo e desfazer volta ao gravado. Com cada versão do JasperReports: ele lê o original e o gravado e chega ao mesmo relatório, e o gravado compila sempre que o original compila. Os relatórios do formato 7 são traduzidos para o formato 6 ao abrir e de volta ao gravar (`Formato7`): a ida e volta tem de dar o mesmo XML, mover todos os elementos tem de chegar ao formato 7, e o JasperReports 6 tem de aceitar a tradução. Os exemplos são LGPL e não entram no repositório: ficam só em `build/exemplos-jr/` |
| 1b, 2b e 8. Baterias | `testes/baterias/`: comparam o editor com o JasperReports em milhares de casos sorteados com semente fixa, então uma falha sempre se repete |

| Bateria | O que compara |
|---|---|
| `BateriaConferencia` | os erros e avisos do F8 com o que o compilador recusa e com o que derruba a impressão |
| `BateriaPrevia` | os valores da prévia rápida com os da impressão |
| `BateriaFormulas` | fórmulas em português sorteadas: a prévia, o Java gerado e a volta para o português |
| `BateriaEdicoes` | edições ao acaso, desfazer, refazer, gravar e reabrir: o XML volta igual |
| `BateriaConsulta` | tirar e acrescentar tabelas, colunas e condições em `testes/dados/consultas.sql` |
| `BateriaPonte` | cada ação do manifesto com pedidos certos, incompletos e inválidos: o recusado não muda nada |
| `BateriaTela` | cliques, teclas e menus ao acaso, sem exceção nem travamento |

As etapas rodam em paralelo, com um registro para cada uma em `build/testes/logs/`. `TRABALHOS=1 bash ferramentas/testar.sh` roda uma por vez.

Ao achar um relatório que o editor não trata bem, coloque uma cópia **sem dados sensíveis** em `testes/relatorios/`. Ele passa a ser compilado em todos os testes e entra na ida e volta. Para testar a ida e volta com uma pasta sua (sem copiar nada para o repositório):

```bash
java -cp "build/entrada/jasperlivre.jar:build/testes/classes:build/conteudo/jasperreports/6.21.3/*" IdaEVolta /caminho/dos/relatorios
```

## Empacotar

```bash
bash empacotar/linux.sh                                       # saida/*.deb e saida/*.rpm
powershell -ExecutionPolicy Bypass -File empacotar\windows.ps1  # saida\JasperLivre-X.Y.Z-instalador-windows.exe
```

As versões do JasperReports incluídas estão em [`empacotar/versoes-jasperreports.txt`](../empacotar/versoes-jasperreports.txt), uma por linha.

## Publicar uma versão

1. Atualize o arquivo `VERSAO` (ex.: `0.3.0`).
2. Escreva a seção `## 0.3.0 — data` no `CHANGELOG.md`. Ela vira o texto da página de Releases. Para conferir: `python3 ferramentas/notas-da-versao.py`.
3. Commit, tag e envio:
   ```bash
   git commit -am "JasperLivre 0.3.0"
   git tag v0.3.0
   git push && git push origin v0.3.0
   ```
4. O workflow **Lançamento** testa, gera os instaladores, homologa em Debian, Ubuntu, Fedora e Windows e só então publica. Acompanhe com `gh run watch`.

Se a tag não bater com o arquivo `VERSAO`, o lançamento para no primeiro passo.

## Configurar o repositório no GitHub

Uma vez, ou sempre que quiser reaplicar: descrição, tópicos, só *squash merge*, proteção da `main` e das tags, segurança (Dependabot, varredura de segredos, CodeQL, aviso em sigilo) e rótulos.

```bash
bash ferramentas/configurar-github.sh
```

## Onde ficam os dados do usuário

| O quê | Windows | Linux |
|---|---|---|
| Programa | `C:\Program Files\JasperLivre` | `/opt/jasperlivre` |
| Versões do JasperReports do instalador | `C:\Program Files\JasperLivre\jasperreports` (ou dentro de `app`) | `/opt/jasperlivre/lib/jasperreports` |
| Versões importadas | `%APPDATA%\JasperLivre\jasperreports` | `~/.config/jasperlivre/jasperreports` |
| Preferências (janela, zoom, recentes, versão escolhida) | Registro: `HKCU\Software\JavaSoft\Prefs\jano\jasperlivre` | `~/.java/.userPrefs/jano/jasperlivre` |
