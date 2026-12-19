@echo off
cd /d "%~dp0"
node serve.mjs 8765 --open
if errorlevel 1 pause
