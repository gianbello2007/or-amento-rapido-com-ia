import pytest

from orcamento_ia.arquivos import Base, Produto, Regra, Sinonimo
from orcamento_ia.busca import Indice, codigos_da_regra


@pytest.mark.parametrize("consulta, esperado", [
    ("cabo 2,5 comum", "5767"),
    ("fio 2,5mm azul", "4504"),
    ("disjuntor 2p 20A", "2277"),
    ("disj bipolar 20a", "2277"),
    ("disjunto tripolar 32", "3422"),           # erro de digitação
    ("prensa cabo pg21", "1508"),
    ("cabo pp 3x1,5", "3891"),
    ("LAY5-EC31", "4372"),                     # código do fabricante
    ("enforca gato 200mm", "8833"),            # gíria + medida
    ("contatora 220v 12a", "10272"),
])
def test_primeiro_resultado(indice, consulta, esperado):
    assert indice.buscar(consulta, 3)[0].codigo == esperado


def test_medida_mais_proxima_quando_nao_existe(indice):
    # não existe disjuntor de 15A: o de 16A tem que aparecer primeiro
    assert "16A" in indice.buscar("disjuntor bipolar 15a", 3)[0].descricao


def test_cor_errada_perde_pontos(indice):
    resultados = indice.buscar("cabo 2,5 azul", 50)
    assert resultados[0].codigo == "4504"
    preto = next(r for r in resultados if r.codigo == "5767")
    assert preto.pontos < resultados[0].pontos - 10
    assert any("é preto" in m for m in preto.motivos)


def test_regras(indice):
    achadas = indice.buscar_regras("prensa cabo PG21")
    assert achadas and achadas[0].codigos == ["1508"]
    assert indice.buscar_regras("botão de emergência 2 NF")[0].codigos == ["990", "4330"]


def test_codigos_da_regra():
    validos = {"990", "4330", "0", "2264", "16"}
    assert codigos_da_regra(Regra("x", "990 + 4330 (mesma qtd)"), validos) == ["990", "4330"]
    assert codigos_da_regra(Regra("x", "Código 0"), validos) == ["0"]
    assert codigos_da_regra(Regra("x", "Bipolar 16A", "Ex.: 2P 6A → 2264."), validos) == ["2264"]


def test_sinonimo_novo_melhora_busca():
    produtos = [Produto("1", "ABRAC NYLON 100MM", 1), Produto("2", "CABO NYLON 100MM", 2)]
    sem = Indice(Base(produtos))
    com = Indice(Base(produtos, sinonimos=[Sinonimo("abrac", "abracadeira")]))
    assert com.buscar("abraçadeira nylon")[0].codigo == "1"
    assert com.buscar("abraçadeira nylon")[0].pontos > sem.buscar("abraçadeira nylon")[0].pontos


def test_termos_extra_entram_na_busca():
    produtos = [Produto("1", "HB4-BC31 VD 1NA", 1), Produto("2", "BOTAO PRETO", 2)]
    indice = Indice(Base(produtos, termos_extra={"1": "botao cogumelo verde"}))
    assert indice.buscar("botao cogumelo")[0].codigo == "1"
