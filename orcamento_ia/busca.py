"""Motor de busca no catálogo.

Para cada item do pedido, a busca devolve os produtos mais parecidos do
catálogo, com uma nota de 0 a 100. Ela é a base dos dois aplicativos:

- no app de orçamento, os melhores candidatos vão para a IA escolher
  (ou, sem IA, o primeiro é usado direto);
- no app de manutenção, dá para testar a busca e medir a precisão.

Como a nota é calculada:

1. Pedido e catálogo passam pela mesma normalização (``texto.normalizar``)
   e pelos sinônimos (``dados/sinonimos.csv``): "disj 2p 20 A" vira
   "disjuntor bipolar 20a".
2. Cada palavra vale mais quanto mais rara ela é no catálogo ("cabo" vale
   pouco, "pg21" vale muito).
3. Erros de digitação são tolerados ("disjunto" acha "disjuntor") e
   abreviações também ("flex" acha "flexivel").
4. Medida diferente penaliza: quem pediu 20A não quer o de 25A.
5. Em caso de empate, ganha o mais vendido.
"""

from __future__ import annotations

import math
import re
from dataclasses import dataclass, field

from .arquivos import Base, Produto, Regra, Sinonimo
from .texto import (
    PALAVRAS_VAZIAS,
    eh_medida,
    eh_numero,
    normalizar,
    separar_tokens,
    singular,
)

try:  # rapidfuzz é bem mais rápido; sem ele usamos o difflib da biblioteca padrão
    from rapidfuzz import fuzz, process

    def _parecidos(palavra: str, vocabulario: list[str], minimo: int) -> list[tuple[str, float]]:
        achados = process.extract(palavra, vocabulario, scorer=fuzz.ratio,
                                  score_cutoff=minimo, limit=3)
        return [(p, nota / 100) for p, nota, _ in achados]

except ImportError:  # pragma: no cover - caminho alternativo
    import difflib

    def _parecidos(palavra: str, vocabulario: list[str], minimo: int) -> list[tuple[str, float]]:
        achados = difflib.get_close_matches(palavra, vocabulario, n=3, cutoff=minimo / 100)
        return [(p, difflib.SequenceMatcher(None, palavra, p).ratio()) for p in achados]


# Unidades em que uma medida diferente significa produto diferente.
UNIDADES_QUE_DIFERENCIAM = {"a", "mm", "mm2", "v", "w", "uf", "ka", "cv", "awg", "pol", "kva",
                            "kw", "na", "nf", "p"}


# --------------------------------------------------------------------------- #
# Sinônimos
# --------------------------------------------------------------------------- #
def _tokens_base(texto: str) -> list[str]:
    return [singular(t) for t in separar_tokens(normalizar(texto))]


class Dicionario:
    """Aplica ``dados/sinonimos.csv``: acrescenta a forma padrão das palavras."""

    def __init__(self, sinonimos: list[Sinonimo] | None = None):
        self.simples: dict[str, list[str]] = {}
        self.frases: list[tuple[tuple[str, ...], list[str]]] = []
        for s in sinonimos or []:
            chave = normalizar(s.termo).split()
            significa = _tokens_base(s.significa)
            if not chave or not significa:
                continue
            if len(chave) == 1:
                tokens_chave = [singular(chave[0])]
                self.simples.setdefault(tokens_chave[0], [])
                self.simples[tokens_chave[0]].extend(significa)
            else:
                self.frases.append((tuple(singular(c) for c in chave), significa))

    def termos(self, tokens: list[str]) -> list[list[str]]:
        """Cada palavra vira um termo com alternativas: 'disj' -> ['disj', 'disjuntor'].

        Uma frase do dicionário ("enforca gato") é trocada pelos termos que ela
        significa ("abracadeira", "nylon").
        """
        resultado: list[list[str]] = []
        i = 0
        while i < len(tokens):
            for frase, significa in self.frases:
                n = len(frase)
                if tuple(tokens[i:i + n]) == frase:
                    resultado.extend([[t] for t in significa])
                    i += n
                    break
            else:
                t = tokens[i]
                resultado.append(_sem_repetir([t] + self.simples.get(t, [])))
                i += 1
        return resultado

    def expandir(self, tokens: list[str]) -> list[str]:
        """Todas as palavras e seus sinônimos numa lista só (usado no catálogo)."""
        planos = [a for termo in self.termos(tokens) for a in termo]
        return _sem_repetir(tokens + planos)


