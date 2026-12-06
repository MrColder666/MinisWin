' Minis - console-less launcher for toast.ps1
'
' powershell.exe is a console-subsystem program: started from the GUI app it may
' flash a console window for a frame, and -WindowStyle Hidden does not always win
' the race on a cold start. wscript.exe is a GUI-subsystem host with no console of
' its own, so running PowerShell through it with a window style of 0 shows nothing
' at all -- this is the documented no-flash route without native code (CREATE_NO_WINDOW
' would need JNA, which this build does not ship for the shell layer).
'
' Usage:  wscript.exe //B //Nologo toast-hidden.vbs <toast.ps1> [-Mode post ...]
' Exit code: the PowerShell process's exit code, so ToastHelper reads the same
' codes it would get from a direct powershell.exe run.

Option Explicit

Dim args, cmd, i, shell, code

Set args = WScript.Arguments
If args.Count < 1 Then WScript.Quit 1

cmd = "powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File " & Quote(args(0))
For i = 1 To args.Count - 1
    cmd = cmd & " " & Quote(args(i))
Next

Set shell = CreateObject("WScript.Shell")
code = shell.Run(cmd, 0, True)
WScript.Quit code

Function Quote(value)
    Quote = """" & Replace(value, """", """""") & """"
End Function
