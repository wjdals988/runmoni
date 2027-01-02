package com.runmoni.app.ui

import android.content.SharedPreferences
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.avatar.RaceFinish
import com.runmoni.app.avatar.ClubKit
import com.runmoni.app.domain.*
import java.time.LocalDate
import kotlin.math.*

internal data class StudioLook(val scene:Int=0,val pet:Int=0,val gear:RaceFinish=RaceFinish())

internal fun SharedPreferences.look():StudioLook {
    val edition=getInt("edition",0).takeIf { it in 0..4 || it==RaceFinish.season(LocalDate.now()) } ?: 0
    return StudioLook(getInt("scene",0).coerceIn(0,4),getInt("pet",0).coerceIn(0,2),
        RaceFinish(getInt("shoeColor",0).coerceIn(0,4),getString("bib","").orEmpty().filter { it in '0'..'9' }.take(3),edition).let {
            it.withExtras(getString("look.extras", "").orEmpty()) ?: it
        })
}

internal fun SharedPreferences.saveLook(look: StudioLook) {
    edit().putInt("scene", look.scene).putInt("pet", look.pet).putInt("edition", look.gear.edition)
        .putString("look.extras", look.gear.extrasKey())
        .putInt("shoeColor", look.gear.shoe).putString("bib", look.gear.bib).apply()
}

@Composable
internal fun RunnerStudio(avatar:AvatarStyle,km:Double,records:List<RunRecord> = emptyList(),close:()->Unit) {
    val p=rememberJournal().prefs
    var draft by remember { mutableStateOf(p.look()) }
    var speed by remember { mutableIntStateOf(1) }
    val unlockedKits = remember(records) { ClubKit.unlocked(records) }
    val gear=draft.gear
    val season=RaceFinish.season(LocalDate.now())
    var tab by remember { mutableIntStateOf(0) }
    FittingSheet("미니미 스튜디오",close,page=tab,preview={
        PersonalRunner(avatar,Modifier.fillMaxWidth().height(182.dp),moving=true,seconds=fittingPace(speed),look=draft)
        DestinationTabs(listOf("스페셜","배경","동반자","장비","컬렉션","스타일","달성"),tab,{tab=it},"studio_tab")
    },footer={
        Button({
            p.saveLook(draft)
            close()
        },Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("studio_apply"),shape=RunmoniShapes.Action){Text("코디 적용")}
    }) {
        if (tab >= 4) {
            StudioWardrobe(tab, avatar, gear, speed, { speed = it }, unlockedKits) {
                draft = draft.copy(gear = it)
            }
            return@FittingSheet
        }
        val labels=when(tab){
            0->RaceFinish.names
            1->listOf("기본","도시","해변","숲","트랙")
            2->listOf("혼자","강아지","고양이")
            else->listOf("세트 러닝화","플레어 · 코랄","에어 · 바이올렛","플레어 · 민트","에어 · 레몬")
        }
        if(tab==3) {
            NumberEntry("배번호",gear.bib,"번",true,"studio_bib"){draft=draft.copy(gear=gear.copy(bib=it))}
            SmallNote("최대 세 자리 · 비우면 해제돼요. 해변 의상은 배번호를 달지 않아요.")
        }
        labels.forEachIndexed { index,name ->
            if(tab==0 && index>4 && index!=season) return@forEachIndexed
            val requirement=if(tab==0) RaceFinish.thresholds.getOrNull(index) ?: 0 else 0
            val unlocked=km>=requirement || (tab==0 && index==gear.edition)
            val selected=index==when(tab){0->if (gear.design == null) gear.edition else -1;1->draft.scene;2->draft.pet;else->gear.shoe}
            Row(Modifier.fillMaxWidth().selectable(selected, enabled = unlocked, role = Role.RadioButton) {
                draft=when(tab) {
                    0->draft.copy(gear=gear.copy(edition=index,collection=0))
                    1->draft.copy(scene=index)
                    2->draft.copy(pet=index)
                    else->draft.copy(gear=gear.copy(shoe=index))
                }
            }.heightIn(min=48.dp).testTag("studio_${tab}_$index"),verticalAlignment=Alignment.CenterVertically) {
                Text(name,Modifier.weight(1f),color=if(unlocked)RunmoniColors.Ink else RunmoniColors.Muted)
                if(tab==0 && index>0) Text(if(index==season)"시즌 한정" else "누적 $requirement km",color=RunmoniColors.Muted)
                Text(if(selected)"  ✓" else if(!unlocked)"  잠김" else "")
            }
        }
        if (tab == 0) SmallNote("옆으로 넘겨 컬렉션·스타일·달성 의상을 찾아보세요.")
        SmallNote("이 기기의 홈·러닝·완주에 적용돼요. 스페셜은 기존 세트 위에 우선 적용되며 시즌이 지나면 기본 코디로 돌아와요.")
    }
}

