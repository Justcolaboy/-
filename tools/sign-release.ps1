[CmdletBinding()]
param(
    [string]$GatewayUrl,
    [switch]$Initialize
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot -Parent
$workspace = Split-Path (Split-Path $repo -Parent) -Parent
$toolRoot = Join-Path $workspace '.boardnote-tools'
$build = Join-Path $toolRoot 'boardnote.ps1'
$keytool = Join-Path $toolRoot 'jdk/jdk-21.0.13.1+2/bin/keytool.exe'
$keyDir = Join-Path $env:LOCALAPPDATA 'BoardNote/Signing'
$keyStore = Join-Path $keyDir 'boardnote-release.p12'
$passwordFile = Join-Path $keyDir 'password.dpapi'
$hasStore = Test-Path -LiteralPath $keyStore -PathType Leaf
$hasPassword = Test-Path -LiteralPath $passwordFile -PathType Leaf
if ($hasStore -ne $hasPassword) {
    throw 'Signing material is incomplete. Restore the existing keystore and password before continuing.'
}
if (!$hasStore -and !$Initialize) {
    throw 'No BoardNote release keystore is configured. Use -Initialize once to create the signing identity.'
}

try {
    if (!$hasStore) {
        [IO.Directory]::CreateDirectory($keyDir) | Out-Null
        $env:BOARDNOTE_APK_SIGNING_PASSWORD = [Convert]::ToBase64String(
            [Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
        $protected = ConvertTo-SecureString $env:BOARDNOTE_APK_SIGNING_PASSWORD -AsPlainText -Force |
            ConvertFrom-SecureString
        # Reserve first so simultaneous runs cannot replace one another's credential.
        $stream = [IO.File]::Open($passwordFile, [IO.FileMode]::CreateNew)
        try {
            $writer = [IO.StreamWriter]::new($stream)
            $writer.Write($protected)
        } finally {
            if ($writer) { $writer.Dispose() }
            $stream.Dispose()
        }
        try {
            & $keytool -genkeypair -storetype PKCS12 -keystore $keyStore -alias 'boardnote-release' `
                -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=BoardNote' `
                -storepass:env BOARDNOTE_APK_SIGNING_PASSWORD
            if ($LASTEXITCODE -ne 0) { throw 'Release key creation failed.' }
        } catch {
            if (!(Test-Path -LiteralPath $keyStore)) { Remove-Item -LiteralPath $passwordFile }
            throw
        }
    } else {
        $secure = ConvertTo-SecureString ([IO.File]::ReadAllText($passwordFile))
        $env:BOARDNOTE_APK_SIGNING_PASSWORD =
            [Net.NetworkCredential]::new('', $secure).Password
    }

    $env:BOARDNOTE_APK_KEYSTORE = $keyStore
    $gradleArgs = @(':app:assembleRelease', '--no-configuration-cache')
    if ($GatewayUrl) { $gradleArgs += "-PboardNoteAiUrl=$GatewayUrl" }
    & $build @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw 'Signed release build failed.' }
} finally {
    Remove-Item Env:BOARDNOTE_APK_SIGNING_PASSWORD,Env:BOARDNOTE_APK_KEYSTORE -ErrorAction SilentlyContinue
}
