package com.muhnpacedirect.egghead

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.muhnpacedirect.EditResearch
import com.muhnpacedirect.EditResearchRegistry
import com.muhnpacedirect.MuhnPaceProvider
import com.muhnpacedirect.SeriesCatalogue
import com.muhnpacedirect.originalEpisodeLabel
import org.json.JSONArray

internal class ReworkProvider(
    private val catalogue: ExpansionCatalogue = ExpansionCatalogue(),
    private val adapter: PixeldrainDubAdapter = PixeldrainDubAdapter(),
) : MuhnPaceProvider() {
    private val legacyEdits by lazy { EditResearchRegistry.entries.associateBy { it.fileId } }
    private val expansionByUrl = catalogue.availableEpisodes.associateBy { "$seriesUrl/${it.key}" }

    private val arcNames = SeriesCatalogue.arcs.filterNot {
        it.listId == WANO_ACT_3 || it.listId == FISHMAN_ALTERNATE
    }.associate { arc ->
        displaySeason(arc.listId, arc.season) to when (arc.listId) {
            WANO_ACTS_1_2 -> "Wano Arc"
            "jVhFqouN" -> "Post-Enies Lobby Arc"
            "MH7AQkgr" -> "Post-War Arc"
            "ZQhstabS" -> "Fish-Man Island Arc"
            else -> "${arc.seasonTitle} Arc"
        }
    } + catalogue.availableEpisodes.map { it.season }.distinct().associateWith {
        ExpansionMetadata.seasonNames.getValue(it)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val term = query.trim()
        val matchesArc = term.isNotEmpty() && arcNames.values.any { it.contains(term, ignoreCase = true) }
        return if (matchesArc) listOf(seriesSearchResponse()) else super.search(query)
    }

    override suspend fun seriesFromFiles(
        url: String,
        filesByCollection: Map<String, JSONArray>,
    ): TvSeriesLoadResponse? = super.seriesFromFiles(url, filesByCollection)?.apply {
        plot = "${SeriesCatalogue.DESCRIPTION} One Pace edits cover Reverie, the opening of Wano and Muhn Pace edits that were deleted. " +
            "Egghead features One Pace, Kuma Cut and Shaved Egghead edits."
        // Gap fills join existing seasons, so the combined list is sorted into viewing order.
        val legacyEpisodes = episodes.mapNotNull { legacy ->
            val fileId = legacy.data.substringAfterLast('/')
            // Only this reviewed second copy of Fish-Man edit 15 is hidden.
            if (fileId == FISHMAN_DUPLICATE) return@mapNotNull null
            val edit = legacyEdits[fileId]
            if (edit == null) {
                // An unreviewed file has no approved catalogue or playback identity.
                Log.w("MuhnPace", "Unreviewed Pixeldrain file $fileId at S${legacy.season} E${legacy.episode}")
                return@mapNotNull null
            }
            legacy.apply {
                name = legacyTitle(name.orEmpty(), edit)
                if (edit.collectionId == WANO_ACTS_1_2 || edit.collectionId == WANO_ACT_3) {
                    // Wano positions equal Muhn Pace edit numbers: One Pace Wano 01–04 take 1–4,
                    // and 31–70 stay free for the unreleased middle of the arc.
                    season = ExpansionMetadata.WANO_SEASON
                    episode = edit.editNumber
                }
            }
        }
        episodes = (legacyEpisodes + expansionByUrl.filterValues { story ->
            !supersededByLegacy(story, legacyEpisodes)
        }.map { (route, story) ->
            val release = reviewedReleases[story.key]
            newEpisode(route) {
                season = story.season
                episode = story.number
                name = titleWithCoverage(story.title, story.originalEpisodes)
                description = release?.synopsis
                posterUrl = release?.thumbnailUrl
            }
        }).sortedWith(compareBy({ it.season }, { it.episode }))
        seasonNames = arcNames.toSortedMap().map { (season, title) -> SeasonData(season, title, displaySeason = null) }
    }

    private fun supersededByLegacy(story: ExpansionEpisode, legacy: List<Episode>): Boolean {
        val replaced = ExpansionMetadata.replacedMuhnPaceFiles[story.key]
        return legacy.any {
            (it.season == story.season && it.episode == story.number) ||
                (replaced != null && it.data.substringAfterLast('/') == replaced)
        }
    }

    private fun titleWithCoverage(title: String, numbers: List<Int>): String {
        val label = if (numbers.size == 1) "Episode" else "Episodes"
        return "$title • $label ${originalEpisodeLabel(numbers).replace('-', '–')}"
    }

    internal fun legacyTitle(title: String, edit: EditResearch): String {
        val accepted = edit.acceptedEpisodes
        if (accepted.isNotEmpty()) {
            // V7 emits coverage only after its filename, edit number and hash checks.
            val suffix = " - ${originalEpisodeLabel(accepted)}"
            return if (title.endsWith(suffix)) titleWithCoverage(title.removeSuffix(suffix), accepted) else title
        }
        if (edit.collectionId != WANO_ACT_3 || title != edit.displayTitle) return title
        // V7 matched the selected source. Discard Phase 4B's provisional label even if it looks valid.
        val storyTitle = title.replace(PROVISIONAL_SUFFIX, "")
        val numbers = reviewedWanoCoverage[edit.fileId to edit.sourceSha256] ?: return storyTitle
        return titleWithCoverage(storyTitle, numbers)
    }

    private companion object {
        const val FISHMAN_ALTERNATE = "kuoQYqfR"
        const val FISHMAN_DUPLICATE = "DujFEHwH"
        const val WANO_ACTS_1_2 = "QZw3Ejpy"
        const val WANO_ACT_3 = "sF9stHJo"

        // Reverie takes season 15, so the Muhn Pace Wano collection is listed as season 16.
        fun displaySeason(listId: String, season: Int) =
            if (listId == WANO_ACTS_1_2) ExpansionMetadata.WANO_SEASON else season
        val PROVISIONAL_SUFFIX = Regex(""" - [0-9]+(?:[-–][0-9]+)?(?:, [0-9]+(?:[-–][0-9]+)?)*$""")
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val story = expansionByUrl[data]
        if (story == null) {
            // Direct routes belong to v7 episodes. A new file must pass its own source review.
            if (data.substringAfterLast('/') !in legacyEdits) return false
            return super.loadLinks(data, isCasting, subtitleCallback, callback)
        }
        if (isCasting) return false
        for (file in catalogue.choices(story)) {
            val link = adapter.resolve(file, name, ExpansionMetadata.minQuality(story.key)) ?: continue
            callback(link)
            return true
        }
        return false
    }
}
