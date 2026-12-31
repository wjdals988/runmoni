package com.runmoni.app.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*

/** Save just the three visible pieces. Gender, owned items, points and old layers stay intact. */
internal data class ClosetLook(val costume: Int, val hat: Int, val glasses: Int) {
    constructor(avatar: AvatarStyle) : this(avatar.runningSet.costume, avatar.runningHeadwear.id, avatar.goggles.id)

    val key get() = "$costume:$hat:$glasses"
    fun preview(base: AvatarStyle) = base.copy(costume = costume, headwear = hat, eyewear = glasses)

    fun shuffled(holdCostume: Boolean, holdHat: Boolean, holdGoggles: Boolean) = ClosetLook(
        if (holdCostume) costume else RunningSet.entries.filter { it.costume != costume }.random().costume,
        if (holdHat) hat else RunningHeadwear.entries.filter { it.id != hat }.random().id,
        if (holdGoggles) glasses else RunningGoggles.entries.filter { it.id != glasses }.random().id,
    )

    companion object {
        fun decode(key: String): ClosetLook? {
            val ids = key.split(':').map { it.toIntOrNull() ?: return null }
            if (ids.size != 3 || RunningSet.entries.none { it.costume == ids[0] } ||
                RunningHeadwear.entries.none { it.id == ids[1] } ||
                RunningGoggles.entries.none { it.id == ids[2] }) return null
            return ClosetLook(ids[0], ids[1], ids[2])
        }
    }
}

/** Device-local wardrobe only. No user name, profile or account identifier is stored. */
internal class ClosetLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("closet_library", Context.MODE_PRIVATE)
    var favorites by mutableStateOf(prefs.getStringSet("favorites", null).orEmpty().toSet())
        private set
    var looks by mutableStateOf(prefs.getString("looks", null).orEmpty().split(',')
        .mapNotNull { ClosetLook.decode(it) }.distinct())
        private set

    var seen by mutableStateOf(prefs.getStringSet("seen",null).orEmpty().toSet())
        private set
    var recent by mutableStateOf(prefs.getString("recent","").orEmpty().split(',').filter(String::isNotBlank))
        private set
    var names by mutableStateOf(looks.associate { it.key to prefs.getString("name.${it.key}", "").orEmpty() })
        private set

    fun note(id: String) {
        seen = seen + id
        recent = (listOf(id) + (recent - id)).take(48)
        prefs.edit().putStringSet("seen",seen).putString("recent",recent.joinToString(",")).apply()
    }

    fun rename(look: ClosetLook, value: String) {
        if (look !in looks) return
        val label = value.trim().take(24)
        names = names + (look.key to label)
        prefs.edit().putString("name.${look.key}",label).apply()
    }

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    fun toggleLook(look: ClosetLook) {
        if (look in looks) rename(look,"")
        looks = if (look in looks) looks - look else listOf(look) + looks
        prefs.edit().putString("looks", looks.joinToString(",") { it.key }).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClosetLibrarySheet(
    library: ClosetLibrary,
    avatar: AvatarStyle,
    onWear: (ClosetLook) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<ClosetLook?>(null) }
    editing?.let { look ->
        var label by remember(look) { mutableStateOf(library.names[look.key].orEmpty()) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("코디 이름") },
            text = { OutlinedTextField(label, { if (it.length <= 24) label = it }, singleLine = true,
                placeholder = { Text(look.preview(avatar).runningSet.label) }) },
            confirmButton = { TextButton({ library.rename(look,label); editing = null }) { Text("저장") } },
            dismissButton = { TextButton({ editing = null }) { Text("취소") } })
    }
    val current = ClosetLook(avatar)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = RunmoniColors.Cream) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = pageGutter()),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text("이 기기에 저장한 코디", style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = current !in library.looks, onClick = { library.toggleLook(current) },
                    modifier = Modifier.testTag("closet_save_look")) {
                    Text(if (current in library.looks) "저장된 코디예요" else "지금 입은 코디 저장")
                }
            }
            items(library.looks, key = { it.key }) { look ->
                val style = look.preview(avatar)
                HorizontalDivider(color = RunmoniColors.Line)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable { onWear(look) }.testTag("closet_look_${look.key}"),
                        verticalAlignment = Alignment.CenterVertically) {
                        MiniMi(style, Modifier.size(72.dp, 104.dp), description = null)
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(library.names[look.key].orEmpty().ifBlank { style.runningSet.label }, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(
                                style.runningHeadwear.takeUnless { it == RunningHeadwear.NONE }?.label,
                                style.goggles.takeUnless { it == RunningGoggles.NONE }?.label,
                            ).joinToString(" · ").ifBlank { "기본 머리 · 고글 없음" },
                                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                            if (current == look) Text("착용 중", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    IconButton({ editing = look }) {
                        Icon(Icons.Outlined.Edit,"코디 이름 변경")
                    }
                    IconButton(onClick = { library.toggleLook(look) }, modifier = Modifier.testTag("closet_remove_${look.key}")) {
                        Icon(Icons.Outlined.BookmarkRemove, "${style.runningSet.label} 코디 저장 해제")
                    }
                }
            }
        }
    }
}
