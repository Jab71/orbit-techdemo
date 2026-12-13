$ErrorActionPreference = 'Stop'
# Создаёт релизный ключ (если ещё нет) в %USERPROFILE%\tools\signing и
# keystore.properties рядом с проектом. Файлы ключа и паролей в git не попадают.
$root = $PSScriptRoot
$signDir = Join-Path $HOME 'tools\signing'
$keystore = Join-Path $signDir 'orbit-release.jks'
$props = Join-Path $root 'keystore.properties'

$hasKeystore = Test-Path $keystore
$hasProps = Test-Path $props
if ($hasKeystore -and $hasProps) {
    Write-Host "signing already configured: $keystore"
    exit 0
}
if ($hasKeystore -and -not $hasProps) {
    throw "Keystore exists ($keystore) but keystore.properties is missing. Restore the pair from backup together (password is stored only there). To start over knowingly, delete the .jks manually and rerun - updates for already installed users will then be impossible."
}
if (-not $hasKeystore -and $hasProps) {
    throw "keystore.properties exists but the keystore file is missing ($keystore). Restore the .jks from backup. To start over knowingly, delete keystore.properties manually and rerun - updates for already installed users will then be impossible."
}

$keytool = Join-Path $root '.toolchain\jdk\bin\keytool.exe'
if (-not (Test-Path $keytool)) { $keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe' }
if (-not (Test-Path $keytool)) { throw 'keytool.exe not found (нужен JDK в .toolchain, сначала setup-toolchain.ps1)' }

New-Item -ItemType Directory -Force -Path $signDir | Out-Null
$pass = ([Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')).Substring(0, 32)

& $keytool -genkeypair -v -keystore $keystore -alias orbit -keyalg RSA -keysize 3072 `
    -validity 10000 -storepass $pass -keypass $pass -dname 'CN=Jab71, O=Jab71, C=RU'
if ($LASTEXITCODE -ne 0) { throw "keytool failed: $LASTEXITCODE" }

$storePath = $keystore -replace '\\', '/'
$lines = @(
    "storeFile=$storePath",
    "storePassword=$pass",
    "keyAlias=orbit",
    "keyPassword=$pass"
)
Set-Content -Path $props -Value $lines -Encoding Ascii
Write-Host "keystore: $keystore"
Write-Host "properties: $props"
Write-Host 'SIGNING OK'
