package br.com.orcamentorapido.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import br.com.orcamentorapido.core.Parte
import br.com.orcamentorapido.core.Xlsx
import java.io.ByteArrayOutputStream
import java.io.File

/** Leitura de fotos e arquivos do pedido, e compartilhamento. */
object Arquivos {
    private const val LADO_MAXIMO = 2000

    fun nome(contexto: Context, uri: Uri): String {
        contexto.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
    }

    fun bytes(contexto: Context, uri: Uri): ByteArray =
        contexto.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalArgumentException("Não consegui abrir o arquivo.")

    /** Converte o arquivo escolhido no que vai para a IA: foto reduzida, PDF ou texto. */
    fun parte(contexto: Context, uri: Uri): Parte {
        val nome = nome(contexto, uri)
        val tipo = contexto.contentResolver.getType(uri) ?: ""
        val minusculo = nome.lowercase()
        return when {
            tipo.startsWith("image/") || minusculo.endsWith(".jpg") || minusculo.endsWith(".jpeg") || minusculo.endsWith(".png") ||
                minusculo.endsWith(".webp") || minusculo.endsWith(".heic") -> Parte.Imagem(nome, "image/jpeg", fotoReduzida(contexto, uri))
            tipo == "application/pdf" || minusculo.endsWith(".pdf") -> Parte.Pdf(nome, bytes(contexto, uri))
            minusculo.endsWith(".xlsx") -> Parte.Texto("Arquivo $nome:\n" + Xlsx.ler(bytes(contexto, uri)).joinToString("\n") { it.joinToString("\t") })
            else -> Parte.Texto("Arquivo $nome:\n" + br.com.orcamentorapido.core.Csv.decodificar(bytes(contexto, uri)))
        }
    }

    /** Foto em JPEG, no máximo 2000 px, já "em pé" (corrige a rotação da câmera). */
    fun fotoReduzida(contexto: Context, uri: Uri): ByteArray {
        val opcoes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contexto.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opcoes) }
        var amostra = 1
        while (maxOf(opcoes.outWidth, opcoes.outHeight) / (amostra * 2) >= LADO_MAXIMO) amostra *= 2
        var bitmap = contexto.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = amostra })
        } ?: throw IllegalArgumentException("Não consegui abrir a imagem.")
        val maior = maxOf(bitmap.width, bitmap.height)
        if (maior > LADO_MAXIMO) {
            val f = LADO_MAXIMO.toFloat() / maior
            bitmap = Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt(), (bitmap.height * f).toInt(), true)
        }
        val rotacao = contexto.contentResolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (rotacao != 0f) bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotacao) }, true)
        return ByteArrayOutputStream().use { saida -> bitmap.compress(Bitmap.CompressFormat.JPEG, 85, saida); saida.toByteArray() }
    }

    /** Arquivo temporário para a câmera gravar a foto. */
    fun novaFoto(contexto: Context): Uri {
        val pasta = File(contexto.cacheDir, "fotos").apply { mkdirs() }
        pasta.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        val arquivo = File(pasta, "foto_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(contexto, "${contexto.packageName}.arquivos", arquivo)
    }

    fun copiar(contexto: Context, rotulo: String, texto: String) {
        val cm = contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(rotulo, texto))
    }

    fun compartilharTexto(contexto: Context, texto: String, titulo: String = "Compartilhar") {
        val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, texto) }
        contexto.startActivity(Intent.createChooser(intent, titulo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun compartilharArquivo(contexto: Context, nome: String, bytes: ByteArray, mime: String, titulo: String = "Compartilhar") {
        val pasta = File(contexto.cacheDir, "compartilhar").apply { mkdirs() }
        pasta.listFiles()?.forEach { it.delete() }
        val arquivo = File(pasta, nome).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.arquivos", arquivo)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        contexto.startActivity(Intent.createChooser(intent, titulo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun abrirLink(contexto: Context, url: String) {
        contexto.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
