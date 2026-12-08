"""Montagem do orçamento.

Passo a passo:

1. **Ler o pedido** - a IA lê o texto, as fotos e os PDFs e devolve a lista
   de itens com quantidade, unidade e termos de busca. Sem IA, um leitor
   simples separa o texto linha a linha.
2. **Buscar** - para cada item, a busca local acha os candidatos do catálogo
   e as regras da loja parecidas.
3. **Escolher** - a IA escolhe o código entre os candidatos, seguindo as
   regras, e diz a confiança. Sem IA, fica o melhor candidato da busca.
4. **Conferir** - todo código é validado contra o catálogo: código que não
   existe nunca chega ao orçamento.
"""

from __future__ import annotations

import json
import re
from dataclasses import asdict, dataclass, field
from datetime import datetime
from typing import Callable

from . import config
from .arquivos import Base, carregar_base
from .busca import Indice, Resultado
from .ia import ErroIA, ia_configurada, pedir_json
from .leitura import Anexo
from .texto import normalizar, sem_acento

CONFIANCAS = ["Alta", "Média", "Conferir", "Não achei"]


# --------------------------------------------------------------------------- #
# Tipos
# --------------------------------------------------------------------------- #
@dataclass
class ItemPedido:
    pedido: str                       # como o cliente escreveu
    quantidade: float = 1
    unidade: str = ""
    buscas: list[str] = field(default_factory=list)
    observacao: str = ""


@dataclass
class ItemOrcamento:
    pedido: str
    quantidade: float
    unidade: str
    codigo: str
    descricao: str
    confianca: str
    conferir: str = ""
    preco_medio: float | None = None
    candidatos: list[str] = field(default_factory=list)   # códigos que a busca achou

    @property
    def total(self) -> float | None:
        if self.preco_medio is None:
            return None
        return round(self.preco_medio * self.quantidade, 2)


@dataclass
class Orcamento:
    itens: list[ItemOrcamento]
    perguntas: list[str] = field(default_factory=list)
    sugestoes: list[str] = field(default_factory=list)
    avisos: list[str] = field(default_factory=list)
    usou_ia: bool = False
    texto_pedido: str = ""
    anexos: list[str] = field(default_factory=list)
    criado_em: str = field(default_factory=lambda: datetime.now().isoformat(timespec="seconds"))

    def para_digitar(self) -> str:
        """Lista "código;quantidade", um item por linha, para lançar no sistema."""
        linhas = []
        for item in self.itens:
            if item.codigo == "":
                continue
            linhas.append(f"{item.codigo};{formatar_quantidade(item.quantidade)}")
        return "\n".join(linhas)

    @property
    def total(self) -> float | None:
        totais = [i.total for i in self.itens if i.total is not None]
        return round(sum(totais), 2) if totais else None

    def como_dict(self) -> dict:
        return asdict(self)

    @classmethod
    def de_dict(cls, dados: dict) -> "Orcamento":
        dados = dict(dados)
        dados["itens"] = [ItemOrcamento(**i) for i in dados.get("itens", [])]
        return cls(**dados)


def formatar_quantidade(qtd: float) -> str:
    if float(qtd).is_integer():
        return str(int(qtd))
    return ("%.3f" % qtd).rstrip("0").rstrip(".").replace(".", ",")


# --------------------------------------------------------------------------- #
# 1. Ler o pedido sem IA (texto)
# --------------------------------------------------------------------------- #
_UNIDADES = {
    "m": "m", "mt": "m", "mts": "m", "metro": "m", "metros": "m",
    "pc": "pç", "pç": "pç", "pcs": "pç", "pçs": "pç", "peca": "pç", "pecas": "pç",
    "peça": "pç", "peças": "pç", "un": "un", "und": "un", "unid": "un", "unidade": "un",
    "unidades": "un", "rolo": "rolo", "rolos": "rolo", "rl": "rolo", "pct": "pct",
    "pacote": "pct", "pacotes": "pct", "cx": "cx", "caixa": "cx", "caixas": "cx",
    "kit": "kit", "jg": "jogo", "jogo": "jogo", "par": "par", "pares": "par",
}
_SO_COM_DE = {"cx", "caixa", "caixas", "kit", "jogo", "jg", "par", "pares"}   # "2 cx de cabo"
_RE_UNIDADES = "|".join(sorted((re.escape(u) for u in _UNIDADES), key=len, reverse=True))
_NUM = r"\d+(?:[.,]\d+)?"

