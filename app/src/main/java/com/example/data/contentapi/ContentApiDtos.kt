package com.example.data.contentapi

import com.squareup.moshi.JsonClass

/**
 * Verified Moshi DTOs for the `wefeed-h5api-bff` Content API.
 * All fields are nullable; missing values stay null/missing without fabricated defaults.
 */
@JsonClass(generateAdapter = true)
data class ContentApiEnvelope<T>(
    val code: Int? = null,
    val message: String? = null,
    val data: T? = null
)

@JsonClass(generateAdapter = true)
data class AppPackageConfigDataDto(
    val appName: String? = null,
    val appVersion: String? = null,
    val appVersionCode: Int? = null
)

@JsonClass(generateAdapter = true)
data class ContentImageDto(
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@JsonClass(generateAdapter = true)
data class ContentDubDto(
    val subjectId: String? = null,
    val lanName: String? = null,
    val lanCode: String? = null,
    val detailPath: String? = null,
    val type: Int? = null,
    val original: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class DetailStaffDto(
    val staffId: String? = null,
    val staffType: Int? = null,
    val name: String? = null,
    val character: String? = null,
    val avatarUrl: String? = null,
    val detailPath: String? = null
)

@JsonClass(generateAdapter = true)
data class ResourceResolutionDto(
    val resolution: Int? = null,
    val epNum: Int? = null
)

@JsonClass(generateAdapter = true)
data class ResourceSeasonDto(
    val se: Int? = null,
    val maxEp: Int? = null,
    val allEp: String? = null,
    val resolutions: List<ResourceResolutionDto>? = null
)

@JsonClass(generateAdapter = true)
data class DetailResourceDto(
    val seasons: List<ResourceSeasonDto>? = null,
    val source: String? = null,
    val uploadBy: String? = null
)

@JsonClass(generateAdapter = true)
data class SubjectDetailDataDto(
    val subject: ContentSubjectDto? = null,
    val stars: List<DetailStaffDto>? = null,
    val resource: DetailResourceDto? = null
)

@JsonClass(generateAdapter = true)
data class ContentSubjectDto(
    val subjectId: String? = null,
    val subjectType: Int? = null,
    val title: String? = null,
    val description: String? = null,
    val releaseDate: String? = null,
    val duration: Int? = null,
    val genre: String? = null,
    val cover: ContentImageDto? = null,
    val stills: ContentImageDto? = null,
    val countryName: String? = null,
    val imdbRatingValue: String? = null,
    val detailPath: String? = null,
    val hasResource: Boolean? = null,
    val dubs: List<ContentDubDto>? = null,
    val staffList: List<DetailStaffDto>? = null,
    val subtitles: String? = null
)

@JsonClass(generateAdapter = true)
data class TrendingDataDto(
    val subjectList: List<ContentSubjectDto>? = null,
    val subjects: List<ContentSubjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class EveryoneSearchTermDto(
    val title: String? = null
)

@JsonClass(generateAdapter = true)
data class HotSearchGroupDto(
    val category: String? = null,
    val name: String? = null,
    val items: List<ContentSubjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class EveryoneSearchDataDto(
    val everyoneSearch: List<EveryoneSearchTermDto>? = null,
    val hot: List<HotSearchGroupDto>? = null
)

@JsonClass(generateAdapter = true)
data class SearchSuggestRequestDto(
    val keyword: String,
    val perPage: Int = 10
)

@JsonClass(generateAdapter = true)
data class SearchSuggestItemDto(
    val type: Int? = null,
    val word: String? = null,
    val subject: ContentSubjectDto? = null
)

@JsonClass(generateAdapter = true)
data class SearchSuggestDataDto(
    val items: List<SearchSuggestItemDto>? = null,
    val keyword: String? = null
)

@JsonClass(generateAdapter = true)
data class SubjectSearchRequestDto(
    val keyword: String,
    val page: Int = 1,
    val perPage: Int = 20,
    val subjectType: Int = 0,
    val query: String? = null
)

@JsonClass(generateAdapter = true)
data class SubjectSearchDataDto(
    val items: List<ContentSubjectDto>? = null,
    val subjectList: List<ContentSubjectDto>? = null,
    val subjects: List<ContentSubjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class DetailRecDataDto(
    val items: List<ContentSubjectDto>? = null,
    val subjects: List<ContentSubjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class PlayAudioTrackDto(
    val id: String? = null,
    val lanName: String? = null,
    val lanCode: String? = null,
    val url: String? = null
)

@JsonClass(generateAdapter = true)
data class PlayStreamDto(
    val id: String? = null,
    val streamId: String? = null,
    val resourceId: String? = null,
    val format: String? = null,
    val streamType: String? = null,
    val url: String? = null,
    val streamUrl: String? = null,
    val resolutions: String? = null,
    val quality: String? = null,
    val size: String? = null,
    val duration: Long? = null,
    val codecName: String? = null,
    val signCookie: String? = null,
    val signHeaderKey: String? = null,
    val vipLocked: Boolean? = null,
    val audioTracks: List<PlayAudioTrackDto>? = null
)

@JsonClass(generateAdapter = true)
data class PlayDataDto(
    val streams: List<PlayStreamDto>? = null,
    val hls: List<PlayStreamDto>? = null,
    val dash: List<PlayStreamDto>? = null,
    val downloads: List<PlayStreamDto>? = null,
    val downloadsList: List<PlayStreamDto>? = null,
    val streamUrl: String? = null,
    val streamType: String? = null,
    val streamId: String? = null,
    val resourceId: String? = null,
    val qualities: List<String>? = null,
    val resolutions: List<String>? = null,
    val freeNum: Int? = null,
    val limited: Boolean? = null,
    val limitedCode: String? = null,
    val hasResource: Boolean? = null,
    val vipLocked: Boolean? = null,
    val codecPriority: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class CaptionItemDto(
    val id: String? = null,
    val lan: String? = null,
    val language: String? = null,
    val lanName: String? = null,
    val url: String? = null,
    val size: String? = null,
    val delay: Long? = null
)

@JsonClass(generateAdapter = true)
data class CaptionDataDto(
    val captions: List<CaptionItemDto>? = null,
    val extCaptions: List<CaptionItemDto>? = null,
    val subtitles: List<CaptionItemDto>? = null,
    val subs: List<CaptionItemDto>? = null
)
