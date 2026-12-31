package com.runmoni.app.avatar

import com.runmoni.app.domain.RunningGoggles
import com.runmoni.app.domain.RunningSet
import com.runmoni.app.domain.RunningHeadwear
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.runmoni.app.domain.AvatarGender
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.withItem
import com.runmoni.app.domain.RunningKitColors
import com.runmoni.app.ui.avatarBitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RunningKitRendererTest {
    @Test fun maleNightGogglesCoverBothEyesThroughTheStride() {
        val renderer = ApprovedAvatarRenderer(context)
        val style = AvatarStyle(gender = AvatarGender.MALE, costume = RunningSet.NIGHT.costume)
        // Locate each iris by its white catchlight on the bare portrait. This
        // follows the head independently of the renderer’s accessory offsets.
        for (frame in 0 until Stride.COUNT step Stride.COUNT / 8) {
            val bare = renderer.renderStride(frame, style)
            val eyes = listOf(132..154, 169..190).map { range ->
                val highlights = mutableListOf<Pair<Int, Int>>()
                for (y in 113..154) for (x in range) {
                    val pixel = bare.getPixel(x, y)
                    if (android.graphics.Color.green(pixel) > 230 &&
                        android.graphics.Color.blue(pixel) > 230 &&
                        android.graphics.Color.red(pixel) > 230 &&
                        // Reject the white of the eye and the transparent portrait margin.
                        listOf(-3, 3).all { offset ->
                            val iris = bare.getPixel(x + offset, y)
                            android.graphics.Color.alpha(iris) == 255 && android.graphics.Color.green(iris) < 115
                        }) highlights.add(x to y)
                }
                // The glint closest to the nose is inside the iris on each side.
                requireNotNull(highlights.minByOrNull { kotlin.math.abs(it.first - 162) }) { "Missing eye at frame $frame" }
            }
            for (goggles in RunningGoggles.entries.drop(1)) {
                val worn = renderer.renderStride(frame, style.copy(eyewear = goggles.id))
                for ((x, y) in eyes) {
                    // Check the outer side of the iris, where a rearward lens exposes it.
                    val uncovered = (x+2..x+5).sumOf { px ->
                        (y+2..y+6).count { py -> worn.getPixel(px, py) == bare.getPixel(px, py) }
                    }
                    assertTrue("$goggles frame $frame at $x,$y exposed $uncovered pixels", uncovered < 3)
                }
            }
        }
    }

    @Test fun beachHemTracksTheNearThighWithoutPaintingTheShin() {
        val renderer = ApprovedAvatarRenderer(context)
        val style = AvatarStyle(gender = AvatarGender.FEMALE, costume = RunningSet.BEACH.costume)
        val forward = renderer.renderStride(0, style)
        val back = renderer.renderStride(Stride.COUNT / 2, style)
        // Both flight poses have identical bounce. The forward thigh uncovers
        // the patch below the waistband that is coral in the opposite pose.
        fun averageGreen(image: Bitmap) = (139..143).flatMap { x ->
            (258..261).map { y -> android.graphics.Color.green(image.getPixel(x,y)) }
        }.average()
        assertTrue(averageGreen(forward) > averageGreen(back) + 30)
        for (y in 310..329) for (x in 175..185) {
            assertNotEquals("Fabric leaked onto the shin", 0xb62b43, forward.getPixel(x,y) and 0xffffff)
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun decode(path: String): Bitmap = context.assets.open(path).use {
        requireNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888
        }))
    }
    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    private fun cell(bitmap: Bitmap, gender: AvatarGender, frame: Int) = IntArray(256 * 384).also {
        bitmap.getPixels(it, 0, 256, frame * 256, gender.spriteRow * 384, 256, 384)
    }

    @Test fun originalColorsKeepEveryDecodedFrameAndGenderCropUnchanged() {
        val sheet = decode(ApprovedAvatarRenderer.ASSET)
        try {
            val renderer = ApprovedAvatarRenderer(context)
            for (gender in AvatarGender.entries) for (frame in 0..7) {
                val original = renderer.render(frame, true, gender)
                assertArrayEquals(cell(sheet, gender, frame), pixels(original))
                assertSame(original, renderer.render(frame, true, gender, RunningKitColors(-1, 99, -3)))
            }
            assertEquals(0, renderer.cachedColorBytes())
        } finally { sheet.recycle() }
    }

    @Test fun actualAndroidArgbProtectsOtherRegionsLocksAndAlphaInEveryFrame() {
        assertTrue(RunningKitArtwork.isAvailable(context))
        val mask = decode("${RunningKitArtwork.DIRECTORY}/fabric-mask.png")
        val protected = decode("${RunningKitArtwork.DIRECTORY}/protected-mask.png")
        val renderer = ApprovedAvatarRenderer(context)
        val choices = listOf(RunningKitColors(top = 3), RunningKitColors(bottom = 4), RunningKitColors(shoes = 5), RunningKitColors(3, 4, 5))
        try {
            for (gender in AvatarGender.entries) for (frame in 0..7) {
                val base = renderer.render(frame, true, gender)
                val source = pixels(base)
                val labels = cell(mask, gender, frame)
                val locks = cell(protected, gender, frame)
                for (colors in choices) {
                    val output = pixels(renderer.render(frame, true, gender, colors))
                    val chosen = intArrayOf(0, colors.top, colors.bottom, colors.shoes)
                    val changed = IntArray(4)
                    for (i in source.indices) {
                        if ((source[i] ushr 24) != (output[i] ushr 24)) fail("Alpha ${gender.name}/$frame/$i")
                        val region = (labels[i] ushr 16) and 255
                        if (labels[i] == 0 || locks[i] != 0 || chosen[region] == 0) {
                            if (source[i] != output[i]) fail("Protected/other ${gender.name}/$frame/$i")
                        } else if (source[i] != output[i]) changed[region]++
                    }
                    for (region in 1..3) if (chosen[region] != 0) assertTrue("Region $region changed", changed[region] > 0)
                    assertArrayEquals("Input bitmap unchanged", source, pixels(base))
                }
            }
        } finally { mask.recycle(); protected.recycle() }
    }

    @Test fun sharedDisplayUsesColorsAndCacheStaysBoundedAcrossSelections() {
        val renderer = ApprovedAvatarRenderer(context)
        for (gender in AvatarGender.entries) {
            val avatar = AvatarStyle(gender = gender, runningKitColors = RunningKitColors(3, 4, 5))
            assertArrayEquals(pixels(renderer.renderForDisplay(7, true, gender, avatar.runningKitColors)),
                pixels(avatarBitmap(context, avatar, 7, true)))
            assertArrayEquals(pixels(renderer.renderForDisplay(0, false, gender)),
                pixels(avatarBitmap(context, avatar.copy(runningKitColors = RunningKitColors()), 7, false)))
        }
        for (top in 1..5) for (bottom in 1..5) renderer.render(0, true, AvatarGender.FEMALE, RunningKitColors(top, bottom, 5))
        assertTrue(renderer.cachedColorBytes() > 0)
        assertTrue(renderer.cachedColorBytes() <= ApprovedAvatarRenderer.COLOR_CACHE_BYTES)
    }

    @Test fun runningSilhouetteStaysConnectedThroughoutTheStride() {
        val renderer = ApprovedAvatarRenderer(context)
        val target = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("outfit")
        val kits = target?.split(",")?.map { RunningSet.valueOf(it) } ?: RunningSet.entries
        for (kit in kits) for (gender in AvatarGender.entries) {
            val seen = mutableSetOf<Int>()
            for (frame in 0 until Stride.COUNT) {
                val image = renderer.renderStride(frame,AvatarStyle(gender=gender,costume=kit.costume))
                val argb = pixels(image)
                assertTrue("Duplicate $kit/$gender/$frame", seen.add(argb.contentHashCode()))
                // Flood from the torso through solid pixels. Ignore the antialiased fringe.
                val solid = BooleanArray(argb.size) { (argb[it] ushr 24) >= 128 }
                val queue = IntArray(argb.size)
                var count = 0
                fun visit(index: Int) {
                    if (solid[index]) {
                        solid[index] = false
                        queue[count++] = index
                    }
                }
                visit(240*256+130)
                var cursor = 0
                while (cursor < count) {
                    val index = queue[cursor++]
                    val x = index%256
                    val y = index/256
                    if (x == 0 || x == 255 || y == 0 || y == 383) fail("Clipped $kit/$gender/$frame at $x,$y")
                    visit(index-256)
                    visit(index+256)
                    visit(index-1)
                    visit(index+1)
                }
                assertTrue("Detached pixels $kit/$gender/$frame: ${solid.count { it }}", solid.count { it } < 8)
            }

        }
    }

    @Test fun headwearSharesTheHeadTransformWithGoggles() {
        val renderer = ApprovedAvatarRenderer(context)
        val sheet = Bitmap.createBitmap(6 * 244, RunningHeadwear.entries.size * 208, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        canvas.drawColor(0xfffbf6ef.toInt())
        val withoutLenses = sheet.copy(Bitmap.Config.ARGB_8888, true)
        val plain = android.graphics.Canvas(withoutLenses)
        val lenses = listOf(0, 1, 7, 4, 5, 8, 9, 10, 11, 12, 13, 14, 15, 9, 10)
        val faces = listOf(RunningSet.NIGHT, RunningSet.RACE, RunningSet.TRAIL)
        for ((i, kit) in faces.withIndex()) for (gender in AvatarGender.entries) {
            val x = (i * 2 + gender.spriteRow) * 244
            val style = AvatarStyle(gender = gender, costume = kit.costume)
            val seen = mutableSetOf<Int>()
            for ((j, hat) in RunningHeadwear.entries.withIndex()) {
                assertTrue(AvatarArtwork.itemReady("headwear", hat.id, gender))
                val dressed = style.copy(headwear = hat.id)
                val bare = renderer.renderStride(0, dressed)
                assertTrue("Duplicate $gender $kit $hat", seen.add(pixels(bare).contentHashCode()))
                val image = renderer.renderStride(0, dressed.copy(eyewear = lenses[j]))
                if (j > 0) assertFalse(image.sameAs(bare))
                val y = j * 208
                val crop = android.graphics.Rect(6, 0, 250, 208)
                val cell = android.graphics.Rect(x, y, x + 244, y + 208)
                canvas.drawBitmap(image, crop, cell, null)
                plain.drawBitmap(bare, crop, cell, null)
            }
        }
        java.io.File(context.cacheDir, "plain.png").outputStream().use {
            assertTrue(withoutLenses.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        withoutLenses.recycle()
        java.io.File(context.cacheDir, "headwear.png").outputStream().use {
            assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        sheet.recycle()
    }

    @Test fun mirrorSeriesOnEveryPortrait() {
        val renderer = ApprovedAvatarRenderer(context)
        val sheet = Bitmap.createBitmap(6 * 184, RunningGoggles.entries.size * 136, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        canvas.drawColor(0xfffaf7f1.toInt())
        val faces = listOf(RunningSet.NIGHT, RunningSet.RACE, RunningSet.TRAIL)
        for ((i, kit) in faces.withIndex()) for (gender in AvatarGender.entries) {
            val x = (i * 2 + gender.spriteRow) * 184
            val style = AvatarStyle(gender = gender, costume = kit.costume)
            val seen = mutableSetOf<Int>()
            for (g in RunningGoggles.entries) {
                val face = renderer.renderStride(0, style.copy(eyewear = g.id))
                val y = g.id * 136
                val rect = android.graphics.Rect(48, 64, 232, 200)
                canvas.drawBitmap(face, rect, android.graphics.Rect(x, y, x + 184, y + 136), null)
                val crop = IntArray(184 * 136)
                face.getPixels(crop, 0, 184, rect.left, rect.top, 184, 136)
                assertTrue("$kit $gender $g", seen.add(crop.contentHashCode()))
            }
        }
        for (g in RunningGoggles.entries.drop(1)) {
            val lens = decode("avatars/sets/goggles-${g.id}.png")
            val alpha = android.graphics.Color.alpha(lens.getPixel(158, 76))
            when (g) {
                RunningGoggles.AIR, RunningGoggles.BRASS, RunningGoggles.FOG, RunningGoggles.ESPRESSO ->
                    assertTrue("$g transparency $alpha", alpha in 100..225)
                else -> assertEquals(255, alpha)
            }
        }
        java.io.File(context.cacheDir, "mirror-series.png").outputStream().use {
            assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        sheet.recycle()
    }

    @Test fun forwardReachCoversTheOriginalArmhole() {
        val renderer = ApprovedAvatarRenderer(context)
        // Probe the back of the shoulder at maximum reach. A connected
        // silhouette alone cannot detect a second rim inside the jersey.
        val lightSleeves = setOf(RunningSet.ICE, RunningSet.SPRING, RunningSet.SUN)
        val tanks = RunningSet.entries.filter { !it.sleeves && it != RunningSet.WEDDING && it != RunningSet.TRAIL }
        for (kit in lightSleeves + tanks) for (gender in AvatarGender.entries) {
            val image = renderer.renderStride(Stride.COUNT/2,AvatarStyle(gender=gender,costume=kit.costume))
            val back = (if (kit in lightSleeves) 88 else 95) + if (gender == AvatarGender.FEMALE) 8 else 0
            for (x in back..back+6) for (y in 195..199) {
                val color = image.getPixel(x,y)
                val covered = android.graphics.Color.alpha(color) >= 240 &&
                    android.graphics.Color.red(color) > 160 && android.graphics.Color.green(color) > 145
                assertTrue("Exposed armhole $kit/$gender at $x,$y", covered)
            }
        }
    }

    /** Overlay fixed sight lines for the eye, shoulder and waistband. Inspect at 1x and 1/4x. */
    @Test fun sixKitsInMotion() {
        val renderer = ApprovedAvatarRenderer(context)
        val kits = listOf(RunningSet.NIGHT,RunningSet.TRAIL,RunningSet.WEDDING,
            RunningSet.PACE,RunningSet.BEACH,RunningSet.RAIN)
        val dir = java.io.File(context.cacheDir, "stride-review").apply { mkdirs() }
        val sheet = Bitmap.createBitmap(256*6,384*2,Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        val guide = android.graphics.Paint().apply { color = 0x704099bd; strokeWidth = 1f }
        val pixels = IntArray(256*384)
        for (frame in 0 until Stride.COUNT) {
            canvas.drawColor(0xfff7f3ef.toInt())
            for ((column, kit) in kits.withIndex()) for (gender in AvatarGender.entries) {
                val style = AvatarStyle(gender = gender,costume = kit.costume,eyewear = 1)
                val image = renderer.renderStride(frame,style)
                image.getPixels(pixels,0,256,0,0,256,384)
                for (level in listOf(119,182,240)) {
                    assertTrue("$kit $gender frame $frame at $level", (65..211).any { pixels[level*256+it] ushr 24 > 160 })
                    val y = level+384f*gender.spriteRow
                    canvas.drawLine(column*256f,y,column*256f+256f,y,guide)
                }
                canvas.drawBitmap(image,column*256f,gender.spriteRow*384f,null)
            }
            java.io.File(dir,"$frame.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }

    @Test fun jointContactSheets() {
        val renderer = ApprovedAvatarRenderer(context)
        val dir = java.io.File(context.cacheDir, "joints").apply { mkdirs() }
        val sheet = Bitmap.createBitmap(256 * 4,384 * 2,Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        for (kit in RunningSet.entries) {
            canvas.drawColor(0xfff7f3ef.toInt())
            for (gender in AvatarGender.entries) {
                val style = AvatarStyle(gender = gender, costume = kit.costume)
                for (i in 0..3) {
                    val image = renderer.renderStride(i * Stride.COUNT / 4, style)
                    canvas.drawBitmap(image,i * 256f,gender.spriteRow * 384f,null)
                }
            }
            java.io.File(dir,"${kit.name}.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }

    @Test fun weddingPreview() {
        val renderer = ApprovedAvatarRenderer(context)
        val sheet = Bitmap.createBitmap(256 * 5, 384 * 2, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        canvas.drawColor(0xffffefed.toInt())
        for (gender in AvatarGender.entries) {
            val style = AvatarStyle(gender = gender, costume = RunningSet.WEDDING.costume)
            for (i in 0..4) {
                val look = if (i == 4) style.copy(headwear = 1, eyewear = 1) else style
                val image = renderer.renderStride(i % 4 * Stride.COUNT / 4, look)
                assertFalse(pixels(image).contentEquals(pixels(renderer.renderStride(i % 4 * Stride.COUNT / 4, look.copy(costume = 6)))))
                canvas.drawBitmap(image, i * 256f, gender.spriteRow * 384f, null)
            }
        }
        java.io.File(context.cacheDir,"wedding.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG,100,it) }
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("movie") == "yes") {
            val dir = java.io.File(context.cacheDir,"wedding").apply { mkdirs() }
            val pair = Bitmap.createBitmap(512,384,Bitmap.Config.ARGB_8888)
            val output = android.graphics.Canvas(pair)
            for (i in 0 until Stride.COUNT) {
                output.drawColor(0xffffefed.toInt())
                for (gender in AvatarGender.entries) {
                    val style = AvatarStyle(gender = gender, costume = RunningSet.WEDDING.costume)
                    output.drawBitmap(renderer.renderStride(i,style),gender.spriteRow * 256f,0f,null)
                }
                java.io.File(dir,"$i.jpg").outputStream().use { pair.compress(Bitmap.CompressFormat.JPEG,98,it) }
            }
        }
    }

    @Test fun wardrobeOptionsAreDistinctOnNewBodies() {
        val renderer = ApprovedAvatarRenderer(context)
        val sheet = Bitmap.createBitmap(256 * 6,384 * 2 * ((RunningSet.entries.size + 5) / 6),Bitmap.Config.ARGB_8888)
        val rows = (RunningGoggles.entries.size + 3) / 4
        val glasses = Bitmap.createBitmap(4*174, 3*rows*124, Bitmap.Config.ARGB_8888)
        val seen = mutableSetOf<Int>()
        for (gender in AvatarGender.entries) {
            RunningSet.entries.forEachIndexed { i, kit ->
                val base = AvatarStyle(gender = gender, costume = kit.costume)
                val image = renderer.renderForDisplay(0,false,base)
                for (g in if (i < 3) RunningGoggles.entries else listOf(RunningGoggles.NONE)) {
                    assertTrue(AvatarArtwork.itemReady("eyewear",g.id,gender))
                    val dressed = renderer.renderStride(0,base.copy(eyewear = g.id))
                    assertTrue(seen.add(pixels(dressed).contentHashCode()))
                    if (i < 3 && i % 2 == gender.spriteRow) {
                        android.graphics.Canvas(glasses).drawBitmap(dressed,android.graphics.Rect(65,72,239,196),
                            android.graphics.Rect(g.id%4*174,(rows*i+g.id/4)*124,g.id%4*174+174,(rows*i+g.id/4+1)*124),null)
                    }
                }
                assertArrayEquals(pixels(image),pixels(renderer.renderForDisplay(0,false,
                    base.copy(hair = 3, top = 12))))
                sheet.setPixels(pixels(image),0,256,i%6*256,(i/6*2+gender.spriteRow)*384,256,384)
            }
        }
        val dir = java.io.File(context.cacheDir,"design-review").apply { mkdirs() }
        java.io.File(dir,"goggles.png").outputStream().use { assertTrue(glasses.compress(Bitmap.CompressFormat.PNG,100,it)) }
        glasses.recycle()
        java.io.File(dir,"new-wardrobe.png").outputStream().use { assertTrue(sheet.compress(Bitmap.CompressFormat.PNG,100,it)) }
        sheet.recycle()
    }

    @Test fun casualSdCoversBothIdentitiesAndKeepsRawCellsAndEquipmentIntact() {
        val renderer = ApprovedAvatarRenderer(context)
        val sheet = Bitmap.createBitmap(256 * 4, 384 * 4, Bitmap.Config.ARGB_8888)
        val missing = mutableListOf<String>()
        for (gender in AvatarGender.entries) for (frame in 0..7) {
            val style = AvatarStyle(gender = gender)
            val raw = renderer.render(frame, true, style)
            val before = pixels(raw)
            val face = renderer.renderForDisplay(frame, true, style)
            val displayed = pixels(face)
            if ((90..170).any { y -> displayed[y*256] != 0 || displayed[y*256+255] != 0 })
                missing.add("clipped head $gender/$frame")
            // Each new portrait has a dark iris with a bright catchlight and warm hatch marks on the cheek.
            val x = if (gender == AvatarGender.MALE) 135 else 148
            val y = 137 + intArrayOf(0,5,10,4)[frame % 4]
            val iris = (-13..13).flatMap { dy -> (-13..9).map { dx -> displayed[(y + dy) * 256 + x + dx] } }
            if (iris.none { android.graphics.Color.red(it) < 100 } || iris.none { android.graphics.Color.blue(it) > 215 })
                missing.add("iris $gender/$frame")
            if ((13..24).none { dy -> (-27..-5).any { dx ->
                val color = displayed[(y+dy)*256+x+dx]
                android.graphics.Color.red(color) > 210 && android.graphics.Color.green(color) < 150
            } }) missing.add("blush $gender/$frame")
            if (gender == AvatarGender.FEMALE) {
                assertTrue("Top padding $gender/$frame", displayed.take(256 * ApprovedAvatarRenderer.FEMALE_DISPLAY_PADDING).all { it == 0 })
            }
            val kit = style.copy(costume = 8)
            val equipped = pixels(renderer.renderForDisplay(frame, true, kit))
            assertFalse(displayed.contentEquals(equipped))
            assertArrayEquals(before, pixels(raw))
            sheet.setPixels(if (frame < 4) displayed else equipped, 0, 256, frame % 4 * 256,
                (gender.spriteRow * 2 + frame / 4) * 384, 256, 384)
        }
        val dir = java.io.File(context.cacheDir, "design-review").apply { mkdirs() }
        java.io.File(dir, "casual-sd.png").outputStream().use { assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        sheet.recycle()
        assertTrue("Missing SD features $missing", missing.isEmpty())
    }
}
