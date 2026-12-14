package br.com.orcamentorapido.core

import java.io.File

/** Carrega os CSV da pasta dados/ do repositório (os mesmos do app no PC). */
object Dados {
    private val pasta = File(System.getProperty("dados.dir") ?: "../../dados")
    private fun ler(nome: String) = Csv.decodificar(File(pasta, nome).readBytes())

    val base: Base by lazy {
        Base(
            produtos = Csv.lerCatalogo(ler("catalogo_loja.csv")),
            regras = Csv.lerRegras(ler("regras_da_loja.csv")),
            sinonimos = Csv.lerSinonimos(ler("sinonimos.csv")),
            termosExtra = File(pasta, "termos_busca.csv").takeIf { it.exists() }?.let { Csv.lerTermos(Csv.decodificar(it.readBytes())) } ?: emptyMap(),
        )
    }
    val indice: Indice by lazy { Indice(base) }
    val testes: List<TesteBusca> by lazy { Csv.lerTestes(ler("testes_busca.csv")) }
}