@Composable
internal fun PersonalRunner(avatar:AvatarStyle,modifier:Modifier,moving:Boolean=false,seconds:Int?=null,
    mood:Int=if(moving) 2 else 1, forecast:RunningWeatherSnapshot?=null,look:StudioLook?=null) {
    val chosen=look ?: rememberJournal().prefs.look()
    val gait=when {seconds==null -> 2;seconds>=600 -> 0;seconds>=420 -> 1;seconds<240 -> 3;else -> 2}
    val finish=chosen.gear.copy(mood=mood,gait=gait,idle=if (moving && mood==1) 1 else 0)
    val motion=rememberPageAnimationsEnabled()
    val effect=when {
        forecast?.condition==WeatherCondition.SNOW -> 2
        forecast?.condition in listOf(WeatherCondition.RAIN,WeatherCondition.THUNDER) -> 1
        (forecast?.temperatureC ?: 0.0)>=28 -> 3
        else -> 0
    }
    val time=if(motion && (effect>0 || (chosen.pet!=0 && moving)))
        rememberInfiniteTransition(label="동반자").animateFloat(0f,1f,infiniteRepeatable(tween(1280,easing=LinearEasing)),label="한 걸음")
    else null
    Box(modifier.clip(RunmoniShapes.Action),contentAlignment=Alignment.Center) {
        if(chosen.scene!=0 || effect>0) Canvas(Modifier.matchParentSize()) {
            val w=size.width
            val h=size.height
            fun rect(shade:Long,x:Float,y:Float,a:Float,b:Float) = drawRect(Color(shade),Offset(w*x,h*y),Size(w*a,h*b))
            if(chosen.scene!=0) {
                val sky=listOf(0L,0xff493979,0xfff59279,0xff70b7ab,0xff4f70a8)[chosen.scene]
                drawRect(Brush.verticalGradient(listOf(Color(sky),Color(0xffffdbb1))))
                drawCircle(Color(0xffffe5a8),h*.1f,Offset(w*.76f,h*.25f))
                when(chosen.scene) {
                    1->repeat(16){i->
                        val top=.3f+(i*13%7)*.055f
                        rect(if(i%2==0)0xff2c2b55 else 0xff393560,i/16f,top,.064f,1f)
                        repeat(4){j->rect(0xffffc786,i/16f+.012f,top+.03f+j*.08f,.014f,.025f)}
                    }
                    2->{rect(0xff3babbc,0f,.59f,1f,.25f);rect(0xfff0deab,0f,.84f,1f,.16f)
                        repeat(12){rect(0xffacede2,it*.084f,.62f+(it*5%7)*.03f,.06f,.014f)}}
                    3->repeat(14){i->repeat(6){j->
                        rect(if(i%2==0)0xff266c63 else 0xff194949,i/13f-j*.016f,.22f+(i*3%5)*.07f+j*.092f,.03f+j*.032f,.12f)
                    }}
                    4->{rect(0xff9e4851,0f,.56f,1f,.44f);repeat(4){rect(0xffffeee0,0f,.57f+.115f*it,1f,.009f)}}
                }
                if(chosen.scene!=2 && chosen.scene!=4) rect(0xff1e2939,0f,.88f,1f,.12f)
            }
            val t=time?.value ?: 0f
            if(effect==3) drawCircle(Color(0xffffbe54),w*.08f,Offset(w*.14f,h*.13f))
            if(effect in 1..2) repeat(19){
                val x=((it*.731f+t*.13f)%1)*w
                val y=((it*.213f+t)%1)*h
                if(effect==1) drawLine(Color(0xff93dfff),Offset(x,y),Offset(x-w*.017f,y+h*.048f),1.5.dp.toPx())
                else drawCircle(Color.White,1.8.dp.toPx(),Offset(x,y))
            }
        }
        MiniMi(avatar,Modifier.fillMaxSize(),moving,null,finish=finish)
        if(chosen.pet!=0) Canvas(Modifier.matchParentSize()) {
            val step=((time?.value ?: 0f)*8).toInt()%2
            val u=min(size.width/35,size.height/48)
            val ox=(size.width*.5f-size.height*.39f).coerceAtLeast(0f)
            val oy=size.height-12*u-step*u
            val cat=chosen.pet==2
            val fur=if(cat)Color(0xff756398) else Color(0xffe29857)
            val rows=listOf(if(cat)"       #   # " else "       ####  ","      #o###o#"," #    #ooooo#",
                "#o#   #oo#oo#","#o####ooowww#"," #ooooorrww# ","  #oowww###  ","  ##www#     ",
                if(step==0)" #w# ##w#    " else "  #w##w#     ",if(step==0)" ##   ###    " else "  ## ##      ")
            rows.forEachIndexed { y,line->line.forEachIndexed { x,ch->
                if(ch!=' ') drawRect(when(ch){'#'->Color(0xff321d39);'o'->fur;'r'->RunCoral;else->Color.White},
                    Offset(ox+x*u,oy+y*u),Size(u+.3f,u+.3f))
            }}
        }
    }
}

