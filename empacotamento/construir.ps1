# Gera o instalador Windows do JasperLivre (JasperLivre-X.Y.Z.exe).
#
# Requisitos (só para quem GERA o instalador; o usuário final não precisa de nada):
#   - JDK 21 ou mais novo (com jlink e jpackage)
#   - Maven 3.6+ (para baixar as versões do JasperReports)
#   - WiX Toolset 3.x (JDK 21-23) ou WiX 4/5 (JDK 24+), exigido pelo jpackage para gerar .exe
#
# Uso: powershell -ExecutionPolicy Bypass -File empacotamento\construir.ps1
$ErrorActionPreference = "Stop"
$Raiz = Split-Path -Parent $PSScriptRoot
Set-Location $Raiz
$Versao = ([xml](Get-Content pom.xml)).project.version
$Build = Join-Path $Raiz "build"
$Entrada = Join-Path $Build "entrada"     # só o jasperlivre.jar (classpath do editor)
$Conteudo = Join-Path $Build "conteudo"   # versões do JasperReports (fora do classpath)
$Dist = Join-Path $Raiz "dist"

Write-Host "==> JasperLivre $Versao — instalador Windows"
Remove-Item -Recurse -Force "$Build\classes", "$Build\runtime", "$Entrada\jasperlivre.jar", $Dist -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$Build\classes", $Entrada, "$Conteudo\jasperreports", $Dist | Out-Null

Write-Host "==> Compilando o editor"
$fontes = Get-ChildItem -Recurse src\main\java -Filter *.java | ForEach-Object FullName
& javac -encoding UTF-8 --release 17 -d "$Build\classes" $fontes
if ($LASTEXITCODE) { throw "javac falhou" }
Copy-Item -Recurse src\main\resources\* "$Build\classes\" -Force
& jar --create --file "$Entrada\jasperlivre.jar" --main-class jano.jasperlivre.App -C "$Build\classes" .
if ($LASTEXITCODE) { throw "jar falhou" }

Write-Host "==> Versões do JasperReports"
foreach ($v in (Get-Content empacotamento\versoes.txt | Where-Object { $_ -and -not $_.Trim().StartsWith("#") } | ForEach-Object { $_.Trim() })) {
  if (Test-Path "$Conteudo\jasperreports\$v\jasperreports-$v.jar") { Write-Host "    $v (em cache)"; continue }
  Write-Host "    baixando $v e dependencias..."
  $pom = Join-Path $Build "pom-$v.xml"
  (Get-Content empacotamento\jasperreports-pom.xml) -replace '@VERSAO@', $v | Set-Content $pom
  & mvn -q -B -f $pom org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DoutputDirectory=$Conteudo\jasperreports\$v" -DincludeScope=runtime
  if ($LASTEXITCODE) { throw "falha ao baixar JasperReports $v" }
}

Write-Host "==> Java embutido (jlink)"
$modulos = (Get-Content empacotamento\modulos.txt -Raw).Trim()
& jlink --add-modules $modulos --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "$Build\runtime"
if ($LASTEXITCODE) { throw "jlink falhou" }

Write-Host "==> Gerando .exe"
# Sem --win-per-user-install: instala em "Arquivos de Programas" para todos os usuários (pede permissão de administrador).
& jpackage --type exe `
  --name JasperLivre --app-version $Versao `
  --vendor "Projeto Jano" --copyright "Projeto Jano - licenca MIT" `
  --description "Editor livre de relatorios JasperReports (.jrxml para .jasper)" `
  --input $Entrada --main-jar jasperlivre.jar --main-class jano.jasperlivre.App `
  --runtime-image "$Build\runtime" `
  --app-content "$Conteudo\jasperreports" `
  --java-options "-Dfile.encoding=UTF-8" `
  --file-associations empacotamento\jrxml.properties `
  --license-file LICENSE `
  --icon empacotamento\icone.ico `
  --win-menu --win-menu-group "JasperLivre" `
  --win-shortcut --win-shortcut-prompt `
  --win-dir-chooser `
  --win-upgrade-uuid "7d3f6a52-5c1e-4b8e-9f3a-2a6c0e9b4d17" `
  --dest $Dist
if ($LASTEXITCODE) { throw "jpackage falhou" }

Write-Host "==> Pronto:"
Get-ChildItem $Dist
