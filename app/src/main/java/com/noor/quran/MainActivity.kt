package com.noor.quran

import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import android.icu.text.SimpleDateFormat as IcuDateFormat
import android.icu.util.IslamicCalendar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Forest = Color(0xFF103D35)
private val Emerald = Color(0xFF1D705C)
private val Gold = Color(0xFFC9A45C)
private val Cream = Color(0xFFF6F4EE)
private val Ink = Color(0xFF202B27)

enum class AppPage { HOME, LIBRARY, AUDIO, SAVED, MESSAGES, SETTINGS }
enum class BookId { QURAN, NAHJ, SAHIFA, MAFATIH }

data class Book(
    val id: BookId,
    val title: String,
    val subtitle: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

data class SavedVerse(
    val key: String,
    val surahNumber: Int,
    val surahName: String,
    val ayahNumber: Int,
    val arabic: String
)

private fun readSavedVerses(context: android.content.Context): List<SavedVerse> {
    val raw = context.getSharedPreferences("noor_saved", android.content.Context.MODE_PRIVATE)
        .getString("verses", "[]") ?: "[]"
    return try {
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            SavedVerse(
                item.optString("key"),
                item.optInt("surahNumber"),
                item.optString("surahName"),
                item.optInt("ayahNumber"),
                item.optString("arabic")
            ).takeIf { it.key.isNotBlank() && it.arabic.isNotBlank() }
        }
    } catch (_: Exception) { emptyList() }
}

private fun writeSavedVerses(context: android.content.Context, verses: List<SavedVerse>) {
    val array = org.json.JSONArray()
    verses.forEach { verse ->
        array.put(JSONObject().apply {
            put("key", verse.key)
            put("surahNumber", verse.surahNumber)
            put("surahName", verse.surahName)
            put("ayahNumber", verse.ayahNumber)
            put("arabic", verse.arabic)
        })
    }
    context.getSharedPreferences("noor_saved", android.content.Context.MODE_PRIVATE)
        .edit().putString("verses", array.toString()).apply()
}

private val books = listOf(
    Book(BookId.QURAN, "قرآن کریم", "۱۱۴ سوره", "متن قرآن، ترجمه و تلاوت", Icons.Rounded.MenuBook),
    Book(BookId.NAHJ, "نهج‌البلاغه", "خطبه‌ها، نامه‌ها و حکمت‌ها", "گزیده‌ای از سخنان و نامه‌های امام علی (ع)", Icons.Rounded.AutoStories),
    Book(BookId.SAHIFA, "صحیفه سجادیه", "۵۴ دعا", "مجموعه دعاهای امام سجاد (ع)", Icons.Rounded.Spa),
    Book(BookId.MAFATIH, "مفاتیح‌الجنان", "دعاها، زیارات و اعمال", "مجموعه دعاها و اعمال عبادی", Icons.Rounded.Star)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NoorApp() }
    }
}

