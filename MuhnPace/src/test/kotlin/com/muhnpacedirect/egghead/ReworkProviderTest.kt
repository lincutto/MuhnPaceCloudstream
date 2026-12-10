package com.muhnpacedirect.egghead

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.muhnpacedirect.EditResearchRegistry
import com.muhnpacedirect.MuhnPaceProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReworkProviderTest {
    private val first = ExpansionMetadata.egghead.first()
    // Offline transport fixtures only. No fixture file is registered in the shipped provider.
    private val file = ApprovedFile(SourceType.ONE_PACE, "testFixture", "a".repeat(64), setOf("en"), first.originalEpisodes, 1080)

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.bufferedReader().use { it.readText() }

    private val savedFiles by lazy {
        val collections = JSONObject(resource("catalogue-2026-11-14.json")).getJSONArray("collections")
        (0 until collections.length()).map(collections::getJSONObject)
            .associate { it.getString("id") to it.getJSONArray("files") }
    }

    private suspend fun MuhnPaceProvider.savedSeries(files: Map<String, JSONArray> = savedFiles) =
        seriesFromFiles(seriesUrl, files)!!

    @Test
    fun productionPluginRegistersTheExpandedCatalogueAtTheExistingRoute() = runBlocking {
        val plugin = com.muhnpacedirect.MuhnPacePlugin().apply { filename = "test/MuhnPace.cs3" }
        try {
            plugin.load()
            val api = APIHolder.getApiFromNameNull("Muhn Pace Rework (by lincutto)") as ReworkProvider
            assertEquals(plugin.filename, api.sourcePlugin)
            assertEquals("https://pixeldrain.dev/muhnpace/one-piece", api.seriesUrl)
            assertEquals(342, api.savedSeries().episodes.size)
            val oldUrl = "https://pixeldrain.com/muhnpace/one-piece"
            assertEquals(oldUrl, api.seriesFromFiles(oldUrl, savedFiles)!!.uniqueUrl)
            for (host in listOf("pixeldrain.dev", "pixeldrain.com")) {
                val arc = api.loadFromFiles("https://$host/l/f8HTXmAk", savedFiles.getValue("f8HTXmAk"))!!
                assertEquals(48, arc.episodes.size)
                assertEquals("https://$host/l/f8HTXmAk", arc.uniqueUrl)
            }
        } finally {
            APIHolder.allProviders.filter { it.sourcePlugin == plugin.filename }
                .forEach { APIHolder.removePluginMapping(it); APIHolder.allProviders.remove(it) }
        }
    }

    @Test
    fun reviewedStoryOrderAndUnreleasedSeason() {
        val rows = ExpansionMetadata.egghead
        assertEquals(ExpansionMetadata.gapFills + rows, ExpansionMetadata.episodes)
        assertEquals((1..45).toList(), rows.map { it.number })
        assertEquals(setOf(17), rows.map { it.season }.toSet())
        assertEquals((1086..1155).toSet(), rows.flatMap { it.originalEpisodes }.toSet())
        assertEquals((1086..1130).toSet(), rows.take(22).flatMap { it.originalEpisodes }.toSet())
        assertEquals(listOf(1108, 1110, 1111), rows[11].originalEpisodes)
        assertEquals(listOf(1129, 1130), rows[21].originalEpisodes)
        assertEquals(listOf(1131), rows[22].originalEpisodes)
        assertEquals(listOf(1137, 1138), rows[28].originalEpisodes)
        assertEquals(listOf(1139, 1140), rows[29].originalEpisodes)
        assertEquals((1141..1155).toList(), rows.filter { it.preferred == SourceType.ORIGINAL }.map { it.originalEpisodes.single() })
        val catalogue = ExpansionCatalogue()
        assertEquals(ExpansionMetadata.gapFills + rows.take(30), catalogue.availableEpisodes)
        for (story in catalogue.availableEpisodes) {
            val source = catalogue.choices(story).single()
            assertEquals(story.preferred, source.type)
            assertEquals(story.originalEpisodes, source.originalEpisodes)
        }
        assertEquals(catalogue.availableEpisodes.map { it.key }.toSet(), reviewedReleases.keys)
        assertEquals(30, reviewedEggheadReleases.values.map { it.file.id }.toSet().size)
        assertEquals(71, reviewedReleases.values.map { it.file.id }.toSet().size)
        // The catalogue minimum: every reviewed file is an English dub of at least 1080p, except the named Wano 31–39 exceptions.
        assertTrue(reviewedReleases.values.all { it.file.audioTracks == setOf("en") })
        assertEquals(ExpansionMetadata.below1080Exceptions, reviewedReleases.filterValues { it.file.quality < MIN_QUALITY }.keys)
        assertEquals((31..39).map { "16/$it" }.toSet(), ExpansionMetadata.below1080Exceptions)
        assertTrue(reviewedReleases.filterKeys { it in ExpansionMetadata.below1080Exceptions }.values.all { it.file.quality == 720 })
        assertTrue(reviewedReleases.filterKeys { it !in ExpansionMetadata.below1080Exceptions }.values.all { it.file.quality >= MIN_QUALITY })
    }

    @Test
    fun stableSlotsRequireEnglishAndCompleteCoverage() {
        val sources = SourceType.entries.reversed().map { file.copy(type = it) }
        val partial = file.copy(type = SourceType.ORIGINAL, originalEpisodes = listOf(1086))
        val japanese = file.copy(audioTracks = setOf("ja"))
        val dual = file.copy(audioTracks = setOf("ja", "en"))
        val lowRes = file.copy(quality = 720)
        val unknownRes = file.copy(quality = Qualities.Unknown.value)
        val third = ExpansionMetadata.egghead[2]
        val catalogue = ExpansionCatalogue(mapOf(first.key to (sources + listOf(partial, japanese, dual, lowRes, unknownRes)),
            third.key to listOf(file.copy(originalEpisodes = third.originalEpisodes))))
        assertEquals(SourceType.entries, catalogue.choices(first).map { it.type })
        assertEquals(listOf(first, third), catalogue.availableEpisodes)
        assertTrue(ExpansionCatalogue(mapOf("17/2" to sources)).choices(first).isEmpty())
        // A file below 1080p never becomes a choice, and the adapter refuses it even if one were passed in.
        assertTrue(ExpansionCatalogue(mapOf(first.key to listOf(lowRes, unknownRes))).choices(first).isEmpty())
        assertNull(runBlocking { PixeldrainDubAdapter { _, _ -> error("no request for a sub-1080p file") }.resolve(lowRes, "t") })
        // Only the named Wano 31–39 exceptions accept 720p, and nothing lower. Their minimum does not leak to other keys.
        val exception = ExpansionMetadata.gapFills.single { it.key == "16/31" }
        assertEquals(720, ExpansionMetadata.minQuality(exception.key))
        assertEquals(MIN_QUALITY, ExpansionMetadata.minQuality("16/30"))
        assertEquals(MIN_QUALITY, ExpansionMetadata.minQuality("16/40"))
        assertEquals(MIN_QUALITY, ExpansionMetadata.minQuality(first.key))
        val exceptionFile = file.copy(originalEpisodes = exception.originalEpisodes, quality = 720)
        assertEquals(listOf(exceptionFile), ExpansionCatalogue(mapOf(exception.key to listOf(exceptionFile, exceptionFile.copy(quality = 480),
            exceptionFile.copy(quality = Qualities.Unknown.value)))).choices(exception))
        assertTrue(ExpansionCatalogue(mapOf(first.key to listOf(file.copy(originalEpisodes = first.originalEpisodes, quality = 720)))).choices(first).isEmpty())
        assertNull(runBlocking { PixeldrainDubAdapter { _, _ -> error("no request") }.resolve(exceptionFile.copy(quality = 480), "t", 720) })
    }

    private fun info(source: ApprovedFile = file) = JSONObject().put("success", true).put("id", source.id).put("hash_sha256", source.sha256)
        .put("mime_type", "video/mp4").put("size", 1024L).put("availability", "").put("abuse_type", "")
        .put("can_download", true).put("allow_video_player", true)

    private fun response(url: String, code: Int, body: ByteArray, mime: String = "application/json"): Response =
        Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1)
            .code(code).message("fixture").header("Content-Type", mime).header("Content-Range", "bytes 0-11/1024")
            .body(body.toResponseBody()).build()

    @Test
    fun playbackReturnsOneNativeEnglishLinkAfterAnEquivalentFallback() = runBlocking {
        val preferred = file.copy(type = SourceType.MUHN_PACE, id = "fixtureUnavailable")
        val catalogue = ExpansionCatalogue(mapOf(first.key to listOf(file, preferred)))
        val requested = mutableListOf<String>()
        val adapter = PixeldrainDubAdapter { url, headers ->
            requested += url
            when {
                url.endsWith("/${preferred.id}/info") -> response(url, 403, byteArrayOf())
                url.endsWith("/info") -> {
                    assertTrue(headers.isEmpty())
                    response(url, 200, info().toString().toByteArray())
                }
                else -> {
                    assertEquals(mapOf("Range" to "bytes=0-11"), headers)
                    response(url, 206, byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(), "video/mp4")
                }
            }
        }
        val provider = ReworkProvider(catalogue, adapter)
        val links = mutableListOf<ExtractorLink>()
        assertTrue(provider.loadLinks("${provider.seriesUrl}/17/1", false, {}, links::add))
        val url = "https://pixeldrain.dev/api/file/${file.id}"
        assertEquals(listOf("https://pixeldrain.dev/api/file/${preferred.id}/info", "$url/info", url), requested)
        val link = links.single()
        assertEquals(provider.name, link.source)
        assertEquals("One Pace • English dub", link.name)
        assertEquals(ExtractorLinkType.VIDEO, link.type)
        assertEquals(url, link.url)
        assertTrue(link.headers.isEmpty())
    }

    @Test
    fun restrictionsUnexpectedMediaAndNetworkFailuresEmitNothing() = runBlocking {
        val cases = listOf(info().put("availability", "hotlink_detected"), info().put("can_download", false),
            info().put("allow_video_player", false), info().put("id", "wrongFixture"),
            info().put("hash_sha256", "b".repeat(64)), info().put("mime_type", "text/html"),
            info().put("abuse_type", "copyright"), JSONObject())
        for (row in cases) {
            val adapter = PixeldrainDubAdapter { url, _ ->
                assertTrue(url.endsWith("/info"))
                response(url, 200, row.toString().toByteArray())
            }
            assertNull(adapter.resolve(file, "test"))
        }
        for (code in listOf(200, 206, 302, 403, 429)) {
            val adapter = PixeldrainDubAdapter { url, _ ->
                if (url.endsWith("/info")) response(url, 200, info().toString().toByteArray())
                else response(url, code, "not an MP4!!".toByteArray(), "video/mp4")
            }
            assertNull(adapter.resolve(file, "test"))
        }
        assertNull(PixeldrainDubAdapter { _, _ -> throw IOException("offline") }.resolve(file, "test"))
        assertNull(PixeldrainDubAdapter { _, _ -> error("must not request media") }
            .resolve(file.copy(audioTracks = setOf("ja")), "test"))
    }

    @Test
    fun shippedProviderRejects1155UnapprovedFilesAndUnlistedRoutes() = runBlocking {
        val provider = ReworkProvider(adapter = PixeldrainDubAdapter { _, _ -> error("unexpected network") })
        val urls = listOf("https://anikoto.wtf/one-piece-episode-1155/", "${provider.seriesUrl}/17/45",
            "${provider.seriesUrl}/17/31", "${provider.seriesUrl}/18/1", "https://pixeldrain.dev/api/file/HZ9VRHCV")
        assertFalse(provider.loadLinks("${provider.seriesUrl}/17/1", true, {}, { fail("unexpected cast link") }))
        for (url in urls) assertFalse(provider.loadLinks(url, false, {}, { fail("unexpected link") }))
        assertNull(provider.load("https://pixeldrain.dev/muhnpace-egghead-dev/one-piece"))
    }

    @Test
    fun productionHomeAndCataloguePreserveReviewedTitlesIdentitiesAndLinks() = runBlocking {
        val provider = ReworkProvider()
        val original = MuhnPaceProvider().savedSeries()
        val result = provider.savedSeries()
        val page = provider.mainPage.single()
        val card = provider.getMainPage(1, MainPageRequest(page.name, page.data, page.horizontalImages)).items.single().list.single()
        assertEquals(provider.seriesUrl, card.url)
        assertEquals(card.url, provider.search("one piece").single().url)
        assertEquals(provider.name, card.apiName)
        assertEquals(card.url, result.uniqueUrl)
        assertEquals(original.uniqueUrl, result.uniqueUrl)
        assertEquals(original.apiName, result.apiName)
        assertEquals(original.posterUrl, result.posterUrl)
        assertEquals(original.backgroundPosterUrl, result.backgroundPosterUrl)
        val seasons = result.seasonNames!!.associateBy { it.season }
        assertEquals((1..9).toList() + (11..17), seasons.keys.toList())
        assertTrue(seasons.values.all { it.name!!.contains(" Arc") && it.displaySeason == null })
        assertEquals("Reverie Arc", seasons.getValue(15).name)
        assertEquals("Wano Arc", seasons.getValue(16).name)
        assertEquals("Egghead Arc", seasons.getValue(17).name)
        assertEquals(card.url, provider.search("Wano Arc").single().url)
        assertEquals(card.url, provider.search("Reverie").single().url)
        assertEquals(card.url, provider.search("egghead").single().url)

        val frozen = JSONArray(resource("v3-episode-contract.json"))
        val expansionRoute = "${provider.seriesUrl}/"
        val legacy = result.episodes.filterNot { it.data.startsWith(expansionRoute) }
        val before = (0 until frozen.length()).map(frozen::getJSONObject)
        val retained = before.filterNot { it.getString("file_id") == "DujFEHwH" }
        val originalsByRoute = original.episodes.associateBy { it.data }
        assertEquals(274, before.size)
        assertEquals(before.map { it.getString("file_id") }, original.episodes.map { it.data.substringAfterLast('/') })
        assertEquals(before.map { it.getString("file_id") }.sorted(), EditResearchRegistry.entries.map { it.fileId }.sorted())
        assertEquals(273, legacy.size)
        assertEquals(retained.map { it.getString("file_id") }, legacy.map { it.data.substringAfterLast('/') })
        assertEquals(342, result.episodes.size)
        assertEquals(result.episodes.sortedWith(compareBy({ it.season }, { it.episode })), result.episodes)
        assertTrue(legacy.none { it.season == 15 })
        assertEquals((5..30).toList() + (71..95), legacy.filter { it.season == 16 }.map { it.episode })
        assertEquals(result.episodes.size, result.episodes.map { it.data }.toSet().size)
        assertEquals(result.episodes.size, result.episodes.map { it.season to it.episode }.toSet().size)
        legacy.forEachIndexed { index, ep ->
            val row = retained[index]
            val season = row.getInt("season")
            val number = row.getInt("episode")
            val old = originalsByRoute.getValue(ep.data)
            assertEquals(row.getString("name"), old.name)
            // Contract seasons 15 and 16 are Muhn Pace Wano 05–30 and 71–95, now listed by edit number.
            assertEquals(if (season >= 15) 16 else season, ep.season)
            assertEquals(when (season) { 15 -> number + 4; 16 -> number + 70; else -> number }, ep.episode)
            assertEquals("https://pixeldrain.dev/api/file/${row.getString("file_id")}", ep.data)
            assertEquals(old.data, ep.data)
            assertEquals(old.description, ep.description)
            assertEquals(old.posterUrl, ep.posterUrl)
            val title = old.name!!.substringBeforeLast(" - ")
            val coverage = old.name!!.substringAfterLast(" - ")
            if (season == 16) {
                // The independent Wano fixture checks these numbers. V7 stores a provisional range here.
                assertEquals(title, ep.name!!.substringBeforeLast(" • "))
            } else {
                val expected = if (coverage.all(Char::isDigit)) "$title • Episode $coverage"
                    else "$title • Episodes ${coverage.replace('-', '–')}"
                assertEquals(expected, ep.name)
            }
            val links = mutableListOf<ExtractorLink>()
            assertTrue(provider.loadLinks(ep.data, false, {}, links::add))
            assertEquals(ep.data, links.single().url)
            assertEquals(ExtractorLinkType.VIDEO, links.single().type)
        }

        val egghead = result.episodes.filter { it.season == 17 }
        assertEquals((1..30).toList(), egghead.map { it.episode })
        assertEquals("New Emperors • Episodes 1086–1088", egghead.first().name)
        assertEquals("Future Island Egghead • Episodes 1089–1090", egghead[2].name)
        assertEquals("Escape Limit • Episodes 1108, 1110–1111", egghead[11].name)
        assertEquals(30, egghead.map { it.description }.toSet().size)
        assertEquals(30, egghead.map { it.posterUrl }.toSet().size)
        for (ep in egghead) {
            val release = reviewedEggheadReleases.getValue("17/${ep.episode}")
            assertEquals("${provider.seriesUrl}/17/${ep.episode}", ep.data)
            assertEquals(release.synopsis, ep.description)
            assertEquals(release.thumbnailUrl, ep.posterUrl)
            if (ep.episode!! <= 22) {
                assertEquals(release.releaseName.substringAfter(" - "), ep.name!!.substringBefore(" • "))
            }
        }

        // Missing remote files must not shift saved keys on either side of the Wano join.
        val subset = savedFiles.toMutableMap()
        for ((list, missing) in mapOf("QZw3Ejpy" to "6dQ6oqti", "ZQhstabS" to "A7NRZuaf")) {
            val rows = savedFiles.getValue(list)
            subset[list] = JSONArray((0 until rows.length()).map(rows::getJSONObject).filter { it.getString("id") != missing })
        }
        val reduced = provider.savedSeries(subset)
        // The deleted Fish-Man Island 03 is replaced in its own slot by One Pace; nothing else moves.
        val fishMan03 = "${provider.seriesUrl}/9/1"
        assertEquals(result.episodes.filterNot { it.data.substringAfterLast('/') in setOf("6dQ6oqti", "A7NRZuaf") },
            reduced.episodes.filterNot { it.data == fishMan03 })
        val replacement = reduced.episodes.single { it.data == fishMan03 }
        assertEquals(result.episodes.single { it.data.endsWith("/A7NRZuaf") }.let { it.season to it.episode },
            replacement.season to replacement.episode)
    }

    @Test
    fun all51WanoFilesDisplayTheirReviewedTitlesAndCoverageInOrder() = runBlocking {
        val provider = ReworkProvider()
        val wano = provider.savedSeries().episodes.filter { it.season == 16 }
        val rows = wano.filterNot { it.data.startsWith("${provider.seriesUrl}/") }
        val expected = resource("wano-reviewed-titles.tsv").trimEnd().lines().drop(1)
        assertEquals(51, expected.size)
        assertEquals((5..30).toList() + (71..95), rows.map { it.episode })
        assertEquals((1..4).toList() + (31..62), (wano - rows.toSet()).map { it.episode })
        assertEquals(expected, rows.map { "${it.data.substringAfterLast('/')}\t${it.name}" })
    }

    @Test
    fun act3RequiresTheReviewedFileAndIgnoresNumbersEmbeddedInEditorialTitles() {
        val provider = ReworkProvider()
        val robin = EditResearchRegistry.entries.single { it.fileId == "8ZxdEP7k" }
            .copy(displayTitle = "Robin and Her Friends - 998, 996-995")
        assertEquals("Robin and Her Friends • Episodes 1034–1036", provider.legacyTitle(robin.displayTitle, robin))
        assertEquals("Robin and Her Friends", provider.legacyTitle(robin.displayTitle, robin.copy(fileId = "otherCut")))
        assertEquals("Robin and Her Friends", provider.legacyTitle(robin.displayTitle, robin.copy(sourceSha256 = "0".repeat(64))))
        assertEquals("One Piece", provider.legacyTitle("One Piece", robin))
    }

    @Test
    fun fishManDuplicateHasTheSameMediaAndOnlyTheMainSeasonIsListed() = runBlocking {
        val edits = EditResearchRegistry.entries.associateBy { it.fileId }
        val main = edits.getValue("G3sZ216k")
        val alternate = edits.getValue("DujFEHwH")
        assertEquals(main.sourceSha256, alternate.sourceSha256)
        assertEquals(main.sourceFileName, alternate.sourceFileName)
        assertEquals(listOf(552, 553), main.acceptedEpisodes)
        assertEquals(main.acceptedEpisodes, alternate.acceptedEpisodes)
        val provider = ReworkProvider()
        val series = provider.savedSeries()
        assertEquals(listOf("Fish-Man Island Arc"), series.seasonNames!!.mapNotNull { it.name }.filter { "Fish-Man" in it })
        val episode = series.episodes.single { it.data.endsWith("/G3sZ216k") }
        assertEquals(9 to 13, episode.season to episode.episode)
        assertFalse(series.episodes.any { it.data.endsWith("/DujFEHwH") || it.season == 10 })
        for (id in listOf(main.fileId, alternate.fileId)) {
            val url = "https://pixeldrain.dev/api/file/$id"
            val links = mutableListOf<ExtractorLink>()
            assertTrue(provider.loadLinks(url, false, {}, links::add))
            assertEquals(url, links.single().url)
        }
    }

    @Test
    fun eggheadUsesPublishedTitlesAndPreservesCommunityReleaseIdentities() = runBlocking {
        val series = ReworkProvider().savedSeries()
        val titles = series.episodes.filter { it.season == 17 && it.episode!! >= 22 }.map { it.name }
        assertEquals(listOf(
            "Kuma Bear • Episodes 1129–1130",
            "A Fleeting Moment of Happiness - Kumachi and Ginny • Episode 1131",
            "A Pledge to Ginny - Kuma Becomes a Father • Episode 1132",
            "To Save His Daughter - Kuma the Timid Pacifist • Episode 1133",
            "Cruel Fate - Kuma's Decision as a Father • Episode 1134",
            "To the Sea Where My Father is! The Future Bonney Chooses • Episode 1135",
            "Kuma's Life • Episode 1136",
            "Thank You, Daddy • Episodes 1137–1138",
            "The Height of Folly • Episodes 1139–1140",
        ), titles)
        val releases = (23..30).map { reviewedEggheadReleases.getValue("17/$it") }
        assertTrue(releases.all { it.file.type == SourceType.COMMUNITY_EDIT })
        assertEquals((1131..1136).map { "Kuma Cut $it" } + listOf("Shaved Egghead 1137+8", "Shaved Egghead 1139+40"),
            releases.map { it.releaseName })
        assertEquals(listOf("usp6W28S", "2A2TWcz8"), releases.takeLast(2).map { it.file.id })
        val reserved = ExpansionMetadata.episodes.filter { it.preferred == SourceType.ORIGINAL }
        assertEquals((1131..1136).toSet() + (1141..1155), eggheadAnimeTitles.keys)
        assertTrue(reserved.all { it.title == eggheadAnimeTitles.getValue(it.originalEpisodes.single()) })
        assertTrue(series.episodes.none { it.season == 17 && it.episode!! > 30 })
    }

    @Test
    fun catalogueTitlesUseCanonicalCoverageAndKeepShortPublishedTitles() = runBlocking {
        val rows = ReworkProvider().savedSeries().episodes
        assertEquals("Monster • Episodes 290, 293", rows.single { it.data.endsWith("/zEmPxD6p") }.name)
        for (ep in rows) {
            val title = requireNotNull(ep.name)
            if (" • " !in title) {
                assertTrue(ep.season == 16 && ep.episode!! in 71..95)
                continue
            }
            val label = title.substringAfterLast(" • ")
            val groups = label.substringAfter(' ').split(", ")
            var previous = 0
            for (group in groups) {
                val endpoints = group.split('–').map(String::toInt)
                assertTrue(title, endpoints.size in 1..2 && endpoints.first() > previous)
                if (endpoints.size == 2) assertTrue(title, endpoints.last() > endpoints.first())
                previous = endpoints.last()
            }
            val word = if (groups.size == 1 && '–' !in groups.single()) "Episode" else "Episodes"
            assertEquals(title, word, label.substringBefore(' '))
        }
    }

    @Test
    fun staleSourceIdentityCannotAcquireAnAcceptedRangeOrHideAPlayableRow() = runBlocking {
        val rows = JSONArray(savedFiles.getValue("QZw3Ejpy").toString())
        val first = (0 until rows.length()).map(rows::getJSONObject).first { it.getString("id") == "6dQ6oqti" }
        first.put("hash_sha256", "0".repeat(64))
        val late = JSONArray(savedFiles.getValue("sF9stHJo").toString())
        val robin = (0 until late.length()).map(late::getJSONObject).single { it.getString("id") == "8ZxdEP7k" }
        robin.put("hash_sha256", "0".repeat(64))
        val result = ReworkProvider().savedSeries(savedFiles + mapOf("QZw3Ejpy" to rows, "sF9stHJo" to late))
        for (id in listOf("6dQ6oqti", "8ZxdEP7k")) {
            assertEquals("One Piece", result.episodes.single { it.data.endsWith("/$id") }.name)
        }
        assertEquals(342, result.episodes.size)
    }

    @Test
    fun reverieAndOpeningWanoFillTheGapBetweenWholeCakeAndMuhnPaceWano05() = runBlocking {
        val provider = ReworkProvider()
        val episodes = provider.savedSeries().episodes
        val fills = episodes.filter { (it.season == 15 || (it.season == 16 && it.episode!! <= 4)) && it.data.startsWith("${provider.seriesUrl}/") }
        assertEquals(listOf(
            "The Fifth Emperor • Episodes 878–880",
            "A Beautiful World • Episodes 881–885",
            "The Empty Throne • Episodes 886–889",
            "Onward to Wano • Episodes 890–891",
            "Seppuku • Episodes 892–894",
            "Amigasa Village • Episodes 894, 897",
            "Tsuru Returns the Favor • Episodes 898–899",
        ), fills.map { it.name })
        assertEquals(listOf(15 to 1, 15 to 2, 15 to 3, 16 to 1, 16 to 2, 16 to 3, 16 to 4), fills.map { it.season to it.episode })
        val ids = listOf("k9TAcApV", "XTYkykTo", "7N72un1a", "LMSmTxDn", "YizsqMyh", "gc6YnZSs", "QP29aCmT")
        for ((ep, id) in fills.zip(ids)) {
            val release = reviewedGapFillReleases.getValue("${ep.season}/${ep.episode}")
            assertEquals(id, release.file.id)
            assertEquals(SourceType.ONE_PACE, release.file.type)
            assertEquals(setOf("en"), release.file.audioTracks)
            assertEquals("${gapFillArtwork(REVERIE_WANO_STILLS)}/$id.jpg", ep.posterUrl)
            assertEquals(release.synopsis, ep.description)
            assertTrue(release.releaseName.endsWith(ep.name!!.substringBefore(" • ")))
        }
        assertEquals(7, fills.map { it.description }.toSet().size)
        // Viewing order: Whole Cake Island 39 (876–877), Reverie, One Pace Wano 01–04, then Muhn Pace Wano 05 (900–902).
        val joined = episodes.map { it.data.substringAfterLast('/').let { tail -> if (tail.all(Char::isDigit)) "${it.season}/$tail" else tail } }
        val start = joined.indexOf("QkSQW23p")
        assertEquals(listOf("QkSQW23p", "15/1", "15/2", "15/3", "16/1", "16/2", "16/3", "16/4", "yTL9wksM"),
            joined.subList(start, start + 9))
        val covered = fills.flatMap { reviewedGapFillReleases.getValue("${it.season}/${it.episode}").file.originalEpisodes }
        // One Pace omits filler episodes 895–896 from Wano 03.
        assertEquals((878..899).toSet() - setOf(895, 896), covered.toSet())
    }

    @Test
    fun onePaceWano31To62FillTheMiddleOfWanoAtTheirOwnNumbers() = runBlocking {
        val provider = ReworkProvider()
        val episodes = provider.savedSeries().episodes
        val middle = episodes.filter { it.season == 16 && it.episode!! in 31..62 }
        assertEquals((31..62).toList(), middle.map { it.episode })
        assertTrue(middle.all { it.data.startsWith("${provider.seriesUrl}/16/") })
        val releases = middle.map { reviewedGapFillReleases.getValue("16/${it.episode}") }
        assertEquals(32, releases.map { it.file.id }.toSet().size)
        assertEquals(32, middle.map { it.description }.toSet().size)
        assertEquals(32, middle.map { it.posterUrl }.toSet().size)
        for ((ep, release) in middle.zip(releases)) {
            assertEquals(SourceType.ONE_PACE, release.file.type)
            assertEquals(setOf("en"), release.file.audioTracks)
            assertEquals(if (ep.episode!! <= 39) 720 else 1080, release.file.quality)
            assertEquals("${gapFillArtwork(WANO_MIDDLE_STILLS)}/${release.file.id}.jpg", ep.posterUrl)
            assertEquals(release.synopsis, ep.description)
            assertTrue(release.releaseName.startsWith("One Pace Wano ${ep.episode} - "))
            assertTrue(release.releaseName.endsWith(ep.name!!.substringBefore(" • ")))
        }
        assertEquals("Big News • Episode 957", middle.first().name)
        assertEquals("Fool of a Lord • Episodes 969–971", middle.single { it.episode == 39 }.name)
        assertEquals("Oden Was Meant to Boil • Episodes 971–975", middle.single { it.episode == 40 }.name)
        assertEquals("Anarchy in the BM (Big Mom) • Episodes 1032–1034", middle.last().name)
        assertEquals("The Honorable Hyogoro \"the Flower\" • Episodes 1020–1022", middle.single { it.episode == 58 }.name)
        assertEquals("The Sweet Bean Code • Episodes 1028, 1031–1032", middle.single { it.episode == 61 }.name)
        // Wano 62 (1032–1034) flows into The Ham (1034–1036). Wano 31–39 (957–971) are 720p-only dubs, included by owner decision.
        val covered = middle.flatMap { reviewedGapFillReleases.getValue("16/${it.episode}").file.originalEpisodes }.toSet()
        // 1029–1030 are the recap episodes One Pace leaves out.
        assertEquals((957..1034).toSet() - setOf(1029, 1030), covered)
        // With the fixture's Muhn Pace Wano 71 still listed, Wano reads 1–30, 31–62 and 71–95 with no number twice.
        val wano = episodes.filter { it.season == 16 }
        assertEquals((1..30).toList() + (31..62) + (71..95), wano.map { it.episode })
        assertEquals(wano.size, wano.map { it.episode }.toSet().size)
    }

    @Test
    fun deletedMuhnPaceEditsAreReplacedByOnePaceOnlyWhileTheirFilesAreGone() = runBlocking {
        val provider = ReworkProvider()
        val full = provider.savedSeries().episodes
        val fillRoutes = setOf("${provider.seriesUrl}/9/1", "${provider.seriesUrl}/16/63")
        // While Pixeldrain still lists the Muhn Pace files, they win and the One Pace edits stay hidden.
        assertTrue(full.none { it.data in fillRoutes })
        val gone = setOf("A7NRZuaf", "8ZxdEP7k")
        val live = savedFiles.mapValues { (_, rows) ->
            JSONArray((0 until rows.length()).map(rows::getJSONObject).filter { it.getString("id") !in gone })
        }
        val episodes = provider.savedSeries(live).episodes
        assertEquals(342, episodes.size)
        assertEquals(full.filterNot { it.data.substringAfterLast('/') in gone }, episodes.filterNot { it.data in fillRoutes })
        assertEquals(episodes.sortedWith(compareBy({ it.season }, { it.episode })), episodes)
        val fishMan = episodes.single { it.data == "${provider.seriesUrl}/9/1" }
        val ham = episodes.single { it.data == "${provider.seriesUrl}/16/63" }
        assertEquals("10,000 Meters Under the Sea • Episodes 526–527", fishMan.name)
        assertEquals(9 to 1, fishMan.season to fishMan.episode)
        assertEquals("The Ham • Episodes 1034–1036", ham.name)
        assertEquals(16 to 63, ham.season to ham.episode)
        for ((ep, id) in listOf(fishMan to "aEb7DHcf", ham to "BA1YiBCW")) {
            val release = reviewedGapFillReleases.getValue("${ep.season}/${ep.episode}")
            assertEquals(id, release.file.id)
            assertEquals(SourceType.ONE_PACE, release.file.type)
            assertEquals(setOf("en"), release.file.audioTracks)
            assertEquals(1080, release.file.quality)
            assertEquals("${gapFillArtwork(REPLACEMENT_STILLS)}/$id.jpg", ep.posterUrl)
            assertEquals(release.synopsis, ep.description)
        }
        // Viewing order: Fish-Man Island 03 opens season 9; The Ham follows One Pace Wano 62 and precedes Muhn Pace Wano 72.
        val wano = episodes.filter { it.season == 16 }.map { it.episode }
        assertEquals((1..30).toList() + (31..62) + 63 + (72..95), wano)
        assertEquals(1, episodes.filter { it.season == 9 }.minOf { it.episode!! })
    }

    @Test
    fun allReviewedReleasesUseTheNativeV2Adapter() = runBlocking {
        val catalogue = ExpansionCatalogue()
        for (story in catalogue.availableEpisodes) {
            val source = catalogue.choices(story).single()
            val url = "https://pixeldrain.dev/api/file/${source.id}"
            val requests = mutableListOf<String>()
            val provider = ReworkProvider(catalogue, PixeldrainDubAdapter { request, headers ->
                requests += request
                if (request.endsWith("/info")) {
                    assertTrue(headers.isEmpty())
                    val metadata = info(source).put("embed_domains", JSONArray().put("onepace.net"))
                    response(request, 200, metadata.toString().toByteArray())
                } else {
                    assertEquals(mapOf("Range" to "bytes=0-11"), headers)
                    response(request, 206, byteArrayOf(0, 0, 0, 32) + "ftypisom".toByteArray(), "video/mp4")
                }
            })
            val links = mutableListOf<ExtractorLink>()
            assertTrue(provider.loadLinks("${provider.seriesUrl}/${story.key}", false, {}, links::add))
            val link = links.single()
            assertEquals(listOf("$url/info", url), requests)
            assertEquals(url, link.url)
            assertEquals(ExtractorLinkType.VIDEO, link.type)
            assertEquals("${story.preferred.label} • English dub", link.name)
            assertEquals(if (story.key in ExpansionMetadata.below1080Exceptions) 720 else 1080, link.quality)
            assertTrue(link.headers.isEmpty())
            assertTrue(link.referer.isEmpty())
        }
        val firstFile = catalogue.choices(first).single()
        assertEquals("HZ9VRHCV", firstFile.id)
        assertEquals("b396740f0b72951c7676958674dc60e34e418a6852b8dbf0aec60c602c5ef082", firstFile.sha256)
    }
}

private const val REVERIE_WANO_STILLS = "71818398402ecd6d3a3e6b8eef38fc7e787d8194"
private const val REPLACEMENT_STILLS = "edcbb63f605fd063160715b7fbb13825ccbd1d09"
private const val WANO_MIDDLE_STILLS = "7dd9c0f922dd9fb54ab9f78b8cf4cf13a3df0e0a"
