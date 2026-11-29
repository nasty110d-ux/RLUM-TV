package com.example.ui.screens

import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.data.playback.PlaybackProvider
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

data class ExoAudioTrackItem(
    val id: String,
    val languageCode: String,
    val languageLabel: String,
    val secondaryDetail: String = "",
    val badgeTag: String = "",
    val isSelected: Boolean = false,
    val isAutoOption: Boolean = false,
    val rendererIndex: Int = -1,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val trackGroup: TrackGroup? = null
)

@OptIn(UnstableApi::class)
fun enumerateAudioTracksWithTrackSelector(
    trackSelector: DefaultTrackSelector,
    currentTracks: Tracks,
    playbackProvider: PlaybackProvider = PlaybackProvider(),
    fallbackLabel: String = "English",
    preferredLangCode: String = PlaybackProvider.DEFAULT_AUDIO_LANG
): List<ExoAudioTrackItem> {
    val overrides = trackSelector.parameters.overrides
    val hasManualAudioOverride = overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
    val selectedFromTracks = currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO }
        .associate { grp ->
            val selectedIndices = (0 until grp.length).filter { grp.isTrackSelected(it) }.toSet()
            grp.mediaTrackGroup to selectedIndices
        }
    val supportedFromTracks = currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_AUDIO }
        .associate { grp ->
            val supportedIndices = (0 until grp.length).filter { grp.isTrackSupported(it) }.toSet()
            grp.mediaTrackGroup to supportedIndices
        }

    val rawCandidates = mutableListOf<ExoAudioTrackItem>()
    val mappedTrackInfo = trackSelector.currentMappedTrackInfo

    if (mappedTrackInfo != null) {
        for (rendererIdx in 0 until mappedTrackInfo.rendererCount) {
            if (mappedTrackInfo.getRendererType(rendererIdx) != C.TRACK_TYPE_AUDIO) continue
            val trackGroups = mappedTrackInfo.getTrackGroups(rendererIdx)
            for (groupIdx in 0 until trackGroups.length) {
                val trackGroup = trackGroups[groupIdx]
                val trackGroupSupportedSet = supportedFromTracks[trackGroup]
                val trackGroupSelectedSet = selectedFromTracks[trackGroup].orEmpty()
                val overrideEntry = overrides[trackGroup]

                for (trackIdx in 0 until trackGroup.length) {
                    val support = mappedTrackInfo.getTrackSupport(rendererIdx, groupIdx, trackIdx)
                    val isSupported = support == C.FORMAT_HANDLED ||
                        (trackGroupSupportedSet != null && trackIdx in trackGroupSupportedSet)
                    if (!isSupported && mappedTrackInfo.getTrackSupport(rendererIdx, groupIdx, trackIdx) != C.FORMAT_UNSUPPORTED_TYPE) {
                        // Keep supported formats; skip unsupported codecs/subtypes
                        if (support != C.FORMAT_HANDLED && support != C.FORMAT_EXCEEDS_CAPABILITIES) {
                            continue
                        }
                    }

                    val format = trackGroup.getFormat(trackIdx)
                    val isSelected = when {
                        overrideEntry != null -> overrideEntry.trackIndices.contains(trackIdx)
                        trackIdx in trackGroupSelectedSet -> true
                        else -> false
                    }
                    rawCandidates.add(
                        buildTrackItem(
                            id = "ts_${rendererIdx}_${groupIdx}_$trackIdx",
                            format = format,
                            isSelected = isSelected,
                            rendererIndex = rendererIdx,
                            groupIndex = groupIdx,
                            trackIndex = trackIdx,
                            trackGroup = trackGroup,
                            playbackProvider = playbackProvider,
                            fallbackLabel = fallbackLabel,
                            ordinalIndex = rawCandidates.size + 1
                        )
                    )
                }
            }
        }
    }

    if (rawCandidates.isEmpty()) {
        currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .forEachIndexed { groupIdx, tracksGroup ->
                val mediaGroup = tracksGroup.mediaTrackGroup
                val overrideEntry = overrides[mediaGroup]
                for (trackIdx in 0 until tracksGroup.length) {
                    if (!tracksGroup.isTrackSupported(trackIdx)) continue
                    val format = tracksGroup.getTrackFormat(trackIdx)
                    val isSelected = if (overrideEntry != null) {
                        overrideEntry.trackIndices.contains(trackIdx)
                    } else {
                        tracksGroup.isTrackSelected(trackIdx)
                    }
                    rawCandidates.add(
                        buildTrackItem(
                            id = "tr_${groupIdx}_$trackIdx",
                            format = format,
                            isSelected = isSelected,
                            rendererIndex = -1,
                            groupIndex = groupIdx,
                            trackIndex = trackIdx,
                            trackGroup = mediaGroup,
                            playbackProvider = playbackProvider,
                            fallbackLabel = fallbackLabel,
                            ordinalIndex = rawCandidates.size + 1
                        )
                    )
                }
            }
    }

    if (rawCandidates.isEmpty()) {
        val fallbackCode = playbackProvider.mapLanguageNameToCode(fallbackLabel)
        return listOf(
            ExoAudioTrackItem(
                id = "default_audio",
                languageCode = fallbackCode,
                languageLabel = fallbackLabel,
                secondaryDetail = "Active stream audio",
                badgeTag = fallbackCode.uppercase(Locale.US),
                isSelected = true
            )
        )
    }

    // If only 1 audio track exists, refine generic "Track 1" fallback with title's truthful label
    val refinedTracks = if (rawCandidates.size == 1 && rawCandidates.first().languageLabel.startsWith("Audio Track")) {
        val single = rawCandidates.first()
        val fallbackCode = playbackProvider.mapLanguageNameToCode(fallbackLabel)
        listOf(
            single.copy(
                languageCode = fallbackCode,
                languageLabel = fallbackLabel,
                badgeTag = fallbackCode.uppercase(Locale.US),
                isSelected = true
            )
        )
    } else {
        rawCandidates.map { item ->
            // When manual override is active, highlight only the explicit track instead of Auto
            if (hasManualAudioOverride) {
                val matchOverride = overrides[item.trackGroup]?.trackIndices?.contains(item.trackIndex) == true
                item.copy(isSelected = matchOverride)
            } else {
                item
            }
        }
    }

    if (refinedTracks.size <= 1) {
        return refinedTracks.map { it.copy(isSelected = true) }
    }

    val preferredLabel = playbackProvider.resolveAudioTrackLabel(preferredLangCode)
    val autoItem = ExoAudioTrackItem(
        id = "auto_audio",
        languageCode = preferredLangCode,
        languageLabel = "Auto ($preferredLabel Preferred)",
        secondaryDetail = "Follows TrackSelector language priority",
        badgeTag = "AUTO",
        isSelected = !hasManualAudioOverride,
        isAutoOption = true
    )

    return listOf(autoItem) + refinedTracks
}