_RE_INICIO = re.compile(
    rf"^(?P<q>{_NUM})\s*(?:(?P<u>{_RE_UNIDADES})(?![a-zà-ú0-9])\.?|[x×](?=\s)|(?=\s))\s*"
    rf"(?P<de>(?:de|do|da|dos|das)\s+)?(?P<d>.+)$", re.IGNORECASE)
_RE_FIM = re.compile(
    rf"^(?P<d>.+?)\s*(?:[-–:=;,]\s*(?:qtd\.?|quant\.?|quantidade)?\s*|\s+(?:qtd\.?|quant\.?|quantidade)\s*:?\s*|\s+[x×]\s*|\s+(?=\d+\s*(?:{_RE_UNIDADES})\.?\s*$))"
    rf"(?P<q>{_NUM})\s*(?P<u>{_RE_UNIDADES})?\.?\s*$", re.IGNORECASE)
_RE_FIM_X = re.compile(rf"^(?P<d>.+?)\s+(?P<q>{_NUM})\s*[x×]$", re.IGNORECASE)
_RE_PARENTESES = re.compile(rf"^(?P<d>.+?)\s*\(\s*(?P<q>{_NUM})\s*(?P<u>{_RE_UNIDADES})?\s*\)\s*$",
                            re.IGNORECASE)

_IGNORAR = re.compile(
    r"^(bom dia|boa tarde|boa noite|ola|oi|obrigad\w*|att|atenciosamente|segue|favor|por favor|"
    r"orcamento|pedido|lista|cliente|aguardo|grat[oa]|abraco|valeu)\b", re.IGNORECASE)
QTD_NAO_INFORMADA = "Quantidade não informada"
_UNIDADES_DUVIDOSAS = {"cx", "rolo", "pct", "kit", "jogo", "par"}


def _numero(texto: str) -> float:
    return float(texto.replace(",", "."))


def extrair_itens_texto(texto: str) -> list[ItemPedido]:
    """Leitor simples, usado sem IA: um item por linha (ou separado por ';')."""
    itens: list[ItemPedido] = []
    for bruta in re.split(r"[\r\n;]+", texto or ""):
        linha = re.sub(r"^\s*(?:[-*•·>]+|\d+\s*[)]|\d+\s*\.\s+(?=\D))\s*", "", bruta).strip()
        linha = linha.strip(" .")
        if not linha or not re.search(r"[A-Za-zÀ-ú]", linha):
            continue
        if _IGNORAR.match(sem_acento(linha)) and not re.search(r"\d", linha):
            continue
        item = _ler_linha(linha)
        if item:
            itens.append(item)
    return itens


def _ler_linha(linha: str) -> ItemPedido | None:
    m = _RE_INICIO.match(linha)
    if m and m.group("u") and m.group("u").lower() in _SO_COM_DE and not m.group("de"):
        # "2 caixa 4x2": "caixa" é o produto, não a unidade
        return ItemPedido(linha[m.start("u"):].strip(), _numero(m.group("q")), "",
                          [linha[m.start("u"):].strip()])
    if m and re.match(r"^(mm|a|v|w)\b", m.group("d"), re.IGNORECASE):
        m = None
    if not m:
        for padrao in (_RE_PARENTESES, _RE_FIM_X, _RE_FIM):
            m = padrao.match(linha)
            if m:
                break
    if m:
        descricao = m.group("d").strip(" -–:,.")
        unidade = (m.groupdict().get("u") or "").lower()
        if descricao and re.search(r"[A-Za-zÀ-ú]", descricao):
            return ItemPedido(descricao, _numero(m.group("q")), _UNIDADES.get(unidade, ""),
                              [descricao])
    return ItemPedido(linha, 1, "", [linha], QTD_NAO_INFORMADA)


