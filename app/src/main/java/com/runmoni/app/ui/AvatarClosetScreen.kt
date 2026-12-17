@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.runmoni.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*

/** Full-screen route content. The root hides its navigation while this is open. */
@Composable
internal fun ClosetDialog(profile: Profile, actions: AppActions, onDismiss: () -> Unit) {
    var playing by rememberSaveable { mutableStateOf(true) }
    val motionAllowed = rememberPageAnimationsEnabled()
    val isPlaying = playing && motionAllowed
    var slot by rememberSaveable { mutableStateOf("costume") }
    val worn = profile.avatar.runningSet
    val insets = legacyEditablePageWindowPolicy() ?: WindowInsets.safeDrawing.union(WindowInsets.ime)
    BackHandler(onBack = onDismiss)
    Surface(Modifier.fillMaxSize().testTag("form_dialog"), color = RunmoniColors.Cream) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(insets).testTag("closet_safe_content"),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PageTopBar("옷장", onDismiss, closeTag = "closet_close", trailingInset = pageGutter(), actions = {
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
                val page = if (scrollAll) Modifier.verticalScroll(rememberScrollState()) else Modifier
                Column(page, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GenderSelector(profile, actions, Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().clip(RunmoniShapes.Action).background(worn.tint())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AvatarMini(profile.avatar, Modifier.weight(1f).height(if (compact) 112.dp else 164.dp)
                            .testTag("closet_avatar_preview"), running = isPlaying)
                        Column(Modifier.weight(1.2f).padding(start = 8.dp)) {
                            Text("착용 중", style = MaterialTheme.typography.labelMedium, color = Color(0xff514b50))
                            Text(worn.label, style = MaterialTheme.typography.titleMedium,
                                color = Color(0xff211e24), fontWeight = FontWeight.Bold)
                            val hat = profile.avatar.runningHeadwear
                            if (hat != RunningHeadwear.NONE) Text(hat.label,
                                style = MaterialTheme.typography.bodySmall, color = Color(0xff514b50))
                            val glasses = profile.avatar.goggles
                            if (glasses != RunningGoggles.NONE) Text(glasses.label,
                                style = MaterialTheme.typography.bodySmall, color = Color(0xff514b50))
                        }
                    }
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        listOf("costume" to "의상", "headwear" to "모자·밴드", "eyewear" to "고글").forEach { (key, label) ->
                            val selected = slot == key
                            val tag = if (key == "eyewear") "accessories" else key
                            Column(Modifier.weight(1f).selectable(selected, role = Role.Tab,
                                onClick = { slot = key }).testTag("closet_slot_$tag"),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) RunmoniColors.Primary else RunmoniColors.Muted)
                                }
                                HorizontalDivider(thickness = 2.dp,
                                    color = if (selected) RunmoniColors.Primary else RunmoniColors.Line)
                            }
                        }
                    }
                    key(slot) {
                        val list = if (scrollAll) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())
                        OutfitGrid(profile.avatar, actions, slot, list.testTag("closet_item_list"))
                    }
                }
            }
        }
    }
}

private data class Choice(val id: Int, val name: String, val avatar: AvatarStyle)

@Composable
private fun OutfitGrid(avatar: AvatarStyle, actions: AppActions, slot: String, modifier: Modifier) {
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
    Column(modifier.fillMaxWidth().selectableGroup().padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        choices.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (item in pair) {
                    val selected = item.id == current
                    val shape = RunmoniShapes.Action
                    Box(Modifier.weight(1f).clip(shape)
                        .border(if (selected) 2.dp else 1.dp,
                            if (selected) RunmoniColors.Primary else RunmoniColors.Line, shape)
                        .selectable(selected, role = Role.RadioButton, onClick = {
                            if (!selected || slot == "costume" && avatar.costume != item.id) actions.equipItem(slot, item.id)
                        }).testTag("closet_${slot}_${item.id}")) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            MiniMi(item.avatar, Modifier.fillMaxWidth().height(if (accessories) 88.dp else 116.dp)
                                .background(item.avatar.runningSet.tint()).padding(4.dp),
                                description = null, portrait = accessories, showCrown = slot == "headwear")
                            Text(item.name, Modifier.padding(10.dp), minLines = if (LocalDensity.current.fontScale > 1.1f) 2 else 1, style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        }
                        if (selected) Icon(Icons.Outlined.Check, null, Modifier.align(Alignment.TopEnd)
                            .padding(6.dp).size(22.dp).background(Color.Black, androidx.compose.foundation.shape.CircleShape)
                            .padding(3.dp), tint = Color.White)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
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
                .background(if (selected) RunmoniColors.PrimarySoft else Color.Transparent)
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
