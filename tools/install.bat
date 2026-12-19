@echo off
setlocal
where python >nul 2>nul
if %errorlevel%==0 (set "PY=python") else (set "PY=py -3")
%PY% "%~dp0kidguard_adb.py" install %*
echo.
pause
