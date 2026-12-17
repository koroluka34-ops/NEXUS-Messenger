package com.nexus.messenger

import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.app.DownloadManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Ink = Color(0xFF101827)
private val Panel = Color(0xFF172235)
private val Accent = Color(0xFF5B8CFF)
private val Muted = Color(0xFF91A0B7)

data class NexusChat(val id: String, val title: String)
data class NexusMessage(val id: String, val text: String, val mine: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusApp(applicationContext) }
    }
}


private data class NexusUpdate(val version: String, val url: String, val notes: String)

private suspend fun checkNexusUpdate(context: Context): NexusUpdate? = withContext(Dispatchers.IO) {
    val connection = URL("https://api.github.com/repos/koroluka34-ops/NEXUS-Messenger/releases/latest").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "NEXUS-Messenger-Android")
        if (connection.responseCode !in 200..299) return@withContext null
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = release.optString("tag_name").removePrefix("v")
        val assets = release.optJSONArray("assets") ?: org.json.JSONArray()
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name").endsWith(".apk", true)) { apkUrl = asset.optString("browser_download_url"); break }
        }
        if (apkUrl.isBlank() || tag.isBlank()) return@withContext null
        val installed = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName ?: "0.0.0"
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
        }
        fun parts(v: String) = v.split(".").map { it.toIntOrNull() ?: 0 }
        val remote = parts(tag); val local = parts(installed)
        val newer = (0 until maxOf(remote.size, local.size)).firstNotNullOfOrNull { i ->
            val a = remote.getOrElse(i) { 0 }; val b = local.getOrElse(i) { 0 }
            if (a != b) a > b else null
        } ?: false
        if (newer) NexusUpdate(tag, apkUrl, release.optString("body")) else null
    } finally { connection.disconnect() }
}

private fun startNexusApkDownload(context: Context, update: NexusUpdate, onStatus: (String) -> Unit) {
    if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
        onStatus("Разреши установку обновлений для NEXUS и нажми «Установить» ещё раз.")
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    }
    val request = DownloadManager.Request(Uri.parse(update.url))
        .setTitle("Обновление NEXUS " + update.version)
        .setDescription("Загрузка обновления приложения")
        .setMimeType("application/vnd.android.package-archive")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "NEXUS-Messenger-" + update.version + ".apk")
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val downloadId = manager.enqueue(request)
    onStatus("Загружаю обновление…")
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != downloadId) return
            try {
                val uri = manager.getUriForDownloadedFile(downloadId)
                if (uri != null) {
                    val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(install)
                    onStatus("APK загружен. Подтверди установку Android.")
                } else onStatus("Не удалось загрузить APK. Попробуй позже.")
            } catch (e: Exception) { onStatus(e.message ?: "Не удалось открыть установщик") }
            try { context.unregisterReceiver(this) } catch (_: Exception) {}
        }
    }
    val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
    if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    else {
        @Suppress("DEPRECATION")
        context.registerReceiver(receiver, filter)
    }
}

private class NexusApi(context: Context) {
    private val prefs = context.getSharedPreferences("nexus_session", Context.MODE_PRIVATE)
    var baseUrl: String
        get() = prefs.getString("base_url", "") ?: ""
        set(value) { prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply() }
    var token: String?
        get() = prefs.getString("token", null)
        set(value) { prefs.edit().putString("token", value).apply() }

