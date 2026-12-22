@echo off
setlocal
cd /d "%~dp0"
set "PS=powershell"
where pwsh >nul 2>nul
if not errorlevel 1 set "PS=pwsh"
"%PS%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-demo.ps1" %*
set "EXITCODE=%ERRORLEVEL%"
if not "%EXITCODE%"=="0" (
  echo.
  echo Demo server did not start ^(exit code %EXITCODE%^).
  echo Make sure Python 3.9+ is installed, or specify one:
  echo   start-demo.cmd -PythonPath C:\Path\to\python.exe
  echo.
  pause
)
exit /b %EXITCODE%
