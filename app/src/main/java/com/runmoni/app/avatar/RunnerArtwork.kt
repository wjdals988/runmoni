package com.runmoni.app.avatar

import android.content.res.AssetManager
import android.graphics.*
import com.runmoni.app.domain.*
import kotlin.math.*

/** Atlas coordinates are measured from the near eye, so eyewear stays put across cuts. */
internal class RunnerArtwork(private val assets: AssetManager) {
    private fun atlas(name: String) = assets.open("avatars/sd-runner/$name.png").use {
        requireNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inSampleSize = 2
            inScaled = false
        }))
    }
    private val original by lazy { atlas("heads") }
    private val indigo by lazy { atlas("indigo") }
    private val chestnut by lazy { atlas("chestnut") }

    fun draw(style: AvatarStyle, frame: Int): Bitmap {
        val girl = style.gender == AvatarGender.FEMALE
        val hair = style.hair.takeIf { it in 1..6 } ?: 0
        val sheet = if (hair == 0) original else if (girl) chestnut else indigo
        val head = if (girl) female[hair] else male[hair]
        val src = if (hair == 0) {
            if (girl) Rect(414, 50, sheet.width, 382) else Rect(30, 50, 409, 382)
        } else {
            val x = (hair - 1) % 3 * 256
            val y = (hair - 1) / 3 * 256
            // The high ponytail crosses the nominal cell boundary by four sampled pixels.
            val left = if (girl && hair == 3) 522 else x
            val right = if (girl && hair == 2) 522 else x + 256
            Rect(left, y, right, y + 256)
        }
        val costume = style.costume.takeIf { AvatarArtwork.itemReady("costume", it, style.gender) } ?: 0
        val covered = AvatarCatalogue.coveredSlots(costume)
        fun id(slot: String) = style.variantFor(slot).takeIf {
            slot !in covered && AvatarArtwork.itemReady(slot, it, style.gender)
        } ?: 0
        val dressed = AvatarStyle(gender = style.gender, top = id("top"), bottom = id("bottom"),
            costume = costume, shoes = id("shoes"), headwear = id("headwear"), face = id("face"),
            ear = id("ear"), eyewear = id("eyewear"), wrist = id("wrist"), waist = id("waist"),
            hydration = id("hydration"), socks = id("socks"), runningKitColors = style.runningKitColors.normalized())
        val result = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
        RunnerPose(Canvas(result), dressed, frame).paint(sheet, src, head)
        return result
    }

    data class Head(val x: Int, val y: Int, val scale: Float, val ear: Int, val offset: Int = 0)
    private companion object {
        val male = listOf(Head(497,557,.284f,303), Head(290,336,.46f,175), Head(849,336,.43f,738),
            Head(1310,336,.46f,1186), Head(291,810,.46f,175), Head(813,810,.46f,697), Head(1310,810,.46f,1194))
        val female = listOf(Head(1463,559,.264f,1270,16), Head(292,326,.46f,182), Head(866,326,.42f,762),
            Head(1320,326,.46f,1200), Head(296,810,.46f,180), Head(813,810,.46f,700), Head(1320,810,.46f,1203))
    }
}

private const val INK = 0x40182f
private const val PAPER = 0xfff6ef
private const val PEACH = 0xffc38d
private const val ROSE = 0xec756e
private const val NIGHT = 0x35436b
private const val MINT = 0x34cabc
private const val RED = 0xff6369
private const val GOLD = 0xffc152
private const val BLUE = 0x4889e6
private const val PURPLE = 0x9876ce
private const val PINE = 0x288474

