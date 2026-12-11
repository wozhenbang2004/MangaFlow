[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$EngineRoot,
    [Parameter(Mandatory)][string]$LibmpvDirectory,
    [Parameter(Mandatory)][string]$CudaInferenceDirectory
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$root = (Resolve-Path -LiteralPath $EngineRoot).ProviderPath
$target = Join-Path $root 'animejanai-frame-ids-3e5c98b6d'
$members = @(
    @{
        Source = (Join-Path $LibmpvDirectory 'libmpv-2.dll')
        Path = 'player/libmpv-2.dll'
        Sha = 'cd1268612465c643d7cb6b7963cecabd95745ad11ac3a0db6171e0fce9771acf'
    },
    @{
        Source = (Join-Path $CudaInferenceDirectory 'aji.dll')
        Path = 'animejanai/inference/aji.dll'
        Sha = '20b439b2a1181fa5ae60d747c1b90ab356c9883a762ddd42523db55160d7e078'
    },
    @{
        Source = (Join-Path $CudaInferenceDirectory 'aji_cuda.dll')
        Path = 'animejanai/inference/aji_cuda.dll'
        Sha = 'dd3bc141ca57657cb5464ceae4bff370a7b92ce4773a96af3939301085192cae'
    },
    @{
        Source = (Join-Path $CudaInferenceDirectory 'cudart64_13.dll')
        Path = 'animejanai/inference/cudart64_13.dll'
        Sha = '05bfafcb97bd53b0089568a96e1e5bd6921637bd0853ff7f5342bd31a6a16890'
    }
)

function Assert-Hash([string]$File, [string]$Expected) {
    if (!(Test-Path -LiteralPath $File -PathType Leaf) -or
        (Get-FileHash -LiteralPath $File -Algorithm SHA256).Hash -ne $Expected) {
        throw "Unexpected runtime member: $File"
    }
}

if (Test-Path -LiteralPath $target) {
    if ((Get-Item -LiteralPath $target -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw "Unexpected runtime directory link: $target"
    }
    foreach ($member in $members) { Assert-Hash (Join-Path $target $member.Path) $member.Sha }
    Write-Output $target
    return
}

foreach ($member in $members) { Assert-Hash $member.Source $member.Sha }
$license = Join-Path $LibmpvDirectory 'LICENSE.LGPL'
if (!(Test-Path -LiteralPath $license -PathType Leaf)) {
    throw 'The official libmpv archive must include LICENSE.LGPL'
}

$staging = Join-Path $root ('.frame-ids-' + [Guid]::NewGuid().ToString('N'))
try {
    foreach ($member in $members) {
        $destination = Join-Path $staging $member.Path
        New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
        Copy-Item -LiteralPath $member.Source -Destination $destination
        Assert-Hash $destination $member.Sha
    }
    Copy-Item -LiteralPath $license -Destination (Join-Path $staging 'LICENSE.LGPL')
    @(
        'mpv source: https://github.com/the-database/mpv/tree/3e5c98b6dc09b4408f3ae65e43fcb92e0a146820'
        'LGPL Windows artifact: https://github.com/the-database/mpv/actions/runs/45323106824/artifacts/14890646292'
        'CUDA inference package: https://github.com/the-database/mpv-AnimeJaNai/releases/tag/3.13.0'
        'CUDA inference source: https://github.com/the-database/animejanai-inference/tree/v0.35.1'
    ) | Set-Content -LiteralPath (Join-Path $staging 'SOURCES.txt') -Encoding UTF8
    [IO.Directory]::Move($staging, $target)
    Write-Output $target
} finally {
    if (Test-Path -LiteralPath $staging -PathType Container) {
        $resolved = (Resolve-Path -LiteralPath $staging).ProviderPath
        if ($resolved -eq $staging -and (Split-Path -Parent $resolved) -eq $root) {
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
    }
}