@Composable
fun NoorApp() {
    var page by remember { mutableStateOf(AppPage.HOME) }
    var selectedBook by remember { mutableStateOf<Book?>(null) }
    var language by remember { mutableStateOf("فارسی") }
    var offlineAll by remember { mutableStateOf(true) }
    var nightMode by remember { mutableStateOf(false) }

    val bg = if (nightMode) Color(0xFF111B18) else Cream
    val surface = if (nightMode) Color(0xFF1B2924) else Color.White
    val foreground = if (nightMode) Color(0xFFF2F0E8) else Ink

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Forest, secondary = Gold, background = bg, surface = surface,
        onBackground = foreground, onSurface = foreground
    )) {
        Scaffold(
            containerColor = bg,
            bottomBar = {
                NavigationBar(containerColor = surface) {
                    val tabs = listOf(
                        Triple("خانه", Icons.Rounded.Home, AppPage.HOME),
                        Triple("کتابخانه", Icons.Rounded.LocalLibrary, AppPage.LIBRARY),
                        Triple("صوت", Icons.Rounded.Headphones, AppPage.AUDIO),
                        Triple("ذخیره‌ها", Icons.Rounded.Bookmark, AppPage.SAVED),
                        Triple("پیام‌ها", Icons.Rounded.Mail, AppPage.MESSAGES),
                        Triple("تنظیمات", Icons.Rounded.Settings, AppPage.SETTINGS)
                    )
                    tabs.forEach { (label, icon, target) ->
                        NavigationBarItem(
                            selected = page == target,
                            onClick = { selectedBook = null; page = target },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            if (selectedBook != null) {
                BookDetailScreen(
                    selectedBook!!,
                    Modifier.padding(padding),
                    language,
                    onBack = { selectedBook = null }
                )
            } else when (page) {
                AppPage.HOME -> HomeScreen(Modifier.padding(padding), language) {
                    page = AppPage.LIBRARY
                }
                AppPage.LIBRARY -> LibraryScreen(Modifier.padding(padding)) { selectedBook = it }
                AppPage.AUDIO -> AudioScreen(Modifier.padding(padding))
                AppPage.SAVED -> SavedScreen(Modifier.padding(padding))
                AppPage.MESSAGES -> MessagesScreen(Modifier.padding(padding))
                AppPage.SETTINGS -> SettingsScreen(
                    Modifier.padding(padding), language, { language = it },
                    offlineAll, { offlineAll = it }, nightMode, { nightMode = it }
                )
            }
        }
    }
}

@Composable
fun HomeScreen(modifier: Modifier, language: String, onLibrary: () -> Unit) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("السلام علیک", color = Emerald, fontSize = 13.sp)
                    Text("به نور خوش آمدی", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Forest)
                    Text("کتابخانه همراه معارف اسلامی", color = Color.Gray, fontSize = 12.sp)
                }
                Image(
                    painter = painterResource(id = R.drawable.noor_logo),
                    contentDescription = "لوگوی نور",
                    modifier = Modifier.size(68.dp)
                )
            }
        }
        item { PrayerTimesCard() }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Forest), shape = RoundedCornerShape(25.dp)) {
                Column(Modifier.fillMaxWidth().padding(21.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("یک لحظه برای آرامش", color = Color(0xFFE5D4A8), fontSize = 13.sp)
                    Text("با نور، هر روز به دانایی نزدیک‌تر شو", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("قرآن، دعا و سخنان اهل‌بیت (ع)", color = Color(0xFFE1E9E5), fontSize = 12.sp)
                    Button(onClick = onLibrary, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Forest)) {
                        Text("ورود به کتابخانه", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item { Text("کتابخانه من", color = Forest, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
        items(books) { book -> BookCard(book) { onLibrary() } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAE5D8)), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudDone, null, tint = Emerald, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("آماده برای مطالعه آفلاین", color = Forest, fontWeight = FontWeight.Bold)
                        Text("پس از دریافت بسته‌های معتبر کتاب‌ها", color = Ink, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}


@Composable
fun PrayerTimesCard() {
    val context = LocalContext.current
    val locationClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    var prayerDay by remember { mutableStateOf<PrayerDay?>(null) }
    var message by remember { mutableStateOf("برای محاسبه دقیق اوقات شرعی، موقعیت مکانی را فعال کن.") }
    var loading by remember { mutableStateOf(false) }

    fun loadLocation() {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { message = "دسترسی موقعیت مکانی لازم است."; return }
        loading = true
        try {
            locationClient.getCurrentLocation(
                if (fine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                CancellationTokenSource().token
            ).addOnSuccessListener { location ->
                loading = false
                if (location == null) {
                    message = "موقعیت دریافت نشد؛ GPS یا خدمات مکان‌یابی گوشی را روشن کن و دوباره بزن."
                } else {
                    val label = try {
                        @Suppress("DEPRECATION")
                        Geocoder(context, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
                            ?.firstOrNull()?.locality ?: "موقعیت فعلی"
                    } catch (_: Exception) { "موقعیت فعلی" }
                    val day = PrayerCalculator.calculate(location.latitude, location.longitude,
                        LocalDate.now(ZoneId.systemDefault()), ZoneId.systemDefault(), label)
                    prayerDay = day
                    message = "محاسبه بر پایه روش جعفری (اثناعشری) · $label"
                    PrayerAlarmScheduler.schedule(context, location.latitude, location.longitude, label)
                }
            }.addOnFailureListener {
                loading = false
                message = "دریافت موقعیت ناموفق بود؛ دوباره تلاش کن."
            }
        } catch (_: SecurityException) {
            loading = false
            message = "مجوز موقعیت مکانی صادر نشده است."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true) loadLocation()
        else message = "بدون مجوز موقعیت، اوقات شرعی قابل محاسبه نیست."
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    var audioSelected by remember {
        mutableStateOf(context.getSharedPreferences("noor_prayer_settings", android.content.Context.MODE_PRIVATE)
            .getString("adhan_uri", null) != null)
    }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                context.getSharedPreferences("noor_prayer_settings", android.content.Context.MODE_PRIVATE)
                    .edit().putString("adhan_uri", uri.toString()).apply()
                audioSelected = true
                message = "فایل اذان ذخیره شد؛ هنگام وقت نماز به‌صورت خودکار پخش می‌شود."
            } catch (_: Exception) {
                message = "دسترسی به فایل صوتی ذخیره نشد؛ دوباره انتخاب کن."
            }
        }
    }

    val now = Date()
    val persian = remember(now.time) {
        IcuDateFormat("yyyy/MM/dd", android.icu.util.ULocale("fa_IR@calendar=persian")).format(now)
    }
    val hijri = remember(now.time) {
        val cal = IslamicCalendar()
        cal.timeInMillis = now.time
        IcuDateFormat("yyyy/MM/dd", Locale("fa")).apply { calendar = cal }.format(now)
    }
    val gregorian = remember(now.time) { IcuDateFormat("yyyy/MM/dd", Locale("fa")).format(now) }

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarMonth, null, tint = Emerald)
                Spacer(Modifier.width(8.dp))
                Text("تقویم و اوقات شرعی", color = Forest, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Text("شمسی: $persian    قمری: $hijri    میلادی: $gregorian", color = Ink, fontSize = 11.sp)
            Text(message, color = Color.Gray, fontSize = 11.sp)
            if (prayerDay == null) {
                Button(onClick = {
                    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (fine || coarse) loadLocation()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }, enabled = !loading, colors = ButtonDefaults.buttonColors(containerColor = Forest)) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.MyLocation, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (loading) "در حال دریافت موقعیت..." else "فعال‌سازی موقعیت و اوقات شرعی")
                }
            } else {
                prayerDay!!.moments.forEach { moment ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(moment.name, Modifier.weight(1f), color = Ink, fontSize = 13.sp)
                        Text(moment.dateTime.format(DateTimeFormatter.ofPattern("HH:mm")), color = Forest, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(onClick = { loadLocation() }) {
                    Icon(Icons.Rounded.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("به‌روزرسانی موقعیت و اوقات")
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                TextButton(onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("فعال‌کردن اعلان‌های نماز")
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                !(context.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()) {
                TextButton(onClick = {
                    try {
                        context.startActivity(android.content.Intent(
                            android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            android.net.Uri.parse("package:" + context.packageName)
                        ))
                    } catch (_: Exception) { }
                }) {
                    Text("فعال‌کردن زمان‌بندی دقیق اذان")
                }
            }
            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Rounded.MusicNote, null)
                Spacer(Modifier.width(6.dp))
                Text(if (audioSelected) "تغییر فایل صوتی اذان" else "انتخاب فایل صوتی اذان")
            }
            Text(
                if (audioSelected) "فایل انتخاب‌شده هنگام فرا رسیدن وقت نماز پخش می‌شود."
                else "برای پخش خودکار اذان، یک فایل صوتی از گوشی انتخاب کن.",
                color = Color.Gray, fontSize = 10.sp
            )
        }
    }
}

@Composable
fun LibraryScreen(modifier: Modifier, onBook: (Book) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filteredBooks = books.filter { book ->
        val term = query.trim()
        term.isEmpty() || book.title.contains(term, ignoreCase = true) ||
            book.subtitle.contains(term, ignoreCase = true) ||
            book.description.contains(term, ignoreCase = true)
    }
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("کتابخانه نور", fontSize = 26.sp, color = Forest, fontWeight = FontWeight.Bold)
        Text("چهار گنجینه در یک همراه", color = Emerald, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("جستجو در نام و توضیحات کتاب‌ها") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Rounded.Close, contentDescription = "پاک‌کردن جستجو")
                }
            },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            singleLine = true
        )
        Spacer(Modifier.height(14.dp))
        if (filteredBooks.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                Text("کتابی با این عبارت پیدا نشد.", color = Color.Gray)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(filteredBooks) { book -> BookCard(book) { onBook(book) } }
            }
        }
    }
}

@Composable
fun BookCard(book: Book, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(19.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(Color(0xFFEAF0EB), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                Icon(book.icon, null, tint = Emerald, modifier = Modifier.size(27.dp))
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, color = Forest, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(book.subtitle, color = Gold, fontSize = 11.sp)
                Text(book.description, color = Color.Gray, fontSize = 11.sp)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
        }
    }
}

@Composable
fun BookDetailScreen(book: Book, modifier: Modifier, language: String, onBack: () -> Unit) {
    if (book.id == BookId.QURAN) {
        QuranReaderScreen(modifier, onBack)
        return
    }
    if (book.id == BookId.NAHJ) {
        NahjReaderScreen(modifier, onBack)
        return
    }
    if (book.id == BookId.SAHIFA) {
        LicensedTextReaderScreen(
            modifier, onBack, "صحیفه سجادیه", "sahifa_sections.json",
            "متن عربی از ویکی‌مصدر · مجوز CC BY-SA"
        )
        return
    }
    if (book.id == BookId.MAFATIH) {
        MafatihPdfReaderScreen(modifier, onBack)
        return
    }
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, null, tint = Forest) }
            Text(book.title, color = Forest, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        Card(colors = CardDefaults.cardColors(containerColor = Forest), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(book.icon, null, tint = Gold, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text(book.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("نسخه چندزبانه · $language", color = Color(0xFFE6D9B9), fontSize = 12.sp)
            }
        }
        Text("بخش‌های کتاب", color = Forest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        val sections = when (book.id) {
            BookId.QURAN -> emptyList()
            BookId.NAHJ -> listOf("خطبه‌ها", "نامه‌ها", "حکمت‌ها")
            BookId.SAHIFA -> listOf("فهرست دعاها", "دعای مکارم‌الاخلاق", "مناجات‌ها")
            BookId.MAFATIH -> listOf("اعمال روزانه", "اعمال ماه‌ها", "زیارات", "تعقیبات نماز")
        }
        sections.forEach { section ->
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(section, Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "محتوای کامل این مجموعه پس از تأیید نسخه مرجع و مجوز انتشار اضافه می‌شود.",
            color = Color.Gray, fontSize = 11.sp, textAlign = TextAlign.Center
        )
    }
}

@Composable
fun MafatihPdfReaderScreen(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    var pageIndex by remember { mutableIntStateOf(0) }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pageIndex) {
        loading = true
        error = null
        try {
            val result = withContext(Dispatchers.IO) {
                val pdfFile = File(context.cacheDir, "mafatih_full.pdf")
                if (!pdfFile.exists() || pdfFile.length() < 20_000_000L) {
                    context.assets.open("mafatih_full.pdf").use { input ->
                        pdfFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount <= 0) throw IllegalStateException("فایل مفاتیح صفحه‌ای ندارد")
                        val safeIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
                        renderer.openPage(safeIndex).use { page ->
                            val targetWidth = 1400
                            val scale = targetWidth.toFloat() / page.width.toFloat()
                            val bitmap = Bitmap.createBitmap(
                                targetWidth,
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            Pair(bitmap, renderer.pageCount)
                        }
                    }
                }
            }
            pageBitmap = result.first
            pageCount = result.second
        } catch (e: Exception) {
            error = "باز کردن نسخه کامل مفاتیح انجام نشد: ${e.message ?: "خطای نامشخص"}"
        } finally {
            loading = false
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, null, tint = Forest) }
            Column(Modifier.weight(1f)) {
                Text("مفاتیح‌الجنان", color = Forest, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("نسخه چاپی کامل · اسکن ۶۱۸ صفحه‌ای", color = Color.Gray, fontSize = 10.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (pageIndex > 0) pageIndex-- }, enabled = pageIndex > 0) {
                Icon(Icons.Rounded.ChevronRight, null)
                Text("صفحه قبل")
            }
            Text(if (pageCount > 0) "صفحه ${pageIndex + 1} از $pageCount" else "در حال آماده‌سازی",
                color = Ink, fontSize = 12.sp)
            TextButton(onClick = { if (pageIndex + 1 < pageCount) pageIndex++ }, enabled = pageCount > 0 && pageIndex + 1 < pageCount) {
                Text("صفحه بعد")
                Icon(Icons.Rounded.ChevronLeft, null)
            }
        }
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Emerald)
            }
        } else if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
        } else if (pageBitmap != null) {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Image(
                        bitmap = pageBitmap!!.asImageBitmap(),
                        contentDescription = "صفحه ${pageIndex + 1} مفاتیح‌الجنان",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Text(
            "منبع: نسخهٔ چاپ تبریز ۱۳۱۶ شمسی / ۱۹۳۷ میلادی؛ فایل اسکن‌شده برای مطالعه آفلاین.",
            color = Color.Gray, fontSize = 9.sp, modifier = Modifier.padding(vertical = 5.dp)
        )
    }
}

