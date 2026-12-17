from orcamento_ia import ia, preferencias


def test_chave_salva_e_lida(monkeypatch):
    assert preferencias.chave() == ""
    preferencias.salvar_chave("  sk-ant-api03-teste  ")
    assert preferencias.chave() == "sk-ant-api03-teste"
    assert "sk-ant" not in str(preferencias.pasta()) and preferencias.pasta().exists()
    preferencias.salvar_chave("")
    assert preferencias.chave() == ""


def test_modelo_e_esforco_escolhidos():
    assert ia.modelo() == "claude-opus-5-5"
    preferencias.definir("modelo", "claude-sonnet-5-5")
    preferencias.definir("esforco", "high")
    assert ia.modelo() == "claude-sonnet-5-5"
    assert ia.esforco_padrao() == "high"


def test_ia_configurada_pela_chave_salva(monkeypatch):
    monkeypatch.delenv("ORCAMENTO_SEM_IA", raising=False)
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    monkeypatch.delenv("ANTHROPIC_AUTH_TOKEN", raising=False)
    monkeypatch.delenv("ANTHROPIC_PROFILE", raising=False)
    monkeypatch.setenv("HOME", str(preferencias.pasta().parent))
    assert not ia.ia_configurada()
    preferencias.salvar_chave("sk-ant-api03-teste")
    assert ia.ia_configurada()
