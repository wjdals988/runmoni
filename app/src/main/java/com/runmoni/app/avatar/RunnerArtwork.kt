package com.runmoni.app.avatar

import android.content.res.AssetManager
import android.graphics.*
import com.runmoni.app.domain.*
import kotlin.math.*

/** Called under ApprovedAvatarRenderer's render lock. */
internal class RunnerArtwork(private val assets: AssetManager) {
    private val sprites = mutableMapOf<String, Bitmap>()

    fun draw(style: AvatarStyle, frame: Int, finish: RaceFinish = RaceFinish()): Bitmap {
        val set = finish.kit ?: style.runningSet
        val headwear = style.runningHeadwear
        val result = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
        RunnerPose(Canvas(result), style.gender == AvatarGender.FEMALE, frame, set, style.goggles, headwear, finish) { part ->
            val name = when {
                part == "head" -> "head-${headwear.id}"
                part == "fringe" -> if (style.gender == AvatarGender.FEMALE) "night-f" else "night-m"
                part == "goggles" -> "goggles-${style.goggles.id}"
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
    val headwear: RunningHeadwear, val finish: RaceFinish,
    val sprite: (String) -> Bitmap
) {
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    // Positions in the original portrait, measured at the near iris. Both
    // lenses follow the same head transform, including pitch and bounce.
    private val eye = when (set) {
        RunningSet.NIGHT -> if (girl) 218 to 161 else 170 to 150
        RunningSet.TRAIL -> if (girl) 230 to 161 else 153 to 149
        else -> if (girl) 220 to 161 else 167 to 149
    }

    private fun glasses(left: Float, top: Float, sx: Float, sy: Float) {
        if (goggles == RunningGoggles.NONE) return
        val (x, y) = eye
        // The 340×148 plates share the same near-eye anchor (158, 76).
        // Match lens spacing to the portrait before applying its head transform.
        val widthScale = sx * if (girl) .47f else .5f
        val heightScale = sy * .5f
        val anchorX = left + x * sx
        val anchorY = top + y * sy
        val bounds = RectF(
            anchorX - 158 * widthScale, anchorY - 76 * heightScale,
            anchorX + 182 * widthScale, anchorY + 72 * heightScale,
        )
        c.drawBitmap(sprite("goggles"), null, bounds, filter)
    }

    // A loose ponytail follows the head with a delay. Only the free hair
    // behind the ear can move, leaving face, glasses, collar and bow rigid.
    private fun portrait(bitmap: Bitmap, bounds: RectF) {
        if (!girl || finish.hair != 0) {
            c.drawBitmap(bitmap, null, bounds, filter)
            return
        }
        val cols = 16
        val rows = 10
        val vertices = FloatArray((cols+1)*(rows+1)*2)
        var index = 0
        val excursion = if (idle) 2.2f else when (finish.gait) {
            0 -> 3f
            1 -> 5f
            3 -> 9f
            else -> 7f
        }
        for (j in 0..rows) for (i in 0..cols) {
            val u = i.toFloat()/cols
            val v = j.toFloat()/rows
            val slack = (1f - u * 3).coerceAtLeast(0f) * (v * 1.9f).coerceAtMost(1f)
            val lag = 2 * phase - .75 - slack * .8
            vertices[index++] = bounds.left + bounds.width()*u + slack*excursion*.28f*cos(lag).toFloat()
            vertices[index++] = bounds.top + bounds.height()*v + slack*excursion*sin(lag).toFloat()
        }
        // Rasterize the crown and face using exactly their original sampling.
        val seam = bounds.left + bounds.width()*.39f
        c.save()
        c.clipRect(bounds.left-5, bounds.top-10, seam, bounds.bottom+10)
        c.drawBitmapMesh(bitmap, cols, rows, vertices, 0, null, 0, filter)
        c.restore()
        c.save()
        c.clipRect(seam, bounds.top, bounds.right, bounds.bottom)
        c.drawBitmap(bitmap, null, bounds, filter)
        c.restore()
    }

    // A common portrait space keeps headgear, hair masks and lenses on the
    // same pivot throughout pitch and bounce. The untouched body retains its kit.
    private fun dressedPortrait(body: Bitmap, bounds: RectF) {
        if (headwear == RunningHeadwear.NONE && !wedding) {
            portrait(body, bounds)
            return
        }
        val sx = bounds.width() / body.width
        val sy = bounds.height() / body.height
        val x = bounds.left + eye.first * sx
        val y = bounds.top + eye.second * sy
        val closed = headwear.cap && !girl
        c.save()
        c.translate(x, y)
        c.scale(sx, sy)
        c.translate(-170f, -150f)
        c.save()
        val original = RectF(0f, 0f, body.width.toFloat(), body.height.toFloat()).apply {
            offset(170f - eye.first, 150f - eye.second)
        }
        // Replace the built-in trail visor and men's race band above the eyes.
        val replace = wedding || set == RunningSet.TRAIL || (!girl && set != RunningSet.NIGHT)
        if (closed) {
            c.clipPath(Path().apply {
                moveTo(0f,197f)
                lineTo(105f,197f)
                lineTo(114f,192f)
                quadTo(79f,185f,84f,149f)
                lineTo(82f,130f)
                lineTo(157f,76f)
                lineTo(235f,79f)
                lineTo(239f,159f)
                lineTo(300f,194f)
                lineTo(500f,500f)
                lineTo(-200f,500f)
                close()
            })
        } else if (headwear.cap) {
            // Hide only the crown under a closed cap. Preserve the ponytail
            // behind its opening and the side locks below the brim.
            c.clipPath(path(-200,-150,114,-150,114,12,109,34,115,65,177,59,227,89,
                241,125,251,146,266,160,500,200,500,500,-200,500).apply { close() })
        }
        if (replace) {
            // Keep the full ponytail on the original sprite, outside the visor.
            // A bare wedding hairstyle replaces the race ribbon down to the temple.
            val crown = if (wedding) RectF(-200f, -150f, 500f, if (girl) 142f else 145f)
                else RectF(if (girl) 68f else -200f, -150f, 500f, 132f)
            c.save()
            c.clipOutRect(crown)
            portrait(body, original)
            c.restore()
            c.save()
            c.clipRect(crown)
            val fringe = sprite("fringe")
            val dx = if (girl) -48f else 0f
            val dy = if (girl) -11f else 0f
            portrait(fringe, RectF(dx,dy,dx+fringe.width,dy+fringe.height))
            c.restore()
        } else portrait(body, original)
        c.restore()
        if (closed) {
            // Forehead shadow under the bill hides the last lock of fringe.
            form(path(125,94,185,70,223,77,233,115,221,110,201,114,185,122,168,111,130,125),
                0xffaa74, 0, 0xffcd94)
        }
        if (headwear.cap) {
            // Raise only the brim, keeping the back seated over the ear.
            c.rotate(-2.6f, 80f, 153f)
        }
        if (girl) c.scale(.95f, if (headwear.cap) .90f else .86f, 170f, 150f)
        if (headwear != RunningHeadwear.NONE) c.drawBitmap(sprite("head"), null, RectF(0f,0f,300f,190f), filter)
        c.restore()
    }

    private val weave = finish.design?.let { finish.fabric } ?: set.accent
    private val contrast = finish.design?.let { finish.piping } ?: set.detail
    private val binding = finish.design?.let { finish.piping } ?: set.trim
    private val dye = if (finish.design == null) filter else Paint(filter).apply {
        colorFilter = PorterDuffColorFilter(0xa8000000.toInt() or weave, PorterDuff.Mode.SRC_ATOP)
    }
    private val wedding = set == RunningSet.WEDDING
    private val tuxedo = wedding && !girl
    private val bottom = if (set.tights || tuxedo) 0x29223e else weave
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val slim = girl && finish.slim
    private val idle = finish.idle > 0
    private val checkShoe = if (idle && frame in 14..30)
        (.5 - .5 * cos((frame - 14) * PI / 8.0)).toFloat() else 0f
    private val bob = if (idle) (2.0 - 2.0*cos(frame*PI/12.0) + 2*checkShoe).roundToInt()
        else bounce[frame]
    private val phase = 2.0 * PI * frame / Stride.COUNT
    private val drive = if (idle) .08f else cos(phase - .18).toFloat()
    private val pitch = if (idle) .3f * bob + 3.2f * checkShoe else torsoPitch(phase)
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
        // Contacts, toe roll, toe lift and arm crossings need their own timing.
        // Poses run at 45 ms intervals. Opposite foot uses the second half.
        val cycle = arrayOf(
            Step(163,298,192,343,-34,69,230,77,260),
            Step(161,305,181,350,-24,72,234,86,262),
            Step(156,313,162,353,-10,77,239,99,261),
            Step(148,316,139,354,-3,85,245,113,259),
            Step(137,318,115,353,0,96,249,128,254),
            Step(124,320,92,347,13,108,251,140,247),
            Step(111,321,72,340,28,120,250,151,236),
            Step(99,323,58,330,51,135,246,164,224),
            Step(91,323,49,316,75,147,240,175,214),
            Step(95,324,50,304,88,149,239,178,212),
            Step(108,323,58,296,92,142,244,171,219),
            Step(125,320,72,295,87,127,249,158,231),
            Step(142,313,92,303,74,108,251,140,242),
            Step(157,301,116,318,54,91,247,119,255),
            Step(166,291,142,333,26,78,239,99,262),
            Step(168,291,174,338,-9,71,232,84,262)
        )
        val bounceKeys = intArrayOf(0,2,6,10,11,9,4,1)
        val bounce = IntArray(Stride.COUNT) { frame ->
            Stride.pose(frame) { bounceKeys[it%8] }
        }
        val poses = Array(Stride.COUNT) { frame ->
            fun at(property: (Step) -> Int) = Stride.pose(frame) { property(cycle[it]) }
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
    // The supporting foot stays on the ground. The near hand meets the instep
    // as the knee lifts. The collar follows the chest throughout the bend.
    private fun restingStep(front: Boolean): Step {
        if (!front) return Step(148,321,140,352,0,145,244,153,271)
        fun move(a: Int,b: Int) = (a+(b-a)*checkShoe).roundToInt()
        val lace = (checkShoe * 4 * sin(frame * PI / 2)).roundToInt()
        return Step(move(107,162),move(319,271),move(90,137),move(352,301),move(0,-7),
            move(91,122),move(246,251),move(105,154)+lace,move(277,282)-lace)
    }

    fun paint() {
        val near = if (idle) restingStep(true) else inStride(poses[frame])
        val far = if (idle) restingStep(false) else inStride(poses[(frame+Stride.COUNT/2)%Stride.COUNT])
        c.scale(.95f,.95f,128f,20f)
        if (girl) c.translate(8f,0f)
        leg(far,false)
        upperBody { arm(far,false) }
        val beach = set == RunningSet.BEACH
        if (tuxedo) local(0,bob) {
            form(Path().apply { addOval(93f,244f,153f,294f,Path.Direction.CW) },bottom,3)
            flutter("tails",RectF(22f,228f,131f,305f),7f)
        } else if (wedding) upperBody {
            local(0,bob) {
                // The petticoat swings behind the near leg, ahead of the far one.
                flutter("lining",RectF(37f,235f,198f,327f),4f,hem=true,lag=.65)
            }
        }
        if (set.costume >= 25) upperBody { local(0,bob) { backDetail() } }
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
            if (set == RunningSet.RACE) {
                local(0,bob) { sideInset(0xfff1d7,95f) }
                c.clipOutPath(path(84,180+bob,106,184+bob,110,213+bob,97,225+bob,84,225+bob))
                c.clipOutPath(path(78,169+bob,110,174+bob,107,183+bob,78,183+bob))
            }
            if (set.layered) {
                local(0,bob) {
                    if (tuxedo) {
                        c.drawBitmap(sprite("tux"),null,RectF(76f,164f,176f,274f),filter)
                    } else if (wedding) {
                        flutter("skirt",RectF(37f,235f,198f,327f),6f,hem=true)
                        c.drawBitmap(sprite("dress"),null,RectF(76f,164f,176f,274f),filter)
                        flutter("sash",RectF(7f,211f,115f,286f),9f)
                    } else if (beach) {
                        if (girl) fittedTop(RectF(88f,171f,166f,230f))
                    } else {
                        val wide = set.sleeves || set == RunningSet.CAMP
                        val shirt = if (wide) RectF(80f,165f,171f,262f) else RectF(87f,171f,166f,259f)
                        fittedTop(shirt)
                    }
                }
                // Keep the ponytail and chin in front of every new collar.
                if (wedding) {
                    c.clipPath(path(0,0,256,0,256,187+bob,146,187+bob,120,183+bob,98,177+bob,76,191+bob,0,191+bob))
                } else c.clipPath(path(0,0,256,0,256,184+bob,138,184+bob,111,176+bob,88,169+bob,76,190+bob,0,190+bob))
            }
            // These portraits retain part of the original, static sleeve.
            // Round its cut edge and back the opening with the vest side panel.
            if (set == RunningSet.NIGHT) {
                local(0,bob) {
                    form(Path().apply {
                        moveTo(98f,177f)
                        cubicTo(70f,182f,84f,204f,94f,232f)
                        lineTo(118f,217f)
                        lineTo(120f,180f)
                    },0x39346b,3)
                    line(0x908bef,3,85,193,89,190,98,188)
                }
                c.clipOutPath(path(45,184+bob,88,184+bob,84,197+bob,94,224+bob,45,224+bob))
            } else if (set == RunningSet.TRAIL) local(0,bob) {
                form(Path().apply {
                    moveTo(60f,184f)
                    quadTo(54f,219f,69f,224f)
                    quadTo(84f,219f,91f,239f)
                    lineTo(113f,247f)
                    lineTo(115f,184f)
                },0x244842,3)
                line(0x161f2c,5,68,192,70,218,83,222)
                line(0x578477,3,86,213,89,226,96,232)
            }
            if (set == RunningSet.TRAIL) {
                // Remove the cut-off orange cuff between the pack and the arm.
                val back = if (girl) 70 else 61
                c.clipOutPath(path(back,199+bob,99,177+bob,107,182+bob,89,204+bob,back,216+bob))
            }
            val irisX=(left+eye.first*scale).roundToInt()
            val irisY=(261f+bob-height+eye.second*height/body.height).roundToInt()
            if (finish.hair != 0 && (girl || !headwear.cap)) {
                local(irisX,irisY) { rearHair(finish.hair) }
                if (girl) c.clipOutPath(path(-175,-150,-69,-150,-57,-90,-71,-51,-64,-20,-63,32,-175,32).apply {
                    offset(irisX.toFloat(),irisY.toFloat())
                })
            }
            dressedPortrait(body, RectF(left,261f+bob-height,left+body.width*scale,261f+bob))
            c.restore()
            if (wedding && girl && headwear == RunningHeadwear.NONE) local(0,bob) {
                flutter("veil",RectF(15f,61f,107f,177f),5f)
                c.drawBitmap(sprite("flowers"),null,RectF(65f,40f,122f,98f),filter)
            }
            glasses(left,261f+bob-height,scale,height/body.height)
            if (finish.accessories and 1 != 0) local(irisX-41,irisY+9) {
                line(INK,10,-2,-1,-5,8)
                line(PAPER,6,-2,-1,-5,8)
                dot(-1,-2,7,INK)
                dot(-1,-2,5,PAPER)
                dot(-2,-3,2,0x607692)
            }
            local(0,bob) { raceDetails() }
            reaction((left+eye.first*scale).roundToInt(), (261f+bob-height+eye.second*height/body.height).roundToInt())
            arm(near,true)
        }
    }

    // Pin the load-bearing seam to the torso. Only the free ends lag behind it.
    private fun backDetail() {
        val lag = (7*sin(phase - .68)).roundToInt()
        val a = weave
        val b = binding
        val d = contrast
        when (set) {
            RunningSet.GYM -> {
                form(path(110,185,91,186,67+lag,232,81+lag,239,105,202),b,2)
                line(d,4,70+lag,226,83+lag,232)
            }
            RunningSet.RAIN -> {
                form(path(110,184,84,180,65,188,82,205,58+lag,245,101,256,122,204),a,3)
                line(b,5,75,188,91,195,98,196)
                line(d,3,63+lag,243,88,250)
            }
            RunningSet.COURIER, RunningSet.RIDGE -> local(84,210,lag*.4f) {
                form(path(-27,-22,10,-27,20,32,-17,39,-30,30,-34,-11),d,3)
                form(path(-32,-15,8,-21,7,0,-23,7),a,2)
                line(b,4,-27,-8,-5,-12)
                line(b,4,-21,12,-16,27,-4,25)
                dot(-13,3,3,b)
            }
            RunningSet.ISLAND, RunningSet.MOONLIGHT -> {
                form(path(105,239,97,251,76+lag,281,64+lag,270,91,238),b,2)
                line(d,3,70+lag,267,81+lag,274)
            }
            RunningSet.BUNNY -> {
                for (i in 0..1) local(97,187+i*12,lag*.9f-i*24f) {
                    form(Path().apply {
                        moveTo(0f,0f)
                        cubicTo(-20f,-18f,-64f,-19f,-54f,4f)
                        quadTo(-50f,13f,-29f,6f)
                        lineTo(-2f,13f)
                    },a,3)
                    line(d,5,-46,0,-32,-4,-16,1)
                }
                form(path(109,179,68,183,59,200,82,222,116,209),b,3)
                dot(70,220,12,a)
                dot(68,215,5,PAPER)
            }
            RunningSet.COMET -> {
                form(path(103,182,69,194,26,245+lag,59,237,45,257+lag,100,238,121,189),a,3)
                line(b,6,89,194,69,217,39,238+lag)
                line(d,2,87,212,67,231,55,244+lag)
                dot(61,224,4,d)
            }
            else -> Unit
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
            else -> weave
        }
        val stripe = finish.design?.let { contrast } ?: when(set) {
            RunningSet.NIGHT -> 0xd5ff59
            RunningSet.SUMMER,RunningSet.SUN,RunningSet.BEACH -> weave
            RunningSet.TRAIL,RunningSet.CAMP -> 0xffc761
            else -> PAPER
        }
        val cargo = set==RunningSet.CAMP || set==RunningSet.TRAIL || set==RunningSet.RIDGE
        val shade = if(near) base else mix(base,INK,47)
        val swing = atan2((step.kx-hip).toFloat(),(step.ky-281-bob).toFloat())
        val a = if(swing>0) swing*.60f else swing*.83f
        val x = sin(a)
        val y = cos(a)
        val r = if(slim) 21f else if(girl) 22f else 24f
        val len = (if(cargo) 27f else if(girl) 19f else 22f) - 4f*x*x
        val h = hip.toFloat()+max(0f,sin(swing))*(if (slim) 3.5f else 5f)
        val l = h + len*x - r*y
        val b = 281f + len*y + r*x - 10*max(x,0f)
        val u = h + len*x + r*y
        val v = 281f + len*y - r*x - 9*max(x,0f)
        val left = if(near) { if (slim) 96f else 94f } else 110f
        val right = if(near) { if (slim) 146f else 147f } else 152f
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
            c.drawBitmapMesh(artwork, divisions, divisions, vertices, 0, null, 0, dye)
        }
        c.restore()
    }

    // Hold the seam in place and delay the wave toward the loose edge.
    private fun flutter(part: String, bounds: RectF, lift: Float, hem: Boolean = false, lag: Double = 0.0) {
        val divisions = 8
        val vertices = FloatArray(2 * (divisions + 1) * (divisions + 1))
        var index = 0
        for (row in 0..divisions) for (column in 0..divisions) {
            val x = column.toFloat() / divisions
            val y = row.toFloat() / divisions
            val free = if (hem) y else 1f - x
            val wave = sin(phase * 2 - free * (2 + lag) + x * 3).toFloat()
            vertices[index++] = bounds.left + bounds.width() * x + free * drive * (if (hem) 5f else 2f)
            vertices[index++] = bounds.top + bounds.height() * y + free * lift * wave
        }
        c.drawBitmapMesh(sprite(part),divisions,divisions,vertices,0,null,0,filter)
    }

    private fun leg(p: Step, front: Boolean) {
        val beach = set == RunningSet.BEACH
        val hip = if (!front) 132-hipShift else 114+hipShift
        val y = 281 + bob
        val tight = set.tights || tuxedo
        val shade = if (front) PEACH else 0xf59a78
        val color = if (front) bottom else mix(bottom,INK,30)
        val leg = if (tight) color else shade
        val dx = p.ax-p.kx
        val dy = p.ay-p.ky
        val lower = Math.toDegrees(atan2(-dx.toDouble(),dy.toDouble())).toFloat()
        val length = hypot(dx.toDouble(),dy.toDouble()).roundToInt()
        val contour = if (slim) limb(hip,y,p.kx,p.ky,p.ax,p.ay,18.5f,13.5f,8.8f)
            else if (girl) limb(hip,y,p.kx,p.ky,p.ax,p.ay,19f,14f,9f)
            else limb(hip,y,p.kx,p.ky,p.ax,p.ay,21f,15f,10f)
        if (beach && front) beachBody(contour,p,hip)
        else form(contour,leg,3,if (tight) mix(leg,INK,40) else ROSE)
        if (tuxedo) {
            c.save()
            c.clipPath(contour)
            satin(hip,y,p.kx,p.ky,16f,front)
            satin(p.kx,p.ky,p.ax,p.ay,12f,front,reverse=true)
            if (front) {
                // Satin braid follows the knee without a sharp miter at full flexion.
                val seam = Path().apply {
                    moveTo(hip-9f,y-11f)
                    quadTo(hip-5f,y+1f,p.kx*.8f+hip*.2f+4,p.ky*.8f+y*.2f-4)
                    quadTo(p.kx+5f,p.ky-5f,p.kx*.8f+p.ax*.2f+4,p.ky*.8f+p.ay*.2f-3)
                    lineTo(p.ax+4f,p.ay.toFloat())
                }
                brush(0x201021,7)
                c.drawPath(seam,pen)
                brush(0xac82a1,5)
                c.drawPath(seam,pen)
                brush(0xffdbef,1)
                c.drawPath(seam,pen)
                local(p.kx,p.ky,lower) {
                    line(0xffdeff,2,2,6,6,5)
                    line(0x5c4262,2,1,10,6,9)
                }
            }
            c.restore()
        }
        if (!wedding && (!beach || !girl)) local(0,bob) { shorts(p,hip,front) }
        local(p.kx,p.ky,lower) {
            if (front && !tuxedo) {
                brush(mix(leg,PAPER,42),3)
                c.drawPath(Path().apply {
                    moveTo(3f,-10f)
                    quadTo(10f,-8f,9f,5f)
                },pen)
            }
            if (beach || tuxedo) return@local
            val edge = length - when { set == RunningSet.SPLIT -> 34; tight -> 15; else -> 24 }
            c.save()
            val mask = Path(contour)
            mask.offset(-p.kx.toFloat(),-p.ky.toFloat())
            mask.transform(Matrix().apply { setRotate(-lower) })
            c.clipPath(mask)
            val knit = when (set) {
                RunningSet.TRAIL -> 0x365041
                RunningSet.RIDGE, RunningSet.SPLIT -> binding
                else -> if (front) PAPER else 0xc6b5c6
            }
            form(path(-18,edge,0,edge+2,18,edge,18,length+6,-18,length+6),knit,1)
            line(if (set == RunningSet.TRAIL) 0xffaf32 else bottom,3,-14,edge+4,0,edge+6,14,edge+4)
            c.restore()
        }
        if (finish.shoe>0 || finish.edition>0 || finish.design != null) local(p.ax,p.ay,p.tilt.toFloat()) { racingShoe(front) } else if (set.layered) local(p.ax,p.ay,p.tilt.toFloat()) {
            val shoe = if (wedding) (if (girl) "shoe-f" else "shoe-m") else "shoe"
            c.drawBitmap(sprite(shoe),null,RectF(-19f,-10f,49f,25f),filter)
        } else local(p.ax,p.ay,p.tilt+30f) {
            c.drawBitmap(sprite("shoe"),null,RectF(-18f,-23f,53f,34f),filter)
        }
    }

    // Paint along each bone, inside the continuous limb contour. Reduce the
    // contrast on the far side so overlapping sleeves and trousers stay distinct.
    private fun satin(x: Int, y: Int, endX: Int, endY: Int, radius: Float, front: Boolean, reverse: Boolean = false) {
        val angle = atan2((endY-y).toFloat(),(endX-x).toFloat()) * 180f / PI.toFloat()
        val length = hypot((endX-x).toFloat(),(endY-y).toFloat())
        // Keep the lit edge fixed to the fabric when a limb crosses vertical.
        val side = if (reverse) -1f else 1f
        local(x,y,angle) {
            c.scale(1f,side)
            val sheen = Path().apply {
                moveTo(-5f,-radius*.5f)
                quadTo(length*.36f,-radius*1.45f,length+6,-radius*.5f)
                quadTo(length*.66f,-radius*.64f,length*.6f,-radius*.22f)
                lineTo(length*.68f,-radius*.57f)
                quadTo(length*.44f,-radius*.76f,0f,0f)
                close()
            }
            brush(0xffffff)
            pen.shader = LinearGradient(0f,0f,length,0f, if (front)
                intArrayOf(0xff372440.toInt(),0xff92639f.toInt(),0xff49304d.toInt(),0xff715080.toInt(),0xff271831.toInt())
                else intArrayOf(0xff29182f.toInt(),0xff58375d.toInt(),0xff29182f.toInt()),null,Shader.TileMode.CLAMP)
            c.drawPath(sheen,pen)
            pen.shader = null
            brush(0x211025)
            c.drawPath(Path().apply {
                moveTo(0f,radius*.5f)
                quadTo(length*.5f,radius*.84f,length*.8f,radius*.13f)
                lineTo(length*.68f,radius*.65f)
                lineTo(length+4,radius*.25f)
                lineTo(length,radius*1.2f)
                close()
            },pen)
            if (front) {
                val crease = (length*.72f).roundToInt()
                line(0x704f7b,2,crease-3,6,crease+4,2,crease+8,-3)
                line(0xd297da,1,crease+2,4,crease+6,0)
                line(0xc79bde,2,6,-radius.toInt()+3,11,-radius.toInt()+2)
            }
        }
    }

    // The side panel continues under the armpit even at maximum reach.
    // It goes behind the top so the printed chest and zipper stay intact.
    private fun sideInset(color: Int, back: Float) {
        form(Path().apply {
            moveTo(back,201f)
            quadTo(back-3,215f,back+2,232f)
            lineTo(112f,231f)
            lineTo(116f,200f)
        },color,2,mix(color,INK,32))
    }

    // The layered tops were painted with an empty armhole. Cut away the
    // rear rim under the deltoid so it cannot reappear as a second shoulder.
    private fun fittedTop(bounds: RectF) {
        if (set != RunningSet.BEACH) {
            // A continuous under-panel behind the printed top covers its cut edge
            // down to the waistband, even when the pelvis counter-rotates.
            form(Path().apply {
                moveTo(99f,191f)
                quadTo(87f,223f,96f,251f)
                quadTo(122f,256f,145f,249f)
                lineTo(150f,211f)
                lineTo(130f,186f)
            },mix(weave,INK,18),2)
            sideInset(weave, if (set.sleeves || set == RunningSet.CAMP) 86f else 92f)
        }
        c.save()
        c.clipOutPath(Path().apply {
            moveTo(72f,180f)
            lineTo(99f,180f)
            cubicTo(118f,182f,119f,212f,98f,219f)
            lineTo(72f,219f)
            close()
        })
        c.drawBitmap(sprite("top"),null,bounds,dye)
        finish.design?.let { printKit(it) }
        c.restore()
    }

    // This edge stays in torso coordinates. Only the inner fold follows the
    // elbow, so the seam cannot peel away when the arm swings forward.
    private fun shoulderCap(sx: Int, sy: Int, swing: Float): Path {
        val wide = set.sleeves || set == RunningSet.CAMP
        val back = when {
            set == RunningSet.TRAIL -> 86f
            wide -> 81f
            else -> 88f
        }
        val top = when {
            slim && wide -> 181f
            slim -> 183f
            wide -> 179f
            else -> 181f
        }
        val neck = if (wide) 113f else 116f
        val root = sx.toFloat()
        // Pull the lower edge inside the upper arm on the backswing.
        val forward = (swing+1f)*.5f
        val fold = if (slim) 213f + 10f*forward else 214f + 13f*forward
        return Path().apply {
            moveTo(neck,top+4)
            cubicTo(back+14,top-4,back,top+5,back,201f)
            cubicTo(back,213f,root-8,fold-5,root+3+7*forward,fold)
            quadTo(neck+10,sy-bob.toFloat(),neck,top+4)
            close()
            offset(0f,bob.toFloat())
        }
    }

    private fun arm(p: Step, front: Boolean) {
        val swing = if (front) -drive else drive
        // Keep both shoulders inside the chest as it pitches. The elbow
        // drives the swing, while the collar stays anchored to the neck.
        val shoulder = when {
            !front -> if (slim) 150 else 153
            slim && !wedding -> if (set.sleeves) 101 else 105
            wedding -> 112
            set.sleeves -> 100
            else -> 104
        }
        val sx = shoulder + (2f*swing).roundToInt()
        val sy = 204+bob-(2f*swing).roundToInt()
        // In three-quarter view the trailing elbow passes behind the ribs.
        val occlusion = if (front) 0 else (20f * (-swing).coerceAtLeast(0f)).roundToInt()
        // Victory pose uses the same connected shoulder and garment mask as the stride.
        val lift = finish.mood==4 || (front && finish.mood==3)
        val ex = if (lift) (if (front) sx-44 else sx+46) else p.ex + if (front) 0 else 23 + occlusion
        // Drop the knuckles on the forward swing to expose the bib and chest.
        // Distribute the change between joints, leaving the sleeve anchor still.
        val forward = if (slim && !idle) (swing+1f)*.5f else 0f
        val ey = if (lift) sy-14 else p.ey+bob+(3f*forward).roundToInt()
        val hx = if (lift) (if (front) ex-23 else ex+23) else p.hx + if (front) 0 else 22 + occlusion
        val hy = if (lift) ey-36 else p.hy+bob+(7f*forward).roundToInt()
        val long = set.sleeves || tuxedo
        val sleeve = when (set) {
            RunningSet.WEDDING -> 0x33293f
            RunningSet.NIGHT -> 0x554489
            RunningSet.SPRING -> 0xc5da81
            RunningSet.FALL -> 0x663141
            RunningSet.ICE -> 0xd0eaff
            else -> weave
        }
        val fabric = if (front) sleeve else mix(sleeve,INK,28)
        val skin = if (front) PEACH else 0xffab7c
        val arm = if (long) fabric else skin
        val dark = if (long) mix(arm,INK,32) else ROSE
        val contour = if (slim) {
            val ease = if (long) 1f else 0f
            limb(sx,sy,ex,ey,hx,hy,12.25f+ease,9.75f+ease,7.8f+ease)
        } else if (girl) limb(sx,sy,ex,ey,hx,hy,14f,11f,8.5f)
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
            if (girl) transform(Matrix().apply {
                val size = if (slim && !long) .86f else .91f
                setScale(size,size)
            })
            transform(Matrix().apply { setRotate(wristAngle) })
            offset(hx.toFloat(),hy.toFloat())
        }
        if (!long) contour.op(fist,Path.Op.UNION)
        if (front) {
            // Join the outer deltoid to the collar. Keep the armpit a short
            // crease, not an outline around the rotating upper arm.
            val neck = if (wedding) 120f else 115f
            val y = 186f + bob
            val join = if (!wedding) shoulderCap(sx,sy,swing) else Path().apply {
                moveTo(sx-12f,sy-7f)
                quadTo(sx-7f,y+3f,neck,y)
                quadTo(neck+12f,y+14f,neck+1f,sy+11f)
                lineTo(sx-5f,sy+13f)
                close()
            }
            contour.op(join,Path.Op.UNION)
            c.save()
            val bare = set == RunningSet.BEACH && !girl
            when {
                bare -> c.clipOutPath(Path().apply {
                    addOval(96f,174f+bob,136f,223f+bob,Path.Direction.CW)
                })
                tuxedo -> c.clipOutRect(118f,y+2,138f,sy+7f)
                long -> c.clipOutPath(Path().apply {
                    moveTo(105f,y-3)
                    lineTo(136f,y-3)
                    lineTo(133f,sy+10f)
                    quadTo(112f,sy+1f,105f,y-3)
                })
            }
            form(contour,arm,3,dark)
            c.restore()
            form(contour,arm,0,dark)
            if (long && !tuxedo) {
                // One curved raglan seam follows the collar and upper arm,
                // with no second armhole or circular border at the shoulder.
                c.save()
                c.clipPath(contour)
                val seam = Path().apply {
                    moveTo(116f,y)
                    quadTo(sx-9f,sy-21f,sx-11f,sy-5f)
                    quadTo(sx-10f,sy+2f,sx+(ex-sx)*.55f-6f,sy+(ey-sy)*.55f)
                }
                brush(mix(fabric,INK,28),if (set.costume>=25) 8 else 4)
                c.drawPath(seam,pen)
                brush(if (set.costume>=25) binding else mix(fabric,PAPER,35),if (set.costume>=25) 5 else 2)
                c.drawPath(seam,pen)
                c.restore()
            } else if (!wedding && !bare) {
                // Bind the edge of the garment to the visible arm rather than
                // rotating a second sleeve outline over the shoulder.
                c.save()
                c.clipPath(path(106,181+bob,126,185+bob,129,209+bob,111,226+bob,94,230+bob,96,216+bob,110,201+bob))
                c.clipOutPath(contour)
                brush(mix(weave,INK,46),if (long) 8 else 12)
                c.drawPath(contour,pen)
                brush(mix(sleeve,PAPER,if (long) 30 else 84),if (long) 6 else 9)
                c.drawPath(contour,pen)
                brush(INK,if (long) 2 else 4)
                c.drawPath(contour,pen)
                c.restore()
            } else if (wedding && girl) {
                // Keep the trim on the garment side of the armhole.
                // The moving arm masks it as it swings across the chest.
                c.save()
                val trim = path(120,186+bob,138,195+bob,131,213+bob,102,226+bob,98,214+bob,120,206+bob)
                c.clipPath(trim)
                c.clipOutPath(contour)
                brush(0x9e5257,13)
                c.drawPath(contour,pen)
                brush(0xffca70,11)
                c.drawPath(contour,pen)
                brush(PAPER,9)
                c.drawPath(contour,pen)
                brush(INK,4)
                c.drawPath(contour,pen)
                c.restore()
            }
        } else form(contour,arm,3,dark)
        if (tuxedo) {
            c.save()
            c.clipPath(contour)
            satin(sx,sy,ex,ey,13f,front,reverse=true)
            satin(ex,ey,hx,hy,10f,front)
            c.restore()
        }
        if (tuxedo) local(hx,hy,wristAngle-38f) {
            form(path(-20,-10,-12,-10,-12,10,-20,10),PAPER,2)
            for (x in listOf(-25,-31)) {
                dot(x,3,3,0x6c382d)
                dot(x,3,2,0xffbc52)
                dot(x,2,1,PAPER)
            }
        }
        if (long && !tuxedo) {
            c.save()
            c.clipPath(contour)
            local(hx,hy,wristAngle-38f) {
                line(mix(fabric,INK,42),10,-18,-13,-19,14)
                line(if (set.costume>=25) contrast else mix(fabric,PAPER,36),3,-21,-11,-22,11)
            }
            c.restore()
        }
        if (finish.accessories and 6 != 0) {
            c.save()
            c.clipPath(contour)
            c.clipOutPath(fist)
            local(hx,hy,wristAngle-38f) {
                val length=hypot((hx-ex).toDouble(),(hy-ey).toDouble()).roundToInt()
                if (finish.accessories and 4 != 0) {
                    form(path(-length,-15,-11,-14,-11,14,-length,15),0x24304a,0)
                    line(contrast,3,-length+4,-14,-length+4,14)
                    line(0x73829e,2,-length+6,-6,-18,-4)
                }
                if (finish.accessories and 2 != 0) {
                    line(INK,12,-18,-14,-18,14)
                    line(contrast,8,-18,-14,-18,14)
                    dot(-18,0,7,INK)
                    dot(-18,0,5,0x3f5872)
                    line(PAPER,2,-19,-3,-19,0,-16,1)
                }
            }
            c.restore()
        }
        val mitt = set == RunningSet.WHITEOUT
        if (long) form(fist,if (mitt) binding else skin,3,if (mitt) INK else ROSE)
        val shoulderAngle = atan2((ey-sy).toFloat(),(ex-sx).toFloat()) * 180f / PI.toFloat()
        c.save()
        if (!wedding) c.clipPath(contour)
        local(sx,sy,shoulderAngle-150f) {
            if (slim) c.scale(.95f, .92f)
            when (set) {
                // The night cuff points down in its source, the trail cuff
                // points back. Align each with the upper arm before rotation.
                RunningSet.NIGHT -> {
                    c.rotate(50f)
                    val shell = sprite("sleeve")
                    // Leave the baked-in skin sliver beyond the ribbed cuff out.
                    val source = Rect(0,0,shell.width,shell.height*94/100)
                    c.drawBitmap(shell,source,RectF(-31f,-31f,29f,36f),filter)
                }
                RunningSet.TRAIL -> c.drawBitmap(sprite("sleeve"),null,RectF(-35f,-31f,32f,31f),filter)
                else -> if (long) {
                    line(if (tuxedo) 0xd2a0de else mix(sleeve,PAPER,56),3,-16,-3,-5,-10,3,-10)
                    line(mix(sleeve,INK,28),2,-10,15,0,11)
                } else line(0xffebcc,3,-10,-5,-5,-9,0,-9)
            }
        }
        c.restore()
        local(hx,hy,wristAngle) {
            if (slim && !long) c.scale(.9f,.9f)
            if (mitt) {
                line(contrast,3,-9,-7,-3,-3,5,-8)
                line(PAPER,2,-6,2,3,6,11,1)
                return@local
            }
            line(0xd86563,2,14,-5,8,-6,2,-2,3,2,9,1,14,3)
            line(0xd86563,2,5,2,5,6,11,7)
            line(0xd86563,2,-12,-5,-6,2,-1,0,-3,-6,-8,-10)
            line(0xffdeab,3,-10,-5,-7,-2)
            line(0xffebcc,3,0,-12,4,-12)
            dot(9,-10,1,PAPER)
        }
    }
    // Motifs live in the garment coordinate system, under both the bib and arm.
    private fun printKit(kit: ClubKit) {
        local(129,218,-5f) {
            when (kit) {
                ClubKit.SEOUL -> {
                    line(contrast,2,-25,8,-18,8,-18,-5,-11,-5,-11,6,-4,6,-4,-14,1,-14,1,2,8,2,8,-7,15,-7,15,7,21,7)
                    line(PAPER,2,-2,-21,-2,-11)
                    for (i in 0..4) line(contrast,2,-24+i*9,14,-21+i*9,14)
                }
                ClubKit.BLOOM -> {
                    for ((x,y) in listOf(-17 to 12,0 to 0,14 to -12)) local(x,y) {
                        for (i in 0..4) local(0,0,72f*i) {
                            dot(0,6,4,contrast)
                            dot(0,5,3,mix(PAPER,contrast,16))
                        }
                        dot(0,0,3,0xffb347)
                    }
                }
                ClubKit.CARBON -> {
                    line(contrast,7,-21,18,14,-18)
                    line(PAPER,2,-11,18,18,-12)
                    for (i in 0..2) for (j in 0..2) if ((i+j)%2==0) {
                        line(contrast,4,-15+i*6,-15+j*6,-13+i*6,-15+j*6)
                    }
                }
                ClubKit.TRACK -> {
                    line(contrast,10,-19,-6,18,-6)
                    line(PAPER,3,-19,3,18,3)
                    line(contrast,3,-23,9,17,9)
                }
                ClubKit.NEON, ClubKit.SUNDAY -> {
                    dot(3,-3,16,if (kit == ClubKit.NEON) contrast else 0xff924f)
                    repeat(4) { line(weave,2,-15,it*5,20,it*5) }
                    repeat(2) { local(0,it*7) {
                        line(if(kit == ClubKit.NEON) PAPER else contrast,2,-23,10,-12,3,1,10,11,4,18,9)
                    } }
                }
                ClubKit.SHOWER -> {
                    form(path(-21,10,-7,-7,6,4,20,-9,19,3,6,15,-8,5,-21,21),mix(weave,PAPER,55),0)
                    line(contrast,3,9,-21,7,23)
                    repeat(4) { line(contrast,2,-16+it*6,-14,-13+it*6,-19) }
                    dot(14,12,3,contrast)
                }
                else -> {
                    line(contrast,6,-17,-22,1,-2,14,-20)
                    line(PAPER,2,-16,-19,1,2,14,-18)
                    dot(2,6,15,INK)
                    dot(2,6,13,contrast)
                    dot(2,6,10,mix(contrast,PAPER,30))
                    val number = when (kit) {
                        ClubKit.FINISH -> "R"
                        ClubKit.FIRST -> "1"
                        ClubKit.FIVE -> "5K"
                        ClubKit.TEN -> "10"
                        ClubKit.FAST -> "<30"
                        ClubKit.HALF -> "21"
                        ClubKit.BRONZE -> "100"
                        ClubKit.SILVER -> "500"
                        else -> "1K"
                    }
                    c.drawText(number,2f,10f,Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign=Paint.Align.CENTER
                        typeface=Typeface.DEFAULT_BOLD
                        color=Color.rgb(40,20,50)
                        textSize=if(number.length>2) 9f else 13f
                    })
                }
            }
        }
    }

