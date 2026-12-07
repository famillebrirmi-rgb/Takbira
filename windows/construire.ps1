# Construit Takbira pour Windows sur ton PC, sans passer par GitHub.
# Prérequis : Node.js 20, le SDK .NET 8 (https://dot.net), Python 3 ; Inno Setup 6 pour l'installateur (facultatif).
# Usage, dans PowerShell à la racine du projet :
#   powershell -ExecutionPolicy Bypass -File windows\construire.ps1
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

npm install --no-save esbuild@0.24.0 javascript-obfuscator@4.1.1
New-Item -ItemType Directory -Force build-win, out | Out-Null

$env:IQRA_LOCK = 'win'
$env:IQRA_OBF = '1'
$env:IQRA_BUILD_ID = 'pc-' + (Get-Date -Format 'yyyyMMdd-HHmm')
node tools/build_android.mjs source/iqra.html build-win/index.html
python tools/bundle_fonts.py build-win/index.html
node tools/seal_windows.mjs build-win/index.html windows/IqraWin
dotnet build windows/IqraWin/IqraWin.csproj -c Release
if ($LASTEXITCODE -ne 0) { throw "La compilation a échoué" }
Remove-Item windows\IqraWin\bin\Release\net48\*.pdb -ErrorAction SilentlyContinue

$iscc = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
if (Test-Path $iscc) {
  & $iscc windows\installer.iss
  Write-Host "Installateur : out\Takbira-Setup-local.exe"
} else {
  Write-Host "Inno Setup absent : pas d'installateur. L'appli est prête dans windows\IqraWin\bin\Release\net48\Takbira.exe"
}
