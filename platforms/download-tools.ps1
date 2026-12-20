$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot 'tools'
New-Item -ItemType Directory -Force -Path $root | Out-Null
$packages = @(
    @{File='jdk.zip'; Url='https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21%2B9/OpenJDK17U-jdk_x64_windows_hotspot_17.0.21_9.zip'; Algorithm='SHA256'; Hash='98518ecf554465057ee5509462631deeee374bc368c12a411d225cd29381f84b'; Directory='jdk'},
    @{File='platform.zip'; Url='https://dl.google.com/android/repository/platform-36_r02.zip'; Algorithm='SHA1'; Hash='2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576'; Directory='platform'},
    @{File='build-tools.zip'; Url='https://dl.google.com/android/repository/build-tools_r36_windows.zip'; Algorithm='SHA1'; Hash='f16ccffd34de8790dede813a6c7d8e2c11a27b50'; Directory='build-tools'},
    @{File='amneziawg-official.apk'; Url='https://github.com/amnezia-vpn/amneziawg-android/releases/download/v3.1.20260814/AmneziaWG-3.1.202060814.apk'; Algorithm='SHA256'; Hash='74f109a948f012e8b90b4055e98bb9bee77bbb8e5d0fe7d5a057dd9698009697'; Directory=$null}
)
foreach ($p in $packages) {
    $archive = Join-Path $root $p.File
    if (!(Test-Path -LiteralPath $archive)) { Invoke-WebRequest -Uri $p.Url -OutFile $archive }
    if ((Get-FileHash -LiteralPath $archive -Algorithm $p.Algorithm).Hash -ne $p.Hash) { throw ('Checksum mismatch: '+$p.File) }
    if ($p.Directory -and !(Test-Path -LiteralPath (Join-Path $root $p.Directory))) {
        Expand-Archive -LiteralPath $archive -DestinationPath (Join-Path $root $p.Directory)
    }
    Write-Output ($p.File + ': verified')
}
