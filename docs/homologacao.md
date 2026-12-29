# Homologação por plataforma

Cada versão do JasperLivre é conferida de dois jeitos que se completam: o automático confere os
instaladores antes de qualquer publicação, e o manual confere o que só uma pessoa vê (o ícone,
a janela abrindo, um relatório real do dia a dia).

## Automática (GitHub Actions)

O workflow [Lançamento](../.github/workflows/lancamento.yml) monta os instaladores e, **antes de
publicar**, confere cada um. Se alguma plataforma falhar, a versão não é publicada.

| Plataforma | Máquina | O que é conferido |
|---|---|---|
| Testes | `ubuntu-22.04` | modelo do relatório, baterias que comparam o editor com o JasperReports, interface numa tela virtual e compilação real dos relatórios de teste com cada versão do JasperReports |
| Programa instalado | `ubuntu-22.04` | o `.deb` instala; `--versao` bate com o arquivo `VERSAO`; o FlatLaf está instalado; a interface abre com o **Java instalado** numa tela virtual, sem exceções |
| Debian (estável) | `debian:stable` | o `.deb` instala num sistema **sem as pastas de menu de um desktop**; programa, Java embutido, ícone e versões do JasperReports em `/opt/jasperlivre`; atalho do menu sem terminal e com o `.jrxml` associado; versão certa; **compila um relatório** com o Java e as bibliotecas instaladas, em cada versão; a remoção apaga o programa |
| Ubuntu (LTS) | `ubuntu:latest` | o mesmo, com o `.deb` |
| Ubuntu (mais recente) | `ubuntu:rolling` | o mesmo, com o `.deb` |
| Fedora (mais recente) | `fedora:latest` | o mesmo, com o `.rpm` |
| Windows | `windows-2022` | o aplicativo que vai dentro do instalador tem `JasperLivre.exe`, Java e editor; versão certa; **compila um relatório** com o Java embutido, em cada versão do JasperReports; depois o `.exe` é instalado, o programa **abre pelo `JasperLivre.exe`** (o mesmo do ícone) e é desinstalado |

No Windows, as telas do assistente e os atalhos ficam no roteiro manual abaixo: a instalação automática é silenciosa
e roda como administrador. Vale abrir o programa também com um usuário comum, porque o `JasperLivre.exe` não é assinado
e a proteção do computador pode responder "Acesso negado".

A cada envio para a `main` e em cada pull request, o workflow [Testes](../.github/workflows/testes.yml)
roda as etapas de `ferramentas/testar.sh`.

Para homologar sem publicar: aba **Actions › Lançamento › Run workflow**. O resumo da execução
traz uma linha por plataforma, e os instaladores ficam em *Artifacts*.

## Manual: roteiro

Para cada versão publicada, em cada sistema disponível (máquina real ou virtual). Marque o que
funcionou e anote o que não funcionou.

### Instalação

- [ ] O instalador abre com dois cliques (no Windows, o SmartScreen pode avisar: *Mais informações › Executar assim mesmo*).
- [ ] No Windows, pede permissão de administrador e oferece a pasta de instalação e o atalho na Área de Trabalho.
- [ ] O JasperLivre aparece no menu de aplicativos (e na Área de Trabalho, no Windows), **com o ícone**.
- [ ] Dois cliques num arquivo `.jrxml` abrem o JasperLivre com ele.

### Uso

