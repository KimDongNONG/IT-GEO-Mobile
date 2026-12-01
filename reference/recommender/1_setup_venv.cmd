@echo off
rem Make .venv in this folder and install packages. Nothing is installed globally.
setlocal
cd /d "%~dp0"
if not exist ".venv\Scripts\python.exe" (
  py -3.13 -m venv .venv || python -m venv .venv
  if errorlevel 1 ( echo [recommender] venv failed & exit /b 1 )
)
".venv\Scripts\python.exe" -m pip install -r requirements-dev.txt
if errorlevel 1 ( echo [recommender] pip install failed & exit /b 1 )
".venv\Scripts\python.exe" -m pip freeze > installed_packages.txt
echo [recommender] ready
