#!/usr/bin/env bash
# Gera os pacotes Linux do JasperLivre em saida/:
#   jasperlivre_X.Y.Z_amd64.deb      Debian, Ubuntu, Mint
#   jasperlivre-X.Y.Z-1.x86_64.rpm   Fedora, openSUSE, RHEL
#
# Os pacotes trazem tudo: o Java (montado com jlink), o editor e as versões do JasperReports.
# Instalam em /opt/jasperlivre, com atalho no menu de aplicativos e .jrxml associado ao programa.
#
# Requisitos de quem gera (o usuário final não precisa de nada):
#   JDK 21+ (jlink e jpackage), Maven 3.6+, fakeroot (deb) e rpm (rpm)
#
# Uso: bash empacotar/linux.sh            -> .deb e .rpm (o que der na máquina)
#      TIPOS=deb bash empacotar/linux.sh  -> só .deb
set -euo pipefail
export LC_ALL=C.UTF-8 LANG=C.UTF-8
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
VERSAO="$(tr -d '[:space:]' < VERSAO)"

TIPOS="${TIPOS:-}"
if [ -z "$TIPOS" ]; then
  command -v dpkg-deb >/dev/null && TIPOS="deb"
  command -v rpmbuild >/dev/null && TIPOS="$TIPOS rpm"
fi
[ -n "$TIPOS" ] || { echo "Instale fakeroot/dpkg-deb (para .deb) ou rpm (para .rpm)." >&2; exit 1; }

echo "==> JasperLivre $VERSAO — pacotes: $TIPOS"
bash ferramentas/baixar-dependencias.sh
bash ferramentas/compilar.sh
bash ferramentas/baixar-jasperreports.sh

echo "==> Java embutido (jlink)"
rm -rf build/runtime
jlink --add-modules "$(tr -d '[:space:]' < empacotar/modulos-java.txt)" \
      --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output build/runtime

mkdir -p saida
for t in $TIPOS; do
  echo "==> .$t"
  extra=()
  [ "$t" = "rpm" ] && extra+=(--linux-rpm-license-type MIT --resource-dir empacotar/linux/rpm)
  # scripts de instalação próprios, que não falham sem a pasta de menus (veja empacotar/linux/deb/postinst)
  [ "$t" = "deb" ] && extra+=(--resource-dir empacotar/linux/deb)
  [ "$t" = "deb" ] && extra+=(--linux-deb-maintainer "${MANTENEDOR:-354442016+Jano-Projects@users.noreply.github.com}")
  jpackage --type "$t" \
    --name JasperLivre --app-version "$VERSAO" \
    --vendor "Projeto Jano" --copyright "Victor Hugo dos Santos Correa — licença MIT" \
    --description "Editor livre de relatórios JasperReports (.jrxml para .jasper)" \
    --input build/entrada --main-jar jasperlivre.jar --main-class jano.jasperlivre.App \
    --runtime-image build/runtime \
    --app-content build/conteudo/jasperreports \
    --java-options "-Dfile.encoding=UTF-8" \
    --file-associations empacotar/jrxml.properties \
    --license-file LICENSE \
    --icon empacotar/icone/jasperlivre.png \
    --linux-package-name jasperlivre \
    --linux-shortcut --linux-menu-group "Development;Office;" --linux-app-category devel \
    --dest saida "${extra[@]}"
done
ls -lh saida
