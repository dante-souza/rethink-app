/* SPDX-License-Identifier: Apache-2.0 */
package com.celzero.bravedns.net.go

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class TlalliPrivateCaTest {
    @Test fun profileMatching() {
        assertTrue(TlalliPrivateCa.isDoh("https://tecnecio.home.arpa/dns-query"))
        assertTrue(TlalliPrivateCa.isDot("tecnecio.home.arpa"))
        assertTrue(TlalliPrivateCa.isDot("tls://tecnecio.home.arpa:853"))
        assertFalse(TlalliPrivateCa.isDoh("https://tecnecio.home.arpa.evil/dns-query"))
        assertFalse(TlalliPrivateCa.isDoh("http://tecnecio.home.arpa/dns-query"))
        assertFalse(TlalliPrivateCa.isDot("tls://tecnecio.home.arpa.evil"))
        assertFalse(TlalliPrivateCa.isDot("tls://tecnecio.home.arpa:443"))
    }

    @Test fun malformedOrOversizedCaRejected() {
        for (bytes in listOf(byteArrayOf(), "not a certificate".toByteArray(), ByteArray(65537))) {
            assertTrue(runCatching { TlalliPrivateCa.parse(ByteArrayInputStream(bytes)) }.isFailure)
        }
    }
}
