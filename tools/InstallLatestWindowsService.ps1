# Build as the normal user, then elevate only the requested install or update.
param([switch]$Update, [switch]$Passwordless, [switch]$Rebuild)
if ($Rebuild -and ($Update -or $Passwordless)) { throw 'Rebuild automatically chooses installation or update.' }
if ($Update -and $Passwordless) { throw 'Passwordless is an installation option; use the ordinary update task for an installed service.' }
$ErrorActionPreference = 'Stop'
$build = Join-Path (Split-Path -Parent $PSScriptRoot) 'target\local-dev'
$pointer = Join-Path $build 'service-latest.txt'
if (-not (Test-Path -LiteralPath $pointer -PathType Leaf)) {
    throw 'Run Companion: Build Windows service first.'
}
$package = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText($pointer).Trim())).ProviderPath
$buildPath = (Resolve-Path -LiteralPath $build).ProviderPath
if ((Split-Path -Parent $package) -ine $buildPath -or
    -not ((Split-Path -Leaf $package) -like 'service-*') -or
    -not (Test-Path -LiteralPath (Join-Path $package 'service-account.txt') -PathType Leaf)) {
    throw 'The last build package is invalid. Run Companion: Build Windows service again.'
}
$installerName = if ($Rebuild) { 'RebuildWindowsService.ps1' } elseif ($Update) { 'UpdateWindowsService.ps1' } else { 'InstallWindowsService.ps1' }
$installer = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot $installerName)).ProviderPath
Write-Output "Selected Windows service package: $package"
$principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if ($principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    if ($Passwordless) { & $installer -PackageDirectory $package -Passwordless } else { & $installer -PackageDirectory $package }
    return
}

# These are literal, resolved Windows paths. Quotes cannot be part of a Windows file name.
# Start-Process joins arguments into one command line, so quote paths explicitly.
if ($installer.Contains('"') -or $package.Contains('"')) {
    throw 'Invalid installer or package path.'
}
$arguments = '-NoProfile -File "' + $installer + '" -PackageDirectory "' + $package + '"'
if ($Passwordless) { $arguments += ' -Passwordless' }
$process = Start-Process -FilePath (Join-Path $PSHOME 'powershell.exe') -ArgumentList $arguments `
    -Verb RunAs -Wait -PassThru
if ($process.ExitCode -ne 0) {
    throw "Windows service install/update failed (exit code $($process.ExitCode)). Review the installer output."
}
if ($Rebuild) { Write-Output 'Service rebuild completed; see service status above.' } else { Write-Output 'Service install/update completed. Open Companion normally and use Start service.' }
