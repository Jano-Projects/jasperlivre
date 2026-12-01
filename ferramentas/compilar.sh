#!/usr/bin/env bash
# Compila o JasperLivre e gera build/entrada/jasperlivre.jar.
# Requisito: JDK 17 ou mais novo. Não precisa de Maven nem de internet.
# Se build/dependencias/ tiver as bibliotecas do editor (FlatLaf), elas vão junto.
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
# bibliotecas do editor (ferramentas/baixar-dependencias.sh): ao lado do jar e no manifesto dele
CLASSPATH_MANIFESTO=""
for j in build/dependencias/*.jar; do
  [ -f "$j" ] || continue
  cp "$j" build/entrada/
  CLASSPATH_MANIFESTO="$CLASSPATH_MANIFESTO $(basename "$j")"
done
printf 'Main-Class: jano.jasperlivre.App\n' > build/manifesto.txt
[ -n "$CLASSPATH_MANIFESTO" ] && printf 'Class-Path:%s\n' "$CLASSPATH_MANIFESTO" >> build/manifesto.txt
jar --create --file build/entrada/jasperlivre.jar --manifest build/manifesto.txt -C build/classes .
echo "JasperLivre $VERSAO compilado: build/entrada/jasperlivre.jar${CLASSPATH_MANIFESTO:+ (com$CLASSPATH_MANIFESTO)}"
