"""Leitura e gravação das planilhas do projeto.

Os CSV seguem o padrão que o Excel brasileiro abre direto: separador ";",
UTF-8 com BOM e quebra de linha CRLF. Gravamos sempre no mesmo formato,
para o arquivo continuar abrindo certo no Excel e no Projeto do Claude.
"""

from __future__ import annotations

import csv
import io
from dataclasses import dataclass, field
from pathlib import Path

from . import config


# --------------------------------------------------------------------------- #
# Tipos
# --------------------------------------------------------------------------- #
@dataclass
class Produto:
    codigo: str
    descricao: str
    posicao: int = 0                  # 1 = mais vendido
    qtd_vendida: float | None = None
    preco_medio: float | None = None


@dataclass
class Regra:
    quando: str                       # Quando o cliente pede
    lancar: str                       # Lançar
    observacao: str = ""              # Regra / observação
    origem: str = ""                  # Vem de

    @property
    def pendente(self) -> bool:
        """Regra ainda em dúvida (tem '?' no que lançar ou na observação)."""
        return "?" in self.lancar or self.observacao.strip().endswith("?")


@dataclass
class Sinonimo:
    termo: str                        # como aparece no pedido ou no catálogo
    significa: str                    # palavra(s) padrão
    observacao: str = ""


@dataclass
class TesteBusca:
    __test__ = False          # não é um teste do pytest
    pedido: str
    codigo_esperado: str
    origem: str = ""


@dataclass
class Base:
    """Tudo que a busca e a montagem precisam, carregado de uma vez."""

    produtos: list[Produto]
    regras: list[Regra] = field(default_factory=list)
    sinonimos: list[Sinonimo] = field(default_factory=list)
    termos_extra: dict[str, str] = field(default_factory=dict)

    def __post_init__(self) -> None:
        self.por_codigo = {p.codigo: p for p in self.produtos}

    def produto(self, codigo: str) -> Produto | None:
        return self.por_codigo.get(str(codigo).strip())

    @property
    def tem_precos(self) -> bool:
        return any(p.preco_medio for p in self.produtos)


# --------------------------------------------------------------------------- #
# CSV genérico
# --------------------------------------------------------------------------- #
def ler_csv(caminho: Path | str) -> list[list[str]]:
    """Lê um CSV com ';' (ou ',' / tab, detectado), com ou sem BOM."""
    caminho = Path(caminho)
    if not caminho.exists():
        return []
    bruto = caminho.read_bytes()
    for codificacao in ("utf-8-sig", "cp1252", "latin-1"):
        try:
            texto = bruto.decode(codificacao)
            break
        except UnicodeDecodeError:
            continue
    return ler_csv_texto(texto)


def ler_csv_texto(texto: str) -> list[list[str]]:
    texto = texto.lstrip("﻿")
    primeira = texto.split("\n", 1)[0]
    separador = max([";", "\t", ","], key=primeira.count)
    linhas = list(csv.reader(io.StringIO(texto), delimiter=separador))
    return [[c.strip() for c in linha] for linha in linhas if any(c.strip() for c in linha)]


def gravar_csv(caminho: Path | str, cabecalho: list[str], linhas: list[list]) -> None:
    caminho = Path(caminho)
    caminho.parent.mkdir(parents=True, exist_ok=True)
    buffer = io.StringIO()
    escritor = csv.writer(buffer, delimiter=";", lineterminator="\r\n")
    escritor.writerow(cabecalho)
    for linha in linhas:
        escritor.writerow(["" if v is None else _formatar(v) for v in linha])
    caminho.write_text(buffer.getvalue(), encoding="utf-8-sig", newline="")


def _formatar(valor) -> str:
    if isinstance(valor, float):
        if valor.is_integer():
            return str(int(valor))
        return ("%.4f" % valor).rstrip("0").rstrip(".").replace(".", ",")
    return str(valor)


def para_numero(valor) -> float | None:
    """'1.234,56' -> 1234.56; '12,5' -> 12.5; '' -> None."""
    if valor is None:
        return None
    if isinstance(valor, (int, float)):
        return float(valor)
    texto = str(valor).strip().replace("R$", "").replace(" ", "")
    if not texto:
        return None
    if "," in texto:
        texto = texto.replace(".", "").replace(",", ".")
    try:
        return float(texto)
    except ValueError:
        return None


# --------------------------------------------------------------------------- #
# Catálogo
# --------------------------------------------------------------------------- #
CABECALHO_CATALOGO = ["codigo", "descricao"]
CABECALHO_CATALOGO_COMPLETO = ["codigo", "descricao", "qtd_vendida", "preco_medio"]


