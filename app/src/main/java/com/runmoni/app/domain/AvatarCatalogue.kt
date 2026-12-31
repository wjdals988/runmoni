package com.runmoni.app.domain

data class AvatarSlot(val key: String, val label: String, val variants: List<String>)

/** Stable saved item IDs; all hair/clothes work on the same face/body. */
object AvatarCatalogue {
    /** Temporary user-requested test policy. Ownership and existing mileage are never reset. */
    const val TEST_ITEMS_FREE = true
    val slots = listOf(
        AvatarSlot("hair", "헤어", listOf("텍스처 쇼트", "가르마 쇼트", "포니테일", "단발", "슬림 쇼트", "사이드 파트", "로우 번")),
        AvatarSlot("headwear", "모자", listOf("모자 없음", "러닝 캡", "선바이저", "스웨트 헤드밴드", "메시 패널 캡", "리플렉트 바이저", "테크니트 밴드")),
        AvatarSlot("face", "얼굴", listOf("편안한 표정", "활짝 웃음", "집중하는 표정", "윙크", "선스틱 라인", "트랙 페이스 마크", "스포츠 페이스 패치")),
        AvatarSlot("top", "상의", listOf("코랄 싱글렛", "민트 러닝 반팔", "블루 긴팔", "옐로 바람막이", "스포츠 브라탑", "크롭 기능성 티", "메시 러닝 저지", "패널 레이싱 티", "하프집 테크 롱슬리브", "레이스 쉘 재킷")),
        AvatarSlot("bottom", "하의", listOf("네이비 쇼츠", "러닝 타이츠", "그린 쇼츠", "코랄 쇼츠", "하이웨이스트 바이커쇼츠", "스플릿 레이싱 쇼츠", "에어 메시 하의", "컴프레션 패널 하의", "리플렉트 트레일 하의")),
        AvatarSlot("costume", "세트", listOf("일반 러닝복", "산타 러너", "스포츠 원피스 수영복", "스포츠 비키니", "곰인형 코스튬", "골든 마스코트", RunningSet.RACE.label, RunningSet.TRAIL.label, RunningSet.NIGHT.label) + RunningSet.entries.filter { it.layered }.map { it.label }),
        AvatarSlot("socks", "양말", listOf("발목 양말", "크루 양말", "니삭스", "양말 없음", "리브 크루삭스", "트윈 스트라이프 크루", "컴프레션 니삭스", "테크 도트 크루")),
        AvatarSlot("shoes", "신발", listOf("민트 러닝화", "코랄 러닝화", "블루 러닝화", "골드 러닝화", "패널 러닝화", "웨이브 패널 러닝화", "케이지 트레일 러닝화", "레이스 플라이 러닝화")),
        AvatarSlot("ear", "이어폰", listOf("귀 장비 없음", "오픈형 이어폰", "스포츠 이어버드", "스포츠 헤드셋", "골전도 플렉스", "스포츠 클립 이어폰", "테크 메시 헤드셋")),
        AvatarSlot("eyewear", "선글라스", listOf("선글라스 없음", "민트 스포츠 선글라스", "코랄 스포츠 선글라스", "블루 스포츠 선글라스", "원피스 실드", "하프림 에어", "듀얼 미러 고글")),
        AvatarSlot("wrist", "워치", listOf("워치 없음", "민트 스포츠 워치", "코랄 스포츠 워치", "블루 스포츠 워치", "링 다이얼 워치", "롱 디스플레이 워치", "세그먼트 트랙 워치")),
        AvatarSlot("waist", "러닝 벨트", listOf("벨트 없음", "민트 러닝 벨트", "코랄 러닝 벨트", "블루 러닝 벨트", "플랫 지퍼 벨트", "트윈 포켓 벨트", "보틀 슬링 벨트")),
        AvatarSlot("hydration", "수분 조끼", listOf("조끼 없음", "민트 수분 보급 조끼", "코랄 수분 보급 조끼", "블루 수분 보급 조끼", "메시 라이트 조끼", "듀얼 포켓 조끼", "레이스 하네스")),
    ).map { slot ->
        val newItems = StudioCollection.inSlot(slot.key)
        require(newItems.map { it.variant } == (slot.variants.size until slot.variants.size + newItems.size).toList())
        val equipment = when (slot.key) {
            "headwear" -> RunningHeadwear.entries.filter { it.id >= 10 }.map { it.label }
            "eyewear" -> RunningGoggles.entries.filter { it.id >= 8 }.map { it.label }
            else -> emptyList()
        }
        slot.copy(variants = slot.variants + newItems.map { it.label } + equipment)
    }
    val accessoryKeys = setOf("ear", "eyewear", "wrist", "waist", "hydration")
    val tabs = listOf("hair" to "헤어", "headwear" to "모자", "face" to "얼굴", "top" to "상의", "bottom" to "하의",
        "costume" to "세트", "socks" to "양말", "shoes" to "신발", "accessories" to "액세서리")
    val defaultOwned: Set<String> = slots.map { "${it.key}:0" }.toSet() + "accessory:0"
    fun valid(slot: String, variant: Int) = if (slot == "accessory") variant in 0..3 else slots.firstOrNull { it.key == slot }?.let { variant in it.variants.indices } == true
    fun price(variant: Int): Int {
        require(slots.any { variant in it.variants.indices })
        return if (TEST_ITEMS_FREE) 0 else listOf(0, 500, 1000, 2000, 500, 1000, 1000).getOrElse(variant) { 1000 }
    }
    fun migrateOwned(owned: Set<String>): Set<String> = owned + defaultOwned + buildSet {
        if ("accessory:1" in owned) add("headwear:3")
        if ("accessory:2" in owned) add("headwear:1")
        if ("accessory:3" in owned) add("ear:1")
    }
    fun coveredSlots(costume: Int): Set<String> = when (costume) {
        1, 4, 5 -> setOf("headwear", "top", "bottom", "socks", "shoes")
        2, 3 -> setOf("top", "bottom")
        in 6..42 -> setOf("top", "bottom", "socks", "shoes")
        else -> emptySet()
    }
}

