package br.com.orcamentorapido.core

import kotlinx.serialization.Serializable

@Serializable
data class Produto(
    val codigo: String,
    val descricao: String,
    var posicao: Int = 0,               // 1 = mais vendido
    var qtdVendida: Double? = null,
    var precoMedio: Double? = null,
)

@Serializable
data class Regra(
    val quando: String,                  // Quando o cliente pede
    val lancar: String,                  // Lançar
    val observacao: String = "",         // Regra / observação
    val origem: String = "",             // Vem de
) {
    /** Regra ainda em dúvida ('?' no que lançar ou no fim da observação). */
    val pendente: Boolean get() = "?" in lancar || observacao.trim().endsWith("?")
}

@Serializable
data class Sinonimo(val termo: String, val significa: String, val observacao: String = "")

@Serializable
data class TesteBusca(val pedido: String, val codigoEsperado: String, val origem: String = "")

/** Tudo que a busca e a montagem precisam, carregado de uma vez. */
class Base(
    val produtos: List<Produto>,
    val regras: List<Regra> = emptyList(),
    val sinonimos: List<Sinonimo> = emptyList(),
    val termosExtra: Map<String, String> = emptyMap(),
) {
    val porCodigo: Map<String, Produto> = LinkedHashMap<String, Produto>().also { m ->
        produtos.forEach { m.putIfAbsent(it.codigo, it) }
    }

    fun produto(codigo: String?): Produto? = codigo?.trim()?.let { porCodigo[it] }

    val temPrecos: Boolean get() = produtos.any { (it.precoMedio ?: 0.0) > 0 }
}
