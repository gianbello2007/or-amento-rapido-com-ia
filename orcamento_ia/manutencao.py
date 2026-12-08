"""Funções do aplicativo de manutenção.

Aqui ficam as ferramentas para deixar as buscas e as planilhas mais
precisas com o tempo:

- gerar o catálogo novo a partir do relatório de vendas do sistema;
- conferir as regras (código que não existe, regra pendente);
- sugerir sinônimos para as abreviações do catálogo;
- transformar as correções dos orçamentos em regras e casos de teste;
- medir a precisão da busca com os casos de teste;
- pedir à IA termos de busca (apelidos) para os produtos;
- gerar e reimportar a planilha mestre em Excel.
"""

from __future__ import annotations

import io
import re
from collections import Counter
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path

from .arquivos import (
    Base,
    Produto,
    Regra,
    Sinonimo,
    TesteBusca,
    para_numero,
)
from .busca import Indice, codigos_da_regra, preparar
from .historico import Correcao
from .ia import pedir_json
from .texto import normalizar, sem_acento

# --------------------------------------------------------------------------- #
# Catálogo a partir do relatório de vendas
# --------------------------------------------------------------------------- #
APELIDOS_COLUNAS = {
    "codigo": ["codigo", "cod", "cod produto", "codigo produto", "produto", "item", "sku", "referencia"],
    "descricao": ["descricao", "descricao produto", "desc", "nome", "produto descricao", "nome produto"],
    "quantidade": ["quantidade", "qtd", "qtde", "quant", "qtd vendida", "quantidade vendida", "vendido"],
    "valor_total": ["valor total", "total", "vlr total", "valor", "faturamento", "venda total", "total venda"],
    "preco": ["preco", "preco medio", "preco unitario", "vlr unit", "valor unitario", "unitario", "pr medio"],
}


def ler_relatorio(dados: bytes, nome: str):
    """Lê o relatório de vendas (xlsx, xls ou csv) em um DataFrame."""
    import pandas as pd

    ext = Path(nome).suffix.lower()
    if ext in (".csv", ".txt"):
        for codificacao in ("utf-8-sig", "cp1252", "latin-1"):
            try:
                texto = dados.decode(codificacao)
                break
            except UnicodeDecodeError:
                continue
        primeira = texto.split("\n", 1)[0]
        separador = max([";", "\t", ","], key=primeira.count)
        tabela = pd.read_csv(io.StringIO(texto), sep=separador, dtype=str)
    else:
        tabela = pd.read_excel(io.BytesIO(dados), dtype=str)
    tabela = tabela.dropna(how="all").dropna(axis=1, how="all")
    tabela.columns = [str(c).strip() for c in tabela.columns]
    return tabela


def _chave_coluna(nome: str) -> str:
    return re.sub(r"[^a-z ]", " ", sem_acento(str(nome)).lower()).strip()


def detectar_colunas(colunas: list[str]) -> dict[str, str | None]:
    """Adivinha qual coluna do relatório é código, descrição, quantidade etc."""
    resultado: dict[str, str | None] = {}
    usadas: set[str] = set()
    for campo, apelidos in APELIDOS_COLUNAS.items():
        escolhida = None
        for apelido in apelidos:                     # nome exato primeiro
            for c in colunas:
                if c not in usadas and re.sub(r"\s+", " ", _chave_coluna(c)) == apelido:
                    escolhida = c
                    break
            if escolhida:
                break
        if not escolhida:                            # depois, nome que contém o apelido
            for apelido in apelidos:
                for c in colunas:
                    if c not in usadas and apelido in _chave_coluna(c):
                        escolhida = c
                        break
                if escolhida:
                    break
        resultado[campo] = escolhida
        if escolhida:
            usadas.add(escolhida)
    return resultado


