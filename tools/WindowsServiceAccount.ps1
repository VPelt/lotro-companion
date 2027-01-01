# Windows owns the passwordless virtual account; the build owner is only the
# owner of Companion data and the GUI controller. No account password is used.
function Get-CompanionVirtualAccess([string]$Package, [Security.Principal.SecurityIdentifier]$OwnerSid) {
    $repo = (Resolve-Path -LiteralPath (Split-Path -Parent $PSScriptRoot)).ProviderPath
    $build = (Resolve-Path -LiteralPath (Join-Path $repo 'target\local-dev')).ProviderPath
    $packagePath = (Resolve-Path -LiteralPath $Package).ProviderPath
    if ((Split-Path -Parent $packagePath) -ine $build -or (Split-Path -Leaf $packagePath) -notlike 'service-*') {
        throw 'Use the local Companion build package.'
    }
    $profile = Get-ItemProperty -LiteralPath ('HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList\' + $OwnerSid.Value) -Name ProfileImagePath
    $ownerHome = (Resolve-Path -LiteralPath ([Environment]::ExpandEnvironmentVariables($profile.ProfileImagePath))).ProviderPath
    $recordedHome = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $packagePath 'service-home.txt')).Trim())).ProviderPath
    if ($recordedHome -ine $ownerHome) { throw 'The build owner home does not match the Windows user profile.' }
    $runtimeRoot = (Resolve-Path -LiteralPath (Join-Path $repo 'runtime')).ProviderPath
    $runtime = (Resolve-Path -LiteralPath ([IO.File]::ReadAllText((Join-Path $packagePath 'service-runtime.txt')).Trim())).ProviderPath
    if ($runtime -ine $runtimeRoot -and -not $runtime.StartsWith($runtimeRoot.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Passwordless service uses the checkout-local Companion runtime only.'
    }
    $envFile = Join-Path $repo '.env.local'
    if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
        throw 'For the passwordless service, set the existing MQTT password in Companion .env.local first.'
    }
    # Grant only app-owned paths, never the entire personal profile or checkout.
    $entries = @(
        @{ Path = $packagePath; Directory = $true; Right = 'ReadAndExecute'; Inherit = $true },
        @{ Path = $runtime; Directory = $true; Right = 'ReadAndExecute'; Inherit = $false },
        @{ Path = (Join-Path $runtime 'lib'); Directory = $true; Right = 'ReadAndExecute'; Inherit = $true },
        @{ Path = (Join-Path $runtime 'data'); Directory = $true; Right = 'Modify'; Inherit = $true },
        @{ Path = (Join-Path $ownerHome '.lotrocompanion'); Directory = $true; Right = 'Modify'; Inherit = $true },
        @{ Path = $envFile; Directory = $false; Right = 'Read'; Inherit = $false },
        @{ Path = (Join-Path $build 'org.eclipse.paho.client.mqttv3-1.2.5.jar'); Directory = $false; Right = 'ReadAndExecute'; Inherit = $false }
    )
    $logback = Join-Path $runtime 'logback.xml'
    if (Test-Path -LiteralPath $logback -PathType Leaf) {
        $entries += @{ Path = $logback; Directory = $false; Right = 'Read'; Inherit = $false }
    }
    foreach ($entry in $entries) {
        $item = Get-Item -LiteralPath $entry.Path -Force
        if ($item.PSIsContainer -ne $entry.Directory) { throw 'A required Companion path has the wrong type.' }
        # Refuse links/junctions before touching ACLs on the selected paths.
        $parent = $item
        while ($null -ne $parent) {
            if (($parent.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) { throw 'A Companion service path is a link or junction.' }
            $parentPath = Split-Path -Parent $parent.FullName
            if ([string]::IsNullOrWhiteSpace($parentPath) -or $parentPath -eq $parent.FullName) { break }
            $parent = Get-Item -LiteralPath $parentPath -Force
        }
    }
    return $entries
}

function Grant-CompanionVirtualAccess($Entries) {
    $sid = [Security.Principal.NTAccount]::new('NT SERVICE\LotroCompanionExport').Translate([Security.Principal.SecurityIdentifier])
    foreach ($entry in $Entries) {
        $acl = Get-Acl -LiteralPath $entry.Path
        $inheritance = if ($entry.Inherit) {
            [Security.AccessControl.InheritanceFlags]::ContainerInherit -bor [Security.AccessControl.InheritanceFlags]::ObjectInherit
        } else { [Security.AccessControl.InheritanceFlags]::None }
        $rule = [Security.AccessControl.FileSystemAccessRule]::new($sid,
            [Security.AccessControl.FileSystemRights]$entry.Right, $inheritance,
            [Security.AccessControl.PropagationFlags]::None, [Security.AccessControl.AccessControlType]::Allow)
        # Set the single explicit allow rule for this dedicated identity.
        # Windows propagates inheritance to ordinary descendants; no recursive
        # shell command, ownership change or unrelated ACL rewrite.
        $acl.SetAccessRule($rule)
        Set-Acl -LiteralPath $entry.Path -AclObject $acl
    }
}

function New-CompanionVirtualService([string]$ImagePath) {
    # CreateServiceW explicitly accepts a NULL password with the NT SERVICE
    # virtual account; avoid PowerShell credential prompts and CLI quoting.
    if (-not ('CompanionVirtualServiceRegistration' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.ComponentModel;
public static class CompanionVirtualServiceRegistration {
  [DllImport("advapi32.dll", EntryPoint="OpenSCManagerW", CharSet=CharSet.Unicode, SetLastError=true, ExactSpelling=true)]
  static extern IntPtr OpenManager(string machine, string database, uint access);
  [DllImport("advapi32.dll", EntryPoint="CreateServiceW", CharSet=CharSet.Unicode, SetLastError=true, ExactSpelling=true)]
  static extern IntPtr CreateService(IntPtr manager, string name, string display, uint access, uint type, uint start, uint error,
      string path, string group, IntPtr tag, string dependencies, string account, string password);
  [DllImport("advapi32.dll", SetLastError=true)]
  [return: MarshalAs(UnmanagedType.Bool)]
  static extern bool CloseServiceHandle(IntPtr handle);
  public static void Register(string path) {
    IntPtr manager = OpenManager(null, null, 0x0002);
    if (manager == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
    try {
      IntPtr service = CreateService(manager, "LotroCompanionExport", "LOTRO Companion Export", 0x0001,
        0x10, 3, 1, path, null, IntPtr.Zero, null, @"NT SERVICE\LotroCompanionExport", null);
      if (service == IntPtr.Zero) throw new Win32Exception(Marshal.GetLastWin32Error());
      CloseServiceHandle(service);
    } finally { CloseServiceHandle(manager); }
  }
}
'@
    }
    [CompanionVirtualServiceRegistration]::Register($ImagePath)
}
