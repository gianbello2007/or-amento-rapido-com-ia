"""Conversa com o Claude (API da Anthropic).

Todas as chamadas pedem a resposta em JSON com um formato fixo
(structured outputs), então o resultado sempre pode ser lido pelo
programa. Se a IA não estiver configurada ou der erro, os aplicativos
continuam funcionando com a busca local, só que sem a leitura de fotos.

Configuração: cole a chave da API no próprio aplicativo (botão "Chave da IA"),
ou defina a variável de ambiente ``ANTHROPIC_API_KEY``, ou rode ``ant auth login``.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any

from . import config, preferencias

# Se o modelo principal recusar um pedido, a própria API tenta de novo
# com um modelo alternativo (refusal fallback do servidor).
BETAS = ["server-side-fallback-2026-07-01"]


class ErroIA(RuntimeError):
    """Erro ao falar com a IA, com uma mensagem para o usuário."""


def ia_configurada() -> bool:
    """Há alguma credencial da Anthropic nesta máquina?"""
    if os.environ.get("ORCAMENTO_SEM_IA"):
        return False
    if preferencias.chave():
        return True
    if os.environ.get("ANTHROPIC_API_KEY") or os.environ.get("ANTHROPIC_AUTH_TOKEN"):
        return True
    if os.environ.get("ANTHROPIC_PROFILE"):
        return True
    pastas = [Path.home() / ".config" / "anthropic"]
    if os.environ.get("APPDATA"):                       # Windows
        pastas.append(Path(os.environ["APPDATA"]) / "Anthropic")
    return any(p.exists() for p in pastas)


def criar_cliente():
    try:
        import anthropic
    except ImportError as erro:
        raise ErroIA("Biblioteca 'anthropic' não instalada. Rode o instalar.bat.") from erro
    salva = preferencias.chave()
    return anthropic.Anthropic(api_key=salva) if salva else anthropic.Anthropic()


def modelo() -> str:
    """Modelo escolhido no aplicativo, ou o padrão do projeto."""
    return preferencias.obter("modelo") or config.MODELO


def esforco_padrao() -> str:
    return preferencias.obter("esforco") or config.ESFORCO


def pedir_json(sistema: str, conteudo: list[dict] | str, esquema: dict[str, Any], *,
               cliente=None, max_tokens: int = 16000, esforco: str | None = None) -> dict:
    """Envia o pedido ao Claude e devolve a resposta já convertida de JSON."""
    import anthropic

    cliente = cliente or criar_cliente()
    try:
        resposta = cliente.beta.messages.create(
            model=modelo(),
            max_tokens=max_tokens,
            system=[{"type": "text", "text": sistema, "cache_control": {"type": "ephemeral"}}],
            messages=[{"role": "user", "content": conteudo}],
            thinking={"type": "adaptive"},
            output_config={
                "effort": esforco or esforco_padrao(),
                "format": {"type": "json_schema", "schema": esquema},
            },
            betas=BETAS,
            fallbacks="default",
        )
    except anthropic.AuthenticationError as erro:
        raise ErroIA("Chave da API inválida. Confira em 'Chave da IA'.") from erro
    except anthropic.PermissionDeniedError as erro:
        raise ErroIA("A credencial não tem permissão para usar este modelo.") from erro
    except anthropic.RateLimitError as erro:
        raise ErroIA("Limite de uso da API atingido. Espere um pouco e tente de novo.") from erro
    except anthropic.BadRequestError as erro:
        raise ErroIA(f"A API recusou o pedido: {erro.message}") from erro
    except anthropic.APIStatusError as erro:
        raise ErroIA(f"Erro na API da Anthropic ({erro.status_code}). Tente de novo.") from erro
    except anthropic.APIConnectionError as erro:
        raise ErroIA("Sem conexão com a API da Anthropic. Confira a internet.") from erro
    except TypeError as erro:  # credencial ausente: o SDK reclama ao montar o cabeçalho
        raise ErroIA("IA não configurada. Clique em 'Chave da IA' e cole a chave.") from erro

    if resposta.stop_reason == "refusal":
        raise ErroIA("A IA se recusou a responder este pedido.")
    if resposta.stop_reason == "max_tokens":
        raise ErroIA("O pedido é grande demais para uma resposta só. Divida em partes.")
    texto = "".join(getattr(b, "text", "") for b in resposta.content if b.type == "text")
    try:
        return json.loads(texto)
    except json.JSONDecodeError as erro:
        raise ErroIA("A IA respondeu num formato inesperado. Tente de novo.") from erro
