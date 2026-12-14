#!/usr/bin/env python3
"""
Gera docs/guia-de-uso.md a partir da ajuda do programa (src/main/resources/jano/jasperlivre/ajuda.html).

A ajuda (F1) é a fonte: o guia do GitHub é só uma cópia em Markdown, para quem quer ler antes de
instalar. Assim as duas nunca ficam diferentes.

    python3 ferramentas/gerar_guia.py              # grava docs/guia-de-uso.md
    python3 ferramentas/gerar_guia.py --conferir   # só confere (sai com erro se estiver desatualizado)

Só usa a biblioteca padrão do Python.
"""
from __future__ import annotations

import re
import sys
from html.parser import HTMLParser
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
AJUDA = RAIZ / "src/main/resources/jano/jasperlivre/ajuda.html"
DESTINO = RAIZ / "docs/guia-de-uso.md"
AVISO = ("> Este guia é a mesma ajuda que o JasperLivre mostra na tecla **F1**, convertida para o GitHub.\n"
         "> Gerado por `ferramentas/gerar_guia.py` a partir de `src/main/resources/jano/jasperlivre/ajuda.html`:\n"
         "> **não edite à mão**; mude a ajuda e rode o script.\n")
CAIXAS = {"dica": "**Dica:**", "cuidado": "**Atenção:**"}


def ancora_github(titulo: str) -> str:
    """O id que o GitHub dá a um título: minúsculas, sem pontuação, espaços viram hífens."""
    return re.sub(r"[^\w\- ]", "", titulo.strip().lower()).replace(" ", "-")


class Conversor(HTMLParser):
    def __init__(self, ancoras: dict[str, str]) -> None:
        super().__init__(convert_charrefs=True)
        self.ancoras = ancoras            # name do <a name> → âncora do GitHub
        self.saida: list[str] = []        # blocos prontos
        self.texto: list[str] = []        # texto do bloco atual
        self.listas: list[list] = []      # pilha: ["ul"|"ol", contador]
        self.tabela: list[list[tuple[bool, str]]] | None = None
        self.celula: list[str] | None = None
        self.celula_th = False
        self.caixa: str | None = None
        self.link: str | None = None
        self.no_style = False
        self.no_titulo: int | None = None

    # ------------------------------------------------------------------ texto
    def _alvo(self) -> list[str]:
        return self.celula if self.celula is not None else self.texto

    def handle_data(self, dados: str) -> None:
        if self.no_style:
            return
        self._alvo().append(re.sub(r"\s+", " ", dados))

    def _fechar_bloco(self, prefixo: str = "") -> None:
        txt = re.sub(r"\s+", " ", "".join(self.texto)).strip()
        self.texto = []
        if txt:
            self.saida.append(("bloco", prefixo + txt))

    # ------------------------------------------------------------------ tags
    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        a = dict(attrs)
        if tag == "style":
            self.no_style = True
        elif tag in ("h1", "h2", "h3"):
            self._fechar_bloco()
            self.no_titulo = int(tag[1])
        elif tag == "p":
            self._fechar_bloco()
            self.caixa = CAIXAS.get(a.get("class") or "")
        elif tag in ("ul", "ol"):
            self._fechar_item()
            self.listas.append([tag, 0])
        elif tag == "li":
            self._fechar_item()
            self.listas[-1][1] += 1
        elif tag == "table":
            self._fechar_bloco()
            self.tabela = []
        elif tag == "tr" and self.tabela is not None:
            self.tabela.append([])
        elif tag in ("th", "td") and self.tabela is not None:
            self.celula, self.celula_th = [], tag == "th"
        elif tag == "b":
            self._alvo().append("**")
        elif tag == "i":
            self._alvo().append("*")
        elif tag == "code":
            self._alvo().append("`")
        elif tag == "br":
            self._alvo().append(" ")
        elif tag == "a" and a.get("href"):
            href = a["href"]
            if href.startswith("#"):
                href = "#" + self.ancoras.get(href[1:], href[1:])
            self.link = href
            self._alvo().append("[")

    def handle_endtag(self, tag: str) -> None:
        if tag == "style":
            self.no_style = False
        elif tag in ("h1", "h2", "h3") and self.no_titulo:
            self._fechar_bloco("#" * self.no_titulo + " ")
            self.no_titulo = None
        elif tag == "p":
            self._fechar_bloco(f"> {self.caixa} " if self.caixa else "")
            self.caixa = None
        elif tag == "li":
            self._fechar_item()
        elif tag in ("ul", "ol"):
            self._fechar_item()
            self.listas.pop()
        elif tag in ("th", "td") and self.celula is not None:
            txt = re.sub(r"\s+", " ", "".join(self.celula)).strip().replace("|", "\\|")
            self.tabela[-1].append((self.celula_th, txt))
            self.celula = None
        elif tag == "table" and self.tabela is not None:
            self.saida.append(("bloco", self._tabela(self.tabela)))
            self.tabela = None
        elif tag == "b":
            self._alvo().append("**")
        elif tag == "i":
            self._alvo().append("*")
        elif tag == "code":
            self._alvo().append("`")
        elif tag == "a" and self.link is not None:
            self._alvo().append(f"]({self.link})")
            self.link = None

    def _fechar_item(self) -> None:
        if not self.listas:
            return
        txt = re.sub(r"\s+", " ", "".join(self.texto)).strip()
        self.texto = []
        if txt:
            tipo, n = self.listas[-1]
            recuo = "   " * (len(self.listas) - 1)
            self.saida.append(("item", f"{recuo}{n}. {txt}" if tipo == "ol" else f"{recuo}- {txt}"))

    @staticmethod
    def _tabela(linhas: list[list[tuple[bool, str]]]) -> str:
        linhas = [l for l in linhas if l]
        colunas = max(len(l) for l in linhas)
        if all(th for th, _ in linhas[0]):
            cab, corpo = [t for _, t in linhas[0]], linhas[1:]
        else:
            cab, corpo = [""] * colunas, linhas
        def linha(c: list[str]) -> str:
            c = c + [""] * (colunas - len(c))
            return "| " + " | ".join(c) + " |"
        def negrito_th(l):
            return [f"**{t}**" if th and t else t for th, t in l]
        partes = [linha(cab), "|" + "---|" * colunas]
        partes += [linha(negrito_th(l)) for l in corpo]
        return "\n".join(partes)


