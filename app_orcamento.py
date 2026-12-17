"""Aplicativo 2 - Montar orçamento (janela do Windows, funciona em 32 e 64 bits).

Cole o pedido do cliente (texto) e/ou anexe fotos, prints, PDF ou planilha.
O aplicativo devolve a tabela com código, quantidade e confiança, a lista
"código;quantidade" para digitar no sistema e o Excel do orçamento.

Para abrir: dois cliques em abrir_orcamento.bat (ou: python app_orcamento.py)
"""

from __future__ import annotations

import io
import os
import subprocess
import sys
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from orcamento_ia import config, historico, ia
from orcamento_ia.exportar import excel_orcamento, texto_orcamento
from orcamento_ia.historico import ItemFinal
from orcamento_ia.leitura import Anexo, ArquivoNaoSuportado, ler_anexo, preparar_imagem
from orcamento_ia.montagem import ItemOrcamento, Orcamento, formatar_quantidade, montar_orcamento
from orcamento_ia.tela import (
    CORES_CONFIANCA,
    BuscaCatalogo,
    Fila,
    carregar,
    copiar,
    criar_janela,
    dialogo,
    escrever,
    janela_chave,
    limpar,
    status_ia,
    tabela,
    texto_rolavel,
)

TIPOS_ARQUIVO = [
    ("Pedido (foto, PDF, planilha, texto)", "*.jpg *.jpeg *.png *.webp *.gif *.bmp *.tif *.tiff *.pdf *.xlsx *.csv *.txt"),
    ("Todos os arquivos", "*.*"),
]


def formatar_reais(valor: float) -> str:
    return "R$ " + f"{valor:,.2f}".replace(",", "X").replace(".", ",").replace("X", ".")


def abrir_pasta(pasta: Path):
    pasta.mkdir(parents=True, exist_ok=True)
    if sys.platform == "win32":
        os.startfile(pasta)  # type: ignore[attr-defined]
    else:
        subprocess.Popen(["xdg-open", str(pasta)])


