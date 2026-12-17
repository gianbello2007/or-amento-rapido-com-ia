package br.com.orcamentorapido.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManutencaoTest {
    private val relatorioCsv = ("Cód. Produto;Descrição;Qtde;Valor Total\n" +
        "10;CABO 2,5 PRETO;100;250,00\n20;DISJUNTOR 20A;5;75,00\n10;CABO 2,5 PRETO;50;125,00\n30;PRENSA CABO PG21;200;400,00\n")
        .toByteArray(charset("windows-1252"))

    @Test fun catalogoDoRelatorioCsv() {
        val tabela = lerRelatorio(relatorioCsv, "vendas.csv")
        val colunas = detectarColunas(tabela.colunas)
        assertEquals("Cód. Produto", colunas[CampoRelatorio.CODIGO])
        assertEquals("Descrição", colunas[CampoRelatorio.DESCRICAO])
        assertEquals("Qtde", colunas[CampoRelatorio.QUANTIDADE])
        assertEquals("Valor Total", colunas[CampoRelatorio.VALOR_TOTAL])
        val produtos = catalogoDoRelatorio(tabela, colunas)
        assertEquals(listOf(Triple("30", 200.0, 2.0), Triple("10", 150.0, 2.5), Triple("20", 5.0, 15.0)),
            produtos.map { Triple(it.codigo, it.qtdVendida, it.precoMedio) })
        assertEquals(listOf(1, 2, 3), produtos.map { it.posicao })
    }

    @Test fun excelIdaEVolta() {
        val bytes = Xlsx.escrever(listOf(Xlsx.Aba("Vendas", listOf("Codigo", "Descricao", "Quantidade"), listOf(10, 30, 10),
            listOf(listOf(Xlsx.Celula(1L), Xlsx.Celula("A & B <x>"), Xlsx.Celula(3)), listOf(Xlsx.Celula(2L), Xlsx.Celula("B"), Xlsx.Celula(9.5))))))
        val tabela = lerRelatorio(bytes, "vendas.xlsx")
        assertEquals(listOf("Codigo", "Descricao", "Quantidade"), tabela.colunas)
        assertEquals(listOf(listOf("1", "A & B <x>", "3"), listOf("2", "B", "9.5")), tabela.linhas)
        val produtos = catalogoDoRelatorio(tabela, detectarColunas(tabela.colunas))
        assertEquals(listOf("2", "1"), produtos.map { it.codigo })
    }

    @Test fun excelDoOrcamento() {
        val orc = montarOrcamento("10 disjuntor 2p 20A", base = Dados.base, indice = Dados.indice)
        val linhas = Xlsx.ler(excelOrcamento(orc))
        assertEquals("Pedido do cliente", linhas[0][0])
        assertEquals("2277", linhas[1][3])
        assertEquals(listOf("2277", "10"), Xlsx.ler(excelOrcamento(orc), "Para digitar")[1])
    }

    @Test fun compararCatalogos() {
        val dif = compararCatalogos(listOf(Produto("1", "A"), Produto("2", "B")), listOf(Produto("1", "A2"), Produto("3", "C")),
            listOf(Regra("pede B", "2")))
        assertEquals(listOf("3"), dif.novos.map { it.codigo })
        assertEquals(listOf("2"), dif.removidos.map { it.codigo })
        assertEquals(1, dif.descricaoMudou.size)
        assertEquals("2", dif.regrasSemProduto[0].second)
    }

    @Test fun validarRegras() {
        val situacoes = validarRegras(Dados.base).associate { it.regra.quando to it.situacao }
        assertEquals("OK", situacoes["Prensa cabo PG21"])
        assertTrue(situacoes["Código 9544"]!!.startsWith("Pendente"))
    }

    @Test fun correcaoViraRegraEMelhoraABusca() {
        val produtos = listOf(Produto("1", "CABO FLEXIVEL 2,5 PRETO", 1), Produto("2", "CABO PP 2X2,5", 2))
        val base = Base(produtos)
        val orc = montarOrcamento("10 cabo de chuveiro", base = base, indice = Indice(base))
        val corrigido = orc.copy(itens = orc.itens.map { it.copy(codigo = "2", descricao = "CABO PP 2X2,5") })
        val lista = correcoes(listOf(corrigido))
        assertEquals(listOf("cabo de chuveiro" to "2"), lista.map { it.pedido to it.codigoFinal })
        val (regras, n) = adicionarRegras(emptyList(), listOf(regraDeCorrecao(lista[0], base)))
        assertEquals(1, n)
        assertEquals(0, adicionarRegras(regras, listOf(regraDeCorrecao(lista[0], base))).second)
        val nova = Base(produtos, regras = regras)
        val orc2 = montarOrcamento("10 cabo de chuveiro", base = nova, indice = Indice(nova))
        assertEquals("2", orc2.itens[0].codigo)
        assertEquals(Confianca.ALTA, orc2.itens[0].confianca)
        assertEquals(listOf(TesteBusca("cabo de chuveiro", "2", testesDoHistorico(lista, emptyList(), emptyList())[0].origem)),
            testesDoHistorico(lista, acertos(listOf(corrigido)), emptyList()))
    }

    @Test fun sugereAbreviacoes() {
        val sugestoes = sugerirSinonimos(Dados.base)
        assertTrue(sugestoes.isNotEmpty())
        assertTrue(sugestoes.none { s -> Dados.base.sinonimos.any { it.termo == s.termo } })
    }

    @Test fun termosEAprenderComIa() {
        val produtos = Dados.base.produtos.take(3)
        val ia = IaFalsa("""{"produtos":[{"codigo":"${produtos[0].codigo}","termos":"Fio 2,5 , cabinho"},{"codigo":"inventado","termos":"x"}]}""")
        assertEquals(mapOf(produtos[0].codigo to "fio 2,5 , cabinho"), gerarTermosIa(produtos, ia))
        val ia2 = IaFalsa("""{"regras":[{"quando":"cabo de chuveiro","lancar":"3884","observacao":"6mm"}],"sinonimos":[{"termo":"chuveiro","significa":"ducha","observacao":""}]}""")
        val (regras, sinonimos) = aprenderComIa(listOf(Correcao("cabo de chuveiro", "3365", "3884", "", "2026-12-14")), Dados.base, ia2)
        assertEquals("3884", regras[0].lancar)
        assertEquals("ducha", sinonimos[0].significa)
    }
}
