package br.com.orcamentorapido.core

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Excel (.xlsx) simples, sem bibliotecas grandes: escreve planilhas com cabeçalho
 * colorido, filtro e cores por confiança, e lê a primeira aba de um relatório.
 */
object Xlsx {
    /** Estilos disponíveis para as células. */
    enum class Estilo(val id: Int) { NORMAL(0), CABECALHO(1), VERDE(2), AMARELO(3), LARANJA(4), VERMELHO(5), REAIS(6), NEGRITO(7), QUEBRA(8) }

    class Celula(val valor: Any?, val estilo: Estilo = Estilo.NORMAL)

    class Aba(val nome: String, val cabecalho: List<String>, val larguras: List<Int>, val linhas: List<List<Celula>>)

    fun escrever(abas: List<Aba>): ByteArray {
        val saida = ByteArrayOutputStream()
        ZipOutputStream(saida).use { zip ->
            fun arquivo(nome: String, conteudo: String) {
                zip.putNextEntry(ZipEntry(nome)); zip.write(conteudo.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            arquivo("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
                append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""")
                append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
                append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
                abas.indices.forEach { append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""") }
                append("</Types>")
            })
            arquivo("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            arquivo("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                abas.forEachIndexed { i, aba -> append("""<sheet name="${xml(aba.nome.take(31))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets></workbook>")
            })
            arquivo("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                abas.indices.forEach { append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""") }
                append("""<Relationship Id="rId${abas.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            })
            arquivo("xl/styles.xml", ESTILOS)
            abas.forEachIndexed { i, aba -> arquivo("xl/worksheets/sheet${i + 1}.xml", planilha(aba)) }
        }
        return saida.toByteArray()
    }

    private val ESTILOS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
        """<numFmts count="1"><numFmt numFmtId="164" formatCode="&quot;R$&quot; #,##0.00"/></numFmts>""" +
        """<fonts count="3"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
        """<fills count="7"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>""" +
        listOf("FF305496", "FFC6EFCE", "FFFFEB9C", "FFF8CBAD", "FFFFC7CE").joinToString("") { """<fill><patternFill patternType="solid"><fgColor rgb="$it"/></patternFill></fill>""" } +
        """</fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="9">""" +
        """<xf/>""" +
        """<xf fontId="1" fillId="2" applyFont="1" applyFill="1" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>""" +
        """<xf fillId="3" applyFill="1"/><xf fillId="4" applyFill="1"/><xf fillId="5" applyFill="1"/><xf fillId="6" applyFill="1"/>""" +
        """<xf numFmtId="164" applyNumberFormat="1"/><xf fontId="2" applyFont="1"/>""" +
        """<xf applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>""" +
        """</cellXfs></styleSheet>"""

    private fun planilha(aba: Aba): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        if (aba.larguras.isNotEmpty()) {
            append("<cols>")
            aba.larguras.forEachIndexed { i, w -> append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
            append("</cols>")
        }
        append("<sheetData>")
        val todas = listOf(aba.cabecalho.map { Celula(it, Estilo.CABECALHO) }) + aba.linhas
        todas.forEachIndexed { r, linha ->
            append("""<row r="${r + 1}">""")
            linha.forEachIndexed { c, cel ->
                val ref = coluna(c) + (r + 1)
                val s = if (cel.estilo.id != 0) """ s="${cel.estilo.id}"""" else ""
                when (val v = cel.valor) {
                    null -> if (s.isNotEmpty()) append("""<c r="$ref"$s/>""")
                    is Number -> append("""<c r="$ref"$s><v>$v</v></c>""")
                    else -> append("""<c r="$ref"$s t="inlineStr"><is><t xml:space="preserve">${xml(v.toString())}</t></is></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData>")
        if (aba.cabecalho.isNotEmpty()) append("""<autoFilter ref="A1:${coluna(aba.cabecalho.size - 1)}${maxOf(todas.size, 2)}"/>""")
        append("</worksheet>")
    }

    private fun coluna(indice: Int): String {
        var n = indice + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun xml(texto: String) = texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }

    // ------------------------------------------------------------------ //
    // Leitura
    // ------------------------------------------------------------------ //
    /** Lê a primeira aba (ou a de [nomeAba]) como linhas de texto. */
    fun ler(bytes: ByteArray, nomeAba: String? = null): List<List<String>> {
        val arquivos = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) arquivos[e.name.removePrefix("/")] = zip.readBytes()
            }
        }
        val fabrica = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        fun doc(nome: String) = arquivos[nome]?.let { fabrica.newDocumentBuilder().parse(ByteArrayInputStream(it)).documentElement }

        val compartilhadas = doc("xl/sharedStrings.xml")?.let { raiz ->
            filhos(raiz, "si").map { si -> textoDe(si) }
        } ?: emptyList()

        val pasta = doc("xl/workbook.xml") ?: throw IllegalArgumentException("Não é um arquivo Excel (.xlsx).")
        val abas = filhosProfundos(pasta, "sheet")
        val aba = abas.firstOrNull { nomeAba != null && it.getAttribute("name") == nomeAba } ?: abas.firstOrNull()
            ?: return emptyList()
        val rid = aba.getAttribute("r:id")
        val rels = doc("xl/_rels/workbook.xml.rels")
        val alvo = rels?.let { filhos(it, "Relationship").firstOrNull { r -> r.getAttribute("Id") == rid }?.getAttribute("Target") }
            ?: "worksheets/sheet1.xml"
        val caminho = if (alvo.startsWith("/")) alvo.removePrefix("/") else "xl/" + alvo
        val planilha = doc(caminho) ?: return emptyList()

        val linhas = mutableListOf<List<String>>()
        for (row in filhosProfundos(planilha, "row")) {
            val valores = sortedMapOf<Int, String>()
            for ((k, c) in filhos(row, "c").withIndex()) {
                val ref = c.getAttribute("r")
                val col = if (ref.isNotEmpty()) indiceColuna(ref) else k
                val tipo = c.getAttribute("t")
                val v = filhos(c, "v").firstOrNull()?.textContent ?: ""
                valores[col] = when (tipo) {
                    "s" -> compartilhadas.getOrNull(v.toIntOrNull() ?: -1) ?: ""
                    "inlineStr" -> filhos(c, "is").firstOrNull()?.let { textoDe(it) } ?: ""
                    "b" -> if (v == "1") "VERDADEIRO" else "FALSO"
                    else -> numeroLimpo(v)
                }.trim()
            }
            if (valores.values.any { it.isNotEmpty() }) {
                val tamanho = (valores.keys.maxOrNull() ?: -1) + 1
                linhas.add(List(tamanho) { valores[it] ?: "" })
            }
        }
        return linhas
    }

    private fun numeroLimpo(v: String): String {
        val d = v.toDoubleOrNull() ?: return v
        return if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else v
    }

    private fun indiceColuna(ref: String): Int {
        var n = 0
        for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }
        return n - 1
    }

    private fun filhos(e: Element, nome: String): List<Element> {
        val lista = mutableListOf<Element>()
        var n = e.firstChild
        while (n != null) { if (n is Element && (n.tagName == nome || n.tagName.endsWith(":$nome"))) lista.add(n); n = n.nextSibling }
        return lista
    }

    private fun filhosProfundos(e: Element, nome: String): List<Element> {
        val nos = e.getElementsByTagName("*")
        return (0 until nos.length).map { nos.item(it) as Element }.filter { it.tagName == nome || it.tagName.endsWith(":$nome") }
    }

    private fun textoDe(e: Element): String {
        // <si><t>..</t></si> ou <si><r><t>..</t></r>...</si>; ignora <rPh> (fonética)
        val sb = StringBuilder()
        fun visitar(n: Element) {
            if (n.tagName == "rPh" || n.tagName.endsWith(":rPh")) return
            if (n.tagName == "t" || n.tagName.endsWith(":t")) { sb.append(n.textContent); return }
            var f = n.firstChild
            while (f != null) { if (f is Element) visitar(f); f = f.nextSibling }
        }
        visitar(e)
        return sb.toString()
    }
}
