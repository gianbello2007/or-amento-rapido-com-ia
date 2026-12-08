from orcamento_ia.montagem import escolher_ia, extrair_itens_texto, montar_orcamento


def test_leitor_de_texto_simples():
    itens = extrair_itens_texto("""Bom dia!
- 10 disjuntor 2p 20A
100m de cabo 2,5 azul
cabo 2,5 preto - 50 metros
3x prensa cabo PG21
tomada 20A branca (6)
interruptor simples 5x
2 cx de cabo pp 3x1,5
2 caixa 4x2
fita isolante
Obrigado""")
    lidos = [(i.pedido, i.quantidade, i.unidade) for i in itens]
    assert lidos == [
        ("disjuntor 2p 20A", 10, ""),
        ("cabo 2,5 azul", 100, "m"),
        ("cabo 2,5 preto", 50, "m"),
        ("prensa cabo PG21", 3, ""),
        ("tomada 20A branca", 6, ""),
        ("interruptor simples", 5, ""),
        ("cabo pp 3x1,5", 2, "cx"),
        ("caixa 4x2", 2, ""),
        ("fita isolante", 1, ""),
    ]
    assert itens[-1].observacao == "Quantidade não informada"


def test_montar_sem_ia(base, indice):
    orc = montar_orcamento("10 disjuntor 2p 20A\n3 prensa cabo PG21\n2 botão emergência 2NF",
                           base=base, indice=indice, usar_ia=False)
    codigos = [(i.codigo, i.quantidade) for i in orc.itens]
    assert codigos == [("2277", 10), ("1508", 3), ("990", 2), ("4330", 2)]
    assert orc.itens[1].confianca == "Alta"          # veio de regra
    assert orc.para_digitar() == "2277;10\n1508;3\n990;2\n4330;2"
    assert not orc.usou_ia


def test_montar_com_ia_valida_codigos(base, indice, cliente_falso):
    leitura = {"itens": [
        {"pedido": "disjuntor 2P 20A", "quantidade": 10, "unidade": "pç",
         "buscas": ["disjuntor bipolar 20A"], "observacao": ""},
        {"pedido": "cabo 2,5 azul", "quantidade": 100, "unidade": "m",
         "buscas": ["cabo flexivel 2,5mm azul"], "observacao": ""},
        {"pedido": "parafuso dourado", "quantidade": 4, "unidade": "",
         "buscas": ["parafuso dourado"], "observacao": ""},
    ], "observacoes_gerais": ""}
    escolha = {"itens": [
        {"indice": 1, "codigo": "2277", "quantidade": 10, "unidade": "pç", "confianca": "Alta",
         "conferir": ""},
        {"indice": 2, "codigo": "4504", "quantidade": 100, "unidade": "m", "confianca": "Alta",
         "conferir": ""},
        {"indice": 3, "codigo": "999999", "quantidade": 4, "unidade": "", "confianca": "Alta",
         "conferir": ""},                       # código inventado: tem que ser barrado
    ], "perguntas": ["Qual o tamanho do parafuso?"], "sugestoes": []}
    cliente = cliente_falso(leitura, escolha)
    orc = montar_orcamento("pedido", base=base, indice=indice, cliente=cliente)

    assert orc.usou_ia
    assert [i.codigo for i in orc.itens] == ["2277", "4504", ""]
    assert orc.itens[2].confianca == "Não achei"
    assert "não existe no catálogo" in orc.itens[2].conferir
    assert orc.perguntas == ["Qual o tamanho do parafuso?"]
    # o pedido de escolha leva os candidatos e as regras da loja
    pedido_escolha = cliente.chamadas[1]
    assert "2277 | MINI DISJUNTOR BIPOLAR 20A" in pedido_escolha["messages"][0]["content"]
    assert "REGRAS DA LOJA" in pedido_escolha["system"][0]["text"]
    assert pedido_escolha["output_config"]["format"]["type"] == "json_schema"


def test_item_esquecido_pela_ia_entra_pela_busca(base, indice, cliente_falso):
    from orcamento_ia.montagem import ItemPedido

    itens = [ItemPedido("prensa cabo PG21", 3, "", ["prensa cabo PG21"])]
    cliente = cliente_falso({"itens": [], "perguntas": [], "sugestoes": []})
    saida, _, _ = escolher_ia(itens, base, indice, cliente)
    assert saida[0].codigo == "1508"
    assert saida[0].confianca == "Conferir"


def test_erro_da_ia_cai_para_busca_local(base, indice, cliente_falso):
    cliente = cliente_falso({"itens": []}, stop_reason="refusal")
    orc = montar_orcamento("3 prensa cabo PG21", base=base, indice=indice, cliente=cliente)
    assert not orc.usou_ia
    assert orc.itens[0].codigo == "1508"
    assert any("recusou" in a for a in orc.avisos)
