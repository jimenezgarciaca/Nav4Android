package io.github.jimenezgarciaca.nav4android.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra las credenciales (contraseña y token de Subsonic) con una clave AES de Android
 * Keystore, que no sale del dispositivo. Los valores cifrados llevan el prefijo [PREFIX];
 * un valor sin prefijo se trata como texto plano heredado y se devuelve tal cual.
 */
object CredentialCipher {
    private const val TAG = "CredentialCipher"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "nav4android_credentials"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
    private const val TAG_LENGTH_BITS = 128
    private const val PREFIX = "enc1:"

    /** Si [value] ya está cifrado (o vacío): lo que no, es texto plano de una versión anterior. */
    @JvmStatic
    fun isEncrypted(value: String?): Boolean = value.isNullOrEmpty() || value.startsWith(PREFIX)

    @JvmStatic
    fun encrypt(plain: String?): String? {
        if (plain.isNullOrEmpty() || plain.startsWith(PREFIX)) return plain
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
        } catch (e: Exception) {
            // Sin Keystore operativo se guarda como antes para no dejar al usuario sin acceso.
            Log.e(TAG, "No se pudo cifrar la credencial", e)
            plain
        }
    }

    @JvmStatic
    fun decrypt(value: String?): String? {
        if (value.isNullOrEmpty() || !value.startsWith(PREFIX)) return value
        return try {
            val data = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(TAG_LENGTH_BITS, data, 0, IV_LENGTH)
            )
            String(cipher.doFinal(data, IV_LENGTH, data.size - IV_LENGTH), Charsets.UTF_8)
        } catch (e: Exception) {
            // Clave perdida (p. ej. datos restaurados en otro dispositivo): obliga a volver a iniciar sesión.
            Log.e(TAG, "No se pudo descifrar la credencial", e)
            null
        }
    }

    // Sincronizado: dos hilos sin clave aún generarían cada uno la suya con el mismo alias y lo
    // cifrado con la primera no se podría descifrar (al arrancar cifran el hilo principal y el de
    // los servidores guardados).
    @Synchronized
    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
