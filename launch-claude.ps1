# Launches Claude Code in this project folder.
#
# You normally don't run this by hand - double-click the desktop shortcut
# "Claude - Vehicle App" (created once by Setup-Claude-Shortcut.ps1). This
# script figures out its own location, so it keeps working no matter where
# the project folder lives or if it's re-cloned.

$here = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $here
Write-Host "Starting Claude Code in $here ..." -ForegroundColor Cyan
claude
