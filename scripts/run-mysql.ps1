param(
    [switch]$InitializeSchema,
    [switch]$Background,
    [string[]]$ApplicationArguments = @()
)

$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$credentialPath = Join-Path $env:LOCALAPPDATA 'HeartHarbor\mysql-credential.xml'
$jarPath = Join-Path $projectDirectory 'target\heartharbor-agent-0.1.0.jar'
if (!(Test-Path -LiteralPath $jarPath)) {
    throw 'Run mvn package before starting the application.'
}
if (!(Test-Path -LiteralPath $credentialPath)) {
    throw "Local encrypted credential is missing: $credentialPath"
}
if ($ApplicationArguments | Where-Object { $_ -match '(?i)(datasource|ddl-auto|naming|profiles)' }) {
    throw 'Database, naming and profile overrides are not accepted by this launcher.'
}

$credential = Import-Clixml -LiteralPath $credentialPath
if ($credential -isnot [System.Management.Automation.PSCredential]) {
    throw 'Invalid local credential format.'
}
$previousUsername = $env:DB_USERNAME
$previousPassword = $env:DB_PASSWORD
try {
    $env:DB_USERNAME = $credential.UserName
    $env:DB_PASSWORD = $credential.GetNetworkCredential().Password
    $bootArguments = @(
        '--spring.profiles.active=mysql',
        '--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/heartharbor_py?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai',
        '--spring.jpa.hibernate.naming.physical-strategy=com.heartharbor.agent.config.JavaTableNamingStrategy'
    )
    if ($InitializeSchema) {
        # Only java_* mappings are managed. Never use create/create-drop against the shared schema.
        $bootArguments += '--spring.jpa.hibernate.ddl-auto=update'
    } else {
        $bootArguments += '--spring.jpa.hibernate.ddl-auto=validate'
    }
    Push-Location -LiteralPath $projectDirectory
    try {
        if ($Background) {
            $logDirectory = Join-Path $projectDirectory 'logs'
            New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
            $logTag = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
            $stdoutPath = Join-Path $logDirectory "mysql-$logTag.out.log"
            $stderrPath = Join-Path $logDirectory "mysql-$logTag.err.log"
            # Windows native process arguments require quoting when they contain spaces.
            $arguments = @('-jar', ('"' + $jarPath + '"')) + $bootArguments + $ApplicationArguments
            $process = Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $arguments `
                -WorkingDirectory $projectDirectory -WindowStyle Hidden -PassThru `
                -RedirectStandardOutput $stdoutPath -RedirectStandardError $stderrPath
            [pscustomobject]@{ ProcessId = $process.Id; OutputLog = $stdoutPath; ErrorLog = $stderrPath }
        } else {
            & java -jar $jarPath @bootArguments @ApplicationArguments
            if ($LASTEXITCODE -ne 0) { throw "Application exited with code $LASTEXITCODE" }
        }
    } finally {
        Pop-Location
    }
} finally {
    $env:DB_USERNAME = $previousUsername
    $env:DB_PASSWORD = $previousPassword
    $credential = $null
}
