# JasperLivre

Editor **livre e gratuito** de relatórios **JasperReports**: abre, edita (visualmente ou em XML) e **compila** arquivos `.jrxml` em `.jasper`, com a mesma versão da biblioteca usada pelo seu sistema.

Feito para quem precisa manter relatórios Jasper sem depender do Jaspersoft Studio, que deixou de ter o código aberto a partir da versão 6.21.

## Instalação

Baixe **um único arquivo** na página de [Releases](../../releases) e execute:

| Sistema | Arquivo | Como instalar |
|---|---|---|
| Windows 10/11 | `JasperLivre-X.Y.Z.exe` | Dois cliques. Instala para todos os usuários em *Arquivos de Programas*, com atalho no Menu Iniciar e na Área de Trabalho. |
| Debian, Ubuntu, Mint | `jasperlivre_X.Y.Z_amd64.deb` | `sudo apt install ./jasperlivre_X.Y.Z_amd64.deb` |
| Fedora, openSUSE, RHEL | `jasperlivre-X.Y.Z-1.x86_64.rpm` | `sudo dnf install ./jasperlivre-X.Y.Z-1.x86_64.rpm` |

O instalador já traz **tudo** de que o programa precisa: o Java, o compilador e as versões do JasperReports listadas em [`empacotamento/versoes.txt`](empacotamento/versoes.txt). Não é preciso instalar nada antes. No Linux, o programa fica em `/opt/jasperlivre` e aparece no menu de aplicativos. Nos dois sistemas, os arquivos `.jrxml` passam a abrir com o JasperLivre.

## O que ele faz

- **Designer no formato da página**: a folha aparece no tamanho real (A4, Carta, Ofício… em retrato ou paisagem), com margens, réguas em centímetros e as seções empilhadas como no Crystal Reports.
- **Prévia da página**: mostra como uma página impressa vai ficar, com o detalhe repetido e o rodapé no fim da folha.
- **Editar elementos**: textos, campos (expressões), linhas e retângulos. Dá para arrastar, redimensionar, mover entre seções, ajustar fonte, alinhamento, cores, bordas e formato de números e datas.
- **Dados**: consulta SQL, campos, parâmetros e variáveis. Dois cliques num campo criam a coluna no relatório, e os campos podem ser gerados a partir do `SELECT`.
- **XML**: o mesmo relatório em texto, sempre sincronizado com o designer.
- **Compilar** (F9, ou automaticamente ao salvar) com a versão escolhida do JasperReports. Ao abrir um relatório, o programa detecta a versão com que ele foi criado.
- **Importar versões**: use a pasta de bibliotecas do seu sistema (onde estiver o `jasperreports-X.Y.Z.jar`) para compilar exatamente com a mesma versão dele.
- **Ajuda integrada** (F1), dicas em todos os botões, desfazer/refazer ilimitado.

> O designer visual trabalha com o formato **JasperReports 6.x**. Relatórios no formato 7.x podem ser editados e compilados pela aba XML.

## Gerar os instaladores

Os instaladores são gerados automaticamente pelo GitHub Actions ([`.github/workflows/instaladores.yml`](.github/workflows/instaladores.yml)). Para publicar uma versão, crie uma tag:

```bash
git tag v0.2.0 && git push origin v0.2.0
```

Também dá para gerar localmente. Isso exige JDK 21+ e Maven, e só quem gera o instalador precisa deles:

```bash
# Linux (.deb e/ou .rpm) — requer fakeroot e/ou rpm-build
./empacotamento/construir.sh

# Windows (.exe) — requer WiX Toolset
powershell -ExecutionPolicy Bypass -File empacotamento\construir.ps1
```

## Desenvolvimento

O editor não tem dependências: é Java 17+ com Swing.

```bash
mvn package
java -jar target/jasperlivre.jar
```

Para compilar relatórios durante o desenvolvimento, coloque as versões do JasperReports em `build/conteudo/jasperreports/<versão>/`. O `construir.sh` já faz isso.

```
src/main/java/jano/jasperlivre/
  App.java                 ponto de entrada (e modo --compilar)
  Janela.java              janela principal, menus, arquivos
  Designer.java            área de desenho, réguas, prévia
  Relatorio.java           modelo do .jrxml (DOM) + desfazer/refazer
  PainelPropriedades.java  painel da direita
  PainelDados.java         painel da esquerda (SQL, campos, parâmetros)
  Compilador.java          versões do JasperReports e compilação
  DialogoPagina.java       papel, orientação e margens
  DialogoVersoes.java      importar/remover versões
  Ajuda.java + ajuda.html  guia de uso
  Icones.java              ícones vetoriais
empacotamento/             scripts e arquivos dos instaladores
```

### Como a compilação funciona

Cada versão do JasperReports fica numa pasta própria. Ao compilar, o editor inicia uma JVM separada só com a pasta da versão escolhida no classpath e chama `JasperCompileManager.compileReportToFile` por reflexão. Assim, várias versões convivem sem conflito, e o editor funciona tanto com 6.x quanto com 7.x.

## Licenças

- **JasperLivre**: MIT (veja [LICENSE](LICENSE)).
- **JasperReports Library**, incluída nos instaladores: LGPL v3, © Cloud Software Group / Jaspersoft. JasperReports® é marca registrada de seus donos. Este projeto não é afiliado a eles.
- **Java embutido** (Eclipse Temurin / OpenJDK): GPL v2 com Classpath Exception.
