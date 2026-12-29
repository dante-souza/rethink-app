/* SPDX-License-Identifier: Apache-2.0 */
package com.celzero.bravedns.ui.compose.dns

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.celzero.bravedns.net.go.TlalliPrivateCa
import com.celzero.bravedns.service.VpnController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.cert.X509Certificate

/** Import/change trust only while the VPN is stopped; no live stale TLS sessions. */
@Composable
internal fun TlalliCaHeader(onAddProfile: () -> Unit) {
    if (!TlalliPrivateCa.supported) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(TlalliPrivateCa.read(context)) }
    var pending by remember { mutableStateOf<X509Certificate?>(null) }
    var status by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    fun stopped(): Boolean {
        if (!VpnController.isOn() && !VpnController.hasTunnel()) return true
        status = "Stop RethinkDNS before changing the TLALLI CA."
        return false
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri))
                        .use(TlalliPrivateCa::parse)
                }
            } catch (e: Exception) {
                status = "CA import rejected: ${e.message}"
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text("TLALLI private DNS", style = MaterialTheme.typography.titleMedium)
        Text(current?.let { "CA SHA-256: ${TlalliPrivateCa.fingerprint(it)}" } ?: "No private CA imported",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { if (stopped()) pick.launch(arrayOf("*/*")) }) { Text("Import CA") }
            TextButton(onClick = { if (stopped()) removing = true }, enabled = current != null) { Text("Remove CA") }
            TextButton(onClick = onAddProfile, enabled = current != null) { Text("Add TLALLI") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
    }
    pending?.let { cert ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("Trust this CA for TLALLI?") },
            text = { Text("${cert.subjectX500Principal.name}\nSHA-256: ${TlalliPrivateCa.fingerprint(cert)}\nCompare with the fingerprint from your server.") },
            confirmButton = { TextButton(onClick = {
                if (stopped()) {
                    try {
                        TlalliPrivateCa.save(context, cert)
                        current = cert
                        status = "CA imported. Select the TLALLI endpoint before starting VPN."
                    } catch (e: Exception) { status = "CA import failed: ${e.message}" }
                }
                pending = null
            }) { Text("Trust CA") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
    if (removing) AlertDialog(onDismissRequest = { removing = false },
        title = { Text("Remove TLALLI CA?") },
        text = { Text("The TLALLI endpoint will no longer authenticate until a CA is imported.") },
        confirmButton = { TextButton(onClick = {
            if (stopped()) {
                TlalliPrivateCa.remove(context)
                current = null
                status = "CA removed."
            }
            removing = false
        }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } })
}
