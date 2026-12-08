"""Aplicativo 2 - Montar orçamento.

Cole o pedido do cliente (texto) e/ou envie fotos, prints, PDF ou planilha.
O aplicativo devolve a tabela com código, quantidade e confiança, a lista
"código;quantidade" para digitar no sistema e o Excel do orçamento.

Para abrir:  streamlit run app_orcamento.py
"""

from __future__ import annotations

import pandas as pd
import streamlit as st

from orcamento_ia import config, historico
from orcamento_ia.arquivos import carregar_base
from orcamento_ia.busca import Indice
from orcamento_ia.exportar import excel_orcamento, texto_orcamento
from orcamento_ia.historico import ItemFinal
from orcamento_ia.ia import ia_configurada
from orcamento_ia.leitura import ArquivoNaoSuportado, ler_anexo
from orcamento_ia.montagem import (
    CONFIANCAS,
    ItemOrcamento,
    Orcamento,
    formatar_quantidade,
    montar_orcamento,
)

st.set_page_config(page_title="Montar orçamento", page_icon="⚡", layout="wide")

ICONES = {"Alta": "🟢 Alta", "Média": "🟡 Média", "Conferir": "🟠 Conferir", "Não achei": "🔴 Não achei"}


def _assinatura() -> tuple:
    arquivos = [config.CATALOGO, config.CATALOGO_COMPLETO, config.REGRAS, config.SINONIMOS,
                config.TERMOS_EXTRA]
    return tuple(a.stat().st_mtime if a.exists() else 0 for a in arquivos)


@st.cache_resource(show_spinner="Carregando catálogo e regras...")
def carregar(_assinatura: tuple):
    base = carregar_base()
    return base, Indice(base)


base, indice = carregar(_assinatura())

# --------------------------------------------------------------------------- #
# Barra lateral
# --------------------------------------------------------------------------- #
with st.sidebar:
    st.header("⚡ Orçamento rápido")
    st.caption(f"{len(base.produtos)} produtos · {len(base.regras)} regras · "
               f"{len(base.sinonimos)} sinônimos")
    if not base.tem_precos:
        st.caption("Sem preços (catálogo público). Coloque o completo em dados/privado/.")
    tem_ia = ia_configurada()
    usar_ia = st.toggle("Usar IA (lê fotos e escolhe melhor)", value=tem_ia, disabled=not tem_ia)
    if not tem_ia:
        st.info("IA não configurada: funciona só com texto e a busca local.\n\n"
                "Para ativar: rode `ant auth login` ou defina `ANTHROPIC_API_KEY`.")
    else:
        st.caption(f"Modelo: {config.MODELO}")
    st.divider()
    st.markdown("**Procurar no catálogo**")
    consulta = st.text_input("Produto", placeholder="ex.: disjuntor bipolar 20A",
                             label_visibility="collapsed")
    if consulta:
        achados = indice.buscar(consulta, 15)
        if achados:
            st.dataframe(pd.DataFrame([{"Código": r.codigo, "Descrição": r.descricao,
                                        "Nota": r.pontos} for r in achados]),
                         hide_index=True, width="stretch")
        else:
            st.write("Nada encontrado.")
        for r in indice.buscar_regras(consulta):
            st.caption(f"📌 Regra: {r.regra.quando} → {r.regra.lancar}. {r.regra.observacao}")

# --------------------------------------------------------------------------- #
# Entrada do pedido
# --------------------------------------------------------------------------- #
st.title("Montar orçamento")
col_texto, col_arquivos = st.columns([3, 2])
with col_texto:
    texto = st.text_area("Pedido do cliente", height=240,
                         placeholder="Cole aqui o pedido (WhatsApp, e-mail...).\n"
                                     "Ex.:\n10 disjuntor 2P 20A\n100m cabo 2,5 azul\n3 prensa cabo PG21")
with col_arquivos:
    arquivos = st.file_uploader(
        "Fotos, prints, PDF ou planilha do pedido", accept_multiple_files=True,
        type=["jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "pdf",
              "xlsx", "xls", "csv", "txt"])
    nome_cliente = st.text_input("Cliente (opcional, só para o histórico)")

if st.button("Montar orçamento", type="primary", width="stretch"):
    anexos = []
    for arquivo in arquivos or []:
        try:
            anexos.append(ler_anexo(arquivo.name, arquivo.getvalue()))
        except ArquivoNaoSuportado as erro:
            st.error(str(erro))
    if not texto.strip() and not anexos:
        st.warning("Cole o pedido ou envie um arquivo.")
    else:
        with st.status("Montando o orçamento...", expanded=False) as status:
            orcamento = montar_orcamento(texto, anexos, base=base, indice=indice, usar_ia=usar_ia,
                                         progresso=lambda msg: status.update(label=msg))
            status.update(label="Orçamento montado", state="complete")
        st.session_state["orcamento"] = orcamento
        st.session_state.pop("tabela", None)
        st.session_state.pop("salvo", None)

orcamento: Orcamento | None = st.session_state.get("orcamento")
if not orcamento:
    st.stop()

# --------------------------------------------------------------------------- #
# Resultado
# --------------------------------------------------------------------------- #
for aviso in orcamento.avisos:
    st.warning(aviso)

contagem = {c: sum(1 for i in orcamento.itens if i.confianca == c) for c in CONFIANCAS}
colunas = st.columns(5)
colunas[0].metric("Itens", len(orcamento.itens))
for col, c in zip(colunas[1:], CONFIANCAS):
    col.metric(ICONES[c], contagem[c])

