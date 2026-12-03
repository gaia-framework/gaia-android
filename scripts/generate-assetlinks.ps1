[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path $env:USERPROFILE '.android\debug.keystore'),
    [string]$StorePassword = 'android',
    [string]$Alias = 'androiddebugkey',
    [string]$PackageName = 'com.gaiaframework.gaia.debug',
    [string]$OutputPath = ''
)

$ErrorActionPreference = 'Stop'
$keytool = if ($env:JAVA_HOME) {
    Join-Path $env:JAVA_HOME 'bin\keytool.exe'
} else {
    (Get-Command keytool -ErrorAction Stop).Source
}

if (-not (Test-Path -LiteralPath $keytool -PathType Leaf)) {
    throw "keytool was not found at $keytool"
}
if (-not (Test-Path -LiteralPath $KeystorePath -PathType Leaf)) {
    throw "Keystore was not found at $KeystorePath"
}

$keytoolOutput = & $keytool -list -v -keystore $KeystorePath -storepass $StorePassword -alias $Alias 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "keytool could not read the requested certificate."
}

$fingerprintMatch = [regex]::Match(
    ($keytoolOutput -join "`n"),
    'SHA256:\s*(?<fingerprint>(?:[0-9A-F]{2}:){31}[0-9A-F]{2})',
    [System.Text.RegularExpressions.RegexOptions]::IgnoreCase
)
if (-not $fingerprintMatch.Success) {
    throw 'The SHA-256 certificate fingerprint was not present in keytool output.'
}

$fingerprint = $fingerprintMatch.Groups['fingerprint'].Value.ToUpperInvariant()
$assetLinks = @(
    [ordered]@{
        relation = @(
            'delegate_permission/common.handle_all_urls'
            'delegate_permission/common.get_login_creds'
        )
        target = [ordered]@{
            namespace = 'android_app'
            package_name = $PackageName
            sha256_cert_fingerprints = @($fingerprint)
        }
    }
)
$json = $assetLinks | ConvertTo-Json -Depth 6

if ($OutputPath) {
    $absoluteOutputPath = [System.IO.Path]::GetFullPath($OutputPath)
    $parent = Split-Path -Parent $absoluteOutputPath
    if (-not (Test-Path -LiteralPath $parent -PathType Container)) {
        throw "Output directory does not exist: $parent"
    }
    [System.IO.File]::WriteAllText(
        $absoluteOutputPath,
        $json + [Environment]::NewLine,
        [System.Text.UTF8Encoding]::new($false)
    )
}

$json
