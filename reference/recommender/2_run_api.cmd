@echo off
rem Start the recommender API on http://127.0.0.1:8765 (this PC only). Stop = Ctrl+C
setlocal
cd /d "%~dp0"
if not exist ".venv\Scripts\python.exe" ( echo [recommender] run 1_setup_venv.cmd first & exit /b 1 )
set PYTHONIOENCODING=utf-8
".venv\Scripts\python.exe" run_api.py
