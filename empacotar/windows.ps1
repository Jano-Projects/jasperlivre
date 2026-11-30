# Gera o instalador do Windows do JasperLivre em saida\JasperLivre-X.Y.Z-instalador-windows.exe
#
# O instalador traz tudo: o Java (montado com jlink), o editor e as versões do JasperReports.
# Instala em "Arquivos de Programas" para todos os usuários (pede permissão de administrador),
# com atalho no Menu Iniciar e na Área de Trabalho, e associa os arquivos .jrxml ao programa.
#
# Requisitos de quem gera (o usuário final não precisa de nada):
#   JDK 21+ (jlink e jpackage), Maven 3.6+ e WiX Toolset 3 (JDK 21-23) ou WiX 4/5 (JDK 24+)
#
# Uso: powershell -ExecutionPolicy Bypass -File empacotar\windows.ps1
$ErrorActionPreference = "Stop"
$Raiz = Split-Path -Parent $PSScriptRoot
Set-Location $Raiz
$Versao = (Get-Content VERSAO -Raw).Trim()
function Rodar($nome) { if ($LASTEXITCODE) { throw "$nome falhou (código $LASTEXITCODE)" } }

Write-Host "==> JasperLivre $Versao — instalador do Windows"

Write-Host "==> Compilar o editor"
Remove-Item -Recurse -Force build\classes, build\entrada, build\runtime, build\imagem -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force build\classes, build\entrada, build\conteudo\jasperreports, build\poms, saida | Out-Null
$fontes = Get-ChildItem -Recurse src\main\java -Filter *.java | ForEach-Object FullName
& javac -encoding UTF-8 --release 17 -d build\classes $fontes; Rodar "javac"
Copy-Item -Recurse src\main\resources\* build\classes\ -Force
Set-Content build\classes\jano\jasperlivre\versao.txt $Versao -NoNewline
& jar --create --file build\entrada\jasperlivre.jar --main-class jano.jasperlivre.App -C build\classes .; Rodar "jar"

Write-Host "==> Versões do JasperReports"
foreach ($v in (Get-Content empacotar\versoes-jasperreports.txt | ForEach-Object { $_.Trim() } | Where-Object { $_ -and -not $_.StartsWith("#") })) {
  $destino = "build\conteudo\jasperreports\$v"
  if (Test-Path "$destino\jasperreports-$v.jar") { Write-Host "    $v (já baixado)"; continue }
  Write-Host "    $v (baixando com as dependências)"
  (Get-Content empacotar\jasperreports-pom.xml) -replace '@VERSAO@', $v | Set-Content "build\poms\jasperreports-$v.xml"
  & mvn -q -B -f "build\poms\jasperreports-$v.xml" org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DoutputDirectory=$Raiz\$destino" -DincludeScope=runtime
  Rodar "download do JasperReports $v"
}

Write-Host "==> Java embutido (jlink)"
$modulos = (Get-Content empacotar\modulos-java.txt -Raw).Trim()
& jlink --add-modules $modulos --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output build\runtime; Rodar "jlink"

$comum = @(
  "--name", "JasperLivre", "--app-version", $Versao,
  "--vendor", "Projeto Jano", "--copyright", "Victor Hugo dos Santos Correa - licenca MIT",
  "--description", "Editor livre de relatorios JasperReports (.jrxml para .jasper)"
)

Write-Host "==> Imagem do aplicativo (também usada na homologação)"
& jpackage --type app-image @comum `
  --input build\entrada --main-jar jasperlivre.jar --main-class jano.jasperlivre.App `
  --runtime-image build\runtime `
  --app-content build\conteudo\jasperreports `
  --java-options "-Dfile.encoding=UTF-8" `
  --icon empacotar\icone\jasperlivre.ico `
  --dest build\imagem; Rodar "jpackage app-image"

Write-Host "==> Instalador .exe"
& jpackage --type exe @comum `
  --app-image build\imagem\JasperLivre `
  --file-associations empacotar\jrxml.properties `
  --license-file LICENSE `
  --win-menu --win-menu-group "JasperLivre" `
  --win-shortcut --win-shortcut-prompt `
  --win-dir-chooser `
  --win-upgrade-uuid "7d3f6a52-5c1e-4b8e-9f3a-2a6c0e9b4d17" `
  --dest build\exe; Rodar "jpackage exe"

$exe = Get-ChildItem build\exe\*.exe | Select-Object -First 1
Copy-Item $exe.FullName "saida\JasperLivre-$Versao-instalador-windows.exe" -Force
Get-ChildItem saida
