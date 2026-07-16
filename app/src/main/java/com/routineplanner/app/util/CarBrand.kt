package com.routineplanner.app.util

/**
 * Detects a car manufacturer mentioned in a reminder title so the Reminders list
 * can show a small brand badge (e.g. a WoF/rego reminder titled "Toyota WoF").
 *
 * Logos are trademarked, so by default we render a coloured initial badge. If you
 * later add a PNG named like "car_toyota.png" to res/drawable, the UI can pick it
 * up by the [logoResName] convention without any code change here.
 */
object CarBrand {

    data class Brand(val name: String, val colorArgb: Long, val aliases: List<String> = emptyList())

    // Common marques (incl. ones frequent in NZ/AU). Order doesn't matter; the
    // longest matching alias wins so "land rover" beats "rover".
    val brands: List<Brand> = listOf(
        Brand("Toyota", 0xFFEB0A1E),
        Brand("Mazda", 0xFF101010),
        Brand("Ford", 0xFF003478),
        Brand("Holden", 0xFFD4AF37),
        Brand("Honda", 0xFFCC0000),
        Brand("Nissan", 0xFFC3002F),
        Brand("Mitsubishi", 0xFFE60012),
        Brand("Subaru", 0xFF0040A0),
        Brand("Suzuki", 0xFF004A9F),
        Brand("Volkswagen", 0xFF151F5D, listOf("vw")),
        Brand("Audi", 0xFFBB0A30),
        Brand("BMW", 0xFF0066B1),
        Brand("Mercedes", 0xFF1A1A1A, listOf("mercedes-benz", "merc", "benz")),
        Brand("Hyundai", 0xFF002C5F),
        Brand("Kia", 0xFF05141F),
        Brand("Tesla", 0xFFCC0000),
        Brand("Lexus", 0xFF1A1A1A),
        Brand("Land Rover", 0xFF005A2B, listOf("landrover", "range rover", "rangerover")),
        Brand("Jeep", 0xFF1B4D3E),
        Brand("Volvo", 0xFF003057),
        Brand("Peugeot", 0xFF1B1B1B),
        Brand("Renault", 0xFFFFCC33),
        Brand("Skoda", 0xFF0E3A2F),
        Brand("Mini", 0xFF1A1A1A),
        Brand("Isuzu", 0xFFD81E05),
        Brand("Chevrolet", 0xFFD1B65A, listOf("chev", "chevy")),
        Brand("GWM", 0xFF1A1A1A, listOf("great wall", "haval")),
        Brand("MG", 0xFFE2001A),
        Brand("Porsche", 0xFF1A1A1A),
        Brand("Jaguar", 0xFF0B1F2A),
        Brand("Fiat", 0xFF8B1A2B),
        Brand("Ssangyong", 0xFF003B7A)
    )

    /** Returns the brand mentioned in [text], or null. Longest alias match wins. */
    fun detect(text: String): Brand? {
        val t = " " + text.lowercase() + " "
        var best: Brand? = null
        var bestLen = 0
        for (b in brands) {
            val needles = (listOf(b.name) + b.aliases).map { it.lowercase() }
            for (n in needles) {
                if (wordIn(t, n) && n.length > bestLen) { best = b; bestLen = n.length }
            }
        }
        return best
    }

    /** drawable resource name a user could add to override the initial badge. */
    fun logoResName(brand: Brand): String =
        "car_" + brand.name.lowercase().replace(' ', '_')

    private fun wordIn(haystack: String, needle: String): Boolean {
        if (needle.contains(' ')) return haystack.contains(needle)
        var from = 0
        while (true) {
            val idx = haystack.indexOf(needle, from)
            if (idx < 0) return false
            val before = if (idx == 0) ' ' else haystack[idx - 1]
            val afterIdx = idx + needle.length
            val after = if (afterIdx >= haystack.length) ' ' else haystack[afterIdx]
            if (!before.isLetterOrDigit() && !after.isLetterOrDigit()) return true
            from = idx + 1
        }
    }
}