# --------------------------------------------------------------------------- #
# 1. Ler o pedido com IA (texto, foto, PDF)
# --------------------------------------------------------------------------- #
SISTEMA_LEITURA = """Você trabalha numa loja de materiais elétricos e lê pedidos de orçamento \
de clientes: texto colado do WhatsApp ou e-mail, foto de lista escrita à mão, print, PDF ou planilha.

Sua tarefa é só LER o pedido e separar os itens. Não escolha códigos.

Para cada item:
- pedido: o item como o cliente escreveu (corrija só a ortografia óbvia).
- quantidade: número. Se o cliente não disse, use 1 e explique em "observacao".
- unidade: m, pç, un, rolo, pct, cx... ou "" se não disse.
- buscas: de 1 a 3 frases curtas para procurar no catálogo da loja, com o tipo do produto \
primeiro e as especificações depois (ex.: "disjuntor bipolar 20A", "cabo flexivel 2,5mm azul"). \
Use os nomes que o catálogo usa (cabo, disjuntor, tomada, interruptor, terminal, borne...). \
Se o cliente informou modelo ou código do fabricante (ex.: LAY5-EC31), use numa das buscas.
- observacao: dúvidas de leitura (letra ilegível, medida que não ficou clara) ou "".

Regras:
- Um item por linha. "Cabo 2,5 preto e azul, 100 m de cada" são dois itens.
- Não invente itens nem quantidades. Se não der para ler, escreva o que conseguiu e explique em observacao.
- Ignore saudações, nome do cliente, endereço e preços."""

ESQUEMA_LEITURA = {
    "type": "object",
    "properties": {
        "itens": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "pedido": {"type": "string"},
                    "quantidade": {"type": "number"},
                    "unidade": {"type": "string"},
                    "buscas": {"type": "array", "items": {"type": "string"}},
                    "observacao": {"type": "string"},
                },
                "required": ["pedido", "quantidade", "unidade", "buscas", "observacao"],
                "additionalProperties": False,
            },
        },
        "observacoes_gerais": {"type": "string"},
    },
    "required": ["itens", "observacoes_gerais"],
    "additionalProperties": False,
}


def extrair_itens_ia(texto: str, anexos: list[Anexo], cliente=None) -> tuple[list[ItemPedido], str]:
    conteudo: list[dict] = [a.bloco() for a in anexos]
    if texto.strip():
        conteudo.append({"type": "text", "text": f"Pedido do cliente:\n{texto.strip()}"})
    conteudo.append({"type": "text", "text": "Separe os itens deste pedido."})
    dados = pedir_json(SISTEMA_LEITURA, conteudo, ESQUEMA_LEITURA, cliente=cliente, esforco="low")
    itens = []
    for bruto in dados.get("itens", []):
        pedido = str(bruto.get("pedido", "")).strip()
        if not pedido:
            continue
        buscas = [b for b in bruto.get("buscas", []) if str(b).strip()] or [pedido]
        try:
            quantidade = float(bruto.get("quantidade") or 1)
        except (TypeError, ValueError):
            quantidade = 1
        itens.append(ItemPedido(pedido, quantidade, str(bruto.get("unidade", "")),
                                buscas[:3], str(bruto.get("observacao", ""))))
    return itens, str(dados.get("observacoes_gerais", ""))


# --------------------------------------------------------------------------- #
# 2. Buscar candidatos
# --------------------------------------------------------------------------- #
def candidatos_do_item(item: ItemPedido, indice: Indice, limite: int | None = None) -> list[Resultado]:
    """Junta os resultados de todas as buscas do item (o pedido original também conta)."""
    limite = limite or config.CANDIDATOS_POR_ITEM
    melhores: dict[str, Resultado] = {}
    for consulta in [*item.buscas, item.pedido]:
        for r in indice.buscar(consulta, limite):
            if r.codigo not in melhores or r.pontos > melhores[r.codigo].pontos:
                melhores[r.codigo] = r
    ordenados = sorted(melhores.values(), key=lambda r: (-r.pontos, r.produto.posicao))
    return ordenados[:limite]


def regras_do_item(item: ItemPedido, indice: Indice):
    achadas = {}
    for consulta in [item.pedido, *item.buscas]:
        for r in indice.buscar_regras(consulta):
            chave = r.regra.quando
            if chave not in achadas or r.pontos > achadas[chave].pontos:
                achadas[chave] = r
    return sorted(achadas.values(), key=lambda r: -r.pontos)


# --------------------------------------------------------------------------- #
# 3a. Escolher sem IA
# --------------------------------------------------------------------------- #
_RE_PACOTE = re.compile(r"\b(pct|pacote|c/\s*\d+|\d+\s*(pc|pcs|pçs|un|unidades))\b", re.IGNORECASE)


