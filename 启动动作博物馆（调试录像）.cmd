@echo off
rem Starts the museum with debug recording on by default. Same as the museum launcher with -DebugRecord
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\launch_museum.ps1" -DebugRecord %*
if errorlevel 1 pause
