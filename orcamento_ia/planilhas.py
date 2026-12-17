"""Leitura de planilhas sem pandas (funciona em Windows 32 bits).

Usa só o openpyxl para .xlsx e o leitor de CSV do próprio projeto.
"""

from __future__ import annotations

import io
from dataclasses import dataclass, field
from pathlib import Path

from .arquivos import ler_csv_texto


class FormatoNaoSuportado(ValueError):
    pass


def _texto(valor) -> str:
    if valor is None:
        return ""
    if isinstance(valor, float) and valor.is_integer():
        return str(int(valor))
    return str(valor).strip()


def ler_xlsx(dados: bytes) -> dict[str, list[list[str]]]:
    """Todas as abas de um .xlsx: {nome da aba: linhas de texto} (linhas vazias saem)."""
    from openpyxl import load_workbook

    livro = load_workbook(io.BytesIO(dados), read_only=True, data_only=True)
    abas: dict[str, list[list[str]]] = {}
    for aba in livro.worksheets:
        linhas = []
        for linha in aba.iter_rows(values_only=True):
            valores = [_texto(v) for v in linha]
            while valores and not valores[-1]:
                valores.pop()
            if any(valores):
                linhas.append(valores)
        abas[aba.title] = linhas
    livro.close()
    return abas


def decodificar(dados: bytes) -> str:
    for codificacao in ("utf-8-sig", "cp1252", "latin-1"):
        try:
            return dados.decode(codificacao)
        except UnicodeDecodeError:
            continue
    return dados.decode("utf-8", errors="replace")


def ler_tabelas(dados: bytes, nome: str) -> dict[str, list[list[str]]]:
    """Planilha (.xlsx) ou texto (.csv/.txt/.tsv) como abas de linhas de texto."""
    ext = Path(nome).suffix.lower()
    if ext in (".xlsx", ".xlsm"):
        return ler_xlsx(dados)
    if ext in (".csv", ".txt", ".tsv"):
        return {"": ler_csv_texto(decodificar(dados))}
    if ext in (".xls", ".ods"):
        raise FormatoNaoSuportado(
            f"O formato {ext} não é aceito. Abra no Excel e use 'Salvar como' > Pasta de Trabalho do Excel (.xlsx).")
    raise FormatoNaoSuportado(f"Formato de arquivo não aceito: {nome}")


@dataclass
class Tabela:
    """Tabela simples: nomes das colunas e as linhas (listas de texto)."""

    colunas: list[str]
    linhas: list[list[str]] = field(default_factory=list)

    def valor(self, linha: list[str], coluna: str | None) -> str | None:
        if coluna is None or coluna not in self.colunas:
            return None
        i = self.colunas.index(coluna)
        return linha[i] if i < len(linha) else ""

    def __len__(self) -> int:
        return len(self.linhas)


def tabela_de(linhas: list[list[str]]) -> Tabela:
    """O cabeçalho é a primeira linha com pelo menos 2 colunas preenchidas."""
    inicio = next((i for i, l in enumerate(linhas) if sum(1 for c in l if c.strip()) >= 2), None)
    if inicio is None:
        return Tabela([], [])
    colunas = [c.strip() or f"Coluna {i + 1}" for i, c in enumerate(linhas[inicio])]
    return Tabela(colunas, linhas[inicio + 1:])
