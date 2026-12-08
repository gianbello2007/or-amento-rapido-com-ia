from orcamento_ia.texto import medidas, normalizar, numero_canonico, separar_tokens, singular


def test_numero_canonico():
    assert numero_canonico("2,50") == "2.5"
    assert numero_canonico("06") == "6"
    assert numero_canonico("10.0") == "10"


def test_normalizar_medidas_e_acentos():
    assert normalizar("Disjuntor 2P 20 A") == "disjuntor 2p 20a"
    assert normalizar("CABO FLEXIVEL 750 V 2,50 PRETO") == "cabo flexivel 750v 2.5 preto"
    assert normalizar("Abraçadeira") == "abracadeira"
    assert "2p+t" in normalizar("TOMADA 2P + T 20A")


def test_tokens_de_dimensoes_e_modelos():
    tokens = separar_tokens(normalizar("ABRACADEIRA NYLON 200X2,5MM"))
    assert {"200mm", "2.5mm"} <= set(tokens)
    assert {"lay5-ec31", "lay5", "ec31"} <= set(separar_tokens(normalizar("LAY5-EC31")))
    assert "2x2.5" in separar_tokens(normalizar("CABO PP 2X2,50"))


def test_medidas():
    assert medidas(normalizar("disjuntor 20A 220V")) == {"a": {"20"}, "v": {"220"}}


def test_singular():
    assert singular("disjuntores") == "disjuntor"
    assert singular("cabos") == "cabo"
    assert singular("2.5mm") == "2.5mm"