    // Rear locks share the portrait pivot. Offset only the free ends of the hair.
    private fun rearHair(style:Int) {
        val tone = if(girl) 0x862c45 else 0x323559
        val sheen = if(girl) 0xf99289 else 0xb5a4ea
        val sway = (sin(phase*2-.85)*(if(idle) 2 else 6)).roundToInt()
        when(style) {
            1 -> {
                form(Path().apply {
                    moveTo(-42f,-62f)
                    cubicTo(-117f,-129f,-86f,-22f+sway,-128f,-38f+sway)
                    cubicTo(-123f,-10f+sway,-91f,-6f+sway,-81f,-33f)
                    quadTo(-74f,-51f,-48f,-33f)
                },tone,3)
                line(sheen,4,-99,-36+sway,-88,-60,-80,-66)
                line(mix(sheen,tone,50),3,-116,-30+sway,-106,-27+sway)
                line(contrast,8,-64,-72,-76,-51)
            }
            2 -> {
                dot(-70,-70,34,INK)
                dot(-70,-70,31,tone)
                form(Path().apply {
                    moveTo(-93f,-61f)
                    cubicTo(-89f,-98f,-58f,-100f,-47f,-70f)
                    quadTo(-75f,-85f,-89f,-50f)
                },mix(tone,sheen,24),2)
                line(sheen,4,-87,-80,-81,-87,-75,-89)
                line(contrast,6,-81,-47,-54,-71)
            }
            3 -> {
                form(Path().apply {
                    moveTo(-38f,-68f)
                    cubicTo(-101f,-65f,-72f,1f,-93f,22f+sway)
                    quadTo(-72f,39f+sway,-44f,29f)
                    lineTo(-29f,-39f)
                },tone,3)
                line(sheen,3,-71,-33,-74,-20)
                line(mix(tone,INK,54),3,-72,23+sway,-67,13,-65,-10)
            }
            4 -> {
                form(Path().apply {
                    moveTo(-45f,-59f)
                    cubicTo(-95f,-86f,-85f,-27f,-100f,-20f)
                    cubicTo(-139f,6f+sway,-109f,28f+sway,-90f,17f+sway)
                    cubicTo(-98f,39f+sway,-62f,43f,-42f,19f)
                },tone,3)
                line(mix(tone,sheen,44),4,-107,8+sway,-107,-1+sway,-89,-17,-79,-39)
                line(sheen,3,-91,-20,-87,-25)
                line(sheen,3,-78,23+sway,-69,19+sway)
            }
        }
    }

