"""Peças comuns das telas (Tkinter), usadas pelos dois aplicativos.

Tkinter já vem com o Python do python.org, em 32 e em 64 bits, e não precisa
de navegador. Todo trabalho demorado (IA, busca grande, arquivos) roda numa
thread separada, para a janela nunca congelar.
"""

from __future__ import annotations

import logging
import queue
import sys
import threading
import tkinter as tk
import traceback
from tkinter import messagebox, ttk
from typing import Callable

from . import config, ia, preferencias
from .arquivos import Base, carregar_base
from .busca import Indice

CORES_CONFIANCA = {
    "Alta": "#C6EFCE",
    "Média": "#FFEB9C",
    "Conferir": "#F8CBAD",
    "Não achei": "#FFC7CE",
}
AZUL = "#1F3A6E"
MODELOS = {
    "claude-opus-5-5": "Claude Opus 5.5 (mais preciso)",
    "claude-sonnet-5-5": "Claude Sonnet 5.5 (mais rápido e barato)",
    "claude-haiku-5-5": "Claude Haiku 5.5 (o mais barato)",
}
ESFORCOS = {"low": "Rápido", "medium": "Normal", "high": "Caprichado"}


# --------------------------------------------------------------------------- #
# Janela principal, estilo e erros
# --------------------------------------------------------------------------- #
def criar_janela(titulo: str, largura: int = 1200, altura: int = 760) -> tk.Tk:
    raiz = tk.Tk()
    raiz.title(titulo)
    raiz.geometry(f"{largura}x{altura}")
    raiz.minsize(900, 560)
    if sys.platform == "win32":
        try:  # letras nítidas em telas com zoom
            import ctypes
            ctypes.windll.shcore.SetProcessDpiAwareness(1)
        except Exception:  # noqa: BLE001 - Windows antigo
            pass
    estilo = ttk.Style(raiz)
    if "vista" in estilo.theme_names():
        estilo.theme_use("vista")
    elif "clam" in estilo.theme_names():
        estilo.theme_use("clam")
    estilo.configure("Treeview", rowheight=24)
    estilo.configure("Grande.TButton", font=("Segoe UI", 11, "bold"), padding=8)
    estilo.configure("Titulo.TLabel", font=("Segoe UI", 12, "bold"))
    estilo.configure("Aviso.TLabel", foreground="#8A4B00")
    estilo.configure("Erro.TLabel", foreground="#B3261E")
    estilo.configure("Nota.TLabel", foreground="#555555")

    pasta_log = preferencias.pasta()
    pasta_log.mkdir(parents=True, exist_ok=True)
    logging.basicConfig(filename=pasta_log / "erros.log", level=logging.ERROR,
                        format="%(asctime)s %(message)s")

    def erro(tipo, valor, tb):
        logging.error("".join(traceback.format_exception(tipo, valor, tb)))
        messagebox.showerror("Erro", f"{valor}\n\n(detalhes em {pasta_log / 'erros.log'})", parent=raiz)

    raiz.report_callback_exception = erro
    return raiz


class Fila:
    """Roda funções numa thread e entrega o resultado na janela (sem congelar)."""

    def __init__(self, raiz: tk.Misc):
        self.raiz = raiz
        self._fila: queue.Queue = queue.Queue()
        self._ouvir()

    def _ouvir(self):
        try:
            while True:
                funcao, args = self._fila.get_nowait()
                funcao(*args)
        except queue.Empty:
            pass
        self.raiz.after(80, self._ouvir)

    def na_tela(self, funcao: Callable, *args) -> None:
        """Chama ``funcao`` na thread da janela (seguro a partir de outra thread)."""
        self._fila.put((funcao, args))

    def rodar(self, trabalho: Callable, ao_terminar: Callable | None = None,
              ao_falhar: Callable[[Exception], None] | None = None) -> None:
        def alvo():
            try:
                resultado = trabalho()
            except Exception as e:  # noqa: BLE001 - qualquer erro vira mensagem
                logging.error(traceback.format_exc())
                if ao_falhar:
                    self.na_tela(ao_falhar, e)
                else:
                    mensagem = str(e)       # 'e' deixa de existir quando o except termina
                    self.na_tela(lambda: messagebox.showerror("Erro", mensagem, parent=self.raiz))
                return
            if ao_terminar:
                self.na_tela(ao_terminar, resultado)

        threading.Thread(target=alvo, daemon=True).start()


def carregar() -> tuple[Base, Indice]:
    base = carregar_base()
    return base, Indice(base)


