package br.com.orcamentorapido.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.orcamentorapido.app.AppViewModel
import br.com.orcamentorapido.app.Arquivos
import br.com.orcamentorapido.app.BuildConfig
import br.com.orcamentorapido.app.ImportacaoCatalogo
import br.com.orcamentorapido.app.Repositorio
import br.com.orcamentorapido.core.CampoRelatorio
import br.com.orcamentorapido.core.Modelos

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelaConfig(vm: AppViewModel) {
    val config by vm.configuracao.collectAsStateWithLifecycle()
    val dados by vm.dados.collectAsStateWithLifecycle()
    val importacao by vm.importacao.collectAsStateWithLifecycle()
    val atualizacao by vm.atualizacao.collectAsStateWithLifecycle()
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var confirmarPadrao by remember { mutableStateOf(false) }

    val relatorio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::lerRelatorioDeVendas) }
    val importarDados = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importarArquivoDeDados) }

    Column {
        TopAppBar(title = { Text("Ajustes") })
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SecaoIa(vm, config.temChave, config.usarIa, config.modelo, config.esforco) }
            item {
                Secao("Catálogo", subtitulo = "Puxe o relatório de vendas do sistema (Excel .xlsx ou CSV), a cada 3 ou 6 meses. O catálogo é refeito do mais vendido para o menos vendido.") {
                    val base = dados?.base
                    Text("${base?.produtos?.size ?: 0} produtos · ${if (base?.temPrecos == true) "com preço médio" else "sem preços"}",
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { relatorio.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Importar relatório de vendas") }
                }
            }
            item {
                Secao("Dados e backup", subtitulo = "Tudo fica só neste celular. Faça backup de vez em quando (Drive, WhatsApp, e-mail). Os arquivos são os mesmos CSV do programa do computador.") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::exportarBackup, modifier = Modifier.weight(1f)) { Text("Fazer backup") }
                        FilledTonalButton(onClick = { importarDados.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Restaurar / importar") }
                    }
                    Text("\"Restaurar / importar\" aceita o .zip do backup ou um CSV do computador (ex.: regras_da_loja.csv).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.exportarCsv(Repositorio.REGRAS) }, modifier = Modifier.weight(1f)) { Text("Enviar regras") }
                        OutlinedButton(onClick = { vm.exportarCsv(Repositorio.SINONIMOS) }, modifier = Modifier.weight(1f)) { Text("Enviar sinônimos") }
                    }
                    TextButton(onClick = { confirmarPadrao = true }) { Text("Voltar dados ao padrão do app", color = MaterialTheme.colorScheme.error) }
                }
            }
            item {
                Secao("Atualização do app", subtitulo = "Versão instalada: ${BuildConfig.VERSION_NAME}. As atualizações mantêm seus dados.") {
                    atualizacao?.let { Text(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = vm::procurarAtualizacao, modifier = Modifier.weight(1f)) { Text("Procurar versão nova") }
                        if (vm.temLinkAtualizacao) Button(onClick = vm::baixarAtualizacao, modifier = Modifier.weight(1f)) { Text("Baixar") }
                    }
                    TextButton(onClick = { Arquivos.abrirLink(contexto, br.com.orcamentorapido.app.Atualizacao.PAGINA) }) { Text("Ver todas as versões no GitHub") }
                }
            }
        }
    }

    importacao?.let { ImportarCatalogo(vm, it) }
    if (confirmarPadrao) Confirmar("Voltar ao padrão?", "Catálogo, regras, sinônimos, termos e casos de teste voltam a ser os que vieram com o app. " +
        "O que você criou no celular será perdido (faça um backup antes). O histórico de orçamentos fica.", "Voltar ao padrão",
        aoConfirmar = vm::restaurarPadrao, aoFechar = { confirmarPadrao = false })
}

