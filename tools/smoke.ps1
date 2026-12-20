param(
    [string] $Game = "$PSScriptRoot\..\..\$([char]0x6784)$([char]0x5EFA)\Mindustry-v160.1\Mindustry.jar",
    [string] $Mod = "$PSScriptRoot\..\..\$([char]0x6784)$([char]0x5EFA)\MlogCopilot\MlogCopilot-dev.jar",
    [ValidateSet("zh", "en")]
    [string] $Language = "zh"
)
$ErrorActionPreference = "Stop"
$Game = (Resolve-Path -LiteralPath $Game).Path
$Mod = (Resolve-Path -LiteralPath $Mod).Path
$root = Join-Path $PSScriptRoot "..\build\smoke"
[void][IO.Directory]::CreateDirectory("$root\data\mods")
[void][IO.Directory]::CreateDirectory("$root\temp")
$root = (Resolve-Path $root).Path
$lang = if($Language -eq "en"){ "en" } else { "zh" }
$country = if($Language -eq "en"){ "US" } else { "CN" }
$old = @($env:APPDATA, $env:LOCALAPPDATA, $env:MINDUSTRY_DATA_DIR)
Push-Location $root
try {
    $env:MINDUSTRY_DATA_DIR = "$root\data"
    $env:APPDATA = $env:LOCALAPPDATA = $env:MINDUSTRY_DATA_DIR
    Copy-Item -LiteralPath $Mod -Destination "$root\data\mods\MlogCopilot-dev.jar" -Force
    & javac -encoding UTF-8 -cp $Game -d $root "$PSScriptRoot\Smoke.java"
    if ($LASTEXITCODE) { throw "Compilation failed" }
    & java "-Djava.io.tmpdir=$root\temp" "-Duser.home=$root" "-Duser.language=$lang" "-Duser.country=$country" -cp "$Game;$root" Smoke
    if ($LASTEXITCODE) { throw "Smoke test failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
    $env:APPDATA, $env:LOCALAPPDATA, $env:MINDUSTRY_DATA_DIR = $old
}
