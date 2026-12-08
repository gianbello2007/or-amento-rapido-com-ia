"""Aplicativo 1 - Manutenção: melhorar as buscas e as planilhas.

Abas:
1. Testar a busca   - procure como o cliente pediria e veja o que a busca acha;
                       rode os casos de teste e veja a % de acerto.
2. Aprender         - transforma as correções dos orçamentos salvos em regras e testes.
3. Regras           - edita regras_da_loja.csv, com conferência dos códigos.
4. Sinônimos        - edita sinonimos.csv e mostra abreviações sem sinônimo.
5. Catálogo         - gera o catálogo novo a partir do relatório de vendas do sistema.
6. Termos com IA    - a IA escreve apelidos/termos de busca para os produtos.
7. Planilha Excel   - baixa a planilha mestre (tudo junto) e importa de volta.

Para abrir:  streamlit run app_manutencao.py
"""

from __future__ import annotations

from datetime import datetime

import pandas as pd
import streamlit as st

from orcamento_ia import config, historico
from orcamento_ia.arquivos import (
    Regra,
    Sinonimo,
    TesteBusca,
    carregar_base,
    gravar_catalogo,
    gravar_regras,
    gravar_sinonimos,
    gravar_termos_extra,
    gravar_testes,
    ler_testes,
)
from orcamento_ia.busca import Indice
from orcamento_ia.ia import ErroIA, ia_configurada
from orcamento_ia.manutencao import (
    adicionar_regras,
    aprender_com_ia,
    avaliar_busca,
    catalogo_do_relatorio,
    comparar_catalogos,
    detectar_colunas,
    gerar_termos_ia,
    importar_planilha_mestre,
    ler_relatorio,
    planilha_mestre,
    regra_de_correcao,
    sugerir_sinonimos,
    testes_do_historico,
    validar_regras,
)

st.set_page_config(page_title="Manutenção do orçamento", page_icon="🛠️", layout="wide")


def recarregar():
    st.session_state["versao"] = st.session_state.get("versao", 0) + 1


@st.cache_resource(show_spinner="Carregando...")
def carregar(_versao: int):
    base = carregar_base()
    return base, Indice(base)


base, indice = carregar(st.session_state.get("versao", 0))
testes = ler_testes()
tem_ia = ia_configurada()

st.title("🛠️ Manutenção: buscas e planilhas")
st.caption(f"{len(base.produtos)} produtos · {len(base.regras)} regras · {len(base.sinonimos)} "
           f"sinônimos · {len(base.termos_extra)} produtos com termos extras · "
           f"{len(testes)} casos de teste · IA {'ativa' if tem_ia else 'não configurada'}")

abas = st.tabs(["🔎 Testar a busca", "🎓 Aprender com orçamentos", "📌 Regras", "🔤 Sinônimos",
                "📦 Catálogo", "🤖 Termos com IA", "📊 Planilha Excel"])

