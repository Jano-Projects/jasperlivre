#!/usr/bin/env bash
# Baixa versões do JasperReports, cada uma com todas as dependências, em build/conteudo/jasperreports/<versão>/.
# É de lá que o programa (em desenvolvimento) e os instaladores pegam as versões.
# Requisito: Maven 3.6+. Versões já baixadas são reaproveitadas.
#
# Uso: bash ferramentas/baixar-jasperreports.sh            -> versões de empacotar/versoes-jasperreports.txt
#      bash ferramentas/baixar-jasperreports.sh 6.21.3     -> só a versão informada
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
DESTINO="$RAIZ/build/conteudo/jasperreports"
mkdir -p "$DESTINO" build/poms

if [ $# -gt 0 ]; then VERSOES="$*"; else VERSOES="$(grep -vE '^\s*(#|$)' empacotar/versoes-jasperreports.txt | xargs)"; fi

for v in $VERSOES; do
  if [ -f "$DESTINO/$v/jasperreports-$v.jar" ]; then echo "JasperReports $v: já baixado"; continue; fi
  echo "JasperReports $v: baixando com as dependências…"
  sed "s/@VERSAO@/$v/" empacotar/jasperreports-pom.xml > "build/poms/jasperreports-$v.xml"
  mvn -q -B -f "build/poms/jasperreports-$v.xml" \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
    -DoutputDirectory="$DESTINO/$v" -DincludeScope=runtime
  [ -f "$DESTINO/$v/jasperreports-$v.jar" ] || { echo "Falhou: jasperreports-$v.jar não foi baixado." >&2; exit 1; }
done
