package com.github.noamm9.utils.items

import com.google.common.collect.ImmutableMultimap
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import java.util.*

/**
 * Builds a player head item that shows an arbitrary skin texture, used for the
 * icons of features ported from Odin.
 *
 * The texture is baked into a resolved profile, so the client never asks Mojang
 * about it - it renders straight away and works offline.
 */
fun skullStack(textureHash: String): ItemStack {
    val stack = ItemStack(Items.PLAYER_HEAD)

    val payload = """{"textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/$textureHash"}}}"""
    val property = Property("textures", Base64.getEncoder().encodeToString(payload.toByteArray()))

    // PropertyMap only wraps an existing multimap, it has no mutable constructor.
    val properties = PropertyMap(ImmutableMultimap.of("textures", property))

    val profile = GameProfile(UUID.randomUUID(), "_", properties)
    stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(profile))

    return stack
}