fun AvatarStyle.variantFor(slot: String) = when (slot) {
    "hair" -> hair; "top" -> top; "bottom" -> bottom; "shoes" -> shoes
    "accessory" -> accessory; "eyewear" -> eyewear; "wrist" -> wrist
    "waist" -> waist; "hydration" -> hydration; "face" -> face; "socks" -> socks
    "headwear" -> headwear ?: when (accessory) { 1 -> 3; 2 -> 1; else -> 0 }
    "ear" -> ear ?: if (accessory == 3) 1 else 0
    "costume" -> costume; else -> error("잘못된 아이템 슬롯")
}

fun AvatarStyle.withItem(slot: String, variant: Int): AvatarStyle {
    require(AvatarCatalogue.valid(slot, variant)) { "올바른 아이템을 선택해 주세요." }
    val base = if (slot in AvatarCatalogue.coveredSlots(costume)) copy(costume = 0) else this
    return with(base) { when (slot) {
        "hair" -> copy(hair = variant); "top" -> copy(top = variant)
        "bottom" -> copy(bottom = variant); "shoes" -> copy(shoes = variant)
        "accessory" -> copy(accessory = variant, headwear = null, ear = null); "eyewear" -> copy(eyewear = variant)
        "wrist" -> copy(wrist = variant); "waist" -> copy(waist = variant)
        "hydration" -> copy(hydration = variant); "face" -> copy(face = variant)
        "socks" -> copy(socks = variant); "headwear" -> copy(headwear = variant)
        "ear" -> copy(ear = variant); "costume" -> copy(costume = variant)
        else -> error("잘못된 아이템 슬롯")
    } }
}

/** Explicit wardrobe gesture, separate from decoding/migrating saved item IDs.
 * A different garment starts in its own palette; selecting the same garment
 * keeps the user's tint. Other regions and equipment are never reset.
 */
fun AvatarStyle.withSelectedItem(slot: String, variant: Int): AvatarStyle {
    val selected = withItem(slot, variant)
    val changed = variantFor(slot) != variant || slot in AvatarCatalogue.coveredSlots(costume)
    val region = RunningKitRegion.entries.firstOrNull { it.wireKey == slot }
    return if (changed && region != null) selected.copy(runningKitColors = runningKitColors.withColor(region, 0)) else selected
}
