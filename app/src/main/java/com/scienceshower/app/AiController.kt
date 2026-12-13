package com.scienceshower.app

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.nehuatl.llamacpp.LlamaHelper
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// ------------------------------------------------------------------ Model listesi

enum class DlStatus { NONE, QUEUED, RUNNING, PAUSED, READY, FAILED }

data class DlInfo(
    val status: DlStatus = DlStatus.NONE,
    val done: Long = 0L,
    val total: Long = 0L,
    val message: String = ""
)

data class ModelOption(
    val fileName: String,
    val title: String,
    val url: String,
    val approxMb: Int,
    val note: String,
    val custom: Boolean = false
)

// Qwen2.5 Instruct GGUF: herkese açık (token gerektirmez), Apache-2.0. ChatML şablonuyla çalışır.
val builtInModels = listOf(
    ModelOption(
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        title = "Qwen2.5 0.5B (hızlı, küçük)",
        url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        approxMb = 490,
        note = "Düşük RAM'li telefonlar için. Türkçe kalitesi sınırlı."
    ),
    ModelOption(
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        title = "Qwen2.5 1.5B (daha iyi Türkçe)",
        url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        approxMb = 1120,
        note = "6 GB ve üzeri RAM önerilir. Daha yavaş ama daha tutarlı."
    )
)

// ------------------------------------------------------------------ Çıkarım (llama.cpp)

