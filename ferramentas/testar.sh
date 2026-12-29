#!/usr/bin/env bash
# Roda os testes do JasperLivre:
#   0. o guia de uso (docs/guia-de-uso.md) está em dia com a ajuda (F1)       — sempre
#      e a versão do pom.xml é a do arquivo VERSAO                            — sempre
#   1. testes do modelo (ler, editar, desfazer e gravar .jrxml)                 — sempre
#   1b. fórmulas em português, edição da consulta e mapa de dependências        — sempre
#   2. fumaça da interface: abre a janela, o designer e a prévia               — se houver tela (ou xvfb-run)
#   2b. baterias: sorteiam fórmulas, consultas, pedidos da Ponte e cliques na tela, sempre os mesmos (semente fixa)
#   3. compilação real: os .jrxml de testes/relatorios e os gerados no passo 1
#      são compilados com cada versão do JasperReports de build/conteudo/      — se as versões estiverem baixadas
#
# Uso: bash ferramentas/testar.sh
#      (antes, para o passo 3: bash ferramentas/baixar-jasperreports.sh)
# O que não depende de outra etapa roda ao mesmo tempo, com um registro para cada parte em build/testes/logs/;
# a saída aparece em ordem, e as que falham mostram o registro inteiro. TRABALHOS=1 roda uma de cada vez.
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
# as baterias que conversam com o JasperReports precisam dele para compilar
JR_COMPILAR="$(ls -d build/conteudo/jasperreports/6.*/ 2>/dev/null | sort -V | tail -1)"
if [ -n "$JR_COMPILAR" ]; then javac -Xlint:-options -encoding UTF-8 --release 17 -cp "build/entrada/*:$JR_COMPILAR*" -d build/testes/classes testes/baterias/*.java 2> build/testes/baterias.log || { cat build/testes/baterias.log; exit 1; }
else javac -encoding UTF-8 --release 17 -cp "build/entrada/*" -d build/testes/classes testes/baterias/Bateria{Consulta,Previa,Formulas}.java; fi
CP="build/entrada/*:build/testes/classes"
export LC_ALL="${LC_ALL:-C.UTF-8}"
TRABALHOS="${TRABALHOS:-$( (nproc || sysctl -n hw.ncpu) 2>/dev/null | head -1)}"
LOGS=build/testes/logs
mkdir -p "$LOGS"

# paralelo "nome|título" comando… — põe na fila; mostrar — espera todas e mostra a saída, na ordem em que entraram.
FILA=()
paralelo() {
  local nome="${1%%|*}"
  FILA+=("$1"); shift
  while [ "$(jobs -rp | wc -l)" -ge "$TRABALHOS" ]; do sleep 0.1; done
  rm -f "$LOGS/$nome.rc"
  ( set +e; ( set -e; "$@" ) > "$LOGS/$nome.log" 2>&1; echo $? > "$LOGS/$nome.rc" ) &
}
mostrar() {
  local item nome titulo anterior="" falhou=0
  wait
  for item in "${FILA[@]}"; do
    nome="${item%%|*}"; titulo="${item#*|}"
    [ "$titulo" = "$anterior" ] || etapa "$titulo"
    anterior="$titulo"
    grep -v "^Picked" "$LOGS/$nome.log" || true
    [ "$(cat "$LOGS/$nome.rc" 2>/dev/null)" = 0 ] || { falhou=1; printf '\033[31m✘\033[0m %s falhou (%s)\n' "$nome" "$LOGS/$nome.log"; }
  done
  FILA=()
  [ "$falhou" = 0 ] || exit 1
}
sem_tela() { java -Dstdout.encoding=UTF-8 -Djava.awt.headless=true "$@"; }

etapa "1. Modelo do relatório"
sem_tela -cp "$CP" TestesModelo

# ---------------------------------------------------------------- 1b e 2: o que não precisa do JasperReports
# Cada teste com tela tem a própria pasta de usuário: vários editores abertos ao mesmo tempo dividiriam a Ponte, e um
# teste comandaria o editor do outro (ou o de quem está rodando os testes).
com_tela() {
  local casa; casa="$(mktemp -d "$PWD/build/testes/casa.XXXXXX")"
  local -x HOME="$casa" XDG_CONFIG_HOME="$casa/config" XDG_DATA_HOME="$casa/data" XDG_STATE_HOME="$casa/state" XDG_RUNTIME_DIR="$casa"
  if [ -n "${DISPLAY:-}" ]; then timeout 170 java -Dstdout.encoding=UTF-8 "$@"
  else timeout 170 xvfb-run -a -s "-screen 0 1440x900x24" java -Dstdout.encoding=UTF-8 "$@"; fi
}
# O FumacaInterface encerra sozinho (com diagnóstico) se travar. A tela virtual do CI
# às vezes trava ao iniciar: nesse caso o teste é repetido uma vez antes de reprovar.
interface() {
  com_tela -cp "$CP" FumacaInterface && return 0
  echo "  ! o teste da interface falhou ou travou; repetindo uma vez…"
  com_tela -cp "$CP" FumacaInterface
}
bateria() { local n="$1"; shift; sem_tela -cp "$CP" "jano.jasperlivre.Bateria$n" "$@" && ok "bateria: $n $*"; }

TEM_TELA=1; [ -n "${DISPLAY:-}" ] || command -v xvfb-run >/dev/null || TEM_TELA=0
T1="1b. Fórmulas, consulta e dependências"
# TestesFormulas também calcula cada fórmula com o JasperReports de verdade, nas versões baixadas
if [ "$TEM_TELA" = 1 ]; then interface_na_fila() { paralelo "interface|2. Interface" interface; }; else interface_na_fila() { etapa "2. Interface"; echo "  (pulado: sem tela e sem xvfb-run)"; }; fi
paralelo "formulas|$T1" sem_tela -cp "$CP" TestesFormulas $(ls -d build/conteudo/jasperreports 2>/dev/null || true)
paralelo "consulta|$T1" sem_tela -cp "$CP" TestesConsulta
paralelo "condicoes|$T1" sem_tela -cp "$CP" TestesCondicoes
paralelo "dependencias|$T1" sem_tela -cp "$CP" TestesDependencias
[ "$TEM_TELA" = 0 ] || paralelo "regressao|$T1" com_tela -cp "$CP" jano.jasperlivre.TestesRegressao
interface_na_fila
T2="2b. Baterias (sorteios com semente fixa)"
paralelo "bateria-consulta|$T2" bateria Consulta testes/dados/consultas.sql
paralelo "bateria-previa|$T2" bateria Previa 3000 build/testes/sorteio 1
paralelo "bateria-formulas|$T2" bateria Formulas 3000 build/testes/sorteio 1
mostrar

VERSOES_DIR="build/conteudo/jasperreports"
if ! ls "$VERSOES_DIR"/*/jasperreports-*.jar >/dev/null 2>&1; then
  etapa "3. Compilação com o JasperReports"
  echo "  (pulado: rode antes  bash ferramentas/baixar-jasperreports.sh)"
  exit 0
