package com.scienceshower.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Xml
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import com.scienceshower.app.ui.theme.ScienceShowerTheme
import com.scienceshower.app.ui.theme.Pink
import com.scienceshower.app.ui.theme.DeepPink
import com.scienceshower.app.ui.theme.BeigeWhite
import com.scienceshower.app.ui.theme.WarmWhite
import com.scienceshower.app.ui.theme.Ink
import com.scienceshower.app.ui.theme.SoftBeige
import com.scienceshower.app.ui.theme.MutedInk

data class Article(
    val id: String, val title: String, val link: String, val description: String,
    val content: String, val source: String, val category: String, val published: String,
    val saved: Boolean = false
)

data class Feed(val title: String, val url: String, val category: String)

class ArticleDb(context: Context) : SQLiteOpenHelper(context, "scienceshower.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE articles(id TEXT PRIMARY KEY,title TEXT,link TEXT,description TEXT,content TEXT,source TEXT,category TEXT,published TEXT,saved INTEGER DEFAULT 0)""")
        db.execSQL("""CREATE TABLE feeds(url TEXT PRIMARY KEY,title TEXT,category TEXT)""")
        db.execSQL("CREATE TABLE settings(k TEXT PRIMARY KEY,v TEXT)")
        defaultFeeds.forEach { f ->
            db.execSQL("INSERT OR IGNORE INTO feeds(url,title,category) VALUES(?,?,?)", arrayOf(f.url, f.title, f.category))
        }
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    fun articles(): List<Article> {
        val out = mutableListOf<Article>()
        readableDatabase.rawQuery("SELECT * FROM articles ORDER BY published DESC", null).use { c ->
            while (c.moveToNext()) out += Article(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7),c.getInt(8)==1)
        }
        return out
    }
    fun upsert(a: Article) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO articles VALUES(?,?,?,?,?,?,?,?,COALESCE((SELECT saved FROM articles WHERE id=?),0))",
            arrayOf(a.id,a.title,a.link,a.description,a.content,a.source,a.category,a.published,a.id))
    }
    fun toggleSaved(id: String) { writableDatabase.execSQL("UPDATE articles SET saved=CASE saved WHEN 1 THEN 0 ELSE 1 END WHERE id=?", arrayOf(id)) }
    fun feeds(): List<Feed> {
        val out= mutableListOf<Feed>()
        readableDatabase.rawQuery("SELECT title,url,category FROM feeds ORDER BY title",null).use { c -> while(c.moveToNext()) out += Feed(c.getString(0),c.getString(1),c.getString(2)) }
        return out
    }
    fun addFeed(f: Feed) { writableDatabase.execSQL("INSERT OR REPLACE INTO feeds VALUES(?,?,?)",arrayOf(f.url,f.title,f.category)) }
    fun removeFeed(url: String) { writableDatabase.delete("feeds","url=?",arrayOf(url)) }
    fun setting(key:String, fallback:String):String {
        readableDatabase.rawQuery("SELECT v FROM settings WHERE k=?",arrayOf(key)).use { if(it.moveToFirst()) return it.getString(0) }
        return fallback
    }
    fun setSetting(key:String,value:String) { writableDatabase.execSQL("INSERT OR REPLACE INTO settings VALUES(?,?)",arrayOf(key,value)) }
}

private val defaultFeeds = listOf(
    Feed("Evrim Ağacı","https://evrimagaci.org/rss.xml","Bilim"),
    Feed("TÜBİTAK","https://www.tubitak.gov.tr/rss.xml","Bilim"),
    Feed("Arkeofili","https://arkeofili.com/feed/","Bilim"),
    Feed("Webtekno","https://www.webtekno.com/rss.xml","Teknoloji"),
    Feed("ShiftDelete","https://shiftdelete.net/feed","Teknoloji"),
    Feed("DonanımHaber","https://www.donanimhaber.com/rss/tum/","Teknoloji"),
    Feed("Technopat","https://www.technopat.net/feed/","Teknoloji"),
    Feed("LOG","https://www.log.com.tr/feed/","Teknoloji"),
    Feed("BBC Türkçe","https://feeds.bbci.co.uk/turkce/rss.xml","Gündem"),
    Feed("NTV","https://www.ntv.com.tr/son-dakika.rss","Gündem"),
    Feed("CNN Türk","https://www.cnnturk.com/feed/rss/all/news","Gündem"),
    Feed("Euronews Türkçe","https://tr.euronews.com/rss","Gündem"),
    Feed("Diken","https://www.diken.com.tr/feed/","Gündem"),
    Feed("Medyascope","https://medyascope.tv/feed/","Gündem")
)

