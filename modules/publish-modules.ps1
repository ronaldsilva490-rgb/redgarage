param(
    [string]$SshTarget = 'ubuntu@redsystems.top',
    [string]$SshKey = (Join-Path $env:USERPROFILE '.ssh\oracle_vm')
)

$ErrorActionPreference = 'Stop'
$moduleRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$publicUrl = 'https://redsystems.top/athlon/modules/'
$entries = @{}
$files = Get-ChildItem -LiteralPath $moduleRoot -Filter '*.json' | Where-Object Name -ne 'index.json' | Sort-Object Name
if (-not $files) { throw 'Nenhum pacote modular encontrado.' }
foreach ($file in $files) {
    $module = Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
    if ($module.schema -ne 1 -or $module.id -notmatch '^[a-z0-9-]{1,40}$' -or [long]$module.revision -lt 1) {
        throw "Metadados inválidos: $($file.Name)"
    }
    $hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    if (-not $entries.ContainsKey([string]$module.id) -or [long]$module.revision -gt [long]$entries[[string]$module.id].revision) {
        $entries[[string]$module.id] = [ordered]@{
        id = [string]$module.id
        revision = [long]$module.revision
        url = ($publicUrl + $file.Name)
        sha256 = $hash
        }
    }
}
$index = [ordered]@{ schema = 1; modules = @($entries.Values | Sort-Object id) }

$stageName = 'red-garage-modules-' + [guid]::NewGuid().ToString('N')
$stage = Join-Path $env:TEMP $stageName
$tempRoot = [System.IO.Path]::GetFullPath($env:TEMP).TrimEnd([System.IO.Path]::DirectorySeparatorChar) + [System.IO.Path]::DirectorySeparatorChar
$stageFull = [System.IO.Path]::GetFullPath($stage)
if (-not $stageFull.StartsWith($tempRoot, [System.StringComparison]::OrdinalIgnoreCase) -or
    [System.IO.Path]::GetFileName($stageFull) -notmatch '^red-garage-modules-[a-f0-9]{32}$') {
    throw "Pasta temporária inesperada: $stageFull"
}
if (-not (Test-Path -LiteralPath $SshKey)) { throw "Chave SSH não encontrada: $SshKey" }
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    $indexPath = Join-Path $stage 'index.json'
    $index | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $indexPath -Encoding utf8NoBOM
    foreach ($entry in $index.modules) {
        $source = Join-Path $moduleRoot ([IO.Path]::GetFileName([uri]$entry.url))
        $destination = "${SshTarget}:/home/ubuntu/athlon-client/public/modules/$([IO.Path]::GetFileName($source)).new"
        & scp -i $SshKey $source $destination
        if ($LASTEXITCODE -ne 0) { throw "Falha no envio do pacote $($entry.id)." }
    }
    $indexDestination = "${SshTarget}:/home/ubuntu/athlon-client/public/modules/index.json.new"
    & scp -i $SshKey $indexPath $indexDestination
    if ($LASTEXITCODE -ne 0) { throw 'Falha no envio do índice dos pacotes.' }

    $moves = @($index.modules | ForEach-Object {
        $name = [IO.Path]::GetFileName([uri]$_.url)
        "mv -f '/home/ubuntu/athlon-client/public/modules/$name.new' '/home/ubuntu/athlon-client/public/modules/$name'"
    })
    $moves += "mv -f '/home/ubuntu/athlon-client/public/modules/index.json.new' '/home/ubuntu/athlon-client/public/modules/index.json'"
    & ssh -i $SshKey -o BatchMode=yes $SshTarget ($moves -join ' && ')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao ativar os pacotes modulares na VM.' }
    Write-Host ("Pacotes publicados: " + (($index.modules | ForEach-Object { "$($_.id) R$($_.revision)" }) -join ', '))
} finally {
    if ([System.IO.Path]::GetFullPath($stage).StartsWith($tempRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
    }
}
