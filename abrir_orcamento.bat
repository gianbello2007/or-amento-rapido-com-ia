@echo off
cd /d "%~dp0"
python -m streamlit run app_orcamento.py --server.port 8501
pause
