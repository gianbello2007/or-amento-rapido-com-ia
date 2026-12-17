"""Aplicativo 1 - Manutenção: melhorar as buscas e as planilhas
(janela do Windows, funciona em 32 e 64 bits).

Abas:
1. Testar a busca   - procure como o cliente pediria; guarde casos de teste e veja a % de acerto.
2. Aprender         - as correções dos orçamentos salvos viram regras e casos de teste.
3. Regras           - edita regras_da_loja.csv, com conferência dos códigos.
4. Sinônimos        - edita sinonimos.csv e mostra abreviações sem sinônimo.
5. Catálogo         - catálogo novo a partir do relatório de vendas do sistema.
6. Termos com IA    - a IA escreve apelidos/termos de busca para os produtos.
7. Planilha Excel   - gera a planilha mestre (tudo junto) e importa de volta.

Para abrir: dois cliques em abrir_manutencao.bat (ou: python app_manutencao.py)
"""

from __future__ import annotations

import os
import sys
import tkinter as tk
from datetime import datetime
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from orcamento_ia import historico, ia
from orcamento_ia.arquivos import (
    Regra,
    Sinonimo,
    TesteBusca,
    gravar_catalogo,
    gravar_regras,
    gravar_sinonimos,
    gravar_termos_extra,
    gravar_testes,
    ler_testes,
)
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
from orcamento_ia.tela import (
    BuscaCatalogo,
    Fila,
    carregar,
    criar_janela,
    dialogo,
    janela_chave,
    limpar,
    status_ia,
    tabela,
)

ROTULOS_COLUNAS = {"codigo": "Código", "descricao": "Descrição", "quantidade": "Quantidade",
                   "valor_total": "Valor total", "preco": "Preço unitário"}
NENHUMA = "(nenhuma)"


def hoje() -> str:
    return datetime.now().strftime("%d/%m")


def editar_campos(raiz, titulo: str, campos: list[tuple[str, str]], ajuda: str = "") -> list[str] | None:
    """Janela simples com campos de texto. Devolve os valores ou None se cancelar."""
    janela = dialogo(raiz, titulo, 620, 120 + 58 * len(campos) + (40 if ajuda else 0))
    corpo = ttk.Frame(janela, padding=12)
    corpo.pack(fill="both", expand=True)
    variaveis = []
    for rotulo, valor in campos:
        ttk.Label(corpo, text=rotulo).pack(anchor="w")
        var = tk.StringVar(value=valor)
        entrada = ttk.Entry(corpo, textvariable=var)
        entrada.pack(fill="x", pady=(0, 6))
        variaveis.append(var)
    if ajuda:
        ttk.Label(corpo, text=ajuda, style="Nota.TLabel", wraplength=580, justify="left").pack(anchor="w")
    resultado: list[str] | None = None

    def ok():
        nonlocal resultado
        resultado = [v.get().strip() for v in variaveis]
        janela.destroy()

    botoes = ttk.Frame(corpo)
    botoes.pack(fill="x", side="bottom")
    ttk.Button(botoes, text="Salvar", command=ok).pack(side="right")
    ttk.Button(botoes, text="Cancelar", command=janela.destroy).pack(side="right", padx=6)
    janela.bind("<Return>", lambda _e: ok())
    raiz.wait_window(janela)
    return resultado


def escolher_itens(raiz, titulo: str, linhas: list[tuple[str, ...]], colunas: list[tuple[str, str, int]],
                   marcados: bool = True) -> list[int] | None:
    """Lista com caixas de marcar (clique na linha marca/desmarca). Devolve os índices marcados."""
    janela = dialogo(raiz, titulo, 880, 520)
    corpo = ttk.Frame(janela, padding=10)
    corpo.pack(fill="both", expand=True)
    ttk.Label(corpo, text="Clique numa linha para marcar ou desmarcar.", style="Nota.TLabel").pack(anchor="w")
    arvore = tabela(corpo, [("usar", "Usar", 50)] + colunas, altura=16, selecao="none")
    arvore.quadro.pack(fill="both", expand=True)
    estado = [marcados] * len(linhas)

    def desenhar(i):
        arvore.item(str(i), values=("☑" if estado[i] else "☐",) + tuple(linhas[i]))

    for i, linha in enumerate(linhas):
        arvore.insert("", "end", iid=str(i), values=("☑" if marcados else "☐",) + tuple(linha))

    def clique(evento):
        linha = arvore.identify_row(evento.y)
        if linha:
            i = int(linha)
            estado[i] = not estado[i]
            desenhar(i)

    arvore.bind("<Button-1>", clique)
    resultado: list[int] | None = None

    def ok():
        nonlocal resultado
        resultado = [i for i, m in enumerate(estado) if m]
        janela.destroy()

    botoes = ttk.Frame(corpo)
    botoes.pack(fill="x", pady=6)
    ttk.Button(botoes, text="Confirmar marcados", command=ok).pack(side="right")
    ttk.Button(botoes, text="Cancelar", command=janela.destroy).pack(side="right", padx=6)
    raiz.wait_window(janela)
    return resultado