def _sem_repetir(itens: list[str]) -> list[str]:
    vistos: set[str] = set()
    saida = []
    for i in itens:
        if i not in vistos:
            vistos.add(i)
            saida.append(i)
    return saida


def preparar(texto: str, dicionario: Dicionario | None = None) -> list[str]:
    """Texto -> lista de palavras padronizadas, já com sinônimos."""
    tokens = _tokens_base(texto)
    if dicionario:
        tokens = dicionario.expandir(tokens)
    return [t for t in tokens if t not in PALAVRAS_VAZIAS]


def preparar_termos(texto: str, dicionario: Dicionario | None = None) -> list[list[str]]:
    """Texto do pedido -> termos, cada um com suas alternativas."""
    tokens = [t for t in _tokens_base(texto) if t not in PALAVRAS_VAZIAS]
    termos = dicionario.termos(tokens) if dicionario else [[t] for t in tokens]
    vistos: set[str] = set()
    saida = []
    for termo in termos:
        if termo[0] in vistos:
            continue
        vistos.add(termo[0])
        saida.append(termo)
    return saida


# Palavras que se excluem: se o cliente pediu uma, as outras do grupo atrapalham.
GRUPOS_EXCLUSIVOS = [
    {"unipolar", "bipolar", "tripolar", "tetrapolar"},
    {"preto", "branco", "azul", "verde", "vermelho", "amarelo", "cinza", "marrom", "laranja",
     "bege", "violeta", "roxo"},
    {"macho", "femea"},
    {"sobrepor", "embutir"},
    {"frio", "quente"},
    {"127v", "220v", "bivolt"},
]


def _medidas_por_unidade(tokens: list[str]) -> dict[str, set[str]]:
    resultado: dict[str, set[str]] = {}
    for t in tokens:
        m = re.fullmatch(r"(\d+(?:\.\d+)?)([a-z][a-z0-9]*)", t)
        if m and m.group(2) in UNIDADES_QUE_DIFERENCIAM:
            resultado.setdefault(m.group(2), set()).add(m.group(1))
    return resultado


def _proximidade(token: str, medidas_produto: dict[str, set[str]]) -> float:
    """0 a 1: quão perto a medida do produto está da pedida (15A x 16A ≈ 0.84)."""
    m = re.fullmatch(r"(\d+(?:\.\d+)?)([a-z][a-z0-9]*)", token)
    if not m or m.group(2) not in UNIDADES_QUE_DIFERENCIAM:
        return 0.0
    pedida = float(m.group(1))
    valores = [float(v) for v in medidas_produto.get(m.group(2), ()) if float(v) > 0]
    if pedida <= 0 or not valores:
        return 0.0
    distancia = min(abs(math.log(pedida / v)) for v in valores)
    return max(0.0, 1 - distancia / math.log(1.5))


def _penalidade_medida(pedidas: set[str], do_produto: set[str]) -> float:
    """10 pontos se a medida é vizinha (15A x 16A), até 30 se é bem diferente."""
    try:
        distancia = min(abs(math.log(float(a) / float(b)))
                        for a in pedidas for b in do_produto if float(a) > 0 and float(b) > 0)
    except ValueError:
        return 25.0
    return 10 + 20 * min(1.0, distancia / math.log(2))


# --------------------------------------------------------------------------- #
# Códigos citados nas regras
# --------------------------------------------------------------------------- #
_RE_CODIGO = r"(?<![\w.,\-/]){}(?![\w,\-/+]|\.\d)"


def codigos_da_regra(regra: Regra, codigos_validos: set[str] | dict,
                     incluir_observacao: bool = True) -> list[str]:
    """Códigos do catálogo citados na regra ("990 + 4330" -> ['990', '4330']).

    Os códigos da coluna "Lançar" são os que a regra manda lançar. Os da
    observação são só exemplos ("Ex.: 2P 6A → 2264") e entram apenas se
    ``incluir_observacao`` for verdadeiro.
    """
    achados = re.findall(_RE_CODIGO.format(r"(\d{1,6})"), regra.lancar)
    if "código 0" in regra.lancar.lower() or "codigo 0" in regra.lancar.lower():
        achados.insert(0, "0")
    if incluir_observacao:
        achados += re.findall(_RE_CODIGO.format(r"(\d{3,6})"), regra.observacao)
    return _sem_repetir([c for c in achados if c in codigos_validos])


