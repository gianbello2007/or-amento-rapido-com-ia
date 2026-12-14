package br.com.orcamentorapido.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.orcamentorapido.app.AppViewModel
import br.com.orcamentorapido.app.Arquivos
import br.com.orcamentorapido.core.Confianca
import br.com.orcamentorapido.core.ItemOrcamento
import br.com.orcamentorapido.core.Orcamento
import br.com.orcamentorapido.core.Parte
import br.com.orcamentorapido.core.formatarQuantidade
import br.com.orcamentorapido.core.formatarReais

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelaOrcamento(vm: AppViewModel) {
    val estado by vm.orcamento.collectAsStateWithLifecycle()
    val dados by vm.dados.collectAsStateWithLifecycle()
    val config by vm.configuracao.collectAsStateWithLifecycle()
    var editando by remember { mutableStateOf<Int?>(null) }
    var adicionando by remember { mutableStateOf(false) }
    var verHistorico by remember { mutableStateOf(false) }
    var confirmarNovo by remember { mutableStateOf(false) }
    val orc = estado.orcamento

    Column {
        TopAppBar(
            title = { Text("Orçamento") },
            actions = {
                IconButton(onClick = { verHistorico = true }) { Icon(Icons.Default.History, "Histórico") }
                if (orc != null || estado.texto.isNotBlank()) TextButton(onClick = {
                    if (orc != null && !estado.salvo) confirmarNovo = true else vm.novoOrcamento()
                }) { Text("Novo") }
            },
        )
        LazyColumn(
            Modifier.fillMaxWidth().imePadding(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { EntradaPedido(vm, estado.texto, estado.cliente, estado.anexos.map { it.nome to it.parte }, estado.ocupado,
                iaPronta = config.usarIa && config.temChave) }
            if (estado.ocupado) item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(estado.status.ifBlank { "Montando..." }, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick = vm::cancelarMontagem) { Text("Cancelar") }
                    }
                }
            }
            if (orc != null) {
                orc.avisos.forEach { aviso -> item { Aviso(aviso) } }
                item { Resumo(orc) }
                itemsIndexed(orc.itens, key = { i, it -> "$i-${it.pedido}-${it.codigo}" }) { i, item ->
                    CartaoItem(item) { editando = i }
                }
                item {
                    OutlinedButton(onClick = { adicionando = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Adicionar item")
                    }
                }
                item { ParaDigitar(orc, vm, estado.salvo) }
                if (orc.perguntas.isNotEmpty()) item {
                    Secao("Perguntar ao cliente") { orc.perguntas.forEach { Text("• $it") } }
                }
                if (orc.sugestoes.isNotEmpty()) item {
                    Secao("Sugestões (não lançadas)") { orc.sugestoes.forEach { Text("• $it") } }
                }
            } else if (!estado.ocupado) item {
                Dicas(dados == null)
            }
            item { Spacer(Modifier.navigationBarsPadding()) }
        }
    }

    val indice = dados?.indice
    editando?.let { pos ->
        val item = orc?.itens?.getOrNull(pos)
        if (item != null) ModalBottomSheet(onDismissRequest = { editando = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            EditorItem(item, indice, dados?.base, aoSalvar = { codigo, qtd, un -> vm.editarItem(pos, codigo, qtd, un); editando = null },
                aoRemover = { vm.removerItem(pos); editando = null })
        } else editando = null
    }
    if (adicionando) ModalBottomSheet(onDismissRequest = { adicionando = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        NovoItem(indice) { pedido, codigo, qtd -> vm.adicionarItem(pedido, codigo, qtd); adicionando = false }
    }
    if (verHistorico) ModalBottomSheet(onDismissRequest = { verHistorico = false }) {
        Historico(vm) { verHistorico = false }
    }
    if (confirmarNovo) Confirmar("Começar outro orçamento?", "Este orçamento ainda não foi salvo no histórico. Se começar outro, as correções dele não servem para a IA aprender.",
        "Começar outro", aoConfirmar = vm::novoOrcamento, aoFechar = { confirmarNovo = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntradaPedido(vm: AppViewModel, texto: String, cliente: String, anexos: List<Pair<String, Parte>>, ocupado: Boolean, iaPronta: Boolean) {
    val contexto = LocalContext.current
    var fotoPendente by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = fotoPendente
        if (ok && uri != null) vm.adicionarArquivos(listOf(Uri.parse(uri)))
        fotoPendente = null
    }
    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris -> if (uris.isNotEmpty()) vm.adicionarArquivos(uris) }
    val arquivo = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) vm.adicionarArquivos(uris) }

    Secao("Pedido do cliente", subtitulo = if (iaPronta) "Cole o texto, tire foto da lista ou anexe o PDF." else
        "Sem a IA, cole o pedido em texto (um item por linha). Configure a chave em Ajustes para ler fotos.") {
        OutlinedTextField(
            value = texto, onValueChange = vm::mudarTexto, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            placeholder = { Text("Ex.:\n10 disjuntor 2P 20A\n100m cabo 2,5 azul\n3 prensa cabo PG21") },
            enabled = !ocupado,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                val uri = Arquivos.novaFoto(contexto); fotoPendente = uri.toString(); camera.launch(uri)
            }, enabled = !ocupado, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(4.dp)); Text("Foto", maxLines = 1, softWrap = false) }
            FilledTonalButton(onClick = { galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !ocupado, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { Icon(Icons.Default.Image, null); Spacer(Modifier.width(4.dp)); Text("Galeria", maxLines = 1, softWrap = false) }
            FilledTonalButton(onClick = { arquivo.launch(arrayOf("application/pdf", "text/*", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) },
                enabled = !ocupado, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { Icon(Icons.Default.AttachFile, null); Spacer(Modifier.width(4.dp)); Text("Arquivo", maxLines = 1, softWrap = false) }
        }
        if (anexos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            anexos.forEachIndexed { i, (nome, parte) ->
                InputChip(selected = false, onClick = { vm.removerAnexo(i) }, label = { Text(nome, maxLines = 1) },
                    leadingIcon = { Icon(when (parte) { is Parte.Imagem -> Icons.Default.Image; is Parte.Pdf -> Icons.Default.PictureAsPdf; else -> Icons.Default.Description }, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Default.Close, "Remover", Modifier.size(18.dp)) })
            }
        }
        OutlinedTextField(value = cliente, onValueChange = vm::mudarCliente, label = { Text("Cliente (opcional)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), enabled = !ocupado)
        Button(onClick = vm::montar, enabled = !ocupado && (texto.isNotBlank() || anexos.isNotEmpty()), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Default.Bolt, null); Spacer(Modifier.width(6.dp))
            Text(if (iaPronta) "Montar orçamento com IA" else "Montar orçamento", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Aviso(texto: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(8.dp)); Text(texto, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Resumo(orc: Orcamento) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${orc.itens.size} itens", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterVertically))
        Confianca.TODAS.forEach { c ->
            val n = orc.itens.count { it.confianca == c }
            if (n > 0) ChipConfianca(c, Modifier.align(Alignment.CenterVertically), rotulo = "$c: $n")
        }
    }
    val pendentes = orc.itens.count { it.confianca == Confianca.CONFERIR || it.confianca == Confianca.NAO_ACHEI }
    Text(if (pendentes > 0) "Toque num item para conferir ou trocar o código ($pendentes para conferir)." else "Toque num item para trocar o código ou a quantidade.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CartaoItem(item: ItemOrcamento, aoTocar: () -> Unit) {
    val (fundo, _) = coresConfianca(item.confianca)
    Card(Modifier.fillMaxWidth().clickable(onClick = aoTocar), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(1.dp)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            // faixa colorida com a cor da confiança
            Box(Modifier.width(6.dp).fillMaxHeight().background(fundo))
            Column(Modifier.padding(12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.pedido, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    ChipConfianca(item.confianca)
                }
                Row(verticalAlignment = Alignment.Top) {
                    Text("${formatarQuantidade(item.quantidade)} ${item.unidade}".trim(), fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (item.codigo.isEmpty()) "— sem código —" else item.codigo, fontWeight = FontWeight.Bold,
                            color = if (item.codigo.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        if (item.descricao.isNotEmpty()) Text(item.descricao, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item.total?.let { Text("${formatarReais(item.precoMedio ?: 0.0)} × ${formatarQuantidade(item.quantidade)} = ${formatarReais(it)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (item.conferir.isNotBlank()) Text(item.conferir, style = MaterialTheme.typography.bodySmall, maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = if (item.confianca == Confianca.ALTA) MaterialTheme.colorScheme.onSurfaceVariant else coresConfianca(item.confianca).second)
            }
        }
    }
}

@Composable
private fun ParaDigitar(orc: Orcamento, vm: AppViewModel, salvo: Boolean) {
    val contexto = LocalContext.current
    val lista = orc.paraDigitar()
    Secao("Para digitar no sistema", subtitulo = "código;quantidade") {
        Text(lista.ifBlank { "(vazio)" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
        orc.total?.let { Text("Total estimado (preço médio): ${formatarReais(it)}", fontWeight = FontWeight.Bold) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Arquivos.copiar(contexto, "Orçamento", lista); }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text("Copiar")
            }
            FilledTonalButton(onClick = { Arquivos.compartilharTexto(contexto, orc.comoTexto(), "Enviar orçamento") }, modifier = Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Filled.Send, null); Spacer(Modifier.width(4.dp)); Text("Enviar")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = vm::compartilharExcel, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.TableChart, null); Spacer(Modifier.width(4.dp)); Text("Excel")
            }
            Button(onClick = vm::salvarOrcamento, enabled = !salvo, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Save, null); Spacer(Modifier.width(4.dp)); Text(if (salvo) "Salvo" else "Salvar")
            }
        }
        Text("Salvar guarda o orçamento no histórico. Os códigos que você corrigiu viram aprendizado em \"Aprimorar\".",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Dicas(carregando: Boolean) {
    Secao("Como usar") {
        if (carregando) { Text("Carregando catálogo..."); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        Text("1. Cole o pedido, tire uma foto da lista ou use \"Compartilhar\" no WhatsApp e escolha este app.")
        Text("2. Toque em Montar orçamento.")
        Text("3. Confira os itens laranja e vermelhos. Toque num item para trocar o código.")
        Text("4. Copie a lista código;quantidade e digite no sistema. Depois toque em Salvar.")
    }
}

@Composable
private fun EditorItem(
    item: ItemOrcamento,
    indice: br.com.orcamentorapido.core.Indice?,
    base: br.com.orcamentorapido.core.Base?,
    aoSalvar: (String, Double, String) -> Unit,
    aoRemover: () -> Unit,
) {
    var codigo by remember { mutableStateOf(item.codigo) }
    var qtd by remember { mutableStateOf(formatarQuantidade(item.quantidade)) }
    var un by remember { mutableStateOf(item.unidade) }
    val produto = base?.produto(codigo)
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(item.pedido, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (item.conferir.isNotBlank()) Text(item.conferir, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(qtd, { qtd = it }, label = { Text("Quantidade") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(un, { un = it }, label = { Text("Un") }, singleLine = true, modifier = Modifier.weight(0.6f))
            OutlinedTextField(codigo, { codigo = it.trim() }, label = { Text("Código") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = codigo.isNotEmpty() && produto == null)
        }
        Text(when {
            codigo.isEmpty() -> "Sem código: o item não vai para a lista de digitar."
            produto == null -> "Código $codigo não existe no catálogo."
            else -> produto.descricao
        }, color = if (codigo.isNotEmpty() && produto == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold)
        val quantidade = qtd.replace(",", ".").toDoubleOrNull()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = aoRemover, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(4.dp)); Text("Remover") }
            Button(onClick = { aoSalvar(codigo, quantidade ?: item.quantidade, un) }, enabled = quantidade != null && (codigo.isEmpty() || produto != null),
                modifier = Modifier.weight(1f)) { Text("Salvar") }
        }
        if (base != null && item.candidatos.isNotEmpty()) {
            Text("Candidatos da busca", style = MaterialTheme.typography.titleSmall)
            item.candidatos.mapNotNull { base.produto(it) }.forEach { p ->
                LinhaProduto(br.com.orcamentorapido.core.Resultado(p, 0.0), mostrarNota = false) { codigo = p.codigo }
            }
        }
        Text("Procurar outro produto", style = MaterialTheme.typography.titleSmall)
        BuscaCatalogo(indice, textoInicial = "", aoEscolher = { codigo = it.codigo })
    }
}

@Composable
private fun NovoItem(indice: br.com.orcamentorapido.core.Indice?, aoAdicionar: (String, String, Double) -> Unit) {
    var qtd by remember { mutableStateOf("1") }
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Adicionar item", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(qtd, { qtd = it }, label = { Text("Quantidade") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        Text("Toque no produto para adicionar:", style = MaterialTheme.typography.bodySmall)
        BuscaCatalogo(indice, aoEscolher = { r -> aoAdicionar(r.descricao, r.codigo, qtd.replace(",", ".").toDoubleOrNull() ?: 1.0) })
    }
}

@Composable
private fun Historico(vm: AppViewModel, aoFechar: () -> Unit) {
    val lista by vm.historico.collectAsStateWithLifecycle()
    var apagar by remember { mutableStateOf<Orcamento?>(null) }
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text("Orçamentos salvos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (lista.isEmpty()) Vazio("Nenhum orçamento salvo ainda.")
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            itemsIndexed(lista, key = { _, o -> o.id }) { _, o ->
                Row(Modifier.fillMaxWidth().clickable { vm.abrirDoHistorico(o); aoFechar() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.cliente.ifBlank { "Sem nome" }, fontWeight = FontWeight.SemiBold)
                        Text("${o.criadoEm.replace('T', ' ').take(16)} · ${o.itens.size} itens" +
                            (o.itens.count { it.corrigido }.takeIf { it > 0 }?.let { " · $it corrigidos" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { apagar = o }) { Icon(Icons.Default.Delete, "Apagar") }
                }
                HorizontalDivider()
            }
        }
    }
    apagar?.let { o -> Confirmar("Apagar orçamento?", "O orçamento de ${o.cliente.ifBlank { o.criadoEm.take(10) }} sai do histórico.", "Apagar",
        aoConfirmar = { vm.apagarDoHistorico(o.id) }, aoFechar = { apagar = null }) }
}
