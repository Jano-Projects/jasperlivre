#!/usr/bin/env bash
# Roda os testes do JasperLivre:
#   0. o guia de uso (docs/guia-de-uso.md) está em dia com a ajuda (F1)       — sempre
#      e a versão do pom.xml é a do arquivo VERSAO                            — sempre
#   1. testes do modelo (ler, editar, desfazer e gravar .jrxml)                 — sempre
#   1b. fórmulas em português, edição da consulta e mapa de dependências        — sempre
#   2. fumaça da interface: abre a janela, o designer e a prévia               — se houver tela (ou xvfb-run)
#   3. compilação real: os .jrxml de testes/relatorios e os gerados no passo 1
#      são compilados com cada versão do JasperReports de build/conteudo/      — se as versões estiverem baixadas
#
# Uso: bash ferramentas/testar.sh
#      (antes, para o passo 3: bash ferramentas/baixar-jasperreports.sh)
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
cd "$RAIZ"

ok() { printf '\033[32m✓\033[0m %s\n' "$1"; }
etapa() { printf '\n\033[1m%s\033[0m\n' "$1"; }

etapa "Guia de uso"
# docs/guia-de-uso.md é gerado da ajuda (F1); se a ajuda mudou, o guia precisa ser gerado de novo.
python3 ferramentas/gerar_guia.py --conferir

etapa "Versão"
# VERSAO é a fonte única; o pom.xml (usado pelas IDEs) precisa dizer a mesma coisa.
VERSAO="$(tr -d '[:space:]' < VERSAO)"
VERSAO_POM="$(sed -n '0,/<artifactId>jasperlivre<\/artifactId>/d; s|.*<version>\(.*\)</version>.*|\1|p' pom.xml | head -1)"
if [ "$VERSAO_POM" != "$VERSAO" ]; then
  echo "O pom.xml diz $VERSAO_POM, mas o VERSAO diz $VERSAO: atualize a <version> do pom.xml." >&2
  exit 1
fi
ok "pom.xml e VERSAO: $VERSAO"

etapa "Compilar"
bash ferramentas/compilar.sh
rm -rf build/testes && mkdir -p build/testes/classes
javac -encoding UTF-8 --release 17 -cp build/entrada/jasperlivre.jar -d build/testes/classes testes/*.java
CP="build/entrada/*:build/testes/classes"

etapa "1. Modelo do relatório"
java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$CP" TestesModelo

etapa "1b. Fórmulas, consulta e dependências"
# TestesFormulas também calcula cada fórmula com o JasperReports de verdade, nas versões baixadas. Os quatro não
# dependem um do outro: rodam juntos, e a saída de cada um aparece em ordem.
java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$CP" TestesFormulas $(ls -d build/conteudo/jasperreports 2>/dev/null || true) > build/testes/formulas.log 2>&1 & p1=$!
java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$CP" TestesConsulta > build/testes/consulta.log 2>&1 & p2=$!
java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$CP" TestesDependencias > build/testes/dependencias.log 2>&1 & p3=$!
java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$CP" TestesCondicoes > build/testes/condicoes.log 2>&1 & p4=$!
falhou=0
wait "$p1" || falhou=1; wait "$p2" || falhou=1; wait "$p3" || falhou=1; wait "$p4" || falhou=1
grep -hv "^Picked" build/testes/formulas.log build/testes/consulta.log build/testes/condicoes.log build/testes/dependencias.log
[ "$falhou" = 0 ] || exit 1

etapa "2. Interface"
# O FumacaInterface encerra sozinho (com diagnóstico) se travar. A tela virtual do CI
# às vezes trava ao iniciar: nesse caso o teste é repetido uma vez antes de reprovar.
interface() {
  if [ -n "${DISPLAY:-}" ]; then
    timeout 150 java -Dstdout.encoding=UTF-8 -cp "$CP" FumacaInterface
  else
    timeout 150 xvfb-run -a -s "-screen 0 1440x900x24" java -Dstdout.encoding=UTF-8 -cp "$CP" FumacaInterface
  fi
}
if [ -z "${DISPLAY:-}" ] && ! command -v xvfb-run >/dev/null; then
  echo "  (pulado: sem tela e sem xvfb-run)"
elif ! interface; then
  echo "  ! o teste da interface falhou ou travou; repetindo uma vez…"
  interface
fi

etapa "3. Compilação com o JasperReports"
VERSOES_DIR="build/conteudo/jasperreports"
if ! ls "$VERSOES_DIR"/*/jasperreports-*.jar >/dev/null 2>&1; then
  echo "  (pulado: rode antes  bash ferramentas/baixar-jasperreports.sh)"
  exit 0
