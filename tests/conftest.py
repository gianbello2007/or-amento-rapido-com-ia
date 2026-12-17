import json
import os
from types import SimpleNamespace

import pytest

os.environ["ORCAMENTO_SEM_IA"] = "1"   # testes nunca chamam a API de verdade

from orcamento_ia.arquivos import carregar_base  # noqa: E402
from orcamento_ia.busca import Indice  # noqa: E402


@pytest.fixture(scope="session")
def base():
    return carregar_base()


@pytest.fixture(scope="session")
def indice(base):
    return Indice(base)


class ClienteFalso:
    """Imita anthropic.Anthropic(): devolve as respostas JSON da fila, em ordem."""

    def __init__(self, *respostas, stop_reason="end_turn"):
        self.respostas = list(respostas)
        self.chamadas = []
        self.stop_reason = stop_reason
        self.beta = SimpleNamespace(messages=SimpleNamespace(create=self._create))

    def _create(self, **kwargs):
        self.chamadas.append(kwargs)
        resposta = self.respostas.pop(0)
        return SimpleNamespace(stop_reason=self.stop_reason,
                               content=[SimpleNamespace(type="text", text=json.dumps(resposta))])


@pytest.fixture
def cliente_falso():
    return ClienteFalso


@pytest.fixture(autouse=True)
def preferencias_isoladas(tmp_path, monkeypatch):
    """Cada teste usa uma pasta de preferências vazia (nunca a do usuário)."""
    monkeypatch.setenv("ORCAMENTO_PREFERENCIAS", str(tmp_path / "preferencias"))
