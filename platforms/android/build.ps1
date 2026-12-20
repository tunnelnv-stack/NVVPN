param([string]$OutputDirectory, [switch]$Diagnostic, [switch]$CompileOnly)
$ErrorActionPreference='Stop'
$buildArgs=@((Join-Path $PSScriptRoot 'build.py'))
if($OutputDirectory){$buildArgs+=@('--output',$OutputDirectory)}
if($CompileOnly){$buildArgs+='--compile-only'}
if($Diagnostic){$buildArgs+='--diagnostic'}
if($CompileOnly -or $Diagnostic){
    python @buildArgs
    if($LASTEXITCODE -ne 0){throw 'Android build failed'}
    return
}
# Existing release identity only. Never create a key, change ACL or reset its password.
$passwordFile=Join-Path $PSScriptRoot 'signing/password.dpapi'
$keystore=Join-Path $PSScriptRoot 'signing/finlandvpn-release.jks'
if(!(Test-Path -LiteralPath $keystore) -or !(Test-Path -LiteralPath $passwordFile)){throw 'Existing signing material unavailable. Run as its owner or use -Diagnostic; do not recreate the release key.'}
Add-Type -AssemblyName System.Security
$plain=$null
try {
    $plain=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($passwordFile),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
    $env:FINLAND_SIGNING_PASSWORD=[Text.Encoding]::UTF8.GetString($plain)
    python @buildArgs
    if($LASTEXITCODE -ne 0){throw 'Android build failed'}
} finally {
    $env:FINLAND_SIGNING_PASSWORD=$null
    if($null -ne $plain){[Array]::Clear($plain,0,$plain.Length)}
}