fi
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  for jrxml in testes/relatorios/*.jrxml build/testes/*.jrxml; do
    saida="build/testes/$(basename "${jrxml%.jrxml}")-$v.jasper"
    # --compilar-arquivo percorre o mesmo código do botão Compilar (Compilador + JVM separada)
    java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo "$jrxml" "$saida" "$v" >/dev/null \
      || { echo "  ✘ $jrxml não compilou com JasperReports $v:"; java -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo "$jrxml" "$saida" "$v"; exit 1; }
    [ -s "$saida" ] || { echo "  ✘ $saida não foi gerado"; exit 1; }
    ok "$(basename "$jrxml") → .jasper com JasperReports $v"
  done
done

etapa "4. Recuperar o .jrxml de um .jasper"
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  rm -f build/testes/recuperado.jrxml
  java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --recuperar-arquivo \
    "build/testes/pedidos-$v.jasper" build/testes/recuperado.jrxml "$v" >/dev/null \
    || { echo "  ✘ não recuperou o .jrxml com JasperReports $v"; exit 1; }
  java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo \
    build/testes/recuperado.jrxml "build/testes/recuperado-$v.jasper" "$v" >/dev/null \
    || { echo "  ✘ o .jrxml recuperado não compilou com JasperReports $v"; exit 1; }
  ok "pedidos.jasper → .jrxml → .jasper com JasperReports $v"
done

etapa "5. Conferência das fórmulas × compilação real"
# todo relatório que o JasperReports compilou na etapa 3 não pode ter "erro" na conferência do editor
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  for jrxml in testes/relatorios/*.jrxml build/testes/*.jrxml; do
    java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --conferir "$jrxml" "$v" >/dev/null \
      || { echo "  ✘ a conferência apontou erro em $jrxml, que o JasperReports $v compila:"; \
           java -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --conferir "$jrxml" "$v"; exit 1; }
  done
  ok "conferência sem falsos erros com JasperReports $v (inclusive TRIM e IF)"
done

PWD_ABS="$(pwd)"
etapa "5b. Erros de layout: a conferência e o JasperReports concordam"
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/layout.jrxml build/testes/com-erros/layout.jasper 2>&1 || true)"
  for regra in "Query parameter not found : NAO_DECLARADO" "Element bottom reaches outside band area" "Element reaches outside frame width"; do
    echo "$saida" | grep -q "$regra" || { echo "  ✘ JasperReports $v não apontou: $regra"; echo "$saida" | tail -5; exit 1; }
  done
  ok "JasperReports $v recusa os mesmos 3 erros que a conferência aponta"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/lista.jrxml build/testes/com-erros/lista.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside list contents height" || { echo "  ✘ JasperReports $v não apontou o erro da lista"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora do item da lista, como a conferência"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/tabela.jrxml build/testes/com-erros/tabela.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside table" || { echo "  ✘ JasperReports $v não apontou o erro da tabela"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora da célula da tabela, como a conferência"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/cruzada.jrxml build/testes/com-erros/cruzada.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside cell height" || { echo "  ✘ JasperReports $v não apontou o erro da tabela cruzada"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora da célula da tabela cruzada, como a conferência"
done

etapa "6. Prévia real (JasperReports preenchendo e desenhando, sem banco)"
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  touch build/testes/vazio.properties
  for caso in "testes/relatorios/pedidos.jrxml exemplo:5" "testes/relatorios/pedidos.jrxml $PWD/testes/dados/pedidos.csv" \
              "build/testes/elementos.jrxml exemplo:2" "build/testes/recursos.jrxml exemplo:4" "testes/relatorios/subconjunto.jrxml exemplo:1" \
              "build/testes/lista.jrxml exemplo:3" "build/testes/tabela-grafico.jrxml exemplo:3" \
              "build/testes/cruzada.jrxml exemplo:5" "testes/relatorios/pedido-com-itens.jrxml exemplo:2" \
              "build/testes/modelo-grupo.jrxml exemplo:4" "build/testes/modelo-etiquetas.jrxml exemplo:6" "build/testes/modelo-ficha.jrxml exemplo:2"; do
    set -- $caso
    saida="build/testes/previa-$v-$(basename "$1" .jrxml)-$(basename "$2" | tr ':' '-')"
    rm -rf "$saida"; mkdir -p "$saida"
    log="$(cd "$(dirname "$1")" && java -Djava.awt.headless=true -cp "$PWD_ABS/$dir*:$PWD_ABS/build/entrada/jasperlivre.jar" jano.jasperlivre.App --prever "$(basename "$1")" "$2" "$PWD_ABS/$saida" "$PWD_ABS/build/testes/vazio.properties" 2>&1 || true)"
    if [ -f "$saida/previa.pdf" ] && ls "$saida"/pagina-*.png >/dev/null 2>&1; then
      ok "prévia com JasperReports $v: $(basename "$1") com $(basename "$2")"
    else
      echo "  ✘ prévia falhou ($v, $1, $2):"; echo "$log" | grep -v "^Picked" | tail -5; exit 1
    fi
  done
done
if [ -f build/testes/fontes-liberation.jar ] && [ -f build/testes/fonte-extensao.jrxml ]; then
  for dir in "$VERSOES_DIR"/*/; do
    v="$(basename "$dir")"
    saida="build/testes/previa-$v-fonte"
    rm -rf "$saida"; mkdir -p "$saida"
    (cd build/testes && java -Djava.awt.headless=true -cp "$PWD_ABS/$dir*:$PWD_ABS/build/testes/fontes-liberation.jar:$PWD_ABS/build/entrada/jasperlivre.jar" jano.jasperlivre.App \
      --prever fonte-extensao.jrxml exemplo:2 "$PWD_ABS/$saida" "$PWD_ABS/build/testes/vazio.properties" >/dev/null 2>&1 || true)
    [ -f "$saida/previa.pdf" ] || { echo "  ✘ prévia com a extensão de fonte falhou ($v)"; exit 1; }
    if grep -qa "LiberationSans" "$saida/previa.pdf"; then ok "extensão de fonte criada pelo JasperLivre: Liberation Sans embutida no PDF ($v)"
    else echo "  ✘ a fonte da extensão não foi embutida no PDF ($v)"; exit 1; fi
  done
