package br.com.orcamentorapido.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.orcamentorapido.app.ui.TemaApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Abre o app inteiro num Android simulado, usa as telas como uma pessoa usaria
 * e guarda prints em app/build/telas/ para conferir o visual.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h1400dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class TelasTest {
    @get:Rule val regra = createComposeRule()

    private fun print(nome: String) {
        regra.waitForIdle()
        val pasta = File("build/telas").apply { mkdirs() }
        File(pasta, "$nome.png").outputStream().use {
            regra.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Espera o trabalho em segundo plano, processando a fila da tela principal do Android simulado. */
    private fun esperar(condicao: () -> Boolean) = regra.waitUntil(30_000) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        condicao()
    }

    private fun abrir(): AppViewModel {
        val vm = AppViewModel(ApplicationProvider.getApplicationContext())
        regra.setContent { TemaApp { App(vm) } }
        regra.waitUntil(20_000) { vm.dados.value != null }
        return vm
    }

    @Test
    fun montarOrcamentoSemIaEEditarItem() {
        val vm = abrir()
        print("1_inicio")
        regra.onNode(hasText("Ex.:", substring = true)).performTextInput(
            "Bom dia\n10 disjuntor 2p 20A\n100m cabo 2,5 azul\n3 prensa cabo PG21\n15 pç terminal ilhós 2,5\nfita isolante")
        regra.onNodeWithText("Montar orçamento").performClick()
        esperar { vm.orcamento.value.orcamento != null && !vm.orcamento.value.ocupado }
        val orc = vm.orcamento.value.orcamento!!
        assertEquals(listOf("2277", "4504", "1508", "1334", "8995"), orc.itens.map { it.codigo })
        print("2_orcamento")

        // trocar o código do primeiro item, como o vendedor faria: toca no item, digita o código e salva
        regra.onAllNodesWithText("MINI DISJUNTOR BIPOLAR 20A").onFirst().performClick()
        regra.waitForIdle()
        print("3_editar_item")
        regra.onNode(hasText("2277") and hasSetTextAction()).performTextReplacement("2284")
        regra.onAllNodesWithText("MINI DISJUNTOR BIPOLAR 16A").onFirst().assertExists()
        regra.onNode(hasText("Salvar") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        esperar { vm.orcamento.value.orcamento!!.itens[0].codigo == "2284" }
        assertTrue(vm.orcamento.value.orcamento!!.itens[0].corrigido)
        regra.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Salvar") and hasClickAction())
        print("3a_para_digitar")
        regra.onNode(hasText("Salvar") and hasClickAction()).performClick()
        esperar { vm.historico.value.isNotEmpty() }
        print("3b_salvo")
        assertEquals(1, vm.correcoesPendentes().size)
    }

    @Test
    fun telasDeRegrasAprimorarEAjustes() {
        abrir()
        regra.onNodeWithText("Regras").performClick()
        regra.onNode(hasText("Ex.: disj 2p 20a")).performTextInput("disj 2p 20a")
        regra.waitUntil(10_000) { regra.onAllNodesWithText("MINI DISJUNTOR BIPOLAR 20A").fetchSemanticsNodes().isNotEmpty() }
        print("4_testar_busca")
        // há duas "Regras" (aba de cima e menu de baixo): toca na de cima
        val nos = regra.onAllNodesWithText("Regras").fetchSemanticsNodes()
        regra.onAllNodesWithText("Regras")[nos.indices.minBy { nos[it].boundsInRoot.top }].performClick()
        print("5_regras")
        regra.onNodeWithText("Precisão").performClick()
        print("6_precisao")
        regra.onNodeWithText("Aprimorar").performClick()
        print("7_aprimorar")
        regra.onNodeWithText("Ajustes").performClick()
        print("8_ajustes")
    }
}
