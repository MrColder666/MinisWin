<#
  Minis - Windows toast helper (no extra modules, PowerShell 5.1 / Windows 10-11)

  Windows notifications for an unpackaged Win32 app need exactly two things:
  a Start-Menu shortcut that carries an AppUserModelID (AUMID), and a WinRT
  ToastNotifier created with that same AUMID. Both are done here, with no
  PowerShell gallery modules and nothing to install:

    [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType=WindowsRuntime]

  Contract with the Kotlin side (com.openminis.desktop.system.ToastHelper):

    powershell -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass
               -WindowStyle Hidden -EncodedCommand <base64 utf-16le>

  The encoded command is the bootstrap ToastHelper builds (PowerShell.bootstrapScript):
  it pins [Console]::OutputEncoding to UTF-8, invokes THIS script with the parameters
  as single-quoted literals and re-exits with the script's exit code:

    & '<this script>' -Mode 'post' -Payload 'C:\Users\…\toast-xyz.json'
    exit $LASTEXITCODE

  Why not `-File toast.ps1 -Payload <path>`: on a profile such as C:\Users\张伟 the
  JDK hands the child an ANSI command line and PowerShell 5.1 decodes it with the
  ANSI code page, so both paths arrive as mojibake ("payload not found" / a shortcut
  pointing at a wrong path). v0.8.6 moved every non-ASCII value into the encoded
  command, so the argument vector is pure ASCII. -Mode/-Payload themselves are
  unchanged, and the JSON payload is read as UTF-8 (with a BOM written by the caller).

  -Mode post        build the toast XML from <json> and show it
  -Mode register    create/replace the Start-Menu shortcut + AppUserModelId keys
  -Mode unregister  remove them
  -Mode status      print one JSON line describing what is available

  Exit codes (a real machine check needs them, see docs):
    0  ok
    1  bad arguments
    2  WinRT unavailable (older Windows / PowerShell constraint) -> caller falls back
    3  notifications disabled for the app or the user          -> caller falls back
    4  shortcut/registration failed but the toast may still show
    5  unexpected failure (message on stdout)

  Everything is written to stdout as one line; the caller logs it verbatim, so a
  failure degrades visibly in the desktop settings screen instead of silently doing nothing.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('post', 'register', 'unregister', 'status')]
    [string] $Mode,

    # Path to the JSON payload written by ToastHelper (post mode).
    [string] $Payload = '',

    [string] $Aumid = 'OpenMinis.MinisWin.Desktop',
    [string] $ExePath = '',
    [string] $ShortcutPath = '',
    [string] $IconPath = ''
)

$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false } catch { }

$ShortcutDefault = Join-Path ([Environment]::GetFolderPath('Programs')) 'Minis.lnk'

function Fail([int] $code, [string] $message) {
    [Console]::Out.WriteLine($message)
    exit $code
}

function Ok([string] $message) {
    if ($message) { [Console]::Out.WriteLine($message) }
    exit 0
}

# ---------------------------------------------------------------------------
# Shortcut with an AppUserModelID.
#
# WScript.Shell can create a .lnk but cannot write the System.AppUserModel.ID
# property, so the shortcut is written through IShellLink + IPropertyStore from
# an in-memory C# type (Add-Type compiles it in-memory; nothing lands on disk).
# If Add-Type is blocked by policy the plain shortcut is still created -- the
# toast then shows without the app's name, which is worse but not broken.
# ---------------------------------------------------------------------------
$ShellLinkSource = @'
using System;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Text;

