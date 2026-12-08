"""Caminhos dos arquivos e configurações do projeto."""

from __future__ import annotations

import os
from pathlib import Path

RAIZ = Path(os.environ.get("ORCAMENTO_RAIZ", Path(__file__).resolve().parent.parent))
DADOS = RAIZ / "dados"
PRIVADO = DADOS / "privado"          # não vai para o GitHub (.gitignore)
HISTORICO = DADOS / "historico"      # orçamentos salvos (não vai para o GitHub)
PLANILHAS = RAIZ / "planilhas"       # planilhas geradas (não vão para o GitHub)

CATALOGO = DADOS / "catalogo_loja.csv"                 # código;descrição (público)
CATALOGO_COMPLETO = PRIVADO / "catalogo_completo.csv"  # + qtd vendida e preço médio
REGRAS = DADOS / "regras_da_loja.csv"
SINONIMOS = DADOS / "sinonimos.csv"
TERMOS_EXTRA = DADOS / "termos_busca.csv"              # apelidos por código
TESTES_BUSCA = DADOS / "testes_busca.csv"              # pedido -> código esperado
INSTRUCOES = RAIZ / "instrucoes_do_projeto.txt"

# Modelo do Claude usado pelos aplicativos. Pode ser trocado pela variável
# de ambiente ORCAMENTO_MODELO.
MODELO = os.environ.get("ORCAMENTO_MODELO", "claude-opus-5-5")
# Esforço de raciocínio: low, medium, high, xhigh ou max.
ESFORCO = os.environ.get("ORCAMENTO_ESFORCO", "medium")

# Quantos candidatos do catálogo a IA recebe para cada item do pedido.
CANDIDATOS_POR_ITEM = int(os.environ.get("ORCAMENTO_CANDIDATOS", "8"))
