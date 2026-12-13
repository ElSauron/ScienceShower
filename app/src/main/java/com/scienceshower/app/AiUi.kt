@file:OptIn(ExperimentalMaterial3Api::class)

package com.scienceshower.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private fun mb(bytes: Long) = bytes / 1_048_576L

@Composable
fun AiModelsCard(ai: AiController) {
    var showCustom by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Yerel yapay zekâ (GGUF)", fontWeight = FontWeight.Bold)
            Text(
                "Model bir kez indirilir, sonra özetler tamamen cihazında ve internetsiz üretilir. " +
                    "Cihaz RAM: %.1f GB. İndirme bildirim çubuğundan da izlenir; büyük dosyalar için Wi‑Fi önerilir."
                        .format(ai.totalRamMb / 1024.0),
                style = MaterialTheme.typography.bodySmall
            )
            ai.models.forEach { m -> ModelRow(ai, m) }
            OutlinedButton(onClick = { showCustom = true }) { Text("Özel GGUF bağlantısı ekle") }
        }
    }
    if (showCustom) AddModelDialog(ai) { showCustom = false }
}

@Composable
private fun ModelRow(ai: AiController, m: ModelOption) {
    val info = ai.downloads[m.fileName] ?: DlInfo()
    val isSelected = ai.selected == m.fileName
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val size = if (m.approxMb > 0) " • ≈${m.approxMb} MB" else ""
        val rec = if (ai.isRecommended(m)) " • Önerilen" else ""
        Text(m.title, fontWeight = FontWeight.SemiBold)
        Text("${m.note}$size$rec", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (info.status) {
            DlStatus.NONE, DlStatus.FAILED -> {
                if (info.status == DlStatus.FAILED) {
                    Text(info.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { ai.startDownload(m) }) {
                        Text(if (info.status == DlStatus.FAILED) "Tekrar dene" else "İndir")
                    }
                    if (m.custom) OutlinedButton(onClick = { ai.remove(m) }) { Text("Listeden çıkar") }
                }
            }
            DlStatus.QUEUED, DlStatus.RUNNING, DlStatus.PAUSED -> {
                if (info.total > 0) {
                    LinearProgressIndicator(progress = { (info.done.toFloat() / info.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${mb(info.done)} / ${mb(info.total)} MB", style = MaterialTheme.typography.bodySmall)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (info.message.isNotBlank()) Text(info.message, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { ai.remove(m) }) { Text("İptal") }
            }
            DlStatus.READY -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isSelected) {
                        Button(onClick = {}, enabled = false) { Text("Kullanımda ✓") }
                    } else {
                        Button(onClick = { ai.select(m.fileName) }) { Text("Bunu kullan") }
                    }
                    OutlinedButton(onClick = { ai.remove(m) }) { Text("Sil") }
                }
            }
        }
    }
}

@Composable
private fun AddModelDialog(ai: AiController, onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Özel GGUF modeli") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Herkese açık bir .gguf dosya bağlantısı (örn. Hugging Face 'resolve' linki). " +
                        "ChatML şablonlu modeller (Qwen vb.) en iyi sonucu verir.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it; err = null },
                    label = { Text("https://…/model.gguf") }, singleLine = true,
                    isError = err != null, supportingText = { err?.let { Text(it) } }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = ai.addCustom(url)
                if (e == null) onDismiss() else err = e
            }) { Text("Ekle") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}
