package com.github.noamm9.features.impl.eppopkaextras.cosmetics

import kotlinx.serialization.Serializable

/**
 * One entry of the fork's cosmetics endpoint.
 *
 * The file itself is a plain `UUID -> EppopkaCosmetic` map, same shape as
 * upstream's `cosmeticPeople.json`:
 *
 * ```json
 * {
 *   "c8a94a6f-5d70-482e-80de-b3cca1989c25": { "badge": true },
 *   "2298735a-62b8-4ff3-a928-382f56382898": { "name": "&bEppopka", "badge": true }
 * }
 * ```
 *
 * @param name optional replacement nickname. Either a legacy string with `&`
 *   colour codes (`"&b&lEppopka"`) or a full text component JSON, which is what
 *   you want for per-letter gradients:
 *   `{"text":"","extra":[{"text":"E","color":"#3E9FD3"}, ...]}`
 * @param badge whether the mod badge is drawn after the name.
 */
@Serializable
data class EppopkaCosmetic(
    val name: String = "",
    val badge: Boolean = true
) {
    val hasCustomName get() = name.isNotBlank()
}
