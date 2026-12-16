#!/usr/bin/env bash
# Baixa os relatórios de exemplo do próprio JasperReports (demo/samples) para o teste de ida e volta.
#
# Os exemplos são do projeto JasperReports (LGPL) e NÃO fazem parte do repositório do JasperLivre:
# ficam só em build/exemplos-jr/<versão>/, baixados direto do GitHub do JasperReports.
#
#   bash ferramentas/baixar-exemplos-jasperreports.sh            # versões em empacotar/exemplos-jasperreports.txt
#   bash ferramentas/baixar-exemplos-jasperreports.sh 6.20.6     # só essa versão (tag do JasperReports)
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"

REPO="${JR_EXEMPLOS_REPO:-https://github.com/TIBCOSoftware/jasperreports.git}"
versoes=("$@")
if [ $# -eq 0 ]; then  # sem mapfile: funciona também no bash 3 do macOS
  while IFS= read -r v; do versoes+=("$v"); done < <(grep -vE '^[[:space:]]*(#|$)' empacotar/exemplos-jasperreports.txt)
fi

for v in "${versoes[@]}"; do
  destino="build/exemplos-jr/$v"
  if [ -f "$destino/.completo" ]; then
    echo "✓ exemplos do JasperReports $v já baixados ($(find "$destino" -name '*.jrxml' | wc -l) relatórios)"
    continue
  fi
  rm -rf "$destino" "$destino.tmp"
  mkdir -p "$(dirname "$destino")"
  echo "Baixando os exemplos do JasperReports $v…"
  git clone -q --depth 1 --branch "$v" --filter=blob:none --sparse "$REPO" "$destino.tmp"
  # Até a 6.x os exemplos ficam em jasperreports/demo/samples; a partir da 7, em demo/samples.
  git -C "$destino.tmp" sparse-checkout set --no-cone '/jasperreports/demo/samples/**/*.jrxml' '/demo/samples/**/*.jrxml'
  mkdir -p "$destino"
  (cd "$destino.tmp" && find . -name '*.jrxml' -path '*demo/samples/*' -print0) | while IFS= read -r -d '' f; do
    rel="${f#./}"; rel="${rel#jasperreports/}"; rel="${rel#demo/samples/}"
    mkdir -p "$destino/$(dirname "$rel")"
    cp "$destino.tmp/$f" "$destino/$rel"
  done
  rm -rf "$destino.tmp"
  n="$(find "$destino" -name '*.jrxml' | wc -l)"
  [ "$n" -gt 0 ] || { echo "ERRO: nenhum .jrxml encontrado na tag $v"; exit 1; }
  touch "$destino/.completo"
  echo "✓ $n relatórios de exemplo do JasperReports $v em $destino"
done