# --------------------------------------------------------------------------- #
# 1. Testar a busca
# --------------------------------------------------------------------------- #
with abas[0]:
    consulta = st.text_input("Escreva como o cliente pediria", placeholder="ex.: disj 2p 20a")
    if consulta:
        achados = indice.buscar(consulta, 15)
        for r in indice.buscar_regras(consulta):
            st.info(f"📌 Regra ({r.pontos:.0f}): {r.regra.quando} → {r.regra.lancar}. "
                    f"{r.regra.observacao}")
        st.dataframe(pd.DataFrame([{"Nota": r.pontos, "Código": r.codigo, "Descrição": r.descricao,
                                    "Posição vendas": r.produto.posicao,
                                    "Por quê": ", ".join(r.motivos)} for r in achados]),
                     hide_index=True, width="stretch")
        with st.form("novo_teste", clear_on_submit=True):
            st.markdown("**Guardar como caso de teste** (o que o cliente pediu → código certo)")
            codigo_certo = st.text_input("Código certo",
                                         value=achados[0].codigo if achados else "")
            if st.form_submit_button("Guardar caso de teste"):
                if not base.produto(codigo_certo):
                    st.error(f"Código {codigo_certo} não existe no catálogo.")
                else:
                    testes.append(TesteBusca(consulta, codigo_certo, "Manual"))
                    gravar_testes(testes)
                    st.success("Caso de teste guardado.")

    st.divider()
    st.subheader("Precisão da busca")
    if not testes:
        st.write("Ainda não há casos de teste. Guarde alguns acima ou importe do histórico "
                 "na aba **Aprender**.")
    else:
        avaliacao = avaliar_busca(indice, testes)
        c1, c2, c3 = st.columns(3)
        c1.metric("Casos de teste", avaliacao.total)
        c2.metric("Acerto de primeira", f"{avaliacao.percentual(1)}%")
        c3.metric("Entre os 3 primeiros", f"{avaliacao.percentual(3)}%")
        if avaliacao.falhas:
            st.markdown("**Onde a busca erra** (melhore com sinônimos, termos de busca ou regras):")
            st.dataframe(pd.DataFrame([{
                "Pedido": r.teste.pedido, "Esperado": r.teste.codigo_esperado,
                "Descrição esperada": (base.produto(r.teste.codigo_esperado).descricao
                                       if base.produto(r.teste.codigo_esperado) else "?"),
                "Posição": r.posicao or "fora do top 10",
                "Busca achou": f"{r.primeiro_codigo} {r.primeira_descricao}",
            } for r in avaliacao.falhas]), hide_index=True, width="stretch")

# --------------------------------------------------------------------------- #
# 2. Aprender com os orçamentos salvos
# --------------------------------------------------------------------------- #
with abas[1]:
    salvos = historico.listar()
    correcoes = historico.correcoes()
    st.write(f"{len(salvos)} orçamentos salvos · {len(correcoes)} correções do vendedor.")
    if not correcoes:
        st.info("Nenhuma correção ainda. No app de orçamento, corrija os códigos errados na "
                "tabela e clique em **Salvar no histórico**.")
    else:
        regras_existentes = {(r.quando.lower(), r.lancar) for r in base.regras}
        tabela = pd.DataFrame([{
            "Usar": (c.pedido.lower(), c.codigo_final) not in regras_existentes,
            "Quando o cliente pede": c.pedido,
            "IA sugeriu": c.codigo_proposto,
            "Lançar": c.codigo_final,
            "Descrição": base.produto(c.codigo_final).descricao if base.produto(c.codigo_final) else c.descricao_final,
            "Data": c.data[:10],
        } for c in correcoes])
        editada = st.data_editor(tabela, hide_index=True, width="stretch",
                                 disabled=["IA sugeriu", "Descrição", "Data"], key="correcoes")
        escolhidas = [c for c, usar in zip(correcoes, editada["Usar"]) if usar]
        for c, (_, linha) in zip(correcoes, editada.iterrows()):
            c.pedido = linha["Quando o cliente pede"]
            c.codigo_final = str(linha["Lançar"])

        col1, col2, col3 = st.columns(3)
        if col1.button(f"Virar regras ({len(escolhidas)})", disabled=not escolhidas):
            novas = [regra_de_correcao(c, base) for c in escolhidas]
            regras, n = adicionar_regras(base.regras, novas)
            gravar_regras(regras)
            recarregar()
            st.success(f"{n} regras novas em regras_da_loja.csv.")
        if col2.button("Virar casos de teste"):
            novos = testes_do_historico(correcoes, historico.acertos(), testes)
            gravar_testes(testes + novos)
            st.success(f"{len(novos)} casos de teste novos.")
        if col3.button("Pedir à IA regras gerais 🤖", disabled=not (tem_ia and escolhidas)):
            try:
                with st.spinner("A IA está analisando as correções..."):
                    st.session_state["sugestao_ia"] = aprender_com_ia(escolhidas, base)
            except ErroIA as erro:
                st.error(str(erro))

        sugestao = st.session_state.get("sugestao_ia")
        if sugestao:
            novas_regras, novos_sinonimos = sugestao
            st.markdown("**Sugestões da IA** (edite e marque o que vale):")
            tab_r = st.data_editor(pd.DataFrame([{
                "Usar": True, "Quando o cliente pede": r.quando, "Lançar": r.lancar,
                "Regra / observação": r.observacao, "Vem de": r.origem} for r in novas_regras]),
                hide_index=True, width="stretch", key="sug_regras")
            tab_s = st.data_editor(pd.DataFrame([{
                "Usar": True, "termo": s.termo, "significa": s.significa,
                "observacao": s.observacao} for s in novos_sinonimos]),
                hide_index=True, width="stretch", key="sug_sinonimos")
            if st.button("Salvar sugestões marcadas"):
                regras_ok = [Regra(l["Quando o cliente pede"], str(l["Lançar"]),
                                   l["Regra / observação"], l["Vem de"])
                             for _, l in tab_r.iterrows() if l.get("Usar")]
                sin_ok = [Sinonimo(l["termo"], l["significa"], l["observacao"])
                          for _, l in tab_s.iterrows() if l.get("Usar")]
                regras, n = adicionar_regras(base.regras, regras_ok)
                gravar_regras(regras)
                gravar_sinonimos(base.sinonimos + sin_ok)
                st.session_state.pop("sugestao_ia")
                recarregar()
                st.success(f"{n} regras e {len(sin_ok)} sinônimos salvos.")