def catalogo_do_relatorio(tabela, colunas: dict[str, str | None]) -> list[Produto]:
    """Agrupa o relatório por código, soma as quantidades e ordena do mais vendido."""
    col_cod, col_desc = colunas.get("codigo"), colunas.get("descricao")
    if not col_cod or not col_desc:
        raise ValueError("Escolha as colunas de código e de descrição.")
    col_qtd, col_total, col_preco = colunas.get("quantidade"), colunas.get("valor_total"), colunas.get("preco")

    grupos: dict[str, dict] = {}
    for _, linha in tabela.iterrows():
        codigo = str(linha.get(col_cod, "") or "").strip()
        if codigo.endswith(".0"):
            codigo = codigo[:-2]
        descricao = str(linha.get(col_desc, "") or "").strip()
        if not codigo or codigo.lower() == "nan" or not descricao or descricao.lower() == "nan":
            continue
        g = grupos.setdefault(codigo, {"descricao": descricao, "qtd": 0.0, "total": 0.0,
                                       "precos": [], "linhas": 0})
        g["linhas"] += 1
        qtd = para_numero(linha.get(col_qtd)) if col_qtd else None
        g["qtd"] += qtd if qtd is not None else (0 if col_qtd else 1)
        total = para_numero(linha.get(col_total)) if col_total else None
        if total is not None:
            g["total"] += total
        preco = para_numero(linha.get(col_preco)) if col_preco else None
        if preco is not None:
            g["precos"].append(preco)

    produtos = []
    for codigo, g in grupos.items():
        if g["total"] and g["qtd"]:
            preco = g["total"] / g["qtd"]
        elif g["precos"]:
            preco = sum(g["precos"]) / len(g["precos"])
        else:
            preco = None
        produtos.append(Produto(codigo, g["descricao"], 0, round(g["qtd"], 3),
                                round(preco, 2) if preco is not None else None))
    produtos.sort(key=lambda p: (-(p.qtd_vendida or 0), p.descricao))
    for i, p in enumerate(produtos, start=1):
        p.posicao = i
    return produtos


@dataclass
class DiferencaCatalogo:
    novos: list[Produto] = field(default_factory=list)
    removidos: list[Produto] = field(default_factory=list)
    descricao_mudou: list[tuple[Produto, Produto]] = field(default_factory=list)
    regras_sem_produto: list[tuple[Regra, str]] = field(default_factory=list)


def comparar_catalogos(antigo: list[Produto], novo: list[Produto],
                       regras: list[Regra] | None = None) -> DiferencaCatalogo:
    a = {p.codigo: p for p in antigo}
    n = {p.codigo: p for p in novo}
    dif = DiferencaCatalogo(
        novos=[p for c, p in n.items() if c not in a],
        removidos=[p for c, p in a.items() if c not in n],
        descricao_mudou=[(a[c], n[c]) for c in n if c in a and a[c].descricao != n[c].descricao],
    )
    for regra in regras or []:
        for codigo in codigos_da_regra(regra, a):
            if codigo not in n and codigo != "0":
                dif.regras_sem_produto.append((regra, codigo))
    return dif


# --------------------------------------------------------------------------- #
# Regras
# --------------------------------------------------------------------------- #
def validar_regras(base: Base) -> list[dict]:
    """Uma linha por regra, com os códigos citados e a situação."""
    linhas = []
    todos = set(base.por_codigo)
    for regra in base.regras:
        codigos = codigos_da_regra(regra, todos)
        citados = re.findall(r"(?<![\w.,\-/])(\d{2,6})(?![\w,\-/+]|\.\d)", regra.lancar)
        inexistentes = [c for c in citados if c not in todos]
        if regra.pendente:
            situacao = "Pendente: decidir"
        elif inexistentes:
            situacao = "Código não existe: " + ", ".join(inexistentes)
        elif codigos:
            situacao = "OK"
        else:
            situacao = "OK (regra geral, sem código)"
        linhas.append({
            "Quando o cliente pede": regra.quando,
            "Lançar": regra.lancar,
            "Regra / observação": regra.observacao,
            "Vem de": regra.origem,
            "Códigos": " + ".join(codigos),
            "Produtos": " | ".join(base.por_codigo[c].descricao for c in codigos),
            "Situação": situacao,
        })
    return linhas


