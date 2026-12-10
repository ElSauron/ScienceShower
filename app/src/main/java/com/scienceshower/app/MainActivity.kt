package com.scienceshower.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.scienceshower.app.ui.theme.ScienceShowerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ScienceShowerTheme { ScienceShowerApp() } }
    }
}

private data class Article(
    val category: String,
    val title: String,
    val source: String,
    val readingTime: String,
    val description: String
)

private val sampleArticles = listOf(
    Article("YAPAY ZEKÂ", "Yapay zekâ araştırmalarında yeni bir dönem", "Bilim ve Teknoloji", "6 dk", "Yeni yöntemler, makinelerin karmaşık görevleri daha verimli biçimde öğrenmesine yardımcı olabilir."),
    Article("UZAY", "James Webb teleskobu uzak galaksileri inceliyor", "Uzay Araştırmaları", "8 dk", "Gökbilimciler erken evrenin yapısını anlamak için yeni gözlemler üzerinde çalışıyor."),
    Article("BİYOLOJİ", "Hücrelerin iç iletişimine dair yeni ipuçları", "Bilim Gündemi", "5 dk", "Araştırmacılar hücrelerin çevresel değişimlere nasıl tepki verdiğini inceliyor.")
)

@Composable
fun ScienceShowerApp() {
    val nav = rememberNavController()
    var selectedTab by remember { mutableStateOf("home") }
    val tabs = listOf(
        Triple("home", "Keşfet", Icons.Rounded.Home),
        Triple("categories", "Kategoriler", Icons.Rounded.Category),
        Triple("search", "Ara", Icons.Rounded.Search),
        Triple("settings", "Ayarlar", Icons.Rounded.Settings)
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEach { (route, label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == route,
                        onClick = {
                            selectedTab = route
                            nav.navigate(route) { launchSingleTop = true }
                        },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "home",
            modifier = Modifier.padding(padding)
        ) {
            composable("home") { HomeScreen(onArticle = { nav.navigate("article") }) }
            composable("categories") { CategoriesScreen() }
            composable("search") { SearchScreen(onArticle = { nav.navigate("article") }) }
            composable("settings") { SettingsScreen() }
            composable("article") { ArticleScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

@Composable
private fun ScreenHeader(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HomeScreen(onArticle: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ScienceShower", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("Bilim dünyasına göz at.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Icon(Icons.Rounded.NotificationsNone, null, Modifier.padding(12.dp))
                }
            }
        }
        item { SectionTitle("Senin için önerilenler", "Güncel ve ilgi çekici okumalar") }
        item {
            FeaturedArticleCard(article = sampleArticles.first(), onClick = onArticle)
        }
        item { SectionTitle("Diğer başlıklar", "Yeni keşifler seni bekliyor") }
        items(sampleArticles.drop(1)) { article ->
            ArticleRow(article = article, onClick = onArticle)
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FeaturedArticleCard(article: Article, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(54.dp))
            }
            Text(article.category, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(article.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(article.description, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(article.source, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(article.readingTime, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ArticleRow(article: Article, onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(82.dp).clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Science, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(article.category, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(article.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${article.source} • ${article.readingTime}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CategoriesScreen() {
    val categories = listOf(
        "Yapay Zekâ & Veri Bilimi" to Icons.Rounded.Psychology,
        "Bilgisayar Bilimleri & Yazılım" to Icons.Rounded.Code,
        "Temel Bilimler" to Icons.Rounded.Science,
        "Sağlık & Tıp" to Icons.Rounded.MedicalServices,
        "Mühendislik & Uzay" to Icons.Rounded.RocketLaunch,
        "Teknoloji & Dünya Gündemi" to Icons.Rounded.Public
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Kategoriler", "İlgini çeken alanları keşfet") }
        items(categories) { (name, icon) ->
            Card(shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Rounded.ChevronRight, null)
                }
            }
        }
        item {
            OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Özel RSS kaynağı ekle")
            }
        }
    }
}

@Composable
private fun SearchScreen(onArticle: () -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeader("Ara", "Makalelerde ve kaynaklarda ara")
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Makale, konu veya kaynak ara") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            shape = RoundedCornerShape(18.dp), singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = true, onClick = {}, label = { Text("Tümü") })
            FilterChip(selected = false, onClick = {}, label = { Text("Başlık") })
            FilterChip(selected = false, onClick = {}, label = { Text("Özet") })
        }
        sampleArticles.filter { query.isBlank() || it.title.contains(query, true) || it.description.contains(query, true) }
            .forEach { ArticleRow(it, onArticle) }
    }
}

@Composable
private fun ArticleScreen(onBack: () -> Unit) {
    var showSummary by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Geri") }
            Text("Makale", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text(sampleArticles.first().category, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Text(sampleArticles.first().title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Kaynak: ${sampleArticles.first().source}  •  ${sampleArticles.first().readingTime}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { showSummary = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.AutoAwesome, null)
                Spacer(Modifier.width(6.dp))
                Text("AI ile özetle")
            }
            OutlinedButton(onClick = {}, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Article, null)
                Spacer(Modifier.width(6.dp))
                Text("Tam metin")
            }
        }
        if (showSummary) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Özet önizlemesi", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text("Bu alan, yerel AI modeli entegre edildiğinde makalenin içeriğine dayalı kısa ve detaylı özetleri gösterecek.")
                    Text("• Ana fikirler ve önemli bulgular burada listelenecek.")
                    Text("• Kaynakta bulunmayan bilgiler eklenmeyecek.")
                }
            }
        }
        Text("Makale içeriği", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "Bu ekran makale okuma alanının ilk arayüz prototipidir. RSS bağlantısı ve tam metin çıkarma katmanı eklendiğinde gerçek içerik burada gösterilecektir.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsScreen() {
    var darkMode by remember { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { ScreenHeader("Ayarlar", "ScienceShower deneyimini düzenle") }
        item {
            SettingSwitch("Koyu tema", "Açık ve koyu görünüm arasında geçiş", darkMode) { darkMode = it }
        }
        item {
            SettingSwitch("Yalnızca Wi-Fi ile güncelle", "Mobil veri kullanımını sınırla", wifiOnly) { wifiOnly = it }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Yerel AI modeli", fontWeight = FontWeight.Bold)
                    Text("Henüz yüklenmedi", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Model seçimi ve indirme yönetimi sonraki aşamada eklenecek.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Özet uzunluğu", fontWeight = FontWeight.Bold)
                    Text("Kısa / Detaylı", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sesli okuma", fontWeight = FontWeight.Bold)
                    Text("Android metin okuma motoru entegrasyonu sonraki aşamada.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onChecked)
        }
    }
}
