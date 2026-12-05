<#
.SYNOPSIS
  minis-computer — native Windows computer-use helper for the Minis agent.

.DESCRIPTION
  Screenshot, mouse, keyboard, window enumeration/focus and UI Automation for
  the desktop build. Every command prints JSON on stdout; screenshots are saved
  as PNG under %LOCALAPPDATA%\Minis\computer\shots and their path is returned.

  Commands:
    screenshot [-Window <title>] [-Out <path>]
    click -X <int> -Y <int> [-Button left|right|middle] [-Count 1|2]
    move -X <int> -Y <int>
    drag -X1 <int> -Y1 <int> -X2 <int> -Y2 <int>
    scroll -Direction up|down [-Amount 3]
    type -Text "<text>"
    key -Keys "CTRL+S"
    windows
    focus -Title "<substring>" | -Pid <int>
    uia [-Depth 3] [-Window <title>] [-Max 200]
    size

  Exit codes: 0 ok, 2 bad arguments, 3 target not found, 4 failed.
#>

[CmdletBinding()]
param(
    [Parameter(Position = 0, Mandatory = $true)]
    [string]$Command,

    [int]$X = -1, [int]$Y = -1,
    [int]$X1 = -1, [int]$Y1 = -1, [int]$X2 = -1, [int]$Y2 = -1,
    [string]$Button = 'left',
    [ValidateSet(1, 2, 3)]
    [int]$Count = 1,
    [ValidateSet('up', 'down')]
    [string]$Direction = 'down',
    [int]$Amount = 3,
    [string]$Text = '',
    [string]$Keys = '',
    [string]$Title = '',
    [int]$Pid = 0,
    [string]$Out = '',
    [int]$Depth = 3,
    [int]$Max = 200,
    [string]$Window = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing

$root = Join-Path $env:LOCALAPPDATA 'Minis\computer'
$shots = Join-Path $root 'shots'
New-Item -ItemType Directory -Force -Path $shots | Out-Null

Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class Win32 {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, IntPtr e);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
    [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
}
"@

function Out-Json($obj) {
    $obj | ConvertTo-Json -Compress -Depth 8
}

function Save-Shot {
    param([System.Drawing.Rectangle]$Rect, [string]$Path)
    $bmp = New-Object System.Drawing.Bitmap $Rect.Width, $Rect.Height
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($Rect.X, $Rect.Y, 0, 0, $bmp.Size)
    $g.Dispose()
    $bmp.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

function Find-Window {
    param([string]$TitleSub, [int]$ProcessId)
    if ($ProcessId -gt 0) {
        return Get-Process -Id $ProcessId | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
    }
    if ([string]::IsNullOrWhiteSpace($TitleSub)) { return $null }
    return Get-Process | Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -like "*$TitleSub*" } |
           Sort-Object { $_.MainWindowTitle.Length } | Select-Object -First 1
}

switch ($Command.ToLowerInvariant()) {
    'size' {
        $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
        Out-Json @{ ok = $true; screen = @{ x = $b.X; y = $b.Y; width = $b.Width; height = $b.Height } }
    }

    'screenshot' {
        if (-not [string]::IsNullOrWhiteSpace($Window)) {
            $p = Find-Window -TitleSub $Window -ProcessId 0
            if (-not $p) { Out-Json @{ ok = $false; error = "window not found: $Window" }; exit 3 }
            $rect = New-Object Win32+RECT
            [void][Win32]::GetWindowRect($p.MainWindowHandle, [ref]$rect)
            $r = [System.Drawing.Rectangle]::new($rect.Left, $rect.Top, $rect.Right - $rect.Left, $rect.Bottom - $rect.Top)
        } else {
            $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
            $r = [System.Drawing.Rectangle]::new($b.X, $b.Y, $b.Width, $b.Height)
        }
        $path = if ($Out) { $Out } else { Join-Path $shots ("shot-" + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + ".png") }
        Save-Shot -Rect $r -Path $path
        Out-Json @{ ok = $true; path = $path; width = $r.Width; height = $r.Height }
    }

    'move' {
        if ($X -lt 0 -or $Y -lt 0) { Out-Json @{ ok = $false; error = 'need -X and -Y' }; exit 2 }
        [void][Win32]::SetCursorPos($X, $Y)
        Out-Json @{ ok = $true; x = $X; y = $Y }
    }

    'click' {
        if ($X -lt 0 -or $Y -lt 0) { Out-Json @{ ok = $false; error = 'need -X and -Y' }; exit 2 }
        [void][Win32]::SetCursorPos($X, $Y)
        Start-Sleep -Milliseconds 40
        $down = switch ($Button) { 'left' { 0x0002 } 'right' { 0x0008 } 'middle' { 0x0020 } }
        $up   = switch ($Button) { 'left' { 0x0004 } 'right' { 0x0010 } 'middle' { 0x0040 } }
        for ($i = 0; $i -lt $Count; $i++) {
            [Win32]::mouse_event($down, 0, 0, 0, [IntPtr]::Zero)
            [Win32]::mouse_event($up, 0, 0, 0, [IntPtr]::Zero)
            Start-Sleep -Milliseconds 60
        }
        Out-Json @{ ok = $true; x = $X; y = $Y; button = $Button; count = $Count }
    }

    'drag' {
        if ($X1 -lt 0 -or $Y1 -lt 0 -or $X2 -lt 0 -or $Y2 -lt 0) { Out-Json @{ ok = $false; error = 'need -X1 -Y1 -X2 -Y2' }; exit 2 }
        [void][Win32]::SetCursorPos($X1, $Y1); Start-Sleep -Milliseconds 40
        [Win32]::mouse_event(0x0002, 0, 0, 0, [IntPtr]::Zero)
        $steps = 12
        for ($i = 1; $i -le $steps; $i++) {
            [void][Win32]::SetCursorPos([int]($X1 + ($X2 - $X1) * $i / $steps), [int]($Y1 + ($Y2 - $Y1) * $i / $steps))
            Start-Sleep -Milliseconds 15
        }
        [Win32]::mouse_event(0x0004, 0, 0, 0, [IntPtr]::Zero)
        Out-Json @{ ok = $true; from = @($X1, $Y1); to = @($X2, $Y2) }
    }

    'scroll' {
        $amount = if ($Direction -eq 'up') { 120 * $Amount } else { -120 * $Amount }
        [Win32]::mouse_event(0x0800, 0, 0, [uint32]$amount, [IntPtr]::Zero)
        Out-Json @{ ok = $true; direction = $Direction; amount = $Amount }
    }

    'type' {
        if ([string]::IsNullOrEmpty($Text)) { Out-Json @{ ok = $false; error = 'need -Text' }; exit 2 }
        [System.Windows.Forms.SendKeys]::SendWait($Text)
        Out-Json @{ ok = $true; typed = $Text.Length }
    }

    'key' {
        if ([string]::IsNullOrEmpty($Keys)) { Out-Json @{ ok = $false; error = 'need -Keys (SendKeys syntax, e.g. CTRL+S)' }; exit 2 }
        [System.Windows.Forms.SendKeys]::SendWait($Keys)
        Out-Json @{ ok = $true; keys = $Keys }
    }

    'windows' {
        $list = @(Get-Process | Where-Object { $_.MainWindowHandle -ne 0 } | ForEach-Object {
            $r = New-Object Win32+RECT
            [void][Win32]::GetWindowRect($_.MainWindowHandle, [ref]$r)
            [pscustomobject]@{
                title = $_.MainWindowTitle
                pid = $_.Id
                process = $_.ProcessName
                x = $r.Left; y = $r.Top
                width = $r.Right - $r.Left; height = $r.Bottom - $r.Top
            }
        } | Sort-Object { $_.title } | Select-Object -First 60)
        Out-Json @{ ok = $true; count = $list.Count; windows = $list }
    }

    'focus' {
        $p = Find-Window -TitleSub $Title -ProcessId $Pid
        if (-not $p) { Out-Json @{ ok = $false; error = "window not found" }; exit 3 }
        [void][Win32]::ShowWindow($p.MainWindowHandle, 9)      # SW_RESTORE
        [void][Win32]::SetForegroundWindow($p.MainWindowHandle)
        Out-Json @{ ok = $true; title = $p.MainWindowTitle; pid = $p.Id }
    }

    'uia' {
        Add-Type -AssemblyName UIAutomationClient
        Add-Type -AssemblyName UIAutomationTypes
        $p = Find-Window -TitleSub $Window -ProcessId 0
        $rootEl = if ($p) {
            [System.Windows.Automation.AutomationElement]::FromHandle($p.MainWindowHandle)
        } else {
            [System.Windows.Automation.AutomationElement]::FocusedElement
        }
        if (-not $rootEl) { Out-Json @{ ok = $false; error = 'no window' }; exit 3 }

        $walker = [System.Windows.Automation.TreeWalker]::ControlViewWalker
        $count = 0
        function Walk($el, $level) {
            if ($level -gt $Depth -or $count -ge $Max) { return @() }
            $script:count++
            $r = $el.Current.BoundingRectangle
            $node = [pscustomobject]@{
                name = $el.Current.Name
                type = $el.Current.ControlType.ProgrammaticName -replace 'ControlType\.', ''
                automationId = $el.Current.AutomationId
                enabled = $el.Current.IsEnabled
                x = [int]$r.X; y = [int]$r.Y; width = [int]$r.Width; height = [int]$r.Height
                children = @()
            }
            $child = $walker.GetFirstChild($el)
            while ($child -and $count -lt $Max) {
                $node.children += Walk $child ($level + 1)
                $child = $walker.GetNextSibling($child)
            }
            return $node
        }
        $tree = Walk $rootEl 0
        Out-Json @{ ok = $true; root = $tree }
    }

    default {
        Out-Json @{ ok = $false; error = "unknown command: $Command"; commands = @('screenshot','click','move','drag','scroll','type','key','windows','focus','uia','size') }
        exit 2
    }
}
