$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (-not $env:SMARTFIND_DB_URL) {
    $env:SMARTFIND_DB_URL = 'jdbc:mysql://localhost:3306/smartfind_ai?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC'
}

$passwordPointer = [IntPtr]::Zero
$securePassword = $null
$newPasswordPointer = [IntPtr]::Zero
$confirmationPointer = [IntPtr]::Zero
$newPassword = $null
$confirmation = $null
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
        $securePassword = Read-Host 'MySQL password (input hidden)' -AsSecureString
        $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        $env:SMARTFIND_DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer)
    }

    $env:SMARTFIND_RESET_EMAIL = Read-Host 'SmartFind account email'
    $newPassword = Read-Host 'New password (min 6 chars; input hidden)' -AsSecureString
    $confirmation = Read-Host 'Confirm new password (input hidden)' -AsSecureString
    $newPasswordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($newPassword)
    $confirmationPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($confirmation)
    $env:SMARTFIND_RESET_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($newPasswordPointer)
    $env:SMARTFIND_RESET_CONFIRMATION = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($confirmationPointer)

    $outputDirectory = Join-Path $PSScriptRoot 'backend\out'
    New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
    $connector = Join-Path $PSScriptRoot 'backend\lib\mysql-connector-j-26.7.0.jar'
    $sources = Get-ChildItem (Join-Path $PSScriptRoot 'backend\src') -Filter '*.java' |
        ForEach-Object { $_.FullName }

    & javac -encoding UTF-8 -cp $connector -d $outputDirectory $sources
    if ($LASTEXITCODE -ne 0) {
        throw 'Java compilation failed.'
    }

    & java -cp ($outputDirectory + ';' + $connector) ResetPassword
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
    if ($newPasswordPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($newPasswordPointer)
    }
    if ($confirmationPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($confirmationPointer)
    }
    if ($null -ne $newPassword) {
        $newPassword.Dispose()
    }
    if ($null -ne $confirmation) {
        $confirmation.Dispose()
    }
    Remove-Item Env:\SMARTFIND_RESET_EMAIL -ErrorAction SilentlyContinue
    Remove-Item Env:\SMARTFIND_RESET_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:\SMARTFIND_RESET_CONFIRMATION -ErrorAction SilentlyContinue
    Remove-Item Env:\SMARTFIND_DB_PASSWORD -ErrorAction SilentlyContinue
}
