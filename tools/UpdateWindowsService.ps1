# Explicit owner-run update of the already registered direct JVM service.
# Only its executable/argument-file path changes. No password, stop or start.
param([Parameter(Mandatory = $true)][string]$PackageDirectory)
$ErrorActionPreference = 'Stop'
$name = 'LotroCompanionExport'
$principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Administrator approval is needed for the service update.' }
$build = (Resolve-Path -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) 'target\local-dev')).ProviderPath
$package = (Resolve-Path -LiteralPath $PackageDirectory).ProviderPath
if ((Split-Path -Parent $package) -ine $build -or (Split-Path -Leaf $package) -notlike 'service-*') { throw 'Select the latest local Companion service build.' }
$pointer = [IO.File]::ReadAllText((Join-Path $build 'service-latest.txt')).Trim()
if ((Resolve-Path -LiteralPath $pointer).ProviderPath -ine $package) { throw 'Build pointer changed. Run Build and update Windows service again.' }
if (-not (Test-Path -LiteralPath (Join-Path $package 'classes\delta\games\lotro\integration\mqtt\WindowsServiceExport.class') -PathType Leaf)) { throw 'Build the direct Windows service package first.' }
$argsFile = (Resolve-Path -LiteralPath (Join-Path $package 'service.args')).ProviderPath
$java = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $package 'service-java.txt')).Trim())).ProviderPath
$account = [IO.File]::ReadAllText((Join-Path $package 'service-account.txt')).Trim()
if ([IO.Path]::GetFileName($java) -ine 'java.exe' -or $argsFile.Contains('"') -or $java.Contains('"') -or [string]::IsNullOrWhiteSpace($account)) { throw 'Invalid service build package.' }
function Get-AccountSid([string]$Account) {
    if ($Account.StartsWith('.\')) { $Account = $env:COMPUTERNAME + $Account.Substring(1) }
    return [Security.Principal.NTAccount]::new($Account).Translate([Security.Principal.SecurityIdentifier]).Value
}
$service = Get-CimInstance -ClassName Win32_Service -Filter "Name='$name'"
if ($null -eq $service) { throw 'Service is not installed. Use Build and install Windows service.' }
if ($service.State -ne 'Stopped') { throw 'Stop the Companion service first; this task leaves it stopped.' }
if ($service.StartName -in @('LocalSystem','NT AUTHORITY\SYSTEM','NT AUTHORITY\LOCAL SERVICE','NT AUTHORITY\NETWORK SERVICE')) { throw 'Unexpected privileged service account.' }
$virtual = $service.StartName -ieq ('NT SERVICE\' + $name)
if ($virtual) {
    . (Join-Path $PSScriptRoot 'WindowsServiceAccount.ps1')
    $access = Get-CompanionVirtualAccess $package ([Security.Principal.NTAccount]::new($account).Translate([Security.Principal.SecurityIdentifier]))
} elseif ((Get-AccountSid $service.StartName) -ne (Get-AccountSid $account)) {
    throw 'The installed service and build must use the same normal Companion account.'
}
# Only our existing direct JVM format in the same versioned build directory.
if ($service.PathName -notmatch '^"([^"\r\n]+\\java\.exe)" "@([^"\r\n]+\\service\.args)"$') { throw 'Registered service is not the expected Companion JVM. Review it manually.' }
$oldArgs = $Matches[2]
$oldPackage = Split-Path -Parent $oldArgs
if ((Split-Path -Parent $oldPackage) -ine $build -or (Split-Path -Leaf $oldPackage) -notlike 'service-*') { throw 'Registered service comes from another build directory.' }
$imagePath = '"' + $java + '" "@' + $argsFile + '"'
if ($service.PathName -ceq $imagePath) { Write-Output 'Service already points to the latest successful package; it remains stopped.'; return }
# Exact Win32 API: all non-path arguments are NULL or SERVICE_NO_CHANGE.
# https://learn.microsoft.com/en-us/windows/win32/api/winsvc/nf-winsvc-changeserviceconfigw
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.ComponentModel;
public static class CompanionServicePathUpdate {
  [DllImport("advapi32.dll", EntryPoint="OpenSCManagerW", CharSet=CharSet.Unicode, SetLastError=true, ExactSpelling=true)]
  static extern IntPtr OpenManager(string machine, string database, uint access);
  [DllImport("advapi32.dll", EntryPoint="OpenServiceW", CharSet=CharSet.Unicode, SetLastError=true, ExactSpelling=true)]
  static extern IntPtr OpenService(IntPtr manager, string name, uint access);
  [DllImport("advapi32.dll", EntryPoint="ChangeServiceConfigW", CharSet=CharSet.Unicode, SetLastError=true, ExactSpelling=true)]
  [return: MarshalAs(UnmanagedType.Bool)]
  static extern bool ChangeConfig(IntPtr service, uint type, uint start, uint error, string path, string group, IntPtr tag, string dependencies, string user, string password, string display);
  [DllImport("advapi32.dll", SetLastError=true)]
  [return: MarshalAs(UnmanagedType.Bool)]
  static extern bool CloseServiceHandle(IntPtr handle);
  public static void SetPath(string path) {
    IntPtr manager = OpenManager(null, null, 0x0001);
    if (manager == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
    try {
      IntPtr service = OpenService(manager, "LotroCompanionExport", 0x0002);
      if (service == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
      try {
        if (!ChangeConfig(service, uint.MaxValue, uint.MaxValue, uint.MaxValue, path, null, IntPtr.Zero, null, null, null, null))
          throw new Win32Exception(Marshal.GetLastWin32Error());
      } finally { CloseServiceHandle(service); }
    } finally { CloseServiceHandle(manager); }
  }
}
'@
# Freshly confirm registration and stopped state immediately before the only write.
$before = Get-CimInstance -ClassName Win32_Service -Filter "Name='$name'"
if ($null -eq $before -or $before.State -ne 'Stopped' -or $before.PathName -cne $service.PathName -or $before.StartName -cne $service.StartName -or $before.StartMode -cne $service.StartMode) { throw 'Service changed during review. No update made.' }
if ($virtual) { Grant-CompanionVirtualAccess $access }
[CompanionServicePathUpdate]::SetPath($imagePath)
$after = Get-CimInstance -ClassName Win32_Service -Filter "Name='$name'"
if ($null -eq $after -or $after.State -ne 'Stopped' -or $after.PathName -cne $imagePath -or $after.StartName -cne $before.StartName -or $after.StartMode -cne $before.StartMode) { throw 'Service update outcome not confirmed. Inspect Windows Services before starting.' }
Write-Output 'Companion service updated to the latest build. Open Companion normally and use Start service.'