public static class MinisShellLink
{
    [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
    private class CShellLink { }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("000214F9-0000-0000-C000-000000000046")]
    private interface IShellLinkW
    {
        void GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder pszFile, int cch, IntPtr pfd, uint fFlags);
        void GetIDList(out IntPtr ppidl);
        void SetIDList(IntPtr pidl);
        void GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder pszName, int cch);
        void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string pszName);
        void GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder pszDir, int cch);
        void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string pszDir);
        void GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder pszArgs, int cch);
        void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string pszArgs);
        void GetHotkey(out short pwHotkey);
        void SetHotkey(short wHotkey);
        void GetShowCmd(out int piShowCmd);
        void SetShowCmd(int iShowCmd);
        void GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder pszIconPath, int cch, out int piIcon);
        void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string pszIconPath, int iIcon);
        void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string pszPathRel, uint dwReserved);
        void Resolve(IntPtr hwnd, uint fFlags);
        void SetPath([MarshalAs(UnmanagedType.LPWStr)] string pszFile);
    }

    [StructLayout(LayoutKind.Sequential, Pack = 4)]
    private struct PropertyKey
    {
        public Guid FormatId;
        public uint PropertyId;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct PropVariant
    {
        [FieldOffset(0)] public ushort VariantType;
        [FieldOffset(8)] public IntPtr PointerValue;
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99")]
    private interface IPropertyStore
    {
        void GetCount(out uint cProps);
        void GetAt(uint iProp, out PropertyKey pkey);
        void GetValue(ref PropertyKey key, out PropVariant pv);
        void SetValue(ref PropertyKey key, ref PropVariant pv);
        void Commit();
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("0000010b-0000-0000-C000-000000000046")]
    private interface IPersistFile
    {
        void GetClassID(out Guid pClassID);
        [PreserveSig] int IsDirty();
        void Load([MarshalAs(UnmanagedType.LPWStr)] string pszFileName, uint dwMode);
        void Save([MarshalAs(UnmanagedType.LPWStr)] string pszFileName, [MarshalAs(UnmanagedType.Bool)] bool fRemember);
        void SaveCompleted([MarshalAs(UnmanagedType.LPWStr)] string pszFileName);
        void GetCurFile(out IntPtr ppszFileName);
    }

    // PKEY_AppUserModel_ID {9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3}, 5
    public static void Create(string shortcutPath, string target, string arguments,
                              string workingDirectory, string iconPath, string aumid, string description)
    {
        var link = (IShellLinkW)new CShellLink();
        link.SetPath(target);
        if (!string.IsNullOrEmpty(arguments)) link.SetArguments(arguments);
        if (!string.IsNullOrEmpty(workingDirectory)) link.SetWorkingDirectory(workingDirectory);
        if (!string.IsNullOrEmpty(iconPath)) link.SetIconLocation(iconPath, 0);
        if (!string.IsNullOrEmpty(description)) link.SetDescription(description);

        var key = new PropertyKey();
        key.FormatId = new Guid("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3");
        key.PropertyId = 5;

        var value = new PropVariant();
        value.VariantType = 31; // VT_LPWSTR
        value.PointerValue = Marshal.StringToCoTaskMemUni(aumid);
        try
        {
            var store = (IPropertyStore)link;
            store.SetValue(ref key, ref value);
            store.Commit();
        }
        finally
        {
            Marshal.FreeCoTaskMem(value.PointerValue);
        }

        ((IPersistFile)link).Save(shortcutPath, true);
    }
}
'@

function Set-AppUserModelIdKeys([string] $aumid, [string] $icon) {
    # The registry form is what let Windows show the right name/icon in the
    # Action Center banner before the shortcut is picked up, and it survives a
    # shortcut-less install.
    $key = "HKCU:\Software\Classes\AppUserModelId\$aumid"
    if (-not (Test-Path -LiteralPath $key)) { New-Item -Path $key -Force | Out-Null }
    Set-ItemProperty -LiteralPath $key -Name 'DisplayName' -Value 'Minis' -Force
    if ($icon) {
        Set-ItemProperty -LiteralPath $key -Name 'IconUri' -Value $icon -Force
        Set-ItemProperty -LiteralPath $key -Name 'IconBackgroundColor' -Value 'FF101419' -Force
    }
}

function Remove-AppUserModelIdKeys([string] $aumid) {
    $key = "HKCU:\Software\Classes\AppUserModelId\$aumid"
    if (Test-Path -LiteralPath $key) { Remove-Item -LiteralPath $key -Recurse -Force }
}

function New-Shortcut([string] $shortcut, [string] $aumid, [string] $exe, [string] $icon) {
    if ([string]::IsNullOrWhiteSpace($shortcut)) { $shortcut = $ShortcutDefault }
    $dir = Split-Path -Parent $shortcut
    if ($dir -and -not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    if (Test-Path -LiteralPath $shortcut) { Remove-Item -LiteralPath $shortcut -Force }

    # An unpackaged app is launched by the shortcut; keep the console hidden by
    # pointing it at javaw-less jpackage launcher (the .exe already is a GUI app).
    $workingDirectory = if ($exe) { Split-Path -Parent $exe } else { '' }

    try {
        if (-not ('MinisShellLink' -as [type])) { Add-Type -TypeDefinition $ShellLinkSource -Language CSharp | Out-Null }
        [MinisShellLink]::Create($shortcut, $exe, '', $workingDirectory, $icon, $aumid, 'Minis')
        return 'shelllink+aumid'
    } catch {
        # Fall back to WScript.Shell: a valid shortcut, but without the AUMID.
        try {
            $wsh = New-Object -ComObject WScript.Shell
            $lnk = $wsh.CreateShortcut($shortcut)
            $lnk.TargetPath = $exe
            if ($workingDirectory) { $lnk.WorkingDirectory = $workingDirectory }
            if ($icon) { $lnk.IconLocation = "$icon,0" }
            $lnk.Description = 'Minis'
            $lnk.Save()
            return 'wscript (no aumid: ' + $_.Exception.Message + ')'
        } catch {
            return $null
        }
    }
}

# ---------------------------------------------------------------------------
# post
# ---------------------------------------------------------------------------
function Invoke-Post {
    if ([string]::IsNullOrWhiteSpace($Payload) -or -not (Test-Path -LiteralPath $Payload)) {
        Fail 2 "payload not found: $Payload"
    }

    try {
        $p = Get-Content -LiteralPath $Payload -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        Fail 2 ("payload unreadable: " + $_.Exception.Message)
    }

    $aumid = if ($p.aumid) { [string] $p.aumid } else { $Aumid }
    $title = [string] $p.title
    $body = [string] $p.body
    $launch = [string] $p.launch
    if ([string]::IsNullOrWhiteSpace($title)) { $title = 'Minis' }
    if ($title.Length -gt 120) { $title = $title.Substring(0, 120) }
    if ($body.Length -gt 600) { $body = $body.Substring(0, 600) + '...' }

    # Load the WinRT projections. On a Windows where the toast API is missing
    # (or the process is not allowed to use it) this throws and we exit 2 so the
    # Kotlin side can fall back to a tray balloon.
    try {
        [void][Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime]
        [void][Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime]
    } catch {
        Fail 2 ("winrt unavailable: " + $_.Exception.Message)
    }

    $permission = 'unknown'
    $notifier = $null
    try {
        $notifier = [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($aumid)
        $permission = [string] $notifier.Setting
    } catch {
        Fail 2 ("create toast notifier failed: " + $_.Exception.Message)
    }
    if ($permission -ne 'Enabled') {
        # DisabledForApplication / DisabledForUser / DisabledByGroupPolicy.
        Fail 3 "notifications $permission"
    }

    $esc = { param($s) [System.Security.SecurityElement]::Escape([string] $s) }

    $sb = New-Object System.Text.StringBuilder
    [void] $sb.Append('<toast activationType="foreground" scenario="default"')
    if ($launch) { [void] $sb.Append(' launch="' + (& $esc $launch) + '"') }
    [void] $sb.Append('><visual><binding template="ToastGeneric">')
    [void] $sb.Append('<text>' + (& $esc $title) + '</text>')
    if ($body) {
        # Emit up to two body lines; the generic template shows them in order.
        $lines = ($body -split "`r?`n") | Where-Object { $_.Trim().Length -gt 0 } | Select-Object -First 2
        foreach ($line in $lines) { [void] $sb.Append('<text>' + (& $esc $line.Trim()) + '</text>') }
    }
    [void] $sb.Append('</binding></visual>')

    $buttons = @()
    if ($p.buttons) { $buttons = @($p.buttons) }
    if ($buttons.Count -gt 0) {
        [void] $sb.Append('<actions>')
        foreach ($b in $buttons) {
            $label = [string] $b.label
            $arg = [string] $b.args
            if ([string]::IsNullOrWhiteSpace($label)) { continue }
            [void] $sb.Append('<action content="' + (& $esc $label) + '" arguments="' + (& $esc $arg) +
                '" activationType="foreground"/>')
        }
        [void] $sb.Append('</actions>')
    }
    [void] $sb.Append('</toast>')
    $xmlText = $sb.ToString()

    try {
        $doc = New-Object Windows.Data.Xml.Dom.XmlDocument
        $doc.LoadXml($xmlText)
        $toast = New-Object Windows.UI.Notifications.ToastNotification $doc
        if ($p.tag) {
            # Tag/Group make a re-post replace the previous toast instead of
            # stacking: 16 chars max, alphanumeric only.
            $tag = ([string] $p.tag) -replace '[^A-Za-z0-9]', ''
            if ($tag.Length -gt 16) { $tag = $tag.Substring(0, 16) }
            if ($tag) { $toast.Tag = $tag }
        }
        $notifier.Show($toast)
    } catch {
        Fail 5 ("show failed: " + $_.Exception.Message)
    }

    Ok "posted aumid=$aumid setting=$permission"
}

# ---------------------------------------------------------------------------
# register / unregister / status
# ---------------------------------------------------------------------------
function Invoke-Register {
    $shortcut = if ($ShortcutPath) { $ShortcutPath } else { $ShortcutDefault }
    $exe = $ExePath
    if ([string]::IsNullOrWhiteSpace($exe) -or -not (Test-Path -LiteralPath $exe)) {
        Fail 4 "exe not found: $exe"
    }
    $icon = if ($IconPath) { $IconPath } else { $exe }

    try { Set-AppUserModelIdKeys $Aumid $icon } catch {
        [Console]::Out.WriteLine("aumid keys failed: " + $_.Exception.Message)
    }

    $how = New-Shortcut $shortcut $Aumid $exe $icon
    if (-not $how) { Fail 4 "shortcut could not be created: $shortcut" }
    Ok "registered aumid=$Aumid shortcut=$shortcut mode=$how"
}

function Invoke-Unregister {
    $shortcut = if ($ShortcutPath) { $ShortcutPath } else { $ShortcutDefault }
    if (Test-Path -LiteralPath $shortcut) { Remove-Item -LiteralPath $shortcut -Force }
    Remove-AppUserModelIdKeys $Aumid
    Ok "unregistered aumid=$Aumid"
}

function Invoke-Status {
    $shortcut = if ($ShortcutPath) { $ShortcutPath } else { $ShortcutDefault }
    $winrt = $false
    $setting = 'Unavailable'
    try {
        [void][Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime]
        $winrt = $true
        try {
            $setting = [string]([Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($Aumid)).Setting
        } catch { $setting = 'Error: ' + $_.Exception.Message }
    } catch { }

    $obj = [ordered]@{
        winrt      = $winrt
        setting    = $setting
        aumid      = $Aumid
        shortcut   = $shortcut
        hasShortcut = (Test-Path -LiteralPath $shortcut)
        programDir = [Environment]::GetFolderPath('Programs')
    }
    Ok ($obj | ConvertTo-Json -Compress)
}

switch ($Mode) {
    'post' { Invoke-Post }
    'register' { Invoke-Register }
    'unregister' { Invoke-Unregister }
    'status' { Invoke-Status }
}
