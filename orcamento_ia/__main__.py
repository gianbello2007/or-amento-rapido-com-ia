"""Linha de comando (para quem prefere o terminal ou quer automatizar).

    python -m orcamento_ia montar pedido.txt foto.jpg --excel orcamento.xlsx
    python -m orcamento_ia montar --texto "10 disjuntor 2p 20a"
    python -m orcamento_ia buscar "disj 2p 20a"
    python -m orcamento_ia testar
    python -m orcamento_ia planilha planilhas/base_orcamentos.xlsx
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from . import config
from .arquivos import carregar_base, ler_testes
from .busca import Indice


def _montar(args) -> int:
    from .exportar import excel_orcamento, texto_orcamento
    from .leitura import ler_arquivo
    from .montagem import montar_orcamento

    texto = args.texto or ""
    anexos = []
    for caminho in args.arquivos:
        anexo = ler_arquivo(caminho)
        if anexo.tipo == "texto" and Path(caminho).suffix.lower() == ".txt":
            texto += "\n" + anexo.texto
        else:
            anexos.append(anexo)
    if not texto.strip() and not anexos:
        texto = sys.stdin.read()
    orcamento = montar_orcamento(texto, anexos, usar_ia=False if args.sem_ia else None,
                                 progresso=lambda m: print(f"... {m}", file=sys.stderr))
    for aviso in orcamento.avisos:
        print(f"AVISO: {aviso}", file=sys.stderr)
    print(texto_orcamento(orcamento))
    if args.excel:
        excel_orcamento(orcamento, args.excel)
        print(f"\nExcel salvo em {args.excel}", file=sys.stderr)
    return 0


def _buscar(args) -> int:
    indice = Indice(carregar_base())
    for r in indice.buscar_regras(args.consulta):
        print(f"REGRA ({r.pontos:.0f}): {r.regra.quando} -> {r.regra.lancar}  {r.regra.observacao}")
    for r in indice.buscar(args.consulta, args.limite):
        motivos = f"  [{', '.join(r.motivos)}]" if r.motivos else ""
        print(f"{r.pontos:5.1f}  {r.codigo:>6}  {r.descricao}{motivos}")
    return 0


def _testar(args) -> int:
    from .manutencao import avaliar_busca

    testes = ler_testes()
    if not testes:
        print(f"Sem casos de teste em {config.TESTES_BUSCA}.")
        return 1
    avaliacao = avaliar_busca(Indice(carregar_base()), testes)
    print(f"{avaliacao.total} casos | acerto de primeira: {avaliacao.percentual(1)}% | "
          f"entre os 3 primeiros: {avaliacao.percentual(3)}%")
    for r in avaliacao.falhas:
        print(f"- '{r.teste.pedido}': esperado {r.teste.codigo_esperado}, posição "
              f"{r.posicao or 'fora do top 10'}; achou {r.primeiro_codigo} {r.primeira_descricao}")
    return 0


def _planilha(args) -> int:
    from .manutencao import planilha_mestre

    destino = Path(args.destino)
    planilha_mestre(carregar_base(), ler_testes(), destino)
    print(f"Planilha salva em {destino}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="python -m orcamento_ia", description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="comando", required=True)

    p = sub.add_parser("montar", help="monta um orçamento")
    p.add_argument("arquivos", nargs="*", help="pedido em .txt, fotos, PDF ou planilha")
    p.add_argument("--texto", help="pedido digitado direto")
    p.add_argument("--excel", help="salvar o orçamento neste arquivo .xlsx")
    p.add_argument("--sem-ia", action="store_true", help="usar só a busca local")
    p.set_defaults(func=_montar)

    p = sub.add_parser("buscar", help="procura um produto no catálogo")
    p.add_argument("consulta")
    p.add_argument("--limite", type=int, default=10)
    p.set_defaults(func=_buscar)

    p = sub.add_parser("testar", help="mede a precisão da busca com os casos de teste")
    p.set_defaults(func=_testar)

    p = sub.add_parser("planilha", help="gera a planilha mestre em Excel")
    p.add_argument("destino", nargs="?", default=str(config.PLANILHAS / "base_orcamentos.xlsx"))
    p.set_defaults(func=_planilha)

    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