class RssRepository(private val db: ArticleDb) {
    suspend fun refresh(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var added=0; var failed=0
        db.feeds().forEach { feed ->
            try {
                val conn= URL(feed.url).openConnection() as HttpURLConnection
                conn.connectTimeout=12000; conn.readTimeout=15000
                conn.setRequestProperty("User-Agent","ScienceShower/1.0 (Android RSS reader)")
                conn.instanceFollowRedirects=true
                conn.inputStream.use { input ->
                    val parser=Xml.newPullParser()
                    parser.setInput(input,"UTF-8")
                    var event=parser.eventType
                    var inItem=false; var tag=""; var title=""; var link=""; var desc=""; var content=""; var date=""
                    while(event != XmlPullParser.END_DOCUMENT) {
                        when(event) {
                            XmlPullParser.START_TAG -> {
                                tag=parser.name.lowercase()
                                if(tag=="item" || tag=="entry") { inItem=true; title="";link="";desc="";content="";date="" }
                                if(inItem && tag=="link") {
                                    val href=parser.getAttributeValue(null,"href")
                                    if(!href.isNullOrBlank()) link=href
                                }
                            }
                            XmlPullParser.TEXT, XmlPullParser.CDSECT -> if(inItem) {
                                val value=parser.text?.trim().orEmpty()
                                when(tag) {
                                    "title" -> if(title.isBlank()) title=value
                                    "link" -> if(link.isBlank()) link=value
                                    "description","summary" -> if(desc.isBlank()) desc=value
                                    "content:encoded","encoded","content" -> if(content.isBlank()) content=value
                                    "pubdate","published","updated" -> if(date.isBlank()) date=value
                                }
                            }
                            XmlPullParser.END_TAG -> if(parser.name.equals("item",true) || parser.name.equals("entry",true)) {
                                inItem=false
                                if(title.isNotBlank() && link.isNotBlank()) {
                                    val clean=stripHtml(if(content.isNotBlank()) content else desc)
                                    val id=link
                                    db.upsert(Article(id,title,link,stripHtml(desc).take(600),clean,feed.title,feed.category,date))
                                    added++
                                }
                            }
                        }
                        event=parser.next()
                    }
                }
                conn.disconnect()
            } catch (_: Exception) { failed++ }
        }
        added to failed
    }
}

private fun engineLanguage(engine: TextToSpeech?) {
    engine?.language = Locale("tr", "TR")
}

private fun stripHtml(s:String):String = s.replace(Regex("<script[^>]*>.*?</script>", RegexOption.IGNORE_CASE)," ")
    .replace(Regex("<[^>]+>")," ").replace("&nbsp;"," ").replace("&amp;","&")
    .replace("&quot;","\"").replace("&#39;","'").replace(Regex("\\s+")," ").trim()

private fun localSummary(text:String, maxSentences:Int):String {
    val sentences=text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length>35 }
    if(sentences.isEmpty()) return text.take(700)
    val words=sentences.flatMap { it.lowercase().split(Regex("\\W+")).filter { w -> w.length>4 } }
    val freq=words.groupingBy { it }.eachCount()
    return sentences.sortedByDescending { s -> s.lowercase().split(Regex("\\W+")).sumOf { freq[it] ?: 0 } }
        .take(maxSentences).joinToString(" ").ifBlank { sentences.take(maxSentences).joinToString(" ") }
}

class MainActivity : ComponentActivity() {
    private lateinit var db: ArticleDb
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db=ArticleDb(this)
        setContent { ScienceShowerTheme { ScienceShowerApp(db, lifecycleScope) } }
    }
}

