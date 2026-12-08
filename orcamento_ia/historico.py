"""Histórico dos orçamentos: é daqui que o sistema aprende.

Cada orçamento salvo guarda o que a IA/busca propôs e o que o vendedor
lançou de verdade. O app de manutenção compara os dois e transforma as
correções em regras, sinônimos e casos de teste.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

from . import config
from .montagem import ItemOrcamento, Orcamento


@dataclass
class ItemFinal:
    pedido: str
    quantidade: float
    codigo: str               # o que foi lançado
    descricao: str
    codigo_proposto: str      # o que a IA/busca sugeriu
    confianca_proposta: str


@dataclass
class Correcao:
    pedido: str
    codigo_proposto: str
    codigo_final: str
    descricao_final: str
    arquivo: str
    data: str


def salvar(orcamento: Orcamento, finais: list[ItemFinal], cliente: str = "",
           pasta: Path | None = None) -> Path:
    pasta = pasta or config.HISTORICO
    pasta.mkdir(parents=True, exist_ok=True)
    agora = datetime.now()
    nome = agora.strftime("%Y-%m-%d_%H%M%S")
    if cliente:
        nome += "_" + re.sub(r"[^A-Za-z0-9]+", "-", cliente).strip("-")[:30]
    caminho = pasta / f"{nome}.json"
    dados = {
        "salvo_em": agora.isoformat(timespec="seconds"),
        "cliente": cliente,
        "proposto": orcamento.como_dict(),
        "final": [vars(f) for f in finais],
    }
    caminho.write_text(json.dumps(dados, ensure_ascii=False, indent=2), encoding="utf-8")
    return caminho


def finais_do_orcamento(orcamento: Orcamento) -> list[ItemFinal]:
    """Ponto de partida: o final igual ao proposto (o vendedor edita depois)."""
    return [ItemFinal(i.pedido, i.quantidade, i.codigo, i.descricao, i.codigo, i.confianca)
            for i in orcamento.itens]


def listar(pasta: Path | None = None) -> list[Path]:
    pasta = pasta or config.HISTORICO
    return sorted(pasta.glob("*.json"), reverse=True) if pasta.exists() else []


def ler(caminho: Path) -> tuple[Orcamento, list[ItemFinal], dict]:
    dados = json.loads(Path(caminho).read_text(encoding="utf-8"))
    return (Orcamento.de_dict(dados["proposto"]),
            [ItemFinal(**f) for f in dados.get("final", [])], dados)


def correcoes(pasta: Path | None = None) -> list[Correcao]:
    """Itens em que o vendedor lançou um código diferente do proposto."""
    saida = []
    for caminho in listar(pasta):
        try:
            _, finais, dados = ler(caminho)
        except (json.JSONDecodeError, KeyError, TypeError):
            continue
        for f in finais:
            if f.codigo and f.codigo != f.codigo_proposto:
                saida.append(Correcao(f.pedido, f.codigo_proposto, f.codigo, f.descricao,
                                      caminho.name, dados.get("salvo_em", "")))
    return saida


def acertos(pasta: Path | None = None) -> list[ItemFinal]:
    """Itens confirmados pelo vendedor (bons para virar caso de teste)."""
    saida = []
    for caminho in listar(pasta):
        try:
            _, finais, _ = ler(caminho)
        except (json.JSONDecodeError, KeyError, TypeError):
            continue
        saida += [f for f in finais if f.codigo and f.codigo == f.codigo_proposto]
    return saida


def itens_para_finais(itens: list[ItemOrcamento]) -> list[ItemFinal]:
    return [ItemFinal(i.pedido, i.quantidade, i.codigo, i.descricao, i.codigo, i.confianca)
            for i in itens]
