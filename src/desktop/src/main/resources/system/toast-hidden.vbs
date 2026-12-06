' Minis - console-less launcher for toast.ps1
'
' powershell.exe is a console-subsystem program: started from the GUI app it may
' flash a console window for a frame, and -WindowStyle Hidden does not always win
' the race on a cold start. wscript.exe is a GUI-subsystem host with no console of
' its own, so running PowerShell through it with a window style of 0 shows nothing
' at all -- this is the documented no-flash route without native code (CREATE_NO_WINDOW
' which the shell layer does not use, see PowerShell.kt).
'
' Usage:  wscript.exe //B //Nologo toast-hidden.vbs <base64 encoded command>
' Exit code: the PowerShell process's exit code, so ToastHelper reads the same
' codes it would get from a direct powershell.exe run.
'
' v0.8.6: the single argument is now the -EncodedCommand payload (base64 of
' UTF-16LE) instead of the script path. On a machine whose profile is
' C:\Users\张伟 the ANSI argument round-trip turned every non-ASCII code unit into
' "?", so the script was "not found" and the toast never appeared. Base64 is
' ASCII, so this wrapper cannot mangle it. The wrapper no longer names the
' script itself: the encoded command does, and it does so in UTF-16.

Option Explicit

Dim args, cmd, i, shell, code

Set args = WScript.Arguments
If args.Count < 1 Then WScript.Quit 1

' v0.8.6: everything after the encoded command is already inside it.
cmd = "powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -EncodedCommand " & Quote(args(0))

Set shell = CreateObject("WScript.Shell")
code = shell.Run(cmd, 0, True)
WScript.Quit code

Function Quote(value)
    Quote = """" & Replace(value, """", """""") & """"
End Function
