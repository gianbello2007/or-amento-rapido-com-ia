@echo off
setlocal
cd /d "%~dp0"
title Instalar - Orcamento rapido

echo ============================================================
echo  Instalando os aplicativos de orcamento
echo ============================================================
echo.

rem 1. Achar um Python 3.10 ou mais novo. Primeiro o lancador "py" do
rem    instalador oficial, depois o "python" do PATH.
set "PY="
py -3 -c "import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)" >nul 2>nul
if not errorlevel 1 set "PY=py -3"
if not defined PY (
    python -c "import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)" >nul 2>nul
    if not errorlevel 1 set "PY=python"
)
if not defined PY (
    echo [ERRO] Nao encontrei o Python 3.10 ou mais novo.
    echo Instale pelo site https://www.python.org/downloads/
    echo e marque a opcao "Add python.exe to PATH" na primeira tela.
    goto erro
)
echo Python encontrado:
%PY% -c "import sys; print('  ', sys.executable, sys.version.split()[0])"
echo.

rem 2. Criar um ambiente so deste projeto (pasta .venv), com pip proprio.
if exist ".venv\Scripts\python.exe" (
    ".venv\Scripts\python.exe" -m pip --version >nul 2>nul
    if errorlevel 1 (
        echo O ambiente .venv antigo esta sem pip. Recriando...
        rmdir /s /q ".venv"
    )
)
if not exist ".venv\Scripts\python.exe" (
    echo Criando o ambiente do projeto em .venv ...
    %PY% -m venv ".venv"
    if errorlevel 1 (
        echo [ERRO] Nao consegui criar o ambiente com este Python.
        echo Instale o Python pelo site https://www.python.org/downloads/
        echo e rode este instalar.bat de novo.
        goto erro
    )
)
".venv\Scripts\python.exe" -m pip --version >nul 2>nul
if errorlevel 1 (
    echo Instalando o pip no ambiente...
    ".venv\Scripts\python.exe" -m ensurepip --upgrade
    if errorlevel 1 (
        echo [ERRO] Este Python veio sem o pip.
        echo Instale o Python pelo site https://www.python.org/downloads/
        echo apague a pasta .venv e rode este instalar.bat de novo.
        goto erro
    )
)

rem 3. Instalar as bibliotecas.
echo.
echo Instalando as bibliotecas (pode levar alguns minutos)...
".venv\Scripts\python.exe" -m pip install --upgrade pip
".venv\Scripts\python.exe" -m pip install -r requirements.txt
if errorlevel 1 (
    echo [ERRO] A instalacao das bibliotecas falhou. Veja a mensagem acima.
    goto erro
)

echo.
echo ============================================================
echo  Pronto! Abra com abrir_orcamento.bat ou abrir_manutencao.bat
echo ============================================================
echo.
echo Para usar a IA (ler fotos e escolher melhor os codigos):
echo   1. Crie uma chave em https://platform.claude.com/settings/keys
echo   2. No Windows, procure "Editar as variaveis de ambiente para sua conta"
echo      e crie a variavel ANTHROPIC_API_KEY com a chave.
echo   3. Feche e abra os aplicativos de novo.
echo Sem a chave, os aplicativos funcionam so com pedidos em texto.
echo.
pause
exit /b 0

:erro
echo.
pause
exit /b 1
