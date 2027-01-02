@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.runmoni.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*

/** Full-screen route content. The root hides its navigation while this is open. */
@Composable
internal fun ClosetDialog(profile: Profile, actions: AppActions, km: Double = 0.0, records: List<RunRecord> = emptyList(), onDismiss: () -> Unit) {
    var holdCostume by rememberSaveable { mutableStateOf(false) }
    var holdHat by rememberSaveable { mutableStateOf(false) }
    var holdGoggles by rememberSaveable { mutableStateOf(false) }
    var playing by rememberSaveable { mutableStateOf(true) }
    val motionAllowed = rememberPageAnimationsEnabled()
    val isPlaying = playing && motionAllowed
    var slot by rememberSaveable { mutableStateOf("costume") }
    val avatar = profile.avatar
    var studio by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableIntStateOf(1) }
    if (studio) RunnerStudio(avatar,km,records) { studio=false }
    val context = LocalContext.current.applicationContext
    val prefs=rememberJournal().prefs
    val current = ClosetLook(avatar, prefs.look())
    val special = current.studio.gear.edition
    val library = remember(context) { ClosetLibrary(context) }
    val initialKey = rememberSaveable { current.key }
    val initial = remember(initialKey) { ClosetLook.decode(initialKey) }
    var compare by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val grids = mapOf("costume" to rememberLazyGridState(), "headwear" to rememberLazyGridState(),
        "eyewear" to rememberLazyGridState())
    fun wear(look: ClosetLook) {
        prefs.saveLook(look.resolved())
        actions.equipOutfit(look.costume, look.hat, look.glasses)
        library.note("costume:${look.costume}")
        library.note("headwear:${look.hat}")
        library.note("eyewear:${look.glasses}")
        saved = false
        compare = false
    }
    if (saved) ClosetLibrarySheet(library, avatar, ::wear) { saved = false }
    if (compare && initial != null) CompareLooks(initial, current, avatar, isPlaying,
        restore = { wear(initial) }, dismiss = { compare = false })
    val insets = legacyEditablePageWindowPolicy() ?: WindowInsets.safeDrawing.union(WindowInsets.ime)
    BackHandler(onBack = onDismiss)
    Surface(Modifier.fillMaxSize().testTag("form_dialog"), color = RunmoniColors.Cream) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(insets).testTag("closet_safe_content"),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PageTopBar("옷장", onDismiss, closeTag = "closet_close", trailingInset = pageGutter(), actions = {
                    IconButton(onClick = {
                        wear(current.shuffled(holdCostume, holdHat, holdGoggles))
                    }, enabled = !(holdCostume && holdHat && holdGoggles), modifier = Modifier.testTag("closet_shuffle")) {
                        Icon(Icons.Outlined.Shuffle, "랜덤 코디 입기")
                    }
                    IconButton(onClick = { saved = true }, modifier = Modifier.testTag("closet_library")) {
                        Icon(Icons.Outlined.Bookmarks, "코디 저장 및 불러오기")
                    }
                    IconButton(onClick = { playing = !playing }, enabled = motionAllowed, modifier = Modifier.size(48.dp)
                        .semantics { stateDescription = when {
                            !motionAllowed -> "시스템 설정으로 멈춤"
                            isPlaying -> "재생 중"
                            else -> "멈춤"
                        } }
                        .testTag("closet_animation")) {
                        Icon(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            if (isPlaying) "달리기 멈춤" else "달리기 재생")
                    }
                })
            BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(horizontal = pageGutter())) {
                val compact = maxHeight < 540.dp
                val scrollAll = maxHeight < 380.dp || LocalDensity.current.fontScale > 1.4f
                val preview: @Composable () -> Unit = {
                    GenderSelector(profile, actions, Modifier.fillMaxWidth())
                    val worn = avatar.runningSet
                    Row(Modifier.fillMaxWidth().clip(RunmoniShapes.Action).background(worn.tint())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            PersonalRunner(avatar, Modifier.fillMaxWidth().height(if (compact) 100.dp else 146.dp)
                                .testTag("closet_avatar_preview"), moving = isPlaying && !compare && !saved && !studio,
                                seconds = fittingPace(speed))
                            if (isPlaying) TextButton({ speed = (speed+1)%3 }, Modifier.testTag("fit_speed"),
                                contentPadding = PaddingValues(0.dp)) {
                                Text("${fittingNames[speed]}  ↻", color = Color(0xff211e24))
                            }
                        }
                        Column(Modifier.weight(1.2f).padding(start = 8.dp)) {
                            val ink = Color(0xff211e24)
                            val muted = Color(0xff514b50)
                            Text("스튜디오  ↗", style=MaterialTheme.typography.titleSmall,color=ink,modifier=Modifier.clickable { studio=true }.testTag("studio_open").heightIn(min=42.dp).padding(vertical=10.dp))
                            Text(current.studio.gear.design?.title ?: if(special>0) com.runmoni.app.avatar.RaceFinish.names[special] else worn.label, style = MaterialTheme.typography.titleMedium,
                                color = ink, fontWeight = FontWeight.Bold)
                            val hat = avatar.runningHeadwear
                            if (hat != RunningHeadwear.NONE) Text(hat.label,
                                style = MaterialTheme.typography.bodySmall, color = muted)
                            val glasses = avatar.goggles
                            if (glasses != RunningGoggles.NONE) Text(glasses.label,
                                style = MaterialTheme.typography.bodySmall, color = muted)
                            if (initial != null && initial != current) {
                                TextButton(onClick = { compare = true }, contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.testTag("closet_compare")) {
                                    Text("처음 코디와 비교", color = ink, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!scrollAll) preview()
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        listOf("costume" to "의상", "headwear" to "모자·밴드", "eyewear" to "고글").forEach { (key, label) ->
                            val active = slot == key
                            val tag = if (key == "eyewear") "accessories" else key
                            val held = when (key) {
                                "headwear" -> holdHat
                                "eyewear" -> holdGoggles
                                else -> holdCostume
                            }
                            val action = if (held) "랜덤 코디 고정 해제" else "랜덤 코디에서 고정"
                            Column(Modifier.weight(1f).combinedClickable(role = Role.Tab,
                                onClick = { slot = key }, onLongClickLabel = action,
                                onLongClick = {
                                    when (key) {
                                        "headwear" -> holdHat = !holdHat
                                        "eyewear" -> holdGoggles = !holdGoggles
                                        else -> holdCostume = !holdCostume
                                    }
                                }).semantics {
                                    selected = active
                                    stateDescription = if (held) "랜덤 코디 고정됨" else "랜덤 코디 변경 가능"
                                }.testTag("closet_slot_$tag"),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (held) Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp))
                                    Text(label, style = MaterialTheme.typography.titleSmall,
                                        color = if (active) RunmoniColors.Primary else RunmoniColors.Muted)
                                }
                                HorizontalDivider(thickness = 2.dp,
                                    color = if (active) RunmoniColors.Primary else RunmoniColors.Line)
                            }
                        }
                    }
                    val grid = grids.getValue(slot)
                    key(slot) {
                        OutfitGrid(avatar, actions, slot, grid, library,
                            favorite = { id ->
                                val pin = id !in library.favorites
                                library.toggleFavorite(id)
                                if (pin) grid.requestScrollToItem(if (scrollAll) 1 else 0)
                            },
                            header = if (scrollAll) preview else null,
                            modifier = Modifier.weight(1f).testTag("closet_item_list"))
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareLooks(before: ClosetLook, after: ClosetLook, avatar: AvatarStyle, playing: Boolean, restore: () -> Unit, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("코디 비교") }, text = {
        Row(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("처음" to before, "지금" to after).forEach { (label, look) ->
                val style = look.preview(avatar)
                val studio = look.resolved()
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    PersonalRunner(style, Modifier.fillMaxWidth().height(160.dp).clip(RunmoniShapes.Action)
                        .background(style.runningSet.tint()), moving = playing, look = studio)
                    Text(studio.gear.design?.title ?: studio.gear.kit?.label ?: style.runningSet.label, style = MaterialTheme.typography.bodyMedium)
                    if (style.runningHeadwear != RunningHeadwear.NONE) Text(style.runningHeadwear.label)
                    if (style.goggles != RunningGoggles.NONE) Text(style.goggles.label)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("지금 코디 유지") } },
        dismissButton = { TextButton(onClick = restore, modifier = Modifier.testTag("closet_restore")) { Text("처음 코디 입기") } })
}

private data class Choice(val id: Int, val name: String, val avatar: AvatarStyle)

@Composable
private fun OutfitGrid(avatar: AvatarStyle, actions: AppActions, slot: String, grid: LazyGridState,
    library: ClosetLibrary, favorite: (String) -> Unit, header: (@Composable () -> Unit)?, modifier: Modifier) {
    val prefs=rememberJournal().prefs
    val favorites = library.favorites
    val filters = listOf("전체", "즐겨찾기", "최근 착용", "새 아이템")
    var filter by rememberSaveable(slot) { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val accessories = slot != "costume"
    val current = when (slot) {
        "headwear" -> avatar.runningHeadwear.id
        "eyewear" -> avatar.goggles.id
        else -> avatar.runningSet.costume
    }
    val choices = when (slot) {
        "headwear" -> RunningHeadwear.entries.map { Choice(it.id, it.label, avatar.copy(headwear = it.id)) }
        "eyewear" -> RunningGoggles.entries.map { Choice(it.id, it.label, avatar.copy(eyewear = it.id)) }
        else -> RunningSet.entries.map { Choice(it.costume, it.label, avatar.copy(costume = it.costume)) }
    }
    val newFrom = when (slot) {
        "headwear" -> 10
        "eyewear" -> 8
        else -> 25
    }
    // Freeze only the list membership and order while fitting, never the artwork or checked state.
    val initialSeen = remember(library,slot,filter) { library.seen }
    val initialRecent = remember(library,slot,filter) { library.recent }
    val initialPins = remember(library,slot,filter) { favorites }
    val ordered = choices.filter { item ->
        val key = "$slot:${item.id}"
        when(filter) {
            1 -> key in favorites
            2 -> key in initialRecent
            3 -> item.id >= newFrom && key !in initialSeen
            else -> true
        }
    }.sortedBy { item ->
        if (filter == 2) return@sortedBy initialRecent.indexOf("$slot:${item.id}")
        when {
            item.id == 0 -> 0
            "$slot:${item.id}" in initialPins -> 1
            item.id < newFrom && (accessories || item.id <= 9) -> 2
            item.id >= newFrom -> 3
            else -> 4
        }
    }
    LazyVerticalGrid(GridCells.Fixed(2), modifier.fillMaxWidth().selectableGroup(), state = grid,
        contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (header != null) item(key = "preview", span = { GridItemSpan(maxLineSpan) }) { Column { header() } }
        item(key = "filter",span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text(if (ordered.isEmpty()) "표시할 아이템이 없어요" else "${ordered.size}개 · 탭을 길게 눌러 코디 고정", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,color = RunmoniColors.Muted)
                Box {
                    TextButton({ menu = true }) { Text(filters[filter] + "  ▾") }
                    DropdownMenu(menu,{ menu = false }) {
                        filters.forEachIndexed { i, label ->
                            DropdownMenuItem(text = { Text(label) },onClick = { filter = i; menu = false })
                        }
                    }
                }
            }
        }
        items(ordered, key = { "$slot:${it.id}" }) { item ->
            val selected = item.id == current && (accessories || prefs.look().gear.let { it.edition==0 && it.collection==0 })
            val id = "$slot:${item.id}"
            val pinned = id in favorites
            val shape = RunmoniShapes.Action
            Box(Modifier.fillMaxWidth().clip(shape)
                .then(if (selected) Modifier.border(2.dp, RunmoniColors.Primary, shape) else Modifier)
                .selectable(selected, role = Role.RadioButton, onClick = {
                    library.note(id)
                    if (!accessories) {
                        val look = prefs.look()
                        prefs.saveLook(look.copy(gear = look.gear.copy(edition = 0, collection = 0)))
                    }
                    if (!selected || slot == "costume" && avatar.costume != item.id) actions.equipItem(slot, item.id)
                }).testTag("closet_${slot}_${item.id}")) {
                Column(Modifier.fillMaxWidth()) {
                    MiniMi(item.avatar, Modifier.fillMaxWidth().height(if (accessories) 88.dp else 116.dp)
                        .background(item.avatar.runningSet.tint()).padding(4.dp),
                        description = null, portrait = accessories, showCrown = slot == "headwear")
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, Modifier.weight(1f).padding(vertical = 4.dp),
                            minLines = 2,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        if (item.id > 0) IconToggleButton(checked = pinned, onCheckedChange = { favorite(id) },
                            modifier = Modifier.size(48.dp).testTag("closet_favorite_$id")) {
                            Icon(if (pinned) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                "${item.name} 즐겨찾기", Modifier.size(20.dp),
                                tint = if (pinned) RunmoniColors.Primary else RunmoniColors.Muted)
                        }
                    }
                }
                if (item.id >= newFrom && id !in library.seen) Text("NEW", Modifier.align(Alignment.TopStart).padding(6.dp),
                    color = Color(0xff211e24), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                if (selected) Icon(Icons.Outlined.Check, null, Modifier.align(Alignment.TopEnd)
                    .padding(6.dp).size(22.dp).background(Color.Black, androidx.compose.foundation.shape.CircleShape)
                    .padding(3.dp), tint = Color.White)
            }
        }
    }
}

private fun RunningSet.tint() = when (this) {
    RunningSet.RACE -> Color(0xffffeae3)
    RunningSet.NIGHT -> Color(0xffe8e4ff)
    RunningSet.TRAIL -> Color(0xffe1ecdc)
    else -> androidx.compose.ui.graphics.lerp(Color.White, Color(accent or android.graphics.Color.BLACK), .14f)
}

@Composable
private fun GenderSelector(profile: Profile, actions: AppActions, modifier: Modifier = Modifier) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AvatarGender.entries.forEach { gender ->
            val selected = profile.avatar.gender == gender
            Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(RunmoniShapes.Action)
                .selectable(selected, role = Role.RadioButton,
                onClick = { actions.setAvatarGender(gender) }).testTag("closet_gender_${gender.wireValue}")
                .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(gender.label, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) RunmoniColors.Primary else RunmoniColors.Muted)
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(modifier = Modifier.width(16.dp), thickness = 2.dp,
                    color = if (selected) RunmoniColors.Primary else Color.Transparent)
            }
        }
    }
}
