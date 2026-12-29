# Segurança

## Como avisar sobre uma falha

Não abra uma *issue* pública. Use **[Reportar uma vulnerabilidade](https://github.com/Jano-Projects/jasperlivre/security/advisories/new)**, na aba *Security* do repositório. A mensagem fica visível só para quem mantém o projeto.

Diga o que acontece, como reproduzir, qual versão e qual sistema você usa. A resposta vem em alguns dias, e a correção sai numa versão nova com crédito para quem avisou, se você quiser.

## O que o JasperLivre faz no seu computador

- **Roda offline.** O Java e as bibliotecas vão dentro do instalador. O programa não acessa a internet, não tem conta, não coleta dados e não manda nada para servidor nenhum.
- **Não se conecta ao seu banco de dados.** O relatório guarda a consulta SQL, mas a conexão é feita pelo sistema que imprime o relatório. O JasperLivre só lê e grava o `.jrxml` e gera o `.jasper`.
- **Compila numa JVM separada**, com o Java do próprio programa e só as bibliotecas da versão escolhida do JasperReports. Compilar um `.jrxml` executa o compilador Java sobre as **expressões** do relatório: abra e compile apenas relatórios de origem confiável, como faria no Jaspersoft Studio.
- **Arquivos que ele grava**: o `.jrxml` e o `.jasper`, onde você escolher; as preferências (janela, zoom, arquivos recentes), no registro do usuário (Windows) ou em `~/.java` (Linux); e as versões que você importar, em `%APPDATA%\JasperLivre` (Windows) ou `~/.config/jasperlivre` (Linux).
- **Instala para todos os usuários**: em *Arquivos de Programas* (Windows, pede permissão de administrador) ou em `/opt/jasperlivre` (Linux).
- **Os instaladores não são assinados digitalmente.** O Windows (SmartScreen) pode avisar na primeira vez. Baixe só da [página de Releases](https://github.com/Jano-Projects/jasperlivre/releases) e, se quiser, confira o arquivo com o `SHA256SUMS.txt` publicado junto.

## Versões que recebem correção

A versão mais recente e a série **1.0 (LTS)**, sempre na última correção (`1.0.x`). As versões 0.x não recebem mais correções: atualize para a 1.0.