class LocalLlm(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val flow = MutableSharedFlow<LlamaHelper.LLMEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var helper: LlamaHelper? = null

    @Volatile
    var loadedPath: String? = null
        private set

    private var job: Job? = null

    fun isLoaded(file: File) = helper != null && loadedPath == file.absolutePath

    suspend fun load(file: File) {
        if (isLoaded(file)) return
        unload()
        val h = LlamaHelper(contentResolver = resolver, scope = scope, sharedFlow = flow)
        withContext(Dispatchers.IO) {
            withTimeout(180_000) {
                suspendCancellableCoroutine<Unit> { cont ->
                    try {
                        h.load(path = Uri.fromFile(file).toString(), contextLength = 4096) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            }
        }
        helper = h
        loadedPath = file.absolutePath
    }

    /**
     * Token'ları onToken ile akıtır, bitince onFinish(hata?) çağırır. Her ikisi de ana thread'de çalışır.
     * Not: toplayıcı predict'ten ÖNCE abone olmalı, yoksa ilk token'lar kaçar.
     */
    fun generate(prompt: String, onToken: (String) -> Unit, onFinish: (String?) -> Unit) {
        val h = helper
        if (h == null) {
            onFinish("Model yüklü değil")
            return
        }
        job?.cancel()
        job = scope.launch {
            var error: String? = null
            try {
                val subscribed = CompletableDeferred<Unit>()
                val collector = launch {
                    flow.onSubscription { subscribed.complete(Unit) }
                        .takeWhile { ev ->
                            when (ev) {
                                is LlamaHelper.LLMEvent.Ongoing -> {
                                    withContext(Dispatchers.Main) { onToken(ev.word) }
                                    true
                                }
                                is LlamaHelper.LLMEvent.Done -> false
                                is LlamaHelper.LLMEvent.Error -> {
                                    error = ev.message ?: "Üretim kesildi"
                                    false
                                }
                                else -> true
                            }
                        }
                        .collect()
                }
                subscribed.await()
                h.predict(prompt)
                collector.join()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e.message ?: "Bilinmeyen hata"
            } finally {
                withContext(NonCancellable) {
                    try { h.stopPrediction() } catch (_: Throwable) {}
                    withContext(Dispatchers.Main) { onFinish(error) }
                }
            }
        }
    }

    fun abort() {
        try { helper?.abort() } catch (_: Throwable) {}
        job?.cancel()
    }

    fun unload() {
        abort()
        try { helper?.release() } catch (_: Throwable) {}
        helper = null
        loadedPath = null
    }
}

// ------------------------------------------------------------------ Denetleyici (UI durumu + indirme)

class AiController(
    context: Context,
    private val db: ArticleDb,
    private val scope: CoroutineScope
) {
    private val app = context.applicationContext
    private val llm = LocalLlm(app)

    var models by mutableStateOf<List<ModelOption>>(builtInModels)
        private set
    var downloads by mutableStateOf<Map<String, DlInfo>>(emptyMap())
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var generating by mutableStateOf(false)
        private set
    var phase by mutableStateOf("")
        private set
    var output by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var outputFor by mutableStateOf<String?>(null)
        private set

    val totalRamMb: Long = run {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        mi.totalMem / 1_048_576L
    }

    private var pollJob: Job? = null

    init {
        val custom = db.setting("ai_custom", "").lines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size == 2 && p[0].isNotBlank() && p[1].startsWith("https://"))
                ModelOption(p[0], p[0], p[1], 0, "Özel model (ChatML şablonu kullanılır)", custom = true)
            else null
        }
        models = builtInModels + custom
        selected = db.setting("ai_model", "").ifBlank { null }
        startPolling()
    }

    fun isRecommended(m: ModelOption): Boolean = when {
        m.approxMb in 1..600 -> totalRamMb < 5500
        m.approxMb > 600 -> totalRamMb >= 5500
        else -> false
    }

    // ---------------- dosya / indirme durumu

    private fun modelsDir(): File? = app.getExternalFilesDir("models")?.also { it.mkdirs() }

    private fun looksValid(f: File, m: ModelOption): Boolean {
        if (!f.isFile) return false
        val min = if (m.approxMb > 0) m.approxMb * 900_000L else 1_000_000L
        if (f.length() < min) return false
        return try {
            f.inputStream().use { s ->
                val b = ByteArray(4)
                s.read(b) == 4 && String(b, Charsets.US_ASCII) == "GGUF"
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun pauseReason(reason: Int) = when (reason) {
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Ağ bekleniyor"
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Wi‑Fi bekleniyor"
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Yeniden denenecek"
        else -> "Duraklatıldı"
    }

    private fun query(m: ModelOption): DlInfo {
        val file = File(modelsDir() ?: return DlInfo(), m.fileName)
        val id = db.setting("dl_${m.fileName}", "").toLongOrNull()
        if (id != null) {
            val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    when (st) {
                        DownloadManager.STATUS_PENDING -> return DlInfo(DlStatus.QUEUED, done, total, "Sırada")
                        DownloadManager.STATUS_RUNNING -> return DlInfo(DlStatus.RUNNING, done, total)
                        DownloadManager.STATUS_PAUSED -> return DlInfo(DlStatus.PAUSED, done, total, pauseReason(reason))
                        DownloadManager.STATUS_FAILED -> {
                            val msg = if (reason in 400..599)
                                "Sunucu HTTP $reason döndürdü (model gizli/izin gerektiriyor olabilir)"
                            else "İndirme başarısız (kod $reason)"
                            return DlInfo(DlStatus.FAILED, message = msg)
                        }
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            if (!file.exists()) return DlInfo()
                            return if (looksValid(file, m)) DlInfo(DlStatus.READY, file.length(), file.length())
                            else DlInfo(DlStatus.FAILED, message = "İndirilen dosya geçerli bir GGUF değil")
                        }
                    }
                }
            }
        }
        return if (looksValid(file, m)) DlInfo(DlStatus.READY, file.length(), file.length()) else DlInfo()
    }

    private suspend fun refreshOnce(): Map<String, DlInfo> {
        val snap = withContext(Dispatchers.IO) { models.associate { it.fileName to query(it) } }
        downloads = snap
        val sel = selected
        if (sel == null || snap[sel]?.status != DlStatus.READY) {
            val first = snap.entries.firstOrNull { it.value.status == DlStatus.READY }?.key
            if (first != null) select(first)
        }
        return snap
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val snap = refreshOnce()
                val active = snap.values.any {
                    it.status == DlStatus.QUEUED || it.status == DlStatus.RUNNING || it.status == DlStatus.PAUSED
                }
                if (!active) break
                delay(1000)
            }
        }
    }

    // ---------------- kullanıcı eylemleri

    fun select(fileName: String) {
        selected = fileName
        scope.launch(Dispatchers.IO) { db.setSetting("ai_model", fileName) }
    }

    fun startDownload(m: ModelOption) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { enqueue(m) }
            if (err != null) downloads = downloads + (m.fileName to DlInfo(DlStatus.FAILED, message = err))
            else startPolling()
        }
    }

    private fun enqueue(m: ModelOption): String? = try {
        val dir = modelsDir()
        if (dir == null) {
            "Depolama alanı bulunamadı"
        } else {
            val need = (if (m.approxMb > 0) m.approxMb else 1500) * 1_048_576L + 300L * 1_048_576L
            if (StatFs(dir.path).availableBytes < need) {
                "Yeterli boş alan yok (≈${need / 1_048_576L} MB gerekli)"
            } else {
                File(dir, m.fileName).delete()
                val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val req = DownloadManager.Request(Uri.parse(m.url))
                    .setTitle(m.title)
                    .setDescription("ScienceShower yerel yapay zekâ modeli")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(app, "models", m.fileName)
                db.setSetting("dl_${m.fileName}", dm.enqueue(req).toString())
                null
            }
        }
    } catch (e: Exception) {
        "İndirme başlatılamadı: ${e.message}"
    }

    /** İndirmeyi iptal eder veya indirilmiş modeli siler. */
    fun remove(m: ModelOption) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val id = db.setting("dl_${m.fileName}", "").toLongOrNull()
                if (id != null) {
                    try {
                        (app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id)
                    } catch (_: Exception) {}
                }
                db.setSetting("dl_${m.fileName}", "")
                modelsDir()?.let { File(it, m.fileName).delete() }
                if (llm.loadedPath?.endsWith(m.fileName) == true) llm.unload()
                if (selected == m.fileName) {
                    selected = null
                    db.setSetting("ai_model", "")
                }
            }
            if (m.custom) {
                models = models.filterNot { it.fileName == m.fileName }
                persistCustom()
            }
            refreshOnce()
        }
    }

    private fun persistCustom() {
        val text = models.filter { it.custom }.joinToString("\n") { "${it.fileName}\t${it.url}" }
        scope.launch(Dispatchers.IO) { db.setSetting("ai_custom", text) }
    }

    /** Özel bir GGUF bağlantısı ekler. Hata varsa mesaj döner. */
    fun addCustom(urlRaw: String): String? {
        val url = urlRaw.trim()
        if (!url.startsWith("https://")) return "Bağlantı https:// ile başlamalı"
        val name = url.substringBefore('?').substringAfterLast('/')
        if (!name.endsWith(".gguf", ignoreCase = true)) return "Bağlantı bir .gguf dosyasına işaret etmeli"
        if (models.any { it.fileName == name }) return "Bu model zaten listede"
        models = models + ModelOption(name, name, url, 0, "Özel model (ChatML şablonu kullanılır)", custom = true)
        persistCustom()
        scope.launch { refreshOnce() }
        return null
    }

    // ---------------- özetleme

    private fun buildPrompt(a: Article, detailed: Boolean): String {
        val text = a.content.ifBlank { a.description }.take(5000)
        val system = "Sen Türkçe yazan, dikkatli bir haber ve bilim özetleyicisisin. " +
            "Yalnızca verilen metindeki bilgileri kullan, bilgi uydurma. Cevabı her zaman Türkçe ver."
        val user = "Aşağıdaki makaleyi " +
            (if (detailed) "6-8 maddelik ayrıntılı" else "3-4 cümlelik kısa") +
            " bir özetle.\n\nBaşlık: ${a.title}\n\nMetin:\n$text"
        // Qwen (ChatML) şablonu
        return "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
    }

    /** Başlatılamazsa kullanıcıya gösterilecek mesajı döner; başarıyla başladıysa null. */
    fun summarize(a: Article, detailed: Boolean): String? {
        if (generating) return "Zaten bir özet üretiliyor"
        val name = selected ?: return "Önce Ayarlar > Yerel yapay zekâ bölümünden bir model indir."
        if (downloads[name]?.status != DlStatus.READY) return "Seçili model henüz hazır değil."
        val dir = modelsDir() ?: return "Depolama alanı bulunamadı"
        val file = File(dir, name)

        outputFor = a.id
        output = ""
        error = null
        generating = true
        phase = if (llm.isLoaded(file)) "Özet yazılıyor…" else "Model belleğe yükleniyor (ilk seferde biraz sürer)…"
        scope.launch {
            try {
                llm.load(file)
                phase = "Özet yazılıyor…"
                llm.generate(
                    prompt = buildPrompt(a, detailed),
                    onToken = { output += it },
                    onFinish = { err ->
                        if (err != null) error = err
                        generating = false
                        phase = ""
                    }
                )
            } catch (e: Exception) {
                error = "Model yüklenemedi: ${e.message ?: "bilinmeyen hata"}"
                generating = false
                phase = ""
            }
        }
        return null
    }

    fun abort() {
        llm.abort()
        generating = false
        phase = ""
    }

    fun release() {
        pollJob?.cancel()
        llm.unload()
    }
}
