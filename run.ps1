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

    # Check JDBC driver
    if (!(Test-Path -LiteralPath $JdbcJar -PathType Leaf)) {
        throw 'JDBC driver not found.'
    }

    $JdbcJar = (Resolve-Path -LiteralPath $JdbcJar).Path

    # Find JDK
    if (!$JdkBin) {

        if ($env:JAVA_HOME -and
            (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {

            $JdkBin = Join-Path $env:JAVA_HOME 'bin'

        } else {

            $JdkBin = Split-Path (
                Get-Command javac.exe -ErrorAction Stop
            ).Source
        }
    }

    $java = Join-Path $JdkBin 'java.exe'

    $javac = Join-Path $JdkBin 'javac.exe'

    if (!(Test-Path $java) -or !(Test-Path $javac)) {
        throw 'Java JDK not found.'
    }

    # Java source and output directories
    $source = Join-Path $PSScriptRoot 'backend/src'

    $classPath = Join-Path $PSScriptRoot 'backend/classes'

    # Find all Java source files
    $files = Get-ChildItem -LiteralPath $source `
        -Filter '*.java' -Recurse -File

    if (!$files) {
        throw 'Java source files not found.'
    }

    # Create output directory
    New-Item -ItemType Directory `
        -Path $classPath -Force | Out-Null

    # Compile all Java classes
    Write-Host 'Compiling Java files...' -ForegroundColor Cyan

    & $javac -encoding UTF-8 `
        -cp "$JdbcJar" `
        -d "$classPath" `
        $files.FullName

    if ($LASTEXITCODE -ne 0) {
        throw 'Java compilation failed.'
    }

    Write-Host 'Compilation successful.' -ForegroundColor Green

    # Oracle username
    $dbUser = $env:INVENTORY_DB_USER

    if ([string]::IsNullOrWhiteSpace($dbUser)) {
        $dbUser = 'IMS1'
    }

    # Get Oracle password
    if (!$env:INVENTORY_DB_PASSWORD) {

        $secret = Read-Host "Enter Oracle password for $dbUser" `
            -AsSecureString

        if (!$secret.Length) {
            throw 'Oracle password is required.'
        }

        $credential = [System.Management.Automation.PSCredential]::new(
            $dbUser, $secret
        )

        $env:INVENTORY_DB_PASSWORD =
            $credential.GetNetworkCredential().Password

        $clearPassword = $true
    }

    # JVM options
    $javaOptions = @(
        '-Doracle.net.CONNECT_TIMEOUT=3000',
        '-Doracle.jdbc.ReadTimeout=10000',
        '-cp',
        "$classPath;$JdbcJar"
    )

    # Test Oracle database connection
    Write-Host 'Checking database connection...' -ForegroundColor Cyan

    & $java @javaOptions com.inventory.Connn

    if ($LASTEXITCODE -ne 0) {
        throw 'Oracle connection failed.'
    }

    # Connection test only
    if ($CheckConnection) {
        return
    }

    # Start application server
    Write-Host 'Starting Inventory Management System...' `
        -ForegroundColor Green

    if ($NoBrowser) {

        & $java @javaOptions com.inventory.Server

    } else {

        & $java @javaOptions com.inventory.Server --edge
    }

    if ($LASTEXITCODE -ne 0) {
        throw 'Server failed to start.'
    }

} finally {

    # Remove password from environment
    if ($clearPassword) {

        Remove-Item Env:\INVENTORY_DB_PASSWORD `
            -ErrorAction SilentlyContinue
    }

    Pop-Location
}