package com.netscope.inspector.tls

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Manages a local Root CA stored privately in app internal storage and
 * dynamically signs leaf certificates for inspected hostnames when optional
 * HTTPS decryption is enabled by the user.
 */
class CertAuthorityManager(context: Context) {
    private val caKeyStoreFile = File(context.filesDir, "netscope_ca.p12")
    private val caPassword = "netscope_local_ca".toCharArray()
    private val caAlias = "netscope_root_ca"

    @Volatile
    private var caPrivateKey: PrivateKey? = null

    @Volatile
    private var caCertificate: X509Certificate? = null

    private val sslContextCache = ConcurrentHashMap<String, SSLContext>()
    private val random = SecureRandom()

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    @Synchronized
    fun ensureCaReady(): Boolean {
        if (caPrivateKey != null && caCertificate != null) return true
        return try {
            if (caKeyStoreFile.exists()) {
                loadCa()
            } else {
                generateAndSaveCa()
            }
            caPrivateKey != null && caCertificate != null
        } catch (_: Exception) {
            false
        }
    }

    private fun loadCa() {
        val ks = KeyStore.getInstance("PKCS12")
        FileInputStream(caKeyStoreFile).use { ks.load(it, caPassword) }
        caPrivateKey = ks.getKey(caAlias, caPassword) as? PrivateKey
        caCertificate = ks.getCertificate(caAlias) as? X509Certificate
    }

    private fun generateAndSaveCa() {
        val keyPair = generateRsaKeyPair()
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 86_400_000L)
        val notAfter = Date(now + 10L * 365 * 86_400_000L)
        val subject = X500Name("CN=NetScope Local Inspection CA, O=NetScope, C=US")
        val serial = BigInteger(64, random).abs().add(BigInteger.ONE)

        val builder = JcaX509v3CertificateBuilder(
            subject, serial, notBefore, notAfter, subject, keyPair.public
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign or KeyUsage.digitalSignature)
        )

        val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(caAlias, keyPair.private, caPassword, arrayOf(cert))
        FileOutputStream(caKeyStoreFile).use { ks.store(it, caPassword) }

        caPrivateKey = keyPair.private
        caCertificate = cert
    }

    fun getCaCertificatePem(): String? {
        if (!ensureCaReady()) return null
        val cert = caCertificate ?: return null
        val base64 = android.util.Base64.encodeToString(cert.encoded, android.util.Base64.DEFAULT)
        return "-----BEGIN CERTIFICATE-----\n$base64-----END CERTIFICATE-----\n"
    }

    fun getSslContextForHost(host: String): SSLContext? {
        if (!ensureCaReady()) return null
        val cleanHost = host.lowercase().trim().ifEmpty { "localhost" }
        sslContextCache[cleanHost]?.let { return it }

        return try {
            val rootKey = caPrivateKey ?: return null
            val rootCert = caCertificate ?: return null
            val leafKeys = generateRsaKeyPair()

            val now = System.currentTimeMillis()
            val notBefore = Date(now - 86_400_000L)
            val notAfter = Date(now + 365L * 86_400_000L)
            val issuer = X500Name(rootCert.subjectX500Principal.name)
            val subject = X500Name("CN=$cleanHost")
            val serial = BigInteger(64, random).abs().add(BigInteger.ONE)

            val builder = JcaX509v3CertificateBuilder(
                issuer, serial, notBefore, notAfter, subject, leafKeys.public
            )
            builder.addExtension(Extension.basicConstraints, false, BasicConstraints(false))
            val san = if (isIpAddress(cleanHost)) {
                GeneralName(GeneralName.iPAddress, cleanHost)
            } else {
                GeneralName(GeneralName.dNSName, cleanHost)
            }
            builder.addExtension(Extension.subjectAlternativeName, false, GeneralNames(san))

            val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(rootKey)
            val leafCert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry("leaf", leafKeys.private, caPassword, arrayOf(leafCert, rootCert))

            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(ks, caPassword)

            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(kmf.keyManagers, null, random)

            if (sslContextCache.size > 128) {
                sslContextCache.clear()
            }
            sslContextCache[cleanHost] = sslContext
            sslContext
        } catch (_: Exception) {
            null
        }
    }

    private fun generateRsaKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048, random)
        return gen.generateKeyPair()
    }

    private fun isIpAddress(host: String): Boolean {
        return host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
    }
}