- [ ] Abrir um relatório real, de preferência um que já está em produção.
- [ ] A versão do JasperReports certa aparece selecionada (mensagem na área *Mensagens*).
- [ ] Mover um elemento, mudar uma fonte, criar um campo, desfazer e refazer.
- [ ] Criar uma imagem, um código de barras e um QR Code; selecionar vários e alinhar; copiar um elemento para outro relatório.
- [ ] Trocar para o tema escuro e voltar (*Exibir › Tema*).
- [ ] Conferir fórmulas (F8) num relatório real: clicar numa mensagem leva ao elemento.
- [ ] Prévia real (F6) com dados de exemplo e com um CSV exportado do banco; abrir o PDF.
- [ ] Comparar com… uma versão anterior do mesmo relatório (`.jrxml` e `.jasper`) e salvar o relatório HTML.
- [ ] Criar um grupo com subtotal e uma variável de total; compilar e imprimir pelo sistema.
- [ ] Criar uma lista com um conjunto de dados (consulta com um parâmetro passado pela lista), campos dentro dela e um valor devolvido; conferir (F8), compilar e imprimir pelo sistema.
- [ ] Arquivo → Novo…: criar uma lista com grupos a partir de um SELECT real, ver na prévia real, ajustar e salvar como modelo.
- [ ] Abrir o principal e um sub-relatório (dois cliques na caixa): os dois em abas; alterar o sub-relatório, salvar, voltar ao principal e compilar tudo.
- [ ] Relatório → Fontes…: criar a extensão da fonte usada pela empresa, conferir o PDF da prévia e levar o .jar para a pasta do JasperReports do sistema.
- [ ] Criar uma tabela cruzada (cliente × mês) no resumo, conferir (F8) e ver na prévia real.
- [ ] Num relatório com sub-relatório: conferir os parâmetros na caixa, devolver um total para o rodapé, prévia real (o sub-relatório compila sozinho) e "Compilar tudo" (Ctrl+F9).
- [ ] Criar uma tabela de itens com total numa coluna e um gráfico (pizza e barras) no resumo; ver na prévia real (F6), compilar e imprimir pelo sistema.
- [ ] Abrir um `.jasper` e conferir o `.jrxml` recuperado.
- [ ] Trocar para paisagem em *Relatório › Configurar página* e conferir a prévia (F5).
- [ ] Salvar (Ctrl+S): o `.jasper` é gerado ao lado do `.jrxml`.
- [ ] **O sistema que imprime** (ERP ou visualizador) abre o `.jasper` novo e imprime certo.
- [ ] Num sistema que envia a data como texto: criar o período com *O sistema envia a data como texto*, imprimir e conferir o primeiro e o último dia.
- [ ] Com o relatório aberto, alterar o `.jrxml` em outro programa e salvar: o aviso aparece e *Cancelar* não grava.
- [ ] Importar uma versão em *Compilar › Gerenciar versões*, a partir da pasta de bibliotecas do sistema.

### Relatórios reais

Os relatórios de teste do repositório não cobrem tudo o que aparece em produção. A cada versão,
abra no editor, compile e **imprima pelo sistema que usa os relatórios** pelo menos:

- [ ] uma nota fiscal (DANFE) em retrato e uma em paisagem, com informações adicionais longas
  e com `markup="html"`: o quadro não pode passar para a página seguinte;
- [ ] um relatório com sub-relatórios encadeados (um sub-relatório dentro de outro);
- [ ] um relatório com grupos, subtotais e total geral, conferindo os valores contra o sistema;
- [ ] um relatório com código de barras ou QR Code, lido por um leitor de verdade;
- [ ] um relatório criado numa versão mais antiga do JasperReports e compilado na versão do sistema;
- [ ] no macOS (se tiver um Mac): instalar o `.dmg`, abrir pelo botão direito > Abrir, abrir e compilar um
  relatório, e conferir os atalhos com Command (⌘) e o menu na barra do sistema;
- [ ] um relatório do formato 7 (de preferência salvo pelo Jaspersoft Studio 7): mover um campo, gravar,
  compilar com uma versão 7.x e conferir no Studio (ou na impressão) que nada mais mudou.

Anote o nome do relatório e o resultado; um relatório que falhou vira caso de teste em
`testes/relatorios/` (sem dados reais da empresa).

### Remoção

- [ ] Windows: *Configurações › Aplicativos › JasperLivre › Desinstalar* remove o programa e os atalhos.
- [ ] Linux: `sudo apt remove jasperlivre` ou `sudo dnf remove jasperlivre` remove o programa e o item do menu.
