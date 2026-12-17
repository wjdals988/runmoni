package com.runmoni.app.domain

/** Reuse the free costume IDs understood by existing clients and servers. */
enum class RunningSet(val costume: Int, val label: String, val accent: Int, val asset: String = costume.toString()) {
    RACE(6, "레트로 레이싱", 0xb12236, "race"),
    NIGHT(8, "네온 나이트", 0x342a51, "night"),
    TRAIL(7, "아웃도어 트레일", 0xb98a48, "trail"),
    BOLT(9, "블루 볼트", 0x2449a1),
    BERRY(10, "딸기 세일러", 0xff928d),
    TECH(11, "모노 테크", 0x272430),
    SUN(12, "선샤인 아노락", 0xffbd22),
    SURF(13, "오션 웨이브", 0x16628b),
    CLUB(14, "버건디 클럽", 0x841c34),
    ICE(15, "스노우 패딩", 0x82c6eb),
    CHECK(16, "체커 스프린트", 0xff7313),
    MOON(17, "문라이트", 0xae89db),
    CAMP(18, "포켓 캠프", 0x747039),
    SPRING(19, "봄 · 벚꽃 윈드", 0xec94a5),
    SUMMER(20, "여름 · 쿨 메시", 0xd4fc21),
    FALL(21, "가을 · 메이플", 0xa04923),
    WINTER(22, "겨울 · 폴라", 0x253561),
    BEACH(23, "바닷가 러닝", 0x15c9cd),
    WEDDING(24, "웨딩 러닝", 0xe58aa2, "wedding");

    val layered get() = costume >= 9
    val tights get() = this == NIGHT || this == WINTER || this == ICE || this == FALL || this == TECH
    val sleeves get() = tights || this == SPRING || this == SUN || this == MOON
    val sharedCostume get() = when {
        !layered -> costume
        sleeves -> NIGHT.costume
        this == CAMP -> TRAIL.costume
        else -> RACE.costume
    }

}

// Resolve old profiles without rewriting their inventory, colors or saved parts.
val AvatarStyle.runningSet: RunningSet
    get() = RunningSet.entries.firstOrNull { it.costume == costume } ?: when {
        top == 12 || hydration > 0 || bottom == 11 || shoes == 10 || headwear == 9 -> RunningSet.TRAIL
        top == 11 || bottom == 10 || shoes == 9 || headwear == 8 -> RunningSet.NIGHT
        else -> RunningSet.RACE
    }

// IDs match the persisted eyewear slot, including zero for removal.
enum class RunningGoggles(val id: Int, val label: String) {
    NONE(0, "고글 벗기"),
    MINT(1, "아쿠아 미러"),
    SUNSET(2, "선셋 레이싱"),
    ICE(3, "아이스 라운드"),
    SHIELD(4, "오로라 프로"),
    AIR(5, "라임 에어"),
    GOLD(6, "샴페인 골드"),
    NIGHT(7, "카본 스텔스")
}

val AvatarStyle.goggles: RunningGoggles
    get() = RunningGoggles.entries.firstOrNull { it.id == eyewear } ?: RunningGoggles.NONE

// Reuse the existing cap and band IDs so profiles and shared markers remain readable.
enum class RunningHeadwear(val id: Int, val label: String, val cap: Boolean = false) {
    NONE(0, "기본 머리"),
    WHITE(1, "아이스 화이트 캡", true),
    CARBON(4, "카본 블랙 캡", true),
    TERRY(3, "퍼플 테리 밴드"),
    LIME(6, "네온 라임 밴드")
}

val AvatarStyle.runningHeadwear: RunningHeadwear
    get() = RunningHeadwear.entries.firstOrNull { it.id == variantFor("headwear") } ?: RunningHeadwear.NONE