def ler_catalogo(caminho: Path | str | None = None) -> list[Produto]:
    """Lê o catálogo. Sem caminho, usa o completo (privado) se existir."""
    if caminho is None:
        caminho = config.CATALOGO_COMPLETO if config.CATALOGO_COMPLETO.exists() else config.CATALOGO
    linhas = ler_csv(caminho)
    if not linhas:
        return []
    if not linhas[0][0].strip().isdigit():
        linhas = linhas[1:]
    produtos: list[Produto] = []
    vistos: set[str] = set()
    for linha in linhas:
        if len(linha) < 2 or not linha[0]:
            continue
        codigo = linha[0].strip()
        if codigo in vistos:
            continue
        vistos.add(codigo)
        produtos.append(
            Produto(
                codigo=codigo,
                descricao=linha[1].strip(),
                posicao=len(produtos) + 1,
                qtd_vendida=para_numero(linha[2]) if len(linha) > 2 else None,
                preco_medio=para_numero(linha[3]) if len(linha) > 3 else None,
            )
        )
    return produtos


def gravar_catalogo(produtos: list[Produto], publico: Path | str | None = None,
                    completo: Path | str | None = None) -> None:
    """Grava as duas versões: pública (código e descrição) e completa (privada)."""
    publico = publico or config.CATALOGO
    completo = completo or config.CATALOGO_COMPLETO
    gravar_csv(publico, CABECALHO_CATALOGO, [[p.codigo, p.descricao] for p in produtos])
    if any(p.qtd_vendida is not None or p.preco_medio is not None for p in produtos):
        gravar_csv(completo, CABECALHO_CATALOGO_COMPLETO,
                   [[p.codigo, p.descricao, p.qtd_vendida, p.preco_medio] for p in produtos])


# --------------------------------------------------------------------------- #
# Regras, sinônimos, termos extras, testes
# --------------------------------------------------------------------------- #
CABECALHO_REGRAS = ["Quando o cliente pede", "Lançar", "Regra / observação", "Vem de"]
CABECALHO_SINONIMOS = ["termo", "significa", "observacao"]
CABECALHO_TERMOS = ["codigo", "termos_de_busca"]
CABECALHO_TESTES = ["pedido", "codigo_esperado", "origem"]


def _sem_cabecalho(linhas: list[list[str]], primeira_coluna: str) -> list[list[str]]:
    if linhas and linhas[0] and linhas[0][0].strip().lower() == primeira_coluna.lower():
        return linhas[1:]
    return linhas


def _coluna(linha: list[str], i: int) -> str:
    return linha[i].strip() if len(linha) > i else ""


def ler_regras(caminho: Path | str | None = None) -> list[Regra]:
    linhas = _sem_cabecalho(ler_csv(caminho or config.REGRAS), CABECALHO_REGRAS[0])
    return [Regra(_coluna(l, 0), _coluna(l, 1), _coluna(l, 2), _coluna(l, 3))
            for l in linhas if _coluna(l, 0)]


def gravar_regras(regras: list[Regra], caminho: Path | str | None = None) -> None:
    gravar_csv(caminho or config.REGRAS, CABECALHO_REGRAS,
               [[r.quando, r.lancar, r.observacao, r.origem] for r in regras])


def ler_sinonimos(caminho: Path | str | None = None) -> list[Sinonimo]:
    linhas = _sem_cabecalho(ler_csv(caminho or config.SINONIMOS), CABECALHO_SINONIMOS[0])
    return [Sinonimo(_coluna(l, 0), _coluna(l, 1), _coluna(l, 2))
            for l in linhas if _coluna(l, 0) and _coluna(l, 1)]


def gravar_sinonimos(sinonimos: list[Sinonimo], caminho: Path | str | None = None) -> None:
    gravar_csv(caminho or config.SINONIMOS, CABECALHO_SINONIMOS,
               [[s.termo, s.significa, s.observacao] for s in sinonimos])


def ler_termos_extra(caminho: Path | str | None = None) -> dict[str, str]:
    linhas = _sem_cabecalho(ler_csv(caminho or config.TERMOS_EXTRA), CABECALHO_TERMOS[0])
    return {_coluna(l, 0): _coluna(l, 1) for l in linhas if _coluna(l, 0) and _coluna(l, 1)}


def gravar_termos_extra(termos: dict[str, str], caminho: Path | str | None = None) -> None:
    gravar_csv(caminho or config.TERMOS_EXTRA, CABECALHO_TERMOS,
               [[c, t] for c, t in termos.items() if t])


def ler_testes(caminho: Path | str | None = None) -> list[TesteBusca]:
    linhas = _sem_cabecalho(ler_csv(caminho or config.TESTES_BUSCA), CABECALHO_TESTES[0])
    return [TesteBusca(_coluna(l, 0), _coluna(l, 1), _coluna(l, 2))
            for l in linhas if _coluna(l, 0) and _coluna(l, 1)]


def gravar_testes(testes: list[TesteBusca], caminho: Path | str | None = None) -> None:
    gravar_csv(caminho or config.TESTES_BUSCA, CABECALHO_TESTES,
               [[t.pedido, t.codigo_esperado, t.origem] for t in testes])


def carregar_base() -> Base:
    return Base(
        produtos=ler_catalogo(),
        regras=ler_regras(),
        sinonimos=ler_sinonimos(),
        termos_extra=ler_termos_extra(),
    )