class AppOrcamento:
    def __init__(self):
        self.raiz = criar_janela("Orçamento rápido - Montar orçamento")
        self.fila = Fila(self.raiz)
        self.base = None
        self.indice = None
        self.anexos: list[Anexo] = []
        self.orcamento: Orcamento | None = None
        self.propostos: list[str] = []      # código sugerido de cada item (para aprender)
        self.salvo = False
        self._montar_tela()
        self.status.set("Carregando catálogo e regras...")
        self.fila.rodar(carregar, self._carregado)

    # ------------------------------------------------------------------ #
    # Tela
    # ------------------------------------------------------------------ #
    def _montar_tela(self):
        topo = ttk.Frame(self.raiz, padding=(10, 8))
        topo.pack(fill="x")
        ttk.Label(topo, text="⚡ Montar orçamento", style="Titulo.TLabel").pack(side="left")
        ttk.Button(topo, text="Novo", command=self.novo).pack(side="right")
        ttk.Button(topo, text="Histórico...", command=self.ver_historico).pack(side="right", padx=4)
        ttk.Button(topo, text="Chave da IA...",
                   command=lambda: janela_chave(self.raiz, self.fila, self._atualizar_ia)).pack(side="right")
        self.rotulo_ia = ttk.Label(topo, text=status_ia(), style="Nota.TLabel")
        self.rotulo_ia.pack(side="right", padx=12)

        self.status = tk.StringVar()
        ttk.Label(self.raiz, textvariable=self.status, relief="sunken", anchor="w",
                  padding=(8, 2)).pack(fill="x", side="bottom")

        divisao = ttk.Panedwindow(self.raiz, orient="horizontal")
        divisao.pack(fill="both", expand=True, padx=10, pady=(0, 6))
        self.raiz.after(150, lambda: divisao.sashpos(0, max(420, int(self.raiz.winfo_width() * 0.38))))

        # --- esquerda: pedido --------------------------------------------
        esquerda = ttk.Frame(divisao, padding=(0, 0, 8, 0))
        divisao.add(esquerda, weight=2)
        ttk.Label(esquerda, text="Pedido do cliente (cole o texto; Ctrl+V também cola prints)").pack(anchor="w")
        self.texto = texto_rolavel(esquerda, altura=10)
        self.texto.quadro.pack(fill="both", expand=True)
        self.texto.bind("<Control-v>", self._colar)
        self.texto.bind("<Control-V>", self._colar)
        self.texto.bind("<Control-Return>", lambda _e: (self.montar(), "break")[1])

        botoes = ttk.Frame(esquerda)
        botoes.pack(fill="x", pady=4)
        ttk.Button(botoes, text="📎 Anexar foto/PDF/planilha...", command=self.anexar).pack(side="left")
        ttk.Button(botoes, text="📋 Colar print", command=self._colar_print_botao).pack(side="left", padx=4)
        ttk.Button(botoes, text="Remover anexo", command=self.remover_anexo).pack(side="left")
        self.lista_anexos = tk.Listbox(esquerda, height=3)
        self.lista_anexos.pack(fill="x")

        linha = ttk.Frame(esquerda)
        linha.pack(fill="x", pady=6)
        ttk.Label(linha, text="Cliente (opcional):").pack(side="left")
        self.cliente = tk.StringVar()
        ttk.Entry(linha, textvariable=self.cliente).pack(side="left", fill="x", expand=True, padx=4)

        self.botao_montar = ttk.Button(esquerda, text="⚡ Montar orçamento  (Ctrl+Enter)", style="Grande.TButton",
                                       command=self.montar)
        self.botao_montar.pack(fill="x", pady=(4, 2))
        self.progresso = ttk.Progressbar(esquerda, mode="indeterminate")
        self.progresso.pack(fill="x")

        ttk.Separator(esquerda).pack(fill="x", pady=8)
        ttk.Label(esquerda, text="Procurar no catálogo (dois cliques para adicionar ao orçamento)").pack(anchor="w")
        self.busca = BuscaCatalogo(esquerda, lambda: self.indice, self._adicionar_da_busca, altura=6)
        self.busca.pack(fill="both", expand=True)

        # --- direita: resultado ------------------------------------------
        direita = ttk.Frame(divisao)
        divisao.add(direita, weight=3)
        self.resumo = ttk.Label(direita, text="Itens (dois cliques num item para trocar o código ou a quantidade)")
        self.resumo.pack(anchor="w")
        self.itens = tabela(direita, [("pedido", "Pedido do cliente", 190), ("qtd", "Qtd", 50), ("un", "Un", 40),
                                      ("codigo", "Código", 65), ("descricao", "Descrição no sistema", 250),
                                      ("confianca", "Confiança", 80), ("conferir", "O que conferir", 250)], altura=12)
        self.itens.quadro.pack(fill="both", expand=True)
        self.itens.bind("<Double-1>", lambda _e: self.editar())
        self.itens.bind("<Return>", lambda _e: self.editar())
        self.itens.bind("<Delete>", lambda _e: self.remover_item())

        acoes = ttk.Frame(direita)
        acoes.pack(fill="x", pady=4)
        ttk.Button(acoes, text="Editar item", command=self.editar).pack(side="left")
        ttk.Button(acoes, text="Remover item", command=self.remover_item).pack(side="left", padx=4)
        self.total = ttk.Label(acoes, text="", style="Titulo.TLabel")
        self.total.pack(side="right")

        baixo = ttk.Frame(direita)
        baixo.pack(fill="both")
        col1 = ttk.Frame(baixo)
        col1.pack(side="left", fill="both", expand=True)
        ttk.Label(col1, text="Para digitar no sistema (código;quantidade)").pack(anchor="w")
        self.digitar = texto_rolavel(col1, altura=8)
        self.digitar.configure(font=("Consolas", 11))
        self.digitar.quadro.pack(fill="both", expand=True)
        col2 = ttk.Frame(baixo, padding=(8, 0, 0, 0))
        col2.pack(side="left", fill="both", expand=True)
        ttk.Label(col2, text="Perguntas, sugestões e avisos").pack(anchor="w")
        self.extras = texto_rolavel(col2, altura=8)
        self.extras.quadro.pack(fill="both", expand=True)

        fim = ttk.Frame(direita)
        fim.pack(fill="x", pady=6)
        ttk.Button(fim, text="📋 Copiar lista", command=self.copiar_lista).pack(side="left")
        ttk.Button(fim, text="Copiar resumo", command=self.copiar_resumo).pack(side="left", padx=4)
        ttk.Button(fim, text="💾 Salvar Excel...", command=self.salvar_excel).pack(side="left")
        self.botao_salvar = ttk.Button(fim, text="✔ Salvar no histórico (a IA aprende)", command=self.salvar_historico)
        self.botao_salvar.pack(side="right")

    def _carregado(self, resultado):
        self.base, self.indice = resultado
        self.status.set(f"{len(self.base.produtos)} produtos · {len(self.base.regras)} regras · "
                        f"{len(self.base.sinonimos)} sinônimos" + ("" if self.base.tem_precos else " · sem preços"))
        self.texto.focus_set()

    def _atualizar_ia(self):
        self.rotulo_ia.configure(text=status_ia())

    # ------------------------------------------------------------------ #
    # Anexos
    # ------------------------------------------------------------------ #
    def adicionar_anexo(self, anexo: Anexo):
        self.anexos.append(anexo)
        self.lista_anexos.insert("end", f"{anexo.nome}  ({anexo.tipo})")

    def anexar(self):
        caminhos = filedialog.askopenfilenames(parent=self.raiz, title="Anexar pedido", filetypes=TIPOS_ARQUIVO)
        for caminho in caminhos:
            try:
                self.adicionar_anexo(ler_anexo(Path(caminho).name, Path(caminho).read_bytes()))
            except (ArquivoNaoSuportado, OSError, ValueError) as erro:
                messagebox.showerror("Arquivo", str(erro), parent=self.raiz)

    def colar_print(self) -> bool:
        """Cola uma imagem copiada (print da tela, foto do WhatsApp Web...). True se colou algo."""
        try:
            from PIL import ImageGrab
            conteudo = ImageGrab.grabclipboard()
        except Exception:  # noqa: BLE001 - clipboard de imagem não disponível nesta máquina
            conteudo = None
        if isinstance(conteudo, list):           # arquivos copiados no Explorer
            for caminho in conteudo:
                try:
                    self.adicionar_anexo(ler_anexo(Path(caminho).name, Path(caminho).read_bytes()))
                except (ArquivoNaoSuportado, OSError, ValueError):
                    pass
            return bool(conteudo)
        if conteudo is None:
            return False
        saida = io.BytesIO()
        conteudo.convert("RGB").save(saida, format="PNG")
        tipo, dados = preparar_imagem(saida.getvalue(), "image/png")
        self.adicionar_anexo(Anexo(f"print_{len(self.anexos) + 1}.png", "imagem", tipo, dados))
        return True

    def _colar_print_botao(self):
        if not self.colar_print():
            messagebox.showinfo("Colar print", "Não há imagem copiada. Tire o print (Win+Shift+S) e tente de novo.",
                                parent=self.raiz)

    def _colar(self, _evento):
        if self.colar_print():
            return "break"      # era imagem: não cola texto
        return None             # era texto: deixa o Ctrl+V normal

    def remover_anexo(self):
        sel = self.lista_anexos.curselection()
        if sel:
            del self.anexos[sel[0]]
            self.lista_anexos.delete(sel[0])

    # ------------------------------------------------------------------ #
    # Montar
    # ------------------------------------------------------------------ #
    def montar(self):
        if not self.base:
            return
        texto = self.texto.get("1.0", "end").strip()
        if not texto and not self.anexos:
            messagebox.showinfo("Orçamento", "Cole o pedido ou anexe um arquivo.", parent=self.raiz)
            return
        if not ia.ia_configurada() and any(a.tipo != "texto" for a in self.anexos):
            messagebox.showwarning("IA", "Para ler fotos e PDF, configure a chave em 'Chave da IA'.\n"
                                         "Vou montar só com o texto.", parent=self.raiz)
        self.botao_montar.configure(state="disabled")
        self.progresso.start(12)
        anexos = list(self.anexos)

        def progresso(msg):
            self.fila.na_tela(self.status.set, msg)

        self.fila.rodar(lambda: montar_orcamento(texto, anexos, base=self.base, indice=self.indice,
                                                 progresso=progresso),
                        self._montado, self._falhou)

    def _falhou(self, erro):
        self.progresso.stop()
        self.botao_montar.configure(state="normal")
        messagebox.showerror("Erro", f"Não consegui montar o orçamento:\n{erro}", parent=self.raiz)

    def _montado(self, orcamento: Orcamento):
        self.progresso.stop()
        self.botao_montar.configure(state="normal")
        self.orcamento = orcamento
        self.propostos = [i.codigo for i in orcamento.itens]
        self.salvo = False
        self.status.set("Orçamento montado" + (" com IA." if orcamento.usou_ia else " com a busca local."))
        self.mostrar()

    def mostrar(self):
        limpar(self.itens)
        o = self.orcamento
        if not o:
            escrever(self.digitar, "")
            escrever(self.extras, "")
            self.total.configure(text="")
            self.resumo.configure(text="Itens")
            return
        for k, i in enumerate(o.itens):
            self.itens.insert("", "end", iid=str(k), tags=(i.confianca,),
                              values=(i.pedido, formatar_quantidade(i.quantidade), i.unidade, i.codigo, i.descricao,
                                      i.confianca, i.conferir))
        contagem = [f"{c}: {n}" for c in CORES_CONFIANCA if (n := sum(1 for i in o.itens if i.confianca == c))]
        self.resumo.configure(text=f"{len(o.itens)} itens ({' · '.join(contagem)}). "
                                   "Dois cliques num item para trocar o código.")
        escrever(self.digitar, o.para_digitar())
        extras: list[str] = []
        if o.perguntas:
            extras += ["PERGUNTAR AO CLIENTE:"] + [f"• {p}" for p in o.perguntas] + [""]
        if o.sugestoes:
            extras += ["SUGESTÕES (não lançadas):"] + [f"• {s}" for s in o.sugestoes] + [""]
        if o.avisos:
            extras += ["AVISOS:"] + [f"• {a}" for a in o.avisos]
        escrever(self.extras, "\n".join(extras))
        self.total.configure(text=f"Total estimado: {formatar_reais(o.total)}" if o.total else "")
        self.botao_salvar.configure(text="✔ Salvo no histórico" if self.salvo else "✔ Salvar no histórico (a IA aprende)")

    # ------------------------------------------------------------------ #
    # Editar itens
    # ------------------------------------------------------------------ #
    def _posicao(self) -> int | None:
        sel = self.itens.selection()
        return int(sel[0]) if sel else None

    def editar(self):
        pos = self._posicao()
        if pos is None or not self.orcamento:
            return
        self.janela_edicao = JanelaItem(self, pos)

    def aplicar_edicao(self, pos: int, codigo: str, quantidade: float, unidade: str):
        item = self.orcamento.itens[pos]
        produto = self.base.produto(codigo) if codigo else None
        mudou = codigo != item.codigo
        self.orcamento.itens[pos] = ItemOrcamento(
            pedido=item.pedido, quantidade=quantidade, unidade=unidade, codigo=codigo,
            descricao=produto.descricao if produto else "",
            confianca="Alta" if (mudou and codigo) else item.confianca,
            conferir=("Corrigido por você" if codigo != self.propostos[pos] else "") if mudou else item.conferir,
            preco_medio=produto.preco_medio if produto else None, candidatos=item.candidatos)
        self.salvo = False
        self.mostrar()
        self.itens.selection_set(str(pos))

    def remover_item(self):
        pos = self._posicao()
        if pos is None or not self.orcamento:
            return
        del self.orcamento.itens[pos]
        del self.propostos[pos]
        self.salvo = False
        self.mostrar()

    def _adicionar_da_busca(self, r):
        p = r.produto
        item = ItemOrcamento(p.descricao, 1, "", p.codigo, p.descricao, "Alta", "Incluído por você", p.preco_medio)
        if not self.orcamento:
            self.orcamento = Orcamento(itens=[], texto_pedido=self.texto.get("1.0", "end").strip())
            self.propostos = []
        self.orcamento.itens.append(item)
        self.propostos.append(p.codigo)
        self.salvo = False
        self.mostrar()
        self.itens.selection_set(str(len(self.orcamento.itens) - 1))
        self.editar()

    # ------------------------------------------------------------------ #
    # Saídas
    # ------------------------------------------------------------------ #
    def copiar_lista(self):
        if self.orcamento:
            copiar(self.raiz, self.orcamento.para_digitar())
            self.status.set("Lista copiada. Cole no sistema.")

    def copiar_resumo(self):
        if self.orcamento:
            copiar(self.raiz, texto_orcamento(self.orcamento))
            self.status.set("Resumo copiado.")

    def salvar_excel(self):
        if not self.orcamento:
            return
        nome = f"orcamento_{self.cliente.get().strip() or 'cliente'}.xlsx".replace(" ", "_")
        caminho = filedialog.asksaveasfilename(parent=self.raiz, title="Salvar Excel", defaultextension=".xlsx",
                                               initialfile=nome, filetypes=[("Excel", "*.xlsx")])
        if caminho:
            excel_orcamento(self.orcamento, caminho)
            self.status.set(f"Excel salvo em {caminho}")
            if sys.platform == "win32" and messagebox.askyesno("Excel", "Abrir o Excel agora?", parent=self.raiz):
                os.startfile(caminho)  # type: ignore[attr-defined]

    def finais(self) -> list[ItemFinal]:
        return [ItemFinal(i.pedido, i.quantidade, i.codigo, i.descricao, self.propostos[k], i.confianca)
                for k, i in enumerate(self.orcamento.itens)]

    def salvar_historico(self):
        if not self.orcamento or self.salvo:
            return
        finais = self.finais()
        self.orcamento.texto_pedido = self.texto.get("1.0", "end").strip()
        caminho = historico.salvar(self.orcamento, finais, self.cliente.get().strip())
        self.salvo = True
        self.mostrar()
        corrigidos = sum(1 for f in finais if f.codigo != f.codigo_proposto)
        self.status.set(f"Salvo em dados/historico/{caminho.name}" +
                        (f" · {corrigidos} correção(ões) para o app de manutenção aprender." if corrigidos else ""))

    def novo(self):
        if self.orcamento and not self.salvo and not messagebox.askyesno(
                "Novo orçamento", "Este orçamento não foi salvo no histórico. Começar outro mesmo assim?",
                parent=self.raiz):
            return
        self.texto.delete("1.0", "end")
        self.cliente.set("")
        self.anexos.clear()
        self.lista_anexos.delete(0, "end")
        self.orcamento = None
        self.propostos = []
        self.mostrar()
        self.texto.focus_set()

    def ver_historico(self):
        janela = dialogo(self.raiz, "Histórico de orçamentos", 700, 460)
        corpo = ttk.Frame(janela, padding=10)
        corpo.pack(fill="both", expand=True)
        lista = tabela(corpo, [("data", "Salvo em", 150), ("cliente", "Cliente", 220), ("itens", "Itens", 60),
                               ("corrigidos", "Corrigidos", 80)], altura=14)
        lista.quadro.pack(fill="both", expand=True)
        dados = {}
        for caminho in historico.listar():
            try:
                orc, finais, bruto = historico.ler(caminho)
            except (ValueError, KeyError, TypeError):
                continue
            dados[caminho.name] = (orc, finais, bruto)
            lista.insert("", "end", iid=caminho.name, values=(
                bruto.get("salvo_em", "").replace("T", " "), bruto.get("cliente", ""), len(finais),
                sum(1 for f in finais if f.codigo != f.codigo_proposto)))

        def abrir():
            sel = lista.selection()
            if not sel:
                return
            orc, finais, bruto = dados[sel[0]]
            orc.itens = []
            for f in finais:
                p = self.base.produto(f.codigo) if f.codigo else None
                orc.itens.append(ItemOrcamento(f.pedido, f.quantidade, "", f.codigo, f.descricao, f.confianca_proposta,
                                               preco_medio=p.preco_medio if p else None))
            self.orcamento = orc
            self.propostos = [f.codigo_proposto for f in finais]
            self.salvo = True
            escrever(self.texto, orc.texto_pedido, somente_leitura=False)
            self.cliente.set(bruto.get("cliente", ""))
            self.mostrar()
            janela.destroy()

        lista.bind("<Double-1>", lambda _e: abrir())
        botoes = ttk.Frame(corpo)
        botoes.pack(fill="x", pady=6)
        ttk.Button(botoes, text="Abrir", command=abrir).pack(side="right")
        ttk.Button(botoes, text="Abrir pasta", command=lambda: abrir_pasta(config.HISTORICO)).pack(side="left")

    def rodar(self):
        self.raiz.mainloop()


