package com.runmoni.app.data

import com.runmoni.app.domain.AvatarCatalogue
import com.runmoni.app.domain.AvatarGender
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunningKitColors
import com.runmoni.app.domain.RunningSet
import com.runmoni.app.domain.StudioCollection
import com.runmoni.app.domain.variantFor
import com.runmoni.app.domain.withItem
import org.junit.Assert.*
import org.junit.Test

/** Firestore-shaped maps only. No SDK client, identity, recorder or public writes. */
class RunnerPresenceAvatarTest {
    private val appended = linkedMapOf("hair" to 4..6, "headwear" to 4..6, "face" to 4..6,
        "top" to 7..9, "bottom" to 6..8, "costume" to 6..8, "socks" to 5..7, "shoes" to 5..7,
        "ear" to 4..6, "eyewear" to 4..6, "wrist" to 4..6, "waist" to 4..6, "hydration" to 4..6)

    private fun wireAvatar(): Map<String, Any> = buildMap {
        AvatarCatalogue.slots.forEach { put(it.key, 0L) }
        put("gender", "female")
        put("colors", mapOf("top" to 1L, "bottom" to 2L, "shoes" to 3L))
    }

    @Test fun everyCatalogueIdIncluding39AppendedItemsDecodesWithoutChangingItsSlot() {
        assertEquals(167, AvatarCatalogue.slots.sumOf { it.variants.size })
        assertEquals(AvatarCatalogue.slots.map { it.key }, appended.keys.toList())
        assertEquals(39, appended.values.sumOf { it.count() })
        appended.forEach { (slot, ids) ->
            assertEquals(3, ids.count())
            assertEquals(ids.last + 1 + StudioCollection.inSlot(slot).size + (when (slot) { "costume" -> 34; "headwear" -> 10; "eyewear" -> 8; else -> 0 }),
                AvatarCatalogue.slots.first { it.key == slot }.variants.size)
        }
        for (slot in AvatarCatalogue.slots) for (id in slot.variants.indices) {
            val decoded = RunnerPresenceRepository.decodeAvatar(wireAvatar() + (slot.key to id.toLong()))
            assertNotNull("${slot.key}:$id", decoded)
            for (other in AvatarCatalogue.slots)
                assertEquals("${slot.key}:$id changed ${other.key}", if (other.key == slot.key) id else 0,
                    decoded!!.variantFor(other.key))
        }
    }

    @Test fun clubAccessoriesStayWithinPublicMapLimits() {
        for (hat in 10..19) for (lens in 8..15) {
            val avatar = AvatarStyle(costume = 42, headwear = hat, eyewear = lens)
            val wire = RunnerPresenceRepository.publicAvatar(avatar)
            assertTrue(wire["headwear"] as Int in 1..6)
            assertTrue(wire["eyewear"] as Int in 1..6)
            assertTrue(wire["costume"] as Int in 6..8)
        }
    }

    @Test fun newSetsKeepPublicMarkersReadableByEarlierApps() {
        for (kit in RunningSet.entries) {
            val profile = AvatarStyle(costume = kit.costume, eyewear = 7)
            val wire = RunnerPresenceRepository.publicAvatar(profile)
            assertEquals(kit.sharedCostume, wire["costume"])
            assertTrue(kit.sharedCostume in 6..8)
            assertEquals(3, wire["eyewear"])
            assertEquals(kit.costume, profile.costume)
        }
    }

    @Test fun newLocalItemsPublishCompatibleMarkersWithoutChangingOwnedSelections() {
        val base = AvatarStyle(gender = AvatarGender.FEMALE, wrist = 6, runningKitColors = RunningKitColors(1, 2, 3))
        assertEquals(15, StudioCollection.items.size)
        for (item in StudioCollection.items) {
            val style = base.withItem(item.slot, item.variant)
            val wire = RunnerPresenceRepository.publicAvatar(style)
            assertEquals(item.sharedVariant, wire[item.slot])
            assertTrue(item.sharedVariant in 0..appended.getValue(item.slot).last)
            assertEquals(6, wire["wrist"])
            assertEquals("female", wire["gender"])
            assertEquals(mapOf("top" to 1, "bottom" to 2, "shoes" to 3), wire["colors"])
            assertEquals(item.variant, style.variantFor(item.slot))
            assertFalse("${item.slot}:${item.variant}" in AvatarCatalogue.defaultOwned)
        }
    }

    @Test fun newJerseySocksAndShoesKeepIndependentPaletteAndGender() {
        val decoded = RunnerPresenceRepository.decodeAvatar(wireAvatar() + mapOf("top" to 6L, "socks" to 4L, "shoes" to 4L))!!
        assertEquals(6, decoded.top)
        assertEquals(4, decoded.socks)
        assertEquals(4, decoded.shoes)
        assertEquals(AvatarGender.FEMALE, decoded.gender)
        assertEquals(RunningKitColors(1, 2, 3), decoded.runningKitColors)
    }

    @Test fun all39AppendedIdsAndTheirSimultaneousMaximaKeepBothGenderBasesAndIndependentPalette() {
        for (gender in AvatarGender.entries) {
            val base = wireAvatar() + ("gender" to gender.wireValue)
            for ((slot, ids) in appended) for (id in ids) {
                val decoded = RunnerPresenceRepository.decodeAvatar(base + (slot to id.toLong()))!!
                assertEquals("$slot:$id", id, decoded.variantFor(slot))
                assertEquals(gender, decoded.gender)
                assertEquals(RunningKitColors(1, 2, 3), decoded.runningKitColors)
            }
            val all = RunnerPresenceRepository.decodeAvatar(base + appended.mapValues { it.value.last.toLong() })!!
            appended.forEach { (slot, ids) -> assertEquals(slot, ids.last, all.variantFor(slot)) }
            assertEquals(gender, all.gender)
            assertEquals(RunningKitColors(1, 2, 3), all.runningKitColors)
        }
    }

    @Test fun overflowingNegativeFractionalOrNonFirestoreIntegersCannotBecomeValidIds() {
        for (slot in AvatarCatalogue.slots) for (value in listOf<Any>(-1L, Long.MIN_VALUE, Long.MAX_VALUE,
            Int.MAX_VALUE.toLong() + 1L, 0x1_0000_0000L, 0x1_0000_0006L,
            slot.variants.size.toLong(), 1.0, 1, "1")) {
            assertNull("${slot.key}:$value", RunnerPresenceRepository.decodeAvatar(wireAvatar() + (slot.key to value)))
        }
    }

    @Test fun strictFieldAndPaletteSchemaStillRejectsUnknownMissingAndInvalidValues() {
        val base = wireAvatar()
        for (key in base.keys) assertNull("missing $key", RunnerPresenceRepository.decodeAvatar(base - key))
        assertNull(RunnerPresenceRepository.decodeAvatar(base + ("points" to 100L)))
        assertNull(RunnerPresenceRepository.decodeAvatar(base + ("gender" to "unknown")))
        for (bad in listOf<Map<String, Any>>(mapOf("top" to 6L, "bottom" to 0L, "shoes" to 0L),
            mapOf("top" to 0x1_0000_0001L, "bottom" to 0L, "shoes" to 0L),
            mapOf("top" to 1.0, "bottom" to 0L, "shoes" to 0L),
            mapOf("top" to 0L, "bottom" to 0L),
            mapOf("top" to 0L, "bottom" to 0L, "shoes" to 0L, "skin" to 1L)))
            assertNull(RunnerPresenceRepository.decodeAvatar(base + ("colors" to bad)))
    }
}