def gerar() -> str:
    html = AJUDA.read_text(encoding="utf-8")
    versao = (RAIZ / "VERSAO").read_text(encoding="utf-8").strip()
    # Versão: o guia do GitHub acompanha o código da main, então diz qual versão descreve.
    html = html.replace("@VERSAO@", versao)
    # 1º passo: <a name="x"></a> dentro dos títulos → âncora do GitHub de cada título
    ancoras = {}
    for m in re.finditer(r"<h[23]><a name=\"([^\"]+)\"></a>(.*?)</h[23]>", html, re.S):
        texto = re.sub(r"<[^>]+>", "", m.group(2))
        ancoras[m.group(1)] = ancora_github(texto)
    c = Conversor(ancoras)
    c.feed(html)
    c.close()
    c._fechar_bloco()
    # Itens seguidos de uma lista ficam colados; os outros blocos, separados por linha em branco.
    md, anterior = "", None
    for i, (tipo, texto) in enumerate(c.saida):
        if i == 2:
            md += "\n\n" + AVISO.rstrip("\n")   # o aviso vem logo depois do título e da versão
        sep = "" if anterior is None else ("\n" if tipo == anterior == "item" else "\n\n")
        md += sep + texto
        anterior = tipo
    return md.strip() + "\n"


def main() -> int:
    md = gerar()
    if "--conferir" in sys.argv:
        atual = DESTINO.read_text(encoding="utf-8") if DESTINO.exists() else ""
        if atual != md:
            print("docs/guia-de-uso.md está desatualizado: rode python3 ferramentas/gerar_guia.py")
            return 1
        print("docs/guia-de-uso.md em dia com a ajuda (F1)")
        return 0
    DESTINO.write_text(md, encoding="utf-8")
    print(f"gravado {DESTINO.relative_to(RAIZ)} ({len(md.splitlines())} linhas)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
