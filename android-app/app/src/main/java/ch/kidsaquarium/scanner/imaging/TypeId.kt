package ch.kidsaquarium.scanner.imaging

/**
 * Animal types and best-effort type-ID detection from the 5 ID squares on the
 * bottom band of the warped (pre-erase!) bitmap. SPEC.md sections 1 + 2.
 */
enum class AnimalType(val id: String, val emoji: String, val label: String) {
    FISH("fish", "🐟", "Fisch"),
    DOLPHIN("dolphin", "🐬", "Delfin"),
    STARFISH("starfish", "⭐", "Seestern"),
    OCTOPUS("octopus", "🐙", "Oktopus");

    companion object {
        fun fromId(id: String?): AnimalType? = entries.firstOrNull { it.id == id }
    }
}

object TypeId {

    /**
     * Sample the 5 ID slots on the warped 1068x1590 bitmap BEFORE the border band
     * is erased. Slot centers are at page y = 281 mm — exactly the bottom edge of
     * the crop rect — so only the upper halves of the squares are inside the
     * bitmap; we sample a small window just above the bottom edge.
     *
     * Slot 0 must be dark (reference). Exactly one dark slot among 1-4 selects the
     * type. Returns null when the pattern is ambiguous (user picks manually).
     */
    fun detectType(pixels: IntArray, width: Int, height: Int, whitePoint: Int): AnimalType? {
        if (width != TemplateSpec.WARP_WIDTH || height != TemplateSpec.WARP_HEIGHT) return null
        val wp = whitePoint.coerceAtLeast(1).toDouble()

        val dark = BooleanArray(5)
        for (slot in 0 until 5) {
            val cx = TemplateSpec.mmToPx(TemplateSpec.ID_SLOT_CENTERS_X_MM[slot]).toInt()
            // Squares span page y 278..284 mm -> px 1572..1590 (bottom edge).
            val yTop = TemplateSpec.mmToPx(278.5).toInt()   // ~1575
            val yBot = TemplateSpec.mmToPx(280.5).toInt()   // ~1587
            val half = (TemplateSpec.ID_SLOT_SIZE_MM * TemplateSpec.PX_PER_MM / 2 - 3).toInt() // ~15 px

            var sum = 0L
            var n = 0
            for (y in yTop..yBot) {
                if (y < 0 || y >= height) continue
                val rowBase = y * width
                for (x in (cx - half)..(cx + half)) {
                    if (x < 0 || x >= width) continue
                    sum += Pixels.luminance(pixels[rowBase + x])
                    n++
                }
            }
            if (n == 0) return null
            dark[slot] = (sum.toDouble() / n) < 0.55 * wp
        }

        if (!dark[0]) return null // reference square missing -> not a valid read
        val hits = (1..4).filter { dark[it] }
        if (hits.size != 1) return null
        return when (hits[0]) {
            1 -> AnimalType.FISH
            2 -> AnimalType.DOLPHIN
            3 -> AnimalType.STARFISH
            4 -> AnimalType.OCTOPUS
            else -> null
        }
    }
}