def regra_de_correcao(correcao: Correcao, base: Base | None = None) -> Regra:
    produto = base.produto(correcao.codigo_final) if base else None
    descricao = produto.descricao if produto else correcao.descricao_final
    data = (correcao.data or datetime.now().isoformat())[:10]
    dia = f"{data[8:10]}/{data[5:7]}" if len(data) >= 10 else data
    observacao = descricao
    if correcao.codigo_proposto:
        observacao += f". A IA tinha sugerido {correcao.codigo_proposto}."
    return Regra(correcao.pedido, correcao.codigo_final, observacao, f"Correção ({dia})")


def adicionar_regras(existentes: list[Regra], novas: list[Regra]) -> tuple[list[Regra], int]:
    """Junta regras novas, sem repetir as que já existem (mesmo pedido e mesmo lançar)."""
    chaves = {(normalizar(r.quando), normalizar(r.lancar)) for r in existentes}
    resultado = list(existentes)
    adicionadas = 0
    for r in novas:
        chave = (normalizar(r.quando), normalizar(r.lancar))
        if chave not in chaves and r.quando.strip():
            chaves.add(chave)
            resultado.append(r)
            adicionadas += 1
    return resultado, adicionadas


# --------------------------------------------------------------------------- #
# Sinônimos
# --------------------------------------------------------------------------- #
def sugerir_sinonimos(base: Base, minimo: int = 2) -> list[dict]:
    """Abreviações do catálogo que ainda não estão em sinonimos.csv.

    Ex.: "ABRAC" aparece em 3 produtos e "ABRACADEIRA" em 20 -> sugere
    "abrac = abracadeira".
    """
    conhecidos = {normalizar(s.termo).strip(".") for s in base.sinonimos}
    contagem: Counter[str] = Counter()
    com_ponto: Counter[str] = Counter()          # "RESIST." -> sinal forte de abreviação
    exemplos: dict[str, list[str]] = {}
    for p in base.produtos:
        bruto = sem_acento(p.descricao).lower()
        for abreviado in set(re.findall(r"(?<![a-z0-9])([a-z]{2,7})\.", bruto)):
            com_ponto[abreviado] += 1
        for token in set(re.findall(r"[a-z]+", bruto)):
            contagem[token] += 1
            exemplos.setdefault(token, [])
            if len(exemplos[token]) < 3:
                exemplos[token].append(p.descricao)
    sugestoes = []
    for token, vezes in contagem.items():
        if token in conhecidos or len(token) < 2 or len(token) > 7:
            continue
        if com_ponto[token] < max(1, 0.25 * vezes) or vezes < minimo:
            continue
        maiores = [(t, c) for t, c in contagem.items()
                   if t.startswith(token) and len(t) >= len(token) + 3]
        completo, vezes_completo = max(maiores, key=lambda x: x[1]) if maiores else ("", 0)
        sugestoes.append({"termo": token, "significa": completo, "vezes": vezes,
                          "vezes_completo": vezes_completo, "exemplos": " | ".join(exemplos[token])})
    sugestoes.sort(key=lambda s: -s["vezes"])
    return sugestoes


# --------------------------------------------------------------------------- #
# Testes da busca
# --------------------------------------------------------------------------- #
@dataclass
class ResultadoTeste:
    teste: TesteBusca
    posicao: int | None          # 1 = acertou de primeira; None = não apareceu no top 10
    primeiro_codigo: str
    primeira_descricao: str


