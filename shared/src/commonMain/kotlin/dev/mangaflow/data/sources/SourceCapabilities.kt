package dev.mangaflow.data.sources

import dev.mangaflow.data.MangaPage
import dev.mangaflow.data.SourceException
import dev.mangaflow.json.JSONArray

/** Only capabilities implemented by the installed adapter are exposed to the shared UI. */
enum class SourceFeature { DISCOVERY, SEARCH, CATEGORIES, RANKING, ACCOUNT, FAVORITES, COMMENTS }

data class SourceCapabilities(
    val features: Set<SourceFeature> = setOf(SourceFeature.DISCOVERY, SourceFeature.SEARCH),
    val loginRequired: Boolean = false,
    val passwordLogin: Boolean = true,
    val cookieFields: List<String> = emptyList(),
    val credentialLabel: String = "Cookie",
    val websiteLoginDeclared: Boolean = false,
    val registrationFields: List<SourceRegistrationField> = emptyList(),
    val browserAccount: SourceBrowserAccount? = null,
    val authorSearch: SourceSearchCoverage = SourceSearchCoverage.KEYWORD_METADATA,
    val tagSearch: SourceSearchCoverage = SourceSearchCoverage.KEYWORD_METADATA,
    val commentReplies: Boolean = false,
) {
    fun supports(feature: SourceFeature): Boolean = feature in features
}

enum class SourceSearchCoverage { NATIVE_INDEX, CATEGORY_OR_KEYWORD, KEYWORD_METADATA }

/** Reviewed destinations. Opening these pages does not transfer a website session. */
data class SourceBrowserAccount(
    val loginUrl: String,
    val registerUrl: String? = null,
    val registrationHelpUrl: String? = null,
    val credentialSettingsUrl: String? = null,
)

enum class SourceFeedKind { LATEST, EXPLORE, CATEGORY, RANKING }
data class SourceChoice(val id: String, val title: String)
data class SourceFilter(val id: String, val title: String, val choices: List<SourceChoice>, val defaultValue: String = "",
    val multiple: Boolean = false) {
    private fun validSelection(value: String?): List<String>? {
        if (value == null) return null
        val selected = if (multiple) runCatching {
            val array = JSONArray(value)
            require(array.length() <= choices.size)
            (0 until array.length()).map { array.getString(it) }
        }.getOrNull() ?: return null else listOf(value)
        if (selected.distinct().size != selected.size || selected.any { id -> choices.none { it.id == id } }) return null
        return choices.filter { it.id in selected }.map { it.id }
    }
    fun accepts(value: String): Boolean = validSelection(value) != null
    fun normalize(value: String? = null): String {
        val ids = validSelection(value) ?: validSelection(defaultValue)
            ?: if (multiple) emptyList() else choices.take(1).map { it.id }
        return if (multiple) JSONArray(ids).toString() else ids.firstOrNull().orEmpty()
    }
    fun selectedIds(value: String?): Set<String> = validSelection(normalize(value)).orEmpty().toSet()
}
/** A source advertises registration only when its current native request contract is implemented. */
data class SourceRegistrationField(val id: String, val title: String, val secret: Boolean = false,
    val choices: List<SourceChoice> = emptyList())
data class SourceRegistrationRequest(val values: Map<String, String>, val confirmedAdult: Boolean, val acceptedTerms: Boolean)

data class SourceSetting(val key: String, val title: String, val value: String,
    val type: String = "input", val choices: List<SourceChoice> = emptyList())
data class SourceFeed(val id: String, val title: String, val kind: SourceFeedKind = SourceFeedKind.EXPLORE,
    val filters: List<SourceFilter> = emptyList())
data class SourceBrowseRequest(val feedId: String = "latest", val page: Int = 0,
    val options: List<String> = emptyList())
data class SourceAccountState(val signedIn: Boolean = false, val displayName: String = "",
    val hasCredentials: Boolean = signedIn,
    /** Local operation generation, independent of a provider's optional display name. */
    val revision: Long = 0L)
data class SourceFavoriteFolder(val id: String, val title: String)
data class SourceComment(val id: String, val author: String, val content: String,
    val avatar: String = "", val time: String = "", val likes: Int = 0,
    val replyCount: Int? = null, val inlineReplies: List<SourceComment> = emptyList())
data class SourceCommentPage(val items: List<SourceComment>, val hasMore: Boolean = false)

internal fun unsupportedSourceFeature(): Nothing = throw SourceException("此来源未提供这项能力。")
