/* SPDX-License-Identifier: Apache-2.0 */
package com.celzero.bravedns.net.go

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import com.celzero.firestack.intra.Intra
import com.celzero.firestack.intra.Tunnel
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** Explicit, endpoint-scoped profile. Never modifies Android's trust store. */
internal object TlalliPrivateCa {
    const val HOST = "tecnecio.home.arpa"
    const val BOOTSTRAP = "192.168.88.3"
    const val DOH = "https://tecnecio.home.arpa/dns-query"
    const val DOT = "tls://tecnecio.home.arpa"
    private const val MAX_CERT = 65536

    // Stock AAR builds remain usable. A missing native API must never silently
    // downgrade this profile to the normal/insecure transport.
    private val nativeMethod by lazy {
        runCatching {
            Intra::class.java.getMethod(
                "addTlalliTransport", Tunnel::class.java, String::class.java,
                String::class.java, String::class.java
            )
        }.getOrNull()
    }
    val supported: Boolean get() = nativeMethod != null

    fun isDoh(url: String) = url.trim().equals(DOH, ignoreCase = true)
    fun isDot(url: String) = url.trim().let {
        it.equals(HOST, true) || it.equals(DOT, true) ||
            it.equals("$HOST:853", true) || it.equals("$DOT:853", true)
    }

    fun parse(input: InputStream): X509Certificate {
        val bytes = input.readNBytesCompat(MAX_CERT + 1)
        require(bytes.size in 1..MAX_CERT) { "Invalid certificate size" }
        val certificates = CertificateFactory.getInstance("X.509")
            .generateCertificates(ByteArrayInputStream(bytes))
        require(certificates.size == 1) { "Import exactly one X.509 CA certificate" }
        val cert = certificates.single() as X509Certificate
        require(cert.basicConstraints >= 0 && cert.keyUsage?.getOrNull(5) == true) {
            "Certificate is not a certificate-signing CA"
        }
        cert.checkValidity()
        return cert
    }

    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (out.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (count <= 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString(":") { "%02X".format(it.toInt() and 0xff) }

    private fun storage(context: Context) =
        AtomicFile(File(context.noBackupFilesDir, "tlalli-ca.der"))

    fun read(context: Context): X509Certificate? =
        runCatching { storage(context).openRead().use(::parse) }.getOrNull()

    fun save(context: Context, cert: X509Certificate) {
        val file = storage(context)
        val out = file.startWrite()
        try {
            out.write(cert.encoded)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun remove(context: Context) = storage(context).delete()

    fun add(context: Context, tunnel: Tunnel, id: String, protocol: String, secure: Boolean) {
        val method = checkNotNull(nativeMethod) { "TLALLI Firestack AAR required" }
        // Empty roots are deliberate: absent/expired CA or a disabled
        // verification toggle must not allow a TLS connection.
        val cert = if (secure) read(context) else null
        val der = cert?.let { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }.orEmpty()
        method.invoke(null, tunnel, id, protocol, der)
    }
}
