package dev.drawablepreview

/**
 * Orders the files of one resource (same type + name, different folder qualifiers) so that the
 * best candidate for a small preview comes first.
 *
 * Rules:
 *  1. Files whose folders carry only "neutral" qualifiers (density, `vNN` API level) win over files
 *     with other qualifiers (`night`, `land`, locales, `sw600dp`, ...): we always preview the default
 *     configuration.
 *  2. Among those, density preference is xxhdpi, xhdpi, xxxhdpi, hdpi, no density (vectors usually
 *     live in plain `drawable/`), anydpi, mdpi, nodpi, tvdpi, ldpi.
 *  3. Lower API-level qualifiers win (`drawable` before `drawable-v24`) to match the most common variant.
 *  4. Ties keep the input order (stable sort).
 *
 * Callers try candidates in order and use the first one that renders, so a non-renderable
 * `<adaptive-icon>` in `mipmap-anydpi-v26` falls through to the bitmap launcher icons.
 */
object DensitySelector {
    private val DENSITY_RANK = listOf(
        "xxhdpi", "xhdpi", "xxxhdpi", "hdpi", NO_DENSITY, "anydpi", "mdpi", "nodpi", "tvdpi", "ldpi",
    ).withIndex().associate { (index, density) -> density to index }

    private val API_LEVEL = Regex("""v\d+""")
    private val NUMERIC_DPI = Regex("""\d+dpi""")

    private const val NO_DENSITY = ""

    fun <T> sort(candidates: List<T>, qualifiersOf: (T) -> List<String>): List<T> =
        candidates
            .map { it to score(qualifiersOf(it)) }
            .sortedWith(compareBy({ it.second.first }, { it.second.second }, { it.second.third }))
            .map { it.first }

    fun <T> best(candidates: List<T>, qualifiersOf: (T) -> List<String>): T? = sort(candidates, qualifiersOf).firstOrNull()

    /** (non-default qualifier count, density rank, api level). Lower is better. */
    internal fun score(qualifiers: List<String>): Triple<Int, Int, Int> {
        var density = NO_DENSITY
        var apiLevel = 0
        var others = 0
        for (q in qualifiers) {
            val lower = q.lowercase()
            when {
                lower in DENSITY_RANK -> density = lower
                NUMERIC_DPI.matches(lower) -> density = "mdpi" // explicit numeric dpi: rare, rank like mdpi
                API_LEVEL.matches(lower) -> apiLevel = lower.drop(1).toInt()
                else -> others++
            }
        }
        return Triple(others, DENSITY_RANK.getValue(density), apiLevel)
    }
}
