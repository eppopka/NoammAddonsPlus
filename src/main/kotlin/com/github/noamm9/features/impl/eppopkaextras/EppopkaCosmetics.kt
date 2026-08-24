package com.github.noamm9.features.impl.eppopkaextras

import com.github.noamm9.NoammAddons
import com.github.noamm9.config.types.ButtonSetting
import com.github.noamm9.config.types.ColorSetting
import com.github.noamm9.config.types.TextInputSetting
import com.github.noamm9.config.types.ToggleSetting
import com.github.noamm9.event.impl.GameStartEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.features.impl.dev.text.TextReplacer
import com.github.noamm9.features.impl.eppopkaextras.cosmetics.EppopkaCosmetic
import com.github.noamm9.ui.notification.NotificationManager
import com.github.noamm9.utils.ChatUtils
import com.github.noamm9.utils.ChatUtils.addColor
import com.github.noamm9.utils.catch
import com.github.noamm9.utils.network.ProfileUtils
import com.github.noamm9.utils.network.WebUtils
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import java.util.*
import java.util.concurrent.*

/**
 * Cosmetics for this fork: a glowing badge next to the name of everyone using it,
 * plus optional free custom nicknames.
 *
 * Both are served by a single endpoint you host yourself - see [EppopkaCosmetic]
 * for the JSON shape. Set the URL in the feature settings; while it is empty the
 * feature does nothing at all.
 *
 * Rendering piggybacks on the mod's existing [TextReplacer] (an Aho-Corasick
 * automaton hooked into `Font` by `MixinFont`), so a name is rewritten
 * everywhere at once: chat, tab list, the nametag above the head and any GUI.
 * No extra mixins needed.
 *
 * Badge-only entries deliberately keep an empty style on the name part, so the
 * original rank colour survives - `Style.applyTo` lets the underlying style show
 * through wherever the replacement leaves a field unset.
 */