@OptIn(UnstableApi::class)
fun selectAudioTrackWithTrackSelector(
    trackSelector: DefaultTrackSelector,
    track: ExoAudioTrackItem
) {
    val builder = trackSelector.buildUponParameters()
    if (track.isAutoOption || track.trackGroup == null || track.trackIndex < 0) {
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    } else {
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setOverrideForType(TrackSelectionOverride(track.trackGroup, track.trackIndex))
    }
    trackSelector.setParameters(builder)
}

@OptIn(UnstableApi::class)
private fun buildTrackItem(
    id: String,
    format: Format,
    isSelected: Boolean,
    rendererIndex: Int,
    groupIndex: Int,
    trackIndex: Int,
    trackGroup: TrackGroup,
    playbackProvider: PlaybackProvider,
    fallbackLabel: String,
    ordinalIndex: Int
): ExoAudioTrackItem {
    val resolvedCode = resolveNormalizedLangCode(format, playbackProvider, fallbackLabel)
    val resolvedLangLabel = resolveHumanLanguageLabel(format, resolvedCode, playbackProvider, ordinalIndex)
    val channelDesc = formatChannelCountLabel(format.channelCount)
    val codecDesc = formatAudioCodecLabel(format.sampleMimeType, format.codecs)
    val bitrateDesc = if (format.bitrate > 1_000) "${format.bitrate / 1000} kbps" else null
    val customTag = cleanFormatLabel(format.label)?.takeIf {
        !it.equals(resolvedLangLabel, ignoreCase = true)
    }
    val secondary = listOfNotNull(customTag, channelDesc, codecDesc, bitrateDesc)
        .distinct()
        .joinToString(" · ")
        .ifBlank { "Stream audio track #$ordinalIndex" }

    return ExoAudioTrackItem(
        id = id,
        languageCode = resolvedCode,
        languageLabel = resolvedLangLabel,
        secondaryDetail = secondary,
        badgeTag = resolvedCode.uppercase(Locale.US).take(3),
        isSelected = isSelected,
        isAutoOption = false,
        rendererIndex = rendererIndex,
        groupIndex = groupIndex,
        trackIndex = trackIndex,
        trackGroup = trackGroup
    )
}

