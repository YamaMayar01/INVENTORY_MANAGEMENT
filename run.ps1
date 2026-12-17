param(
    [string]$JdbcJar = (Join-Path $PSScriptRoot 'lib\ojdbc11.jar'),
    [string]$JdkBin = '',
    [switch]$CheckConnection,
    [switch]$NoBrowser
)

$ErrorActionPreference = 'Stop'
$clearPassword = $false

Push-Location $PSScriptRoot

try {

    # Check JDBC Driver
    if (!(Test-Path $JdbcJar -PathType Leaf)) {
        throw 'JDBC Driver not found in lib folder.'
    }

    # Find Java and Java Compiler
    if ($JdkBin) {

        $java = Join-Path $JdkBin 'java.exe'
        $javac = Join-Path $JdkBin 'javac.exe'

    } else {

        $java = (Get-Command java.exe -ErrorAction Stop).Source
        $javac = (Get-Command javac.exe -ErrorAction Stop).Source
    }

    # Find Java source files
    $source = Join-Path $PSScriptRoot 'backend/src'

    $files = Get-ChildItem $source -Filter '*.java' -Recurse

    if (!$files) {
        throw 'Java source files not found.'
    }

    # Create compiled classes folder
    $classPath = Join-Path $PSScriptRoot 'backend/classes'

    New-Item -ItemType Directory -Path $classPath -Force |
        Out-Null

    # Compile Java files
    Write-Host 'Compiling Java files...'

    & $javac -encoding UTF-8 `
        -cp "$JdbcJar" `
        -d "$classPath" `
        $files.FullName

    if ($LASTEXITCODE -ne 0) {
        throw 'Java compilation failed.'
    }

    Write-Host 'Compilation successful.'

    $dbUser = $env:INVENTORY_DB_USER
    if ([string]::IsNullOrWhiteSpace($dbUser)) { $dbUser = 'IMS1' }

    # Get Oracle password
    if (!$env:INVENTORY_DB_PASSWORD) {

        $secret = Read-Host ("Enter Oracle password for {0}" -f $dbUser) `
            -AsSecureString

        if (!$secret.Length) {
            throw 'Oracle password is required.'
        }

        $credential = New-Object `
            System.Management.Automation.PSCredential(
                $dbUser, $secret
            )

        $env:INVENTORY_DB_PASSWORD =
            $credential.GetNetworkCredential().Password

        $clearPassword = $true
    }

    # Java options
    $javaOptions = @(
        '-Doracle.net.CONNECT_TIMEOUT=3000',
        '-Doracle.jdbc.ReadTimeout=10000',
        '-cp',
        "$classPath;$JdbcJar"
    )

    # Test database connection
    & $java @javaOptions com.inventory.Connn

    if ($LASTEXITCODE -ne 0) {
        throw 'Oracle connection failed.'
    }

    # Only check connection
    if ($CheckConnection) {
        return
    }

    # Start server
    Write-Host 'Starting Inventory Management System...'

    if ($NoBrowser) {

        & $java @javaOptions com.inventory.Server

    } else {

        & $java @javaOptions com.inventory.Server --edge
    }

    if ($LASTEXITCODE -ne 0) {
        throw 'Server failed to start.'
    }

} finally {

    # Remove temporary password
    if ($clearPassword) {

        Remove-Item Env:\INVENTORY_DB_PASSWORD `
            -ErrorAction SilentlyContinue
    }

    Pop-Location
}