# --------------------------------------------------------------------------- #
# Widgets
# --------------------------------------------------------------------------- #
def tabela(pai: tk.Misc, colunas: list[tuple[str, str, int]], altura: int = 10,
           selecao: str = "browse") -> ttk.Treeview:
    """Treeview com barra de rolagem. colunas = [(id, título, largura)]."""
    quadro = ttk.Frame(pai)
    arvore = ttk.Treeview(quadro, columns=[c[0] for c in colunas], show="headings", height=altura,
                          selectmode=selecao)
    for ident, titulo, largura in colunas:
        arvore.heading(ident, text=titulo, anchor="w")
        arvore.column(ident, width=largura, anchor="w", stretch=largura >= 200)
    rolagem = ttk.Scrollbar(quadro, orient="vertical", command=arvore.yview)
    arvore.configure(yscrollcommand=rolagem.set)
    arvore.grid(row=0, column=0, sticky="nsew")
    rolagem.grid(row=0, column=1, sticky="ns")
    quadro.rowconfigure(0, weight=1)
    quadro.columnconfigure(0, weight=1)
    arvore.quadro = quadro  # type: ignore[attr-defined]
    for confianca, cor in CORES_CONFIANCA.items():
        arvore.tag_configure(confianca, background=cor)
    arvore.tag_configure("problema", background=CORES_CONFIANCA["Conferir"])
    return arvore


def limpar(arvore: ttk.Treeview) -> None:
    arvore.delete(*arvore.get_children())


def texto_rolavel(pai: tk.Misc, altura: int = 6, largura: int = 30, **opcoes) -> tk.Text:
    quadro = ttk.Frame(pai)
    texto = tk.Text(quadro, height=altura, width=largura, wrap="word", font=("Segoe UI", 10), undo=True, **opcoes)
    rolagem = ttk.Scrollbar(quadro, orient="vertical", command=texto.yview)
    texto.configure(yscrollcommand=rolagem.set)
    texto.grid(row=0, column=0, sticky="nsew")
    rolagem.grid(row=0, column=1, sticky="ns")
    quadro.rowconfigure(0, weight=1)
    quadro.columnconfigure(0, weight=1)
    texto.quadro = quadro  # type: ignore[attr-defined]
    return texto


def escrever(texto: tk.Text, conteudo: str, somente_leitura: bool = True) -> None:
    texto.configure(state="normal")
    texto.delete("1.0", "end")
    texto.insert("1.0", conteudo)
    if somente_leitura:
        texto.configure(state="disabled")


def copiar(raiz: tk.Misc, conteudo: str) -> None:
    raiz.clipboard_clear()
    raiz.clipboard_append(conteudo)
    raiz.update()   # mantém no clipboard mesmo depois de fechar


class BuscaCatalogo(ttk.Frame):
    """Campo que procura no catálogo enquanto digita (espera parar de digitar)."""

    def __init__(self, pai, obter_indice: Callable[[], Indice | None], ao_escolher: Callable | None = None,
                 limite: int = 15, altura: int = 8):
        super().__init__(pai)
        self.obter_indice = obter_indice
        self.ao_escolher = ao_escolher
        self.limite = limite
        self.consulta = tk.StringVar()
        self._agendado = None
        self.resultados = []
        linha = ttk.Frame(self)
        linha.pack(fill="x")
        ttk.Label(linha, text="Procurar:").pack(side="left")
        self.entrada = ttk.Entry(linha, textvariable=self.consulta)
        self.entrada.pack(side="left", fill="x", expand=True, padx=4)
        self.regras = ttk.Label(self, text="", style="Aviso.TLabel", wraplength=560, justify="left")
        self.regras.pack(fill="x")
        self.arvore = tabela(self, [("nota", "Nota", 50), ("codigo", "Código", 70), ("descricao", "Descrição", 380),
                                    ("motivo", "Por quê", 160)], altura=altura)
        self.arvore.quadro.pack(fill="both", expand=True, pady=(4, 0))
        self.consulta.trace_add("write", lambda *_: self._agendar())
        self.arvore.bind("<Double-1>", lambda _e: self._escolher())
        self.arvore.bind("<Return>", lambda _e: self._escolher())

    def _agendar(self):
        if self._agendado:
            self.after_cancel(self._agendado)
        self._agendado = self.after(250, self.atualizar)

    def atualizar(self):
        indice = self.obter_indice()
        limpar(self.arvore)
        consulta = self.consulta.get().strip()
        if not indice or not consulta:
            self.regras.configure(text="")
            self.resultados = []
            return
        self.resultados = indice.buscar(consulta, self.limite)
        for r in self.resultados:
            self.arvore.insert("", "end", iid=r.codigo, values=(f"{r.pontos:.0f}", r.codigo, r.descricao, ", ".join(r.motivos)))
        regras = indice.buscar_regras(consulta)
        self.regras.configure(text="\n".join(f"📌 Regra: {r.regra.quando} → {r.regra.lancar}. {r.regra.observacao}"
                                             for r in regras))

    def selecionado(self):
        sel = self.arvore.selection()
        return next((r for r in self.resultados if r.codigo == sel[0]), None) if sel else None

    def _escolher(self):
        r = self.selecionado()
        if r and self.ao_escolher:
            self.ao_escolher(r)