data class LicensedTextSection(val title: String, val body: String)

private fun loadLicensedTextSections(context: android.content.Context, assetName: String): List<LicensedTextSection> {
    val raw = context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
    val array = org.json.JSONArray(raw)
    return (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val title = item.optString("title").trim()
        val body = item.optString("body").trim()
        if (body.isBlank()) null else LicensedTextSection(title.ifBlank { "بخش ${index + 1}" }, body)
    }
}

@Composable
fun LicensedTextReaderScreen(
    modifier: Modifier,
    onBack: () -> Unit,
    title: String,
    assetName: String,
    sourceLabel: String,
    warning: String? = null
) {
    val context = LocalContext.current
    var sections by remember(assetName) { mutableStateOf<List<LicensedTextSection>>(emptyList()) }
    var selected by remember { mutableStateOf<LicensedTextSection?>(null) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(assetName) {
        try {
            sections = withContext(Dispatchers.IO) { loadLicensedTextSections(context, assetName) }
        } catch (e: Exception) {
            error = "بارگذاری متن انجام نشد: ${e.message ?: "خطای نامشخص"}"
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (selected != null) selected = null else onBack() }) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = Forest)
            }
            Text(title, color = Forest, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
        if (selected == null) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("جستجو در متن") }
            )
            Text(sourceLabel, color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(vertical = 6.dp))
            if (warning != null) {
                Text(warning, color = Color(0xFF9A6B18), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFFFF4D9), RoundedCornerShape(10.dp)).padding(10.dp))
            }
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error)
            } else if (sections.isEmpty()) {
                CircularProgressIndicator(color = Emerald)
            } else {
                val filtered = sections.filter {
                    query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true)
                }
                Text("${filtered.size} بخش", color = Color.Gray, fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 6.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered) { section ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selected = section },
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(section.title, Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Medium)
                                Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
                            }
                        }
                    }
                }
            }
        } else {
            Text(selected!!.title, color = Forest, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn {
                item {
                    Text(
                        selected!!.body,
                        modifier = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(16.dp),
                        color = Ink, fontSize = 18.sp, lineHeight = 34.sp, textAlign = TextAlign.Right
                    )
                    Text(sourceLabel, color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }
}

data class NahjSection(val title: String, val body: String)

private fun loadNahjSections(context: android.content.Context): List<NahjSection> {
    val lines = context.assets.open("nahj_balaghah_openiti.mARkdown")
        .bufferedReader(Charsets.UTF_8).use { it.readLines() }
    val sections = mutableListOf<NahjSection>()
    var started = false
    var title = "مقدمه"
    val body = StringBuilder()
    fun saveSection() {
        val text = body.toString().trim()
        if (text.isNotBlank()) sections.add(NahjSection(title, text))
        body.clear()
    }
    lines.forEach { raw ->
        val line = raw.trim()
        if (!started) {
            if (line == "#META#Header#End#") started = true
            return@forEach
        }
        when {
            line.startsWith("### |") -> {
                saveSection()
                title = line.substringAfter("|").trim().ifBlank { "بخش بدون عنوان" }
            }
            line.startsWith("PageV") -> Unit
            line.startsWith("~~") -> body.append(line.removePrefix("~~").trim()).append('\n')
            line.startsWith("# ") -> body.append(line.removePrefix("# ").trim()).append('\n')
            line.isBlank() -> body.append('\n')
            line.startsWith("#") -> Unit
            else -> body.append(line).append('\n')
        }
    }
    saveSection()
    return sections
}

@Composable
fun NahjReaderScreen(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    var sections by remember { mutableStateOf<List<NahjSection>>(emptyList()) }
    var selected by remember { mutableStateOf<NahjSection?>(null) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            sections = withContext(Dispatchers.IO) { loadNahjSections(context) }
        } catch (e: Exception) {
            error = "بارگذاری متن نهج‌البلاغه انجام نشد: ${e.message ?: "خطای نامشخص"}"
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (selected != null) selected = null else onBack() }) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = Forest)
            }
            Text("نهج‌البلاغه", color = Forest, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        if (selected == null) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("جستجو در عنوان و متن") }
            )
            Text("متن عربی · نسخه OpenITI", color = Color.Gray, fontSize = 11.sp,
                modifier = Modifier.padding(vertical = 8.dp))
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error)
            } else if (sections.isEmpty()) {
                CircularProgressIndicator(color = Emerald)
            } else {
                val filtered = sections.filter {
                    query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    items(filtered) { section ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selected = section },
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            shape = RoundedCornerShape(15.dp)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(section.title, Modifier.weight(1f), color = Ink, fontWeight = FontWeight.SemiBold)
                                Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
                            }
                        }
                    }
                }
            }
        } else {
            Text(selected!!.title, color = Forest, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 10.dp))
            LazyColumn {
                item {
                    Text(
                        selected!!.body,
                        modifier = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(18.dp),
                        color = Ink, fontSize = 19.sp, lineHeight = 36.sp, textAlign = TextAlign.End
                    )
                    Text("منبع متن: OpenITI · نسخه عربی", color = Color.Gray, fontSize = 10.sp,
                        modifier = Modifier.padding(vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
fun QuranReaderScreen(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    var savedKeys by remember { mutableStateOf(readSavedVerses(context).map { it.key }.toSet()) }
    var surahs by remember { mutableStateOf<List<QuranSurah>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedSurah by remember { mutableStateOf<QuranSurah?>(null) }
    var query by remember { mutableStateOf("") }
    val readingPrefs = remember { context.getSharedPreferences("noor_reading_progress", android.content.Context.MODE_PRIVATE) }
    var lastSurahNumber by remember { mutableIntStateOf(readingPrefs.getInt("last_quran_surah", 1)) }
    val translationVersion = remember {
        runCatching {
            context.assets.open("quran_translation.json").bufferedReader(Charsets.UTF_8).use {
                org.json.JSONObject(it.readText()).optString("version")
            }
        }.getOrDefault("")
    }

    LaunchedEffect(Unit) {
        try {
            surahs = withContext(Dispatchers.IO) { QuranRepository.load(context) }
        } catch (error: Exception) {
            loadError = "بارگذاری متن قرآن ناموفق بود: ${error.message ?: "خطای نامشخص"}"
        }
    }

    if (selectedSurah != null) {
        Column(modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedSurah = null }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = Forest)
                }
                Column(Modifier.weight(1f)) {
                    Text(selectedSurah!!.name, color = Forest, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("سوره ${selectedSurah!!.number} · ${selectedSurah!!.ayahs.size} آیه", color = Color.Gray, fontSize = 12.sp)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(selectedSurah!!.ayahs) { ayah ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.End) {
                            Text(
                                ayah.arabic,
                                color = Ink,
                                fontSize = 25.sp,
                                lineHeight = 43.sp,
                                textAlign = TextAlign.End
                            )
                            if (ayah.translation.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    ayah.translation,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFF52645C),
                                    fontSize = 15.sp,
                                    lineHeight = 27.sp,
                                    textAlign = TextAlign.Start
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                val verseKey = "${selectedSurah!!.number}:${ayah.number}"
                                IconButton(onClick = {
                                    val current = readSavedVerses(context).toMutableList()
                                    if (verseKey in savedKeys) {
                                        current.removeAll { it.key == verseKey }
                                        savedKeys = savedKeys - verseKey
                                    } else {
                                        current.add(SavedVerse(
                                            verseKey, selectedSurah!!.number, selectedSurah!!.name,
                                            ayah.number, ayah.arabic
                                        ))
                                        savedKeys = savedKeys + verseKey
                                    }
                                    writeSavedVerses(context, current)
                                }) {
                                    Icon(
                                        if (verseKey in savedKeys) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = if (verseKey in savedKeys) "حذف از نشانک‌ها" else "ذخیره آیه",
                                        tint = if (verseKey in savedKeys) Gold else Emerald
                                    )
                                }
                                Text("﴿ ${ayah.number} ﴾", color = Gold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    } else {
        Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, null, tint = Forest) }
                Column {
                    Text("قرآن کریم", color = Forest, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("متن عربی: Tanzil · ترجمه فارسی: رواد / Islamhouse.com · QuranEnc · نسخه $translationVersion", color = Emerald, fontSize = 9.sp)
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("جستجوی نام سوره") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(15.dp)
            )
            Spacer(Modifier.height(10.dp))
            when {
                loadError != null -> Text(loadError!!, color = Color.Red, modifier = Modifier.padding(12.dp))
                surahs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Emerald)
                }
                else -> {
                    Text("۱۱۴ سوره · ${surahs.sumOf { it.ayahs.size }} آیه", color = Color.Gray, fontSize = 12.sp)
                    val lastSurah = surahs.firstOrNull { it.number == lastSurahNumber }
                    if (lastSurah != null && query.isBlank()) {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clickable {
                                selectedSurah = lastSurah
                            },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF0EB)),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.History, null, tint = Emerald)
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("ادامه مطالعه", color = Forest, fontWeight = FontWeight.Bold)
                                    Text("آخرین سوره: ${lastSurah.name}", color = Color.Gray, fontSize = 11.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
                            }
                        }
                    }
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(surahs.filter { surah ->
                            val term = query.trim()
                            term.isEmpty() || surah.name.contains(term, ignoreCase = true) ||
                                surah.number.toString() == term ||
                                surah.ayahs.any { it.arabic.contains(term, ignoreCase = true) }
                        }) { surah ->
                            Card(
                                Modifier.fillMaxWidth().clickable { selectedSurah = surah },
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                shape = RoundedCornerShape(15.dp)
                            ) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(38.dp).background(Color(0xFFEAF0EB), CircleShape), contentAlignment = Alignment.Center) {
                                        Text(surah.number.toString(), color = Forest, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(surah.name, color = Forest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                        Text("${surah.ayahs.size} آیه", color = Color.Gray, fontSize = 11.sp)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = Gold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AudioScreen(modifier: Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("noor_audio_settings", android.content.Context.MODE_PRIVATE) }
    var selectedUri by remember { mutableStateOf(prefs.getString("audio_uri", null)) }
    var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var audioError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        onDispose { player?.release() }
    }

    fun prepareAndPlay(uriText: String) {
        try {
            player?.release()
            playing = false
            preparing = true
            audioError = null
            player = android.media.MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, android.net.Uri.parse(uriText))
                setOnPreparedListener { media ->
                    preparing = false
                    media.start()
                    playing = true
                }
                setOnCompletionListener { playing = false }
                setOnErrorListener { _, _, _ ->
                    preparing = false
                    playing = false
                    audioError = "پخش این فایل ممکن نشد؛ فایل صوتی دیگری انتخاب کن."
                    true
                }
                prepareAsync()
            }
        } catch (_: Exception) {
            preparing = false
            playing = false
            audioError = "بازکردن فایل صوتی ممکن نشد."
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                selectedUri = uri.toString()
                prefs.edit().putString("audio_uri", uri.toString()).apply()
                prepareAndPlay(uri.toString())
            } catch (_: Exception) {
                audioError = "دسترسی به فایل ذخیره نشد؛ دوباره انتخابش کن."
            }
        }
    }

    Column(modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("مرکز صوت", fontSize = 26.sp, color = Forest, fontWeight = FontWeight.Bold)
        Text("پخش فایل‌های تلاوت و دعا از حافظه گوشی", color = Emerald)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Headphones, null, tint = Gold, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("پخش‌کننده نور", color = Forest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(if (selectedUri == null) "هنوز فایلی انتخاب نشده" else "فایل صوتی انتخاب شده است", color = Color.Gray, fontSize = 11.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { audioPicker.launch(arrayOf("audio/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = Forest)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null)
                        Spacer(Modifier.width(6.dp))
                        Text("انتخاب فایل صوتی")
                    }
                    if (selectedUri != null) {
                        OutlinedButton(
                            onClick = {
                                if (playing) {
                                    player?.pause()
                                    playing = false
                                } else if (player != null) {
                                    player?.start()
                                    playing = true
                                } else {
                                    prepareAndPlay(selectedUri!!)
                                }
                            },
                            enabled = !preparing
                        ) {
                            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(5.dp))
                            Text(if (preparing) "در حال آماده‌سازی" else if (playing) "توقف موقت" else "پخش")
                        }
                    }
                }
                if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Emerald)
                if (audioError != null) Text(audioError!!, color = Color.Red, fontSize = 12.sp)
                Text(
                    "فایل انتخاب‌شده روی همین گوشی پخش می‌شود و انتخاب آن ذخیره می‌ماند. برای پخش صوت کتاب‌ها، منابع صوتی معتبر باید جداگانه اضافه شوند.",
                    color = Color.Gray, fontSize = 11.sp, lineHeight = 18.sp
                )
            }
        }
    }
}

data class NoorMessage(val id: String, val title: String, val body: String, val date: String)

private suspend fun loadNoorMessages(): List<NoorMessage> = withContext(Dispatchers.IO) {
    val connection = (URL("https://raw.githubusercontent.com/aliakbar3360/noor-quran/main/messages.json").openConnection() as HttpURLConnection)
    connection.connectTimeout = 10000
    connection.readTimeout = 10000
    connection.requestMethod = "GET"
    try {
        val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val array = JSONObject(text).optJSONArray("messages") ?: org.json.JSONArray()
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            NoorMessage(item.optString("id"), item.optString("title"), item.optString("body"), item.optString("date"))
        }.reversed()
    } finally { connection.disconnect() }
}

