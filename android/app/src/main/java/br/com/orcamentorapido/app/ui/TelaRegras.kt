package br.com.orcamentorapido.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.orcamentorapido.app.AppViewModel
import br.com.orcamentorapido.app.Dados
import br.com.orcamentorapido.core.Regra
import br.com.orcamentorapido.core.Sinonimo
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelaRegras(vm: AppViewModel) {
    val dados by vm.dados.collectAsStateWithLifecycle()
    var aba by rememberSaveable { mutableIntStateOf(0) }
    val abas = listOf("Testar busca", "Regras", "Sinônimos", "Precisão")
    Column {
        TopAppBar(title = { Text("Regras e precisão") })
        PrimaryScrollableTabRow(selectedTabIndex = aba, edgePadding = 8.dp) {
            abas.forEachIndexed { i, t -> Tab(selected = aba == i, onClick = { aba = i }, text = { Text(t) }) }
        }
        val d = dados
        if (d == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
        when (aba) {
            0 -> AbaTestarBusca(vm, d)
            1 -> AbaRegras(vm, d)
            2 -> AbaSinonimos(vm, d)
            else -> AbaPrecisao(vm, d)
        }
    }
}

@Composable
private fun AbaTestarBusca(vm: AppViewModel, d: Dados) {
    var guardar by remember { mutableStateOf<Pair<String, String>?>(null) }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Secao("Como o cliente pediria?", subtitulo = "Veja o que a busca acha. Toque num produto para guardar como caso de teste (pedido → código certo).") {
                BuscaCatalogo(d.indice, rotulo = "Ex.: disj 2p 20a", aoEscolher = null, cabecalho = { consulta ->
                    val regras = remember(consulta, d) { if (consulta.isBlank()) emptyList() else d.indice.buscarRegras(consulta) }
                    regras.forEach { r ->
                        Text("📌 Regra (${r.pontos.toInt()}): ${r.regra.quando} → ${r.regra.lancar}. ${r.regra.observacao}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }) { consulta, resultados ->
                    if (resultados.isNotEmpty()) {
                        Text("O certo é outro? Toque para guardar o caso de teste:", style = MaterialTheme.typography.bodySmall)
                        resultados.take(5).forEach { r ->
                            TextButton(onClick = { guardar = consulta to r.codigo }) { Text("Certo é ${r.codigo}", maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
    guardar?.let { (pedido, codigo) ->
        Confirmar("Guardar caso de teste?", "Quando o cliente pedir \"$pedido\", o certo é $codigo ${d.base.produto(codigo)?.descricao ?: ""}.",
            "Guardar", aoConfirmar = { vm.adicionarTeste(pedido, codigo) }, aoFechar = { guardar = null })
    }
}

private fun hoje() = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AbaRegras(vm: AppViewModel, d: Dados) {
    var editando by remember { mutableStateOf<Pair<Int?, Regra>?>(null) }
    var filtro by remember { mutableStateOf("") }
    Scaffold(floatingActionButton = {
        ExtendedFloatingActionButton(onClick = { editando = null to Regra("", "", "", "Você (${hoje()})") },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nova regra") })
    }) { pad ->
        val lista = d.validacao.withIndex().filter { (_, v) ->
            filtro.isBlank() || listOf(v.regra.quando, v.regra.lancar, v.regra.observacao).any { it.contains(filtro, ignoreCase = true) }
        }
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("As regras valem mais que o catálogo. Termine com \"?\" para marcar uma regra pendente.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(filtro, { filtro = it }, label = { Text("Filtrar regras (${d.validacao.size})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val problemas = d.validacao.count { !it.ok }
                if (problemas > 0) Text("$problemas regra(s) precisam de atenção.", color = MaterialTheme.colorScheme.error)
            }
            itemsIndexed(lista, key = { _, iv -> iv.index }) { _, (i, v) ->
                Secao(v.regra.quando, modifier = Modifier.clickable { editando = i to v.regra }) {
                    Text("Lançar: ${v.regra.lancar}", fontWeight = FontWeight.SemiBold)
                    if (v.regra.observacao.isNotBlank()) Text(v.regra.observacao, style = MaterialTheme.typography.bodySmall)
                    v.produtos.forEachIndexed { k, p -> Text("${v.codigos[k]} · $p", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(v.regra.origem, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        ChipConfianca(if (v.ok) "Alta" else "Conferir", rotulo = v.situacao)
                    }
                }
            }
        }
    }
    editando?.let { (pos, regra) -> EditorRegra(regra, d, aoSalvar = { vm.salvarRegra(pos, it); editando = null },
        aoApagar = pos?.let { p -> { vm.apagarRegra(p); editando = null } }, aoFechar = { editando = null }) }
}

@Composable
private fun EditorRegra(regra: Regra, d: Dados, aoSalvar: (Regra) -> Unit, aoApagar: (() -> Unit)?, aoFechar: () -> Unit) {
    var quando by remember { mutableStateOf(regra.quando) }
    var lancar by remember { mutableStateOf(regra.lancar) }
    var obs by remember { mutableStateOf(regra.observacao) }
    var origem by remember { mutableStateOf(regra.origem) }
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text(if (regra.quando.isEmpty()) "Nova regra" else "Editar regra") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(quando, { quando = it }, label = { Text("Quando o cliente pede") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(lancar, { lancar = it }, label = { Text("Lançar (código ou instrução)") }, modifier = Modifier.fillMaxWidth())
                val codigos = Regex("\\d{1,6}").findAll(lancar).map { it.value }.toList()
                codigos.forEach { c ->
                    val p = d.base.produto(c)
                    Text(if (p != null) "$c · ${p.descricao}" else "$c não existe no catálogo", style = MaterialTheme.typography.bodySmall,
                        color = if (p != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(obs, { obs = it }, label = { Text("Regra / observação") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(origem, { origem = it }, label = { Text("Vem de") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { aoSalvar(Regra(quando.trim(), lancar.trim(), obs.trim(), origem.trim())) }, enabled = quando.isNotBlank() && lancar.isNotBlank()) { Text("Salvar") } },
        dismissButton = {
            Row {
                if (aoApagar != null) TextButton(onClick = aoApagar) { Text("Apagar", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = aoFechar) { Text("Cancelar") }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AbaSinonimos(vm: AppViewModel, d: Dados) {
    var editando by remember { mutableStateOf<Pair<Int?, Sinonimo>?>(null) }
    var verSugestoes by remember { mutableStateOf(false) }
    Scaffold(floatingActionButton = {
        ExtendedFloatingActionButton(onClick = { editando = null to Sinonimo("", "") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Novo") })
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 88.dp)) {
            item {
                Text("Cada termo também procura o que ele significa: \"disj\" acha \"disjuntor\", \"enforca gato\" acha \"abraçadeira nylon\".",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { verSugestoes = true }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text("Ver abreviações do catálogo sem sinônimo")
                }
            }
            itemsIndexed(d.base.sinonimos) { i, s ->
                Row(Modifier.fillMaxWidth().clickable { editando = i to s }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.termo, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.4f))
                    Text("→ ${s.significa}", modifier = Modifier.weight(0.6f))
                }
                HorizontalDivider()
            }
        }
    }
    editando?.let { (pos, s) ->
        var termo by remember(s) { mutableStateOf(s.termo) }
        var significa by remember(s) { mutableStateOf(s.significa) }
        var obs by remember(s) { mutableStateOf(s.observacao) }
        AlertDialog(
            onDismissRequest = { editando = null },
            title = { Text(if (pos == null) "Novo sinônimo" else "Editar sinônimo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(termo, { termo = it }, label = { Text("Termo (como o cliente escreve)") }, singleLine = true)
                    OutlinedTextField(significa, { significa = it }, label = { Text("Significa (palavra do catálogo)") }, singleLine = true)
                    OutlinedTextField(obs, { obs = it }, label = { Text("Observação") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = { vm.salvarSinonimo(pos, Sinonimo(termo.trim(), significa.trim(), obs.trim())); editando = null },
                enabled = termo.isNotBlank() && significa.isNotBlank()) { Text("Salvar") } },
            dismissButton = {
                Row {
                    if (pos != null) TextButton(onClick = { vm.apagarSinonimo(pos); editando = null }) { Text("Apagar", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { editando = null }) { Text("Cancelar") }
                }
            },
        )
    }
    if (verSugestoes) {
        val sugestoes = remember(d) { vm.sugestoesSinonimos() }
        val escolhidos = remember { mutableStateOf(setOf<String>()) }
        AlertDialog(
            onDismissRequest = { verSugestoes = false },
            title = { Text("Abreviações sem sinônimo") },
            text = {
                LazyColumn {
                    if (sugestoes.isEmpty()) item { Vazio("Nenhuma abreviação pendente.") }
                    itemsIndexed(sugestoes) { _, s ->
                        val marcado = s.termo in escolhidos.value
                        Row(Modifier.fillMaxWidth().clickable(enabled = s.significa.isNotEmpty()) {
                            escolhidos.value = if (marcado) escolhidos.value - s.termo else escolhidos.value + s.termo
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(checked = marcado, onCheckedChange = null, enabled = s.significa.isNotEmpty())
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text("${s.termo} = ${s.significa.ifEmpty { "?" }}  (${s.vezes}×)", fontWeight = FontWeight.SemiBold)
                                Text(s.exemplos, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = {
                vm.adicionarSinonimos(sugestoes.filter { it.termo in escolhidos.value }.map { Sinonimo(it.termo, it.significa, "Sugerido pelo catálogo") })
                verSugestoes = false
            }, enabled = escolhidos.value.isNotEmpty()) { Text("Adicionar ${escolhidos.value.size}") } },
            dismissButton = { TextButton(onClick = { verSugestoes = false }) { Text("Fechar") } },
        )
    }
}

@Composable
private fun AbaPrecisao(vm: AppViewModel, d: Dados) {
    val av = d.avaliacao
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Secao("Precisão da busca", subtitulo = "Mede a busca com os casos de teste (pedido → código certo). Quanto mais casos, mais confiável a medida.") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Numero("Casos", "${av.total}")
                    Numero("De primeira", "${av.percentual(1)}%")
                    Numero("Entre os 3", "${av.percentual(3)}%")
                }
                OutlinedButton(onClick = vm::virarTestes, modifier = Modifier.fillMaxWidth()) { Text("Criar casos a partir dos orçamentos salvos") }
            }
        }
        if (av.falhas.isNotEmpty()) item {
            Text("Onde a busca erra — melhore com um sinônimo, um termo de busca ou uma regra:", fontWeight = FontWeight.SemiBold)
        }
        itemsIndexed(av.falhas) { _, r ->
            Secao(r.teste.pedido) {
                Text("Esperado: ${r.teste.codigoEsperado} ${d.base.produto(r.teste.codigoEsperado)?.descricao ?: "(não existe mais)"}")
                Text("Busca achou: ${r.primeiroCodigo} ${r.primeiraDescricao} (posição do certo: ${r.posicao ?: "fora do top 10"})",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        item { Text("Todos os casos de teste", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
        itemsIndexed(d.testes) { _, t ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.pedido)
                    Text("${t.codigoEsperado} · ${t.origem}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { vm.apagarTeste(t) }) { Icon(Icons.Default.Delete, "Apagar caso") }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Numero(rotulo: String, valor: String) {
    Column {
        Text(valor, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(rotulo, style = MaterialTheme.typography.bodySmall)
    }
}
