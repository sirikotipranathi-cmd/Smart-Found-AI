$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (-not $env:SMARTFIND_DB_URL) {
    $env:SMARTFIND_DB_URL = 'jdbc:mysql://localhost:3306/smartfind_ai?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC'
}
$passwordPointer = [IntPtr]::Zero
$securePassword = $null
try {
    if (-not $env:SMARTFIND_DB_USER) {
        $databaseUser = Read-Host 'MySQL username [root]'
        $env:SMARTFIND_DB_USER = if ([string]::IsNullOrWhiteSpace($databaseUser)) {
            'root'
        } else {
            $databaseUser.Trim()
        }
    }

    if (-not $env:SMARTFIND_DB_PASSWORD) {
        $securePassword = Read-Host 'Enter MySQL password (press Enter if blank)' -AsSecureString
        $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        $env:SMARTFIND_DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer)
    }

    $outputDirectory = Join-Path $PSScriptRoot 'backend\out'
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
    $connector = Join-Path $PSScriptRoot 'backend\lib\mysql-connector-j-26.7.0.jar'
    $sources = Get-ChildItem (Join-Path $PSScriptRoot 'backend\src') -Filter '*.java' |
        ForEach-Object { $_.FullName }

    & javac -encoding UTF-8 -cp $connector -d $outputDirectory $sources
    if ($LASTEXITCODE -ne 0) {
        throw 'Java compilation failed.'
    }

    $classpath = $outputDirectory + [IO.Path]::PathSeparator + $connector
    & java '-cp' $classpath 'ApiServer'
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
}
finally {
    if ($passwordPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer)
    }
    if ($null -ne $securePassword) {
        $securePassword.Dispose()
    }
    Remove-Item Env:\SMARTFIND_DB_PASSWORD -ErrorAction SilentlyContinue
}