@Composable
internal fun FinishCelebration(avatar:AvatarStyle) = Podium(avatar,false,true)

@Composable
internal fun BestRunCelebration(avatar:AvatarStyle,animate:Boolean) = Podium(avatar,true,animate)

@Composable
private fun Podium(avatar:AvatarStyle,best:Boolean,animate:Boolean) {
    val progress=remember { Animatable(0f) }
    val view=LocalView.current
    val motion=rememberPageAnimationsEnabled()
    LaunchedEffect(animate,motion) {
        if(animate) view.performHapticFeedback(if(best) android.view.HapticFeedbackConstants.LONG_PRESS else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        if(animate && motion) progress.animateTo(1f,tween(1500,easing=LinearEasing)) else progress.snapTo(1f)
    }
    Box(Modifier.fillMaxWidth().height(108.dp),contentAlignment=Alignment.BottomCenter) {
        Canvas(Modifier.matchParentSize()) {
            val f=((progress.value - .38f) / .62f).coerceIn(0f, 1f)
            if (best) {
                // The runner reaches the ribbon first. Each loose end curls away as they land.
                val half = min(size.width * .44f, 130.dp.toPx())
                val height = size.height * .58f
                val gold = Color(0xffffc54c)
                for (side in listOf(-1f,1f)) {
                    val tail = Path().apply {
                        moveTo(center.x + side * half, height - 7.dp.toPx())
                        quadraticBezierTo(center.x + side * half * (.45f + .3f * f),
                            height + 24.dp.toPx() * f,
                            center.x + side * half * f, height - 16.dp.toPx() * sin(f * PI).toFloat())
                    }
                    drawPath(tail, gold, alpha = 1f-f,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
                }
            }
            if (f>0) repeat(if(best)26 else 14) {
                val x=size.width*(.5f+((it*.618f)%1-.5f)*f)
                val y=size.height*(.75f-2.7f*f*(1-f)+(it%6-3)*.06f)
                drawRect(if(it%2==0)RunCoral else Color(0xffffc948),Offset(x,y),Size(4.dp.toPx(),6.dp.toPx()),alpha=1-f)
            }
        }
        val crossing = animate && motion && progress.value < .38f
        PersonalRunner(avatar,Modifier.size(100.dp,88.dp).graphicsLayer {
            val f = ((progress.value - .38f) / .62f).coerceIn(0f,1f)
            translationX = if (!animate || !motion) 0f else
                -min(86.dp.toPx(),size.width*.75f)*(1-progress.value/.38f).coerceAtLeast(0f)
            val lift = 4f * f * (1f - f)
            translationY = -(if(best) 19.dp else 10.dp).toPx() * lift
            rotationZ = if (best) -6f * lift else 0f
        },moving=crossing, mood=if(crossing) 2 else if(best) 4 else 3)
    }
}