@Composable
fun MessagesScreen(modifier: Modifier) {
    var messages by remember { mutableStateOf<List<NoorMessage>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        loading = true
        error = false
        try { messages = loadNoorMessages() } catch (_: Exception) { error = true }
        loading = false
    }
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("پیام‌های نور", color = Forest, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("اطلاعیه‌ها و پیام‌های مدیر برنامه", color = Emerald, fontSize = 12.sp)
            }
            IconButton(onClick = { refresh++ }) { Icon(Icons.Rounded.Refresh, "تازه‌سازی", tint = Forest) }
        }
        Spacer(Modifier.height(14.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Emerald) }
            error -> Column(Modifier.fillMaxWidth().padding(top = 35.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.CloudOff, null, tint = Gold, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text("دریافت پیام‌ها ممکن نشد.", color = Forest, fontWeight = FontWeight.Bold)
                Text("اتصال اینترنت را بررسی کن و دوباره تلاش کن.", color = Color.Gray, fontSize = 12.sp)
                TextButton(onClick = { refresh++ }) { Text("تلاش دوباره") }
            }
            messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MarkEmailRead, null, tint = Gold, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("فعلاً پیامی ثبت نشده است.", color = Forest, fontWeight = FontWeight.Bold)
                    Text("پیام‌های جدید مدیر در این بخش نمایش داده می‌شوند.", color = Color.Gray, fontSize = 12.sp)
                }
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(messages) { message ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Campaign, null, tint = Gold)
                                Spacer(Modifier.width(8.dp))
                                Text(message.title, Modifier.weight(1f), color = Forest, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(message.body, color = Ink, fontSize = 14.sp, lineHeight = 24.sp)
                            if (message.date.isNotBlank()) Text(message.date, color = Color.Gray, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SavedScreen(modifier: Modifier) {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(readSavedVerses(context)) }
    LaunchedEffect(Unit) { saved = readSavedVerses(context) }
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Text("نشانک‌ها و ذخیره‌ها", fontSize = 25.sp, color = Forest, fontWeight = FontWeight.Bold)
        Text("آیه‌هایی که برای مطالعه بعدی نگه داشته‌ای.", color = Emerald, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        if (saved.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.BookmarkBorder, null, tint = Gold, modifier = Modifier.size(55.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("هنوز آیه‌ای ذخیره نکرده‌ای.", color = Forest, fontWeight = FontWeight.Bold)
                    Text("در صفحه قرآن، روی نشانک کنار هر آیه بزن.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(saved, key = { it.key }) { verse ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(15.dp), horizontalAlignment = Alignment.End) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${verse.surahName} · آیه ${verse.ayahNumber}", Modifier.weight(1f), color = Forest, fontWeight = FontWeight.Bold)
                                IconButton(onClick = {
                                    saved = saved.filterNot { it.key == verse.key }
                                    writeSavedVerses(context, saved)
                                }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف نشانک", tint = Gold)
                                }
                            }
                            Text(verse.arabic, color = Ink, fontSize = 23.sp, lineHeight = 40.sp, textAlign = TextAlign.End)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    modifier: Modifier, language: String, onLanguage: (String) -> Unit,
    offline: Boolean, onOffline: (Boolean) -> Unit,
    night: Boolean, onNight: (Boolean) -> Unit
) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("تنظیمات نور", fontSize = 26.sp, color = Forest, fontWeight = FontWeight.Bold)
        Text("زبان برنامه و شیوه مطالعه را انتخاب کن.", color = Emerald)
        Text("زبان ترجمه", color = Forest, fontWeight = FontWeight.Bold)
        listOf("فارسی", "دری", "English").forEach { option ->
            Row(
                Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(14.dp))
                    .clickable { onLanguage(option) }.padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(option, Modifier.weight(1f), color = Ink)
                RadioButton(selected = language == option, onClick = { onLanguage(option) })
            }
        }
        HorizontalDivider()
        SettingSwitch("دریافت بسته کامل آفلاین", "هدف این تنظیم، دسترسی بدون اینترنت به چهار کتاب است.", offline, onOffline)
        SettingSwitch("حالت شب", "مطالعه راحت‌تر در محیط کم‌نور.", night, onNight)
        HorizontalDivider()
        Text("درباره نور", color = Forest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(
            "کتابخانه جامع اسلامی شامل قرآن کریم، نهج‌البلاغه، صحیفه سجادیه و مفاتیح‌الجنان.",
            color = Color.Gray, fontSize = 12.sp
        )
        Text("ارائه‌شده توسط:", color = Color.Gray, fontSize = 11.sp)
        Text(
            "مجمع هیئت‌های مذهبی مهاجرین افغانستانی مقیم حسن‌آباد فشافویه",
            color = Forest, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
        )
        Text("برنامه‌نویس: Aliakbar Mohammadi", color = Forest, fontWeight = FontWeight.Medium, fontSize = 12.sp)
        Text("نسخه ۰.۳ · نور", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Forest, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color.Gray, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
