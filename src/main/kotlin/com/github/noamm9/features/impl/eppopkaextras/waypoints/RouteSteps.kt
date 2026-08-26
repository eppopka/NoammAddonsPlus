package com.github.noamm9.features.impl.eppopkaextras.waypoints

/**
 * Turns a waypoint title into the route steps it belongs to.
 *
 * Real routes label waypoints with a number plus a note ("1 item", "3 go down"),
 * and a block visited twice carries every step it serves ("2 / 4"). Only the
 * leading run of digits and separators is read, so a number inside the note
 * ("1 item x2") cannot silently add a step.
 *
 * Steps come back sorted and without duplicates.
 */
object RouteSteps {
    /** Digits, whitespace and the separators people use between step numbers. */
    private val LEADING = Regex("^[\\d\\s/,&+|\\-]+")
    private val NUMBER = Regex("\\d+")

    fun parse(title: String?): List<Int> {
        val trimmed = title?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptyList()

        val prefix = LEADING.find(trimmed)?.value ?: return emptyList()

        return NUMBER.findAll(prefix)
            .mapNotNull { it.value.toIntOrNull() }
            .distinct()
            .sorted()
            .toList()
    }
}
