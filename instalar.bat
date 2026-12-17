@echo off
setlocal
cd /d "%~dp0"
title Instalar - Orcamento rapido

echo ============================================================
echo  Instalando os aplicativos de orcamento
echo ============================================================
echo.

rem Serve o Python 3.10 a 3.14, de 32 ou 64 bits (Windows 32 bits tambem).
rem Procura um desses: primeiro pelo lancador "py", depois o "python" do PATH.
set "PY="
for %%V in (3.13 3.12 3.14 3.11 3.10) do (
    if not defined PY (
        py -%%V "scripts\checar_python.py" >nul 2>nul && set "PY=py -%%V"
    )
)
if not defined PY (
    python "scripts\checar_python.py" >nul 2>nul && set "PY=python"
)
if not defined PY goto sem_python

echo Python escolhido:
%PY% "scripts\checar_python.py"
echo.

rem Ambiente so deste projeto (pasta .venv). Se ja existe mas foi criado
rem com um Python que nao serve (ou sem pip), apaga e cria de novo.
if exist ".venv\Scripts\python.exe" (
    ".venv\Scripts\python.exe" "scripts\checar_python.py" >nul 2>nul || goto refazer_venv
    ".venv\Scripts\python.exe" -m pip --version >nul 2>nul || goto refazer_venv
)
goto criar_venv

:refazer_venv
echo O ambiente .venv antigo nao serve. Apagando e criando de novo...
rmdir /s /q ".venv"

:criar_venv
if not exist ".venv\Scripts\python.exe" (
    echo Criando o ambiente do projeto em .venv ...
    %PY% -m venv ".venv"
    if errorlevel 1 (
        echo [ERRO] Nao consegui criar o ambiente com este Python.
        goto instalar_python
    )
)
".venv\Scripts\python.exe" -m pip --version >nul 2>nul
if errorlevel 1 (
    echo Instalando o pip no ambiente...
    ".venv\Scripts\python.exe" -m ensurepip --upgrade
    if errorlevel 1 (
        echo [ERRO] Este Python veio sem o pip.
        rmdir /s /q ".venv"
        goto instalar_python
    )
)

echo.
echo Instalando as bibliotecas (pode levar alguns minutos)...
".venv\Scripts\python.exe" -m pip install --upgrade pip
".venv\Scripts\python.exe" -m pip install --only-binary=:all: -r requirements.txt
if errorlevel 1 (
    echo.
    echo [ERRO] A instalacao das bibliotecas falhou. Veja a mensagem acima.
    echo Se falar em "no matching distribution", o Python nao e compativel:
    goto instalar_python
)

echo.
echo ============================================================
echo  Pronto! Abra com abrir_orcamento.bat ou abrir_manutencao.bat
echo ============================================================
echo.
echo Para usar a IA (ler fotos e escolher melhor os codigos):
echo   1. Crie uma chave em https://platform.claude.com/settings/keys
echo   2. Abra um dos aplicativos, clique em "Chave da IA..." e cole a chave.
echo Sem a chave, os aplicativos funcionam so com pedidos em texto.
echo.
pause
exit /b 0

:sem_python
echo [ERRO] Nao encontrei um Python compativel. Encontrei:
py --version >nul 2>nul && py "scripts\checar_python.py"
python --version >nul 2>nul && python "scripts\checar_python.py"
echo.

:instalar_python
echo ------------------------------------------------------------
echo  Instale o Python 3.13:
echo    https://www.python.org/downloads/windows/
echo    Windows de 64 bits: "Windows installer (64-bit)"
echo    Windows de 32 bits: "Windows installer (32-bit)"
echo    Na primeira tela, marque "Add python.exe to PATH".
echo    (Windows 8.1: use o Python 3.12. Windows 7 nao e suportado.)
echo  Depois rode este instalar.bat de novo.
echo ------------------------------------------------------------
echo.
pause
exit /b 1
