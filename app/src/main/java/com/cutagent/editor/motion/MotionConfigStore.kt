package com.cutagent.editor.motion

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Motion server address and token, encrypted with an Android Keystore key like caption credentials. */
class MotionConfigStore(context: Context) {
    private val file=AtomicFile(File(context.noBackupFilesDir,"motion-server.bin"))
    private fun key(): SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        (store.getKey(ALIAS,null) as? SecretKey)?.let {return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    suspend fun load(): MotionConfig=withContext(Dispatchers.IO) {
        if(!file.baseFile.exists()) return@withContext MotionConfig()
        val bytes=file.readFully()
        require(bytes.size in 29..8_192) {"Motion server settings could not be read. Re-enter them."}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply {init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))}
        val plain=cipher.doFinal(bytes,12,bytes.size-12)
        try {Json.decodeFromString<MotionConfig>(plain.decodeToString()).also {it.validate()}} finally {plain.fill(0)}
    }
    suspend fun save(config: MotionConfig)=withContext(Dispatchers.IO) {
        config.validate()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply {init(Cipher.ENCRYPT_MODE,key())}
        val plain=Json.encodeToString(config).encodeToByteArray()
        val encrypted=try {cipher.doFinal(plain)} finally {plain.fill(0)}
        val output=file.startWrite()
        try {output.write(cipher.iv);output.write(encrypted);file.finishWrite(output)} catch(e: Exception) {file.failWrite(output);throw e}
    }
    companion object {private const val ALIAS="cutagent.motion.server.v1"}
}
