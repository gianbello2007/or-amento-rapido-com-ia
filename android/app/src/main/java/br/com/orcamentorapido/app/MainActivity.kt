package br.com.orcamentorapido.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import br.com.orcamentorapido.app.ui.TelaAprimorar
import br.com.orcamentorapido.app.ui.TelaConfig
import br.com.orcamentorapido.app.ui.TelaOrcamento
import br.com.orcamentorapido.app.ui.TelaRegras
import br.com.orcamentorapido.app.ui.TemaApp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receber(intent)
        setContent { TemaApp { App(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receber(intent)
    }

    /** Pedido compartilhado de outro app (texto do WhatsApp, foto, PDF). */
    private fun receber(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val texto = intent.getStringExtra(Intent.EXTRA_TEXT)
                val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                vm.receberCompartilhado(texto, listOfNotNull(uri))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                vm.receberCompartilhado(null, uris ?: emptyList())
            }
        }
    }
}

private data class Aba(val rotulo: String, val icone: ImageVector)

@Composable
fun App(vm: AppViewModel) {
    var aba by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.mensagens.collect { snackbar.showSnackbar(it) } }
    val abas = listOf(
        Aba("Orçamento", Icons.Default.Bolt),
        Aba("Regras", Icons.Default.Rule),
        Aba("Aprimorar", Icons.Default.AutoAwesome),
        Aba("Ajustes", Icons.Default.Settings),
    )
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                abas.forEachIndexed { i, a ->
                    NavigationBarItem(selected = aba == i, onClick = { aba = i }, icon = { Icon(a.icone, null) }, label = { Text(a.rotulo) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (aba) {
                0 -> TelaOrcamento(vm)
                1 -> TelaRegras(vm)
                2 -> TelaAprimorar(vm)
                else -> TelaConfig(vm)
            }
        }
    }
}
