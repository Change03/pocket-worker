package dev.pocketworker.agent.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pocket-worker", Context.MODE_PRIVATE)

    var ownerConfirmation: Boolean
        get() = prefs.getBoolean("direct.ownerConfirmation", true)
        set(value) { prefs.edit().putBoolean("direct.ownerConfirmation", value).apply() }

    private fun key(): SecretKey = synchronized(SecureStore::class.java) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey("pocket-worker-v1", null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("pocket-worker-v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun get(name: String, fallback: String = ""): String {
        val encoded = prefs.getString(name, null) ?: return fallback
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            updateAAD(name.toByteArray())
            doFinal(bytes, 12, bytes.size - 12).decodeToString()
        }
    }

    fun put(name: String, value: String) = putAll(mapOf(name to value))

    fun putAll(changes: Map<String,String>) {
        val edit=prefs.edit()
        for((name,value) in changes) {
            if(value.isEmpty()) { edit.remove(name); continue }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,key())
            cipher.updateAAD(name.toByteArray())
            val encoded=Base64.encodeToString(cipher.iv+cipher.doFinal(value.toByteArray()),Base64.NO_WRAP)
            edit.putString(name,encoded)
        }
        check(edit.commit())
    }
}
