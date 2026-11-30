#!/usr/bin/env bash
# Compila o JasperLivre e gera build/entrada/jasperlivre.jar.
# Requisito: JDK 17 ou mais novo. Não precisa de Maven nem de internet.
#
# Uso: bash ferramentas/compilar.sh
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
VERSAO="$(tr -d '[:space:]' < VERSAO)"

rm -rf build/classes build/entrada
mkdir -p build/classes build/entrada
javac -encoding UTF-8 --release 17 -Xlint:all,-serial,-this-escape -d build/classes $(find src/main/java -name '*.java')
cp -r src/main/resources/. build/classes/
printf '%s\n' "$VERSAO" > build/classes/jano/jasperlivre/versao.txt
jar --create --file build/entrada/jasperlivre.jar --main-class jano.jasperlivre.App -C build/classes .
echo "JasperLivre $VERSAO compilado: build/entrada/jasperlivre.jar"
