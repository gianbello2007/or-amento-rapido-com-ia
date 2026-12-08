@echo off
cd /d "%~dp0"
echo Instalando as bibliotecas dos aplicativos...
python -m pip install -r requirements.txt
echo.
echo Pronto. Para usar a IA, rode uma vez:  ant auth login
echo (ou defina a variavel de ambiente ANTHROPIC_API_KEY)
pause
