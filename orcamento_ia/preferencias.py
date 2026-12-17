"""Preferências do usuário no computador: chave da IA, modelo e esforço.

Ficam fora da pasta do projeto (não vão para o GitHub):
- Windows: %APPDATA%\\OrcamentoRapido\\preferencias.json
- outros:  ~/.config/orcamento-rapido/preferencias.json

No Windows a chave é criptografada com a proteção do próprio Windows (DPAPI):
só o mesmo usuário, no mesmo computador, consegue ler.
"""

from __future__ import annotations

import base64
import json
import os
import sys
from pathlib import Path


def pasta() -> Path:
    if os.environ.get("ORCAMENTO_PREFERENCIAS"):
        return Path(os.environ["ORCAMENTO_PREFERENCIAS"])
    if sys.platform == "win32" and os.environ.get("APPDATA"):
        return Path(os.environ["APPDATA"]) / "OrcamentoRapido"
    return Path.home() / ".config" / "orcamento-rapido"


def _arquivo() -> Path:
    return pasta() / "preferencias.json"


def ler() -> dict:
    try:
        return json.loads(_arquivo().read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def gravar(dados: dict) -> None:
    arquivo = _arquivo()
    arquivo.parent.mkdir(parents=True, exist_ok=True)
    tmp = arquivo.with_suffix(".tmp")
    tmp.write_text(json.dumps(dados, ensure_ascii=False, indent=2), encoding="utf-8")
    if sys.platform != "win32":
        os.chmod(tmp, 0o600)
    os.replace(tmp, arquivo)


def obter(nome: str, padrao=None):
    return ler().get(nome, padrao)


def definir(nome: str, valor) -> None:
    dados = ler()
    if valor in (None, ""):
        dados.pop(nome, None)
    else:
        dados[nome] = valor
    gravar(dados)


# --------------------------------------------------------------------------- #
# Chave da API
# --------------------------------------------------------------------------- #
def _dpapi(dados: bytes, cifrar: bool) -> bytes:
    """CryptProtectData / CryptUnprotectData do Windows, via ctypes (sem bibliotecas extras)."""
    import ctypes
    from ctypes import wintypes

    class Blob(ctypes.Structure):
        _fields_ = [("cbData", wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_char))]

    buffer = ctypes.create_string_buffer(dados, len(dados))
    entrada = Blob(len(dados), ctypes.cast(buffer, ctypes.POINTER(ctypes.c_char)))
    saida = Blob()
    crypt32 = ctypes.windll.crypt32
    funcao = crypt32.CryptProtectData if cifrar else crypt32.CryptUnprotectData
    ok = funcao(ctypes.byref(entrada), None, None, None, None, 0, ctypes.byref(saida))
    if not ok:
        raise OSError("Não consegui proteger/ler a chave com o Windows.")
    try:
        return ctypes.string_at(saida.pbData, saida.cbData)
    finally:
        ctypes.windll.kernel32.LocalFree(saida.pbData)


def salvar_chave(chave: str) -> None:
    chave = (chave or "").strip()
    if not chave:
        definir("chave_api", None)
        return
    valor = "texto:" + chave
    if sys.platform == "win32":
        try:
            valor = "dpapi:" + base64.b64encode(_dpapi(chave.encode("utf-8"), True)).decode("ascii")
        except (OSError, AttributeError):
            pass    # sem a proteção do Windows, guarda no perfil do usuário mesmo
    definir("chave_api", valor)


def chave() -> str:
    """A chave salva pelo aplicativo ('' se não houver)."""
    valor = obter("chave_api", "") or ""
    try:
        if valor.startswith("dpapi:"):
            return _dpapi(base64.b64decode(valor[6:]), False).decode("utf-8")
        if valor.startswith("texto:"):
            return valor[6:]
    except (OSError, ValueError, AttributeError):
        return ""
    return ""