    private fun inStride(s:Step):Step {
        val range = when (finish.gait) { 0 -> .55; 1 -> .84; else -> 1.0 }
        if (range==1.0) return s
        fun scale(x:Int,base:Int)=(base+(x-base)*range).roundToInt()
        return Step(scale(s.kx,127),scale(s.ky,313),scale(s.ax,122),scale(s.ay,352),scale(s.tilt,0),
            scale(s.ex,105),s.ey,scale(s.hx,131),scale(s.hy,247))
    }

    private fun racingShoe(front:Boolean) {
        val tone=if(finish.shoe==0) finish.ink else intArrayOf(0,0xff563f,0x7755f9,0x19c6a7,0xf9dc4f)[finish.shoe]
        val color=if(front)tone else mix(tone,INK,28)
        form(path(-16,-4,-7,-8,3,-3,11,-7,26,1,42,4,47,11,44,18,14,23,-17,21),color,3)
        form(path(-16,12,1,15,28,13,46,8,47,14,38,19,17,23,-15,21),PAPER,2)
        line(INK,2,-12,20,7,21)
        line(mix(color,PAPER,70),3,-12,-4,-12,4,-7,7)
        if(finish.shoe%2==0) {
            line(PAPER,4,-5,3,5,10,22,4)
            line(INK,2,3,1,8,4,12,1)
        } else for (i in 0..2) line(PAPER,3,1+i*6,9,6+i*6,2)
        line(INK,2,13,-3,19,0,24,0)
        line(PAPER,2,20,-1,16,2)
        dot(34,7,2,PAPER)
    }

