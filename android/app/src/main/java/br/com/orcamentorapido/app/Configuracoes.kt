package br.com.orcamentorapido.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import br.com.orcamentorapido.core.Modelos
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Preferências do app. A chave da API fica criptografada com uma chave do
 * Android Keystore (presa a este celular; nem um backup consegue lê-la).
 */
class Configuracoes(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("configuracoes", Context.MODE_PRIVATE)

    var modelo: String
        get() = prefs.getString("modelo", Modelos.PADRAO) ?: Modelos.PADRAO
        set(v) = prefs.edit().putString("modelo", v).apply()

    var esforco: String
        get() = prefs.getString("esforco", "medium") ?: "medium"
        set(v) = prefs.edit().putString("esforco", v).apply()

    var usarIa: Boolean
        get() = prefs.getBoolean("usar_ia", true)
        set(v) = prefs.edit().putBoolean("usar_ia", v).apply()

    var chaveApi: String
        get() = prefs.getString("chave", null)?.let { runCatching { decifrar(it) }.getOrNull() } ?: ""
        set(v) {
            if (v.isBlank()) prefs.edit().remove("chave").apply()
            else prefs.edit().putString("chave", cifrar(v.trim())).apply()
        }

    val temChave: Boolean get() = chaveApi.isNotBlank()

    // ------------------------------------------------------------------ //
    private val apelido = "chave_api_orcamento"

    private fun segredo(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(apelido, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gerador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gerador.init(KeyGenParameterSpec.Builder(apelido, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return gerador.generateKey()
    }

    private fun cifrar(texto: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, segredo()) }
        val dados = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(dados, Base64.NO_WRAP)
    }

    private fun decifrar(salvo: String): String {
        val (iv, dados) = salvo.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, segredo(), GCMParameterSpec(128, iv)) }
        return String(c.doFinal(dados), Charsets.UTF_8)
    }
}
