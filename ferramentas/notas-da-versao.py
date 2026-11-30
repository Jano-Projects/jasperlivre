#!/usr/bin/env python3
"""Monta o texto da página de Releases de uma versão do JasperLivre.

Junta três partes:
  1. o trecho da versão no CHANGELOG.md (de "## X.Y.Z" até o próximo "## ");
  2. a tabela "Como instalar", com o nome real de cada arquivo da versão;
  3. como conferir os arquivos (SHA256SUMS.txt).

Uso:  python3 ferramentas/notas-da-versao.py 0.2.1 > notas.md
O workflow de lançamento chama este script; rodar à mão serve para conferir o texto antes da tag.
"""
import pathlib
import re
import sys

RAIZ = pathlib.Path(__file__).resolve().parent.parent
REPO = "Jano-Projects/jasperlivre"


def trecho_do_changelog(versao: str) -> str:
    texto = (RAIZ / "CHANGELOG.md").read_text(encoding="utf-8")
    m = re.search(rf"^## {re.escape(versao)}\b.*?$(.*?)(?=^## |\Z)", texto, re.M | re.S)
    if not m:
        sys.exit(f"CHANGELOG.md não tem a seção '## {versao}'. Escreva as mudanças antes de criar a tag.")
    return m.group(1).strip()


def main() -> None:
    v = sys.argv[1] if len(sys.argv) > 1 else (RAIZ / "VERSAO").read_text().strip()
    base = f"https://github.com/{REPO}/releases/download/v{v}"
    print(f"""**Editor livre de relatórios JasperReports.** Edita o `.jrxml` no formato da página impressa e compila o `.jasper` com a mesma versão da biblioteca usada pelo seu sistema.

## Novidades

{trecho_do_changelog(v)}

## Como instalar

| Sistema | Arquivo | Como instalar |
|---|---|---|
| **Windows 10/11** | [JasperLivre-{v}-instalador-windows.exe]({base}/JasperLivre-{v}-instalador-windows.exe) | Dois cliques e siga as telas. Instala para todos os usuários e cria atalhos no Menu Iniciar e na Área de Trabalho. Se o SmartScreen avisar: *Mais informações › Executar assim mesmo*. |
| **Debian / Ubuntu / Mint** | [jasperlivre_{v}_amd64.deb]({base}/jasperlivre_{v}_amd64.deb) | Dois cliques, ou `sudo apt install ./jasperlivre_{v}_amd64.deb` |
| **Fedora** | [jasperlivre-{v}-1.x86_64.rpm]({base}/jasperlivre-{v}-1.x86_64.rpm) | Dois cliques, ou `sudo dnf install ./jasperlivre-{v}-1.x86_64.rpm` |

O instalador traz **tudo**: o Java, o editor e o JasperReports {versoes()}. Não é preciso instalar nada antes. Outras versões da biblioteca podem ser importadas pelo programa (*Compilar › Gerenciar versões*).

## Conferir os arquivos

O `SHA256SUMS.txt` traz a soma de cada arquivo. No Linux, na pasta dos downloads: `sha256sum -c --ignore-missing SHA256SUMS.txt`. No Windows: `Get-FileHash .\\JasperLivre-{v}-instalador-windows.exe` no PowerShell, e compare com o arquivo.

Antes da publicação, os pacotes foram instalados, conferidos e removidos automaticamente em Debian, Ubuntu e Fedora, e cada um compilou um relatório de verdade com o Java e as bibliotecas que instalou. No Windows, o aplicativo do instalador foi conferido e compilou o mesmo relatório ([homologação](https://github.com/{REPO}/blob/main/docs/homologacao.md)).""")


def versoes() -> str:
    linhas = (RAIZ / "empacotar" / "versoes-jasperreports.txt").read_text(encoding="utf-8").splitlines()
    vs = [l.strip() for l in linhas if l.strip() and not l.strip().startswith("#")]
    return " e ".join(", ".join(vs).rsplit(", ", 1))


if __name__ == "__main__":
    main()
