param(
    [Parameter(Mandatory = $true)]
    [string]$ReleaseNotes,
    [string]$SshTarget = 'ubuntu@redsystems.top',
    [string]$SshKey = (Join-Path $env:USERPROFILE '.ssh\oracle_vm')
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$manifestPath = Join-Path $repoRoot 'AndroidManifest.xml'
$apkPath = Join-Path $repoRoot 'out\RED-Garage.apk'
if (-not (Test-Path -LiteralPath $apkPath)) { throw "APK assinado não encontrado: $apkPath" }
if (-not (Test-Path -LiteralPath $SshKey)) { throw "Chave SSH não encontrada: $SshKey" }

[xml]$manifest = Get-Content -LiteralPath $manifestPath -Raw
$package = $manifest.manifest.package
$versionCode = [int]$manifest.manifest.versionCode
$versionName = [string]$manifest.manifest.versionName
$sha256 = (Get-FileHash -LiteralPath $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()
$apkName = if ($package -eq 'top.redsystems.garage') { 'RED-Garage-next.apk' } else { 'RED-Garage.apk' }
$manifestName = if ($package -eq 'top.redsystems.garage') { 'RED-Garage-next-update.json' } else { 'RED-Garage-update.json' }
$apkUrl = "https://redsystems.top/athlon/$apkName"
$release = [ordered]@{
    package = $package
    versionCode = $versionCode
    versionName = $versionName
    apkUrl = $apkUrl
    sha256 = $sha256
    releaseNotes = $ReleaseNotes
} | ConvertTo-Json -Depth 4

$stage = Join-Path $env:TEMP ('red-garage-ota-' + [guid]::NewGuid().ToString('N'))
$tempRoot = [System.IO.Path]::GetFullPath($env:TEMP).TrimEnd([System.IO.Path]::DirectorySeparatorChar) + [System.IO.Path]::DirectorySeparatorChar
$stageFullPath = [System.IO.Path]::GetFullPath($stage)
if (-not $stageFullPath.StartsWith($tempRoot, [System.StringComparison]::OrdinalIgnoreCase) -or
    [System.IO.Path]::GetFileName($stageFullPath) -notmatch '^red-garage-ota-[a-f0-9]{32}$') {
    throw "Temporary OTA path is outside its expected location: $stageFullPath"
}
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    $releasePath = Join-Path $stage $manifestName
    [System.IO.File]::WriteAllText($releasePath, $release, [System.Text.UTF8Encoding]::new($false))
    $remote = "$SshTarget`:/home/ubuntu/athlon-client/public/"

    & scp -i $SshKey $apkPath ($remote + ($apkName + '.new'))
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao enviar o APK para a VM.' }
    & scp -i $SshKey $releasePath ($remote + ($manifestName + '.new'))
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao enviar o manifesto OTA para a VM.' }
    $remoteApk = "/home/ubuntu/athlon-client/public/$apkName"
    $remoteManifest = "/home/ubuntu/athlon-client/public/$manifestName"
    & ssh -i $SshKey $SshTarget "mv -f '$remoteApk.new' '$remoteApk' && mv -f '$remoteManifest.new' '$remoteManifest'"
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao ativar a versão OTA na VM.' }
    Write-Host "Publicado RED Garage $versionName ($versionCode) em $apkName"
    Write-Host "SHA-256: $sha256"
} finally {
    Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
}
