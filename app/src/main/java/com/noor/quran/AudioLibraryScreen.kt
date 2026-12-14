package com.noor.quran

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private data class NoorAudioTrack(val uri: String, val title: String)

private fun readAudioPlaylist(context: Context): List<NoorAudioTrack> {
    val raw = context.getSharedPreferences("noor_audio_settings", Context.MODE_PRIVATE)
        .getString("playlist", "[]") ?: "[]"
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val uri = item.optString("uri")
            val title = item.optString("title")
            if (uri.isBlank()) null else NoorAudioTrack(uri, title.ifBlank { "فایل صوتی" })
        }
    }.getOrDefault(emptyList())
}

private fun saveAudioPlaylist(context: Context, tracks: List<NoorAudioTrack>) {
    val array = JSONArray()
    tracks.forEach { track ->
        array.put(JSONObject().put("uri", track.uri).put("title", track.title))
    }
    context.getSharedPreferences("noor_audio_settings", Context.MODE_PRIVATE)
        .edit().putString("playlist", array.toString()).apply()
}

private fun audioDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "فایل صوتی"
}

private fun formatAudioTime(milliseconds: Int): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
fun AudioLibraryScreen(modifier: Modifier) {
    val context = LocalContext.current
    var tracks by remember { mutableStateOf(readAudioPlaylist(context)) }
    var selectedIndex by remember { mutableIntStateOf(-1) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    fun persist(next: List<NoorAudioTrack>) {
        tracks = next
        saveAudioPlaylist(context, next)
    }

    fun playTrack(index: Int) {
        if (index !in tracks.indices) return
        try {
            player?.release()
            playing = false
            preparing = true
            duration = 0
            position = 0
            error = null
            selectedIndex = index
            val nextPlayer = MediaPlayer()
            player = nextPlayer
            nextPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            nextPlayer.setDataSource(context, Uri.parse(tracks[index].uri))
            nextPlayer.setOnPreparedListener { media ->
                preparing = false
                duration = media.duration.coerceAtLeast(0)
                media.start()
                playing = true
            }
            nextPlayer.setOnCompletionListener {
                playing = false
                if (selectedIndex + 1 < tracks.size) playTrack(selectedIndex + 1)
            }
            nextPlayer.setOnErrorListener { _, _, _ ->
                preparing = false
                playing = false
                error = "پخش این فایل ممکن نشد؛ فایل دیگری را امتحان کن."
                true
            }
            nextPlayer.prepareAsync()
        } catch (_: Exception) {
            preparing = false
            playing = false
            error = "بازکردن فایل صوتی ممکن نشد."
        }
    }

    DisposableEffect(player) {
        val activePlayer = player
        onDispose { runCatching { activePlayer?.release() } }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val additions = uris.mapNotNull { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                    NoorAudioTrack(uri.toString(), audioDisplayName(context, uri))
                }.getOrNull()
            }
            persist((tracks + additions).distinctBy { it.uri })
            error = if (additions.isEmpty()) "دسترسی به فایل‌ها ذخیره نشد؛ دوباره انتخاب کن." else null
        }
    }

    LaunchedEffect(playing, player) {
        while (playing && player != null) {
            position = runCatching { player?.currentPosition ?: 0 }.getOrDefault(position)
            delay(500)
        }
    }

    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("کتابخانه صوتی نور", color = Forest, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("فایل‌های تلاوت قرآن، دعا و مناجات را از گوشی اضافه کن.", color = Emerald, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Headphones, null, tint = Gold, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tracks.getOrNull(selectedIndex)?.title ?: "هنوز فایلی پخش نشده",
                            color = Forest, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(if (preparing) "در حال آماده‌سازی..." else if (playing) "در حال پخش" else "آماده پخش",
                            color = Color.Gray, fontSize = 11.sp)
                    }
                    IconButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                        Icon(Icons.Rounded.AddCircle, "افزودن فایل صوتی", tint = Emerald)
                    }
                }
                Slider(
                    value = position.coerceIn(0, duration.coerceAtLeast(1)).toFloat(),
                    onValueChange = { position = it.toInt() },
                    onValueChangeFinished = { runCatching { player?.seekTo(position) } },
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    enabled = duration > 0 && !preparing
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatAudioTime(position), color = Color.Gray, fontSize = 10.sp)
                    Text(formatAudioTime(duration), color = Color.Gray, fontSize = 10.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (selectedIndex > 0) playTrack(selectedIndex - 1) },
                        enabled = selectedIndex > 0 && !preparing) {
                        Icon(Icons.Rounded.SkipPrevious, "قبلی", tint = Forest)
                    }
                    FilledIconButton(
                        onClick = {
                            if (playing) {
                                runCatching { player?.pause() }
                                playing = false
                            } else if (player != null && duration > 0) {
                                runCatching { player?.start() }
                                playing = true
                            } else if (tracks.isNotEmpty()) {
                                playTrack(if (selectedIndex in tracks.indices) selectedIndex else 0)
                            }
                        },
                        enabled = !preparing && tracks.isNotEmpty(),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Forest)
                    ) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "پخش یا توقف")
                    }
                    IconButton(onClick = { if (selectedIndex + 1 < tracks.size) playTrack(selectedIndex + 1) },
                        enabled = selectedIndex >= -1 && selectedIndex + 1 < tracks.size && !preparing) {
                        Icon(Icons.Rounded.SkipNext, "بعدی", tint = Forest)
                    }
                }
                if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Emerald)
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("فهرست پخش", Modifier.weight(1f), color = Forest, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("${tracks.size} فایل", color = Color.Gray, fontSize = 11.sp)
            TextButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Rounded.Add, null)
                Text("افزودن")
            }
        }
        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.LibraryMusic, null, tint = Gold, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("فهرست صوتی خالی است", color = Forest, fontWeight = FontWeight.Bold)
                    Text("چند فایل صوتی را انتخاب کن تا به کتابخانه اضافه شوند.", color = Color.Gray, fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.uri }) { index, track ->
                    Card(
                        Modifier.fillMaxWidth().clickable { playTrack(index) },
                        colors = CardDefaults.cardColors(containerColor =
                            if (selectedIndex == index) Color(0xFFEAF0EB) else Color.White),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (selectedIndex == index && playing) Icons.Rounded.VolumeUp else Icons.Rounded.AudioFile,
                                null, tint = Emerald)
                            Spacer(Modifier.width(10.dp))
                            Text(track.title, Modifier.weight(1f), color = Ink, fontSize = 12.sp, maxLines = 2)
                            IconButton(onClick = {
                                if (selectedIndex == index) {
                                    player?.release()
                                    player = null
                                    selectedIndex = -1
                                    playing = false
                                    duration = 0
                                    position = 0
                                } else if (selectedIndex > index) selectedIndex--
                                persist(tracks.filterIndexed { i, _ -> i != index })
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, "حذف از فهرست", tint = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
        Text("فایل‌ها از حافظه گوشی اضافه می‌شوند و فقط روی همین دستگاه در دسترس‌اند. پخش صوت آنلاین یا فایل‌های از پیش بارگذاری‌شده هنوز فعال نیست.",
            color = Color.Gray, fontSize = 10.sp, lineHeight = 16.sp)
    }
}
