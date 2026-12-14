package br.com.orcamentorapido.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.orcamentorapido.app.AppViewModel
import br.com.orcamentorapido.core.Regra
import br.com.orcamentorapido.core.Sinonimo
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelaAprimorar(vm: AppViewModel) {
    val dados by vm.dados.collectAsStateWithLifecycle()
    val historico by vm.historico.collectAsStateWithLifecycle()
    val config by vm.configuracao.collectAsStateWithLifecycle()
    val tarefa by vm.tarefa.collectAsStateWithLifecycle()
    val sugestoes by vm.sugestoesIa.collectAsStateWithLifecycle()
    val termosNovos by vm.termosNovos.collectAsStateWithLifecycle()
    val iaPronta = config.usarIa && config.temChave
    val correcoes = remember(historico, dados) { vm.correcoesPendentes() }
    var marcadas by remember(correcoes) { mutableStateOf(correcoes.indices.toSet()) }

    Column {
        TopAppBar(title = { Text("Aprimorar a IA") })
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tarefa?.let { t -> item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t.rotulo, fontWeight = FontWeight.SemiBold)
                        if (t.progresso != null) LinearProgressIndicator(progress = { t.progresso }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            } }
            if (!iaPronta) item {
                Text("Sem a chave da IA, você ainda pode transformar correções em regras. Para as funções com IA, configure a chave em Ajustes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Secao("Aprender com as suas correções",
                    subtitulo = "Cada código que você trocou num orçamento salvo aparece aqui. Vire regra para a busca e a IA acertarem da próxima vez.") {
                    if (correcoes.isEmpty()) Vazio("Nenhuma correção nova. Corrija os itens no orçamento e toque em Salvar.")
                    correcoes.forEachIndexed { i, c ->
                        Row(Modifier.fillMaxWidth().clickable { marcadas = if (i in marcadas) marcadas - i else marcadas + i }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = i in marcadas, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(c.pedido, fontWeight = FontWeight.SemiBold)
                                Text("${c.codigoProposto.ifEmpty { "—" }} → ${c.codigoFinal} ${dados?.base?.produto(c.codigoFinal)?.descricao ?: c.descricaoFinal}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                    }
                    if (correcoes.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.virarRegras(marcadas.map { correcoes[it] }) }, enabled = marcadas.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Rule, null); Spacer(Modifier.width(4.dp)); Text("Virar regras (${marcadas.size})")
                        }
                        FilledTonalButton(onClick = { vm.pedirRegrasIa(marcadas.map { correcoes[it] }) }, enabled = iaPronta && marcadas.isNotEmpty() && tarefa == null,
                            modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(4.dp)); Text("IA sugere")
                        }
                    }
                }
            }
            item { TermosComIa(vm, iaPronta && tarefa == null, dados?.base?.termosExtra?.size ?: 0) }
            item {
                Secao("Dica", subtitulo = null) {
                    Text("Depois de criar regras ou termos, veja a % de acerto em Regras › Precisão. Se a busca ainda erra um pedido, " +
                        "crie um sinônimo (palavra do cliente → palavra do catálogo) ou uma regra.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    sugestoes?.let { (regras, sinonimos) -> RevisarSugestoes(regras, sinonimos, vm::aceitarSugestoesIa, vm::descartarSugestoesIa) }
    termosNovos?.let { termos -> RevisarTermos(termos, { vm.dados.value?.base?.produto(it)?.descricao ?: "" }, vm::salvarTermos, vm::descartarTermos) }
}

@Composable
private fun TermosComIa(vm: AppViewModel, habilitado: Boolean, jaTem: Int) {
    val semTermos = remember(jaTem) { vm.produtosSemTermos().size }
    var quantos by remember { mutableFloatStateOf(100f) }
    Secao("Termos de busca com IA",
        subtitulo = "A IA escreve como os clientes costumam pedir cada produto (apelidos, nome popular). A busca passa a achar esses termos. Começa pelos mais vendidos.") {
        Text("$jaTem produtos já têm termos · $semTermos sem termos.", style = MaterialTheme.typography.bodySmall)
        if (semTermos > 0) {
            val maximo = minOf(semTermos, 1000).toFloat()
            val valor = quantos.coerceIn(minOf(10f, maximo), maximo)
            Text("Gerar para os ${valor.roundToInt()} mais vendidos sem termos")
            Slider(value = valor, onValueChange = { quantos = it }, valueRange = minOf(10f, maximo)..maximo)
            Button(onClick = { vm.gerarTermos(valor.roundToInt()) }, enabled = habilitado, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(4.dp)); Text("Gerar termos")
            }
            Text("Cada 80 produtos é uma consulta à IA (alguns centavos).", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun RevisarSugestoes(regras: List<Regra>, sinonimos: List<Sinonimo>, aoAceitar: (List<Regra>, List<Sinonimo>) -> Unit, aoDescartar: () -> Unit) {
    var regrasOk by remember { mutableStateOf(regras.indices.toSet()) }
    var sinOk by remember { mutableStateOf(sinonimos.indices.toSet()) }
    AlertDialog(
        onDismissRequest = aoDescartar,
        title = { Text("Sugestões da IA") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                if (regras.isEmpty() && sinonimos.isEmpty()) item { Vazio("A IA não sugeriu nada novo.") }
                if (regras.isNotEmpty()) item { Text("Regras", fontWeight = FontWeight.Bold) }
                itemsIndexed(regras) { i, r ->
                    Row(Modifier.clickable { regrasOk = if (i in regrasOk) regrasOk - i else regrasOk + i }, verticalAlignment = Alignment.Top) {
                        Checkbox(checked = i in regrasOk, onCheckedChange = null)
                        Column(Modifier.padding(start = 6.dp, bottom = 8.dp)) {
                            Text("${r.quando} → ${r.lancar}", fontWeight = FontWeight.SemiBold)
                            if (r.observacao.isNotBlank()) Text(r.observacao, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (sinonimos.isNotEmpty()) item { Text("Sinônimos", fontWeight = FontWeight.Bold) }
                itemsIndexed(sinonimos) { i, s ->
                    Row(Modifier.clickable { sinOk = if (i in sinOk) sinOk - i else sinOk + i }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = i in sinOk, onCheckedChange = null)
                        Text("${s.termo} = ${s.significa}", Modifier.padding(start = 6.dp))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { aoAceitar(regrasOk.sorted().map { regras[it] }, sinOk.sorted().map { sinonimos[it] }) },
            enabled = regrasOk.isNotEmpty() || sinOk.isNotEmpty()) { Text("Salvar marcadas") } },
        dismissButton = { TextButton(onClick = aoDescartar) { Text("Descartar") } },
    )
}

@Composable
private fun RevisarTermos(termos: Map<String, String>, descricao: (String) -> String, aoSalvar: (Map<String, String>) -> Unit, aoDescartar: () -> Unit) {
    val editados = remember { mutableStateOf(termos) }
    var marcados by remember { mutableStateOf(termos.keys) }
    AlertDialog(
        onDismissRequest = aoDescartar,
        title = { Text("Revisar termos (${termos.size})") },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                itemsIndexed(termos.keys.toList()) { _, codigo ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
                            marcados = if (codigo in marcados) marcados - codigo else marcados + codigo
                        }) {
                            Checkbox(checked = codigo in marcados, onCheckedChange = null)
                            Text("$codigo · ${descricao(codigo)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp))
                        }
                        OutlinedTextField(editados.value[codigo] ?: "", { novo -> editados.value = editados.value + (codigo to novo) },
                            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { aoSalvar(editados.value.filterKeys { it in marcados }.filterValues { it.isNotBlank() }) },
            enabled = marcados.isNotEmpty()) { Text("Salvar ${marcados.size}") } },
        dismissButton = { TextButton(onClick = aoDescartar) { Text("Descartar") } },
    )
}