private class RunnerPose(val c: Canvas, val s: AvatarStyle, val frame: Int) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val girl = s.gender == AvatarGender.FEMALE
    private val kit = s.runningKitColors
    private val set = s.costume
    private val bob = bounce[frame]
    private val phase = 2.0 * PI * frame / Stride.COUNT
    // The near hip leads the shoulder during flight. Pitch peaks at loading,
    // while the head follows the shoulders with less travel and a small lag.
    private val drive = cos(phase - .18).toFloat()
    private val pitch = torsoPitch(phase)
    private val hipShift = (3.5f*drive).roundToInt()
    private val suit = intArrayOf(0,0xc62c43,0,0,0xb97448,GOLD,0x4960ad,PINE,0x34324f)[set]
    private val top = fabric(kit.top, intArrayOf(if (girl) MINT else RED,MINT,BLUE,GOLD,0,0,PURPLE,RED,BLUE,0xe6903f,MINT,NIGHT,PINE)[s.top])
    private val bottom = fabric(kit.bottom, intArrayOf(NIGHT,0x302944,PINE,RED,0,0,0x8364a4,0x294c6a,0x34635b,0x354885,0x29263d,0x546043)[s.bottom])
    private val shoe = fabric(kit.shoes, intArrayOf(if (girl) RED else MINT,RED,BLUE,GOLD,PURPLE,BLUE,0xd88c42,RED,0xe85a93,NIGHT,PINE)[s.shoes])
    private fun fabric(tint: Int, base: Int) = when {
        suit != 0 -> suit
        tint > 0 -> GarmentPalette.shade(tint, 151)
        else -> base
    }
    private fun accent(id: Int) = intArrayOf(PAPER,MINT,RED,BLUE,GOLD,PURPLE,PINE,0x31daca,0x364268,0xe39e44)[id]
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
    private fun panel(x: Int, y: Int, w: Int, h: Int, color: Int, radius: Int = 4) {
        brush(color)
        c.drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),radius.toFloat(),radius.toFloat(),pen)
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
        val restPitch = torsoPitch(0.0)
        // Original frame-zero alignment, independent of stride phase.
        private const val portraitAngle = -.42
        val headX = (1.5*sin(portraitAngle)).toFloat()
        val headY = (4.1-4.1*cos(portraitAngle)).toFloat()
        val headTilt = (.95*sin(portraitAngle)).toFloat()
        val cycle = arrayOf(
            Step(163,298,192,343,-34,68,223,70,253),
            Step(156,313,162,353,-10,73,237,94,259),
            Step(137,318,115,353,0,93,249,125,251),
            Step(111,321,72,340,28,122,248,155,230),
            Step(91,323,49,316,75,149,239,180,212),
            Step(108,323,58,296,92,144,242,172,214),
            Step(142,313,92,303,74,106,247,139,234),
            Step(166,291,142,333,26,76,234,96,256)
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
    fun paint(sheet: Bitmap, src: Rect, head: RunnerArtwork.Head) {
        val near = poses[frame]
        val far = poses[(frame+Stride.COUNT/2)%Stride.COUNT]
        leg(far,false)
        upperBody { arm(far,false) }
        leg(near,true)
        upperBody {
            local(0,bob) { torso() }
            arm(near,true)
        }
        // Apply the torso's motion relative to the approved still. The chin
        // follows the same pivot and vertical displacement as the collar.
        local(0, bob) {
            c.rotate(pitch - restPitch, 114f, 270f)
            // Stabilize the gaze around the chin without translating it.
            c.rotate((restPitch - pitch) * .8f, 135f, 186f)
            c.translate(-7f, if (girl) 7f else 0f)
            // Keep hair, hats, eyewear and facial details on one transform.
            c.translate(headX, headY)
            c.rotate(headTilt, 132f, 184f)
            c.scale(.94f,.94f,132f,112f)
            val offset = head.offset
            val left = 150f + offset + (src.left*2-head.x)*head.scale
            val upper = 145f + (src.top*2-head.y)*head.scale
            c.drawBitmap(sheet,src,RectF(left,upper,left+src.width()*2*head.scale,upper+src.height()*2*head.scale),
                Paint(Paint.FILTER_BITMAP_FLAG))
            local(offset,0) { face(150+((head.ear-head.x)*head.scale).roundToInt()) }
            hat()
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

    private fun leg(p: Step, front: Boolean) {
        val hip = 114 + if (front) hipShift else -hipShift
        val y = 281 + bob
        val tight = s.bottom == 1 || s.bottom == 10 || set in listOf(1,4,5,8)
        val shade = if (front) PEACH else 0xf59a78
        val color = if (front) bottom else mix(bottom,INK,30)
        val leg = if (tight) color else shade
        val dx = p.ax-p.kx
        val dy = p.ay-p.ky
        val lower = Math.toDegrees(atan2(-dx.toDouble(),dy.toDouble())).toFloat()
        val length = hypot(dx.toDouble(),dy.toDouble()).roundToInt()
        val contour = taper(hip,y,p.kx,p.ky,21f,16f)
        contour.op(taper(p.kx,p.ky,p.ax,p.ay,16f,10f),Path.Op.UNION)
        form(contour,leg,3,if (tight) mix(leg,INK,40) else ROSE)
        local(p.kx,p.ky,lower) {
            if (front) {
                brush(mix(leg,PAPER,42),3)
                c.drawPath(Path().apply {
                    moveTo(3f,-10f)
                    quadTo(10f,-8f,9f,5f)
                },pen)
            }
            val sock = when(s.socks) { 2,6 -> length-8; 1,4,5,7 -> 26; else -> 10 }
            val edge = length-sock
            if (s.socks > 0) {
                line(if (s.socks==6) NIGHT else PAPER,22,0,edge+7,0,length)
                line(accent(s.socks),4,-10,edge,10,edge)
                if (s.socks==5) line(RED,3,-10,edge+6,10,edge+6)
                if (s.socks==4 || s.socks==7) for (i in -1..1) line(0xabb7c6,2,i*6,edge+5,i*6,edge+12)
            }
        }
        val angle = Math.toDegrees(atan2((p.ky-y).toDouble(),(p.kx-hip).toDouble())).toFloat()
        local(hip,y,angle) {
            val end = if (!front && !tight && s.bottom == 0) 25 else when(s.bottom) { 7,11 -> 42; 5,9 -> 23; else -> 32 }
            form(Path().apply {
                moveTo(-10f,-26f)
                quadTo(8f,-29f,end.toFloat(),-21f)
                quadTo(end-7f,0f,end.toFloat(),20f)
                cubicTo(-10f,31f,-24f,25f,-25f,5f)
                quadTo(-26f,-16f,-10f,-26f)
            },color,3)
            brush(mix(color,PAPER,if (front) 78 else 26),4)
            c.drawPath(Path().apply {
                moveTo(end-3f,-20f)
                quadTo(end-10f,0f,end-3f,19f)
            },pen)
            if (front) {
                brush(PAPER,3)
                c.drawPath(Path().apply {
                    moveTo(-16f,-5f)
                    quadTo(-12f,13f,end-7f,6f)
                },pen)
                if (s.bottom==11) panel(4,-13,21,15,mix(color,INK,36))
                if (s.bottom==6) for (i in 0..3) dot(5*i,-7,1,PAPER)
                if (s.bottom==8 || s.bottom==10) line(MINT,3,0,-8,end-4,-10)
                if (s.bottom==9) line(RED,4,end-6,6,end-10,15)
            }
        }
        local(p.ax,p.ay,p.tilt.toFloat()) { sneaker(front) }
    }

    private fun sneaker(front: Boolean) {
        val color = if (front) shoe else mix(shoe,INK,24)
        form(Path().apply {
            moveTo(-14f,-7f);quadTo(-5f,1f,10f,-9f);lineTo(23f,-4f)
            cubicTo(36f,-7f,44f,1f,44f,10f);quadTo(43f,23f,19f,23f)
            lineTo(-13f,21f);quadTo(-22f,19f,-14f,-7f)
        },color)
        form(path(-16,11,5,13,25,11,40,6,44,9,39,17,25,22,-12,21,-17,18),PAPER,0,0xb8a4b8)
        line(0xfffaf0,4,-14,12,13,14,29,11,39,7)
        form(path(-13,1,-7,6,5,9,4,12,-12,10),mix(color,NIGHT,34),0)
        line(mix(color,PAPER,65),3,-12,-4,-9,0)
        if (s.shoes==1) {
            line(INK,5,-12,4,-5,7,9,4)
            line(PAPER,2,-12,3,-5,6,9,3)
            line(GOLD,4,-14,-7,-17,-11)
        }
        line(PAPER,3,7,-6,1,3)
        line(PAPER,3,13,-4,8,5)
        line(PAPER,3,19,-3,15,4)
        line(mix(color,PAPER,60),3,29,0,34,1)
        line(0x887994,2,8,19,29,17,38,13)
        if (s.shoes >= 4) {
            line(INK,3,-12,1,-6,7,1,6)
            line(accent(s.shoes-3),3,14,7,21,2,26,6,33,3)
            if (s.shoes==6 || s.shoes==10) for(i in 0..4) line(INK,3, i*9-11,21,i*9-8,21)
            if (s.shoes==8 || s.shoes==9) line(PAPER,4,-13,17,15,18,32,14)
        }
    }

    private fun arm(p: Step, front: Boolean) {
        val swing = if (front) -drive else drive
        val sx = (if (front) 112 else 158) + (4f*swing).roundToInt()
        val sy = 212+bob-(2f*swing).roundToInt()
        val ex = p.ex + if(front) 0 else 23
        val ey = p.ey+bob
        val hx = p.hx + if(front) 0 else 22
        val hy = p.hy+bob
        val long = s.top in listOf(2,3,8,9,11) || set in listOf(1,4,5,8)
        val sleeved = long || s.top in listOf(1,6,7,12) || set in 6..7
        val fabric = if (front) top else mix(top,INK,22)
        val skin = if (front) PEACH else 0xffab7c
        val arm = if (long) fabric else skin
        val dark = if (long) mix(arm,INK,32) else ROSE
        val contour = taper(sx,sy,ex,ey,16f,12.5f)
        contour.op(taper(ex,ey,hx,hy,12.5f,9f),Path.Op.UNION)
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
            transform(Matrix().apply { setRotate(wristAngle) })
            offset(hx.toFloat(),hy.toFloat())
        }
        if (!long) contour.op(fist,Path.Op.UNION)
        form(contour,arm,3,dark)
        if (long) form(fist,skin,3,ROSE)
        if (sleeved) {
            val mx = (sx*2+ex*3)/5
            val my = (sy*2+ey*3)/5
            line(mix(fabric,INK,38),36,sx,sy,mx,my)
            line(fabric,32,sx,sy-1,mx,my-1)
            line(mix(fabric,PAPER,38),4,sx-4,sy-12,mx-2,my-12)
            if (s.top == 7 || s.top == 11) line(PAPER,4,sx,sy-7,mx,my-7)
        } else if (front) {
            brush(mix(arm,PAPER,58),4)
            c.drawPath(Path().apply {
                moveTo(sx+2f,sy-10f)
                quadTo(sx-6f,sy-12f,(ex+sx)*.5f,(ey+sy)*.5f-7f)
            },pen)
        }
        local(hx,hy,wristAngle) {
            line(0xd86563,2,14,-5,8,-6,2,-2,3,2,9,1,14,3)
            line(0xd86563,2,5,2,5,6,11,7)
            line(0xd86563,2,-12,-5,-6,2,-1,0,-3,-6,-8,-10)
            line(0xffdeab,3,-10,-5,-7,-2)
            line(0xffebcc,3,0,-12,4,-12)
            dot(9,-10,1,PAPER)
        }
        if (front && s.wrist>0) {
            val wx = (hx*2+ex)/3
            val wy = (hy*2+ey)/3
            dot(wx,wy,12,INK)
            dot(wx,wy,9,accent(s.wrist))
            if (s.wrist==5) panel(wx-6,wy-9,12,18,INK)
            else dot(wx,wy,6,NIGHT)
            line(PAPER,2,wx-3,wy+1,wx,wy-2,wx+3,wy)
        }
    }

    private fun torso() {
        form(path(127,174,154,176,154,216,124,212),PEACH,3,ROSE)
        form(Path().apply {
            moveTo(99f,261f);quadTo(111f,239f,98f,212f)
            quadTo(105f,191f,128f,193f);quadTo(148f,224f,158f,195f)
            if (girl) {
                cubicTo(174f,204f,187f,225f,173f,240f)
                quadTo(161f,252f,154f,268f)
            } else {
                cubicTo(184f,209f,172f,246f,154f,268f)
            }
            quadTo(120f,269f,99f,261f)
        },top)
        line(PAPER,3,128,196,137,206,146,210,153,207,158,200)
        form(path(103,245,114,247,127,256,151,261,147,266,115,262,101,258),
            mix(top,INK,15),0,mix(top,INK,38))
        line(mix(top,INK,29),3,105,247,120,258,139,262)
        line(mix(top,PAPER,30),3,108,254,115,258)
        brush(mix(top,INK,19),3)
        c.drawPath(Path().apply {
            moveTo(136f,242f)
            if (girl) quadTo(156f,251f,172f,234f)
            else quadTo(154f,249f,165f,239f)
        },pen)
        brush(mix(top,PAPER,42),4)
        c.drawPath(Path().apply {
            moveTo(157f,216f)
            quadTo(163f,216f,if (girl) 168f else 163f,223f)
        },pen)
        if (s.top==0 || s.top==10) {
            brush(PAPER,4)
            c.drawPath(Path().apply {
                moveTo(119f,194f)
                cubicTo(144f,210f,129f,239f,105f,232f)
            },pen)
        }
        if (s.top==6 || s.top==12) for (i in 0..3) for (j in 0..2) dot(133+i*6,228+j*5,1,PAPER)
        if (s.top in listOf(3,8,9,11) || set in 6..8) {
            line(NIGHT,4,149,211,if(s.top==8) 144 else 138,if(s.top==8) 236 else 264)
            line(PAPER,2,150,211,146,230)
            line(PAPER,4,155,231,165,228)
        }
        if (s.top==7 || s.top==10 || set==6) {
            panel(127,222,31,18,PAPER)
            line(INK,3,133,227,139,227,134,236)
            line(INK,3,144,227,151,227,146,236)
        }
        if (set==1) {
            line(PAPER,7,145,209,137,263)
            line(PAPER,8,102,259,154,266)
            for(i in 0..2) dot(140-i*2,221+i*14,3,INK)
        }
        if (set==4 || set==5) {
            dot(139,237,21,mix(top,PAPER,67))
            dot(137,235,8,top)
        }
        if (s.hydration>0 || set==7) {
            val v = s.hydration
            val trim = accent(v)
            form(path(105,202,121,196,137,217,134,247,103,242,100,224),NIGHT,2)
            form(path(161,203,170,212,169,240,153,247,155,219),NIGHT,2)
            line(trim,4,118,202,129,218,126,242)
            line(trim,4,161,212,160,238)
            line(INK,5,132,223,156,226)
            panel(141,222,7,6,trim)
            if (v!=6) for(x in listOf(118,158)) {
                panel(x-6,220,13,22,trim)
                panel(x-3,215,7,6,PAPER)
                line(PAPER,2,x-3,224,x-3,234)
            }
        }
        if (s.waist>0 || set==1) {
            val v = s.waist
            line(INK,14,101,254,151,261)
            panel(115,248,30,18,accent(v))
            line(NIGHT,3,119,254,141,255)
            if (v==5 || v==7) panel(101,246,12,17,accent(v))
            if (v==6) panel(142,239,11,24,PAPER)
        }
    }

    private fun face(ear: Int) {
        val cheek = 0xffc38b
        when (s.face) {
            1 -> {
                panel(154,166,37,13,cheek)
                form(path(158,168,188,168,180,179,171,180,163,176),0x942745,1)
                line(PAPER,4,162,170,183,170)
                line(RED,3,169,177,178,177)
            }
            2 -> {
                line(INK,5,135,121,159,130)
                line(INK,5,185,130,202,121)
            }
            3 -> {
                panel(180,129,22,32,cheek,10)
                line(INK,4,181,145,190,140,201,145)
            }
            4 -> line(PAPER,5,128,164,143,167)
            5 -> for (i in 0..2) line(accent(i+1),3,128+i*5,162,131+i*5,168)
            6 -> panel(125,160,19,8,NIGHT)
        }
        if (s.eyewear > 0) {
            val v = s.eyewear
            val color = accent(v)
            val low = if (v==7) 20 else 29
            line(INK,5,ear,150,129,139,204,139)
            if (v==4) panel(129,131,79,low+3,INK)
            for (x in listOf(129,181)) {
                val w = if(x==129) 41 else 28
                panel(x-3,129,w+5,low+6,INK,10)
                panel(x,132,w,low,color,8)
                panel(x+2,135,w-4,low-6,mix(color,NIGHT,52),7)
                line(PAPER,3,x+6,143,x+13,136)
                if (v==6) line(MINT,2,x+9,147,x+19,137)
            }
        }
        if (s.variantFor("ear") > 0) {
            val v = s.variantFor("ear")
            if (v==3 || v==6) line(INK,9,ear-10,154,ear-16,111,ear+2,73,ear+25,61)
            if (v==1 || v==4) line(INK,6,ear+18,165,ear,151,ear-10,157)
            dot(ear,161,if(v==3 || v==6) 17 else 11,INK)
            dot(ear,161,if(v==3 || v==6) 13 else 8,accent(v))
            dot(ear-2,159,3,PAPER)
        }
    }

    private fun hat() {
        val v = s.variantFor("headwear")
        if (set==1) {
            form(path(64,93,87,51,157,24,201,58,218,93),suit)
            line(PAPER,16,66,91,147,78,211,90)
            dot(158,28,14,PAPER)
        } else if (set==4 || set==5) {
            for(x in listOf(78,196)) {
                dot(x,60,24,INK)
                dot(x,60,20,suit)
                dot(x,60,12,mix(suit,INK,38))
            }
            line(INK,22,63,107,90,75,147,58,193,70,216,105)
            line(suit,16,63,107,90,75,147,58,193,70,216,105)
        } else if (v>0) {
            val color = accent(v)
            val cap = v==1 || v==4 || v==8
            val band = v==3 || v==6 || v==9
            if (cap) {
                form(Path().apply {
                    moveTo(51f,105f);cubicTo(46f,3f,201f,-4f,211f,97f)
                    quadTo(140f,88f,51f,105f)
                },color)
                line(mix(color,INK,30),3,122,31,146,50,155,87)
                dot(124,28,6,INK)
            }
            line(INK,22,61,106,133,96,204,101)
            line(color,16,61,106,133,96,204,101)
            if (!band) {
                form(path(105,98,158,85,219,88,244,101,184,101,139,106),color,3)
                line(PAPER,3,149,102,208,96,236,100)
            }
            if (cap) {
                line(mix(color,PAPER,42),4,77,56,86,48,99,43)
                line(mix(color,INK,32),2,94,94,94,85,102,63)
                if(v==4 || v==8) for (i in 0..4) for (j in 0..2)
                    dot(73+i*4,71+j*5,1,mix(color,INK,50))
            }
            if (v>=4) for(i in 0..4) dot(75+i*5,104-i,1,PAPER)
            line(PAPER,4,167,if(cap) 65 else 96,178,if(cap) 60 else 92)
        }
    }
}