@Composable
fun ScienceShowerApp(db: ArticleDb, scope: kotlinx.coroutines.CoroutineScope) {
    var articles by remember { mutableStateOf(db.articles()) }
    var feeds by remember { mutableStateOf(db.feeds()) }
    var selected by remember { mutableStateOf<Article?>(null) }
    var tab by remember { mutableStateOf("Keşfet") }
    var dark by remember { mutableStateOf(db.setting("dark","false")=="true") }
    var status by remember { mutableStateOf("RSS kaynakları hazır") }
    var busy by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        val engine=TextToSpeech(context) { code ->
            if(code==TextToSpeech.SUCCESS) engineLanguage(tts.value)
        }
        tts.value=engine
        engine.language=Locale("tr","TR")
        onDispose { engine.stop(); engine.shutdown() }
    }
    fun reload() { articles=db.articles(); feeds=db.feeds() }
    fun refresh() {
        if(busy) return
        busy=true; status="Kaynaklar güncelleniyor…"
        scope.launch {
            val result=RssRepository(db).refresh()
            reload(); busy=false
            status="${result.first} makale alındı • ${result.second} kaynakta hata"
        }
    }
    LaunchedEffect(Unit) {
        if (articles.isEmpty()) refresh()
    }
    MaterialTheme(colorScheme=if(dark) darkColorScheme(primary=Pink,secondary=DeepPink) else lightColorScheme(primary=Pink,secondary=DeepPink,background=BeigeWhite,surface=WarmWhite,onSurface=Ink,surfaceVariant=SoftBeige,onSurfaceVariant=MutedInk)) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    listOf("Keşfet","Kategoriler","Ara","Kaydedilen","Ayarlar").forEach { label ->
                        NavigationBarItem(selected=tab==label,onClick={tab=label;selected=null},
                            icon={Icon(when(label){"Keşfet"->Icons.Rounded.Home;"Kategoriler"->Icons.Rounded.Category;"Ara"->Icons.Rounded.Search;"Kaydedilen"->Icons.Rounded.Bookmark;"Ayarlar"->Icons.Rounded.Settings;else->Icons.Rounded.Home},null)},
                            label={Text(label)})
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if(selected!=null) ArticleDetail(selected!!, onBack={selected=null}, onSave={
                    val id=selected!!.id
                    db.toggleSaved(id); reload()
                    selected=articles.find { it.id==id }
                }, onSpeak={tts.value?.speak(selected!!.content.ifBlank{selected!!.description},TextToSpeech.QUEUE_FLUSH,null,"article")})
                else when(tab) {
                    "Keşfet" -> FeedScreen(articles,status,busy,{refresh()},{selected=it})
                    "Kategoriler" -> CategoryScreen(articles,{selected=it})
                    "Ara" -> SearchScreen(articles,{selected=it})
                    "Kaydedilen" -> FeedScreen(articles.filter{it.saved},"Kaydedilen makaleler",false,{reload()},{selected=it})
                    else -> SettingsScreen(dark,{dark=it;db.setSetting("dark",it.toString())},feeds,
                        {showAdd=true},{url->db.removeFeed(url);reload()},{refresh()},status)
                }
                if(showAdd) AddFeedDialog(onDismiss={showAdd=false},onAdd={url,title,cat->
                    db.addFeed(Feed(title,url,cat));reload();showAdd=false;refresh()
                })
            }
        }
    }
}

