package br.com.orcamentorapido.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import br.com.orcamentorapido.core.Confianca

private val Esquema = lightColorScheme(
    primary = Color(0xFF1F3A6E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE3F0),
    onPrimaryContainer = Color(0xFF0E1E3D),
    secondary = Color(0xFFB8860B),
    secondaryContainer = Color(0xFFFFF1C7),
    onSecondaryContainer = Color(0xFF3D2E00),
    background = Color(0xFFF8F9FC),
    surface = Color(0xFFF8F9FC),
    surfaceVariant = Color(0xFFE7EAF1),
    error = Color(0xFFB3261E),
)

@Composable
fun TemaApp(conteudo: @Composable () -> Unit) = MaterialTheme(colorScheme = Esquema, content = conteudo)

/** Cor de fundo e de texto de cada confiança (as mesmas do Excel). */
fun coresConfianca(confianca: String): Pair<Color, Color> = when (confianca) {
    Confianca.ALTA -> Color(0xFFC6EFCE) to Color(0xFF0B5A1E)
    Confianca.MEDIA -> Color(0xFFFFEB9C) to Color(0xFF6B5200)
    Confianca.CONFERIR -> Color(0xFFF8CBAD) to Color(0xFF7A2E00)
    else -> Color(0xFFFFC7CE) to Color(0xFF8A0010)
}