def escolher_local(itens: list[ItemPedido], base: Base, indice: Indice) -> list[ItemOrcamento]:
    saida: list[ItemOrcamento] = []
    for item in itens:
        candidatos = candidatos_do_item(item, indice)
        regras = regras_do_item(item, indice)
        notas = [item.observacao] if item.observacao else []
        regra = regras[0] if regras and regras[0].pontos >= 75 else None

        if regra and regra.codigos:
            codigos = regra.codigos if "+" in regra.regra.lancar else regra.codigos[:1]
            for k, codigo in enumerate(codigos):
                produto = base.produto(codigo)
                saida.append(ItemOrcamento(
                    pedido=item.pedido if k == 0 else f"{item.pedido} (complemento)",
                    quantidade=item.quantidade, unidade=item.unidade, codigo=codigo,
                    descricao=produto.descricao if produto else "",
                    confianca="Alta" if not (regra.regra.pendente or item.observacao) else "Conferir",
                    conferir="; ".join(notas + [f"Regra: {regra.regra.quando} → {regra.regra.lancar}"]),
                    candidatos=[c.codigo for c in candidatos]))
            continue
        parecida = regra or (regras[0] if regras else None)
        if parecida:
            notas.append(f"Regra: {parecida.regra.quando} → {parecida.regra.lancar}. "
                         f"{parecida.regra.observacao}".strip())

        if not candidatos:
            saida.append(ItemOrcamento(item.pedido, item.quantidade, item.unidade, "", "",
                                       "Não achei", "; ".join(notas + ["Nada parecido no catálogo"])))
            continue

        melhor = candidatos[0]
        diferenca = melhor.pontos - (candidatos[1].pontos if len(candidatos) > 1 else 0)
        if melhor.pontos >= 95 and diferenca >= 10 and not regra:
            confianca = "Alta"
        elif melhor.pontos >= 80:
            confianca = "Média"
        else:
            confianca = "Conferir"
        if item.observacao:          # quantidade não informada ou dúvida de leitura
            confianca = "Conferir"
        if melhor.motivos:
            notas.append("Busca: " + ", ".join(melhor.motivos))
        if confianca != "Alta" and len(candidatos) > 1:
            alternativas = ", ".join(f"{c.codigo} {c.descricao}" for c in candidatos[1:3])
            notas.append(f"Alternativas: {alternativas}")
        if parecida and "pacote" in parecida.regra.lancar.lower():
            confianca = "Conferir"
            notas.append("A regra manda converter peças em pacote: confira a quantidade.")
        elif _RE_PACOTE.search(melhor.descricao) and item.unidade in ("", "pç", "un"):
            confianca = "Conferir"
            notas.append("Produto vendido por pacote? Confira a conversão de peças.")
        if item.unidade in _UNIDADES_DUVIDOSAS:
            confianca = "Conferir"
            notas.append(f"Cliente pediu em {item.unidade}: confira quanto vem em cada.")
        saida.append(ItemOrcamento(item.pedido, item.quantidade, item.unidade, melhor.codigo,
                                   melhor.descricao, confianca, "; ".join(n for n in notas if n),
                                   candidatos=[c.codigo for c in candidatos]))
    return saida


# --------------------------------------------------------------------------- #
# 3b. Escolher com IA
# --------------------------------------------------------------------------- #
SISTEMA_ESCOLHA = """Você monta orçamentos de uma loja de materiais elétricos. Recebe os itens \
do pedido do cliente e, para cada item, os produtos candidatos achados no catálogo da loja \
(do mais parecido para o menos parecido; "posição" 1 = produto mais vendido da loja) e as \
regras da loja. Escolha o código de cada item.

CONFIANÇA
- Alta: o item e a especificação batem com o catálogo ou com uma regra.
- Média: escolhi por uma regra padrão ou pelo item mais vendido.
- Conferir: falta informação, a medida não existe ou a unidade (peça ou pacote) não está clara.
- Não achei: não existe nada parecido entre os candidatos.

REGRAS GERAIS
1. Nunca invente código. Use só códigos que aparecem nos candidatos ou nas regras. \
Se nenhum servir, devolva codigo "" e confiança "Não achei".
2. As regras da loja valem mais que o catálogo.
3. Entre itens parecidos, prefira o mais vendido (menor posição) e diga qual foi a alternativa em "conferir".
4. Itens pequenos vendidos por pacote (como terminal ilhós): siga as regras; se a descrição \
falar em PCT ou o preço médio for alto para uma peça, converta as peças do cliente em pacotes \
(arredondando para cima) e marque "Conferir".
5. Quando a medida pedida não existir (ex.: disjuntor 15A), escolha a mais próxima e marque "Conferir".
6. Itens sem código vão com código "0" e a descrição escrita (veja as regras).
7. Um item do pedido pode virar mais de uma linha quando a regra manda (ex.: botão + bloco \
de contato). Use o mesmo "indice" do item nas duas linhas.
8. Não acrescente itens que o cliente não pediu. Se achar que falta algo, coloque em "sugestoes".
9. Em "perguntas", liste o que precisa ser perguntado ao cliente.
10. "conferir" deve ser curto e prático (o que o vendedor precisa olhar), ou "" se não há nada."""