@Composable private fun FeedScreen(items:List<Article>, status:String, busy:Boolean, refresh:()->Unit, open:(Article)->Unit) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ScienceShower",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                    Text("Bilim dünyasına göz at.",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                    Text(status,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick=refresh,enabled=!busy){ if(busy) CircularProgressIndicator(Modifier.size(22.dp)) else Icon(Icons.Rounded.Refresh,"Yenile") }
            }
        }
        if(items.isEmpty()) item {
            Card { Column(Modifier.padding(18.dp)) {
                Text("Henüz makale yok",fontWeight=FontWeight.Bold)
                Text("RSS kaynaklarını yenileyerek makaleleri getir.")
                Button(onClick=refresh,enabled=!busy){Text("Şimdi güncelle")}
            } }
        }
        items(items, key={it.id}) { ArticleCard(it,open) }
    }
}
@Composable private fun ArticleCard(a:Article,open:(Article)->Unit) {
    Card(onClick={open(a)},shape=RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("${a.category.uppercase()} • ${a.source}",color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold)
            Text(a.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            Text(a.description.ifBlank{"Kaynağın makale sayfasını açarak devamını okuyabilirsin."},maxLines=3,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(a.published,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable private fun CategoryScreen(items:List<Article>,open:(Article)->Unit) {
    val cats=listOf("Bilim","Teknoloji","Gündem")
    var cat by remember { mutableStateOf("Bilim") }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("Kategoriler",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { cats.forEach { FilterChip(cat==it,{cat=it},label={Text(it)}) } }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) { items(items.filter{it.category.equals(cat,true)}) { ArticleCard(it,open) } }
    }
}
@Composable private fun SearchScreen(items:List<Article>,open:(Article)->Unit) {
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Text("Ara",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
        OutlinedTextField(q,{q=it},Modifier.fillMaxWidth(),placeholder={Text("Başlık, içerik veya kaynak")},singleLine=true)
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            items(items.filter { q.isBlank() || listOf(it.title,it.description,it.content,it.source,it.category).any { s -> s.contains(q,true) } }) { ArticleCard(it,open) }
        }
    }
}
@Composable private fun ArticleDetail(a:Article,onBack:()->Unit,onSave:()->Unit,onSpeak:()->Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var summary by remember(a.id) { mutableStateOf("") }
    var detailed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onBack){Icon(Icons.Rounded.ArrowBack,"Geri")}
            Text("Makale",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick=onSave){Icon(Icons.Rounded.BookmarkAdd,"Kaydet")}
        }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                Text("${a.source} • ${a.category}",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                Text(a.title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text(a.published,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={summary=localSummary(a.content.ifBlank{a.description},if(detailed)8 else 4)}){Icon(Icons.Rounded.AutoAwesome,null);Text("Yerel özet")}
                    OutlinedButton(onClick=onSpeak){Icon(Icons.Rounded.VolumeUp,null);Text("Sesli oku")}
                    OutlinedButton(onClick={detailed=!detailed}){Text(if(detailed)"Kısa" else "Detaylı")}
                }
            }
            if(summary.isNotBlank()) item { Card { Column(Modifier.padding(14.dp)) {
                Text("Cihaz üzerinde çıkarılan özet",fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                Text(summary)
                Text("Not: Bu sürüm istatistiksel cümle seçimi yapar; üretken GGUF dil modeli değildir.",style=MaterialTheme.typography.labelSmall)
            } } }
            item { Text("Makale içeriği",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold) }
            item { Text(a.content.ifBlank{a.description.ifBlank{"Kaynak RSS tam metin sağlamadı. Orijinal makaleyi açmak için aşağıdaki bağlantıyı kullan."}}) }
            item { Button(onClick={ try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(a.link))) } catch (_:Exception){} }){Text("Orijinal kaynağı aç")} }
        }
    }
}
@Composable private fun SettingsScreen(dark:Boolean,onDark:(Boolean)->Unit,feeds:List<Feed>,add:()->Unit,remove:(String)->Unit,refresh:()->Unit,status:String) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text("Ayarlar",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold) }
        item { Card { Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)){Text("Koyu tema",fontWeight=FontWeight.Bold);Text("Görünümü değiştir",style=MaterialTheme.typography.bodySmall)}
            Switch(dark,onDark)
        } } }
        item { Card { Column(Modifier.padding(16.dp)) {
            Text("RSS kaynakları",fontWeight=FontWeight.Bold)
            Text(status,style=MaterialTheme.typography.bodySmall)
            Button(onClick=refresh){Text("Tüm kaynakları güncelle")}
            OutlinedButton(onClick=add){Text("RSS kaynağı ekle")}
        } } }
        items(feeds) { f -> Card { Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)){Text(f.title,fontWeight=FontWeight.SemiBold);Text(f.url,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)}
            IconButton(onClick={remove(f.url)}){Icon(Icons.Rounded.Delete,"Kaynağı sil")}
        } } }
        item { Card { Column(Modifier.padding(16.dp)) {
            Text("Yerel yapay zekâ",fontWeight=FontWeight.Bold)
            Text("Bu sürümde gerçek GGUF çıkarım motoru henüz paketlenmedi. Makale özetleme internet kullanmadan çalışan yerel cümle seçicisidir. GGUF model indirme ve llama.cpp bağlantısı sonraki entegrasyon gerektirir.")
        } } }
        item { Text("Makaleler cihazındaki SQLite veritabanında saklanır. RSS güncellemesi için internet gerekir.",style=MaterialTheme.typography.bodySmall) }
    }
}
@Composable private fun AddFeedDialog(onDismiss:()->Unit,onAdd:(String,String,String)->Unit) {
    var url by remember { mutableStateOf("") }; var title by remember { mutableStateOf("") }; var cat by remember { mutableStateOf("Bilim") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("RSS kaynağı ekle")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title,{title=it},label={Text("Kaynak adı")})
            OutlinedTextField(url,{url=it},label={Text("RSS URL")})
            OutlinedTextField(cat,{cat=it},label={Text("Kategori")})
        }
    },confirmButton={TextButton(onClick={onAdd(url.trim(),title.trim().ifBlank{"Özel kaynak"},cat.trim().ifBlank{"Diğer"})},enabled=url.startsWith("https://")||url.startsWith("http://")){Text("Ekle")}},dismissButton={TextButton(onClick=onDismiss){Text("Vazgeç")}})
}
