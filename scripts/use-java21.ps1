# Dot-source this script from PowerShell before invoking Maven.
param([string]$JdkPath)

$candidates = @($JdkPath)
if (-not $JdkPath) {
    $candidates = @(
        $env:JAVA_HOME
        'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
    )
    $roots = @(
        (Join-Path $env:ProgramFiles 'Eclipse Adoptium')
        (Join-Path $env:ProgramFiles 'Java')
    )
    foreach ($root in $roots) {
        if (Test-Path -LiteralPath $root) {
            $candidates += Get-ChildItem -LiteralPath $root -Directory -Filter 'jdk-21*' |
                Select-Object -ExpandProperty FullName
        }
    }
}

foreach ($candidate in $candidates) {
    if (-not $candidate) { continue }
    $bin = Join-Path $candidate 'bin'
    $java = Join-Path $bin 'java.exe'
    $javac = Join-Path $bin 'javac.exe'
    if (-not (Test-Path -LiteralPath $java) -or -not (Test-Path -LiteralPath $javac)) { continue }

    $runtime = & $java -version 2>&1 | ForEach-Object { $_.ToString() }
    if ($LASTEXITCODE -ne 0 -or ($runtime -join "`n") -notmatch 'version "21(?:[.+-]|")') { continue }
    $compiler = & $javac -version 2>&1 | ForEach-Object { $_.ToString() }
    if ($LASTEXITCODE -ne 0 -or ($compiler -join "`n") -notmatch '^javac 21(?:[.+-]|$)') { continue }

    $env:JAVA_HOME = (Resolve-Path -LiteralPath $candidate).Path
    $bin = Join-Path $env:JAVA_HOME 'bin'
    $remainingPath = $env:Path -split ';' | Where-Object { $_ -and $_.TrimEnd('\') -ne $bin }
    $env:Path = (@($bin) + @($remainingPath)) -join ';'
    $runtime
    $compiler
    return
}

throw 'A working Java 21 JDK was not found. Pass -JdkPath with the installed JDK directory.'
