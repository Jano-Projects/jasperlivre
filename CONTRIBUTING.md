# Como contribuir

Sugestões, correções e relatórios que o editor ainda não entende são bem-vindos.

## Issues

Abra uma *issue* escolhendo o modelo:

- **Problema**: o JasperLivre não instala, não abre ou trava. Diga o sistema e como instalou.
- **Relatório**: um `.jrxml` que não abre, aparece errado no designer ou na prévia, ou não compila. Se puder, anexe o arquivo **sem dados sensíveis**.
- **Ideia**: um recurso novo ou uma melhoria no editor.

Falhas de segurança seguem a [política de segurança](SECURITY.md), e não vão em *issue* pública.

## Código

1. Leia [docs/desenvolvimento.md](docs/desenvolvimento.md): com `bash ferramentas/compilar.sh` você gera o programa e o abre com `java -jar build/entrada/jasperlivre.jar`.
2. Cada parte do editor fica numa classe (`Designer`, `PainelPropriedades`, `Relatorio`…). A [arquitetura](docs/arquitetura.md) explica como elas conversam.
3. Antes do *pull request*, rode:
   ```bash
   bash ferramentas/baixar-jasperreports.sh   # uma vez: as versões do JasperReports (precisa de Maven)
   bash ferramentas/baixar-exemplos-jasperreports.sh  # uma vez: exemplos do JasperReports (git)
   bash ferramentas/testar.sh                 # modelo, interface, compilação real e ida e volta
   ```
4. Atualize o `CHANGELOG.md`, a ajuda do programa (`ajuda.html`) e a documentação que o seu ajuste afeta. O modelo de *pull request* tem a lista.
5. O *pull request* só pode ser mesclado com a verificação **Testes do JasperLivre** aprovada. A mesclagem é sempre por *squash* (um commit por pull request), e o ramo é apagado em seguida: o repositório mantém só a `main`.

Participar do projeto implica seguir o [código de conduta](CODE_OF_CONDUCT.md).

## Versões

As versões seguem `MAIOR.MENOR.CORREÇÃO`, e cada release tem a tag `vX.Y.Z`:

- **MAIOR**: quando um `.jrxml` salvo por uma versão antiga deixa de abrir, ou o formato 7 do JasperReports passa a ser o padrão;
- **MENOR**: cada pacote de novidades publicado (elementos, propriedades, recursos do designer);
- **CORREÇÃO**: só conserto, sem novidade.

### A série 1.0 é LTS

LTS quer dizer suporte prolongado: é a versão para instalar e deixar em uso. As versões `1.0.x` recebem **só correções**, mesmo depois de sair uma `1.1`. Nelas não mudam o jeito de gravar o `.jrxml`, os atalhos, as versões do JasperReports que vêm no instalador nem as ações que o Aprendiz conhece. Uma correção entra na `1.0.x` com um teste que falha sem ela.

Trabalho em andamento fica num ramo, sem tag. A versão é publicada quando a tag chega ao GitHub: veja [Publicar uma versão](docs/desenvolvimento.md#publicar-uma-versão).
