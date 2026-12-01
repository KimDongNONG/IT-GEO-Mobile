@echo off
rem Unit tests of the API (no server needed, no database).
setlocal
cd /d "%~dp0"
if not exist ".venv\Scripts\python.exe" ( echo [recommender] run 1_setup_venv.cmd first & exit /b 1 )
set PYTHONIOENCODING=utf-8
".venv\Scripts\python.exe" -m pytest -q -p no:cacheprovider