class JanelaItem:
    """Janela para trocar código, quantidade e unidade de um item."""

    def __init__(self, app: AppOrcamento, pos: int):
        self.app = app
        self.pos = pos
        item = app.orcamento.itens[pos]
        self.janela = janela = dialogo(app.raiz, f"Item: {item.pedido}", 780, 620)
        corpo = ttk.Frame(janela, padding=12)
        corpo.pack(fill="both", expand=True)
        ttk.Label(corpo, text=item.pedido, style="Titulo.TLabel").pack(anchor="w")
        if item.conferir:
            ttk.Label(corpo, text=item.conferir, style="Nota.TLabel", wraplength=740, justify="left").pack(anchor="w")
        campos = ttk.Frame(corpo)
        campos.pack(fill="x", pady=8)
        self.qtd = tk.StringVar(value=formatar_quantidade(item.quantidade))
        self.un = tk.StringVar(value=item.unidade)
        self.codigo = tk.StringVar(value=item.codigo)
        for rotulo, var, largura in (("Quantidade", self.qtd, 10), ("Un", self.un, 6), ("Código", self.codigo, 10)):
            ttk.Label(campos, text=rotulo).pack(side="left")
            ttk.Entry(campos, textvariable=var, width=largura).pack(side="left", padx=(4, 14))
        self.descricao = ttk.Label(corpo, text="", style="Titulo.TLabel")
        self.descricao.pack(anchor="w")
        self.codigo.trace_add("write", lambda *_: self._descrever())
        self._descrever()

        ttk.Label(corpo, text="Candidatos da busca (dois cliques para escolher)").pack(anchor="w", pady=(8, 0))
        self.candidatos = tabela(corpo, [("codigo", "Código", 70), ("descricao", "Descrição", 600)], altura=5)
        self.candidatos.quadro.pack(fill="x")
        for c in item.candidatos or []:
            p = app.base.produto(c)
            if p:
                self.candidatos.insert("", "end", iid=c, values=(c, p.descricao))
        self.candidatos.bind("<Double-1>", lambda _e: self.candidatos.selection() and self.codigo.set(self.candidatos.selection()[0]))

        self.busca = BuscaCatalogo(corpo, lambda: app.indice, lambda r: self.codigo.set(r.codigo), altura=5)
        self.busca.pack(fill="both", expand=True, pady=6)
        self.busca.consulta.set(item.pedido)

        botoes = ttk.Frame(corpo)
        botoes.pack(fill="x")
        ttk.Button(botoes, text="Salvar", command=self.salvar).pack(side="right")
        ttk.Button(botoes, text="Cancelar", command=janela.destroy).pack(side="right", padx=6)
        ttk.Button(botoes, text="Remover item", command=self._remover).pack(side="left")
        janela.bind("<Return>", lambda _e: self.salvar())

    def _descrever(self):
        c = self.codigo.get().strip()
        p = self.app.base.produto(c) if c else None
        if p:
            self.descricao.configure(text=p.descricao, style="Titulo.TLabel")
        elif not c:
            self.descricao.configure(text="Sem código: o item não vai para a lista de digitar.", style="Nota.TLabel")
        else:
            self.descricao.configure(text=f"Código {c} não existe no catálogo.", style="Erro.TLabel")

    def salvar(self):
        try:
            quantidade = float(self.qtd.get().replace(",", "."))
        except ValueError:
            messagebox.showerror("Quantidade", "Quantidade inválida.", parent=self.janela)
            return
        c = self.codigo.get().strip()
        if c and not self.app.base.produto(c):
            messagebox.showerror("Código", f"Código {c} não existe no catálogo.", parent=self.janela)
            return
        self.janela.destroy()
        self.app.aplicar_edicao(self.pos, c, quantidade, self.un.get().strip())

    def _remover(self):
        self.janela.destroy()
        self.app.remover_item()


if __name__ == "__main__":
    AppOrcamento().rodar()
