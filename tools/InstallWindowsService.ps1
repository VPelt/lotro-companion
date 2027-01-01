# Explicit owner-run, elevated one-time installation of the Companion service.
# Build the versioned package as the normal Companion user first.
param(
    [Parameter(Mandatory = $true)]
    [string]$PackageDirectory,
    [switch]$Passwordless
)

$ErrorActionPreference = 'Stop'
$name = 'LotroCompanionExport'
$principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'Open PowerShell as administrator for this one-time installation.'
}
if (Get-Service -Name $name -ErrorAction SilentlyContinue) {
    throw 'The Companion service is already registered. Stop and review that installation; this installer will not overwrite it.'
}
$package = (Resolve-Path -LiteralPath $PackageDirectory).ProviderPath
if (-not (Test-Path -LiteralPath (Join-Path $package 'classes\delta\games\lotro\integration\mqtt\WindowsServiceExport.class') -PathType Leaf)) {
    throw 'Build the direct Windows service package first.'
}
$argsFile = (Resolve-Path -LiteralPath (Join-Path $package 'service.args')).ProviderPath
$java = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $package 'service-java.txt')).Trim())).ProviderPath
$account = [IO.File]::ReadAllText((Join-Path $package 'service-account.txt')).Trim()
if ([IO.Path]::GetFileName($java) -ine 'java.exe' -or
    $argsFile.Contains('"') -or $java.Contains('"') -or
    [string]::IsNullOrWhiteSpace($account)) {
    throw 'Invalid service build package.'
}
$accountSid = [Security.Principal.NTAccount]::new($account).Translate([Security.Principal.SecurityIdentifier])
$credential = $null
if ($Passwordless) {
    . (Join-Path $PSScriptRoot 'WindowsServiceAccount.ps1')
    $access = Get-CompanionVirtualAccess $package $accountSid
} else {
    $credential = Get-Credential -UserName $account -Message 'Use the same normal Windows account that runs LOTRO Companion.'
    if ($null -eq $credential) { throw 'Installation cancelled.' }
    $providedSid = [Security.Principal.NTAccount]::new($credential.UserName).Translate([Security.Principal.SecurityIdentifier])
    if ($providedSid.Value -ne $accountSid.Value) { throw 'The service account must match the normal Companion build account.' }
}

# Direct JVM process; no GUI launcher, scheduler or worker process.
$imagePath = '"' + $java + '" "@' + $argsFile + '"'
$sc = Join-Path $env:SystemRoot 'System32\sc.exe'
$created = $false
try {
    # Manual until the ordinary-runtime privilege restriction and exact GUI
    # service rights have been set. The password stays with Windows SCM.
    if ($Passwordless) {
        New-CompanionVirtualService $imagePath
        $created = $true
        Grant-CompanionVirtualAccess $access
    } else {
        $null = New-Service -Name $name -BinaryPathName $imagePath -DisplayName 'LOTRO Companion Export' `
            -Description 'Periodic LOTRO Companion character export' -StartupType Manual -Credential $credential
        $created = $true
    }

    & $sc privs $name SeChangeNotifyPrivilege | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not set the service required privileges.' }
    $privileges = & $sc qprivs $name
    if ($LASTEXITCODE -ne 0) { throw 'Could not read the service required privileges.' }
    $privilegeNames = @([regex]::Matches(($privileges -join "`n"), 'Se[A-Za-z]+Privilege') | ForEach-Object Value | Select-Object -Unique)
    if ($privilegeNames.Count -ne 1 -or $privilegeNames[0] -ne 'SeChangeNotifyPrivilege') {
        throw 'Unexpected service required privileges; not starting service.'
    }

    # Preserve the service's existing DACL and grant only the normal account
    # QUERY_STATUS, START and STOP (0x4 | 0x10 | 0x20). No generic rights.
    $security = & $sc sdshow $name
    if ($LASTEXITCODE -ne 0) { throw 'Could not read the new service DACL.' }
    $sddl = ($security | Where-Object { $_ -match '^\s*(O:|G:|D:|S:)' } | Select-Object -First 1)
    if ([string]::IsNullOrWhiteSpace($sddl)) { throw 'No existing service DACL was returned.' }
    $descriptor = [Security.AccessControl.RawSecurityDescriptor]::new($sddl.Trim())
    $acl = $descriptor.DiscretionaryAcl
    if ($null -eq $acl) { throw 'Missing service DACL.' }
    $ace = [Security.AccessControl.CommonAce]::new([Security.AccessControl.AceFlags]::None,
        [Security.AccessControl.AceQualifier]::AccessAllowed,0x34,$accountSid,$false,$null)
    $position = $acl.Count
    for ($i = 0; $i -lt $acl.Count; $i++) {
        if (($acl[$i].AceFlags -band [Security.AccessControl.AceFlags]::Inherited) -ne [Security.AccessControl.AceFlags]::None) {
            $position = $i; break
        }
    }
    $acl.InsertAce($position,$ace)
    $newDacl = $descriptor.GetSddlForm([Security.AccessControl.AccessControlSections]::Access)
    & $sc sdset $name $newDacl | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not grant the normal Companion account service controls.' }

    # Boot continuation is gated by the existing persisted enabled setting.
    # Do NOT start here: the normal Companion GUI supplies explicit activation.
    Set-Service -Name $name -StartupType Automatic
    Write-Output 'LOTRO Companion Export registered, stopped. Open the reviewed Companion GUI and choose Start service.'
} catch {
    if ($created) {
        # Only the just-created, never-started service; no existing service or
        # files are removed. A failed cleanup is surfaced to the owner.
        & $sc delete $name | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'The incomplete service registration could not be removed.' }
    }
    throw
} finally {
    $credential = $null
}
