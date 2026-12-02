package app.tabletkiosk.secrets

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.tabletkiosk.core.JsonCodec
import app.tabletkiosk.core.constantTimeEquals
import app.tabletkiosk.core.randomBytes
import app.tabletkiosk.core.randomId
import app.tabletkiosk.core.randomToken
import app.tabletkiosk.core.sha256Hex
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class TokenLevel { READ, CONTROL, ADMIN }

/** PIN format (spec 12.2): 4–12 digits, no trivial sequences. Wrong attempts lock the entry. */
object PinRules {
    fun problem(pin: String): String? = when {
        pin.isEmpty() || !pin.all { it.isDigit() } -> "digits"
        pin.length < 4 || pin.length > 12 -> "length"
        pin.toSet().size == 1 -> "simple"
        pin.zipWithNext().all { (a, b) -> b - a == 1 } || pin.zipWithNext().all { (a, b) -> a - b == 1 } -> "simple"
        else -> null
    }
}

@Serializable
data class ApiToken(val id: String, val name: String, val level: String, val hash: String, val created: Long, val lastUsed: Long = 0)

sealed interface PinCheck {
    data object Ok : PinCheck
    data class Wrong(val attemptsLeft: Int) : PinCheck
    data class LockedOut(val untilMs: Long) : PinCheck
    data object NotSet : PinCheck
}

/**
 * Secrets live apart from the configuration (spec 18.3 rule 5): they never appear in exports,
 * the log or state snapshots. Values are AES-GCM encrypted with a key held in Android Keystore;
 * PIN and passwords are stored only as salted PBKDF2 hashes (spec 12.2).
 */
class SecretStore(context: Context) {

    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val lock = Any()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String? = runCatching {
        val bytes = Base64.decode(blob, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(c.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()

    private fun getSecret(name: String): String? = prefs.getString(name, null)?.let { decrypt(it) }
    private fun putSecret(name: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(name) else putString(name, encrypt(value)) }.commit()
    }

    // ---- hashing ----

    private fun hash(secret: String, salt: ByteArray = randomBytes(16), iterations: Int = ITERATIONS): String {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, 256)
        val h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return "pbkdf2:$iterations:${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(h, Base64.NO_WRAP)}"
    }

    private fun verifyHash(secret: String, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val salt = Base64.decode(parts[2], Base64.NO_WRAP)
        return constantTimeEquals(hash(secret, salt, parts[1].toInt()), stored)
    }

    // ---- PIN (spec 12.2) ----

    val isPinSet: Boolean get() = getSecret("pin") != null

    fun validatePinFormat(pin: String): String? = PinRules.problem(pin)

    fun setPin(pin: String) {
        require(validatePinFormat(pin) == null)
        synchronized(lock) {
            putSecret("pin", hash(pin))
            prefs.edit().putInt("pinFails", 0).putLong("pinLockUntil", 0).putInt("pinLockLevel", 0).commit()
        }
    }

    /** Called only from the shell-protected reset receiver (spec 12.4). */
    fun clearPin() = synchronized(lock) { putSecret("pin", null) }

    fun pinLockedUntil(): Long = prefs.getLong("pinLockUntil", 0).takeIf { it > System.currentTimeMillis() } ?: 0

    /** Five wrong attempts lock entry for 1 minute, doubling up to 30 minutes; survives reboot. */
    fun checkPin(pin: String): PinCheck = synchronized(lock) {
        val stored = getSecret("pin") ?: return PinCheck.NotSet
        val until = pinLockedUntil()
        if (until > 0) return PinCheck.LockedOut(until)
        if (verifyHash(pin, stored)) {
            prefs.edit().putInt("pinFails", 0).putInt("pinLockLevel", 0).commit()
            return PinCheck.Ok
        }
        val fails = prefs.getInt("pinFails", 0) + 1
        if (fails >= MAX_FAILS) {
            val level = prefs.getInt("pinLockLevel", 0)
            val minutes = minOf(30, 1 shl level)
            val lockUntil = System.currentTimeMillis() + minutes * 60_000L
            prefs.edit().putInt("pinFails", 0).putInt("pinLockLevel", level + 1).putLong("pinLockUntil", lockUntil).commit()
            return PinCheck.LockedOut(lockUntil)
        }
        prefs.edit().putInt("pinFails", fails).commit()
        PinCheck.Wrong(MAX_FAILS - fails)
    }

    // ---- web panel password ----

    val isPanelPasswordSet: Boolean get() = getSecret("panelPassword") != null

    fun setPanelPassword(password: String) {
        require(password.length >= 10)
        putSecret("panelPassword", hash(password))
    }

    fun checkPanelPassword(password: String): Boolean = getSecret("panelPassword")?.let { verifyHash(password, it) } ?: false

    // ---- API tokens (spec 13.3) ----

    fun tokens(): List<ApiToken> = getSecret("tokens")?.let {
        runCatching { JsonCodec.decodeFromString(ListSerializer(ApiToken.serializer()), it) }.getOrNull()
    } ?: emptyList()

    private fun saveTokens(list: List<ApiToken>) = putSecret("tokens", JsonCodec.encodeToString(ListSerializer(ApiToken.serializer()), list))

    /** Returns the plaintext token; it is shown once and only its hash is kept. */
    fun createToken(name: String, level: TokenLevel): Pair<ApiToken, String> = synchronized(lock) {
        val plain = "tk_" + randomToken(24)
        val token = ApiToken(randomId(10), name.take(60), level.name, sha256Hex(plain.toByteArray()), System.currentTimeMillis())
        saveTokens(tokens() + token)
        token to plain
    }

    fun deleteToken(id: String) = synchronized(lock) { saveTokens(tokens().filterNot { it.id == id }) }

    fun findToken(plain: String): ApiToken? {
        val h = sha256Hex(plain.toByteArray())
        return tokens().firstOrNull { constantTimeEquals(it.hash, h) }
    }

    fun touchToken(id: String) {
        synchronized(lock) {
            val list = tokens()
            val t = list.firstOrNull { it.id == id } ?: return
            if (System.currentTimeMillis() - t.lastUsed > 60_000) saveTokens(list.map { if (it.id == id) it.copy(lastUsed = System.currentTimeMillis()) else it })
        }
    }

    // ---- other secrets ----

    var mqttPassword: String?
        get() = getSecret("mqttPassword")
        set(value) = putSecret("mqttPassword", value?.takeIf { it.isNotEmpty() })

    val webhookSecret: String
        get() = getSecret("webhookSecret") ?: randomToken(32).also { putSecret("webhookSecret", it) }

    fun regenerateWebhookSecret(): String = randomToken(32).also { putSecret("webhookSecret", it) }

    /** Password protecting the PKCS#12 keystore of the panel's TLS certificate. */
    val tlsStorePassword: String
        get() = getSecret("tlsStorePassword") ?: randomToken(24).also { putSecret("tlsStorePassword", it) }

    companion object {
        private const val KEY_ALIAS = "kiosk_secrets_v1"
        private const val ITERATIONS = 120_000
        const val MAX_FAILS = 5
    }
}
