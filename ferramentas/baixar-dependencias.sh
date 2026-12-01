#!/usr/bin/env bash
# Baixa as bibliotecas do editor (empacotar/dependencias-do-editor.txt) para build/dependencias/.
# O compilar.sh as copia para build/entrada/ e as põe no manifesto do jasperlivre.jar.
# Requisito: Maven 3.6+. Bibliotecas já baixadas são reaproveitadas.
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"
mkdir -p build/dependencias
for art in $(grep -vE '^\s*(#|$)' empacotar/dependencias-do-editor.txt); do
  IFS=: read -r grupo nome versao <<< "$art"
  if [ -f "build/dependencias/$nome-$versao.jar" ]; then echo "$nome $versao: já baixado"; continue; fi
  echo "$nome $versao: baixando…"
  mvn -q -B org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy -Dartifact="$art" -DoutputDirectory=build/dependencias
done
