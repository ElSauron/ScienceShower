@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.scienceshower.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.Html
import android.util.Xml
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.scienceshower.app.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val KEEP_ARTICLES = 600
private const val MAX_CONTENT = 12000
private val trLocale: Locale = Locale.forLanguageTag("tr-TR")

data class Article(
    val id: String, val title: String, val link: String, val description: String,
    val content: String, val source: String, val category: String, val published: String,
    val saved: Boolean = false, val ts: Long = 0L
)

data class Feed(val title: String, val url: String, val category: String)

data class RefreshResult(val added: Int, val failed: List<String>)

// ---------------------------------------------------------------- Veritabanı

class ArticleDb(context: Context) : SQLiteOpenHelper(context, "scienceshower.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE articles(id TEXT PRIMARY KEY,title TEXT,link TEXT,description TEXT,content TEXT,source TEXT,category TEXT,published TEXT,saved INTEGER DEFAULT 0,ts INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE feeds(url TEXT PRIMARY KEY,title TEXT,category TEXT)")
        db.execSQL("CREATE TABLE settings(k TEXT PRIMARY KEY,v TEXT)")
        defaultFeeds.forEach { f ->
            db.execSQL("INSERT OR IGNORE INTO feeds(url,title,category) VALUES(?,?,?)", arrayOf<Any?>(f.url, f.title, f.category))
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE articles ADD COLUMN ts INTEGER NOT NULL DEFAULT 0")
    }

    private fun Cursor.s(i: Int): String = getString(i) ?: ""

    fun articles(): List<Article> {
        val out = mutableListOf<Article>()
        val sql = "SELECT id,title,link,description,content,source,category,published,saved,ts FROM articles " +
            "WHERE saved=1 OR id IN (SELECT id FROM articles ORDER BY ts DESC LIMIT $KEEP_ARTICLES) ORDER BY ts DESC"
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                out += Article(c.s(0), c.s(1), c.s(2), c.s(3), c.s(4), c.s(5), c.s(6), c.s(7), c.getInt(8) == 1, c.getLong(9))
            }
        }
        return out
    }

    /** Tüm makaleleri tek transaction'da yazar (tek tek yazmaktan çok daha hızlı). Kaydedilme durumunu korur. */
    fun upsertAll(list: List<Article>) {
        val w = writableDatabase
        val now = System.currentTimeMillis()
        w.beginTransaction()
        try {
            for (a in list) {
                w.execSQL(
                    "INSERT OR REPLACE INTO articles(id,title,link,description,content,source,category,published,saved,ts) " +
                        "VALUES(?,?,?,?,?,?,?,?,COALESCE((SELECT saved FROM articles WHERE id=?),0)," +
                        "CASE WHEN ?>0 THEN ? ELSE COALESCE((SELECT ts FROM articles WHERE id=?),?) END)",
                    arrayOf<Any?>(a.id, a.title, a.link, a.description, a.content, a.source, a.category, a.published, a.id, a.ts, a.ts, a.id, now)
                )
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    /** Kaydedilmemiş eski makaleleri siler; veritabanı sonsuz büyümesin. */
    fun prune() {
        writableDatabase.execSQL(
            "DELETE FROM articles WHERE saved=0 AND id NOT IN (SELECT id FROM articles ORDER BY ts DESC LIMIT ?)",
            arrayOf<Any?>(KEEP_ARTICLES)
        )
    }

    fun setSaved(id: String, saved: Boolean) {
        writableDatabase.execSQL("UPDATE articles SET saved=? WHERE id=?", arrayOf<Any?>(if (saved) 1 else 0, id))
    }

    fun feeds(): List<Feed> {
        val out = mutableListOf<Feed>()
        readableDatabase.rawQuery("SELECT title,url,category FROM feeds ORDER BY title", null).use { c ->
            while (c.moveToNext()) out += Feed(c.s(0), c.s(1), c.s(2))
        }
        return out
    }

    fun addFeed(f: Feed) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO feeds(url,title,category) VALUES(?,?,?)", arrayOf<Any?>(f.url, f.title, f.category))
    }

    fun removeFeed(url: String) {
        writableDatabase.delete("feeds", "url=?", arrayOf(url))
    }

    fun setting(key: String, fallback: String): String {
        readableDatabase.rawQuery("SELECT v FROM settings WHERE k=?", arrayOf(key)).use { if (it.moveToFirst()) return it.s(0) }
        return fallback
    }

    fun setSetting(key: String, value: String) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO settings(k,v) VALUES(?,?)", arrayOf<Any?>(key, value))
    }
}

