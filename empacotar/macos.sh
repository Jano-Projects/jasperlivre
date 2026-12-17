#!/usr/bin/env bash
# Gera o instalador do macOS em saida/:
#   JasperLivre-X.Y.Z-macos-<arquitetura>.dmg   (arm64: Macs com Apple Silicon; x64: Macs com Intel)
#
# O .dmg traz tudo: o Java (montado com jlink), o editor e as versões do JasperReports. É só arrastar o
# JasperLivre para Aplicativos. O aplicativo não é assinado pela Apple: na primeira vez, abra com o botão direito
# (ou Control + clique) > Abrir (veja a seção "Como instalar" do README).
#
# Requisitos de quem gera (num Mac; o usuário final não precisa de nada):
#   JDK 21+ (jlink e jpackage), Maven 3.6+, e as ferramentas do sistema sips, iconutil e hdiutil
#
# Sem --license-file: no .dmg ele vira uma janela de "concordo" antes de montar, que só atrapalha (a licença é MIT
# e está no repositório). Foi essa janela que travou a homologação automática na primeira tentativa.
#
# Uso: bash empacotar/macos.sh
set -euo pipefail
export LC_ALL=en_US.UTF-8 LANG=en_US.UTF-8
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
VERSAO="$(tr -d '[:space:]' < VERSAO)"
[ "$(uname -s)" = "Darwin" ] || { echo "O .dmg só pode ser gerado num Mac." >&2; exit 1; }
case "$(uname -m)" in arm64) ARQ=arm64 ;; *) ARQ=x64 ;; esac

echo "==> JasperLivre $VERSAO — instalador do macOS ($ARQ)"
bash ferramentas/baixar-dependencias.sh
bash ferramentas/compilar.sh
bash ferramentas/baixar-jasperreports.sh

echo "==> Ícone (.icns, a partir do PNG)"
rm -rf build/icone.iconset build/JasperLivre.icns
mkdir -p build/icone.iconset
for t in 16 32 128 256 512; do
  sips -z "$t" "$t" empacotar/icone/jasperlivre.png --out "build/icone.iconset/icon_${t}x${t}.png" >/dev/null
  sips -z $((t * 2)) $((t * 2)) empacotar/icone/jasperlivre.png --out "build/icone.iconset/icon_${t}x${t}@2x.png" >/dev/null
done
iconutil -c icns build/icone.iconset -o build/JasperLivre.icns

echo "==> Java embutido (jlink)"
rm -rf build/runtime
jlink --add-modules "$(tr -d '[:space:]' < empacotar/modulos-java.txt)" \
      --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output build/runtime

# A versão do .dmg no macOS precisa começar por número diferente de zero (1.2.3): 0.18.0 vira 1.18.0 só no
# CFBundleVersion; o nome do arquivo e o programa (--versao) continuam com a versão do projeto.
VERSAO_MAC="$VERSAO"
case "$VERSAO" in 0.*) VERSAO_MAC="1.${VERSAO#0.}" ;; esac

echo "==> .dmg"
mkdir -p saida
rm -f saida/JasperLivre-*.dmg
jpackage --type dmg \
  --name JasperLivre --app-version "$VERSAO_MAC" \
  --vendor "Projeto Jano" --copyright "Victor Hugo dos Santos Correa — licença MIT" \
  --description "Editor livre de relatórios JasperReports (.jrxml para .jasper)" \
  --input build/entrada --main-jar jasperlivre.jar --main-class jano.jasperlivre.App \
  --runtime-image build/runtime \
  --app-content build/conteudo/jasperreports \
  --java-options "-Dfile.encoding=UTF-8" \
  --java-options "-Dapple.laf.useScreenMenuBar=true" \
  --java-options "-Dapple.awt.application.name=JasperLivre" \
  --file-associations empacotar/jrxml.properties \
  --icon build/JasperLivre.icns \
  --mac-package-identifier jano.jasperlivre \
  --mac-package-name JasperLivre \
  --dest saida
mv saida/JasperLivre-*.dmg "saida/JasperLivre-$VERSAO-macos-$ARQ.dmg"
ls -lh saida