@Composable
private fun SecaoIa(vm: AppViewModel, temChave: Boolean, usarIa: Boolean, modelo: String, esforco: String) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var chave by remember { mutableStateOf("") }
    var mostrar by remember { mutableStateOf(false) }
    Secao("IA (Claude)", subtitulo = "A IA lê fotos e PDF e escolhe melhor os códigos. Sem ela, o app usa só a busca do celular.") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Usar IA nos orçamentos", Modifier.weight(1f))
            Switch(checked = usarIa, onCheckedChange = vm::mudarUsarIa)
        }
        Text(if (temChave) "✅ Chave configurada." else "Nenhuma chave configurada.", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = chave, onValueChange = { chave = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(if (temChave) "Trocar a chave da API" else "Chave da API (sk-ant-...)") },
            visualTransformation = if (mostrar) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { mostrar = !mostrar }) { Icon(if (mostrar) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Mostrar") } },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.salvarChave(chave); chave = "" }, enabled = chave.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Salvar chave") }
            OutlinedButton(onClick = vm::testarIa, enabled = temChave && usarIa, modifier = Modifier.weight(1f)) { Text("Testar") }
        }
        if (temChave) TextButton(onClick = { vm.salvarChave("") }) { Text("Apagar a chave", color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = { Arquivos.abrirLink(contexto, "https://platform.claude.com/settings/keys") }) { Text("Criar uma chave em platform.claude.com") }

        Text("Modelo", fontWeight = FontWeight.SemiBold)
        Modelos.OPCOES.forEach { (id, nome) ->
            Row(Modifier.fillMaxWidth().clickable { vm.mudarModelo(id) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = modelo == id, onClick = { vm.mudarModelo(id) }); Text(nome)
            }
        }
        Text("Capricho da IA", fontWeight = FontWeight.SemiBold)
        val nomes = mapOf("low" to "Rápido", "medium" to "Normal", "high" to "Caprichado")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Modelos.ESFORCOS.forEach { e ->
                Row(Modifier.clickable { vm.mudarEsforco(e) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = esforco == e, onClick = { vm.mudarEsforco(e) }); Text(nomes[e] ?: e)
                }
            }
        }
        Text("Mais preciso e caprichado = um pouco mais lento e caro. \"Normal\" com o Opus é o recomendado.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ImportarCatalogo(vm: AppViewModel, imp: ImportacaoCatalogo) {
    var manter by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = vm::cancelarImportacao,
        title = { Text("Catálogo novo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(imp.nomeArquivo, style = MaterialTheme.typography.bodySmall)
                Text("Confira as colunas do relatório:", fontWeight = FontWeight.SemiBold)
                CampoRelatorio.entries.forEach { campo ->
                    SeletorColuna(campo.rotulo, imp.tabela.colunas, imp.colunas[campo]) { escolhida ->
                        vm.escolherColunas(imp.nomeArquivo, imp.tabela, imp.colunas + (campo to escolhida))
                    }
                }
                imp.erro?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                imp.novo?.let { novo ->
                    val dif = imp.diferenca
                    Text("${novo.size} produtos no relatório", fontWeight = FontWeight.Bold)
                    if (dif != null) {
                        Text("Novos: ${dif.novos.size} · Saíram: ${dif.removidos.size} · Descrição mudou: ${dif.descricaoMudou.size}")
                        if (dif.regrasSemProduto.isNotEmpty()) Text("Atenção: regras citam produtos que saíram: " +
                            dif.regrasSemProduto.joinToString("; ") { "${it.first.quando} (${it.second})" }, color = MaterialTheme.colorScheme.error)
                    }
                    Text("Mais vendidos:", fontWeight = FontWeight.SemiBold)
                    novo.take(8).forEach { Text("${it.posicao}. ${it.codigo} ${it.descricao}", style = MaterialTheme.typography.bodySmall) }
                    Row(Modifier.clickable { manter = !manter }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = manter, onCheckedChange = { manter = it })
                        Text("Manter no fim os produtos que não venderam neste período", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { vm.aplicarCatalogo(manter) }, enabled = imp.novo != null) { Text("Salvar catálogo") } },
        dismissButton = { TextButton(onClick = vm::cancelarImportacao) { Text("Cancelar") } },
    )
}

@Composable
private fun SeletorColuna(rotulo: String, colunas: List<String>, atual: String?, aoEscolher: (String?) -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(rotulo, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(4.dp))
        Column {
            OutlinedButton(onClick = { aberto = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text(atual ?: "(nenhuma)", maxLines = 1) }
            DropdownMenu(expanded = aberto, onDismissRequest = { aberto = false }) {
                DropdownMenuItem(text = { Text("(nenhuma)") }, onClick = { aoEscolher(null); aberto = false })
                colunas.forEach { c -> DropdownMenuItem(text = { Text(c) }, onClick = { aoEscolher(c); aberto = false }) }
            }
        }
    }
    Spacer(Modifier.padding(top = 2.dp))
}