    private fun raceDetails() {
        if (finish.edition>0) {
            val tone=finish.ink
            form(path(110,190,117,185,155,216,153,232,128,213),tone,1)
            line(PAPER,2,113,189,153,221)
            line(mix(tone,INK,45),3,111,209,145,236)
            for(i in 0..3) dot(119+i*7,234,2,tone)
            line(tone,3,104,239,133,244,151,241)
        }
        if(finish.bib.isNotEmpty() && set!=RunningSet.BEACH) local(135,219,-4f) {
            form(path(-20,-13,20,-13,20,13,-20,13),PAPER,2)
            line(0xf85343,4,-17,-9,17,-9)
            for(i in listOf(-17,17)) dot(i,-9,1,INK)
            val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign=Paint.Align.CENTER
                typeface=Typeface.DEFAULT_BOLD
                color=Color.rgb(41,24,42)
                textSize=17f
            }
            c.drawText(finish.bib,0f,9f,label)
        }
    }

    private fun blink(x:Int, y:Int) {
        // Iris anchors are shared with goggles. Keep eyebrows and cheeks visible.
        if (!idle || (frame != 8 && frame != 37) || goggles != RunningGoggles.NONE) return
        local(x, y) {
            val dark = 0x401728
            val far = if (girl) 30 else 35
            val near = if (girl) -3 else -4
            for (dx in listOf(near, far)) {
                val radius = if (dx == near) 14f else if (girl) 7f else 9f
                val lid = RectF(dx-radius, -14f, dx+radius, 12f)
                brush(PEACH)
                pen.shader = LinearGradient(lid.left,lid.top,lid.left,lid.bottom,0xfffcaf71.toInt(),
                    0xffffc987.toInt(),Shader.TileMode.CLAMP)
                c.drawRoundRect(lid, radius*.65f, 7f, pen)
                brush(dark, 3)
                c.drawPath(Path().apply {
                    moveTo(dx-radius*.8f,1f)
                    quadTo(dx.toFloat(),8f,dx+radius*.75f,1f)
                },pen)
            }
        }
    }

    private fun reaction(x:Int,y:Int) {
        blink(x,y)
        when(finish.mood) {
            1 -> { dot(x-12,y+14,4,0xff937e); dot(x-15,y+13,2,PAPER) }
            2 -> { form(path(x-40,y-10,x-45,y+2,x-42,y+6,x-36,y+6,x-35,y+1),0x87e8ff,1);dot(x-39,y+2,2,PAPER) }
            3,4 -> {
                line(0xff8a75,3,x-16,y+10,x-5,y+13)
                val px=x-13
                line(PAPER,3,px-4,y-7,px+4,y-7)
                line(PAPER,3,px,y-12,px,y-2)
                if(finish.mood==4) {
                    val star=0xffcc45
                    form(path(187,46,193,58,206,61,193,68,191,80,184,69,171,66,183,59),star,2)
                    dot(189,62,3,PAPER)
                }
            }
        }
    }

}
