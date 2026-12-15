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
    BEACH(23, "바닷가 러닝", 0x15c9cd);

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
enum class RunningGoggles(val id: Int, val label: String, val rim: Int, val mirror: Int, val flash: Int) {
    NONE(0, "고글 벗기", 0, 0, 0),
    MINT(1, "민트 플로우", 0x95fff1, 0x087382, 0x80fff9),
    SUNSET(2, "선셋 스플릿", 0xffe5b9, 0xdb2851, 0xffba34),
    ICE(3, "아이스 라운드", 0xdbeaff, 0x3457df, 0x63e6ff),
    SHIELD(4, "오로라 실드", 0x29233b, 0x7736be, 0xff83ce),
    AIR(5, "라임 하프림", 0xd2fa4f, 0x234454, 0x8eaea9),
    GOLD(6, "허니 미러", 0xffc654, 0xb14216, 0xffe275),
    NIGHT(7, "나이트 슬림", 0xa29cd4, 0x333251, 0x8479c6)
}

val AvatarStyle.goggles: RunningGoggles
    get() = RunningGoggles.entries.firstOrNull { it.id == eyewear } ?: RunningGoggles.NONE
