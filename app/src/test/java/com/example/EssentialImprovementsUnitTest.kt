package com.example

import com.example.data.download.DownloadRepository
import com.example.model.MediaItem
import com.example.model.MediaType
import com.example.ui.components.formatFriendlyErrorMessage
import com.example.ui.screens.filterSearchCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EssentialImprovementsUnitTest {

    private val sampleCatalog = listOf(
        MediaItem(
            id = "tt100001",
            imdbId = "tt100001",
            mediaType = MediaType.MOVIE,
            title = "Kalki Action",
            overview = "Action sci-fi epic.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.4,
            releaseYear = "2025",
            genres = listOf("Action", "Sci-Fi"),
            isHindiDubbed = true,
            audioBadge = "Hindi",
            originalLanguage = "hi",
            spokenLanguages = listOf("Hindi", "English")
        ),
        MediaItem(
            id = "tt100002",
            imdbId = "tt100002",
            mediaType = MediaType.SERIES,
            title = "Tokyo Mystery",
            overview = "Anime mystery thriller.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.7,
            releaseYear = "2024",
            genres = listOf("Animation", "Mystery"),
            isHindiDubbed = false,
            audioBadge = "Eng",
            originalLanguage = "ja",
            spokenLanguages = listOf("Japanese", "English")
        ),
        MediaItem(
            id = "tt100003",
            imdbId = "tt100003",
            mediaType = MediaType.MOVIE,
            title = "Old Classic Drama",
            overview = "Timeless classic drama.",
            posterUrl = "",
            backdropUrl = "",
            rating = 9.0,
            releaseYear = "1994",
            genres = listOf("Drama"),
            isHindiDubbed = false,
            audioBadge = "Eng",
            originalLanguage = "en",
            spokenLanguages = listOf("English")
        ),
        MediaItem(
            id = "tt100004",
            imdbId = "tt100004",
            mediaType = MediaType.SERIES,
            title = "Seoul Thriller",
            overview = "Korean series.",
            posterUrl = "",
            backdropUrl = "",
            rating = 8.1,
            releaseYear = "2021",
            genres = listOf("Thriller", "Drama"),
            isHindiDubbed = true,
            audioBadge = "Hindi",
            originalLanguage = "ko",
            spokenLanguages = listOf("Korean", "Hindi")
        )
    )

    @Test
    fun parseAudioLabelFromKey_extractsCorrectLanguageLabel() {
        assertEquals("Hindi", DownloadRepository.parseAudioLabelFromKey("movie_tt550_hindi_480p"))
        assertEquals("English", DownloadRepository.parseAudioLabelFromKey("movie_tt550_english_720p"))
        assertEquals("Original Audio", DownloadRepository.parseAudioLabelFromKey("series_tt999_s1_e2_original_480p"))
        assertEquals("Japanese", DownloadRepository.parseAudioLabelFromKey("series_tt777_japanese_720p"))
        assertEquals("Korean", DownloadRepository.parseAudioLabelFromKey("series_tt888_korean_480p"))
    }

    @Test
    fun filterSearchCatalog_filtersByTypeLanguageGenreAndYear() {
        val moviesOnly = filterSearchCatalog(sampleCatalog, typeFilter = "Movies")
        assertEquals(listOf("tt100001", "tt100003"), moviesOnly.map { it.id })

        val seriesOnly = filterSearchCatalog(sampleCatalog, typeFilter = "Web Series")
        assertEquals(listOf("tt100002", "tt100004"), seriesOnly.map { it.id })

        val hindiOnly = filterSearchCatalog(sampleCatalog, languageFilter = "Hindi")
        assertEquals(listOf("tt100001", "tt100004"), hindiOnly.map { it.id })

        val animeOnly = filterSearchCatalog(sampleCatalog, genreFilter = "Anime")
        assertEquals(listOf("tt100002"), animeOnly.map { it.id })

        val sciFi2025 = filterSearchCatalog(sampleCatalog, genreFilter = "Sci-Fi", yearFilter = "2025+")
        assertEquals(listOf("tt100001"), sciFi2025.map { it.id })

        val year2024 = filterSearchCatalog(sampleCatalog, yearFilter = "2024")
        assertEquals(listOf("tt100002"), year2024.map { it.id })

        val range2020 = filterSearchCatalog(sampleCatalog, yearFilter = "2020-2023")
        assertEquals(listOf("tt100004"), range2020.map { it.id })

        val classic = filterSearchCatalog(sampleCatalog, yearFilter = "Classic")
        assertEquals(listOf("tt100003"), classic.map { it.id })
    }

    @Test
    fun formatFriendlyErrorMessage_convertsRawExceptionsIntoClearMessages() {
        assertTrue(
            formatFriendlyErrorMessage("java.net.UnknownHostException: Unable to resolve host")
                .contains("No internet connection", ignoreCase = true)
        )
        assertTrue(
            formatFriendlyErrorMessage("java.net.SocketTimeoutException: timeout")
                .contains("too long to respond", ignoreCase = true)
        )
        assertTrue(
            formatFriendlyErrorMessage("HTTP 503 Service Unavailable")
                .contains("temporarily busy", ignoreCase = true)
        )
        assertTrue(
            formatFriendlyErrorMessage("")
                .contains("temporarily unavailable", ignoreCase = true)
        )
    }
}