private val defaultFeeds = listOf(
    Feed("Evrim Ağacı", "https://evrimagaci.org/rss.xml", "Bilim"),
    Feed("TÜBİTAK", "https://www.tubitak.gov.tr/rss.xml", "Bilim"),
    Feed("Arkeofili", "https://arkeofili.com/feed/", "Bilim"),
    Feed("Webtekno", "https://www.webtekno.com/rss.xml", "Teknoloji"),
    Feed("ShiftDelete", "https://shiftdelete.net/feed", "Teknoloji"),
    Feed("DonanımHaber", "https://www.donanimhaber.com/rss/tum/", "Teknoloji"),
    Feed("Technopat", "https://www.technopat.net/feed/", "Teknoloji"),
    Feed("LOG", "https://www.log.com.tr/feed/", "Teknoloji"),
    Feed("BBC Türkçe", "https://feeds.bbci.co.uk/turkce/rss.xml", "Gündem"),
    Feed("NTV", "https://www.ntv.com.tr/son-dakika.rss", "Gündem"),
    Feed("CNN Türk", "https://www.cnnturk.com/feed/rss/all/news", "Gündem"),
    Feed("Euronews Türkçe", "https://tr.euronews.com/rss", "Gündem"),
    Feed("Diken", "https://www.diken.com.tr/feed/", "Gündem"),
    Feed("Medyascope", "https://medyascope.tv/feed/", "Gündem")
)

// ---------------------------------------------------------------- RSS

class RssRepository(private val db: ArticleDb) {
    suspend fun refresh(): RefreshResult = withContext(Dispatchers.IO) {
        val feeds = db.feeds()
        // Kaynaklar paralel indirilir; yavaş bir kaynak diğerlerini bekletmez.
        val results = coroutineScope {
            feeds.map { feed -> async { feed to runCatching { fetchFeed(feed) } } }.awaitAll()
        }
        var added = 0
        val failed = mutableListOf<String>()
        for ((feed, result) in results) {
            val list = result.getOrNull()
            if (list == null) {
                failed += feed.title
            } else {
                db.upsertAll(list)
                added += list.size
            }
        }
        db.prune()
        RefreshResult(added, failed)
    }

    private fun fetchFeed(feed: Feed): List<Article> {
        val conn = URL(feed.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 12000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) ScienceShower/1.0")
            conn.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return conn.inputStream.use { parseFeed(it, feed) }
        } finally {
            conn.disconnect()
        }
    }
}

private fun parseFeed(input: InputStream, feed: Feed): List<Article> {
    val parser = Xml.newPullParser()
    // null = kodlamayı XML başlığından/BOM'dan otomatik algıla (UTF-8'e zorlamak ISO-8859-9 kaynakları bozuyordu)
    parser.setInput(input, null)
    val out = mutableListOf<Article>()
    var inItem = false
    var title = ""; var link = ""; var desc = ""; var content = ""; var date = ""
    val text = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> {
                val name = parser.name.lowercase()
                text.setLength(0)
                if (name == "item" || name == "entry") {
                    inItem = true
                    title = ""; link = ""; desc = ""; content = ""; date = ""
                } else if (inItem && name == "link") {
                    // Atom: <link href="..." rel="alternate"/>
                    val href = parser.getAttributeValue(null, "href")
                    val rel = parser.getAttributeValue(null, "rel")
                    if (!href.isNullOrBlank() && (rel == null || rel == "alternate")) link = href
                }
            }
            // Metin birden fazla parçaya bölünebilir (CDATA + entity); hepsini biriktir.
            XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inItem) text.append(parser.text)
            XmlPullParser.END_TAG -> {
                val name = parser.name.lowercase()
                if (inItem) {
                    val value = text.toString().trim()
                    when (name) {
                        "title" -> if (title.isBlank()) title = value
                        "link" -> if (link.isBlank()) link = value
                        "description", "summary" -> if (desc.isBlank()) desc = value
                        "content:encoded", "encoded", "content" -> if (content.isBlank()) content = value
                        "pubdate", "published", "updated", "dc:date" -> if (date.isBlank()) date = value
                    }
                    if (name == "item" || name == "entry") {
                        inItem = false
                        if (title.isNotBlank() && link.isNotBlank()) {
                            val body = stripHtml(content.ifBlank { desc }).take(MAX_CONTENT)
                            out += Article(
                                id = link,
                                title = stripHtml(title).replace('\n', ' '),
                                link = link,
                                description = stripHtml(desc).take(600),
                                content = body,
                                source = feed.title,
                                category = feed.category,
                                published = date,
                                saved = false,
                                ts = parseDate(date)
                            )
                        }
                    }
                }
                text.setLength(0)
            }
        }
        event = parser.next()
    }
    return out
}