# --------------------------------------------------------------------------- #
# 3. Regras
# --------------------------------------------------------------------------- #
with abas[2]:
    st.caption("As regras valem mais que o catálogo. Use '?' no fim para marcar uma regra "
               "pendente. Depois de salvar, atualize o arquivo no Projeto do Claude também.")
    validacao = pd.DataFrame(validar_regras(base))
    problemas = validacao[~validacao["Situação"].str.startswith("OK")] if not validacao.empty else validacao
    if not problemas.empty:
        st.warning(f"{len(problemas)} regras precisam de atenção.")
        st.dataframe(problemas[["Quando o cliente pede", "Lançar", "Situação"]],
                     hide_index=True, width="stretch")
    editada = st.data_editor(
        validacao if not validacao.empty else pd.DataFrame(
            columns=["Quando o cliente pede", "Lançar", "Regra / observação", "Vem de",
                     "Códigos", "Produtos", "Situação"]),
        num_rows="dynamic", hide_index=True, width="stretch", key="regras",
        disabled=["Códigos", "Produtos", "Situação"])
    if st.button("Salvar regras", type="primary"):
        regras = [Regra(str(l["Quando o cliente pede"] or "").strip(), str(l["Lançar"] or "").strip(),
                        str(l["Regra / observação"] or "").strip(), str(l["Vem de"] or "").strip()
                        or f"Você ({datetime.now():%d/%m})")
                  for _, l in editada.iterrows() if str(l["Quando o cliente pede"] or "").strip()
                  and str(l["Quando o cliente pede"]) != "nan"]
        gravar_regras(regras)
        recarregar()
        st.success(f"{len(regras)} regras salvas em {config.REGRAS.name}.")

# --------------------------------------------------------------------------- #
# 4. Sinônimos
# --------------------------------------------------------------------------- #
with abas[3]:
    st.caption("Cada termo ganha o significado padrão na busca: 'disj' também procura "
               "'disjuntor', 'enforca gato' vira 'abraçadeira nylon'.")
    editada = st.data_editor(
        pd.DataFrame([{"termo": s.termo, "significa": s.significa, "observacao": s.observacao}
                      for s in base.sinonimos] or [{"termo": "", "significa": "", "observacao": ""}]),
        num_rows="dynamic", hide_index=True, width="stretch", key="sinonimos")
    if st.button("Salvar sinônimos", type="primary"):
        lista = [Sinonimo(str(l["termo"]).strip(), str(l["significa"]).strip(),
                          str(l["observacao"] or "").strip())
                 for _, l in editada.iterrows()
                 if str(l["termo"] or "").strip() and str(l["significa"] or "").strip()
                 and str(l["termo"]) != "nan"]
        gravar_sinonimos(lista)
        recarregar()
        st.success(f"{len(lista)} sinônimos salvos.")

    st.subheader("Abreviações do catálogo sem sinônimo")
    sugestoes = sugerir_sinonimos(base)
    if sugestoes:
        tab = st.data_editor(pd.DataFrame([{
            "Usar": False, "termo": s["termo"], "significa": s["significa"],
            "vezes": s["vezes"], "exemplos": s["exemplos"]} for s in sugestoes]),
            hide_index=True, width="stretch", disabled=["vezes", "exemplos"],
            key="sug_sin")
        if st.button("Adicionar as marcadas"):
            novos = [Sinonimo(l["termo"], l["significa"], "Sugerido pelo catálogo")
                     for _, l in tab.iterrows() if l["Usar"] and str(l["significa"]).strip()]
            gravar_sinonimos(base.sinonimos + novos)
            recarregar()
            st.success(f"{len(novos)} sinônimos adicionados.")

