**JasperLivre 0.23.1**: o que há de novo
- **Conferência sem alarme falso** em expressões como `new java.text.SimpleDateFormat("dd/MM/yyyy").parse($P{DATA})`.
- **Ajuda** para quando o sistema envia a data como texto (*Long cannot be cast to Date*).

Na 0.23.0:
- **O caminho dos dados** aparece no alto das janelas: tabelas, condições, fórmulas e folha. As duas primeiras rodam no banco; as outras, no relatório.
- **Condições da consulta** (Shift+F7): o WHERE em português, montado pelas listas, com período de datas, parâmetros criados na hora e a simulação do parâmetro vazio.
- **Leitura das fórmulas em Java** (F7): embaixo do código, o editor diz em português o que a fórmula faz.
- **Período** com a escrita do seu banco: Oracle, PostgreSQL, Firebird, MySQL ou SQL Server.
- **Funções** `telefone({FONE})` e `chave_nfe({CHAVE})`.
- **Aviso no filtro do relatório** quando a regra pode ir para a consulta.
- **Aprendiz**: pergunte *quais condições tem a consulta?*, *explica a fórmula NOME*, *onde o campo NOME é usado?*, ou peça *filtra por período pelo campo DATA*, *tira a condição do campo DATA* e `cria a fórmula: DOBRO = {VALOR} * 2`.
