package ch.kidsaquarium.scanner.imaging

/**
 * Constants from SPEC.md section 1 — paper template geometry.
 * All template geometry is defined in mm on an A4 page; the warped bitmap
 * uses 6 px/mm and covers the crop rect (marker centers) 16..194 x 16..281 mm.
 */
object TemplateSpec {
    const val PX_PER_MM = 6

    /** Crop rect origin in page mm (top-left marker center). */
    const val CROP_ORIGIN_MM = 16.0

    /** Warped bitmap size: 178 x 265 mm at 6 px/mm. */
    const val WARP_WIDTH = 1068   // (194 - 16) * 6
    const val WARP_HEIGHT = 1590  // (281 - 16) * 6

    /** Border band erased after warping: 12 mm = 72 px. */
    const val ERASE_BORDER_PX = 72

    /** Type-ID slots: 6x6 mm squares, centers at y = 281 mm, x = 81,93,105,117,129 mm. */
    val ID_SLOT_CENTERS_X_MM = doubleArrayOf(81.0, 93.0, 105.0, 117.0, 129.0)
    const val ID_SLOT_CENTER_Y_MM = 281.0
    const val ID_SLOT_SIZE_MM = 6.0

    /** Convert a page-mm coordinate to warped-bitmap px. */
    fun mmToPx(mm: Double): Double = (mm - CROP_ORIGIN_MM) * PX_PER_MM
}
