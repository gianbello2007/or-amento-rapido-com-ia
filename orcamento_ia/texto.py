"""Normalização de texto e extração de medidas.

Tudo o que a busca compara passa por aqui, tanto a descrição do catálogo
quanto o pedido do cliente, para os dois "falarem a mesma língua":
sem acento, minúsculo, números com ponto ("2,50" vira "2.5") e medidas
com a unidade grudada ("20 A" vira "20a").
"""

from __future__ import annotations

import re
import unicodedata

# Unidades reconhecidas logo depois de um número. A ordem importa:
# as mais longas primeiro ("mm2" antes de "mm", "vca" antes de "v").
UNIDADES = [
    "mm2", "mm²", "mm", "cm", "mts", "mt", "m", "kva", "kw", "ka", "a", "vca", "vcc",
    "vac", "vdc", "v", "w", "uf", "cv", "hp", "awg", "p", "na", "nf", "pol",
]
_UNIDADE_CANON = {"mm²": "mm2", "mts": "m", "mt": "m", "vac": "vca", "vdc": "vcc"}

_RE_NUM_UNIDADE = re.compile(
    r"(?<![\w./])(\d+(?:[.,]\d+)?)\s*(" + "|".join(re.escape(u) for u in UNIDADES) + r")(?![a-z0-9+])"
)
_RE_NUMERO = re.compile(r"\d+(?:\.\d+)?")
_RE_FRACAO = re.compile(r"(\d+)\s*/\s*(\d+)")

CORES = {
    "preto", "branco", "azul", "verde", "vermelho", "amarelo", "cinza", "marrom",
    "laranja", "bege", "rosa", "violeta", "roxo", "transparente", "incolor", "prata",
    "dourado", "grafite",
}

PALAVRAS_VAZIAS = {
    "de", "da", "do", "das", "dos", "e", "com", "para", "p", "c", "a", "o", "em", "no",
    "na", "um", "uma", "x", "ou", "tipo", "cod", "codigo", "ref", "s",
}


def sem_acento(texto: str) -> str:
    nfkd = unicodedata.normalize("NFKD", texto)
    return "".join(c for c in nfkd if not unicodedata.combining(c))


def numero_canonico(valor: str) -> str:
    """'2,50' -> '2.5'; '06' -> '6'; '10' -> '10'."""
    valor = valor.replace(",", ".")
    try:
        n = float(valor)
    except ValueError:
        return valor
    if n.is_integer():
        return str(int(n))
    return ("%.4f" % n).rstrip("0").rstrip(".")


def normalizar(texto: str) -> str:
    """Texto minúsculo, sem acento, com números e medidas padronizados."""
    if not texto:
        return ""
    t = sem_acento(str(texto)).lower()
    t = t.replace("º", " ").replace("°", " ").replace("\"", " pol ")
    t = re.sub(r"(\d),(\d)", r"\1.\2", t)          # decimal com vírgula
    t = re.sub(r"(\d)\s*p\s*\+\s*t(?![a-z])", r"\1p+t ", t)    # "2P + T" -> "2p+t" (tomada/plug)
    t = _RE_FRACAO.sub(lambda m: f"{m.group(1)}/{m.group(2)}", t)

    def _medida(m: re.Match) -> str:
        unidade = _UNIDADE_CANON.get(m.group(2), m.group(2))
        return f" {numero_canonico(m.group(1))}{unidade} "

    t = _RE_NUM_UNIDADE.sub(_medida, t)
    t = re.sub(r"(?<![\w.])(\d+\.\d+|\d+)(?![\w.])", lambda m: numero_canonico(m.group(1)), t)
    t = re.sub(r"[^a-z0-9./+\-]+", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def separar_tokens(texto_normalizado: str) -> list[str]:
    """Quebra em palavras; mantém medidas ("2.5mm"), códigos ("lay5-ec31") e frações."""
    tokens: list[str] = []
    for bruto in texto_normalizado.split():
        bruto = bruto.strip(".-/+")
        if not bruto:
            continue
        # "7.2x300mm" também vira "7.2" e "300mm"; "2x2.50" vira "2x2.5", "2" e "2.5"
        partes = bruto.split("x")
        if len(partes) >= 2 and all(re.fullmatch(r"\d+(?:\.\d+)?[a-z]*", p) for p in partes):
            partes = [_canon_medida(p) for p in partes]
            tokens.append("x".join(partes))
            # a unidade do fim vale para todas as partes: "200x2.5mm" -> "200mm", "2.5mm"
            unidade = re.sub(r"[\d.]", "", partes[-1])
            if unidade and unidade in _UNIDADES_CANONICAS:
                partes = [p if re.search(r"[a-z]", p) else p + unidade for p in partes]
            tokens.extend(partes)
            continue
        if re.fullmatch(r"\d+p\+t", bruto):
            tokens.append(bruto)
            continue
        tokens.append(bruto)
        # "lay5-ec31" também vira "lay5" e "ec31"; "2p+t" vira "2p" e "t"
        if re.search(r"[-+/]", bruto) and not _RE_FRACAO.fullmatch(bruto):
            for parte in re.split(r"[-+/]", bruto):
                parte = parte.strip(".")
                if parte and parte != bruto:
                    tokens.append(parte)
        # "int." -> "int"
        elif bruto.endswith(".") and len(bruto) > 2:
            tokens.append(bruto.rstrip("."))
    return tokens


def _canon_medida(token: str) -> str:
    m = re.fullmatch(r"(\d+(?:\.\d+)?)([a-z]*)", token)
    return numero_canonico(m.group(1)) + m.group(2) if m else token


def singular(palavra: str) -> str:
    """Plural simples do português: 'disjuntores' -> 'disjuntor', 'cabos' -> 'cabo'."""
    if len(palavra) <= 4 or any(ch.isdigit() for ch in palavra):
        return palavra
    for fim, troca in (("oes", "ao"), ("aes", "ao"), ("ores", "or"), ("is", "l"), ("ns", "m")):
        if palavra.endswith(fim) and len(palavra) > len(fim) + 2:
            return palavra[: -len(fim)] + troca
    if palavra.endswith("s") and not palavra.endswith("ss"):
        return palavra[:-1]
    return palavra


def medidas(texto_normalizado: str) -> dict[str, set[str]]:
    """Medidas encontradas, por unidade: {'a': {'20'}, 'mm': {'2.5'}, '': {'750'}}."""
    resultado: dict[str, set[str]] = {}
    for token in texto_normalizado.split():
        m = re.fullmatch(r"(\d+(?:\.\d+)?)([a-z][a-z0-9]*)?", token)
        if not m:
            continue
        unidade = m.group(2) or ""
        if unidade and unidade not in _UNIDADES_CANONICAS:
            continue
        resultado.setdefault(unidade, set()).add(m.group(1))
    return resultado


_UNIDADES_CANONICAS = {_UNIDADE_CANON.get(u, u) for u in UNIDADES}


def eh_numero(token: str) -> bool:
    return bool(re.fullmatch(r"\d+(?:\.\d+)?", token))


def eh_medida(token: str) -> bool:
    m = re.fullmatch(r"\d+(?:\.\d+)?([a-z][a-z0-9]*)", token)
    return bool(m) and m.group(1) in _UNIDADES_CANONICAS
