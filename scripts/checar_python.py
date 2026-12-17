"""Confere se este Python serve para os aplicativos (usado pelo instalar.bat).

Serve o Python 3.10 a 3.14, de 32 ou 64 bits, com o Tkinter (as janelas).
Todas as bibliotecas do projeto têm pacote pronto para essas versões no
Windows; em outra versão o pip tentaria compilar e falharia.

Sai com código 0 se serve e 1 se não serve, explicando o motivo.
"""

import platform
import sys
import sysconfig

versao = "%d.%d.%d" % sys.version_info[:3]
bits = 64 if sys.maxsize > 2**32 else 32
maquina = platform.machine().upper()
problemas = []
if not ((3, 10) <= sys.version_info[:2] <= (3, 14)):
    problemas.append(f"versão {versao} (precisa ser 3.10, 3.11, 3.12, 3.13 ou 3.14)")
if sys.platform == "win32" and maquina not in ("AMD64", "X86_64", "X86", "I386", "I686"):
    problemas.append(f"processador {maquina} (instale a versão 64-bit ou 32-bit para Intel/AMD)")
if sysconfig.get_config_var("Py_GIL_DISABLED"):
    problemas.append("edição 'free-threaded' (use a edição normal)")
try:
    import tkinter  # noqa: F401
except ImportError:
    problemas.append("sem o Tkinter (no instalador do Python, deixe marcado 'tcl/tk and IDLE')")

if problemas:
    print(f"  {sys.executable}: Python {versao}, {bits} bits - não serve: " + "; ".join(problemas))
    sys.exit(1)
print(f"  {sys.executable}: Python {versao}, {bits} bits - OK")