@dataclass
class Avaliacao:
    resultados: list[ResultadoTeste]

    @property
    def total(self) -> int:
        return len(self.resultados)

    def acertos_ate(self, n: int) -> int:
        return sum(1 for r in self.resultados if r.posicao is not None and r.posicao <= n)

    def percentual(self, n: int) -> float:
        return round(100 * self.acertos_ate(n) / self.total, 1) if self.total else 0.0

    @property
    def falhas(self) -> list[ResultadoTeste]:
        return [r for r in self.resultados if r.posicao != 1]


def avaliar_busca(indice: Indice, testes: list[TesteBusca]) -> Avaliacao:
    resultados = []
    for teste in testes:
        regras = indice.buscar_regras(teste.pedido)
        if regras and regras[0].pontos >= 75 and teste.codigo_esperado in regras[0].codigos:
            primeiro = indice.base.produto(teste.codigo_esperado)
            resultados.append(ResultadoTeste(teste, 1, teste.codigo_esperado,
                                             f"(pela regra) {primeiro.descricao if primeiro else ''}"))
            continue
        achados = indice.buscar(teste.pedido, 10)
        codigos = [r.codigo for r in achados]
        posicao = codigos.index(teste.codigo_esperado) + 1 if teste.codigo_esperado in codigos else None
        resultados.append(ResultadoTeste(teste, posicao, codigos[0] if codigos else "",
                                         achados[0].descricao if achados else ""))
    return Avaliacao(resultados)


def testes_do_historico(correcoes: list[Correcao], acertos: list, existentes: list[TesteBusca]
                        ) -> list[TesteBusca]:
    """Casos de teste novos a partir do que o vendedor lançou de verdade."""
    vistos = {normalizar(t.pedido) for t in existentes}
    novos = []
    for c in correcoes:
        chave = normalizar(c.pedido)
        if chave not in vistos:
            vistos.add(chave)
            novos.append(TesteBusca(c.pedido, c.codigo_final, f"Correção {c.data[:10]}"))
    for a in acertos:
        chave = normalizar(a.pedido)
        if chave not in vistos and a.codigo and a.codigo != "0":
            vistos.add(chave)
            novos.append(TesteBusca(a.pedido, a.codigo, "Confirmado no orçamento"))
    return novos


# --------------------------------------------------------------------------- #
# Categorias e atributos (para a planilha mestre)
# --------------------------------------------------------------------------- #
CATEGORIAS = [
    "cabo", "fio", "disjuntor", "dr", "dps", "tomada", "interruptor", "pulsador", "terminal",
    "borne", "contator", "rele", "sensor", "lampada", "refletor", "luminaria", "spot", "plafon",
    "botao", "sinaleiro", "chave", "fusivel", "capacitor", "conector", "prensa", "caixa", "quadro",
    "canaleta", "eletroduto", "conduite", "fita", "abracadeira", "anilha", "marcador", "plug",
    "fonte", "resistencia", "ducha", "chuveiro", "soquete", "placa", "modulo", "temporizador",
    "programador", "inversor", "motor", "ventilador", "trilho", "barramento", "pente", "luva",
    "curva", "bucha", "parafuso", "spaguete", "alicate", "chave", "multimetro", "alicate",
]


def categoria(descricao: str, indice: Indice | None = None) -> str:
    tokens = preparar(descricao, indice.dicionario if indice else None)
    for t in tokens:
        if t in CATEGORIAS:
            return t
    for t in tokens:
        if re.fullmatch(r"[a-z]{3,}", t):
            return t
    return ""


def atributos(descricao: str) -> dict[str, str]:
    from .texto import CORES, medidas

    n = normalizar(descricao)
    tokens = set(n.split())
    meds = medidas(n)
    return {
        "medidas": "; ".join(f"{'/'.join(sorted(v))}{u}" for u, v in sorted(meds.items())),
        "cor": ", ".join(sorted(c for c in CORES if c in tokens or c[:-1] + "a" in tokens)),
    }


