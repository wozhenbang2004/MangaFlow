param(
    [Parameter(Mandatory)][string] $BuildDirectory,
    [Parameter(Mandatory)][ValidateSet('x64', 'ARM64')][string] $Architecture
)
$ErrorActionPreference = 'Stop'
$cmake = (Get-Command cmake.exe -ErrorAction SilentlyContinue).Source
if (-not $cmake) {
    $vsWhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
    if (Test-Path -LiteralPath $vsWhere) {
        $cmake = & $vsWhere -latest -products '*' -find 'Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe' |
            Select-Object -First 1
    }
}
if (-not $cmake) { throw 'Building the Windows glass requires CMake and Visual Studio C++ Build Tools.' }
& $cmake -S $PSScriptRoot -B $BuildDirectory -A $Architecture
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $cmake --build $BuildDirectory --config Release --target kayo_glass
exit $LASTEXITCODE
