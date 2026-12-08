@echo off
cd /d "%~dp0"
python -m streamlit run app_manutencao.py --server.port 8502
pause