@Suppress("unused")
object EppopkaCosmetics: Feature(
    description = "Shows the fork badge next to users of this mod, and applies custom nicknames from your own server.",
    name = "Eppopka Cosmetics",
    toggled = true
) {
    private val apiUrl by TextInputSetting("API URL", "")
        .section("Server")
        .withDescription("Endpoint returning the cosmetics JSON, e.g. https://your-domain.com/cosmetics.json. Leave empty to disable.")
        .onChange { fetch(verbose = true) }

    private val showBadge by ToggleSetting("Show Badge", true)
        .section("Badge")
        .withDescription("Draws the badge after the name of every listed player.")

    private val badgeText by TextInputSetting("Badge Symbol", "м")
        .withDescription("The badge itself. Any text works; keep it short.")

    private val badgeColor by ColorSetting("Badge Color", java.awt.Color.WHITE, false)
        .withDescription("Colour of the badge.")

    private val badgeGlow by ToggleSetting("Glow", true)
        .withDescription("Gives the badge a bright halo instead of the usual dark text shadow.")

    private val badgeBold by ToggleSetting("Bold", true)

    private val showCustomNames by ToggleSetting("Show Custom Names", true)
        .section("Names")
        .withDescription("Applies the custom nicknames defined in your JSON. Turn off to only keep the badge.")

    private val reload by ButtonSetting("Reload") {
        if (System.currentTimeMillis() - lastReload < RELOAD_COOLDOWN) {
            NotificationManager.push(TITLE, "&cWait a few seconds before reloading again.")
        }
        else fetch(verbose = true)
    }.withDescription("Re-downloads the cosmetics list.")

    private const val TITLE = "Eppopka Cosmetics"
    private const val RELOAD_COOLDOWN = 10_000L

    /** Keys currently registered in [TextReplacer], so a reload can drop the stale ones. */
    private val registered = Collections.synchronizedSet(HashSet<String>())
    private val resolvedNames = ConcurrentHashMap<UUID, String>()

    /** Last successfully built replacements, reused when the feature is toggled back on. */
    @Volatile private var cached: Map<String, Component> = emptyMap()
    private var lastReload = 0L

    override fun init() {
        // The config is applied after every feature was constructed, so the URL
        // saved on disk is only available once the game is fully loaded.
        register<GameStartEvent> { fetch(verbose = false) }
    }

    /** Downloads the list and hands the resulting names over to [TextReplacer]. */
    private fun fetch(verbose: Boolean) {
        val url = apiUrl.value.trim()
        if (url.isEmpty()) {
            if (verbose) ChatUtils.modMessage("&cSet the API URL in $TITLE first.")
            return
        }

        lastReload = System.currentTimeMillis()

        scope.launch(Dispatchers.IO) {
            WebUtils.getAs<Map<String, EppopkaCosmetic>>(url).onSuccess { raw ->
                val entries = raw.mapNotNull { (key, cosmetic) ->
                    val uuid = catch { UUID.fromString(key) } ?: return@mapNotNull null
                    uuid to cosmetic
                }

                // Names are stored by UUID, so they survive a player renaming
                // themselves - resolve the current one before matching text.
                val replacements = ConcurrentHashMap<String, Component>()
                coroutineScope {
                    entries.map { (uuid, cosmetic) ->
                        async {
                            val name = resolvedNames[uuid]
                                ?: ProfileUtils.getNameByUUID(uuid).map { it.name }.getOrNull()
                                ?: return@async
                            resolvedNames[uuid] = name

                            buildReplacement(name, cosmetic)?.let { replacements[name] = it }
                        }
                    }.awaitAll()
                }

                apply(replacements)
                if (verbose) ChatUtils.modMessage("&aLoaded ${replacements.size} cosmetic${if (replacements.size == 1) "" else "s"}.")
            }.onFailure { cause ->
                NoammAddons.logger.error("[$TITLE] failed to load cosmetics", cause)
                if (verbose) ChatUtils.modMessage("&cFailed to load cosmetics: ${cause.message}")
            }
        }
    }

    /**
     * Builds what the player's name is replaced with: their (possibly custom)
     * name followed by the badge. Returns null when the entry would not change
     * anything, so it never enters the automaton.
     */
    private fun buildReplacement(name: String, cosmetic: EppopkaCosmetic): Component? {
        val withBadge = showBadge.value && cosmetic.badge
        val custom = if (showCustomNames.value && cosmetic.hasCustomName) parseName(cosmetic.name) else null
        if (! withBadge && custom == null) return null

        val result = Component.empty()
        // An empty style on the name keeps whatever colour the game already used
        // for it (rank prefix colours, party highlighting, and so on).
        result.append(custom ?: Component.literal(name))
        if (withBadge) result.append(badgeComponent())

        return result
    }

    /** Accepts both a text component JSON and a plain `&`-coded string. */
    private fun parseName(raw: String): MutableComponent? {
        val trimmed = raw.trim()

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return catch {
                val element = JsonParser.parseString(trimmed)
                ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, element).result().orElse(null)?.copy()
            }
        }

        return Component.literal(trimmed.addColor())
    }

    private fun badgeComponent(): Component {
        val color = badgeColor.value
        var style = Style.EMPTY
            .withColor(color.rgb and 0xFFFFFF)
            .withBold(badgeBold.value)
            .withItalic(false)

        // A shadow in the badge's own colour reads as a glow, while the default
        // dark shadow would just make it look like ordinary text.
        style = if (badgeGlow.value) style.withShadowColor(glowShadow(color)) else style.withoutShadow()

        return Component.literal(" ${badgeText.value}").withStyle(style)
    }

    /** Bright, semi transparent version of the badge colour, used as its shadow. */
    private fun glowShadow(color: java.awt.Color): Int {
        val r = (color.red + (255 - color.red) * 0.35f).toInt().coerceIn(0, 255)
        val g = (color.green + (255 - color.green) * 0.35f).toInt().coerceIn(0, 255)
        val b = (color.blue + (255 - color.blue) * 0.35f).toInt().coerceIn(0, 255)
        return (0xB0 shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Swaps our entries in the shared automaton. Runs on the render thread: the
     * automaton is read while text is being drawn, and rebuilding it replaces its
     * internal arrays.
     */
    private fun apply(replacements: Map<String, Component>) {
        cached = replacements

        mc.execute {
            synchronized(registered) {
                registered.forEach(TextReplacer::remove)
                registered.clear()

                if (enabled) for ((name, component) in replacements) {
                    TextReplacer.put(name, component.string, component, component.visualOrderText)
                    registered.add(name)
                }
            }

            TextReplacer.build()
        }
    }

    /** Re-applies the cached list, so toggling the feature does not need a refetch. */
    override fun onEnable() {
        super.onEnable()
        if (NoammAddons.isLoaded) {
            if (cached.isEmpty()) fetch(verbose = false) else apply(cached)
        }
    }

    /** Drops the entries on disable, so the badge disappears right away. */
    override fun onDisable() {
        super.onDisable()
        apply(cached)
    }
}
