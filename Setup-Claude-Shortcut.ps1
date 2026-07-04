# Run this ONCE. It puts a shortcut on your Desktop called
# "Claude - Vehicle App" with the Claude invader icon. After that, just
# double-click the shortcut and Claude Code opens right in this project -
# nothing to remember.
#
# How to run it: right-click this file -> "Run with PowerShell".
# (If Windows blocks it, open PowerShell in this folder and run:
#    powershell -ExecutionPolicy Bypass -File .\Setup-Claude-Shortcut.ps1 )

$repo     = Split-Path -Parent $MyInvocation.MyCommand.Definition
$launcher = Join-Path $repo "launch-claude.ps1"
$icon     = Join-Path $repo "claude-invader.ico"
$desktop  = [Environment]::GetFolderPath("Desktop")
$linkPath = Join-Path $desktop "Claude - Vehicle App.lnk"

if (-not (Test-Path $launcher)) { Write-Host "Missing launch-claude.ps1 next to this script." -ForegroundColor Red; exit 1 }
if (-not (Test-Path $icon))     { Write-Host "Missing claude-invader.ico next to this script." -ForegroundColor Red; exit 1 }

$powershell = Join-Path $env:SystemRoot "System32\WindowsPowerShell\v1.0\powershell.exe"

$shell    = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($linkPath)
$shortcut.TargetPath       = $powershell
$shortcut.Arguments        = "-NoExit -ExecutionPolicy Bypass -File `"$launcher`""
$shortcut.WorkingDirectory = $repo
$shortcut.IconLocation     = "$icon,0"
$shortcut.Description       = "Open Claude Code in the vehicle diagnostic project"
$shortcut.Save()

Write-Host "Done. Look for 'Claude - Vehicle App' on your Desktop." -ForegroundColor Green
Write-Host "Double-click it any time to open Claude Code in this project." -ForegroundColor Green