class AppManutencao:
    def __init__(self):
        self.raiz = criar_janela("Orçamento rápido - Manutenção (buscas e planilhas)", 1240, 780)
        self.fila = Fila(self.raiz)
        self.base = None
        self.indice = None
        self.testes: list[TesteBusca] = []
        self.relatorio = None

        topo = ttk.Frame(self.raiz, padding=(10, 8))
        topo.pack(fill="x")
        ttk.Label(topo, text="🛠 Manutenção: buscas e planilhas", style="Titulo.TLabel").pack(side="left")
        ttk.Button(topo, text="Chave da IA...", command=lambda: janela_chave(self.raiz, self.fila, self._atualizar_ia)).pack(side="right")
        ttk.Button(topo, text="Recarregar", command=self.recarregar).pack(side="right", padx=4)
        self.rotulo_ia = ttk.Label(topo, text=status_ia(), style="Nota.TLabel")
        self.rotulo_ia.pack(side="right", padx=12)
        self.status = tk.StringVar(value="Carregando...")
        ttk.Label(self.raiz, textvariable=self.status, relief="sunken", anchor="w", padding=(8, 2)).pack(fill="x", side="bottom")

        self.abas = ttk.Notebook(self.raiz)
        self.abas.pack(fill="both", expand=True, padx=10, pady=(0, 6))
        self._aba_busca()
        self._aba_aprender()
        self._aba_regras()
        self._aba_sinonimos()
        self._aba_catalogo()
        self._aba_termos()
        self._aba_planilha()
        self.recarregar()

    # ------------------------------------------------------------------ #
    def _atualizar_ia(self):
        self.rotulo_ia.configure(text=status_ia())

    def recarregar(self):
        self.fila.rodar(lambda: (carregar(), ler_testes()), self._carregado)

    def _carregado(self, resultado):
        (self.base, self.indice), self.testes = resultado
        self.status.set(f"{len(self.base.produtos)} produtos · {len(self.base.regras)} regras · "
                        f"{len(self.base.sinonimos)} sinônimos · {len(self.base.termos_extra)} com termos extras · "
                        f"{len(self.testes)} casos de teste")
        self.atualizar_precisao()
        self.atualizar_correcoes()
        self.atualizar_regras()
        self.atualizar_sinonimos()
        self.atualizar_termos_info()
        self.busca.atualizar()

    def _quadro(self, titulo: str) -> ttk.Frame:
        quadro = ttk.Frame(self.abas, padding=10)
        self.abas.add(quadro, text=titulo)
        return quadro

    # ------------------------------------------------------------------ #
    # 1. Testar a busca
    # ------------------------------------------------------------------ #
    def _aba_busca(self):
        q = self._quadro("🔎 Testar a busca")
        ttk.Label(q, text="Escreva como o cliente pediria e veja o que a busca acha.", style="Titulo.TLabel").pack(anchor="w")
        self.busca = BuscaCatalogo(q, lambda: self.indice, None, altura=8)
        self.busca.pack(fill="both", expand=True)
        linha = ttk.Frame(q)
        linha.pack(fill="x", pady=4)
        ttk.Button(linha, text="O selecionado é o certo: guardar caso de teste", command=self.guardar_teste).pack(side="left")
        ttk.Separator(q).pack(fill="x", pady=8)
        self.precisao = ttk.Label(q, text="", style="Titulo.TLabel")
        self.precisao.pack(anchor="w")
        ttk.Label(q, text="Onde a busca erra (melhore com um sinônimo, um termo de busca ou uma regra):").pack(anchor="w")
        self.falhas = tabela(q, [("pedido", "Pedido", 220), ("esperado", "Esperado", 300), ("posicao", "Posição", 90),
                                 ("achou", "Busca achou", 320)], altura=7)
        self.falhas.quadro.pack(fill="both", expand=True)
        linha2 = ttk.Frame(q)
        linha2.pack(fill="x", pady=4)
        ttk.Button(linha2, text="Apagar caso selecionado", command=self.apagar_teste).pack(side="left")

    def guardar_teste(self):
        r = self.busca.selecionado()
        consulta = self.busca.consulta.get().strip()
        if not r or not consulta:
            messagebox.showinfo("Caso de teste", "Procure algo e selecione o produto certo na lista.", parent=self.raiz)
            return
        self.testes.append(TesteBusca(consulta, r.codigo, "Manual"))
        gravar_testes(self.testes)
        self.atualizar_precisao()
        self.status.set(f"Caso de teste guardado: '{consulta}' → {r.codigo}")

    def apagar_teste(self):
        sel = self.falhas.selection()
        if sel:
            del self.testes[int(sel[0])]
            gravar_testes(self.testes)
            self.atualizar_precisao()

    def atualizar_precisao(self):
        limpar(self.falhas)
        if not self.testes:
            self.precisao.configure(text="Ainda não há casos de teste.")
            return
        av = avaliar_busca(self.indice, self.testes)
        self.precisao.configure(text=f"{av.total} casos de teste · acerto de primeira: {av.percentual(1)}% · "
                                     f"entre os 3 primeiros: {av.percentual(3)}%")
        for k, r in enumerate(av.resultados):          # mesma ordem de self.testes
            if r.posicao == 1:
                continue
            p = self.base.produto(r.teste.codigo_esperado)
            self.falhas.insert("", "end", iid=str(k), tags=("problema",), values=(
                r.teste.pedido, f"{r.teste.codigo_esperado} {p.descricao if p else '?'}",
                r.posicao or "fora do top 10", f"{r.primeiro_codigo} {r.primeira_descricao}"))

    # ------------------------------------------------------------------ #
    # 2. Aprender com os orçamentos salvos
    # ------------------------------------------------------------------ #
    def _aba_aprender(self):
        q = self._quadro("🎓 Aprender com orçamentos")
        self.info_aprender = ttk.Label(q, text="", style="Titulo.TLabel")
        self.info_aprender.pack(anchor="w")
        ttk.Label(q, text="Códigos que você trocou nos orçamentos salvos. Selecione (Ctrl/Shift para vários) e vire regra.",
                  style="Nota.TLabel").pack(anchor="w")
        self.lista_correcoes = tabela(q, [("pedido", "Quando o cliente pede", 260), ("ia", "IA sugeriu", 90),
                                          ("lancar", "Lançar", 80), ("descricao", "Descrição", 360), ("data", "Data", 100)],
                                      altura=14, selecao="extended")
        self.lista_correcoes.quadro.pack(fill="both", expand=True)
        botoes = ttk.Frame(q)
        botoes.pack(fill="x", pady=6)
        ttk.Button(botoes, text="Virar regras", command=self.virar_regras).pack(side="left")
        ttk.Button(botoes, text="Virar casos de teste (todo o histórico)", command=self.virar_testes).pack(side="left", padx=6)
        ttk.Button(botoes, text="🤖 IA sugere regras gerais", command=self.ia_sugere).pack(side="left")
        ttk.Button(botoes, text="Selecionar tudo", command=lambda: self.lista_correcoes.selection_set(
            self.lista_correcoes.get_children())).pack(side="right")

    def atualizar_correcoes(self):
        limpar(self.lista_correcoes)
        existentes = {(r.quando.lower(), r.lancar) for r in self.base.regras}
        self.correcoes = [c for c in historico.correcoes() if (c.pedido.lower(), c.codigo_final) not in existentes]
        self.info_aprender.configure(text=f"{len(historico.listar())} orçamentos salvos · {len(self.correcoes)} correções novas")
        for i, c in enumerate(self.correcoes):
            p = self.base.produto(c.codigo_final)
            self.lista_correcoes.insert("", "end", iid=str(i), values=(c.pedido, c.codigo_proposto, c.codigo_final,
                                                                        p.descricao if p else c.descricao_final, c.data[:10]))

    def _correcoes_escolhidas(self):
        sel = self.lista_correcoes.selection()
        if not sel:
            messagebox.showinfo("Correções", "Selecione uma ou mais correções na lista.", parent=self.raiz)
        return [self.correcoes[int(i)] for i in sel]

    def virar_regras(self):
        escolhidas = self._correcoes_escolhidas()
        if not escolhidas:
            return
        regras, n = adicionar_regras(self.base.regras, [regra_de_correcao(c, self.base) for c in escolhidas])
        gravar_regras(regras)
        novos = testes_do_historico(escolhidas, [], self.testes)
        gravar_testes(self.testes + novos)
        messagebox.showinfo("Regras", f"{n} regra(s) nova(s) e {len(novos)} caso(s) de teste.", parent=self.raiz)
        self.recarregar()

    def virar_testes(self):
        novos = testes_do_historico(historico.correcoes(), historico.acertos(), self.testes)
        gravar_testes(self.testes + novos)
        messagebox.showinfo("Casos de teste", f"{len(novos)} caso(s) de teste novos.", parent=self.raiz)
        self.recarregar()

    def ia_sugere(self):
        escolhidas = self._correcoes_escolhidas()
        if not escolhidas:
            return
        if not ia.ia_configurada():
            messagebox.showinfo("IA", "Configure a chave em 'Chave da IA'.", parent=self.raiz)
            return
        self.status.set("A IA está analisando as correções...")
        self.fila.rodar(lambda: aprender_com_ia(escolhidas, self.base), self._revisar_sugestoes)

    def _revisar_sugestoes(self, resultado):
        regras, sinonimos = resultado
        self.status.set("Revise as sugestões da IA.")
        linhas = [("Regra", r.quando, r.lancar, r.observacao) for r in regras] + \
                 [("Sinônimo", s.termo, s.significa, s.observacao) for s in sinonimos]
        if not linhas:
            messagebox.showinfo("IA", "A IA não sugeriu nada novo.", parent=self.raiz)
            return
        marcados = escolher_itens(self.raiz, "Sugestões da IA", linhas,
                                  [("tipo", "Tipo", 80), ("a", "Quando / termo", 250), ("b", "Lançar / significa", 160),
                                   ("c", "Observação", 300)])
        if marcados is None:
            return
        regras_ok = [regras[i] for i in marcados if i < len(regras)]
        sin_ok = [sinonimos[i - len(regras)] for i in marcados if i >= len(regras)]
        todas, n = adicionar_regras(self.base.regras, regras_ok)
        gravar_regras(todas)
        if sin_ok:
            gravar_sinonimos(self.base.sinonimos + sin_ok)
        messagebox.showinfo("IA", f"{n} regra(s) e {len(sin_ok)} sinônimo(s) salvos.", parent=self.raiz)
        self.recarregar()

    # ------------------------------------------------------------------ #
    # 3. Regras
    # ------------------------------------------------------------------ #
    def _aba_regras(self):
        q = self._quadro("📌 Regras")
        ttk.Label(q, text="As regras valem mais que o catálogo. Termine com '?' para marcar uma regra pendente. "
                          "Depois de mudar, atualize também o arquivo no Projeto do Claude.", style="Nota.TLabel").pack(anchor="w")
        linha = ttk.Frame(q)
        linha.pack(fill="x", pady=4)
        ttk.Label(linha, text="Filtrar:").pack(side="left")
        self.filtro_regras = tk.StringVar()
        self.filtro_regras.trace_add("write", lambda *_: self.atualizar_regras())
        ttk.Entry(linha, textvariable=self.filtro_regras, width=40).pack(side="left", padx=4)
        self.info_regras = ttk.Label(linha, text="", style="Erro.TLabel")
        self.info_regras.pack(side="left", padx=12)
        self.lista_regras = tabela(q, [("quando", "Quando o cliente pede", 260), ("lancar", "Lançar", 150),
                                       ("obs", "Regra / observação", 330), ("origem", "Vem de", 140),
                                       ("situacao", "Situação", 200)], altura=18)
        self.lista_regras.quadro.pack(fill="both", expand=True)
        self.lista_regras.bind("<Double-1>", lambda _e: self.editar_regra())
        botoes = ttk.Frame(q)
        botoes.pack(fill="x", pady=6)
        ttk.Button(botoes, text="Nova regra", command=lambda: self.editar_regra(nova=True)).pack(side="left")
        ttk.Button(botoes, text="Editar", command=self.editar_regra).pack(side="left", padx=6)
        ttk.Button(botoes, text="Apagar", command=self.apagar_regra).pack(side="left")

    def atualizar_regras(self):
        if not self.base:
            return
        limpar(self.lista_regras)
        filtro = self.filtro_regras.get().strip().lower()
        validacao = validar_regras(self.base)
        problemas = 0
        for i, v in enumerate(validacao):
            ok = v["Situação"].startswith("OK")
            problemas += not ok
            texto = " ".join([v["Quando o cliente pede"], v["Lançar"], v["Regra / observação"]]).lower()
            if filtro and filtro not in texto:
                continue
            self.lista_regras.insert("", "end", iid=str(i), tags=() if ok else ("problema",), values=(
                v["Quando o cliente pede"], v["Lançar"], v["Regra / observação"], v["Vem de"], v["Situação"]))
        self.info_regras.configure(text=f"{problemas} regra(s) precisam de atenção." if problemas else "")

    def editar_regra(self, nova: bool = False):
        regras = list(self.base.regras)
        pos = None
        if nova:
            regra = Regra("", "", "", f"Você ({hoje()})")
        else:
            sel = self.lista_regras.selection()
            if not sel:
                return
            pos = int(sel[0])
            regra = regras[pos]
        valores = editar_campos(self.raiz, "Nova regra" if nova else "Editar regra", [
            ("Quando o cliente pede", regra.quando), ("Lançar (código ou instrução; ex.: 990 + 4330)", regra.lancar),
            ("Regra / observação", regra.observacao), ("Vem de", regra.origem)])
        if not valores or not valores[0] or not valores[1]:
            return
        nova_regra = Regra(*valores)
        if pos is None:
            regras.append(nova_regra)
        else:
            regras[pos] = nova_regra
        gravar_regras(regras)
        self.recarregar()

    def apagar_regra(self):
        sel = self.lista_regras.selection()
        if not sel:
            return
        regras = list(self.base.regras)
        regra = regras[int(sel[0])]
        if messagebox.askyesno("Apagar regra", f"Apagar a regra '{regra.quando}'?", parent=self.raiz):
            del regras[int(sel[0])]
            gravar_regras(regras)
            self.recarregar()

    # ------------------------------------------------------------------ #
    # 4. Sinônimos
    # ------------------------------------------------------------------ #
    def _aba_sinonimos(self):
        q = self._quadro("🔤 Sinônimos")
        ttk.Label(q, text="Cada termo também procura o que ele significa: 'disj' acha 'disjuntor', "
                          "'enforca gato' acha 'abraçadeira nylon'.", style="Nota.TLabel").pack(anchor="w")
        self.lista_sinonimos = tabela(q, [("termo", "Termo", 200), ("significa", "Significa", 260),
                                          ("obs", "Observação", 420)], altura=18)
        self.lista_sinonimos.quadro.pack(fill="both", expand=True, pady=4)
        self.lista_sinonimos.bind("<Double-1>", lambda _e: self.editar_sinonimo())
        botoes = ttk.Frame(q)
        botoes.pack(fill="x", pady=6)
        ttk.Button(botoes, text="Novo", command=lambda: self.editar_sinonimo(novo=True)).pack(side="left")
        ttk.Button(botoes, text="Editar", command=self.editar_sinonimo).pack(side="left", padx=6)
        ttk.Button(botoes, text="Apagar", command=self.apagar_sinonimo).pack(side="left")
        ttk.Button(botoes, text="Abreviações do catálogo sem sinônimo...", command=self.sugestoes_sinonimos).pack(side="right")

    def atualizar_sinonimos(self):
        limpar(self.lista_sinonimos)
        for i, s in enumerate(self.base.sinonimos):
            self.lista_sinonimos.insert("", "end", iid=str(i), values=(s.termo, s.significa, s.observacao))

    def editar_sinonimo(self, novo: bool = False):
        lista = list(self.base.sinonimos)
        pos = None
        s = Sinonimo("", "")
        if not novo:
            sel = self.lista_sinonimos.selection()
            if not sel:
                return
            pos = int(sel[0])
            s = lista[pos]
        valores = editar_campos(self.raiz, "Novo sinônimo" if novo else "Editar sinônimo", [
            ("Termo (como o cliente ou o catálogo escreve)", s.termo), ("Significa (palavra padrão do catálogo)", s.significa),
            ("Observação", s.observacao)])
        if not valores or not valores[0] or not valores[1]:
            return
        if pos is None:
            lista.append(Sinonimo(*valores))
        else:
            lista[pos] = Sinonimo(*valores)
        gravar_sinonimos(lista)
        self.recarregar()

    def apagar_sinonimo(self):
        sel = self.lista_sinonimos.selection()
        if sel and messagebox.askyesno("Apagar", "Apagar o sinônimo selecionado?", parent=self.raiz):
            lista = list(self.base.sinonimos)
            del lista[int(sel[0])]
            gravar_sinonimos(lista)
            self.recarregar()

    def sugestoes_sinonimos(self):
        sugestoes = [s for s in sugerir_sinonimos(self.base) if s["significa"]]
        if not sugestoes:
            messagebox.showinfo("Sinônimos", "Nenhuma abreviação pendente.", parent=self.raiz)
            return
        marcados = escolher_itens(self.raiz, "Abreviações sem sinônimo",
                                  [(s["termo"], s["significa"], s["vezes"], s["exemplos"]) for s in sugestoes],
                                  [("termo", "Termo", 80), ("significa", "Significa?", 130), ("vezes", "Vezes", 60),
                                   ("exemplos", "Exemplos", 500)], marcados=False)
        if marcados:
            gravar_sinonimos(self.base.sinonimos + [Sinonimo(sugestoes[i]["termo"], sugestoes[i]["significa"],
                                                             "Sugerido pelo catálogo") for i in marcados])
            self.recarregar()

    # ------------------------------------------------------------------ #
    # 5. Catálogo
    # ------------------------------------------------------------------ #
    def _aba_catalogo(self):
        q = self._quadro("📦 Catálogo")
        ttk.Label(q, text="Puxe o relatório de vendas do sistema (Excel .xlsx ou CSV), a cada 3 ou 6 meses. O catálogo é "
                          "refeito do mais vendido para o menos vendido. A versão com quantidade e preço fica só em "
                          "dados/privado/ (não vai para o GitHub).", style="Nota.TLabel", wraplength=1100, justify="left").pack(anchor="w")
        ttk.Button(q, text="Escolher relatório de vendas...", command=self.escolher_relatorio).pack(anchor="w", pady=6)
        self.nome_relatorio = ttk.Label(q, text="", style="Titulo.TLabel")
        self.nome_relatorio.pack(anchor="w")
        mapa = ttk.Frame(q)
        mapa.pack(fill="x", pady=4)
        self.combos = {}
        for campo, rotulo in ROTULOS_COLUNAS.items():
            caixa = ttk.Frame(mapa)
            caixa.pack(side="left", padx=(0, 10))
            ttk.Label(caixa, text=rotulo).pack(anchor="w")
            combo = ttk.Combobox(caixa, state="readonly", width=20, values=[NENHUMA])
            combo.set(NENHUMA)
            combo.pack()
            combo.bind("<<ComboboxSelected>>", lambda _e: self.previa_catalogo())
            self.combos[campo] = combo
        self.resumo_catalogo = ttk.Label(q, text="", justify="left")
        self.resumo_catalogo.pack(anchor="w", pady=4)
        self.previa = tabela(q, [("pos", "Posição", 60), ("codigo", "Código", 80), ("descricao", "Descrição", 420),
                                 ("qtd", "Qtd vendida", 100), ("preco", "Preço médio", 100)], altura=10)
        self.previa.quadro.pack(fill="both", expand=True)
        baixo = ttk.Frame(q)
        baixo.pack(fill="x", pady=6)
        self.manter = tk.BooleanVar(value=True)
        ttk.Checkbutton(baixo, text="Manter no fim os produtos que não venderam neste período", variable=self.manter).pack(side="left")
        ttk.Button(baixo, text="Salvar catálogo novo", command=self.salvar_catalogo).pack(side="right")
        self.catalogo_novo = None
        self.diferenca = None

    def escolher_relatorio(self):
        caminho = filedialog.askopenfilename(parent=self.raiz, title="Relatório de vendas",
                                             filetypes=[("Planilha", "*.xlsx *.csv *.txt"), ("Todos", "*.*")])
        if not caminho:
            return
        try:
            self.relatorio = ler_relatorio(Path(caminho).read_bytes(), Path(caminho).name)
        except Exception as erro:  # noqa: BLE001 - mostra qualquer falha de leitura
            messagebox.showerror("Relatório", f"Não consegui ler o relatório:\n{erro}", parent=self.raiz)
            return
        if not self.relatorio.colunas:
            messagebox.showerror("Relatório", "Não encontrei uma tabela nesse arquivo.", parent=self.raiz)
            return
        self.nome_relatorio.configure(text=f"{Path(caminho).name}: {len(self.relatorio)} linhas")
        palpite = detectar_colunas(self.relatorio.colunas)
        for campo, combo in self.combos.items():
            combo.configure(values=[NENHUMA] + self.relatorio.colunas)
            combo.set(palpite.get(campo) or NENHUMA)
        self.previa_catalogo()

    def _colunas_escolhidas(self):
        return {campo: (None if c.get() == NENHUMA else c.get()) for campo, c in self.combos.items()}

    def previa_catalogo(self):
        limpar(self.previa)
        self.catalogo_novo = None
        if not self.relatorio:
            return
        try:
            novo = catalogo_do_relatorio(self.relatorio, self._colunas_escolhidas())
        except ValueError as erro:
            self.resumo_catalogo.configure(text=str(erro))
            return
        self.catalogo_novo = novo
        dif = comparar_catalogos(self.base.produtos, novo, self.base.regras)
        self.diferenca = dif
        texto = (f"{len(novo)} produtos no relatório · novos: {len(dif.novos)} · saíram: {len(dif.removidos)} · "
                 f"descrição mudou: {len(dif.descricao_mudou)}")
        if dif.regras_sem_produto:
            texto += "\n⚠ Regras que citam produtos que saíram: " + "; ".join(f"{r.quando} ({c})" for r, c in dif.regras_sem_produto)
        self.resumo_catalogo.configure(text=texto)
        for p in novo[:200]:
            self.previa.insert("", "end", values=(p.posicao, p.codigo, p.descricao, p.qtd_vendida or "",
                                                  f"{p.preco_medio:.2f}" if p.preco_medio else ""))

    def salvar_catalogo(self):
        if not self.catalogo_novo:
            messagebox.showinfo("Catálogo", "Escolha o relatório e confira as colunas primeiro.", parent=self.raiz)
            return
        final = list(self.catalogo_novo)
        if self.manter.get():
            for p in self.diferenca.removidos:
                p.qtd_vendida, p.posicao = 0, len(final) + 1
                final.append(p)
        if not messagebox.askyesno("Catálogo", f"Substituir o catálogo por {len(final)} produtos?", parent=self.raiz):
            return
        gravar_catalogo(final)
        messagebox.showinfo("Catálogo", "Catálogo salvo. Atualize o catalogo_loja.csv no Projeto do Claude também.",
                            parent=self.raiz)
        self.recarregar()

    # ------------------------------------------------------------------ #
    # 6. Termos de busca com IA
    # ------------------------------------------------------------------ #
    def _aba_termos(self):
        q = self._quadro("🤖 Termos com IA")
        ttk.Label(q, text="A IA escreve como os clientes costumam pedir cada produto (apelidos, nome popular). A busca "
                          "passa a achar esses termos. Começa pelos mais vendidos. Revise antes de salvar.",
                  style="Nota.TLabel", wraplength=1100, justify="left").pack(anchor="w")
        self.info_termos = ttk.Label(q, text="")
        self.info_termos.pack(anchor="w", pady=4)
        linha = ttk.Frame(q)
        linha.pack(fill="x")
        ttk.Label(linha, text="Quantos produtos:").pack(side="left")
        self.quantos = tk.IntVar(value=100)
        ttk.Spinbox(linha, from_=10, to=3000, increment=10, textvariable=self.quantos, width=8).pack(side="left", padx=4)
        ttk.Button(linha, text="Gerar termos", command=self.gerar_termos).pack(side="left", padx=6)
        self.progresso_termos = ttk.Progressbar(linha, mode="determinate", length=300)
        self.progresso_termos.pack(side="left", padx=6)
        ttk.Label(q, text="Cada 80 produtos é uma consulta à IA (alguns centavos).", style="Nota.TLabel").pack(anchor="w")
        self.lista_termos = tabela(q, [("codigo", "Código", 80), ("descricao", "Descrição", 380), ("termos", "Termos de busca", 480)],
                                   altura=14, selecao="extended")
        self.lista_termos.quadro.pack(fill="both", expand=True, pady=4)
        self.lista_termos.bind("<Double-1>", lambda _e: self.editar_termo())
        botoes = ttk.Frame(q)
        botoes.pack(fill="x")
        ttk.Button(botoes, text="Editar termo", command=self.editar_termo).pack(side="left")
        ttk.Button(botoes, text="Tirar da lista", command=self.tirar_termo).pack(side="left", padx=6)
        ttk.Button(botoes, text="Salvar os termos da lista", command=self.salvar_termos).pack(side="right")
        self.termos_novos: dict[str, str] = {}

    def atualizar_termos_info(self):
        sem = sum(1 for p in self.base.produtos if p.codigo not in self.base.termos_extra and p.codigo != "0")
        self.info_termos.configure(text=f"{len(self.base.termos_extra)} produtos já têm termos · {sem} sem termos.")

    def gerar_termos(self):
        if not ia.ia_configurada():
            messagebox.showinfo("IA", "Configure a chave em 'Chave da IA'.", parent=self.raiz)
            return
        produtos = [p for p in self.base.produtos if p.codigo not in self.base.termos_extra and p.codigo != "0"][:self.quantos.get()]
        if not produtos:
            return

        def progresso(feitos, total):
            self.fila.na_tela(self.progresso_termos.configure, {"value": 100 * feitos / max(total, 1)})
            self.fila.na_tela(self.status.set, f"Gerando termos: {feitos} de {total}")

        self.fila.rodar(lambda: gerar_termos_ia(produtos, progresso=progresso), self._termos_gerados)

    def _termos_gerados(self, termos):
        self.progresso_termos.configure(value=100)
        self.termos_novos = dict(termos)
        self._mostrar_termos()
        self.status.set(f"{len(termos)} produtos com termos novos. Revise e salve.")

    def _mostrar_termos(self):
        limpar(self.lista_termos)
        for codigo, termos in self.termos_novos.items():
            p = self.base.produto(codigo)
            self.lista_termos.insert("", "end", iid=codigo, values=(codigo, p.descricao if p else "", termos))

    def editar_termo(self):
        sel = self.lista_termos.selection()
        if not sel:
            return
        valores = editar_campos(self.raiz, f"Termos de {sel[0]}", [("Termos de busca (separados por vírgula)", self.termos_novos[sel[0]])])
        if valores is not None:
            self.termos_novos[sel[0]] = valores[0]
            self._mostrar_termos()

    def tirar_termo(self):
        for codigo in self.lista_termos.selection():
            self.termos_novos.pop(codigo, None)
        self._mostrar_termos()

    def salvar_termos(self):
        if not self.termos_novos:
            return
        termos = dict(self.base.termos_extra)
        termos.update({c: t for c, t in self.termos_novos.items() if t})
        gravar_termos_extra(termos)
        self.termos_novos = {}
        self._mostrar_termos()
        self.recarregar()

    # ------------------------------------------------------------------ #
    # 7. Planilha Excel
    # ------------------------------------------------------------------ #
    def _aba_planilha(self):
        q = self._quadro("📊 Planilha Excel")
        ttk.Label(q, text="A planilha mestre junta tudo em abas com filtro: catálogo (com categoria, medidas, cor e as "
                          "palavras que a busca entende), regras conferidas, sinônimos, testes e pendências.\n\nVocê pode "
                          "editar no Excel a aba Regras, a aba Sinônimos e a coluna 'Termos de busca' do catálogo, e "
                          "importar de volta aqui.", wraplength=1000, justify="left").pack(anchor="w", pady=6)
        ttk.Button(q, text="Gerar planilha mestre...", command=self.gerar_planilha).pack(anchor="w", pady=4)
        ttk.Button(q, text="Importar planilha mestre editada...", command=self.importar_planilha).pack(anchor="w", pady=4)

    def gerar_planilha(self):
        caminho = filedialog.asksaveasfilename(parent=self.raiz, defaultextension=".xlsx",
                                               initialfile=f"base_orcamentos_{datetime.now():%Y-%m-%d}.xlsx",
                                               filetypes=[("Excel", "*.xlsx")])
        if not caminho:
            return
        self.status.set("Gerando planilha...")

        def pronto(_):
            self.status.set(f"Planilha salva em {caminho}")
            if sys.platform == "win32" and messagebox.askyesno("Planilha", "Abrir no Excel agora?", parent=self.raiz):
                os.startfile(caminho)  # type: ignore[attr-defined]

        self.fila.rodar(lambda: planilha_mestre(self.base, self.testes, caminho), pronto)

    def importar_planilha(self):
        caminho = filedialog.askopenfilename(parent=self.raiz, filetypes=[("Excel", "*.xlsx")])
        if not caminho:
            return
        imp = importar_planilha_mestre(Path(caminho).read_bytes())
        partes = []
        if imp.regras is not None:
            partes.append(f"{len(imp.regras)} regras")
        if imp.sinonimos is not None:
            partes.append(f"{len(imp.sinonimos)} sinônimos")
        if imp.termos_extra is not None:
            partes.append(f"{len(imp.termos_extra)} produtos com termos de busca")
        if not partes:
            messagebox.showerror("Planilha", "Essa planilha não tem as abas da planilha mestre.", parent=self.raiz)
            return
        if not messagebox.askyesno("Importar", "Encontrei: " + ", ".join(partes) + ".\nSubstituir pelos dados da planilha?",
                                   parent=self.raiz):
            return
        if imp.regras is not None:
            gravar_regras(imp.regras)
        if imp.sinonimos is not None:
            gravar_sinonimos(imp.sinonimos)
        if imp.termos_extra is not None:
            gravar_termos_extra(imp.termos_extra)
        self.recarregar()

    def rodar(self):
        self.raiz.mainloop()


if __name__ == "__main__":
    AppManutencao().rodar()
