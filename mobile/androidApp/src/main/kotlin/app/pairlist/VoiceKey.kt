package app.pairlist

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.pairlist.shared.ApiError
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val alias = "pairlist-voice"
private const val provider = "AndroidKeyStore"
private const val transformation = "AES/GCM/NoPadding"
private const val ivSize = 12

// Android excludes noBackupFilesDir from backup and device transfer. Exports copy only SQLite.
private fun voiceKeyFile(context: Context) = File(context.noBackupFilesDir, "voice-key.bin")

private fun keyStore() = KeyStore.getInstance(provider).apply { load(null) }

fun readVoiceKey(context: Context): String? = runCatching {
	val data = voiceKeyFile(context).readBytes()
	val key = keyStore().getKey(alias, null) as? SecretKey ?: return null
	val cipher = Cipher.getInstance(transformation)
	cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, ivSize))
	cipher.doFinal(data, ivSize, data.size - ivSize).decodeToString()
}.getOrNull()

// Repo serializes key reads and writes with the settings that belong to the key.
fun writeVoiceKey(context: Context, key: String?) {
	try {
		val file = voiceKeyFile(context)
		val store = keyStore()
		if (key == null) {
			store.deleteEntry(alias)
			Files.deleteIfExists(file.toPath())
			return
		}
		val secret = store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, provider).run {
			init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
				.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
				.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
				.setKeySize(256)
				.build())
			generateKey()
		}
		val cipher = Cipher.getInstance(transformation)
		cipher.init(Cipher.ENCRYPT_MODE, secret)
		check(cipher.iv.size == ivSize)
		val encrypted = cipher.doFinal(key.encodeToByteArray())
		val pending = File(file.parentFile, "voice-key.tmp")
		try {
			FileOutputStream(pending).use {
				it.write(cipher.iv)
				it.write(encrypted)
				it.fd.sync()
			}
			Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
		} finally {
			Files.deleteIfExists(pending.toPath())
		}
	} catch (_: Exception) {
		throw ApiError(500, "Request failed")
	}
}
