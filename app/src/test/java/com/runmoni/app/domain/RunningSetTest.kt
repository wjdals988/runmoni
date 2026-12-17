package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RunningSetTest {
    @Test fun headwearWorksWithEverySetAndLens() {
        for (gender in AvatarGender.entries) for (kit in RunningSet.entries)
            for (lens in RunningGoggles.entries) for (hat in RunningHeadwear.entries) {
                val initial = AvatarStyle(gender = gender, costume = kit.costume, eyewear = lens.id)
                val dressed = initial.withSelectedItem("headwear", hat.id)
                assertEquals(hat, dressed.runningHeadwear)
                assertEquals(initial.copy(headwear = hat.id), dressed)
                assertEquals(hat, dressed.withSelectedItem("eyewear", 0).runningHeadwear)
                assertEquals(initial.copy(headwear = 0), dressed.withSelectedItem("headwear", 0))
            }
    }

    @Test fun existingLooksResolveWithoutWritingToTheProfile() {
        assertEquals(RunningSet.RACE, AvatarStyle().runningSet)
        assertEquals(RunningSet.NIGHT, AvatarStyle(shoes = 9).runningSet)
        assertEquals(RunningSet.TRAIL, AvatarStyle(hydration = 1).runningSet)
        assertEquals(RunningGoggles.NONE, AvatarStyle(eyewear = 999).goggles)
    }

    @Test fun everySetHasUniqueFreeCatalogEntryAndSprites() {
        val assets = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .map { File(it, "app/src/main/assets/avatars/sets") }.first { it.isDirectory }
        val slot = AvatarCatalogue.slots.single { it.key == "costume" }
        assertEquals((6..24).toList(), RunningSet.entries.map { it.costume }.sorted())
        for (kit in RunningSet.entries) {
            assertEquals(kit.label, slot.variants[kit.costume])
            assertEquals(0, AvatarCatalogue.price(kit.costume))
            val parts = when {
                kit == RunningSet.WEDDING -> listOf("tux", "dress", "lining", "skirt", "tails", "sash", "veil", "flowers", "shoe-m", "shoe-f")
                kit.layered -> listOf("top", "shorts", "shoe")
                else -> listOf("m", "f", "shorts", "shoe")
            }
            for (part in parts) {
                val file = File(assets, "${kit.asset}-$part.png")
                assertTrue(file.name, file.length() > 0)
            }
        }
    }

    @Test fun setsAndEyewearAreIndependentAndPreserveOlderEquipment() {
        val initial = AvatarStyle(hair = 4, hydration = 1, top = 11, runningKitColors = RunningKitColors(1, 2, 3))
        for (kit in RunningSet.entries) for (lens in RunningGoggles.entries) {
            val dressed = initial.withSelectedItem("eyewear", lens.id).withSelectedItem("costume", kit.costume)
            assertEquals(kit, dressed.runningSet)
            assertEquals(lens, dressed.goggles)
            assertEquals(initial.copy(costume = kit.costume), dressed.withSelectedItem("eyewear", 0))
        }
    }
}
