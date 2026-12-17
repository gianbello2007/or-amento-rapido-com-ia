import io


from orcamento_ia import historico
from orcamento_ia.arquivos import Base, Produto, Regra, TesteBusca
from orcamento_ia.busca import Indice
from orcamento_ia.manutencao import (
    adicionar_regras,
    avaliar_busca,
    catalogo_do_relatorio,
    comparar_catalogos,
    detectar_colunas,
    importar_planilha_mestre,
    ler_relatorio,
    planilha_mestre,
    regra_de_correcao,
    testes_do_historico as gerar_testes_do_historico,
    validar_regras,
)
from orcamento_ia.montagem import montar_orcamento


def _relatorio_csv() -> bytes:
    return ("Cód. Produto;Descrição;Qtde;Valor Total\n"
            "10;CABO 2,5 PRETO;100;250,00\n"
            "20;DISJUNTOR 20A;5;75,00\n"
            "10;CABO 2,5 PRETO;50;125,00\n"
            "30;PRENSA CABO PG21;200;400,00\n").encode("cp1252")


def test_catalogo_a_partir_do_relatorio():
    tabela = ler_relatorio(_relatorio_csv(), "vendas.csv")
    colunas = detectar_colunas(tabela.colunas)
    assert colunas["codigo"] == "Cód. Produto"
    assert colunas["descricao"] == "Descrição"
    assert colunas["quantidade"] == "Qtde"
    assert colunas["valor_total"] == "Valor Total"
    produtos = catalogo_do_relatorio(tabela, colunas)
    assert [(p.codigo, p.qtd_vendida, p.preco_medio, p.posicao) for p in produtos] == [
        ("30", 200, 2.0, 1), ("10", 150, 2.5, 2), ("20", 5, 15.0, 3)]


def test_relatorio_excel():
    from openpyxl import Workbook

    livro = Workbook()
    livro.active.append(["Relatório de vendas"])          # título antes do cabeçalho
    livro.active.append(["Codigo", "Descricao", "Quantidade"])
    livro.active.append([1, "A", 3])
    livro.active.append([2, "B", 9])
    buffer = io.BytesIO()
    livro.save(buffer)
    tabela = ler_relatorio(buffer.getvalue(), "vendas.xlsx")
    produtos = catalogo_do_relatorio(tabela, detectar_colunas(tabela.colunas))
    assert [p.codigo for p in produtos] == ["2", "1"]


def test_comparar_catalogos_avisa_regra_sem_produto():
    antigo = [Produto("1", "A"), Produto("2", "B")]
    novo = [Produto("1", "A2"), Produto("3", "C")]
    dif = comparar_catalogos(antigo, novo, [Regra("pede B", "2")])
    assert [p.codigo for p in dif.novos] == ["3"]
    assert [p.codigo for p in dif.removidos] == ["2"]
    assert len(dif.descricao_mudou) == 1
    assert dif.regras_sem_produto[0][1] == "2"


def test_validar_regras(base):
    situacoes = {l["Quando o cliente pede"]: l["Situação"] for l in validar_regras(base)}
    assert situacoes["Prensa cabo PG21"] == "OK"
    assert situacoes["Código 9544"].startswith("Pendente")


def test_correcao_vira_regra_e_melhora_a_busca(tmp_path):
    produtos = [Produto("1", "CABO FLEXIVEL 2,5 PRETO", 1), Produto("2", "CABO PP 2X2,5", 2)]
    base = Base(produtos)
    orc = montar_orcamento("10 cabo de chuveiro", base=base, indice=Indice(base), usar_ia=False)
    finais = historico.finais_do_orcamento(orc)
    finais[0].codigo = "2"                                     # vendedor corrigiu
    historico.salvar(orc, finais, "Cliente Teste", pasta=tmp_path)

    correcoes = historico.correcoes(tmp_path)
    assert [(c.pedido, c.codigo_final) for c in correcoes] == [("cabo de chuveiro", "2")]
    regras, n = adicionar_regras([], [regra_de_correcao(correcoes[0], base)])
    assert n == 1 and regras[0].lancar == "2"
    assert adicionar_regras(regras, [regra_de_correcao(correcoes[0], base)])[1] == 0

    nova_base = Base(produtos, regras=regras)
    orc2 = montar_orcamento("10 cabo de chuveiro", base=nova_base, indice=Indice(nova_base),
                            usar_ia=False)
    assert orc2.itens[0].codigo == "2" and orc2.itens[0].confianca == "Alta"

    testes = gerar_testes_do_historico(correcoes, historico.acertos(tmp_path), [])
    assert testes == [TesteBusca("cabo de chuveiro", "2", testes[0].origem)]


def test_avaliar_busca(indice):
    avaliacao = avaliar_busca(indice, [TesteBusca("cabo 2,5 comum", "5767"),
                                       TesteBusca("cabo 2,5 comum", "4504")])
    assert avaliacao.percentual(1) == 50.0
    assert avaliacao.acertos_ate(3) == 2


def test_planilha_mestre_ida_e_volta(base):
    dados = planilha_mestre(base, [TesteBusca("cabo 2,5 comum", "5767")])
    importacao = importar_planilha_mestre(dados)
    assert len(importacao.regras) == len(base.regras)
    assert importacao.regras[8].lancar == "1508"               # número volta como texto
    assert len(importacao.sinonimos) == len(base.sinonimos)
    assert importacao.termos_extra == base.termos_extra
