package br.com.orcamentorapido.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.orcamentorapido.core.Indice
import br.com.orcamentorapido.core.Resultado
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun ChipConfianca(confianca: String, modifier: Modifier = Modifier, rotulo: String = confianca) {
    val (fundo, texto) = coresConfianca(confianca)
    Text(rotulo, color = texto, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.background(fundo, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** Cartão com título, usado para agrupar cada parte de uma tela. */
@Composable
fun Secao(titulo: String, modifier: Modifier = Modifier, subtitulo: String? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(1.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (subtitulo != null) Text(subtitulo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            conteudo()
        }
    }
}

@Composable
fun LinhaProduto(r: Resultado, mostrarNota: Boolean = true, aoEscolher: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (aoEscolher != null) it.clickable(onClick = aoEscolher) else it }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.codigo, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp), color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(r.descricao, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (r.motivos.isNotEmpty()) Text(r.motivos.joinToString(", "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mostrarNota) Text("${r.pontos.toInt()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

/** Campo de busca no catálogo que procura enquanto digita, sem travar a tela. */
@Composable
fun BuscaCatalogo(
    indice: Indice?,
    rotulo: String = "Procurar no catálogo",
    textoInicial: String = "",
    limite: Int = 15,
    aoEscolher: ((Resultado) -> Unit)? = null,
    cabecalho: @Composable (String) -> Unit = {},
    rodape: @Composable (String, List<Resultado>) -> Unit = { _, _ -> },
) {
    var consulta by remember { mutableStateOf(textoInicial) }
    var resultados by remember { mutableStateOf<List<Resultado>>(emptyList()) }
    var buscando by remember { mutableStateOf(false) }
    LaunchedEffect(consulta, indice) {
        if (indice == null || consulta.isBlank()) { resultados = emptyList(); return@LaunchedEffect }
        buscando = true
        delay(200)            // espera parar de digitar
        resultados = withContext(Dispatchers.Default) { indice.buscar(consulta, limite) }
        buscando = false
    }
    OutlinedTextField(
        value = consulta, onValueChange = { consulta = it }, label = { Text(rotulo) }, singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (buscando) CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
            else if (consulta.isNotEmpty()) IconButton(onClick = { consulta = "" }) { Icon(Icons.Default.Clear, "Limpar") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth(),
    )
    if (consulta.isNotBlank() && !buscando && resultados.isEmpty()) {
        Text("Nada encontrado.", style = MaterialTheme.typography.bodySmall)
    }
    cabecalho(consulta)
    Column { resultados.forEach { r -> LinhaProduto(r, aoEscolher = aoEscolher?.let { { it(r) } }) } }
    rodape(consulta, resultados)
}

@Composable
fun Confirmar(titulo: String, texto: String, confirmar: String = "Confirmar", aoConfirmar: () -> Unit, aoFechar: () -> Unit) {
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text(titulo) },
        text = { Text(texto) },
        confirmButton = { TextButton(onClick = { aoConfirmar(); aoFechar() }) { Text(confirmar) } },
        dismissButton = { TextButton(onClick = aoFechar) { Text("Cancelar") } },
    )
}

@Composable
fun Vazio(texto: String) {
    Text(texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun Espaco(altura: Int = 8) = Spacer(Modifier.padding(top = altura.dp))
