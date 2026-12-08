"""Leitura do pedido do cliente: texto, foto, print, PDF ou planilha.

Imagens e PDFs vão para a IA como estão (ela lê a foto). Planilhas e
arquivos de texto viram texto. Fotos muito grandes são reduzidas para
economizar e respeitar o limite da API (5 MB por imagem).
"""

from __future__ import annotations

import base64
import io
from dataclasses import dataclass
from pathlib import Path

TIPOS_IMAGEM = {".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".png": "image/png",
                ".gif": "image/gif", ".webp": "image/webp"}
CONVERTER_PARA_PNG = {".bmp", ".tif", ".tiff", ".jfif", ".heic", ".heif"}
TIPOS_TEXTO = {".txt", ".csv", ".tsv", ".md"}
TIPOS_PLANILHA = {".xlsx", ".xlsm", ".xls", ".ods"}

LADO_MAXIMO = 2000            # pixels
LIMITE_BYTES = 4_500_000      # abaixo dos 5 MB da API


@dataclass
class Anexo:
    nome: str
    tipo: str                 # "imagem", "pdf" ou "texto"
    media_type: str = ""
    dados: bytes = b""
    texto: str = ""

    def bloco(self) -> dict:
        """Bloco de conteúdo no formato da API do Claude."""
        if self.tipo == "imagem":
            return {"type": "image", "source": {
                "type": "base64", "media_type": self.media_type,
                "data": base64.standard_b64encode(self.dados).decode("ascii")}}
        if self.tipo == "pdf":
            return {"type": "document", "source": {
                "type": "base64", "media_type": "application/pdf",
                "data": base64.standard_b64encode(self.dados).decode("ascii")}}
        return {"type": "text", "text": f"Arquivo {self.nome}:\n{self.texto}"}


class ArquivoNaoSuportado(ValueError):
    pass


def ler_anexo(nome: str, dados: bytes) -> Anexo:
    """Converte um arquivo enviado pelo usuário em um Anexo."""
    ext = Path(nome).suffix.lower()
    if ext in TIPOS_IMAGEM or ext in CONVERTER_PARA_PNG:
        media_type, dados = preparar_imagem(dados, TIPOS_IMAGEM.get(ext))
        return Anexo(nome, "imagem", media_type, dados)
    if ext == ".pdf":
        return Anexo(nome, "pdf", "application/pdf", dados)
    if ext in TIPOS_TEXTO:
        return Anexo(nome, "texto", texto=_decodificar(dados))
    if ext in TIPOS_PLANILHA:
        return Anexo(nome, "texto", texto=planilha_para_texto(dados, ext))
    raise ArquivoNaoSuportado(
        f"Não sei ler '{nome}'. Envie foto (jpg, png, webp), PDF, planilha (xlsx, csv) ou texto.")


def ler_arquivo(caminho: str | Path) -> Anexo:
    caminho = Path(caminho)
    return ler_anexo(caminho.name, caminho.read_bytes())


def _decodificar(dados: bytes) -> str:
    for codificacao in ("utf-8-sig", "cp1252", "latin-1"):
        try:
            return dados.decode(codificacao)
        except UnicodeDecodeError:
            continue
    return dados.decode("utf-8", errors="replace")


def preparar_imagem(dados: bytes, media_type: str | None) -> tuple[str, bytes]:
    """Reduz fotos grandes e converte formatos que a API não aceita."""
    try:
        from PIL import Image, ImageOps
    except ImportError:  # sem Pillow, manda como veio
        if not media_type:
            raise ArquivoNaoSuportado("Instale o Pillow para ler esse formato de imagem.") from None
        return media_type, dados

    try:
        imagem = Image.open(io.BytesIO(dados))
        imagem = ImageOps.exif_transpose(imagem)   # foto de celular "deitada"
    except Exception as erro:  # noqa: BLE001 - qualquer falha do Pillow
        if media_type and len(dados) <= LIMITE_BYTES:
            return media_type, dados
        raise ArquivoNaoSuportado(f"Não consegui abrir a imagem: {erro}") from erro

    grande = max(imagem.size) > LADO_MAXIMO
    if not grande and media_type and len(dados) <= LIMITE_BYTES:
        return media_type, dados
    if grande:
        imagem.thumbnail((LADO_MAXIMO, LADO_MAXIMO))
    saida = io.BytesIO()
    if imagem.mode in ("RGBA", "LA", "P") and media_type == "image/png":
        imagem.save(saida, format="PNG", optimize=True)
        tipo = "image/png"
    else:
        imagem.convert("RGB").save(saida, format="JPEG", quality=88)
        tipo = "image/jpeg"
    return tipo, saida.getvalue()


def planilha_para_texto(dados: bytes, ext: str = ".xlsx") -> str:
    """Planilha do cliente -> texto (uma linha por linha da planilha)."""
    import pandas as pd

    if ext == ".csv":
        return _decodificar(dados)
    abas = pd.read_excel(io.BytesIO(dados), sheet_name=None, header=None, dtype=str)
    partes = []
    for nome, tabela in abas.items():
        tabela = tabela.dropna(how="all").dropna(axis=1, how="all").fillna("")
        if tabela.empty:
            continue
        linhas = ["\t".join(str(v).strip() for v in linha) for linha in tabela.itertuples(index=False)]
        partes.append(f"[Aba {nome}]\n" + "\n".join(linhas))
    return "\n\n".join(partes)
