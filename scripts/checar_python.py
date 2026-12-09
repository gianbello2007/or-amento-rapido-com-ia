"""Confere se este Python serve para os aplicativos (usado pelo instalar.bat).

As bibliotecas (pandas, pyarrow do Streamlit...) só têm pacote pronto para
Windows no Python 3.11 a 3.14 de 64 bits (x64). Em outro Python o pip tenta
compilar do zero e falha pedindo um compilador C.

Sai com código 0 se serve e 1 se não serve, explicando o motivo.
"""

import platform
import sys
import sysconfig

versao = "%d.%d.%d" % sys.version_info[:3]
bits = 64 if sys.maxsize > 2**32 else 32
maquina = platform.machine().upper()
problemas = []
if not ((3, 11) <= sys.version_info[:2] <= (3, 14)):
    problemas.append(f"versão {versao} (precisa ser 3.11, 3.12, 3.13 ou 3.14)")
if bits != 64:
    problemas.append("32 bits (precisa ser 64 bits)")
if sys.platform == "win32" and maquina not in ("AMD64", "X86_64"):
    problemas.append(f"processador {maquina} (no Windows, instale a versão x64 / 64-bit)")
if sysconfig.get_config_var("Py_GIL_DISABLED"):
    problemas.append("edição 'free-threaded' (use a edição normal)")

if problemas:
    print(f"  {sys.executable}: Python {versao}, {bits} bits - não serve: " + "; ".join(problemas))
    sys.exit(1)
print(f"  {sys.executable}: Python {versao}, {bits} bits - OK")
