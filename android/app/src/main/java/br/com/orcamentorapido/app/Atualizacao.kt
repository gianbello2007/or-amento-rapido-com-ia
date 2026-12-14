package br.com.orcamentorapido.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/** Procura versão nova do app nas Releases do GitHub do projeto. */
object Atualizacao {
    const val REPOSITORIO = "gianbello2007/or-amento-rapido-com-ia"
    const val PAGINA = "https://github.com/$REPOSITORIO/releases"
    private const val PREFIXO_TAG = "android-v"

    data class Versao(val nome: String, val link: String, val notas: String)

    /** Devolve a versão mais nova publicada, ou null se não houver nenhuma. */
    fun maisNova(): Versao? {
        val conexao = URL("https://api.github.com/repos/$REPOSITORIO/releases?per_page=20").openConnection() as HttpURLConnection
        conexao.setRequestProperty("Accept", "application/vnd.github+json")
        conexao.connectTimeout = 15_000
        conexao.readTimeout = 15_000
        try {
            if (conexao.responseCode != 200) throw IllegalStateException("GitHub respondeu ${conexao.responseCode}")
            val lista = Json.parseToJsonElement(conexao.inputStream.bufferedReader().readText()).jsonArray
            return lista.map { it.jsonObject }
                .filter { it["tag_name"]?.jsonPrimitive?.content?.startsWith(PREFIXO_TAG) == true }
                .mapNotNull { r ->
                    val nome = r["tag_name"]!!.jsonPrimitive.content.removePrefix(PREFIXO_TAG)
                    val apk = r["assets"]?.jsonArray?.map { it.jsonObject }
                        ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true }
                        ?.get("browser_download_url")?.jsonPrimitive?.content
                    Versao(nome, apk ?: r["html_url"]!!.jsonPrimitive.content, r["body"]?.jsonPrimitive?.content ?: "")
                }
                .maxWithOrNull { a, b -> comparar(a.nome, b.nome) }
        } finally {
            conexao.disconnect()
        }
    }

    /** "1.10.0" > "1.9.2". */
    fun comparar(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }
}
