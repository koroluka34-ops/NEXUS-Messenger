package com.nexus.messenger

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

private val Ink = Color(0xFF101827)
private val Panel = Color(0xFF172235)
private val Accent = Color(0xFF5B8CFF)
private val Muted = Color(0xFF91A0B7)

data class Chat(val id: Int, val name: String, val preview: String, val color: Color, val unread: Int = 0)
data class Message(val text: String, val mine: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusApp() }
    }
}

@Composable
fun NexusApp() {
    val chats = remember { mutableStateListOf(
        Chat(1, "Алекс", "Привет! Как дела?", Color(0xFF3977B8), 2),
        Chat(2, "Команда NEXUS", "Обсуждаем обновление", Color(0xFF7A58B5), 5),
        Chat(3, "Мария", "Отправила фото", Color(0xFFB56B58)),
        Chat(4, "Даня", "Буду через 10 минут", Color(0xFF398B75))
    ) }
    var selected by remember { mutableStateOf<Chat?>(null) }
    var tab by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf("") }
    val messages = remember { mutableStateMapOf<Int, MutableList<Message>>() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Ink, surface = Panel)) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (selected != null) {
                val chat = selected!!
                val history = messages.getOrPut(chat.id) { mutableStateListOf<Message>().also {
                    it.add(Message(chat.preview, false))
                } }
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().background(Panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selected = null }) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                        Avatar(chat.name, chat.color, 40)
                        Spacer(Modifier.width(12.dp))
                        Column { Text(chat.name, color = Color.White, fontWeight = FontWeight.Bold); Text("NEXUS ID · локальный чат", color = Muted, fontSize = 12.sp) }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(history) { msg ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.mine) Arrangement.End else Arrangement.Start) {
                                Text(msg.text, color = Color.White, modifier = Modifier.background(if (msg.mine) Color(0xFF2856A6) else Panel, RoundedCornerShape(16.dp)).padding(12.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(Panel).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f), placeholder = { Text("Сообщение…", color = Muted) }, singleLine = true)
                        IconButton(onClick = { if (draft.isNotBlank()) { history.add(Message(draft.trim(), true)); draft = "" } }) {
                            Icon(Icons.Default.Send, "Отправить", tint = Accent)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("NEXUS", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text("ТВОЁ ОБЩЕНИЕ. ТВОИ ПРАВИЛА.", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                        }
                        Box(Modifier.size(10.dp).background(Color(0xFF42D392), CircleShape))
                    }
                    when (tab) {
                        0 -> {
                            Text("Сообщения", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                            LazyColumn { items(chats) { chat ->
                                Row(Modifier.fillMaxWidth().clickable { selected = chat }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(chat.name, chat.color, 54)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(chat.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                        Text(chat.preview, color = Muted, fontSize = 13.sp, maxLines = 1)
                                    }
                                    if (chat.unread > 0) Text(chat.unread.toString(), color = Color.White, modifier = Modifier.background(Accent, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp)
                                }
                                HorizontalDivider(color = Color(0xFF26344A), modifier = Modifier.padding(start = 86.dp))
                            } }
                        }
                        1 -> CenterPage("Контакты", "Здесь появятся пользователи NEXUS и поиск по NEXUS ID.")
                        else -> CenterPage("Профиль", "Твой профиль NEXUS\nРегистрация и NEXUS ID будут подключены следующим этапом.")
                    }
                    Spacer(Modifier.weight(1f))
                    NavigationBar(containerColor = Panel) {
                        NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Chat, null) }, label = { Text("Чаты") })
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Contacts, null) }, label = { Text("Контакты") })
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.Person, null) }, label = { Text("Профиль") })
                    }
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
