# Dot-source this script from PowerShell before invoking Maven.
param([string]$JdkPath)

$java21Candidates = @($JdkPath)
if (-not $JdkPath) {
    $java21Candidates = @(
        $env:JAVA_HOME
        'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
    )
    $javaInstallationRoots = @(
        (Join-Path $env:ProgramFiles 'Eclipse Adoptium')
        (Join-Path $env:ProgramFiles 'Java')
    )
    foreach ($javaInstallationRoot in $javaInstallationRoots) {
        if (Test-Path -LiteralPath $javaInstallationRoot) {
            $java21Candidates += Get-ChildItem -LiteralPath $javaInstallationRoot -Directory -Filter 'jdk-21*' |
                Select-Object -ExpandProperty FullName
        }
    }
}

foreach ($java21Candidate in $java21Candidates) {
    if (-not $java21Candidate) { continue }
    $java21Bin = Join-Path $java21Candidate 'bin'
    $java21Executable = Join-Path $java21Bin 'java.exe'
    $javac21Executable = Join-Path $java21Bin 'javac.exe'
    if (-not (Test-Path -LiteralPath $java21Executable) -or -not (Test-Path -LiteralPath $javac21Executable)) { continue }

    $java21RuntimeVersion = & { $ErrorActionPreference = 'Continue'; & $java21Executable -version 2>&1 } | ForEach-Object { $_.ToString() }
    if ($LASTEXITCODE -ne 0 -or ($java21RuntimeVersion -join "`n") -notmatch 'version "21(?:[.+-]|")') { continue }
    $java21CompilerVersion = & { $ErrorActionPreference = 'Continue'; & $javac21Executable -version 2>&1 } | ForEach-Object { $_.ToString() }
    if ($LASTEXITCODE -ne 0 -or ($java21CompilerVersion -join "`n") -notmatch '^javac 21(?:[.+-]|$)') { continue }

    $env:JAVA_HOME = (Resolve-Path -LiteralPath $java21Candidate).Path
    $java21Bin = Join-Path $env:JAVA_HOME 'bin'
    $pathWithoutJava21Bin = $env:Path -split ';' | Where-Object { $_ -and $_.TrimEnd('\') -ne $java21Bin }
    $env:Path = (@($java21Bin) + @($pathWithoutJava21Bin)) -join ';'
    $java21RuntimeVersion
    $java21CompilerVersion
    return
}

throw 'A working Java 21 JDK was not found. Pass -JdkPath with the installed JDK directory.'