def dialogo(raiz: tk.Misc, titulo: str, largura: int = 640, altura: int = 520) -> tk.Toplevel:
    janela = tk.Toplevel(raiz)
    janela.title(titulo)
    janela.geometry(f"{largura}x{altura}")
    janela.transient(raiz)
    janela.grab_set()
    return janela


# --------------------------------------------------------------------------- #
# Chave da IA
# --------------------------------------------------------------------------- #
def status_ia() -> str:
    if not ia.ia_configurada():
        return "IA: sem chave (só texto e busca local)"
    return f"IA ligada: {MODELOS.get(ia.modelo(), ia.modelo())}"


def janela_chave(raiz: tk.Misc, fila: Fila, ao_salvar: Callable[[], None]) -> None:
    janela = dialogo(raiz, "Chave da IA (Claude)", 560, 470)
    corpo = ttk.Frame(janela, padding=14)
    corpo.pack(fill="both", expand=True)
    ttk.Label(corpo, text="A IA lê fotos e PDF e escolhe melhor os códigos.", style="Titulo.TLabel").pack(anchor="w")
    tem = bool(preferencias.chave())
    ttk.Label(corpo, text="✅ Chave salva neste computador." if tem else "Nenhuma chave salva.",
              style="Nota.TLabel").pack(anchor="w", pady=(4, 8))
    ttk.Label(corpo, text="Cole a chave da API (começa com sk-ant-):").pack(anchor="w")
    chave = tk.StringVar()
    ttk.Entry(corpo, textvariable=chave, show="•", width=60).pack(fill="x")
    ttk.Label(corpo, text="Crie a chave em platform.claude.com/settings/keys. Ela fica guardada só neste\n"
                          "computador (no Windows, protegida pela sua conta de usuário).",
              style="Nota.TLabel", justify="left").pack(anchor="w", pady=(2, 10))

    ttk.Label(corpo, text="Modelo", style="Titulo.TLabel").pack(anchor="w")
    modelo = tk.StringVar(value=ia.modelo())
    for ident, nome in MODELOS.items():
        ttk.Radiobutton(corpo, text=nome, value=ident, variable=modelo).pack(anchor="w")
    ttk.Label(corpo, text="Capricho", style="Titulo.TLabel").pack(anchor="w", pady=(8, 0))
    linha = ttk.Frame(corpo)
    linha.pack(anchor="w")
    esforco = tk.StringVar(value=ia.esforco_padrao())
    for ident, nome in ESFORCOS.items():
        ttk.Radiobutton(linha, text=nome, value=ident, variable=esforco).pack(side="left", padx=(0, 12))

    mensagem = ttk.Label(corpo, text="", style="Nota.TLabel", wraplength=500)
    mensagem.pack(anchor="w", pady=8)

    def salvar():
        if chave.get().strip():
            preferencias.salvar_chave(chave.get())
        preferencias.definir("modelo", modelo.get() if modelo.get() != config.MODELO else None)
        preferencias.definir("esforco", esforco.get() if esforco.get() != config.ESFORCO else None)
        ao_salvar()
        janela.destroy()

    def apagar():
        if messagebox.askyesno("Apagar chave", "Apagar a chave deste computador?", parent=janela):
            preferencias.salvar_chave("")
            ao_salvar()
            janela.destroy()

    def testar():
        if chave.get().strip():
            preferencias.salvar_chave(chave.get())
        preferencias.definir("modelo", modelo.get() if modelo.get() != config.MODELO else None)
        mensagem.configure(text="Testando...")

        def trabalho():
            return ia.pedir_json("Responda em JSON.", "Diga ok.",
                                 {"type": "object", "properties": {"ok": {"type": "string"}},
                                  "required": ["ok"], "additionalProperties": False}, esforco="low", max_tokens=2000)

        fila.rodar(trabalho, lambda _r: (mensagem.configure(text="✅ IA funcionando."), ao_salvar()),
                   lambda e: mensagem.configure(text=f"❌ {e}"))

    botoes = ttk.Frame(corpo)
    botoes.pack(fill="x", side="bottom")
    ttk.Button(botoes, text="Salvar", command=salvar).pack(side="right")
    ttk.Button(botoes, text="Testar", command=testar).pack(side="right", padx=6)
    if tem:
        ttk.Button(botoes, text="Apagar chave", command=apagar).pack(side="left")
