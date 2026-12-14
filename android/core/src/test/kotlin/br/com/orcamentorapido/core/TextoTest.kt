package br.com.orcamentorapido.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextoTest {
    @Test fun numeroCanonico() {
        assertEquals("2.5", Texto.numeroCanonico("2,50"))
        assertEquals("6", Texto.numeroCanonico("06"))
        assertEquals("10", Texto.numeroCanonico("10.0"))
    }

    @Test fun normalizar() {
        assertEquals("disjuntor 2p 20a", Texto.normalizar("Disjuntor 2P 20 A"))
        assertEquals("cabo flexivel 750v 2.5 preto", Texto.normalizar("CABO FLEXIVEL 750 V 2,50 PRETO"))
        assertEquals("abracadeira", Texto.normalizar("Abraçadeira"))
        assertTrue("2p+t" in Texto.normalizar("TOMADA 2P + T 20A"))
    }

    @Test fun tokens() {
        assertTrue(Texto.separarTokens(Texto.normalizar("ABRACADEIRA NYLON 200X2,5MM")).containsAll(listOf("200mm", "2.5mm")))
        assertTrue(Texto.separarTokens(Texto.normalizar("LAY5-EC31")).containsAll(listOf("lay5-ec31", "lay5", "ec31")))
        assertTrue("2x2.5" in Texto.separarTokens(Texto.normalizar("CABO PP 2X2,50")))
    }

    @Test fun medidasESingular() {
        assertEquals(mapOf("a" to setOf("20"), "v" to setOf("220")), Texto.medidas(Texto.normalizar("disjuntor 20A 220V")))
        assertEquals("disjuntor", Texto.singular("disjuntores"))
        assertEquals("cabo", Texto.singular("cabos"))
    }

    @Test fun csvIdaEVolta() {
        val regras = listOf(Regra("Cabo; sem cor", "Preto", "Ex.: \"cabo 2,5\"", "Você"))
        val bytes = Csv.escreverRegras(regras)
        assertEquals(0xEF.toByte(), bytes[0])
        assertTrue(String(bytes, Charsets.UTF_8).contains("\r\n"))
        assertEquals(regras, Csv.lerRegras(Csv.decodificar(bytes)))
        assertEquals(1234.56, Csv.paraNumero("1.234,56")!!, 1e-9)
    }
}
