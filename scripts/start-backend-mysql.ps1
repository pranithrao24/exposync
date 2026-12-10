[CmdletBinding(DefaultParameterSetName = 'Run')]
param(
    [Parameter(ParameterSetName = 'Check')][switch]$Check,
    [Parameter(ParameterSetName = 'ProvisionAdmin')][switch]$ProvisionAdmin,
    [Parameter(ParameterSetName = 'Run')]
    [Parameter(ParameterSetName = 'Gmail')][switch]$Google,
    [Parameter(ParameterSetName = 'Gmail', Mandatory = $true)][switch]$Gmail,
    [Parameter(ParameterSetName = 'Gmail')][switch]$AuthorizeLiveEmailVerification
)

$ErrorActionPreference = 'Stop'

if ($Gmail -and -not $AuthorizeLiveEmailVerification) {
    throw 'Gmail startup applies pending migrations and enables external delivery. Use -AuthorizeLiveEmailVerification only when both are authorized.'
}

function Read-PrivatePassword([string]$prompt) {
    $secret = Read-Host -Prompt $prompt -AsSecureString
    try {
        if ($secret.Length -eq 0) { throw 'A password is required.' }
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

$expoBackendJar = Join-Path $expoBackendPath 'target\exposync-0.1.0.jar'
if ($ProvisionAdmin -and -not (Test-Path -LiteralPath $expoBackendJar -PathType Leaf)) {
    throw "Build the ExpoSync backend before provisioning an administrator: $expoBackendJar"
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

        if ($Gmail) {
            $gmailMailbox = (Read-Host -Prompt 'Gmail sender email address').Trim()
            try {
                $parsedMailbox = [Net.Mail.MailAddress]::new($gmailMailbox)
            } catch {
                throw 'Enter a single Gmail sender email address.'
            }
            if ($parsedMailbox.Address -ne $gmailMailbox) {
                throw 'Enter only the Gmail email address.'
            }

            $startupEnvironment.EXPOSYNC_SMTP_PASSWORD = (Read-PrivatePassword 'Gmail App Password') -replace '\s', ''
            if ($startupEnvironment.EXPOSYNC_SMTP_PASSWORD -notmatch '^[A-Za-z0-9]{16}$') {
                throw 'Enter the 16-character Gmail App Password.'
            }

            $startupEnvironment.EXPOSYNC_EMAIL_MODE = 'smtp'
            $startupEnvironment.EXPOSYNC_EMAIL_VERIFY_URL = 'http://localhost:5173/verify-email'
            $startupEnvironment.EXPOSYNC_SMTP_HOST = 'smtp.gmail.com'
            $startupEnvironment.EXPOSYNC_SMTP_PORT = '587'
            $startupEnvironment.EXPOSYNC_SMTP_FROM = $gmailMailbox
            $startupEnvironment.EXPOSYNC_SMTP_USERNAME = $gmailMailbox
        }

        if ($Google) {
            $googleClientId = (Read-Host -Prompt 'Google OAuth client ID').Trim()
            if ([string]::IsNullOrWhiteSpace($googleClientId)) {
                throw 'A Google OAuth client ID is required.'
            }
            $startupEnvironment.EXPOSYNC_GOOGLE_CLIENT_ID = $googleClientId
            $startupEnvironment.EXPOSYNC_GOOGLE_CLIENT_SECRET = Read-PrivatePassword 'Google OAuth client secret'
            $startupEnvironment.EXPOSYNC_GOOGLE_REDIRECT_URI = 'http://localhost:5173/api/v1/login/oauth2/code/google'
        }

        if (-not $ProvisionAdmin -and -not $env:EXPOSYNC_JWT_SECRET) {
            $key = New-Object byte[] 32
            $random = [Security.Cryptography.RandomNumberGenerator]::Create()
            try {
                $random.GetBytes($key)
                $startupEnvironment.EXPOSYNC_JWT_SECRET = [Convert]::ToBase64String($key)
            } finally {
                [Array]::Clear($key, 0, $key.Length)
                $random.Dispose()
            }
        }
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
        } elseif ($ProvisionAdmin) {
            & (Join-Path $env:JAVA_HOME 'bin\java.exe') -jar $expoBackendJar `
                '--spring.profiles.active=mysql,provision-admin' '--spring.main.web-application-type=none'
        } else {
            & $expoMavenWrapper "-Dmaven.repo.local=$expoMavenRepository" '-Dspring-boot.run.profiles=dev,mysql' spring-boot:run
        }
        if ($LASTEXITCODE -ne 0) { throw "ExpoSync backend command exited with code $LASTEXITCODE." }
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