# --------------------------------------------------------------------------- #
# 5. Catálogo
# --------------------------------------------------------------------------- #
with abas[4]:
    st.caption("Puxe o relatório de vendas do sistema (Excel ou CSV), a cada 3 ou 6 meses. "
               "O catálogo é refeito do mais vendido para o menos vendido. A versão com "
               "quantidade e preço fica só em dados/privado/ (não vai para o GitHub).")
    relatorio = st.file_uploader("Relatório de vendas", type=["xlsx", "xls", "csv", "txt"])
    if relatorio:
        try:
            tabela = ler_relatorio(relatorio.getvalue(), relatorio.name)
        except Exception as erro:  # noqa: BLE001 - mostra qualquer falha de leitura
            st.error(f"Não consegui ler o relatório: {erro}")
            st.stop()
        st.dataframe(tabela.head(10), width="stretch")
        palpite = detectar_colunas(list(tabela.columns))
        opcoes = ["(nenhuma)"] + list(tabela.columns)
        cols = st.columns(5)
        rotulos = {"codigo": "Código", "descricao": "Descrição", "quantidade": "Quantidade",
                   "valor_total": "Valor total", "preco": "Preço unitário"}
        escolha = {}
        for col, (campo, rotulo) in zip(cols, rotulos.items()):
            atual = palpite.get(campo)
            escolha[campo] = col.selectbox(rotulo, opcoes,
                                           index=opcoes.index(atual) if atual in opcoes else 0)
            if escolha[campo] == "(nenhuma)":
                escolha[campo] = None
        try:
            novo = catalogo_do_relatorio(tabela, escolha)
        except ValueError as erro:
            st.warning(str(erro))
            st.stop()
        dif = comparar_catalogos(base.produtos, novo, base.regras)
        c1, c2, c3, c4 = st.columns(4)
        c1.metric("Produtos no novo", len(novo))
        c2.metric("Novos", len(dif.novos))
        c3.metric("Saíram", len(dif.removidos))
        c4.metric("Descrição mudou", len(dif.descricao_mudou))
        if dif.regras_sem_produto:
            st.error("Regras que citam produtos que saíram do catálogo: " + "; ".join(
                f"{r.quando} ({c})" for r, c in dif.regras_sem_produto))
        with st.expander("Ver detalhes"):
            st.markdown("**Mais vendidos no novo catálogo**")
            st.dataframe(pd.DataFrame([vars(p) for p in novo[:30]]), hide_index=True)
            if dif.novos:
                st.markdown("**Novos**")
                st.dataframe(pd.DataFrame([vars(p) for p in dif.novos]), hide_index=True)
            if dif.removidos:
                st.markdown("**Saíram**")
                st.dataframe(pd.DataFrame([vars(p) for p in dif.removidos]), hide_index=True)
        manter = st.checkbox("Manter no fim os produtos que não venderam neste período", value=True)
        if st.button("Salvar catálogo novo", type="primary"):
            final = list(novo)
            if manter:
                for p in dif.removidos:
                    p.qtd_vendida, p.posicao = 0, len(final) + 1
                    final.append(p)
            gravar_catalogo(final)
            recarregar()
            st.success(f"Catálogo salvo: {len(final)} produtos. Atualize o catalogo_loja.csv "
                       "no Projeto do Claude também.")

