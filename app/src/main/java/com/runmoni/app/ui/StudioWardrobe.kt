package com.runmoni.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.avatar.ClubKit
import com.runmoni.app.avatar.RaceFinish
import com.runmoni.app.domain.*

internal val fittingNames = listOf("걷기", "조깅", "질주")
internal fun fittingPace(index: Int) = when (index) { 0 -> 720; 1 -> 360; else -> 210 }

@Composable
internal fun StudioWardrobe(tab: Int, avatar: AvatarStyle, gear: RaceFinish, speed:Int,
    changeSpeed:(Int)->Unit, unlocked:Set<ClubKit>, set:(RaceFinish)->Unit) {
    if (tab == 5) {
        Text("미리보기 속도", style = MaterialTheme.typography.titleSmall)
        DestinationTabs(fittingNames, speed, changeSpeed, "fit_gait")
        if (avatar.gender == AvatarGender.FEMALE) {
            Text("체형", style = MaterialTheme.typography.titleSmall)
            DestinationTabs(listOf("기존", "슬림"), if (gear.slim) 1 else 0, { set(gear.copy(slim=it==1)) }, "fit_shape")
        }
        Text("헤어", style = MaterialTheme.typography.titleSmall)
        DestinationTabs(listOf("기본", "하이 포니", "번", "단발", "웨이브"), gear.hair,
            { set(gear.copy(hair=it)) }, "fit_hair")
        SmallNote("캡과 함께 착용하면 모자 안쪽 머리카락이 가려져요.")
        listOf("스포츠 이어폰", "손목 밴드", "암슬리브").forEachIndexed { i, label ->
            val mask = 1 shl i
            val on = gear.accessories and mask != 0
            Row(Modifier.fillMaxWidth().selectable(on, role = Role.Checkbox) {
                set(gear.copy(accessories = gear.accessories xor mask))
            }.heightIn(min = 52.dp).testTag("fit_gear_$i"), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                Checkbox(on, onCheckedChange = null)
            }
        }
        return
    }
    if (tab == 6) SmallNote("저장된 완주 기록을 포함해요. 중단된 운동은 제외해요.")
    if (gear.design != null) {
        ValueRow(gear.design!!.title, "기본 의상으로", "club_remove") { set(gear.copy(collection=0)) }
        ColorStrip("주색", gear.main) { set(gear.copy(main=it)) }
        ColorStrip("포인트", gear.accent) { set(gear.copy(accent=it)) }
        HorizontalDivider(color=RunmoniColors.Line)
    } else SmallNote("의상을 고른 뒤 주색과 포인트를 바꿀 수 있어요.")
    ClubKit.entries.filter { it.condition.isEmpty() == (tab == 4) }.chunked(2).forEach { designs ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            designs.forEach { design ->
                val active = design == gear.design
                val allowed = design in unlocked || active
                val sample = if (active) gear else gear.copy(edition=0,collection=design.id,main=0,accent=0)
                val shape = RunmoniShapes.Action
                Column(Modifier.weight(1f).clip(shape)
                    .then(if (active) Modifier.border(2.dp,RunmoniColors.Primary,shape) else Modifier)
                    .selectable(active,enabled=allowed,role=Role.RadioButton) { set(sample) }
                    .testTag("club_${design.id}")) {
                    Box(Modifier.fillMaxWidth().background(Color(sample.fabric!! or 0xff000000.toInt()).copy(alpha=.18f))) {
                        MiniMi(avatar, Modifier.fillMaxWidth().height(116.dp).padding(4.dp),
                            description=null, running=false, finish=sample)
                        Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(16.dp)
                            .background(Color(sample.piping!! or 0xff000000.toInt()),CircleShape)
                            .border(1.dp, RunmoniColors.Line,CircleShape))
                    }
                    Column(Modifier.padding(8.dp)) {
                        Text(design.title,style=MaterialTheme.typography.titleSmall,
                            color=if (allowed) RunmoniColors.Ink else RunmoniColors.Muted)
                        if (active) SmallNote("착용 중")
                        if (tab == 6) SmallNote((if (allowed) "" else "잠김 · ") + design.condition)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ColorStrip(label:String, selected:Int, choose:(Int)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label, Modifier.widthIn(min=58.dp), style=MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            ClubKit.colors.forEachIndexed { i, shade ->
                Box(Modifier.size(48.dp).selectable(i==selected, role=Role.RadioButton) { choose(i) }
                    .semantics { contentDescription = "$label ${ClubKit.shades[i]}" }.padding(4.dp)
                    .border(if(i==selected) 2.dp else 0.dp, if (i==selected) RunmoniColors.Ink else Color.Transparent,CircleShape)
                    .padding(5.dp),contentAlignment=Alignment.Center) {
                    if (i==0) Text("기본", style=MaterialTheme.typography.labelSmall)
                    else Box(Modifier.fillMaxSize().background(Color(shade or 0xff000000.toInt()),CircleShape)
                        .border(1.dp,RunmoniColors.Line,CircleShape))
                }
            }
        }
    }
}

@Composable
internal fun CompareSaved(library:ClosetLibrary, avatar:AvatarStyle, wear:(ClosetLook)->Unit, close:()->Unit) {
    var a by remember { mutableIntStateOf(0) }
    var b by remember { mutableIntStateOf(1) }
    var speed by remember { mutableIntStateOf(1) }
    val looks=library.looks
    FittingSheet("두 코디 비교", close, preview={
        Row {
            listOf(a,b).forEach { index ->
                val look=looks[index]
                val style=look.preview(avatar)
                Column(Modifier.weight(1f), horizontalAlignment=Alignment.CenterHorizontally) {
                    PersonalRunner(style,Modifier.fillMaxWidth().height(152.dp),true,fittingPace(speed),look=look.resolved())
                    Text(library.names[look.key].orEmpty().ifBlank { look.studio.gear.design?.title ?: style.runningSet.label },
                        style=MaterialTheme.typography.titleSmall)
                    TextButton({ wear(look) }, Modifier.testTag("compare_wear_$index")) { Text("입기") }
                }
            }
        }
        DestinationTabs(fittingNames,speed,{ speed=it },"compare_speed")
    },footer={}) {
        SmallNote("왼쪽 또는 오른쪽에 놓을 코디를 골라보세요.")
        looks.forEachIndexed { i, look ->
            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                Text(library.names[look.key].orEmpty().ifBlank { look.studio.gear.design?.title ?: look.preview(avatar).runningSet.label },
                    Modifier.weight(1f))
                TextButton({ if (i==b) b=a; a=i },enabled=i!=a) { Text(if(i==a)"왼쪽 ✓" else "왼쪽") }
                TextButton({ if (i==a) a=b; b=i },enabled=i!=b) { Text(if(i==b)"오른쪽 ✓" else "오른쪽") }
            }
        }
    }
}