fi


etapa "7. Ida e volta com relatórios reais (os exemplos do próprio JasperReports)"
# Abre, grava sem mexer e confere: mesmo XML, mesma leitura pelo JasperReports e compila se o original compila.
# Os exemplos ficam em build/exemplos-jr/ (bash ferramentas/baixar-exemplos-jasperreports.sh).
ida_e_volta() { java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true -cp "$1" IdaEVolta "${@:2}" > build/testes/ida-e-volta.log 2>&1 \
  || { grep -v "^  ✓" build/testes/ida-e-volta.log | grep -v "^Picked"; exit 1; }; tail -1 build/testes/ida-e-volta.log; }
for dir in "$VERSOES_DIR"/*/; do
  v="$(basename "$dir")"
  printf '  JasperReports %s · relatórios do projeto: ' "$v"
  ida_e_volta "$CP:$dir*" testes/relatorios build/testes
  for ex in build/exemplos-jr/6.*/; do
    [ -f "$ex/.completo" ] || continue
    printf '  JasperReports %s · exemplos da %s: ' "$v" "$(basename "$ex")"
    ida_e_volta "$CP:$dir*" "$ex"
  done
done
# formato 7: traduzido para o 6 ao abrir e de volta ao gravar; com um JasperReports 6.x no classpath, ele também
# tem de aceitar a tradução (é o que o designer e a conferência usam)
jr6=""
for dir in "$VERSOES_DIR"/6.*/; do [ -d "$dir" ] && jr6=":$dir*"; done
for ex in build/exemplos-jr/7.*/; do
  [ -f "$ex/.completo" ] || continue
  printf '  formato 7 · exemplos da %s: ' "$(basename "$ex")"
  ida_e_volta "$CP$jr6" --sem-compilar "$ex"
done
if ! ls build/exemplos-jr/*/.completo >/dev/null 2>&1; then
  echo "  (exemplos não baixados: rode antes  bash ferramentas/baixar-exemplos-jasperreports.sh)"
fi

echo
ok "Todos os testes passaram."