ESQUEMA_ESCOLHA = {
    "type": "object",
    "properties": {
        "itens": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "indice": {"type": "integer"},
                    "codigo": {"type": "string"},
                    "quantidade": {"type": "number"},
                    "unidade": {"type": "string"},
                    "confianca": {"type": "string", "enum": CONFIANCAS},
                    "conferir": {"type": "string"},
                },
                "required": ["indice", "codigo", "quantidade", "unidade", "confianca", "conferir"],
                "additionalProperties": False,
            },
        },
        "perguntas": {"type": "array", "items": {"type": "string"}},
        "sugestoes": {"type": "array", "items": {"type": "string"}},
    },
    "required": ["itens", "perguntas", "sugestoes"],
    "additionalProperties": False,
}


def _texto_regras(base: Base) -> str:
    linhas = ["Quando o cliente pede | Lançar | Regra / observação"]
    for r in base.regras:
        linhas.append(f"{r.quando} | {r.lancar} | {r.observacao}")
    return "\n".join(linhas)


def _texto_produto(base: Base, codigo: str) -> str:
    p = base.produto(codigo)
    if not p:
        return ""
    extra = f" | preço médio R$ {p.preco_medio:.2f}".replace(".", ",") if p.preco_medio else ""
    return f"{p.codigo} | {p.descricao} | posição {p.posicao}{extra}"


def escolher_ia(itens: list[ItemPedido], base: Base, indice: Indice, cliente=None
                ) -> tuple[list[ItemOrcamento], list[str], list[str]]:
    blocos = []
    permitidos: dict[int, list[str]] = {}
    for n, item in enumerate(itens, start=1):
        candidatos = candidatos_do_item(item, indice)
        regras = regras_do_item(item, indice)
        codigos = [c.codigo for c in candidatos]
        for r in regras:
            codigos += [c for c in r.codigos + r.citados if c not in codigos]
        permitidos[n] = codigos
        linhas = [f"ITEM {n}: {item.pedido}",
                  f"Quantidade: {formatar_quantidade(item.quantidade)} {item.unidade}".rstrip()]
        if item.observacao:
            linhas.append(f"Observação da leitura: {item.observacao}")
        if regras:
            linhas.append("Regras parecidas: " + " || ".join(
                f"{r.regra.quando} → {r.regra.lancar} ({r.regra.observacao})" for r in regras))
        linhas.append("Candidatos (código | descrição | posição):")
        linhas += [f"- {_texto_produto(base, c)}" for c in codigos] or ["- (nenhum)"]
        blocos.append("\n".join(linhas))

    sistema = SISTEMA_ESCOLHA + "\n\nREGRAS DA LOJA\n" + _texto_regras(base)
    conteudo = "\n\n".join(blocos) + "\n\nEscolha o código de cada item."
    dados = pedir_json(sistema, conteudo, ESQUEMA_ESCOLHA, cliente=cliente)

    codigos_regras = {c for _, _, lancar, citados in indice.regras for c in lancar + citados}
    saida: list[ItemOrcamento] = []
    respondidos: set[int] = set()
    for bruto in dados.get("itens", []):
        n = int(bruto.get("indice", 0))
        if n not in permitidos:
            continue
        respondidos.add(n)
        item = itens[n - 1]
        codigo = str(bruto.get("codigo", "")).strip()
        confianca = bruto.get("confianca") if bruto.get("confianca") in CONFIANCAS else "Conferir"
        conferir = str(bruto.get("conferir", "")).strip()
        if codigo and not base.produto(codigo):
            conferir = f"A IA indicou o código {codigo}, que não existe no catálogo. {conferir}".strip()
            codigo, confianca = "", "Não achei"
        elif codigo and codigo not in permitidos[n] and codigo not in codigos_regras and codigo != "0":
            conferir = f"Código fora dos candidatos da busca. {conferir}".strip()
            confianca = "Conferir"
        produto = base.produto(codigo) if codigo else None
        try:
            quantidade = float(bruto.get("quantidade") or item.quantidade)
        except (TypeError, ValueError):
            quantidade = item.quantidade
        saida.append(ItemOrcamento(
            pedido=item.pedido, quantidade=quantidade,
            unidade=str(bruto.get("unidade", item.unidade)), codigo=codigo,
            descricao=produto.descricao if produto else "", confianca=confianca,
            conferir=conferir, candidatos=permitidos[n]))
    # item que a IA esqueceu: entra pela busca local, marcado para conferir
    faltando = [itens[n - 1] for n in permitidos if n not in respondidos]
    for item in escolher_local(faltando, base, indice):
        item.confianca = "Conferir"
        item.conferir = ("A IA não respondeu este item; escolhido pela busca. " + item.conferir).strip()
        saida.append(item)
    ordem = {it.pedido: k for k, it in enumerate(itens)}
    saida.sort(key=lambda i: ordem.get(i.pedido.replace(" (complemento)", ""), len(ordem)))
    return saida, [str(p) for p in dados.get("perguntas", [])], [str(s) for s in dados.get("sugestoes", [])]