# --------------------------------------------------------------------------- #
# 6. Termos de busca com IA
# --------------------------------------------------------------------------- #
with abas[5]:
    st.caption("A IA escreve como os clientes costumam pedir cada produto (apelidos, nome "
               "popular, tipo do produto quando a descrição só tem o modelo). A busca passa a "
               "achar esses termos. Revise antes de salvar.")
    if not tem_ia:
        st.info("IA não configurada. Rode `ant auth login` ou defina `ANTHROPIC_API_KEY`.")
    sem_termos = [p for p in base.produtos if p.codigo not in base.termos_extra and p.codigo != "0"]
    quantos = st.number_input("Quantos produtos (dos mais vendidos sem termos)", 10,
                              max(10, len(sem_termos)), min(200, max(10, len(sem_termos))), step=10)
    if st.button("Gerar termos 🤖", disabled=not tem_ia or not sem_termos):
        barra = st.progress(0.0)
        try:
            novos = gerar_termos_ia(sem_termos[:quantos],
                                    progresso=lambda feito, total: barra.progress(feito / total))
            barra.progress(1.0)
            st.session_state["termos_novos"] = novos
        except ErroIA as erro:
            st.error(str(erro))
    novos = st.session_state.get("termos_novos")
    if novos:
        tab = st.data_editor(pd.DataFrame([{
            "Usar": True, "codigo": c,
            "descricao": base.produto(c).descricao if base.produto(c) else "",
            "termos_de_busca": t} for c, t in novos.items()]),
            hide_index=True, width="stretch", disabled=["codigo", "descricao"],
            key="termos_tab")
        if st.button("Salvar termos marcados", type="primary"):
            termos = dict(base.termos_extra)
            termos.update({str(l["codigo"]): l["termos_de_busca"]
                           for _, l in tab.iterrows() if l["Usar"] and l["termos_de_busca"]})
            gravar_termos_extra(termos)
            st.session_state.pop("termos_novos")
            recarregar()
            st.success(f"{len(termos)} produtos com termos de busca.")
    if base.termos_extra:
        with st.expander(f"Termos já salvos ({len(base.termos_extra)})"):
            st.dataframe(pd.DataFrame([{"codigo": c, "descricao": base.produto(c).descricao
                                        if base.produto(c) else "?", "termos": t}
                                       for c, t in base.termos_extra.items()]), hide_index=True)

# --------------------------------------------------------------------------- #
# 7. Planilha Excel
# --------------------------------------------------------------------------- #
with abas[6]:
    st.markdown(
        "A **planilha mestre** junta tudo em abas com filtro: catálogo (com categoria, medidas, "
        "cor e as palavras que a busca entende), regras conferidas, sinônimos, resultado dos "
        "testes e pendências.\n\nVocê pode editar no Excel a aba **Regras**, a aba "
        "**Sinônimos** e a coluna **Termos de busca** do catálogo, e importar de volta aqui.")
    if st.button("Gerar planilha mestre"):
        with st.spinner("Gerando..."):
            st.session_state["planilha"] = planilha_mestre(base, testes)
    if st.session_state.get("planilha"):
        st.download_button("⬇️ Baixar planilha mestre", st.session_state["planilha"],
                           file_name=f"base_orcamentos_{datetime.now():%Y-%m-%d}.xlsx",
                           mime="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    st.divider()
    enviada = st.file_uploader("Importar planilha mestre editada", type=["xlsx"])
    if enviada:
        importacao = importar_planilha_mestre(enviada.getvalue())
        partes = []
        if importacao.regras is not None:
            partes.append(f"{len(importacao.regras)} regras")
        if importacao.sinonimos is not None:
            partes.append(f"{len(importacao.sinonimos)} sinônimos")
        if importacao.termos_extra is not None:
            partes.append(f"{len(importacao.termos_extra)} produtos com termos de busca")
        st.write("Encontrei: " + ", ".join(partes))
        if st.button("Substituir pelos dados da planilha", type="primary"):
            if importacao.regras is not None:
                gravar_regras(importacao.regras)
            if importacao.sinonimos is not None:
                gravar_sinonimos(importacao.sinonimos)
            if importacao.termos_extra is not None:
                gravar_termos_extra(importacao.termos_extra)
            recarregar()
            st.success("Dados importados.")
