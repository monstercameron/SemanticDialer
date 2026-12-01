package dev.smartdialer.ui.components

import dev.smartdialer.ui.format.isDirectionControl

/** What an [Avatar] draws. */
internal enum class AvatarFace { Spam, Unnamed, Initials }

/** Formatted names and numbers carry invisible direction marks, which are not part of them. */
private fun visible(name: String): String = name.filterNot(::isDirectionControl).trim()

/** [spam] comes from the caller's data. A name that is empty or looks like a number has no initials. */
internal fun avatarFace(name: String, spam: Boolean): AvatarFace {
    if (spam) return AvatarFace.Spam
    val first = visible(name).firstOrNull() ?: return AvatarFace.Unnamed
    return if (first == '(' || first == '+' || first.isDigit()) AvatarFace.Unnamed else AvatarFace.Initials
}

/** The first character of each of the first two words, whole also outside the basic plane. */
internal fun avatarInitials(name: String): String = visible(name).split(' ')
    .filter { it.isNotBlank() }
    .take(2)
    .joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)) }

private const val AVATAR_COLORS = 5

/** Which of the color pairs this name keeps, from 0. */
internal fun avatarColorIndex(name: String): Int = visible(name).sumOf { it.code } % AVATAR_COLORS
