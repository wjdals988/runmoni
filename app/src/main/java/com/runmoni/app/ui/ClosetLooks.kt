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
import com.runmoni.app.avatar.RaceFinish
import java.time.LocalDate

/** Three-part keys (and their existing names) remain valid for the default studio look. */
internal data class ClosetLook(val costume: Int, val hat: Int, val glasses: Int, val studio: StudioLook = StudioLook()) {
    constructor(avatar: AvatarStyle, studio: StudioLook = StudioLook()) :
        this(avatar.runningSet.costume, avatar.runningHeadwear.id, avatar.goggles.id, studio)

    val key get() = "$costume:$hat:$glasses" + if (studio == StudioLook()) "" else with(studio) {
        ":$scene:$pet:${gear.shoe}:${gear.bib}:${gear.edition}" + gear.extrasKey().let { if (it.isEmpty()) "" else ":$it" }
    }

    fun resolved(date: LocalDate = LocalDate.now()): StudioLook {
        val edition = studio.gear.edition
        return if (edition > 4 && edition != RaceFinish.season(date))
            studio.copy(gear = studio.gear.copy(edition = 0))
        else studio
    }

    fun worn(date: LocalDate = LocalDate.now()) = copy(studio = resolved(date))

    fun preview(base: AvatarStyle) = base.copy(costume = costume, headwear = hat, eyewear = glasses)

    fun shuffled(holdCostume: Boolean, holdHat: Boolean, holdGoggles: Boolean) = ClosetLook(
        if (holdCostume) costume else RunningSet.entries.filter { it.costume != costume }.random().costume,
        if (holdHat) hat else RunningHeadwear.entries.filter { it.id != hat }.random().id,
        if (holdGoggles) glasses else RunningGoggles.entries.filter { it.id != glasses }.random().id,
        if (holdCostume) studio else studio.copy(gear = studio.gear.copy(edition = 0, collection = 0)),
    )

    companion object {
        fun decode(key: String): ClosetLook? {
            val fields = key.split(':')
            if (fields.size !in listOf(3, 8, 14)) return null
            val ids = fields.take(3).map { it.toIntOrNull() ?: return null }
            if (RunningSet.entries.none { it.costume == ids[0] } ||
                RunningHeadwear.entries.none { it.id == ids[1] } ||
                RunningGoggles.entries.none { it.id == ids[2] }) return null
            val studio = if (fields.size == 3) StudioLook() else {
                val scene = fields[3].toIntOrNull()?.takeIf { it in 0..4 } ?: return null
                val pet = fields[4].toIntOrNull()?.takeIf { it in 0..2 } ?: return null
                val shoe = fields[5].toIntOrNull()?.takeIf { it in 0..4 } ?: return null
                val bib = fields[6].takeIf { it.length <= 3 && it.all { c -> c in '0'..'9' } } ?: return null
                val edition = fields[7].toIntOrNull()?.takeIf { it in RaceFinish.names.indices } ?: return null
                StudioLook(scene, pet, RaceFinish(shoe, bib, edition).withExtras(fields.drop(8).joinToString(":")) ?: return null)
            }
            return ClosetLook(ids[0], ids[1], ids[2], studio)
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
    var pair by remember { mutableStateOf(false) }
    if (pair && library.looks.size >= 2) {
        CompareSaved(library, avatar, onWear) { pair = false }
        return
    }
    var editing by remember { mutableStateOf<ClosetLook?>(null) }
    editing?.let { look ->
        var label by remember(look) { mutableStateOf(library.names[look.key].orEmpty()) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("코디 이름") },
            text = { OutlinedTextField(label, { if (it.length <= 24) label = it }, singleLine = true,
                placeholder = { Text(look.preview(avatar).runningSet.label) }) },
            confirmButton = { TextButton({ library.rename(look,label); editing = null }) { Text("저장") } },
            dismissButton = { TextButton({ editing = null }) { Text("취소") } })
    }
    val current = ClosetLook(avatar, rememberJournal().prefs.look())
    val saved = library.looks.any { it.worn() == current }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = RunmoniColors.Cream) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = pageGutter()),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text("이 기기에 저장한 코디", style = MaterialTheme.typography.titleLarge)
                SmallNote("배경·동반자·러닝화·배번호까지 저장해요. 공유할 때 배번호는 숨겨요.")
                if (library.looks.size >= 2) ValueRow("두 코디 비교", "동시에 입어보기", "compare_saved") { pair = true }
                TextButton(enabled = !saved, onClick = { library.toggleLook(current) },
                    modifier = Modifier.testTag("closet_save_look")) {
                    Text(if (saved) "저장된 코디예요" else "지금 입은 코디 저장")
                }
            }
            items(library.looks, key = { it.key }) { look ->
                val style = look.preview(avatar)
                HorizontalDivider(color = RunmoniColors.Line)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable { onWear(look) }.testTag("closet_look_${look.key}"),
                        verticalAlignment = Alignment.CenterVertically) {
                        val studio = look.resolved()
                        PersonalRunner(style, Modifier.size(72.dp, 104.dp), look = studio)
                        Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                            Text(library.names[look.key].orEmpty().ifBlank { studio.gear.design?.title ?: style.runningSet.label }, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(
                                style.runningHeadwear.takeUnless { it == RunningHeadwear.NONE }?.label,
                                style.goggles.takeUnless { it == RunningGoggles.NONE }?.label,
                            ).joinToString(" · ").ifBlank { "기본 머리 · 고글 없음" },
                                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                            if (studio != look.studio) Text("시즌 종료 · 원래 의상으로 표시",
                                style = MaterialTheme.typography.labelSmall, color = RunmoniColors.CoralInk)
                            else if (studio.gear.edition != 0) Text(RaceFinish.names[studio.gear.edition],
                                style = MaterialTheme.typography.labelSmall)
                            if (studio.gear.bib.isNotEmpty()) Text("배번호 ${studio.gear.bib}",
                                style = MaterialTheme.typography.labelSmall)
                            if (current == look.worn()) Text("착용 중", style = MaterialTheme.typography.labelSmall)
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
