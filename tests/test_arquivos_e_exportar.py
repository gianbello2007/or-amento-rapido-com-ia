import io

from openpyxl import load_workbook
from PIL import Image

from orcamento_ia.arquivos import Regra, gravar_regras, ler_csv, ler_regras, para_numero
from orcamento_ia.exportar import excel_orcamento
from orcamento_ia.leitura import ler_anexo
from orcamento_ia.montagem import montar_orcamento


def test_csv_mantem_formato_do_excel(tmp_path):
    caminho = tmp_path / "regras.csv"
    gravar_regras([Regra("Cabo; sem cor", "Preto", 'Ex.: "cabo 2,5"', "Você")], caminho)
    bruto = caminho.read_bytes()
    assert bruto.startswith(b"\xef\xbb\xbf")            # BOM: Excel abre com acento certo
    assert b"\r\n" in bruto
    assert ler_regras(caminho) == [Regra("Cabo; sem cor", "Preto", 'Ex.: "cabo 2,5"', "Você")]


def test_ler_csv_com_virgula(tmp_path):
    caminho = tmp_path / "x.csv"
    caminho.write_text("a,b\n1,2\n", encoding="cp1252")
    assert ler_csv(caminho) == [["a", "b"], ["1", "2"]]


def test_para_numero():
    assert para_numero("1.234,56") == 1234.56
    assert para_numero("R$ 12,5") == 12.5
    assert para_numero("") is None


def test_imagem_grande_e_reduzida():
    buffer = io.BytesIO()
    Image.new("RGB", (4000, 3000), "white").save(buffer, format="JPEG")
    anexo = ler_anexo("pedido.jpg", buffer.getvalue())
    assert anexo.tipo == "imagem"
    assert max(Image.open(io.BytesIO(anexo.dados)).size) == 2000
    assert anexo.bloco()["source"]["media_type"] == "image/jpeg"


def test_bmp_vira_jpeg_e_pdf_vira_documento():
    buffer = io.BytesIO()
    Image.new("RGB", (10, 10), "white").save(buffer, format="BMP")
    assert ler_anexo("print.bmp", buffer.getvalue()).media_type == "image/jpeg"
    assert ler_anexo("pedido.pdf", b"%PDF-1.4").bloco()["type"] == "document"


def test_planilha_do_cliente_vira_texto():
    from openpyxl import Workbook

    livro = Workbook()
    livro.active.append(["Item", "Qtd"])
    livro.active.append(["Disjuntor 20A", 3])
    buffer = io.BytesIO()
    livro.save(buffer)
    anexo = ler_anexo("pedido.xlsx", buffer.getvalue())
    assert anexo.tipo == "texto" and "Disjuntor 20A\t3" in anexo.texto


def test_excel_do_orcamento(base, indice):
    orc = montar_orcamento("10 disjuntor 2p 20A", base=base, indice=indice, usar_ia=False)
    livro = load_workbook(io.BytesIO(excel_orcamento(orc)))
    assert livro.sheetnames == ["Orçamento", "Para digitar", "Perguntas e sugestões"]
    assert livro["Orçamento"]["D2"].value == 2277
    assert [c.value for c in livro["Para digitar"][2]] == [2277, 10]
