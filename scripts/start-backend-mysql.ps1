param([switch]$Check)

$ErrorActionPreference = 'Stop'

function Read-PrivatePassword([string]$prompt) {
    $secret = Read-Host -Prompt $prompt -AsSecureString
    try {
        if ($secret.Length -eq 0) { throw 'A database password is required.' }
        $address = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
        try {
            [Runtime.InteropServices.Marshal]::PtrToStringBSTR($address)
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($address)
        }
    } finally {
        $secret.Dispose()
    }
}

$expoProjectRoot = (Get-Item -LiteralPath $PSScriptRoot).Parent.FullName
$expoBackendPath = Join-Path $expoProjectRoot 'backend'
if (-not (Test-Path -LiteralPath $expoBackendPath -PathType Container)) {
    throw "ExpoSync backend directory not found: $expoBackendPath"
}
$expoBackendPath = (Resolve-Path -LiteralPath $expoBackendPath).Path
$expoMavenWrapper = Join-Path $expoBackendPath 'mvnw.cmd'
if (-not (Test-Path -LiteralPath $expoMavenWrapper -PathType Leaf)) {
    throw "ExpoSync Maven Wrapper not found: $expoMavenWrapper"
}

& (Join-Path $PSScriptRoot 'use-java21.ps1')
$expoMavenHome = Join-Path $expoProjectRoot '.cache\maven'
$expoMavenRepository = Join-Path $expoMavenHome 'repository'
$startupEnvironment = @{ MAVEN_USER_HOME = $expoMavenHome }
$previousEnvironment = @{}

try {
    if (-not $Check) {
        $startupEnvironment.EXPOSYNC_DB_URL = 'jdbc:mysql://localhost:3306/exposync_db'
        $startupEnvironment.EXPOSYNC_DB_USERNAME = 'exposync_app'
        $startupEnvironment.EXPOSYNC_FLYWAY_USERNAME = 'exposync_migrator'
        $startupEnvironment.EXPOSYNC_DB_PASSWORD = Read-PrivatePassword 'ExpoSync application database password'
        $startupEnvironment.EXPOSYNC_FLYWAY_PASSWORD = Read-PrivatePassword 'ExpoSync Flyway database password'
    }

    foreach ($name in $startupEnvironment.Keys) {
        $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $startupEnvironment[$name], 'Process')
    }

    Push-Location -LiteralPath $expoBackendPath
    try {
        if ($Check) {
            Write-Output "ExpoSync project root: $expoProjectRoot"
            Write-Output "ExpoSync backend directory: $((Get-Location).Path)"
            Write-Output "ExpoSync Maven Wrapper: $expoMavenWrapper"
            Write-Output "ExpoSync Maven cache: $expoMavenHome"
            & $expoMavenWrapper "-Dmaven.repo.local=$expoMavenRepository" --version
        } else {
            & $expoMavenWrapper "-Dmaven.repo.local=$expoMavenRepository" '-Dspring-boot.run.profiles=dev,mysql' spring-boot:run
        }
        if ($LASTEXITCODE -ne 0) { throw "ExpoSync Maven Wrapper exited with code $LASTEXITCODE." }
    } finally {
        Pop-Location
    }
} finally {
    foreach ($name in $previousEnvironment.Keys) {
        if ($null -eq $previousEnvironment[$name]) {
            $environmentPath = "Env:$name"
            if (Test-Path -LiteralPath $environmentPath) {
                Remove-Item -LiteralPath $environmentPath
            }
        } else {
            [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
        }
    }
    $startupEnvironment.Clear()
    $previousEnvironment.Clear()
}
