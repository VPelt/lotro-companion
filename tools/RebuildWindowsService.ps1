# One elevated lifecycle operation, after the normal-user build succeeded.
param([Parameter(Mandatory = $true)][string]$PackageDirectory)
$ErrorActionPreference = 'Stop'
$name = 'LotroCompanionExport'
$principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'Administrator approval is needed for the service rebuild.'
}
$build = (Resolve-Path -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) 'target\local-dev')).ProviderPath
$package = (Resolve-Path -LiteralPath $PackageDirectory).ProviderPath
$latest = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $build 'service-latest.txt')).Trim())).ProviderPath
if ($latest -ine $package -or (Split-Path -Parent $package) -ine $build -or (Split-Path -Leaf $package) -notlike 'service-*') {
    throw 'Use the latest successful local Companion service build.'
}
if (-not (Test-Path -LiteralPath (Join-Path $package 'classes\delta\games\lotro\integration\mqtt\WindowsServiceExport.class') -PathType Leaf)) {
    throw 'The Windows service build is incomplete.'
}
$argsFile = (Resolve-Path -LiteralPath (Join-Path $package 'service.args')).ProviderPath
$java = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $package 'service-java.txt')).Trim())).ProviderPath
if ([IO.Path]::GetFileName($java) -ine 'java.exe' -or $java.Contains('"') -or $argsFile.Contains('"')) {
    throw 'Invalid service build package.'
}
$imagePath = '"' + $java + '" "@' + $argsFile + '"'
$account = [IO.File]::ReadAllText((Join-Path $package 'service-account.txt')).Trim()
$ownerSid = [Security.Principal.NTAccount]::new($account).Translate([Security.Principal.SecurityIdentifier])
$profile = Get-ItemProperty -LiteralPath ('HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList\' + $ownerSid.Value) -Name ProfileImagePath
$ownerHome = (Resolve-Path -LiteralPath ([Environment]::ExpandEnvironmentVariables($profile.ProfileImagePath))).ProviderPath
$recordedHome = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $package 'service-home.txt')).Trim())).ProviderPath
if ($ownerHome -ine $recordedHome) { throw 'The build owner home does not match the Windows user profile.' }
$settings = Join-Path $ownerHome '.lotrocompanion\mqtt.properties'

function Test-ExportEnabled {
    # MqttSettings.save writes this single generated Java Properties flag.
    # Do not change settings or read credentials; the service independently
    # validates the entire persisted intent before any actual capture.
    if (-not (Test-Path -LiteralPath $settings -PathType Leaf)) { return $false }
    $flags = @(Get-Content -LiteralPath $settings | Where-Object { $_ -match '^\s*periodicEnabled\s*=' })
    return ($flags.Count -eq 1 -and $flags[0] -match '^\s*periodicEnabled\s*=\s*true\s*$')
}
function Get-Registration {
    Get-CimInstance -ClassName Win32_Service -Filter "Name='$name'"
}
function Wait-ForState([string]$State) {
    $controller = Get-Service -Name $name
    $controller.WaitForStatus([System.ServiceProcess.ServiceControllerStatus]$State, [TimeSpan]::FromSeconds(60))
}
$prior = Get-Registration
if ($null -eq $prior) {
    Write-Output 'Installing passwordless Companion service.'
    & (Join-Path $PSScriptRoot 'InstallWindowsService.ps1') -PackageDirectory $package -Passwordless
} else {
    # Never stop an unrelated service or one registered from another checkout.
    if ($prior.PathName -notmatch '^"([^"\r\n]+\\java\.exe)" "@([^"\r\n]+\\service\.args)"$') {
        throw 'Registered service is not the expected Companion JVM.'
    }
    $oldPackage = Split-Path -Parent $Matches[2]
    if ((Split-Path -Parent $oldPackage) -ine $build -or (Split-Path -Leaf $oldPackage) -notlike 'service-*') {
        throw 'Registered Companion service belongs to another checkout.'
    }
    if ($prior.StartName -ieq ('NT SERVICE\' + $name)) {
        . (Join-Path $PSScriptRoot 'WindowsServiceAccount.ps1')
        $null = Get-CompanionVirtualAccess $package $ownerSid
    } else {
        $serviceAccount = $prior.StartName
        if ($serviceAccount.StartsWith('.\')) { $serviceAccount = $env:COMPUTERNAME + $serviceAccount.Substring(1) }
        $serviceSid = [Security.Principal.NTAccount]::new($serviceAccount).Translate([Security.Principal.SecurityIdentifier])
        if ($serviceSid.Value -ne $ownerSid.Value) { throw 'Service and build must use the same Companion account.' }
    }
    if ($prior.PathName -cne $imagePath) {
        $controller = Get-Service -Name $name
        if ($controller.Status -eq 'StartPending') { Wait-ForState 'Running' }
        $controller.Refresh()
        if ($controller.Status -eq 'Running') {
            Write-Output 'Stopping Companion service for update.'
            Stop-Service -Name $name
        } elseif ($controller.Status -notin @('Stopped','StopPending')) {
            throw 'Service is in an unexpected state; no update performed.'
        }
        try {
            Wait-ForState 'Stopped'
            & (Join-Path $PSScriptRoot 'UpdateWindowsService.ps1') -PackageDirectory $package
        } catch {
            # If no path change occurred, restore the previous running service
            # when still enabled instead of leaving it stopped after a failed update.
            $current = Get-Registration
            if ($null -ne $current -and $current.PathName -ceq $prior.PathName -and
                $current.State -eq 'Stopped' -and (Test-ExportEnabled)) {
                try { Start-Service -Name $name } catch { Write-Warning 'Previous service could not be restarted.' }
            }
            throw
        }
    } else { Write-Output 'Service already points to the latest build.' }
}
$registered = Get-Registration
if ($null -eq $registered -or $registered.PathName -cne $imagePath) {
    throw 'Service registration does not point to the latest build.'
}
if (Test-ExportEnabled) {
    if ((Get-Service -Name $name).Status -eq 'StopPending') { Wait-ForState 'Stopped' }
    if ((Get-Service -Name $name).Status -eq 'Stopped') {
        Write-Output 'Starting Companion service.'
        Start-Service -Name $name
    }
    Wait-ForState 'Running'
    Write-Output 'Companion service rebuilt and running.'
} else {
    Write-Output 'Companion service rebuilt. Periodic export is disabled in Companion settings; left stopped if stopped.'
}
