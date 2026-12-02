package app.tabletkiosk.remote

import android.content.Context
import app.tabletkiosk.Graph
import app.tabletkiosk.core.sha256Hex
import app.tabletkiosk.log.TechLog
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocketFactory

/**
 * TLS for the web panel (spec 13.2): a self-signed certificate the tablet creates on first use,
 * or an uploaded PKCS#12 file. Its fingerprint is shown on the status screen for comparison.
 */
class Tls(private val context: Context) {

    private val dir = File(context.filesDir, "tls").apply { mkdirs() }
    private val store = File(dir, "panel.p12")
    private val custom = File(dir, "custom.p12")

    private fun password(): CharArray = Graph.secrets.tlsStorePassword.toCharArray()

    private fun ensureSelfSigned() {
        if (store.exists()) return
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val name = X500Name("CN=kiosk-${Graph.deviceId}, O=Tablet as a Kiosk")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger.valueOf(now), Date(now - 86_400_000L), Date(now + 3650L * 86_400_000L), name, kp.public,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(
            Extension.subjectAlternativeName, false,
            GeneralNames(arrayOf(GeneralName(GeneralName.dNSName, "kiosk-${Graph.deviceId}.local"), GeneralName(GeneralName.dNSName, "localhost"))),
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        ks.setKeyEntry("panel", kp.private, password(), arrayOf(cert))
        store.outputStream().use { ks.store(it, password()) }
        TechLog.i("tls", "self-signed certificate created")
    }

    private fun keyStore(): Pair<KeyStore, CharArray> {
        if (custom.exists()) {
            val pw = context.getSharedPreferences("tls", 0).getString("customPw", "")!!.toCharArray()
            runCatching {
                val ks = KeyStore.getInstance("PKCS12").apply { custom.inputStream().use { load(it, pw) } }
                return ks to pw
            }.onFailure { TechLog.w("tls", "custom certificate unusable, using self-signed", it) }
        }
        ensureSelfSigned()
        val ks = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, password()) } }
        return ks to password()
    }

    fun serverSocketFactory(): SSLServerSocketFactory {
        val (ks, pw) = keyStore()
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, pw) }
        val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        return ctx.serverSocketFactory
    }

    fun certificate(): X509Certificate? = runCatching {
        val (ks, _) = keyStore()
        val alias = ks.aliases().toList().first { ks.isKeyEntry(it) }
        ks.getCertificate(alias) as X509Certificate
    }.getOrNull()

    fun fingerprint(): String = certificate()?.let { c ->
        sha256Hex(c.encoded).uppercase().chunked(2).joinToString(":")
    } ?: ""

    fun installCustom(bytes: ByteArray, password: String) {
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(bytes.inputStream(), password.toCharArray())
        require(ks.aliases().toList().any { ks.isKeyEntry(it) }) { "the file has no private key" }
        custom.writeBytes(bytes)
        context.getSharedPreferences("tls", 0).edit().putString("customPw", password).apply()
    }

    fun removeCustom() {
        custom.delete()
    }
}