# --------------------------------------------------------------------------- #
# Termos de busca com IA
# --------------------------------------------------------------------------- #
SISTEMA_TERMOS = """Você conhece bem materiais elétricos no Brasil e o jeito que eletricistas \
e clientes pedem os produtos no balcão e no WhatsApp.

Para cada produto do catálogo de uma loja, escreva os termos de busca: outras formas que um \
cliente usaria para pedir aquele produto (nomes populares, apelidos, abreviações, a medida \
escrita de outro jeito, o tipo do produto por extenso quando a descrição só tem o modelo).

Regras:
- Só termos que identificam ESTE produto. Não repita palavras que já estão na descrição.
- No máximo 8 termos curtos por produto, separados por vírgula, em minúsculas.
- Se não souber o que é o produto, devolva termos vazios. Nunca invente especificação."""

ESQUEMA_TERMOS = {
    "type": "object",
    "properties": {
        "produtos": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {"codigo": {"type": "string"}, "termos": {"type": "string"}},
                "required": ["codigo", "termos"],
                "additionalProperties": False,
            },
        }
    },
    "required": ["produtos"],
    "additionalProperties": False,
}


def gerar_termos_ia(produtos: list[Produto], cliente=None, lote: int = 80,
                    progresso=None) -> dict[str, str]:
    """Pede à IA termos de busca para os produtos, em lotes."""
    termos: dict[str, str] = {}
    validos = {p.codigo for p in produtos}
    for inicio in range(0, len(produtos), lote):
        parte = produtos[inicio:inicio + lote]
        if progresso:
            progresso(inicio, len(produtos))
        lista = "\n".join(f"{p.codigo} | {p.descricao}" for p in parte)
        dados = pedir_json(SISTEMA_TERMOS, f"Produtos (código | descrição):\n{lista}",
                           ESQUEMA_TERMOS, cliente=cliente, esforco="low")
        for item in dados.get("produtos", []):
            codigo = str(item.get("codigo", "")).strip()
            texto = re.sub(r"\s+", " ", str(item.get("termos", ""))).strip(" ,")
            if codigo in validos and texto:
                termos[codigo] = texto.lower()
    return termos


# --------------------------------------------------------------------------- #
# Regras e sinônimos sugeridos pela IA a partir das correções
# --------------------------------------------------------------------------- #
SISTEMA_APRENDER = """Você ajuda a manter as regras de uma loja de materiais elétricos que \
monta orçamentos com IA. Recebe as correções que o vendedor fez nos orçamentos (o que o \
cliente pediu, o código que a IA sugeriu e o código que o vendedor lançou) e as regras atuais.

Proponha:
- regras novas no formato da planilha (Quando o cliente pede | Lançar | Regra / observação). \
Generalize quando várias correções mostram o mesmo padrão (ex.: "disjuntor sem polos -> bipolar"). \
Em "lancar" use o código do catálogo ou a instrução curta.
- sinônimos novos (termo -> palavra padrão do catálogo) quando o erro veio de uma palavra \
que o cliente usa e o catálogo escreve diferente.

Não repita regras que já existem. Não invente códigos: use só os que aparecem nas correções."""

ESQUEMA_APRENDER = {
    "type": "object",
    "properties": {
        "regras": {"type": "array", "items": {
            "type": "object",
            "properties": {"quando": {"type": "string"}, "lancar": {"type": "string"},
                           "observacao": {"type": "string"}},
            "required": ["quando", "lancar", "observacao"], "additionalProperties": False}},
        "sinonimos": {"type": "array", "items": {
            "type": "object",
            "properties": {"termo": {"type": "string"}, "significa": {"type": "string"},
                           "observacao": {"type": "string"}},
            "required": ["termo", "significa", "observacao"], "additionalProperties": False}},
    },
    "required": ["regras", "sinonimos"],
    "additionalProperties": False,
}


