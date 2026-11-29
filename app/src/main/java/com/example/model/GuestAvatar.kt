package com.example.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Crunchyroll-inspired selectable Guest Profile Avatars.
 * Users can pick and change their custom guest avatar anytime from Profile Settings.
 */
data class GuestAvatarPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val icon: ImageVector,
    val startColor: Color,
    val endColor: Color,
    val ringColor: Color
)

object GuestAvatars {
    val all: List<GuestAvatarPreset> = listOf(
        GuestAvatarPreset(
            id = "cyber_fox",
            name = "Neon Fox",
            subtitle = "Anime Classic",
            icon = Icons.Rounded.Pets,
            startColor = Color(0xFFFF6B35),
            endColor = Color(0xFFE11D48),
            ringColor = Color(0xFFFDA4AF)
        ),
        GuestAvatarPreset(
            id = "phantom_blade",
            name = "Shadow Ronin",
            subtitle = "Dark Hero",
            icon = Icons.Rounded.Bolt,
            startColor = Color(0xFF7C3AED),
            endColor = Color(0xFF1D4ED8),
            ringColor = Color(0xFFC4B5FD)
        ),
        GuestAvatarPreset(
            id = "cosmic_pilot",
            name = "Star Pilot",
            subtitle = "Sci-Fi Ace",
            icon = Icons.Rounded.RocketLaunch,
            startColor = Color(0xFF0284C7),
            endColor = Color(0xFF0F766E),
            ringColor = Color(0xFF7DD3FC)
        ),
        GuestAvatarPreset(
            id = "blaze_striker",
            name = "Blaze Hero",
            subtitle = "Action Lead",
            icon = Icons.Rounded.LocalFireDepartment,
            startColor = Color(0xFFEA580C),
            endColor = Color(0xFF991B1B),
            ringColor = Color(0xFFFDBA74)
        ),
        GuestAvatarPreset(
            id = "midnight_moon",
            name = "Night Owl",
            subtitle = "Binge Watcher",
            icon = Icons.Rounded.NightlightRound,
            startColor = Color(0xFF312E81),
            endColor = Color(0xFF581C87),
            ringColor = Color(0xFFA5B4FC)
        ),
        GuestAvatarPreset(
            id = "cinema_director",
            name = "Cinephile",
            subtitle = "Film Buff",
            icon = Icons.Rounded.MovieFilter,
            startColor = Color(0xFFDB2777),
            endColor = Color(0xFF7E22CE),
            ringColor = Color(0xFFF9A8D4)
        ),
        GuestAvatarPreset(
            id = "arcade_ace",
            name = "Pixel Ace",
            subtitle = "Gamer Vibe",
            icon = Icons.Rounded.SportsEsports,
            startColor = Color(0xFF059669),
            endColor = Color(0xFF0284C7),
            ringColor = Color(0xFF6EE7B7)
        ),
        GuestAvatarPreset(
            id = "aurora_star",
            name = "Starlight",
            subtitle = "Dreamer",
            icon = Icons.Rounded.AutoAwesome,
            startColor = Color(0xFF9333EA),
            endColor = Color(0xFFEC4899),
            ringColor = Color(0xFFF0ABFC)
        ),
        GuestAvatarPreset(
            id = "solar_flare",
            name = "Nova Spark",
            subtitle = "Electric",
            icon = Icons.Rounded.Flare,
            startColor = Color(0xFFD97706),
            endColor = Color(0xFFEA580C),
            ringColor = Color(0xFFFDE68A)
        ),
        GuestAvatarPreset(
            id = "diamond_vip",
            name = "Obsidian VIP",
            subtitle = "Elite",
            icon = Icons.Rounded.Diamond,
            startColor = Color(0xFF0891B2),
            endColor = Color(0xFF4F46E5),
            ringColor = Color(0xFF67E8F9)
        ),
        GuestAvatarPreset(
            id = "inferno_king",
            name = "Inferno",
            subtitle = "Thriller Fan",
            icon = Icons.Rounded.Whatshot,
            startColor = Color(0xFFDC2626),
            endColor = Color(0xFF7C2D12),
            ringColor = Color(0xFFFCA5A5)
        ),
        GuestAvatarPreset(
            id = "classic_guest",
            name = "LUMTV Guest",
            subtitle = "Minimal",
            icon = Icons.Rounded.Face,
            startColor = Color(0xFF334155),
            endColor = Color(0xFF1E293B),
            ringColor = Color(0xFF94A3B8)
        )
    )

    fun byId(id: String?): GuestAvatarPreset =
        all.firstOrNull { it.id == id } ?: all.first()
}