# --------------------------------------------------------------------------- #
# Tudo junto
# --------------------------------------------------------------------------- #
def completar_precos(itens: list[ItemOrcamento], base: Base) -> None:
    for item in itens:
        produto = base.produto(item.codigo) if item.codigo else None
        item.preco_medio = produto.preco_medio if produto else None
        if produto and not item.descricao:
            item.descricao = produto.descricao


def montar_orcamento(texto: str = "", anexos: list[Anexo] | None = None, *,
                     base: Base | None = None, indice: Indice | None = None,
                     usar_ia: bool | None = None, cliente=None,
                     progresso: Callable[[str], None] | None = None) -> Orcamento:
    """Monta o orçamento a partir do texto e/ou dos anexos do pedido."""
    anexos = list(anexos or [])
    base = base or carregar_base()
    indice = indice or Indice(base)
    avisar = progresso or (lambda _msg: None)
    if usar_ia is None:
        usar_ia = cliente is not None or ia_configurada()

    orcamento = Orcamento(itens=[], texto_pedido=texto, anexos=[a.nome for a in anexos])
    texto_anexos = "\n".join(a.texto for a in anexos if a.tipo == "texto")
    so_texto = "\n".join(t for t in (texto, texto_anexos) if t.strip())

    if usar_ia:
        try:
            avisar("Lendo o pedido com a IA...")
            itens_pedido, observacoes = extrair_itens_ia(texto, anexos, cliente)
            if observacoes:
                orcamento.avisos.append(f"Leitura: {observacoes}")
            avisar(f"{len(itens_pedido)} itens. Escolhendo os códigos...")
            itens, perguntas, sugestoes = escolher_ia(itens_pedido, base, indice, cliente)
            orcamento.itens, orcamento.perguntas, orcamento.sugestoes = itens, perguntas, sugestoes
            orcamento.usou_ia = True
        except ErroIA as erro:
            orcamento.avisos.append(f"{erro} Montei só com a busca local.")
            usar_ia = False

    if not usar_ia:
        imagens = [a.nome for a in anexos if a.tipo != "texto"]
        if imagens:
            orcamento.avisos.append("Sem IA não dá para ler fotos/PDF: " + ", ".join(imagens)
                                    + ". Digite os itens no campo de texto.")
        avisar("Buscando os itens no catálogo...")
        itens_pedido = extrair_itens_texto(so_texto)
        orcamento.itens = escolher_local(itens_pedido, base, indice)
        pendentes = [i.pedido for i in orcamento.itens if i.confianca in ("Conferir", "Não achei")]
        if pendentes:
            orcamento.perguntas.append("Confirmar com o cliente: " + "; ".join(pendentes))

    completar_precos(orcamento.itens, base)
    avisar("Pronto.")
    return orcamento


def descrever_para_log(orcamento: Orcamento) -> str:
    return json.dumps(orcamento.como_dict(), ensure_ascii=False, indent=2)


def chave_pedido(texto: str) -> str:
    """Forma padronizada de um pedido, para comparar correções."""
    return normalizar(texto)