fi
PWD_ABS="$(pwd)"

# ---------------------------------------------------------------- 3 a 7: com o JasperReports de verdade

# os que têm muitos arquivos são divididos: "2/3" é a segunda de três partes
da_minha_parte() { [ $(($1 % ${2#*/})) = $((${2%/*} - 1)) ]; }

compilar_versao() {
  local v="$1" dir="$VERSOES_DIR/$1/"
  local n=0
  for jrxml in testes/relatorios/*.jrxml build/testes/*.jrxml; do
    da_minha_parte $((n++)) "$2" || continue
    saida="build/testes/$(basename "${jrxml%.jrxml}")-$v.jasper"
    # --compilar-arquivo percorre o mesmo código do botão Compilar (Compilador + JVM separada)
    java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo "$jrxml" "$saida" "$v" >/dev/null \
      || { echo "  ✘ $jrxml não compilou com JasperReports $v:"; java -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo "$jrxml" "$saida" "$v"; exit 1; }
    [ -s "$saida" ] || { echo "  ✘ $saida não foi gerado"; exit 1; }
    ok "$(basename "$jrxml") → .jasper com JasperReports $v"
  done
}

recuperar() {
  local v="$1" dir="$VERSOES_DIR/$1/"
  mkdir -p build/testes/recuperados
  rm -f "build/testes/recuperados/$v.jrxml"
  java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo testes/relatorios/pedidos.jrxml "build/testes/recuperados/pedidos-$v.jasper" "$v" >/dev/null
  java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --recuperar-arquivo \
    "build/testes/recuperados/pedidos-$v.jasper" "build/testes/recuperados/$v.jrxml" "$v" >/dev/null \
    || { echo "  ✘ não recuperou o .jrxml com JasperReports $v"; exit 1; }
  java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --compilar-arquivo \
    "build/testes/recuperados/$v.jrxml" "build/testes/recuperados/$v.jasper" "$v" >/dev/null \
    || { echo "  ✘ o .jrxml recuperado não compilou com JasperReports $v"; exit 1; }
  ok "pedidos.jasper → .jrxml → .jasper com JasperReports $v"
}

conferencia() {
  # todo relatório que o JasperReports compilou na etapa 3 não pode ter "erro" na conferência do editor
  local v="$1" dir="$VERSOES_DIR/$1/"
  local n=0
  for jrxml in testes/relatorios/*.jrxml build/testes/*.jrxml; do
    da_minha_parte $((n++)) "$2" || continue
    java -Djava.awt.headless=true -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --conferir "$jrxml" "$v" >/dev/null \
      || { echo "  ✘ a conferência apontou erro em $jrxml, que o JasperReports $v compila:"; \
           java -cp build/entrada/jasperlivre.jar jano.jasperlivre.App --conferir "$jrxml" "$v"; exit 1; }
  done
  ok "conferência sem falsos erros com JasperReports $v (inclusive TRIM e IF)"
}

layout() {
  local v="$1" dir="$VERSOES_DIR/$1/"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/layout.jrxml build/testes/com-erros/layout-$v.jasper 2>&1 || true)"
  for regra in "Query parameter not found : NAO_DECLARADO" "Element bottom reaches outside band area" "Element reaches outside frame width"; do
    echo "$saida" | grep -q "$regra" || { echo "  ✘ JasperReports $v não apontou: $regra"; echo "$saida" | tail -5; exit 1; }
  done
  ok "JasperReports $v recusa os mesmos 3 erros que a conferência aponta"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/lista.jrxml build/testes/com-erros/lista-$v.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside list contents height" || { echo "  ✘ JasperReports $v não apontou o erro da lista"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora do item da lista, como a conferência"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/tabela.jrxml build/testes/com-erros/tabela-$v.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside table" || { echo "  ✘ JasperReports $v não apontou o erro da tabela"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora da célula da tabela, como a conferência"
  saida="$(java -Djava.awt.headless=true -cp "$dir*:build/entrada/jasperlivre.jar" jano.jasperlivre.App --compilar build/testes/com-erros/cruzada.jrxml build/testes/com-erros/cruzada-$v.jasper 2>&1 || true)"
  echo "$saida" | grep -q "Element reaches outside cell height" || { echo "  ✘ JasperReports $v não apontou o erro da tabela cruzada"; echo "$saida" | tail -5; exit 1; }
  ok "JasperReports $v recusa o elemento fora da célula da tabela cruzada, como a conferência"
}

previa_real() {
  local v="$1" dir="$VERSOES_DIR/$1/" n=0 parte="$2"
  touch build/testes/vazio.properties
  for caso in "testes/relatorios/pedidos.jrxml exemplo:5" "testes/relatorios/pedidos.jrxml $PWD/testes/dados/pedidos.csv" \
              "build/testes/elementos.jrxml exemplo:2" "build/testes/recursos.jrxml exemplo:4" "testes/relatorios/subconjunto.jrxml exemplo:1" \
              "build/testes/lista.jrxml exemplo:3" "build/testes/tabela-grafico.jrxml exemplo:3" \
              "build/testes/cruzada.jrxml exemplo:5" "testes/relatorios/pedido-com-itens.jrxml exemplo:2" \
              "build/testes/modelo-grupo.jrxml exemplo:4" "build/testes/modelo-etiquetas.jrxml exemplo:6" "build/testes/modelo-ficha.jrxml exemplo:2"; do
    da_minha_parte $((n++)) "$parte" || continue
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
  if da_minha_parte $((n++)) "$parte" && [ -f build/testes/fontes-liberation.jar ] && [ -f build/testes/fonte-extensao.jrxml ]; then
    saida="build/testes/previa-$v-fonte"
    rm -rf "$saida"; mkdir -p "$saida"
    (cd build/testes && java -Djava.awt.headless=true -cp "$PWD_ABS/$dir*:$PWD_ABS/build/testes/fontes-liberation.jar:$PWD_ABS/build/entrada/jasperlivre.jar" jano.jasperlivre.App \
      --prever fonte-extensao.jrxml exemplo:2 "$PWD_ABS/$saida" "$PWD_ABS/build/testes/vazio.properties" >/dev/null 2>&1 || true)
    [ -f "$saida/previa.pdf" ] || { echo "  ✘ prévia com a extensão de fonte falhou ($v)"; exit 1; }
    if grep -qa "LiberationSans" "$saida/previa.pdf"; then ok "extensão de fonte criada pelo JasperLivre: Liberation Sans embutida no PDF ($v)"
    else echo "  ✘ a fonte da extensão não foi embutida no PDF ($v)"; exit 1; fi
  fi
}

ida_e_volta() {   # classpath, nome do registro, argumentos do IdaEVolta
  local cp="$1" log="build/testes/ida-e-volta-$2.log"; shift 2
  sem_tela -cp "$cp" IdaEVolta "$@" > "$log" 2>&1 || { grep -v "^  ✓" "$log" | grep -v "^Picked"; exit 1; }
  tail -1 "$log"
}

ida_e_volta_reais() {
  # Abre, grava sem mexer e confere: mesmo XML, mesma leitura pelo JasperReports e compila se o original compila.
  # Os exemplos ficam em build/exemplos-jr/ (bash ferramentas/baixar-exemplos-jasperreports.sh).
  local v="$1" dir="$VERSOES_DIR/$1/"
  printf '  JasperReports %s · relatórios do projeto: ' "$v"
  ida_e_volta "$CP:$dir*" "$v" testes/relatorios build/testes
  for ex in build/exemplos-jr/6.*/; do
    [ -f "$ex/.completo" ] || continue
    printf '  JasperReports %s · exemplos da %s: ' "$v" "$(basename "$ex")"
    ida_e_volta "$CP:$dir*" "$v" "$ex"
  done
  if ! ls build/exemplos-jr/*/.completo >/dev/null 2>&1; then
    echo "  (exemplos não baixados: rode antes  bash ferramentas/baixar-exemplos-jasperreports.sh)"
  fi
}

formato_7() {
  # formato 7: traduzido para o 6 ao abrir e de volta ao gravar; com um JasperReports 6.x no classpath, ele também
  # tem de aceitar a tradução (é o que o designer e a conferência usam)
  local jr6=""
  local dir ex
  for dir in "$VERSOES_DIR"/6.*/; do [ -d "$dir" ] && jr6=":$dir*"; done
  for ex in build/exemplos-jr/7.*/; do
    [ -f "$ex/.completo" ] || continue
    printf '  formato 7 · exemplos da %s: ' "$(basename "$ex")"
    ida_e_volta "$CP$jr6" 7 --sem-compilar "$ex"
  done
}

bateria_jr() { local v="$1" n="$2"; shift 2; sem_tela -cp "$CP:$VERSOES_DIR/$v/*" "jano.jasperlivre.Bateria$n" "$@" && ok "bateria: $n com JasperReports $v"; }
bateria_na_tela() { local v="$1" n="$2"; shift 2; com_tela -cp "$CP:$VERSOES_DIR/$v/*" "jano.jasperlivre.Bateria$n" "$@" && ok "bateria: $n"; }

VERSOES="$(for dir in "$VERSOES_DIR"/*/; do basename "$dir"; done)"
ULTIMA_6="$(echo "$VERSOES" | grep '^6\.' | sort -V | tail -1)"
EXEMPLOS_6="$(ls -d build/exemplos-jr/6.*/ 2>/dev/null || true)"

for v in $VERSOES; do for p in 1/3 2/3 3/3; do paralelo "compilar-$v-${p%/*}|3. Compilação com o JasperReports" compilar_versao "$v" "$p"; done; done
for v in $VERSOES; do paralelo "recuperar-$v|4. Recuperar o .jrxml de um .jasper" recuperar "$v"; done
for v in $VERSOES; do for p in 1/3 2/3 3/3; do paralelo "conferencia-$v-${p%/*}|5. Conferência das fórmulas × compilação real" conferencia "$v" "$p"; done; done
for v in $VERSOES; do paralelo "layout-$v|5b. Erros de layout: a conferência e o JasperReports concordam" layout "$v"; done
for v in $VERSOES; do for p in 1/2 2/2; do paralelo "previa-$v-${p%/*}|6. Prévia real (JasperReports preenchendo e desenhando, sem banco)" previa_real "$v" "$p"; done; done
T7="7. Ida e volta com relatórios reais (os exemplos do próprio JasperReports)"
for v in $VERSOES; do paralelo "ida-e-volta-$v|$T7" ida_e_volta_reais "$v"; done
paralelo "formato-7|$T7" formato_7
if [ -n "$ULTIMA_6" ]; then
  T8="8. Baterias com o JasperReports de verdade"
  paralelo "bateria-conferencia|$T8" bateria_jr "$ULTIMA_6" Conferencia "$VERSOES_DIR/$ULTIMA_6" testes/relatorios build/testes $EXEMPLOS_6
  for p in 0 1 2; do paralelo "bateria-edicoes-$p|$T8" bateria_jr "$ULTIMA_6" Edicoes "$VERSOES_DIR/$ULTIMA_6" $p 3 1 testes/relatorios build/testes $EXEMPLOS_6; done
  if [ "$TEM_TELA" = 1 ]; then
    paralelo "bateria-ponte|$T8" bateria_na_tela "$ULTIMA_6" Ponte build/testes/bateria-ponte 1 300
    paralelo "bateria-tela|$T8" bateria_na_tela "$ULTIMA_6" Tela build/testes/bateria-tela 1 40 testes/relatorios/pedidos.jrxml,build/testes/tabela-grafico.jrxml,build/testes/cruzada.jrxml
  fi
fi
mostrar

echo
ok "Todos os testes passaram."