// ---------------------------------------------------------------- Yardımcılar

private val datePatterns = listOf(
    "EEE, dd MMM yyyy HH:mm:ss Z",
    "EEE, dd MMM yyyy HH:mm:ss zzz",
    "dd MMM yyyy HH:mm:ss Z",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd HH:mm:ss"
)

/** RSS (RFC 822) ve Atom (ISO 8601) tarihlerini epoch ms'ye çevirir; çözemezse 0 döner. */
private fun parseDate(s: String): Long {
    val t = s.trim()
    if (t.isEmpty()) return 0L
    for (p in datePatterns) {
        val d = try { SimpleDateFormat(p, Locale.US).parse(t) } catch (_: Exception) { null }
        if (d != null) return d.time
    }
    return 0L
}

private fun formatDate(ts: Long): String =
    if (ts <= 0L) "" else SimpleDateFormat("d MMM yyyy, HH:mm", trLocale).format(Date(ts))

private fun stripHtml(s: String): String {
    val noScripts = s.replace(
        Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " "
    )
    // Html.fromHtml tüm entity'leri çözer (&#8217; &hellip; vb.)
    return Html.fromHtml(noScripts, Html.FROM_HTML_MODE_LEGACY).toString()
        .replace('\uFFFC', ' ')
        .replace(Regex("[ \\t\\u00A0]+"), " ")
        .replace(Regex("\\s*\\n\\s*\\n\\s*"), "\n\n")
        .replace(Regex("(?<!\\n)\\n(?!\\n)"), " ")
        .trim()
}

// Not: Java'da \W yalnızca ASCII'dir; ş ğ ı ü ö ç kelimeleri böler. Unicode harf sınıfı kullanılmalı.
private val wordSplit = Regex("[^\\p{L}\\p{N}]+")

private fun localSummary(text: String, maxSentences: Int): String {
    val sentences = text.split(Regex("(?<=[.!?…])\\s+")).map { it.trim() }.filter { it.length > 35 }
    if (sentences.isEmpty()) return text.take(700)
    if (sentences.size <= maxSentences) return sentences.joinToString(" ")

    fun words(s: String) = s.lowercase(trLocale).split(wordSplit).filter { it.length > 4 }
    val freq = sentences.flatMap { words(it) }.groupingBy { it }.eachCount()

    val scored = sentences.mapIndexed { i, s ->
        val w = words(s)
        val score = if (w.isEmpty()) 0.0 else w.sumOf { freq[it] ?: 0 }.toDouble() / Math.sqrt(w.size.toDouble())
        Triple(i, s, score)
    }
    // En yüksek puanlı cümleleri seç, ama metindeki orijinal sırayla göster.
    return scored.sortedByDescending { it.third }
        .take(maxSentences)
        .sortedBy { it.first }
        .joinToString(" ") { it.second }
}

/** TTS tek seferde ~4000 karakterden uzun metni reddeder; metni cümle sınırlarından parçalayıp sıraya ekler. */
private fun speakText(engine: TextToSpeech?, text: String) {
    if (engine == null || text.isBlank()) return
    val max = (TextToSpeech.getMaxSpeechInputLength() - 100).coerceAtLeast(500)
    engine.stop()
    var first = true
    val buf = StringBuilder()
    fun flush() {
        if (buf.isNotBlank()) {
            engine.speak(
                buf.toString(),
                if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null,
                "article-${System.nanoTime()}"
            )
            first = false
            buf.setLength(0)
        }
    }
    text.split(Regex("(?<=[.!?…])\\s+")).forEach { s ->
        if (buf.length + s.length + 1 > max) flush()
        if (s.length > max) {
            s.chunked(max).forEach { part -> buf.append(part); flush() }
        } else {
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(s)
        }
    }
    flush()
}