def aprender_com_ia(correcoes: list[Correcao], base: Base, cliente=None
                    ) -> tuple[list[Regra], list[Sinonimo]]:
    linhas = []
    for c in correcoes:
        proposto = base.produto(c.codigo_proposto)
        final = base.produto(c.codigo_final)
        linhas.append(f"- Pedido: {c.pedido} | IA: {c.codigo_proposto} "
                      f"{proposto.descricao if proposto else ''} | Vendedor: {c.codigo_final} "
                      f"{final.descricao if final else c.descricao_final}")
    regras = "\n".join(f"{r.quando} | {r.lancar} | {r.observacao}" for r in base.regras)
    conteudo = f"REGRAS ATUAIS\n{regras}\n\nCORREÇÕES\n" + "\n".join(linhas)
    dados = pedir_json(SISTEMA_APRENDER, conteudo, ESQUEMA_APRENDER, cliente=cliente)
    hoje = datetime.now().strftime("%d/%m")
    novas = [Regra(r["quando"], r["lancar"], r["observacao"], f"IA + correções ({hoje})")
             for r in dados.get("regras", []) if r.get("quando")]
    sinonimos = [Sinonimo(s["termo"], s["significa"], s.get("observacao", ""))
                 for s in dados.get("sinonimos", []) if s.get("termo") and s.get("significa")]
    return novas, sinonimos


# --------------------------------------------------------------------------- #
# Planilha mestre (Excel)
# --------------------------------------------------------------------------- #
ABA_CATALOGO = "Catálogo"
ABA_REGRAS = "Regras"
ABA_SINONIMOS = "Sinônimos"
ABA_TESTES = "Testes da busca"
ABA_PENDENCIAS = "Pendências"


def planilha_mestre(base: Base, testes: list[TesteBusca] | None = None,
                    destino: str | Path | None = None) -> bytes:
    """Excel com tudo o que a busca usa, organizado e com filtros.

    As abas Regras, Sinônimos e a coluna "Termos de busca" do Catálogo podem
    ser editadas no Excel e importadas de volta com ``importar_planilha_mestre``.
    """
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Font, PatternFill
    from openpyxl.utils import get_column_letter

    indice = Indice(base)
    livro = Workbook()

    def nova_aba(titulo: str, colunas: list[str], larguras: list[int], primeira=False):
        aba = livro.active if primeira else livro.create_sheet(titulo)
        aba.title = titulo
        aba.append(colunas)
        for i, largura in enumerate(larguras, start=1):
            c = aba.cell(row=1, column=i)
            c.font = Font(bold=True, color="FFFFFF")
            c.fill = PatternFill("solid", fgColor="305496")
            c.alignment = Alignment(wrap_text=True, vertical="center")
            aba.column_dimensions[get_column_letter(i)].width = largura
        aba.freeze_panes = "A2"
        return aba

    def fechar(aba, n_colunas: int):
        aba.auto_filter.ref = f"A1:{get_column_letter(n_colunas)}{max(aba.max_row, 2)}"

    # Catálogo
    colunas = ["Código", "Descrição", "Posição (vendas)", "Qtd vendida", "Preço médio", "Categoria",
               "Medidas", "Cor", "Termos de busca (editável)", "Palavras que a busca entende"]
    aba = nova_aba(ABA_CATALOGO, colunas, [9, 50, 10, 11, 11, 14, 18, 12, 40, 60], primeira=True)
    for i, p in enumerate(base.produtos):
        attrs = atributos(p.descricao)
        aba.append([int(p.codigo) if p.codigo.isdigit() else p.codigo, p.descricao, p.posicao,
                    p.qtd_vendida, p.preco_medio, categoria(p.descricao, indice), attrs["medidas"],
                    attrs["cor"], base.termos_extra.get(p.codigo, ""),
                    " ".join(sorted(indice.docs[i]))])
        aba.cell(row=aba.max_row, column=5).number_format = '"R$" #,##0.00'
    fechar(aba, len(colunas))

    # Regras
    validacao = validar_regras(base)
    colunas = ["Quando o cliente pede", "Lançar", "Regra / observação", "Vem de",
               "Códigos", "Produtos", "Situação"]
    aba = nova_aba(ABA_REGRAS, colunas, [40, 22, 60, 22, 14, 60, 28])
    for linha in validacao:
        aba.append([linha[c] for c in colunas])
        if not linha["Situação"].startswith("OK"):
            aba.cell(row=aba.max_row, column=7).fill = PatternFill("solid", fgColor="F8CBAD")
    fechar(aba, len(colunas))

    # Sinônimos
    aba = nova_aba(ABA_SINONIMOS, ["termo", "significa", "observacao"], [22, 30, 60])
    for s in base.sinonimos:
        aba.append([s.termo, s.significa, s.observacao])
    fechar(aba, 3)

    # Testes
    if testes:
        avaliacao = avaliar_busca(indice, testes)
        colunas = ["Pedido", "Código esperado", "Origem", "Posição na busca", "Busca achou primeiro"]
        aba = nova_aba(ABA_TESTES, colunas, [40, 14, 24, 14, 60])
        for r in avaliacao.resultados:
            aba.append([r.teste.pedido, r.teste.codigo_esperado, r.teste.origem,
                        r.posicao if r.posicao else "fora do top 10",
                        f"{r.primeiro_codigo} {r.primeira_descricao}"])
            if r.posicao != 1:
                aba.cell(row=aba.max_row, column=4).fill = PatternFill("solid", fgColor="F8CBAD")
        aba.append([])
        aba.append([f"Acerto de primeira: {avaliacao.percentual(1)}%  |  "
                    f"entre os 3 primeiros: {avaliacao.percentual(3)}%"])
        fechar(aba, len(colunas))

    # Pendências
    aba = nova_aba(ABA_PENDENCIAS, ["Tipo", "Detalhe"], [24, 100])
    for linha in validacao:
        if not linha["Situação"].startswith("OK"):
            aba.append([linha["Situação"], f"{linha['Quando o cliente pede']} → {linha['Lançar']}"])
    for s in sugerir_sinonimos(base)[:40]:
        aba.append(["Abreviação sem sinônimo", f"{s['termo']} = {s['significa']}?  Ex.: {s['exemplos']}"])
    fechar(aba, 2)

    buffer = io.BytesIO()
    livro.save(buffer)
    dados = buffer.getvalue()
    if destino:
        Path(destino).parent.mkdir(parents=True, exist_ok=True)
        Path(destino).write_bytes(dados)
    return dados