st.subheader("Itens")
st.caption("Corrija o código ou a quantidade direto na tabela. Ao salvar, as correções "
           "vão para o histórico e o app de manutenção aprende com elas.")

tabela = pd.DataFrame([{
    "Pedido do cliente": i.pedido,
    "Qtd": i.quantidade,
    "Un": i.unidade,
    "Código": i.codigo,
    "Descrição no sistema": i.descricao,
    "Confiança": ICONES.get(i.confianca, i.confianca),
    "O que conferir": i.conferir,
    "Sugerido": i.codigo,
} for i in orcamento.itens])

editada = st.data_editor(
    tabela, key="tabela", hide_index=True, width="stretch", num_rows="dynamic",
    column_order=["Pedido do cliente", "Qtd", "Un", "Código", "Descrição no sistema",
                  "Confiança", "O que conferir"],
    disabled=["Descrição no sistema", "Confiança"],
    column_config={
        "Qtd": st.column_config.NumberColumn(min_value=0, step=1, width="small"),
        "Un": st.column_config.TextColumn(width="small"),
        "Código": st.column_config.TextColumn(width="small"),
        "Pedido do cliente": st.column_config.TextColumn(width="medium"),
        "O que conferir": st.column_config.TextColumn(width="large"),
    },
)

# Recalcula a descrição dos códigos editados e monta a lista final.
def _texto(valor) -> str:
    """Valor de uma célula da tabela como texto ('' para célula vazia)."""
    if valor is None or (not isinstance(valor, str) and pd.isna(valor)):
        return ""
    texto = str(valor).strip()
    return texto[:-2] if texto.endswith(".0") and texto[:-2].isdigit() else texto


finais: list[ItemFinal] = []
problemas = []
linhas_final = []
for _, linha in editada.iterrows():
    pedido = _texto(linha.get("Pedido do cliente"))
    codigo = _texto(linha.get("Código"))
    try:
        quantidade = float(_texto(linha.get("Qtd")).replace(",", ".") or 0)
    except ValueError:
        quantidade = 0
    if not pedido and not codigo:
        continue                                   # linha nova deixada em branco
    produto = base.produto(codigo) if codigo else None
    if codigo and not produto:
        problemas.append(f"Código {codigo} não existe no catálogo ({pedido}).")
    confianca = _texto(linha.get("Confiança")).split(" ", 1)[-1]
    finais.append(ItemFinal(pedido, quantidade, codigo, produto.descricao if produto else "",
                            _texto(linha.get("Sugerido")), confianca))
    if codigo:
        linhas_final.append((codigo, quantidade, produto))

for problema in problemas:
    st.error(problema)

mudados = [f for f in finais if f.codigo != f.codigo_proposto]
if mudados:
    st.info("Códigos alterados: " + "; ".join(
        f"{f.pedido}: {f.codigo_proposto or '—'} → {f.codigo or '—'} {f.descricao}" for f in mudados))

col_digitar, col_extra = st.columns([1, 2])
with col_digitar:
    st.subheader("Para digitar no sistema")
    st.code("\n".join(f"{c};{formatar_quantidade(q)}" for c, q, _ in linhas_final) or "(vazio)",
            language=None)
    precos = [(q * p.preco_medio) for _, q, p in linhas_final if p and p.preco_medio]
    if precos:
        st.metric("Total estimado (preço médio)", f"R$ {sum(precos):,.2f}"
                  .replace(",", "X").replace(".", ",").replace("X", "."))
with col_extra:
    if orcamento.perguntas:
        st.subheader("Perguntar ao cliente")
        for p in orcamento.perguntas:
            st.markdown(f"- {p}")
    if orcamento.sugestoes:
        st.subheader("Sugestões (não lançadas)")
        for s in orcamento.sugestoes:
            st.markdown(f"- {s}")

# O orçamento exportado já com as correções do vendedor.
final = Orcamento.de_dict(orcamento.como_dict())
por_pedido = {i.pedido: i for i in orcamento.itens}
final.itens = []
for f in finais:
    original = por_pedido.get(f.pedido)
    produto = base.produto(f.codigo) if f.codigo else None
    corrigido = f.codigo != f.codigo_proposto
    final.itens.append(ItemOrcamento(
        pedido=f.pedido, quantidade=f.quantidade, unidade=original.unidade if original else "",
        codigo=f.codigo, descricao=produto.descricao if produto else "",
        confianca="Alta" if corrigido else f.confianca_proposta,
        conferir="Corrigido pelo vendedor" if corrigido else (original.conferir if original else ""),
        preco_medio=produto.preco_medio if produto else None,
    ))

st.divider()
b1, b2, b3 = st.columns(3)
b1.download_button("⬇️ Baixar Excel", excel_orcamento(final), file_name="orcamento.xlsx",
                   mime="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                   width="stretch")
b2.download_button("⬇️ Baixar texto", texto_orcamento(final), file_name="orcamento.txt",
                   width="stretch")
if b3.button("💾 Salvar no histórico (a IA aprende)", width="stretch",
             disabled=bool(problemas)):
    caminho = historico.salvar(orcamento, finais, nome_cliente)
    st.session_state["salvo"] = caminho.name
if st.session_state.get("salvo"):
    st.success(f"Salvo em dados/historico/{st.session_state['salvo']}. "
               "Abra o app de manutenção para transformar as correções em regras.")
