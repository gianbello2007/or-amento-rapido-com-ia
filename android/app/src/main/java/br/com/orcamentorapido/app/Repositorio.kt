package br.com.orcamentorapido.app

import android.content.Context
import br.com.orcamentorapido.core.Base
import br.com.orcamentorapido.core.Csv
import br.com.orcamentorapido.core.Orcamento
import br.com.orcamentorapido.core.Produto
import br.com.orcamentorapido.core.Regra
import br.com.orcamentorapido.core.Sinonimo
import br.com.orcamentorapido.core.TesteBusca
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Onde o app guarda tudo, na memória interna do celular (só o app tem acesso):
 *
 *   dados/catalogo_loja.csv, regras_da_loja.csv, sinonimos.csv, termos_busca.csv, testes_busca.csv
 *   historico/<id>.json   (orçamentos salvos: proposto x lançado)
 *
 * Os CSV têm o mesmo formato da pasta dados/ do PC, então o backup (.zip) pode
 * ser aberto no Excel ou copiado para o computador.
 */
class Repositorio(private val contexto: Context) {
    private val pasta = File(contexto.filesDir, "dados").apply { mkdirs() }
    private val pastaHistorico = File(contexto.filesDir, "historico").apply { mkdirs() }
    private val rascunho = File(contexto.filesDir, "rascunho.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    companion object {
        const val CATALOGO = "catalogo_loja.csv"
        const val CATALOGO_COMPLETO = "catalogo_completo.csv"
        const val REGRAS = "regras_da_loja.csv"
        const val SINONIMOS = "sinonimos.csv"
        const val TERMOS = "termos_busca.csv"
        const val TESTES = "testes_busca.csv"
        val ARQUIVOS = listOf(CATALOGO, CATALOGO_COMPLETO, REGRAS, SINONIMOS, TERMOS, TESTES)
    }

    /** Na primeira vez, copia os dados que vêm com o app. */
    fun prepararPrimeiroUso() {
        if (!File(pasta, CATALOGO).exists() && !File(pasta, CATALOGO_COMPLETO).exists()) restaurarPadrao()
    }

    /** Volta catálogo, regras, sinônimos e testes para os que vêm com o app. O histórico fica. */
    fun restaurarPadrao() {
        val disponiveis = contexto.assets.list("dados")?.toSet() ?: emptySet()
        for (nome in ARQUIVOS) {
            val destino = File(pasta, nome)
            if (nome in disponiveis) contexto.assets.open("dados/$nome").use { destino.writeBytes(it.readBytes()) }
            else destino.delete()
        }
    }

    private fun texto(nome: String): String = File(pasta, nome).takeIf { it.exists() }?.let { Csv.decodificar(it.readBytes()) } ?: ""

    private fun gravar(nome: String, bytes: ByteArray) {
        // grava num temporário e troca: se o celular desligar no meio, o arquivo antigo continua inteiro
        val tmp = File(pasta, "$nome.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(File(pasta, nome))
    }

    fun carregarBase(): Base {
        val completo = File(pasta, CATALOGO_COMPLETO)
        val produtos = Csv.lerCatalogo(if (completo.exists()) Csv.decodificar(completo.readBytes()) else texto(CATALOGO))
        return Base(produtos, Csv.lerRegras(texto(REGRAS)), Csv.lerSinonimos(texto(SINONIMOS)), Csv.lerTermos(texto(TERMOS)))
    }

    fun salvarCatalogo(produtos: List<Produto>) {
        gravar(CATALOGO, Csv.escreverCatalogo(produtos, completo = false))
        if (produtos.any { it.qtdVendida != null || it.precoMedio != null }) gravar(CATALOGO_COMPLETO, Csv.escreverCatalogo(produtos, completo = true))
        else File(pasta, CATALOGO_COMPLETO).delete()
    }

    fun salvarRegras(regras: List<Regra>) = gravar(REGRAS, Csv.escreverRegras(regras))
    fun salvarSinonimos(lista: List<Sinonimo>) = gravar(SINONIMOS, Csv.escreverSinonimos(lista))
    fun salvarTermos(termos: Map<String, String>) = gravar(TERMOS, Csv.escreverTermos(termos))
    fun lerTestes(): List<TesteBusca> = Csv.lerTestes(texto(TESTES))
    fun salvarTestes(testes: List<TesteBusca>) = gravar(TESTES, Csv.escreverTestes(testes))

    // ------------------------------------------------------------------ //
    // Histórico e rascunho
    // ------------------------------------------------------------------ //
    fun salvarNoHistorico(orcamento: Orcamento) =
        File(pastaHistorico, "${orcamento.id}.json").writeText(json.encodeToString(Orcamento.serializer(), orcamento))

    fun historico(): List<Orcamento> = (pastaHistorico.listFiles() ?: emptyArray())
        .filter { it.name.endsWith(".json") }.sortedByDescending { it.name }
        .mapNotNull { runCatching { json.decodeFromString(Orcamento.serializer(), it.readText()) }.getOrNull() }

    fun apagarDoHistorico(id: String) { File(pastaHistorico, "$id.json").delete() }

    fun salvarRascunho(orcamento: Orcamento?) {
        if (orcamento == null) rascunho.delete() else rascunho.writeText(json.encodeToString(Orcamento.serializer(), orcamento))
    }

    fun lerRascunho(): Orcamento? = rascunho.takeIf { it.exists() }
        ?.let { runCatching { json.decodeFromString(Orcamento.serializer(), it.readText()) }.getOrNull() }

    // ------------------------------------------------------------------ //
    // Backup (.zip com os CSV e o histórico)
    // ------------------------------------------------------------------ //
    fun nomeBackup() = "backup_orcamento_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))}.zip"

    fun criarBackup(): ByteArray {
        val saida = ByteArrayOutputStream()
        ZipOutputStream(saida).use { zip ->
            for (nome in ARQUIVOS) {
                val f = File(pasta, nome)
                if (f.exists()) { zip.putNextEntry(ZipEntry("dados/$nome")); zip.write(f.readBytes()); zip.closeEntry() }
            }
            pastaHistorico.listFiles()?.filter { it.name.endsWith(".json") }?.forEach {
                zip.putNextEntry(ZipEntry("historico/${it.name}")); zip.write(it.readBytes()); zip.closeEntry()
            }
        }
        return saida.toByteArray()
    }

    /** Restaura um backup. Também aceita um único CSV (ex.: regras_da_loja.csv vindo do PC). Devolve o que foi importado. */
    fun importar(bytes: ByteArray, nome: String): List<String> {
        val importados = mutableListOf<String>()
        if (nome.lowercase().endsWith(".csv")) {
            val alvo = ARQUIVOS.firstOrNull { nome.lowercase().endsWith(it) }
                ?: throw IllegalArgumentException("Nome de arquivo desconhecido. Use: ${ARQUIVOS.joinToString()}")
            gravar(alvo, bytes); return listOf(alvo)
        }
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val base = e.name.substringAfterLast('/')
                when {
                    e.isDirectory -> {}
                    base in ARQUIVOS -> { gravar(base, zip.readBytes()); importados.add(base) }
                    e.name.contains("historico/") && base.endsWith(".json") && !base.contains("..") -> {
                        File(pastaHistorico, base).writeBytes(zip.readBytes()); importados.add("historico/$base")
                    }
                }
            }
        }
        if (importados.isEmpty()) throw IllegalArgumentException("O arquivo não tem dados do app.")
        return importados
    }
}