@OptIn(UnstableApi::class)
private fun resolveNormalizedLangCode(
    format: Format,
    playbackProvider: PlaybackProvider,
    fallbackLabel: String
): String {
    val rawLang = format.language?.trim()?.lowercase(Locale.US).orEmpty()
    if (rawLang.isNotBlank() && rawLang != "und" && rawLang != "unknown" && rawLang != "mul") {
        val base = rawLang.substringBefore("-").substringBefore("_")
        return when (base) {
            "hi", "hin" -> "hi"
            "en", "eng" -> "en"
            "ta", "tam" -> "ta"
            "te", "tel" -> "te"
            "ml", "mal" -> "ml"
            "kn", "kan" -> "kn"
            "pa", "pan" -> "pa"
            "bn", "ben" -> "bn"
            "mr", "mar" -> "mr"
            "ko", "kor" -> "ko"
            "ja", "jpn" -> "ja"
            "es", "spa" -> "es"
            "fr", "fre", "fra" -> "fr"
            "de", "ger", "deu" -> "de"
            "tr", "tur" -> "tr"
            "it", "ita" -> "it"
            "pt", "por" -> "pt"
            "zh", "chi", "zho" -> "zh"
            "ru", "rus" -> "ru"
            "ar", "ara" -> "ar"
            else -> base
        }
    }
    val labelText = format.label.orEmpty()
    if (labelText.isNotBlank()) {
        val mappedFromLabel = playbackProvider.mapLanguageNameToCode(labelText)
        if (mappedFromLabel != "en" || labelText.contains("english", ignoreCase = true)) {
            return mappedFromLabel
        }
    }
    return playbackProvider.mapLanguageNameToCode(fallbackLabel)
}

@OptIn(UnstableApi::class)
private fun resolveHumanLanguageLabel(
    format: Format,
    normalizedCode: String,
    playbackProvider: PlaybackProvider,
    ordinalIndex: Int
): String {
    val rawLang = format.language?.trim()?.lowercase(Locale.US).orEmpty()
    val hasExplicitLang = rawLang.isNotBlank() && rawLang != "und" && rawLang != "unknown" && rawLang != "mul"
    if (hasExplicitLang) {
        val mapped = playbackProvider.resolveAudioTrackLabel(normalizedCode)
        if (mapped.isNotBlank() && !mapped.equals(normalizedCode, ignoreCase = true)) {
            return mapped
        }
        val localeName = Locale.forLanguageTag(rawLang).getDisplayLanguage(Locale.ENGLISH)
            .takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) && !it.equals(rawLang, ignoreCase = true) }
        if (localeName != null) return localeName
    }
    val cleanLbl = cleanFormatLabel(format.label)
    if (cleanLbl != null) {
        val mapped = playbackProvider.resolveAudioTrackLabel(cleanLbl)
        return if (mapped.isNotBlank()) mapped else cleanLbl
    }
    return "Audio Track $ordinalIndex"
}

private fun cleanFormatLabel(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val lower = trimmed.lowercase(Locale.US)
    if (lower == "und" || lower == "unknown" || lower == "audio" || lower == "soundhandler" || lower.startsWith("track ")) {
        return null
    }
    return trimmed
}

private fun formatChannelCountLabel(channelCount: Int): String? = when (channelCount) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1 Surround"
    8 -> "7.1 Surround"
    in 3..16 -> "${channelCount}ch"
    else -> null
}

private fun formatAudioCodecLabel(mimeType: String?, codecs: String?): String? {
    val src = "${mimeType.orEmpty()} ${codecs.orEmpty()}".lowercase(Locale.US)
    return when {
        src.contains("eac3") || src.contains("ec-3") -> "Dolby Digital+"
        src.contains("ac3") || src.contains("ac-3") -> "Dolby Digital"
        src.contains("opus") -> "Opus"
        src.contains("flac") -> "FLAC"
        src.contains("aac") || src.contains("mp4a") -> "AAC"
        src.contains("mpeg") || src.contains("mp3") -> "MP3"
        src.contains("vorbis") -> "Vorbis"
        else -> null
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExoAudioTrackBottomSheet(
    title: String = "Audio Tracks",
    subtitle: String,
    tracks: List<ExoAudioTrackItem>,
    showSearchHindiNextServer: Boolean = false,
    onSelectTrack: (ExoAudioTrackItem) -> Unit,
    onSearchHindiNextServer: () -> Unit = {},
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DeepSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("exo_audio_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = LumGold.copy(alpha = 0.18f),
                    shape = CircleShape
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            tint = LumGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tracks.forEach { track ->
                    val selected = track.isSelected
                    Surface(
                        onClick = { onSelectTrack(track) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) LumGold.copy(alpha = 0.16f) else CardSurface,
                        border = BorderStroke(1.dp, if (selected) LumGold else SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .testTag("exo_audio_track_${track.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (track.badgeTag.isNotBlank()) {
                                Surface(
                                    color = if (selected) LumGold else Color.White.copy(alpha = 0.1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = track.badgeTag,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = if (selected) Color.White else LumYellow,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = if (selected) LumGold else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.languageLabel,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                    ),
                                    color = if (selected) LumYellow else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (track.secondaryDetail.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = track.secondaryDetail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Active audio track",
                                    tint = LumGold,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (showSearchHindiNextServer) {
                    Surface(
                        onClick = onSearchHindiNextServer,
                        shape = RoundedCornerShape(14.dp),
                        color = CardSurface,
                        border = BorderStroke(1.dp, LumGold.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("exo_audio_search_hindi_next")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Search Hindi on Next Server",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LumYellow
                            )
                        }
                    }
                }
            }
        }
    }
}