// ---------------------------------------------------------------- Activity

class MainActivity : ComponentActivity() {
    private lateinit var db: ArticleDb
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        db = ArticleDb(this)
        setContent { ScienceShowerApp(db, lifecycleScope) }
    }
}

@Composable
fun ScienceShowerApp(db: ArticleDb, scope: CoroutineScope) {
    val systemDark = isSystemInDarkTheme()
    var articles by remember { mutableStateOf<List<Article>>(emptyList()) }
    var feeds by remember { mutableStateOf<List<Feed>>(emptyList()) }
    var selected by remember { mutableStateOf<Article?>(null) }
    var tab by remember { mutableStateOf("Keşfet") }
    var dark by remember { mutableStateOf(db.setting("dark", systemDark.toString()) == "true") }
    var status by remember { mutableStateOf("RSS kaynakları hazır") }
    var busy by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    val context = LocalContext.current
    val view = LocalView.current
    val ai = remember { AiController(context.applicationContext, db, scope) }
    DisposableEffect(ai) { onDispose { ai.release() } }

    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { code ->
            if (code == TextToSpeech.SUCCESS) {
                // Dil, motor hazır olduktan SONRA ve doğru nesne üzerinde ayarlanmalı.
                val r = engine?.setLanguage(Locale.forLanguageTag("tr-TR"))
                ttsReady = r != null && r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        tts.value = engine
        onDispose {
            engine?.stop()
            engine?.shutdown()
            tts.value = null
        }
    }

    // Uygulama içi koyu/açık tema seçimine göre durum çubuğu simgeleri
    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
    }

    // Makale ekranından çıkınca sesli okumayı durdur
    LaunchedEffect(selected?.id) { if (selected == null) tts.value?.stop() }
    BackHandler(enabled = selected != null) { selected = null }

    suspend fun reload() {
        val a = withContext(Dispatchers.IO) { db.articles() }
        val f = withContext(Dispatchers.IO) { db.feeds() }
        articles = a
        feeds = f
    }

    fun refresh() {
        if (busy) return
        busy = true
        status = "Kaynaklar güncelleniyor…"
        scope.launch {
            try {
                val r = RssRepository(db).refresh()
                reload()
                status = "${r.added} makale alındı" +
                    (if (r.failed.isEmpty()) "" else " • Hata: ${r.failed.joinToString(", ")}")
            } catch (e: Exception) {
                status = "Güncelleme başarısız: ${e.message ?: "bilinmeyen hata"}"
            } finally {
                busy = false
            }
        }
    }

    fun toggleSaved(a: Article) {
        val newSaved = !a.saved
        articles = articles.map { if (it.id == a.id) it.copy(saved = newSaved) else it }
        if (selected?.id == a.id) selected = selected?.copy(saved = newSaved)
        scope.launch(Dispatchers.IO) { db.setSaved(a.id, newSaved) }
    }

    LaunchedEffect(Unit) {
        reload()
        if (articles.isEmpty()) refresh()
    }

    ScienceShowerTheme(darkTheme = dark) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    listOf("Keşfet", "Kategoriler", "Ara", "Kaydedilen", "Ayarlar").forEach { label ->
                        NavigationBarItem(
                            selected = tab == label,
                            onClick = { tab = label; selected = null },
                            icon = {
                                Icon(
                                    when (label) {
                                        "Keşfet" -> Icons.Rounded.Home
                                        "Kategoriler" -> Icons.Rounded.Category
                                        "Ara" -> Icons.Rounded.Search
                                        "Kaydedilen" -> Icons.Rounded.Bookmark
                                        else -> Icons.Rounded.Settings
                                    },
                                    null
                                )
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                val current = selected
                if (current != null) {
                    ArticleDetail(
                        a = current,
                        onBack = { selected = null },
                        onSave = { toggleSaved(current) },
                        onSpeak = {
                            if (!ttsReady) {
                                Toast.makeText(
                                    context,
                                    "Türkçe ses verisi bulunamadı. Telefonun Metin okuma ayarlarından Türkçe sesi yükleyin.",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                speakText(tts.value, current.title + ". " + current.content.ifBlank { current.description })
                            }
                        },
                        onStop = { tts.value?.stop() },
                        ai = ai
                    )
                } else when (tab) {
                    "Keşfet" -> FeedScreen(
                        headline = "Bilim dünyasına göz at.", status = status, list = articles, busy = busy,
                        showRefresh = true, emptyText = "RSS kaynaklarını yenileyerek makaleleri getir.",
                        refresh = { refresh() }, open = { selected = it }
                    )
                    "Kategoriler" -> CategoryScreen(articles) { selected = it }
                    "Ara" -> SearchScreen(articles) { selected = it }
                    "Kaydedilen" -> {
                        val saved = articles.filter { it.saved }
                        FeedScreen(
                            headline = "Kaydedilen makaleler", status = "${saved.size} makale", list = saved, busy = false,
                            showRefresh = false, emptyText = "Makale ekranında yer imi simgesine dokunarak kaydedebilirsin.",
                            refresh = {}, open = { selected = it }
                        )
                    }
                    else -> SettingsScreen(
                        dark = dark,
                        onDark = { v ->
                            dark = v
                            scope.launch(Dispatchers.IO) { db.setSetting("dark", v.toString()) }
                        },
                        feeds = feeds,
                        add = { showAdd = true },
                        remove = { url ->
                            scope.launch {
                                withContext(Dispatchers.IO) { db.removeFeed(url) }
                                reload()
                            }
                        },
                        refresh = { refresh() },
                        status = status,
                        ai = ai
                    )
                }
                if (showAdd) AddFeedDialog(
                    onDismiss = { showAdd = false },
                    onAdd = { url, title, cat ->
                        showAdd = false
                        scope.launch {
                            withContext(Dispatchers.IO) { db.addFeed(Feed(title, url, cat)) }
                            reload()
                            refresh()
                        }
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Ekranlar

@Composable
private fun FeedScreen(
    headline: String, status: String, list: List<Article>, busy: Boolean,
    showRefresh: Boolean, emptyText: String, refresh: () -> Unit, open: (Article) -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ScienceShower", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(headline, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showRefresh) {
                    IconButton(onClick = refresh, enabled = !busy) {
                        if (busy) CircularProgressIndicator(Modifier.size(22.dp)) else Icon(Icons.Rounded.Refresh, "Yenile")
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Henüz makale yok", fontWeight = FontWeight.Bold)
                        Text(emptyText)
                        if (showRefresh) Button(onClick = refresh, enabled = !busy) { Text("Şimdi güncelle") }
                    }
                }
            }
        }
        items(list, key = { it.id }) { ArticleCard(it, open) }
    }
}

@Composable
private fun ArticleCard(a: Article, open: (Article) -> Unit) {
    Card(onClick = { open(a) }, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "${a.category.uppercase(trLocale)} • ${a.source}",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
            Text(a.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                a.description.ifBlank { "Kaynağın makale sayfasını açarak devamını okuyabilirsin." },
                maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val date = formatDate(a.ts)
            if (date.isNotEmpty()) {
                Text(date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CategoryScreen(list: List<Article>, open: (Article) -> Unit) {
    // Kullanıcının eklediği özel kategoriler de görünsün
    val cats = remember(list) { (listOf("Bilim", "Teknoloji", "Gündem") + list.map { it.category }).distinct() }
    var cat by remember { mutableStateOf("Bilim") }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("Kategoriler", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            cats.forEach { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
        }
        val filtered = remember(list, cat) { list.filter { it.category.equals(cat, true) } }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(filtered, key = { it.id }) { ArticleCard(it, open) }
        }
    }
}

@Composable
private fun SearchScreen(list: List<Article>, open: (Article) -> Unit) {
    var q by remember { mutableStateOf("") }
    val results = remember(list, q) {
        if (q.isBlank()) list
        else list.filter { a -> listOf(a.title, a.description, a.content, a.source, a.category).any { it.contains(q, true) } }
    }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("Ara", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = q, onValueChange = { q = it },
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            placeholder = { Text("Başlık, içerik veya kaynak") }, singleLine = true
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(results, key = { it.id }) { ArticleCard(it, open) }
        }
    }
}

@Composable
private fun ArticleDetail(
    a: Article, onBack: () -> Unit, onSave: () -> Unit, onSpeak: () -> Unit, onStop: () -> Unit, ai: AiController
) {
    val context = LocalContext.current
    var showSummary by remember(a.id) { mutableStateOf(false) }
    var detailed by remember(a.id) { mutableStateOf(false) }
    val body = a.content.ifBlank { a.description }
    val summary = remember(a.id, showSummary, detailed) {
        if (showSummary) localSummary(body, if (detailed) 8 else 4) else ""
    }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") }
            Text("Makale", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSave) {
                Icon(
                    if (a.saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                    if (a.saved) "Kaydedilenlerden çıkar" else "Kaydet"
                )
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${a.source} • ${a.category}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(a.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val date = formatDate(a.ts)
                    if (date.isNotEmpty()) Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val err = ai.summarize(a, detailed)
                                if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            },
                            enabled = !ai.generating
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI özet")
                        }
                        if (ai.generating) OutlinedButton(onClick = { ai.abort() }) { Text("AI durdur") }
                        OutlinedButton(onClick = { showSummary = true }) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Yerel özet")
                        }
                        OutlinedButton(onClick = onSpeak) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sesli oku")
                        }
                        OutlinedButton(onClick = onStop) { Text("Durdur") }
                        OutlinedButton(onClick = { detailed = !detailed }) { Text(if (detailed) "Kısa" else "Detaylı") }
                    }
                }
            }
            if (ai.outputFor == a.id && (ai.output.isNotBlank() || ai.generating || ai.error != null)) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Yapay zekâ özeti (cihaz üzerinde)", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            if (ai.phase.isNotBlank()) {
                                Text(ai.phase, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (ai.output.isNotBlank()) Text(ai.output)
                            ai.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            Text(
                                "Küçük yerel modeller hata yapabilir; önemli bilgileri kaynaktan doğrula.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            if (summary.isNotBlank()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Cihaz üzerinde çıkarılan özet", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(summary)
                            Text(
                                "Not: Bu sürüm istatistiksel cümle seçimi yapar; üretken GGUF dil modeli değildir.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            item { Text("Makale içeriği", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            item {
                Text(
                    body.ifBlank { "Kaynak RSS tam metin sağlamadı. Orijinal makaleyi açmak için aşağıdaki bağlantıyı kullan." }
                )
            }
            item {
                Button(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.link)))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Bağlantı açılamadı", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Orijinal kaynağı aç") }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    dark: Boolean, onDark: (Boolean) -> Unit, feeds: List<Feed>,
    add: () -> Unit, remove: (String) -> Unit, refresh: () -> Unit, status: String, ai: AiController
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text("Ayarlar", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        item {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Koyu tema", fontWeight = FontWeight.Bold)
                        Text("Görünümü değiştir", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = dark, onCheckedChange = onDark)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("RSS kaynakları", fontWeight = FontWeight.Bold)
                    Text(status, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = refresh) { Text("Tüm kaynakları güncelle") }
                    OutlinedButton(onClick = add) { Text("RSS kaynağı ekle") }
                }
            }
        }
        items(feeds, key = { it.url }) { f ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${f.title} • ${f.category}", fontWeight = FontWeight.SemiBold)
                        Text(f.url, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { remove(f.url) }) { Icon(Icons.Rounded.Delete, "Kaynağı sil") }
                }
            }
        }
        item { AiModelsCard(ai) }
        item { Text("Makaleler cihazındaki SQLite veritabanında saklanır. RSS güncellemesi için internet gerekir.", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun AddFeedDialog(onDismiss: () -> Unit, onAdd: (String, String, String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("Bilim") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("RSS kaynağı ekle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Kaynak adı") }, singleLine = true)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("RSS URL (https://…)") }, singleLine = true)
                OutlinedTextField(value = cat, onValueChange = { cat = it }, label = { Text("Kategori") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(url.trim(), title.trim().ifBlank { "Özel kaynak" }, cat.trim().ifBlank { "Diğer" }) },
                // Manifest'te cleartext kapalı olduğu için yalnızca https kabul edilir
                enabled = url.trim().startsWith("https://")
            ) { Text("Ekle") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}