# --------------------------------------------------------------------------- #
# Índice
# --------------------------------------------------------------------------- #
@dataclass
class Resultado:
    produto: Produto
    pontos: float                     # 0 a 100
    motivos: list[str] = field(default_factory=list)

    @property
    def codigo(self) -> str:
        return self.produto.codigo

    @property
    def descricao(self) -> str:
        return self.produto.descricao


@dataclass
class RegraEncontrada:
    regra: Regra
    pontos: float                     # 0 a 100
    codigos: list[str]                # o que a regra manda lançar
    citados: list[str] = field(default_factory=list)   # exemplos da observação


class Indice:
    """Índice do catálogo e das regras. Crie um por base carregada."""

    def __init__(self, base: Base):
        self.base = base
        self.dicionario = Dicionario(base.sinonimos)
        self.produtos = base.produtos
        self.docs: list[set[str]] = []
        self.primeiras: list[set[str]] = []
        self.medidas: list[dict[str, set[str]]] = []
        self.invertido: dict[str, list[int]] = {}

        for i, produto in enumerate(self.produtos):
            tokens = preparar(produto.descricao, self.dicionario)
            extra = base.termos_extra.get(produto.codigo, "")
            if extra:
                tokens = _sem_repetir(tokens + preparar(extra, self.dicionario))
            doc = set(tokens)
            # medida "2.5mm" também responde por "2.5"
            for t in list(doc):
                m = re.fullmatch(r"(\d+(?:\.\d+)?)[a-z][a-z0-9]*", t)
                if m and eh_medida(t):
                    doc.add(m.group(1))
            self.docs.append(doc)
            self.primeiras.append(set(tokens[:2]))
            self.medidas.append(_medidas_por_unidade(list(doc)))
            for t in doc:
                self.invertido.setdefault(t, []).append(i)

        total = max(len(self.produtos), 1)
        self.peso = {t: math.log(1 + total / (1 + len(ids))) for t, ids in self.invertido.items()}
        self.vocabulario = [t for t in self.invertido if len(t) >= 3 and not t[0].isdigit()]
        self._log_total = math.log(total + 1)

        # regras
        codigos_validos = self.base.por_codigo
        self.regras: list[tuple[Regra, list[str], list[str], list[str]]] = []
        for regra in base.regras:
            tokens = preparar(regra.quando, self.dicionario)
            lancar = codigos_da_regra(regra, codigos_validos, incluir_observacao=False)
            todos = codigos_da_regra(regra, codigos_validos)
            self.regras.append((regra, tokens, lancar, [c for c in todos if c not in lancar]))

    # ------------------------------------------------------------------ #
    def _alternativas(self, token: str) -> list[tuple[str, float]]:
        """Formas aceitas para uma palavra do pedido, com o quanto valem (0-1)."""
        alternativas = [(token, 1.0)]
        m = re.fullmatch(r"(\d+(?:\.\d+)?)[a-z][a-z0-9]*", token)
        if m and eh_medida(token):
            alternativas.append((m.group(1), 0.95))      # "2.5mm" acha "2,50"
        if token in self.invertido or eh_numero(token) or len(token) < 3:
            return alternativas
        if not token[0].isdigit():
            if len(token) >= 4:
                alternativas += [(p, nota * 0.9) for p, nota in
                                 _parecidos(token, self.vocabulario, 82) if p != token]
            # abreviação: "flex" -> "flexivel"
            prefixos = [p for p in self.vocabulario if p.startswith(token) and len(p) > len(token)]
            if 0 < len(prefixos) <= 6:
                alternativas += [(p, 0.75) for p in prefixos]
        return alternativas

    def _peso(self, token: str) -> float:
        return self.peso.get(token, 1.0)

    def buscar(self, consulta: str, limite: int = 10, minimo: float = 15.0) -> list[Resultado]:
        termos_pedido = preparar_termos(consulta, self.dicionario)
        if not termos_pedido:
            return []
        termos: list[tuple[str, list[tuple[str, float]]]] = []
        for termo in termos_pedido:
            alternativas: list[tuple[str, float]] = []
            for k, palavra in enumerate(termo):
                # sinônimos valem igual à palavra; parecidas valem um pouco menos
                alternativas += self._alternativas(palavra) if k == 0 else [(palavra, 1.0)]
            melhores: dict[str, float] = {}
            for a, f in alternativas:
                melhores[a] = max(f, melhores.get(a, 0.0))
            termos.append((termo[0], list(melhores.items())))

        pesos = []
        for k, (_, alts) in enumerate(termos):
            conhecidas = [self._peso(a) for a, f in alts if a in self.peso and f >= 1.0]
            peso = min(conhecidas) if conhecidas else 1.0
            if k == 0:
                peso *= 1.6          # a primeira palavra costuma ser o tipo do produto
            pesos.append(peso)
        total = sum(pesos) or 1.0
        todas = {a for _, alts in termos for a, f in alts if f >= 1.0}
        medidas_pedido = _medidas_por_unidade(sorted(todas))
        exclusivas = [(g & todas, g) for g in GRUPOS_EXCLUSIVOS if g & todas]

        candidatos: set[int] = set()
        for _, alts in termos:
            for a, _f in alts:
                candidatos.update(self.invertido.get(a, ()))

        resultados: list[Resultado] = []
        for i in candidatos:
            doc = self.docs[i]
            pontos = 0.0
            motivos = []
            for (t, alts), peso in zip(termos, pesos):
                melhor = max((f for a, f in alts if a in doc), default=0.0)
                if melhor:
                    pontos += peso * melhor
                    if melhor < 1:
                        achou = next(a for a, f in alts if a in doc and f == melhor)
                        motivos.append(f"'{t}'≈'{achou}'")
                else:
                    pontos += peso * 0.5 * _proximidade(t, self.medidas[i])
            nota = 100 * pontos / total
            # medida diferente: penaliza (menos quando é a medida mais próxima)
            for unidade, valores in medidas_pedido.items():
                do_produto = self.medidas[i].get(unidade)
                if do_produto and not (valores & do_produto):
                    nota -= _penalidade_medida(valores, do_produto)
                    motivos.append(f"medida diferente ({'/'.join(sorted(do_produto))}{unidade})")
            # pediu bipolar e o produto é unipolar, pediu azul e é preto...
            for pedidas, grupo in exclusivas:
                outras = (doc & grupo) - pedidas
                if outras and not (doc & pedidas):
                    nota -= 15
                    motivos.append(f"é {'/'.join(sorted(outras))}")
            if termos[0][0] in self.primeiras[i] or any(
                    a in self.primeiras[i] for a, f in termos[0][1] if f >= 1.0):
                nota += 4
            # mais vendido ganha um pouco (no máximo 3 pontos)
            posicao = self.produtos[i].posicao or len(self.produtos)
            nota += 3 * (1 - math.log(posicao) / self._log_total)
            if nota >= minimo:
                resultados.append(Resultado(self.produtos[i], round(min(nota, 100.0), 1), motivos))

        resultados.sort(key=lambda r: (-r.pontos, r.produto.posicao))
        return resultados[:limite]

    # ------------------------------------------------------------------ #
    def buscar_regras(self, consulta: str, limite: int = 3, minimo: float = 55.0) -> list[RegraEncontrada]:
        """Regras cujo "Quando o cliente pede" se parece com o pedido."""
        tokens = set(preparar(consulta, self.dicionario))
        if not tokens:
            return []
        medidas_pedido = _medidas_por_unidade(list(tokens))
        achadas: list[RegraEncontrada] = []
        for regra, tokens_regra, codigos, citados in self.regras:
            if not tokens_regra:
                continue
            conj_regra = set(tokens_regra)
            comuns = tokens & conj_regra
            if not comuns:
                continue
            p_comum = sum(self._peso(t) for t in comuns)
            cobre_pedido = p_comum / sum(self._peso(t) for t in tokens)
            cobre_regra = p_comum / sum(self._peso(t) for t in conj_regra)
            nota = 100 * 2 * cobre_pedido * cobre_regra / (cobre_pedido + cobre_regra)
            medidas_regra = _medidas_por_unidade(tokens_regra)
            for unidade, valores in medidas_pedido.items():
                if medidas_regra.get(unidade) and not (valores & medidas_regra[unidade]):
                    nota -= 40
            if nota >= minimo:
                achadas.append(RegraEncontrada(regra, round(nota, 1), codigos, citados))
        achadas.sort(key=lambda r: -r.pontos)
        return achadas[:limite]