    suspend fun request(path: String, method: String = "GET", body: JSONObject? = null, authorized: Boolean = true): JSONObject =
        withContext(Dispatchers.IO) {
            val root = baseUrl.trim().trimEnd('/')
            if (!root.startsWith("https://")) throw IllegalStateException("Укажи HTTPS-адрес сервера NEXUS")
            val connection = (URL(root + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                if (authorized) token?.let { setRequestProperty("Authorization", "Bearer " + it) }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            try {
                if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = if (text.isBlank()) JSONObject() else JSONObject(text)
                if (code !in 200..299) throw IllegalStateException(json.optString("error", "Ошибка сервера (" + code + ")"))
                json
            } finally { connection.disconnect() }
        }
}

@Composable
fun NexusApp(context: Context) {
    val api = remember { NexusApi(context) }
    var availableUpdate by remember { mutableStateOf<NexusUpdate?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var checkingUpdate by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var phone by remember { mutableStateOf("") }
    var countryCode by remember { mutableStateOf("+380") }
    var countryMenu by remember { mutableStateOf(false) }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var profileSetup by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var otpSent by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf(api.token) }
    var myNexusId by remember { mutableStateOf("") }
    var myName by remember { mutableStateOf("") }
    val chats = remember { mutableStateListOf<NexusChat>() }
    val messages = remember { mutableStateListOf<NexusMessage>() }
    var activeChat by remember { mutableStateOf<NexusChat?>(null) }
    var draft by remember { mutableStateOf("") }
    var newNexusId by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }

    fun launchTask(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            error = ""
            info = ""
            try { block() } catch (e: Exception) { error = e.message ?: "Ошибка" }
            finally { busy = false }
        }
    }
    suspend fun loadAccount() {
        val me = api.request("/me").getJSONObject("user")
        myNexusId = me.optString("nexus_id")
        myName = me.optString("display_name")
        val list = api.request("/chats").getJSONArray("chats")
        chats.clear()
        for (i in 0 until list.length()) {
            val c = list.getJSONObject(i)
            var title = c.optString("title")
            if (title.isBlank() || title == "null") {
                val members = c.optJSONArray("members")
                title = "Личный чат"
                if (members != null) for (j in 0 until members.length()) {
                    val m = members.optJSONObject(j)
                    if (m?.optString("nexusId") != myNexusId) title = m?.optString("displayName") ?: title
                }
            }
            chats.add(NexusChat(c.getString("id"), title))
        }
    }
    LaunchedEffect(Unit) {
        checkingUpdate = true
        try { availableUpdate = checkNexusUpdate(context) } catch (_: Exception) { }
        finally { checkingUpdate = false }
    }
    LaunchedEffect(token) {
        if (!token.isNullOrBlank() && api.baseUrl.isNotBlank() && !profileSetup) {
            try { loadAccount() } catch (e: Exception) { error = e.message ?: "Не удалось загрузить аккаунт" }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Ink, surface = Panel)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (profileSetup) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("NEXUS", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Spacer(Modifier.height(28.dp))
                    Text("Как тебя зовут?", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("Заполни профиль, как при регистрации в Telegram.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
                    OutlinedTextField(firstName, { firstName = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("Имя") }, singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(lastName, { lastName = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("Фамилия (необязательно)") }, singleLine = true)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        launchTask {
                            val result = api.request("/auth/profile/setup", "POST", JSONObject().put("firstName", firstName).put("lastName", lastName))
                            val me = result.getJSONObject("user")
                            myNexusId = me.optString("nexus_id")
                            myName = me.optString("display_name")
                            profileSetup = false
                            loadAccount()
                        }
                    }, enabled = !busy && firstName.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text(if (busy) "Сохраняем..." else "Продолжить")
                    }
                    if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), modifier = Modifier.padding(top = 12.dp))
                }
            } else if (token.isNullOrBlank() || myNexusId.isBlank()) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("NEXUS", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Text("СВОЙ МЕССЕНДЖЕР", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(28.dp))
                    Text("Подключение к серверу", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(serverUrl, { serverUrl = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS адрес API") }, placeholder = { Text("https://твой-сервер.onrender.com") }, singleLine = true)
                    Button(onClick = { api.baseUrl = serverUrl; launchTask { api.request("/health", authorized = false); info = "Сервер доступен" } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Проверить сервер") }
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            OutlinedButton(onClick = { countryMenu = true }) { Text(countryCode) }
                            DropdownMenu(expanded = countryMenu, onDismissRequest = { countryMenu = false }) {
                                listOf("+380" to "Украина", "+1" to "США/Канада", "+44" to "Великобритания", "+49" to "Германия", "+48" to "Польша", "+33" to "Франция", "+90" to "Турция", "+7" to "Казахстан/Россия").forEach { item ->
                                    DropdownMenuItem(text = { Text(item.second + "  " + item.first) }, onClick = { countryCode = item.first; countryMenu = false })
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(phone, { phone = it.filter { ch -> ch.isDigit() }.take(14) }, Modifier.weight(1f), label = { Text("Номер телефона") }, placeholder = { Text("Номер без кода страны") }, singleLine = true)
                    }
                    if (otpSent) OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("SMS-код") }, singleLine = true)
                    Button(onClick = {
                        api.baseUrl = serverUrl
                        launchTask {
                            if (!otpSent) {
                                api.request("/auth/otp/start", "POST", JSONObject().put("phone", countryCode + phone.trimStart('0')), false)
                                otpSent = true
                                info = "Код отправлен. Проверь SMS."
                            } else {
                                val result = api.request("/auth/otp/verify", "POST", JSONObject().put("phone", countryCode + phone.trimStart('0')).put("code", code), false)
                                api.token = result.getString("token")
                                token = api.token
                                val me = result.getJSONObject("user")
                                if (result.optBoolean("needs_profile", false)) {
                                    profileSetup = true
                                    info = ""
                                } else {
                                    myNexusId = me.optString("nexus_id")
                                    myName = me.optString("display_name")
                                    info = "С возвращением в NEXUS!"
                                    loadAccount()
                                }
                            }
                        }
                    }, enabled = !busy && serverUrl.startsWith("https://") && phone.length >= 7 && (!otpSent || code.isNotBlank()), modifier = Modifier.fillMaxWidth()) {
                        Text(if (busy) "Подожди..." else if (otpSent) "Подтвердить код" else "Получить SMS-код")
                    }
                    if (otpSent) TextButton(onClick = { otpSent = false; code = "" }) { Text("Изменить номер") }
                    if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), modifier = Modifier.padding(top = 12.dp))
                    if (info.isNotBlank()) Text(info, color = Color(0xFF66D9A4), modifier = Modifier.padding(top = 12.dp))
                    Text("Нужен запущенный сервер, PostgreSQL и настроенный SMS-провайдер.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 18.dp))
                }
            } else if (activeChat != null) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().background(Panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { activeChat = null; messages.clear() }) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                        Column { Text(activeChat!!.title, color = Color.White, fontWeight = FontWeight.Bold); Text("NEXUS Messenger", color = Muted, fontSize = 11.sp) }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(messages) { msg ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.mine) Arrangement.End else Arrangement.Start) {
                                Text(msg.text, color = Color.White, modifier = Modifier.background(if (msg.mine) Color(0xFF2856A6) else Panel, RoundedCornerShape(16.dp)).padding(12.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(Panel).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Сообщение…") }, singleLine = true)
                        IconButton(enabled = draft.isNotBlank() && !busy, onClick = {
                            val textToSend = draft.trim()
                            launchTask {
                                val chatId = activeChat?.id ?: return@launchTask
                                val sent = api.request("/chats/" + chatId + "/messages", "POST", JSONObject().put("text", textToSend)).getJSONObject("message")
                                messages.add(NexusMessage(sent.optString("id"), sent.optString("body"), true))
                                draft = ""
                            }
                        }) { Icon(Icons.Default.Send, "Отправить", tint = Accent) }
                    }
                    if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), modifier = Modifier.padding(8.dp))
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (availableUpdate != null) {
                        Row(Modifier.fillMaxWidth().background(Color(0xFF20385A)).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Доступно обновление " + availableUpdate!!.version, color = Color.White, fontWeight = FontWeight.Bold)
                                Text(updateStatus.ifBlank { "Новая версия NEXUS готова" }, color = Color(0xFFCFDFFF), fontSize = 12.sp)
                            }
                            Button(onClick = { startNexusApkDownload(context, availableUpdate!!) { updateStatus = it } }) { Text("Установить") }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("NEXUS", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text(myNexusId, color = Accent, fontSize = 12.sp)
                        }
                        Box(Modifier.size(10.dp).background(Color(0xFF42D392), CircleShape))
                    }
                    when (tab) {
                        0 -> {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Сообщения", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                TextButton(onClick = { launchTask { loadAccount() } }) { Text("Обновить") }
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(newNexusId, { newNexusId = it.uppercase() }, Modifier.weight(1f), label = { Text("NEXUS ID собеседника") }, singleLine = true)
                                Button(onClick = {
                                    launchTask {
                                        val result = api.request("/chats/direct", "POST", JSONObject().put("nexusId", newNexusId))
                                        val id = result.getString("chatId")
                                        chats.removeAll { it.id == id }
                                        chats.add(0, NexusChat(id, newNexusId))
                                        newNexusId = ""
                                    }
                                }, enabled = !busy && newNexusId.isNotBlank()) { Text("＋") }
                            }
                            LazyColumn { items(chats) { chat ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    activeChat = chat
                                    launchTask {
                                        val list = api.request("/chats/" + chat.id + "/messages").getJSONArray("messages")
                                        messages.clear()
                                        for (i in 0 until list.length()) {
                                            val m = list.getJSONObject(i)
                                            messages.add(NexusMessage(m.optString("id"), m.optString("body"), m.optString("sender_nexus_id") == myNexusId))
                                        }
                                    }
                                }.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(chat.title, Color(0xFF3977B8), 50)
                                    Spacer(Modifier.width(14.dp))
                                    Column { Text(chat.title, color = Color.White, fontWeight = FontWeight.SemiBold); Text("Открыть переписку", color = Muted, fontSize = 12.sp) }
                                }
                                HorizontalDivider(color = Color(0xFF26344A), modifier = Modifier.padding(start = 82.dp))
                            } }
                        }
                        1 -> CenterPage("Контакты", "Добавляй собеседников по их NEXUS ID.")
                        else -> Column(Modifier.fillMaxWidth().padding(24.dp)) {
                            Text("Профиль", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(myName, color = Color.White, fontSize = 18.sp)
                            Text("Твой NEXUS ID: " + myNexusId, color = Accent)
                            TextButton(onClick = {
                                launchTask {
                                    checkingUpdate = true
                                    availableUpdate = checkNexusUpdate(context)
                                    updateStatus = if (availableUpdate == null) "У тебя последняя версия." else "Найдено обновление " + availableUpdate!!.version
                                    checkingUpdate = false
                                }
                            }) { Text(if (checkingUpdate) "Проверяем…" else "Проверить обновления") }
                            if (updateStatus.isNotBlank()) Text(updateStatus, color = Muted, fontSize = 12.sp)
                            TextButton(onClick = { api.token = null; token = null; myNexusId = ""; myName = ""; chats.clear() }) { Text("Выйти из аккаунта") }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    NavigationBar(containerColor = Panel) {
                        NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Chat, null) }, label = { Text("Чаты") })
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Contacts, null) }, label = { Text("Контакты") })
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.Person, null) }, label = { Text("Профиль") })
                    }
                    if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), modifier = Modifier.padding(8.dp))
                    if (info.isNotBlank()) Text(info, color = Color(0xFF66D9A4), modifier = Modifier.padding(8.dp))
                }
            }
        }
    }
}

@Composable
fun Avatar(name: String, color: Color, size: Int) {
    Box(Modifier.size(size.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size / 2).sp)
    }
}

@Composable
fun CenterPage(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(70.dp))
        Text(title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(description, color = Muted, fontSize = 14.sp)
    }
}
