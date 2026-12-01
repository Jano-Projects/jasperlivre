# Gera o instalador do Windows do JasperLivre em saida\JasperLivre-X.Y.Z-instalador-windows.exe
#
# O instalador traz tudo: o Java (montado com jlink), o editor e as versões do JasperReports.
# Instala em "Arquivos de Programas" para todos os usuários (pede permissão de administrador),
# com atalho no Menu Iniciar e na Área de Trabalho, e associa os arquivos .jrxml ao programa.
#
# Requisitos de quem gera (o usuário final não precisa de nada):
#   JDK 24+ (jlink e jpackage; o lançador precisa aceitar win.norestart), Maven 3.6+ e WiX Toolset 3, 4 ou 5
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

Write-Host "==> Bibliotecas do editor"
New-Item -ItemType Directory -Force build\dependencias | Out-Null
foreach ($art in (Get-Content empacotar\dependencias-do-editor.txt | ForEach-Object { $_.Trim() } | Where-Object { $_ -and -not $_.StartsWith("#") })) {
  $p = $art.Split(":")
  if (-not (Test-Path "build\dependencias\$($p[1])-$($p[2]).jar")) {
    & mvn -q -B org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy "-Dartifact=$art" "-DoutputDirectory=build\dependencias"
    Rodar "download de $art"
  }
}
$jars = Get-ChildItem build\dependencias\*.jar
$jars | ForEach-Object { Copy-Item $_.FullName build\entrada\ }
$manifesto = "Main-Class: jano.jasperlivre.App`n"
if ($jars) { $manifesto += "Class-Path: " + (($jars | ForEach-Object { $_.Name }) -join " ") + "`n" }
[IO.File]::WriteAllText("$Raiz\build\manifesto.txt", $manifesto)
& jar --create --file build\entrada\jasperlivre.jar --manifest build\manifesto.txt -C build\classes .; Rodar "jar"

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

# O lançador gráfico do jpackage (desde o JDK 21) se reinicia e deixa o processo pai esperando
# numa janela oculta; de vez em quando o identificador dela fica inválido e o Windows mostra
# "GetMessage() failed. System error [1400]" ao abrir o programa. Com win.norestart=true
# (JDK 24 ou mais novo), o Java inicia no mesmo processo e o erro não tem como acontecer.
$cfg = "build\imagem\JasperLivre\app\JasperLivre.cfg"
$texto = Get-Content $cfg -Raw
if ($texto -notmatch 'win\.norestart') {
  $texto = $texto -replace '\[Application\]\r?\n', "[Application]`r`nwin.norestart=true`r`n"
  Set-Content $cfg $texto -NoNewline -Encoding ASCII
}
if (-not (Select-String -Path $cfg -Pattern '^win\.norestart=true' -Quiet)) { throw "não foi possível gravar win.norestart no $cfg" }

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
