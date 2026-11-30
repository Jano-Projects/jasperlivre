#!/usr/bin/env bash
# Gera os instaladores Linux do JasperLivre (.deb para Debian/Ubuntu/Mint e .rpm para Fedora/openSUSE/RHEL).
#
# Requisitos (só para quem GERA o instalador; o usuário final não precisa de nada):
#   - JDK 21 ou mais novo (com jlink e jpackage)
#   - Maven 3.6+ (para baixar as versões do JasperReports)
#   - dpkg-deb e fakeroot (pacote .deb) e/ou rpm-build (pacote .rpm)
#
# Uso: empacotamento/construir.sh            -> gera .deb e .rpm (o que for possível na máquina)
#      TIPOS=deb empacotamento/construir.sh   -> só .deb
set -euo pipefail
export LC_ALL=C.UTF-8 LANG=C.UTF-8

RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
VERSAO=$(sed -n 's:.*<version>\([0-9][^<]*\)</version>.*:\1:p' pom.xml | head -1)
BUILD="$RAIZ/build"
ENTRADA="$BUILD/entrada"          # só o jasperlivre.jar (classpath do editor)
CONTEUDO="$BUILD/conteudo"        # versões do JasperReports (fora do classpath)
DIST="$RAIZ/dist"

TIPOS="${TIPOS:-}"
if [ -z "$TIPOS" ]; then
  command -v dpkg-deb >/dev/null && TIPOS="deb"
  command -v rpmbuild >/dev/null && TIPOS="$TIPOS rpm"
fi
[ -n "$TIPOS" ] || { echo "Instale dpkg-deb (deb) ou rpm-build (rpm)."; exit 1; }

echo "==> JasperLivre $VERSAO — pacotes: $TIPOS"
rm -rf "$BUILD/classes" "$BUILD/runtime" "$ENTRADA/jasperlivre.jar" "$DIST"
mkdir -p "$BUILD/classes" "$ENTRADA" "$CONTEUDO/jasperreports" "$DIST"

echo "==> Compilando o editor"
javac -encoding UTF-8 --release 17 -d "$BUILD/classes" $(find src/main/java -name '*.java')
cp -r src/main/resources/. "$BUILD/classes/"
jar --create --file "$ENTRADA/jasperlivre.jar" --main-class jano.jasperlivre.App -C "$BUILD/classes" .

echo "==> Versões do JasperReports"
for v in $(grep -vE '^\s*(#|$)' empacotamento/versoes.txt); do
  if [ -f "$CONTEUDO/jasperreports/$v/jasperreports-$v.jar" ]; then echo "    $v (em cache)"; continue; fi
  echo "    baixando $v e dependências…"
  sed "s/@VERSAO@/$v/" empacotamento/jasperreports-pom.xml > "$BUILD/pom-$v.xml"
  mvn -q -B -f "$BUILD/pom-$v.xml" org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
      -DoutputDirectory="$CONTEUDO/jasperreports/$v" -DincludeScope=runtime
done

echo "==> Java embutido (jlink)"
jlink --add-modules "$(tr -d '[:space:]' < empacotamento/modulos.txt)" \
      --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "$BUILD/runtime"

for t in $TIPOS; do
  echo "==> Gerando .$t"
  extra=()
  [ "$t" = "rpm" ] && extra+=(--linux-rpm-license-type MIT)
  [ "$t" = "deb" ] && extra+=(--linux-deb-maintainer "projeto-jano@users.noreply.github.com")
  jpackage --type "$t" \
    --name JasperLivre --app-version "$VERSAO" \
    --vendor "Projeto Jano" --copyright "Projeto Jano — licença MIT" \
    --description "Editor livre de relatórios JasperReports (.jrxml para .jasper)" \
    --input "$ENTRADA" --main-jar jasperlivre.jar --main-class jano.jasperlivre.App \
    --runtime-image "$BUILD/runtime" \
    --app-content "$CONTEUDO/jasperreports" \
    --java-options "-Dfile.encoding=UTF-8" \
    --file-associations empacotamento/jrxml.properties \
    --license-file LICENSE \
    --icon empacotamento/icone.png \
    --linux-package-name jasperlivre \
    --linux-shortcut --linux-menu-group "Development;Office;" --linux-app-category devel \
    --dest "$DIST" "${extra[@]}"
done

echo "==> Pronto:"
ls -lh "$DIST"
