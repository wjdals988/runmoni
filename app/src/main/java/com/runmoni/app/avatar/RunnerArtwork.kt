package com.runmoni.app.avatar

import android.content.res.AssetManager
import android.graphics.*
import com.runmoni.app.domain.*
import kotlin.math.*

/** Called under ApprovedAvatarRenderer's render lock. */
internal class RunnerArtwork(private val assets: AssetManager) {
    private val sprites = mutableMapOf<String, Bitmap>()

    fun draw(style: AvatarStyle, frame: Int): Bitmap {
        val set = style.runningSet
        val result = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
        RunnerPose(Canvas(result), style.gender == AvatarGender.FEMALE, frame, set, style.goggles) { part ->
            val name = when {
                set.layered && (part == "f" || part == "m") -> "race-$part"
                else -> "${set.asset}-$part"
            }
            sprites.getOrPut(name) {
                assets.open("avatars/sets/$name.png").use { requireNotNull(BitmapFactory.decodeStream(it)) }
            }
        }.paint()
        return result
    }
}

private const val INK = 0x40182f
private const val PAPER = 0xfff6ef
private const val PEACH = 0xffc38d
private const val ROSE = 0xec756e
private class RunnerPose(
    val c: Canvas, val girl: Boolean, val frame: Int, val set: RunningSet, val goggles: RunningGoggles,
    val sprite: (String) -> Bitmap
) {
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    // Positions in the original portrait, measured at the near iris. Both
    // lenses follow the same head transform, including pitch and bounce.
    private fun glasses(left: Float, top: Float, sx: Float, sy: Float) {
        if (goggles == RunningGoggles.NONE) return
        val (x,y) = when (set) {
            RunningSet.NIGHT -> if (girl) 215 to 161 else 170 to 150
            RunningSet.TRAIL -> if (girl) 224 to 161 else 151 to 149
            else -> if (girl) 227 to 161 else 166 to 149
        }
        c.save()
        c.translate(left+x*sx,top+y*sy)
        c.scale(sx,sy)
        c.rotate(-2f)
        val rim = goggles.rim
        // Keep the arm seated above the earpiece when the lenses move forward.
        val temple = if (set == RunningSet.NIGHT && !girl) -64 else -57
        line(INK,12,temple,5,-31,-7,2,-12,62,-12)
        line(rim,6,temple,4,-30,-8,2,-12,62,-12)
        fun lens(shape: Path) {
            shape.close()
            brush(INK,8)
            c.drawPath(shape,pen)
            brush(rim,4)
            c.drawPath(shape,pen)
            brush(INK)
            pen.shader = LinearGradient(0f,-21f,6f,24f,
                intArrayOf(0x19142e, goggles.mirror, goggles.flash, goggles.mirror, 0x251537)
                    .map { it or Color.BLACK }.toIntArray(),
                floatArrayOf(0f,.38f,.55f,.61f,1f),Shader.TileMode.CLAMP)
            c.drawPath(shape,pen)
            c.save()
            c.clipPath(shape)
            line(PAPER,4,-19,1,-10,-12,0,-13)
            line(PAPER,2,0,-7,5,-13)
            line(PAPER,3,43,-6,48,-12,53,-12)
            c.restore()
        }
        when (goggles) {
            RunningGoggles.MINT -> lens(path(-33,-15,12,-19,68,-15,66,7,57,18,40,18,29,7,20,19,-8,21,-25,13))
            RunningGoggles.SUNSET -> {
                lens(path(-31,-16,21,-15,25,0,15,17,-11,19,-24,9))
                lens(path(35,-14,68,-16,65,7,56,18,43,17,34,6))
                line(rim,5,-36,-16,4,-19,68,-17)
            }
            RunningGoggles.ICE -> {
                lens(Path().apply { addOval(-26f,-19f,23f,21f,Path.Direction.CW) })
                lens(Path().apply { addOval(35f,-18f,67f,19f,Path.Direction.CW) })
            }
            RunningGoggles.SHIELD -> lens(Path().apply {
                moveTo(-32f,-15f)
                quadTo(17f,-28f,69f,-15f)
                quadTo(67f,26f,40f,20f)
                quadTo(30f,2f,19f,20f)
                quadTo(-21f,29f,-32f,-15f)
            })
            RunningGoggles.AIR -> {
                lens(path(-31,-14,22,-14,20,6,10,16,-13,15,-22,9))
                lens(path(33,-14,68,-14,62,11,51,16,40,14,35,6))
                line(rim,6,-34,-16,12,-17,30,-12,43,-17,68,-16)
            }
            RunningGoggles.GOLD -> {
                lens(path(-29,-10,-17,-19,13,-19,24,-9,21,10,11,20,-12,20,-25,10))
                lens(path(34,-10,41,-18,60,-18,68,-9,64,13,55,19,43,17,35,9))
            }
            RunningGoggles.NIGHT -> {
                lens(path(-35,-12,-3,-18,67,-13,64,8,56,14,41,13,29,3,16,15,-14,15))
                line(rim,4,-34,-13,-2,-20,65,-15)
            }
            RunningGoggles.NONE -> Unit
        }
        line(PAPER,3,-43,-3,-36,-6)
        c.restore()
    }

    private val bottom = if (set.tights) 0x29223e else set.accent
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bob = bounce[frame]
    private val phase = 2.0 * PI * frame / Stride.COUNT
    private val drive = cos(phase - .18).toFloat()
    private val pitch = torsoPitch(phase)
    private val hipShift = (3.5f*drive).roundToInt()
    private fun mix(a: Int, b: Int, pct: Int): Int {
        fun channel(shift: Int) = (((a shr shift and 255) * (100-pct) + (b shr shift and 255) * pct) / 100) shl shift
        return channel(16) or channel(8) or channel(0)
    }
    private fun brush(color: Int, stroke: Int = 0) {
        pen.shader = null
        pen.color = color or Color.BLACK
        pen.style = if (stroke == 0) Paint.Style.FILL else Paint.Style.STROKE
        pen.strokeWidth = stroke.toFloat()
    }
    private fun path(vararg xy: Int) = Path().apply {
        moveTo(xy[0].toFloat(), xy[1].toFloat())
        for (i in 2 until xy.size step 2) lineTo(xy[i].toFloat(), xy[i+1].toFloat())
    }
    private fun line(color: Int, width: Int, vararg xy: Int) {
        brush(color,width)
        c.drawPath(path(*xy),pen)
    }
    private fun dot(x: Int, y: Int, r: Int, color: Int) {
        brush(color)
        c.drawCircle(x.toFloat(),y.toFloat(),r.toFloat(),pen)
    }
    private fun form(p: Path, color: Int, border: Int = 4, shadow: Int = mix(color,INK,42)) {
        p.close()
        if (border > 0) {
            brush(INK,border*2)
            c.drawPath(p,pen)
        }
        val b = RectF()
        p.computeBounds(b,true)
        brush(color)
        pen.shader = LinearGradient(b.left,b.top,b.left+b.width()*.22f,b.bottom,
            intArrayOf(mix(color,PAPER,24),color,shadow).map { it or Color.BLACK }.toIntArray(),
            floatArrayOf(0f,.56f,1f),Shader.TileMode.CLAMP)
        c.drawPath(p,pen)
    }
    private inline fun local(x: Int, y: Int, degrees: Float = 0f, body: () -> Unit) {
        c.save()
        c.translate(x.toFloat(),y.toFloat())
        c.rotate(degrees)
        body()
        c.restore()
    }

    // x/y pairs for knee, ankle, elbow and fist. The far side is half a cycle ahead.
    private data class Step(val kx:Int,val ky:Int,val ax:Int,val ay:Int,val tilt:Int,
        val ex:Int,val ey:Int,val hx:Int,val hy:Int)
    private companion object {
        fun torsoPitch(t: Double) = (1.65 * sin(2*t - .72) - 1.35*cos(t - .18).toFloat()).toFloat()
        val cycle = arrayOf(
            Step(163,298,192,343,-34,69,230,77,260),
            Step(156,313,162,353,-10,77,239,99,261),
            Step(137,318,115,353,0,96,249,128,254),
            Step(111,321,72,340,28,120,250,151,236),
            Step(91,323,49,316,75,147,240,175,214),
            Step(108,323,58,296,92,142,244,171,219),
            Step(142,313,92,303,74,108,251,140,242),
            Step(166,291,142,333,26,78,239,99,262)
        )
        val bounce = IntArray(Stride.COUNT) { frame ->
            Stride.sample(frame) { intArrayOf(0,6,11,4)[it%4] }
        }
        val poses = Array(Stride.COUNT) { frame ->
            fun at(property: (Step) -> Int) = Stride.sample(frame) { property(cycle[it]) }
            val tilt = at(Step::tilt)
            // During toe-off the rotating sole extends below both key poses.
            val angle = Math.toRadians(tilt.toDouble())
            val low = maxOf(25*cos(angle)-13*sin(angle), 27*cos(angle)+19*sin(angle),
                21*cos(angle)+39*sin(angle), 14*cos(angle)+48*sin(angle))
            val ankleY = minOf(at(Step::ay), 382-ceil(low).toInt())
            Step(at(Step::kx),at(Step::ky),at(Step::ax),ankleY,tilt,
                at(Step::ex),at(Step::ey),at(Step::hx),at(Step::hy))
        }
    }
    fun paint() {
        val near = poses[frame]
        val far = poses[(frame+Stride.COUNT/2)%Stride.COUNT]
        c.scale(.95f,.95f,128f,20f)
        if (girl) c.translate(8f,0f)
        leg(far,false)
        upperBody { arm(far,false) }
        val beach = set == RunningSet.BEACH
        leg(near,true)
        upperBody {
            // The collar and chin share a pivot so the neck never stretches.
            val body = sprite(if (girl) "f" else "m")
            val anchor = when (set) {
                RunningSet.NIGHT -> if (girl) 181 else 141
                RunningSet.TRAIL -> if (girl) 199 else 127
                else -> if (girl) 196 else 149
            }
            val scale = if (girl) .65f else .73f
            val left = 125f-anchor*scale
            val height = body.height * (if (girl) .735f else .765f)
            c.save()
            if (set.layered) {
                local(0,bob) {
                    if (beach) {
                        if (girl) c.drawBitmap(sprite("top"),null,RectF(88f,171f,166f,230f),filter)
                    } else {
                        val wide = set.sleeves || set == RunningSet.CAMP
                        val shirt = if (wide) RectF(80f,165f,171f,262f) else RectF(87f,171f,166f,259f)
                        c.drawBitmap(sprite("top"),null,shirt,filter)
                    }
                }
                // Keep the ponytail and chin in front of every new collar.
                c.clipPath(path(0,0,256,0,256,188+bob,133,188+bob,106,181+bob,87,190+bob,0,190+bob))
            }
            c.drawBitmap(body,null,RectF(left,261f+bob-height,left+body.width*scale,261f+bob),filter)
            c.restore()
            glasses(left,261f+bob-height,scale,height/body.height)
            arm(near,true)
        }
    }

    private inline fun upperBody(draw: () -> Unit) {
        c.save()
        c.rotate(pitch,114f,270f+bob)
        draw()
        c.restore()
    }

    // Taper along the bone normal. Merge the contours before shading so a bent
    // joint has a single outer stroke and no interior caps.
    private fun taper(x: Int, y: Int, u: Int, v: Int, start: Float, end: Float): Path {
        val dx = (u-x).toFloat()
        val dy = (v-y).toFloat()
        val length = hypot(dx, dy)
        val nx = -dy/length
        val ny = dx/length
        val bulge = (start+end)*.5f + 2f
        return Path().apply {
            moveTo(x+nx*start,y+ny*start)
            quadTo(x+dx*.45f+nx*bulge,y+dy*.45f+ny*bulge,u+nx*end,v+ny*end)
            lineTo(u-nx*end,v-ny*end)
            quadTo(x+dx*.45f-nx*bulge,y+dy*.45f-ny*bulge,x-nx*start,y-ny*start)
            close()
            addCircle(x.toFloat(),y.toFloat(),start,Path.Direction.CCW)
            addCircle(u.toFloat(),v.toFloat(),end,Path.Direction.CCW)
        }
    }

    // Round the inner fold along the bisector of the two bones. Without
    // this bridge the union alone leaves a sharp notch at flexion.
    private fun limb(x: Int, y: Int, jx: Int, jy: Int, u: Int, v: Int,
                     root: Float, joint: Float, tip: Float): Path {
        val outline = taper(x,y,jx,jy,root,joint)
        outline.op(taper(jx,jy,u,v,joint,tip),Path.Op.UNION)
        val a = atan2((y-jy).toFloat(), (x-jx).toFloat())
        val b = atan2((v-jy).toFloat(), (u-jx).toFloat())
        val bend = atan2(sin(b-a),cos(b-a))
        val half = abs(bend)*.5f
        val depth = joint / sin(half).coerceAtLeast(.55f)
        val reach = joint * 1.35f
        val dx = depth + reach*cos(half) - 2f
        val dy = reach*sin(half)
        val fold = Path().apply {
            moveTo(0f,0f)
            lineTo(dx,-dy)
            quadTo(depth + 3f*cos(half),0f,dx,dy)
            close()
            transform(Matrix().apply { setRotate((a+bend*.5f)*180f/PI.toFloat()) })
            offset(jx.toFloat(),jy.toFloat())
        }
        outline.op(fold,Path.Op.UNION)
        return outline
    }

    // The pelvis and the near leg share an outline. Only the upper torso
    // follows pitch, so the waistband never separates from the hip.
    private fun beachBody(nearLeg: Path, step: Step, hip: Int) {
        val torso = Path().apply {
            moveTo(104f,174f)
            cubicTo(144f,165f,163f,190f,159f,215f)
            quadTo(158f,230f,151f,248f)
            lineTo(93f,248f)
            cubicTo(102f,225f,78f,196f,104f,174f)
            close()
            transform(Matrix().apply { setRotate(pitch,114f,270f) })
            offset(0f,bob.toFloat())
        }
        val pelvis = Path().apply {
            moveTo(96f,233f)
            quadTo(95f,244f,90f,259f)
            cubicTo(78f,293f,108f,304f,136f,293f)
            cubicTo(158f,284f,154f,261f,151f,246f)
            lineTo(153f,233f)
            close()
            offset(0f,bob.toFloat())
        }
        torso.op(pelvis, Path.Op.UNION)
        torso.op(nearLeg, Path.Op.UNION)
        form(torso, PEACH, 3, 0xf68b72)
        c.save()
        c.clipPath(torso)
        local(0,bob) {
            line(0xe58a68,2,136,239,138,238)
            val waist = Path().apply {
                moveTo(78f,243f)
                quadTo(121f,264f,164f,247f)
            }
            if (girl) {
                // Rotate the leg opening with the thigh. The high point travels
                // forward as the knee rises, while the waist stays anchored.
                val lift = ((step.kx-hip)/50f).coerceIn(-1f,1f)
                val edge = Path().apply {
                    moveTo(75f,293f+13f*lift)
                    cubicTo(98f,276f+12f*lift,113f+11f*lift,265f-9f*lift,139f,285f-18f*lift)
                    quadTo(153f,300f-23f*lift,175f,304f-23f*lift)
                }
                val fabric = Path(edge).apply {
                    lineTo(164f,247f)
                    quadTo(121f,264f,78f,243f)
                    close()
                }
                form(fabric,0xff7469,0,0xb62b43)
                c.save()
                c.clipPath(fabric)
                line(PAPER,13,108,249,95,296)
                line(0x12bac2,8,108,249,95,296)
                brush(0xffc2aa,2)
                c.drawPath(Path().apply { moveTo(125f,263f); quadTo(132f,262f,142f,261f) },pen)
                c.restore()
                trim(edge, PAPER)
                trim(waist,0x1bcad2)
            }
        }
        c.restore()
    }

    private fun trim(edge: Path, color: Int) {
        brush(INK,8)
        c.drawPath(edge,pen)
        brush(color,5)
        c.drawPath(edge,pen)
    }

    // Anchor the waist to the pelvis. Each cuff follows its own thigh with less
    // rotation than the compression liner so the fabric folds on knee lift.
    private fun shorts(step: Step, hip: Int, near: Boolean) {
        val base = when(set) {
            RunningSet.RACE -> 0xdf3243
            RunningSet.SUN,RunningSet.SUMMER -> 0x27283a
            RunningSet.SPRING -> 0x24635c
            RunningSet.BEACH -> 0x15568b
            else -> set.accent
        }
        val stripe = when(set) {
            RunningSet.NIGHT -> 0xd5ff59
            RunningSet.SUMMER,RunningSet.SUN,RunningSet.BEACH -> set.accent
            RunningSet.TRAIL,RunningSet.CAMP -> 0xffc761
            else -> PAPER
        }
        val cargo = set==RunningSet.CAMP || set==RunningSet.TRAIL
        val shade = if(near) base else mix(base,INK,47)
        val swing = atan2((step.kx-hip).toFloat(),(step.ky-281-bob).toFloat())
        val a = if(swing>0) swing*.60f else swing*.83f
        val x = sin(a)
        val y = cos(a)
        val r = if(girl) 22f else 24f
        val len = (if(cargo) 27f else if(girl) 19f else 22f) - 4f*x*x
        val h = hip.toFloat()+max(0f,sin(swing))*5f
        val l = h + len*x - r*y
        val b = 281f + len*y + r*x - 10*max(x,0f)
        val u = h + len*x + r*y
        val v = 281f + len*y - r*x - 9*max(x,0f)
        val left = if(near) 94f else 110f
        val right = if(near) 147f else 152f
        val top = if(set==RunningSet.BEACH) 251f else 245f
        val hem = Path().apply {
            moveTo(l,b)
            cubicTo(l+14*y-2*x,b-14*x+6*y,u-16*y+6*x,v+16*x-9*y,u,v)
        }
        val panel = Path(hem).apply {
            cubicTo(u-14*x,v-14*y,right+3,268f,right,top)
            quadTo(122f,top+4,left,top-3)
            cubicTo(left-5,265f,min(h-r-9,l-26*x),b-10f,l,b)
            close()
        }
        local(hip,281,-swing*180f/PI.toFloat()) {
            val t=len+5
            form(Path().apply {
                moveTo(-18f,-1f);lineTo(-18f,t-6)
                quadTo(0f,t+2,18f,t-1)
                lineTo(18f,-1f);close()
            },if(near) 0x29223e else 0x20162c,2)
        }
        form(panel,shade,3,mix(shade,INK,42))
        if(!near) return
        c.save()
        c.clipPath(panel)
        fun stroke(path:Path,color:Int,width:Int) {
            brush(color,width);c.drawPath(path,pen)
        }
        stroke(Path().apply {
            moveTo(left,top+6);quadTo(119f,top+12,right+8,top+7)
        },mix(base,INK,36),6)
        val seam = Path().apply {
            moveTo(108f,top)
            cubicTo(97f,270f,96f+3*x,280f,l+6*y,b-6*x)
        }
        stroke(seam,mix(base,INK,33),10)
        stroke(seam,stripe,4)
        stroke(hem,stripe,6)
        if (set == RunningSet.BEACH) {
            local(hip, 281, -a * 24f) {
                line(0x12bac2, 5, -4, 5, 2, 4, 9, -3, 14, -2, 16, 2)
                line(PAPER, 2, -4, 2, 1, 1, 7, -6, 13, -6, 16, -3)
                dot(6, -10, 1, PAPER)
                dot(13, -12, 1, PAPER)
            }
        } else {
            // Map the original pocket, embroidery, bow and piping onto the
            // moving front panel only. The far cuff stays behind the near leg.
            val artwork = sprite("shorts")
            val divisions = 8
            val vertices = FloatArray(2 * (divisions + 1) * (divisions + 1))
            var index = 0
            for (row in 0..divisions) {
                val t = row.toFloat() / divisions
                val fold = t * t
                // The original three sprites include a hand and leg in their
                // outer margins. Sample the fabric inside those margins.
                val inset = if (set.layered) 0f else .16f
                val start = left - 8f - inset * 64f - 9f * sin(PI.toFloat() * t)
                val end = right + 9f + inset * 42f
                for (column in 0..divisions) {
                    val fraction = column.toFloat() / divisions
                    val waistX = start + (end - start) * fraction
                    val waistY = top - 2f + 5f * fraction - inset * 44f
                    val cuffX = l - 7f + (u - l + 14f) * fraction
                    val cuffY = b + (v - b) * fraction + 4f + inset * 70f
                    vertices[index++] = waistX + (cuffX - waistX) * fold
                    vertices[index++] = waistY + (cuffY - waistY) * t
                }
            }
            c.drawBitmapMesh(artwork, divisions, divisions, vertices, 0, null, 0, filter)
        }
        c.restore()
    }

    private fun leg(p: Step, front: Boolean) {
        val beach = set == RunningSet.BEACH
        val hip = if (!front) 132-hipShift else 114+hipShift
        val y = 281 + bob
        val tight = set.tights
        val shade = if (front) PEACH else 0xf59a78
        val color = if (front) bottom else mix(bottom,INK,30)
        val leg = if (tight) color else shade
        val dx = p.ax-p.kx
        val dy = p.ay-p.ky
        val lower = Math.toDegrees(atan2(-dx.toDouble(),dy.toDouble())).toFloat()
        val length = hypot(dx.toDouble(),dy.toDouble()).roundToInt()
        val contour = if (girl) limb(hip,y,p.kx,p.ky,p.ax,p.ay,19f,14f,9f)
            else limb(hip,y,p.kx,p.ky,p.ax,p.ay,21f,15f,10f)
        if (beach && front) beachBody(contour,p,hip)
        else form(contour,leg,3,if (tight) mix(leg,INK,40) else ROSE)
        if (!beach || !girl) local(0,bob) { shorts(p,hip,front) }
        local(p.kx,p.ky,lower) {
            if (front) {
                brush(mix(leg,PAPER,42),3)
                c.drawPath(Path().apply {
                    moveTo(3f,-10f)
                    quadTo(10f,-8f,9f,5f)
                },pen)
            }
            if (set == RunningSet.BEACH) return@local
            val edge = length - if (tight) 15 else 24
            c.save()
            val mask = Path(contour)
            mask.offset(-p.kx.toFloat(),-p.ky.toFloat())
            mask.transform(Matrix().apply { setRotate(-lower) })
            c.clipPath(mask)
            val knit = if (set == RunningSet.TRAIL) 0x365041 else if (front) PAPER else 0xc6b5c6
            form(path(-18,edge,0,edge+2,18,edge,18,length+6,-18,length+6),knit,1)
            line(if (set == RunningSet.TRAIL) 0xffaf32 else bottom,3,-14,edge+4,0,edge+6,14,edge+4)
            c.restore()
        }
        if (set.layered) local(p.ax,p.ay,p.tilt.toFloat()) {
            c.drawBitmap(sprite("shoe"),null,RectF(-19f,-10f,49f,25f),filter)
        } else local(p.ax,p.ay,p.tilt+30f) {
            c.drawBitmap(sprite("shoe"),null,RectF(-18f,-23f,53f,34f),filter)
        }
    }

    private fun arm(p: Step, front: Boolean) {
        val swing = if (front) -drive else drive
        val sx = (if (front) 112 else 158) + (4f*swing).roundToInt()
        val sy = 204+bob-(2f*swing).roundToInt()
        // In three-quarter view the trailing elbow passes behind the ribs.
        val occlusion = if (front) 0 else (20f * (-swing).coerceAtLeast(0f)).roundToInt()
        val ex = p.ex + if (front) 0 else 23 + occlusion
        val ey = p.ey+bob
        val hx = p.hx + if (front) 0 else 22 + occlusion
        val hy = p.hy+bob
        val long = set.sleeves
        val sleeve = when (set) {
            RunningSet.NIGHT -> 0x554489
            RunningSet.SPRING -> 0xc5da81
            RunningSet.FALL -> 0x663141
            RunningSet.ICE -> 0xd0eaff
            else -> set.accent
        }
        val fabric = if (front) sleeve else mix(sleeve,INK,28)
        val skin = if (front) PEACH else 0xffab7c
        val arm = if (long) fabric else skin
        val dark = if (long) mix(arm,INK,32) else ROSE
        val contour = if (girl) limb(sx,sy,ex,ey,hx,hy,14f,11f,8.5f)
            else limb(sx,sy,ex,ey,hx,hy,15.5f,12f,9f)
        val wristAngle = (Math.toDegrees(atan2((hy-ey).toDouble(),(hx-ex).toDouble())) + 38).toFloat()
        val fist = Path().apply {
            moveTo(-16f,4f)
            quadTo(-18f,-9f,-10f,-10f)
            quadTo(-6f,-20f,2f,-16f)
            quadTo(14f,-16f,15f,-8f)
            quadTo(20f,4f,13f,10f)
            quadTo(9f,17f,1f,14f)
            quadTo(-9f,18f,-16f,4f)
            close()
            if (girl) transform(Matrix().apply { setScale(.91f,.91f) })
            transform(Matrix().apply { setRotate(wristAngle) })
            offset(hx.toFloat(),hy.toFloat())
        }
        if (!long) contour.op(fist,Path.Op.UNION)
        if (set == RunningSet.BEACH && front && !girl) {
            // Suppress the interior round cap where bare shoulder meets chest.
            c.save()
            c.clipOutPath(Path().apply {
                addOval(sx-7f,sy-22f,sx+24f,sy+7f,Path.Direction.CW)
            })
            form(contour,arm,3,dark)
            c.restore()
            form(contour,arm,0,dark)
        } else form(contour,arm,3,dark)
        if (long) form(fist,skin,3,ROSE)
        val shoulderAngle = atan2((ey-sy).toFloat(),(ex-sx).toFloat()) * 180f / PI.toFloat()
        local(sx,sy,shoulderAngle-150f) {
            when (set) {
                RunningSet.NIGHT -> c.drawBitmap(sprite("sleeve"),null,RectF(-42f,-19f,15f,35f),filter)
                RunningSet.TRAIL -> c.drawBitmap(sprite("sleeve"),null,RectF(-30f,-20f,14f,21f),filter)
                else -> if (long) {
                    line(mix(sleeve,PAPER,56),3,-16,-3,-5,-10,3,-10)
                    line(mix(sleeve,INK,28),2,-10,15,0,11)
                } else line(0xffebcc,3,-10,-5,-5,-9,0,-9)
            }
        }
        local(hx,hy,wristAngle) {
            line(0xd86563,2,14,-5,8,-6,2,-2,3,2,9,1,14,3)
            line(0xd86563,2,5,2,5,6,11,7)
            line(0xd86563,2,-12,-5,-6,2,-1,0,-3,-6,-8,-10)
            line(0xffdeab,3,-10,-5,-7,-2)
            line(0xffebcc,3,0,-12,4,-12)
            dot(9,-10,1,PAPER)
        }
    }
}