@dataclass
class Importacao:
    regras: list[Regra] | None = None
    sinonimos: list[Sinonimo] | None = None
    termos_extra: dict[str, str] | None = None


def importar_planilha_mestre(dados: bytes) -> Importacao:
    """Lê de volta as partes editáveis da planilha mestre."""
    from openpyxl import load_workbook

    livro = load_workbook(io.BytesIO(dados), read_only=True, data_only=True)
    resultado = Importacao()

    def linhas(nome):
        if nome not in livro.sheetnames:
            return None
        valores = list(livro[nome].iter_rows(values_only=True))
        return [["" if v is None else str(v).strip() for v in linha] for linha in valores[1:]]

    def texto(v) -> str:
        return v[:-2] if v.endswith(".0") and v[:-2].isdigit() else v

    regras = linhas(ABA_REGRAS)
    if regras is not None:
        resultado.regras = [Regra(l[0], texto(l[1]), l[2], l[3]) for l in regras
                            if len(l) >= 4 and l[0]]
    sinonimos = linhas(ABA_SINONIMOS)
    if sinonimos is not None:
        resultado.sinonimos = [Sinonimo(l[0], l[1], l[2] if len(l) > 2 else "")
                               for l in sinonimos if len(l) >= 2 and l[0] and l[1]]
    catalogo = linhas(ABA_CATALOGO)
    if catalogo is not None:
        resultado.termos_extra = {texto(l[0]): l[8] for l in catalogo if len(l) > 8 and l[0] and l[8]}
    return resultado
