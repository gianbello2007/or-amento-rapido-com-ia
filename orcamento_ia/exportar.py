"""Exportação do orçamento para Excel e para a lista de digitação."""

from __future__ import annotations

import io
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

from .montagem import Orcamento, formatar_quantidade

CORES_CONFIANCA = {
    "Alta": "C6EFCE",       # verde
    "Média": "FFEB9C",      # amarelo
    "Conferir": "F8CBAD",   # laranja
    "Não achei": "FFC7CE",  # vermelho
}
CABECALHO = ["Pedido do cliente", "Qtd", "Un", "Código", "Descrição no sistema",
             "Confiança", "O que conferir"]


def _cabecalho(aba, colunas: list[str], larguras: list[int]) -> None:
    aba.append(colunas)
    for i, largura in enumerate(larguras, start=1):
        celula = aba.cell(row=1, column=i)
        celula.font = Font(bold=True, color="FFFFFF")
        celula.fill = PatternFill("solid", fgColor="305496")
        celula.alignment = Alignment(vertical="center", wrap_text=True)
        aba.column_dimensions[get_column_letter(i)].width = largura
    aba.freeze_panes = "A2"


def excel_orcamento(orcamento: Orcamento, destino: str | Path | None = None) -> bytes:
    """Gera o Excel do orçamento. Devolve os bytes (e grava, se houver destino)."""
    livro = Workbook()
    aba = livro.active
    aba.title = "Orçamento"
    com_preco = any(i.preco_medio for i in orcamento.itens)
    colunas = CABECALHO + (["Preço médio", "Total estimado"] if com_preco else [])
    _cabecalho(aba, colunas, [38, 8, 6, 9, 48, 11, 60] + ([13, 15] if com_preco else []))

    for item in orcamento.itens:
        linha = [item.pedido, item.quantidade, item.unidade,
                 int(item.codigo) if item.codigo.isdigit() else item.codigo,
                 item.descricao, item.confianca, item.conferir]
        if com_preco:
            linha += [item.preco_medio, item.total]
        aba.append(linha)
        n = aba.max_row
        cor = CORES_CONFIANCA.get(item.confianca)
        if cor:
            aba.cell(row=n, column=6).fill = PatternFill("solid", fgColor=cor)
        aba.cell(row=n, column=7).alignment = Alignment(wrap_text=True, vertical="top")
        if com_preco:
            for col in (8, 9):
                aba.cell(row=n, column=col).number_format = '"R$" #,##0.00'
    if com_preco and orcamento.total is not None:
        aba.append([""] * 7 + ["Total", orcamento.total])
        aba.cell(row=aba.max_row, column=8).font = Font(bold=True)
        aba.cell(row=aba.max_row, column=9).number_format = '"R$" #,##0.00'
        aba.cell(row=aba.max_row, column=9).font = Font(bold=True)
    aba.auto_filter.ref = f"A1:{get_column_letter(len(colunas))}{max(aba.max_row, 2)}"

    digitar = livro.create_sheet("Para digitar")
    _cabecalho(digitar, ["Código", "Quantidade"], [10, 12])
    for item in orcamento.itens:
        if item.codigo:
            digitar.append([int(item.codigo) if item.codigo.isdigit() else item.codigo, item.quantidade])

    extra = livro.create_sheet("Perguntas e sugestões")
    _cabecalho(extra, ["Tipo", "Texto"], [16, 100])
    for p in orcamento.perguntas:
        extra.append(["Pergunta ao cliente", p])
    for s in orcamento.sugestoes:
        extra.append(["Sugestão", s])
    for a in orcamento.avisos:
        extra.append(["Aviso", a])

    buffer = io.BytesIO()
    livro.save(buffer)
    dados = buffer.getvalue()
    if destino:
        Path(destino).parent.mkdir(parents=True, exist_ok=True)
        Path(destino).write_bytes(dados)
    return dados


def texto_orcamento(orcamento: Orcamento) -> str:
    """Resumo em texto (para colar no WhatsApp ou e-mail interno)."""
    linhas = ["Pedido do cliente | Qtd | Un | Código | Descrição | Confiança | O que conferir"]
    for i in orcamento.itens:
        linhas.append(" | ".join([i.pedido, formatar_quantidade(i.quantidade), i.unidade, i.codigo,
                                  i.descricao, i.confianca, i.conferir]))
    if orcamento.perguntas:
        linhas += ["", "Perguntas ao cliente:"] + [f"- {p}" for p in orcamento.perguntas]
    if orcamento.sugestoes:
        linhas += ["", "Sugestões (não lançadas):"] + [f"- {s}" for s in orcamento.sugestoes]
    linhas += ["", "Para digitar (código;quantidade):", orcamento.para_digitar()]
    return "\n".join(linhas)
