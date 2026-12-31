package com.runmoni.app.domain

/** Reuse the free costume IDs understood by existing clients and servers. */
enum class RunningSet(val costume: Int, val label: String, val accent: Int, val asset: String = costume.toString(),
    val trim: Int = 0xfff6ef, val detail: Int = accent) {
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
    WEDDING(24, "웨딩 러닝", 0xe58aa2, "wedding"),
    PACE(25, "성수 페이스 클럽", 0x191919, trim = 0xece9dc, detail = 0xe85839),
    GYM(26, "짐 플로어", 0x474858, trim = 0xe4ebf4, detail = 0xb5f36a),
    RAIN(27, "한강 레인", 0xb5c6dc, trim = 0x293452, detail = 0xff7849),
    SPLIT(28, "네거티브 스플릿", 0xfe623e, trim = 0x651d32, detail = 0xffe6c7),
    VARSITY(29, "라커룸 클래식", 0x143d32, trim = 0xf5edd5, detail = 0xd0a45d),
    COURIER(30, "새벽 배송 러너", 0x3558bc, trim = 0xf5df50, detail = 0x1a2542),
    RIDGE(31, "도봉 능선", 0x874b34, trim = 0xd1b075, detail = 0x372f30),
    ISLAND(32, "섬 일주", 0x145d81, trim = 0xfcf4d3, detail = 0xef6338),
    WHITEOUT(33, "화이트아웃", 0xe5edf0, trim = 0x415468, detail = 0xf06437),
    DUNE(34, "노을 모래길", 0xd57939, trim = 0x512e4c, detail = 0xf5d997),
    TUNNEL(35, "터널 라이트", 0x122835, trim = 0x76dbdc, detail = 0xe6f6f6),
    TURBINE(36, "윈드 터빈", 0x514763, trim = 0xc4afea, detail = 0xd4e78a),
    MEDAL(37, "피니시 메달", 0x24283d, trim = 0xf0cb63, detail = 0xce4050),
    MOONLIGHT(38, "한옥 달빛", 0x263456, trim = 0xe5dbb8, detail = 0xa64f4d),
    POP(39, "시티 팝", 0x6338a6, trim = 0xf979a4, detail = 0x54c3e2),
    CAFE(40, "카페 런", 0x5c3b30, trim = 0xf0e0bd, detail = 0xa1b290),
    BUNNY(41, "구름 토끼", 0xe8e3dd, trim = 0xb8afd9, detail = 0xf7a8ad),
    COMET(42, "별똥별 페이서", 0x121833, trim = 0x6778da, detail = 0xfee294);

    val layered get() = costume >= 9
    val tights get() = this == NIGHT || this == WINTER || this == ICE || this == FALL || this == TECH || this == WHITEOUT || this == DUNE || this == MOONLIGHT
    val sleeves get() = when (this) {
        SPRING, SUN, MOON, PACE, RAIN, COURIER, ISLAND, TUNNEL, TURBINE, POP, BUNNY, COMET -> true
        else -> tights
    }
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
    NIGHT(7, "카본 스텔스"),
    SLIT(8, "슬릿 레드"),
    BRASS(9, "브라스 타원"),
    FOG(10, "포그 투명 실드"),
    POLAR(11, "폴라 림"),
    STORM(12, "스톰 커브"),
    CASSETTE(13, "카세트 스퀘어"),
    ESPRESSO(14, "에스프레소 키홀"),
    COMET(15, "코멧 컷")
}

val AvatarStyle.goggles: RunningGoggles
    get() = RunningGoggles.entries.firstOrNull { it.id == eyewear } ?: RunningGoggles.NONE

// Reuse the existing cap and band IDs so profiles and shared markers remain readable.
enum class RunningHeadwear(val id: Int, val label: String, val cap: Boolean = false) {
    NONE(0, "기본 머리"),
    WHITE(1, "아이스 화이트 캡", true),
    CARBON(4, "카본 블랙 캡", true),
    TERRY(3, "퍼플 테리 밴드"),
    LIME(6, "네온 라임 밴드"),
    LOW(10, "로우 프로파일 캡", true),
    TAPE(11, "코튼 테이프 밴드"),
    DRIZZLE(12, "드리즐 바이저"),
    MESH(13, "메시 캠프 캡", true),
    SURF(14, "서프 스트랩 캡", true),
    WARMER(15, "이어워머"),
    FLAP(16, "모래길 플랩 캡", true),
    PODIUM(17, "시상대 바이저"),
    KNOT(18, "매듭 밴드"),
    RIBBON(19, "리본 스포츠 밴드")
}

val AvatarStyle.runningHeadwear: RunningHeadwear
    get() = RunningHeadwear.entries.firstOrNull { it.id == variantFor("headwear") } ?: RunningHeadwear.NONE
