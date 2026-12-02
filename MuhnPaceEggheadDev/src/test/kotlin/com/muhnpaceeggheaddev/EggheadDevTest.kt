package com.muhnpaceeggheaddev

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SeasonData
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.muhnpaceeggheaddev.baseline.EditResearchRegistry
import com.muhnpaceeggheaddev.baseline.MuhnPaceProvider
import com.muhnpaceeggheaddev.baseline.originalEpisodeLabel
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

class EggheadDevTest {
    private val first = ExpansionMetadata.egghead.first()
    // Offline transport fixtures only. No fixture file is registered in the shipped provider.
    private val file = ApprovedFile(SourceType.ONE_PACE, "testFixture", "a".repeat(64), setOf("en"), first.originalEpisodes)

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.bufferedReader().use { it.readText() }

    private val savedFiles by lazy {
        val collections = JSONObject(resource("catalogue-2026-11-14.json")).getJSONArray("collections")
        (0 until collections.length()).map(collections::getJSONObject)
            .associate { it.getString("id") to it.getJSONArray("files") }
    }

    private suspend fun savedSeries(files: Map<String, JSONArray> = savedFiles) =
        MuhnPaceProvider().run { seriesFromFiles(seriesUrl, files)!! }

    private val legacyCoverage by lazy {
        EditResearchRegistry.entries.associate { edit ->
            edit.fileId to edit.acceptedEpisodes.ifEmpty {
                reviewedWanoCoverage[edit.fileId to edit.sourceSha256].orEmpty()
            }
        }
    }

    private fun reviewedOriginals(data: String): List<Int> =
        legacyCoverage[data.substringAfterLast('/')]
            ?: reviewedReleases.getValue(data.substringAfter("/one-piece/")).file.originalEpisodes

    @Test
    fun bothPluginsRegisterWithSeparateNames() {
        val production = com.muhnpacedirect.MuhnPacePlugin().apply { filename = "test/MuhnPace.cs3" }
        val development = EggheadDevPlugin().apply { filename = "test/MuhnPaceEggheadDev.cs3" }
        try {
            production.load()
            development.load()
            val v7 = APIHolder.getApiFromNameNull("Muhn Pace Rework (by lincutto)")!!
            val dev = APIHolder.getApiFromNameNull("Muhn Pace Rework • Egghead Dev (by lincutto)")!!
            assertTrue(v7 is com.muhnpacedirect.MuhnPaceProvider)
            assertTrue(dev is EggheadDevProvider)
            assertEquals(production.filename, v7.sourcePlugin)
            assertEquals(development.filename, dev.sourcePlugin)
        } finally {
            APIHolder.allProviders.filter { it.sourcePlugin in setOf(production.filename, development.filename) }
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
        assertEquals(39, reviewedReleases.values.map { it.file.id }.toSet().size)
    }

    @Test
    fun stableSlotsRequireEnglishAndCompleteCoverage() {
        val sources = SourceType.entries.reversed().map { file.copy(type = it) }
        val partial = file.copy(type = SourceType.ORIGINAL, originalEpisodes = listOf(1086))
        val japanese = file.copy(audioTracks = setOf("ja"))
        val dual = file.copy(audioTracks = setOf("ja", "en"))
        val third = ExpansionMetadata.egghead[2]
        val catalogue = ExpansionCatalogue(mapOf(first.key to (sources + listOf(partial, japanese, dual)),
            third.key to listOf(file.copy(originalEpisodes = third.originalEpisodes))))
        assertEquals(SourceType.entries, catalogue.choices(first).map { it.type })
        assertEquals(listOf(first, third), catalogue.availableEpisodes)
        assertTrue(ExpansionCatalogue(mapOf("17/2" to sources)).choices(first).isEmpty())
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
        val provider = EggheadDevProvider(catalogue, adapter)
        val links = mutableListOf<ExtractorLink>()
        assertTrue(provider.loadLinks("${provider.previousSeriesUrl}/17/1", false, {}, links::add))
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
        val provider = EggheadDevProvider(adapter = PixeldrainDubAdapter { _, _ -> error("unexpected network") })
        val urls = listOf("https://anikoto.wtf/one-piece-episode-1155/", "${provider.previousSeriesUrl}/17/45",
            "${provider.previousSeriesUrl}/17/31", "${provider.previousSeriesUrl}/18/1", "https://pixeldrain.dev/api/file/HZ9VRHCV")
        assertFalse(provider.loadLinks("${provider.previousSeriesUrl}/17/1", true, {}, { fail("unexpected cast link") }))
        for (url in urls) assertFalse(provider.loadLinks(url, false, {}, { fail("unexpected link") }))
        assertNull(provider.load("https://pixeldrain.dev/muhnpace/one-piece"))
    }

    @Test
    fun newHomeAndSavedV5CatalogueKeepTheirRoutesAndMetadata() = runBlocking {
        val dev = EggheadDevProvider()
        val original = savedSeries()
        val result = dev.developmentSeries(savedSeries(), dev.previousSeriesUrl)
        val page = dev.mainPage.single()
        val card = dev.getMainPage(1, MainPageRequest(page.name, page.data, page.horizontalImages)).items.single().list.single()
        assertEquals(dev.seriesUrl, card.url)
        assertEquals(card.url, dev.search("one piece").single().url)
        assertEquals(dev.name, card.apiName)
        assertEquals(dev.previousSeriesUrl, result.uniqueUrl)
        assertNotEquals(original.uniqueUrl, result.uniqueUrl)
        assertNotEquals(original.apiName, result.apiName)
        assertEquals(original.posterUrl, result.posterUrl)
        assertEquals(original.backgroundPosterUrl, result.backgroundPosterUrl)
        val seasons = result.seasonNames!!.associateBy { it.season }
        assertEquals((1..9).toList() + (11..15) + 17, seasons.keys.toList())
        assertTrue(seasons.values.all { it.name!!.contains(" Arc") && it.displaySeason == null })
        assertEquals("Wano Arc", seasons.getValue(15).name)
        assertEquals("Egghead Arc", seasons.getValue(17).name)
        assertEquals(card.url, dev.search("Wano Arc").single().url)
        assertEquals(card.url, dev.search("egghead").single().url)

        val frozen = JSONArray(resource("v3-episode-contract.json"))
        val legacy = result.episodes.filter { it.season != 17 }
        val before = (0 until frozen.length()).map(frozen::getJSONObject)
        val retained = before.filterNot { it.getString("file_id") == "DujFEHwH" }
        val originalsByRoute = original.episodes.associateBy { it.data }
        assertEquals(274, before.size)
        assertEquals(before.map { it.getString("file_id") }, original.episodes.map { it.data.substringAfterLast('/') })
        assertEquals(before.map { it.getString("file_id") }.sorted(), EditResearchRegistry.entries.map { it.fileId }.sorted())
        assertEquals(273, legacy.size)
        assertEquals(retained.map { it.getString("file_id") }, legacy.map { it.data.substringAfterLast('/') })
        assertEquals(303, result.episodes.size)
        assertEquals((1..51).toList(), legacy.filter { it.season == 15 }.map { it.episode })
        assertEquals(result.episodes.size, result.episodes.map { it.data }.toSet().size)
        assertEquals(result.episodes.size, result.episodes.map { it.season to it.episode }.toSet().size)
        legacy.forEachIndexed { index, ep ->
            val row = retained[index]
            val season = row.getInt("season")
            val number = row.getInt("episode")
            val old = originalsByRoute.getValue(ep.data)
            assertEquals(row.getString("name"), old.name)
            assertEquals(if (season == 16) 15 else season, ep.season)
            assertEquals(if (season == 16) 26 + number else number, ep.episode)
            assertEquals("https://pixeldrain.dev/api/file/${row.getString("file_id")}", ep.data)
            assertEquals(old.data, ep.data)
            assertEquals(old.description, ep.description?.substringAfter("<br><br>"))
            assertEquals(old.posterUrl, ep.posterUrl)
            assertEquals(row.getString("name").substringBeforeLast(" - "), ep.name)
            val links = mutableListOf<ExtractorLink>()
            assertTrue(dev.loadLinks(ep.data, false, {}, links::add))
            assertEquals(ep.data, links.single().url)
            assertEquals(ExtractorLinkType.VIDEO, links.single().type)
        }

        val egghead = result.episodes.filter { it.season == 17 }
        assertEquals((1..30).toList(), egghead.map { it.episode })
        assertEquals("New Emperors", egghead.first().name)
        assertEquals("Future Island Egghead", egghead[2].name)
        assertEquals("Escape Limit", egghead[11].name)
        assertEquals(30, egghead.map { it.description }.toSet().size)
        assertEquals(30, egghead.map { it.posterUrl }.toSet().size)
        for (ep in egghead) {
            val release = reviewedEggheadReleases.getValue("17/${ep.episode}")
            assertEquals("${dev.previousSeriesUrl}/17/${ep.episode}", ep.data)
            assertEquals(release.synopsis, ep.description?.substringAfter("<br><br>"))
            assertEquals(release.thumbnailUrl, ep.posterUrl)
            if (ep.episode!! <= 22) {
                assertEquals(release.releaseName.substringAfter(" - "), ep.name)
            }
        }

        // Missing remote files must not shift saved keys on either side of the Wano join.
        val subset = savedFiles.toMutableMap()
        for ((list, missing) in mapOf("QZw3Ejpy" to "6dQ6oqti", "ZQhstabS" to "A7NRZuaf")) {
            val rows = savedFiles.getValue(list)
            subset[list] = JSONArray((0 until rows.length()).map(rows::getJSONObject).filter { it.getString("id") != missing })
        }
        val reduced = dev.developmentSeries(savedSeries(subset), dev.previousSeriesUrl)
        assertEquals(result.episodes.filterNot { it.data.substringAfterLast('/') in setOf("6dQ6oqti", "A7NRZuaf") },
            reduced.episodes)
    }

    @Test
    fun originalNumbersAreTheLatestCoveredEpisodesThatPreserveEveryEdit() = runBlocking {
        val provider = EggheadDevProvider(loadBaseline = { savedSeries() })
        val previous = provider.load(provider.previousSeriesUrl)!!
        val current = provider.load(provider.search("one piece").single().url)!!
        assertEquals("One Piece (Muhn Pace)", current.name)
        assertEquals(provider.seriesUrl, current.uniqueUrl)
        // The numbered series adds Reverie as season 15 and lists Wano as season 16.
        assertEquals((previous.seasonNames!!.map { if (it.season == 15) it.copy(season = 16) else it } +
            SeasonData(15, "Reverie Arc", null)).sortedBy { it.season }, current.seasonNames)
        assertEquals(16, current.seasonNames!!.size)
        assertEquals(15, previous.seasonNames!!.size)
        assertEquals(310, current.episodes.size)
        assertEquals(303, previous.episodes.size)

        // Compare all metadata and route identities, independently of the number assignments.
        val gapFillRoutes = ExpansionMetadata.gapFills.map { "${provider.previousSeriesUrl}/${it.key}" }.toSet()
        val existing = current.episodes.filterNot { it.data in gapFillRoutes }
        assertEquals(previous.episodes.size, existing.size)
        for ((old, numbered) in previous.episodes.sortedBy { it.data }.zip(existing.sortedBy { it.data })) {
            assertEquals(if (old.season == 15) 16 else old.season, numbered.season)
            assertEquals(old.copy(episode = numbered.episode, season = numbered.season), numbered)
        }

        // Work backwards through each full arc. The largest covered number below the next
        // slot gives the greatest feasible number for this edit and leaves room for its predecessors.
        var exactEndings = 0
        for (arc in current.episodes.groupBy { it.season }.values) {
            var next = Int.MAX_VALUE
            for (edit in arc.asReversed()) {
                val covered = reviewedOriginals(edit.data)
                val expected = covered.last { it < next }
                assertEquals(edit.name, expected, edit.episode)
                if (expected == covered.last()) exactEndings++
                next = expected
            }
        }
        assertEquals(294 + 7, exactEndings)

        val examples = mapOf(
            "Emperor of the Sea, Charlotte Linlin" to 790,
            "The Onefold Fox" to 955,
            "Luffy vs. Kizaru" to 1128,
            "Escape Limit" to 1111,
            "Kuma's Life" to 1136,
            "The Height of Folly" to 1140,
            "The Fifth Emperor" to 880,
            "The Empty Throne" to 889,
            "Amigasa Village" to 897,
            "Tsuru Returns the Favor" to 899,
        )
        for ((title, number) in examples) {
            assertEquals(title, number, current.episodes.single { it.name == title }.episode)
        }
    }

    @Test
    fun cloudstreamSortDedupAndResumeKeepAllRoutesInPlaybackOrder() = runBlocking {
        val provider = EggheadDevProvider(loadBaseline = { savedSeries() })
        val v5Url = "https://pixeldrain.dev/muhnpace-egghead-dev/one-piece"
        val v5 = provider.load(v5Url)!!
        val numbered = provider.load(provider.seriesUrl)!!
        assertEquals(v5Url, v5.uniqueUrl)
        assertEquals(4, v5.episodes.single { it.data.endsWith("/UaEAvqjm") }.episode)
        val sorted = numbered.episodes.sortedBy { it.season!! * 10_000 + it.episode!! }
        // Viewing order is the v5 order with Reverie and Wano 01–04 between Whole Cake Island and Wano 05.
        val v5Routes = v5.episodes.map { it.data }
        val join = v5Routes.indexOfLast { it.endsWith("/QkSQW23p") } + 1
        // Stand-ins for deleted Muhn Pace files stay hidden while the fixture still lists those files.
        val fills = ExpansionMetadata.gapFills.filter { it.key !in ExpansionMetadata.replacedMuhnPaceFiles }
            .map { "${provider.previousSeriesUrl}/${it.key}" }
        val viewingOrder = v5Routes.take(join) + fills + v5Routes.drop(join)
        assertEquals("https://pixeldrain.dev/api/file/yTL9wksM", viewingOrder[join + fills.size])
        assertEquals(viewingOrder, sorted.map { it.data })
        assertEquals(viewingOrder, numbered.episodes.map { it.data })

        // These are the parent and TV episode key expressions in Cloudstream's ResultViewModel2.
        val productionAndV5Ids = mutableSetOf<Int>()
        val numberedIds = mutableSetOf<Int>()
        for (mainUrl in listOf(provider.mainUrl, "")) {
            fun parent(url: String) = url.replace(mainUrl, "").replace("/", "").hashCode()
            for (url in listOf("https://pixeldrain.dev/muhnpace/one-piece", v5Url)) {
                val id = parent(url)
                productionAndV5Ids.add(id)
                v5.episodes.mapTo(productionAndV5Ids) { id + it.season!! * 100_000 + it.episode!! + 1 }
            }
            val id = parent(numbered.uniqueUrl)
            val hostOrder = sorted.distinctBy { id + it.season!! * 100_000 + it.episode!! + 1 }
            assertEquals(310, hostOrder.size)
            // The player takes the next list index, including across arc boundaries.
            assertEquals(viewingOrder.zipWithNext(), hostOrder.map { it.data }.zipWithNext())
            numberedIds.add(id)
            hostOrder.mapTo(numberedIds) { id + it.season!! * 100_000 + it.episode!! + 1 }
        }
        assertTrue(productionAndV5Ids.intersect(numberedIds).isEmpty())
    }

    @Test
    fun missingFilesDoNotRenumberSurvivorsOrReuseTheirHistorySlots() = runBlocking {
        val current = EggheadDevProvider().developmentSeries(savedSeries())
        val absent = setOf("A7NRZuaf", "YuY3j6Mz", "6dQ6oqti")
        val subset = savedFiles.mapValues { (_, rows) ->
            JSONArray((0 until rows.length()).map(rows::getJSONObject).filter { it.getString("id") !in absent })
        }
        val releases = reviewedReleases.filterKeys { it != "17/2" }.mapValues { listOf(it.value.file) }
        val dev = EggheadDevProvider(catalogue = ExpansionCatalogue(releases), loadBaseline = { savedSeries(subset) })
        val reduced = dev.load(dev.seriesUrl)!!
        // One Pace Fishman Island 03 stands in for the deleted Muhn Pace file at the same number.
        val fishMan03 = "${dev.previousSeriesUrl}/9/1"
        assertEquals(current.episodes.filterNot {
            it.data.substringAfterLast('/') in absent || it.data == "${dev.previousSeriesUrl}/17/2"
        }, reduced.episodes.filterNot { it.data == fishMan03 })
        assertEquals(current.episodes.single { it.data.endsWith("/A7NRZuaf") }.let { it.season to it.episode },
            reduced.episodes.single { it.data == fishMan03 }.let { it.season to it.episode })
        assertEquals(1087, reduced.episodes.first { it.season == 17 }.episode)
    }

    @Test
    fun all51WanoFilesDisplayTheirReviewedTitlesAndCoverageInOrder() = runBlocking {
        val dev = EggheadDevProvider()
        val rows = dev.developmentSeries(savedSeries()).episodes
            .filter { it.season == 16 && !it.data.startsWith(dev.previousSeriesUrl) }
        val expected = resource("wano-reviewed-titles.tsv").trimEnd().lines().drop(1)
        assertEquals(51, expected.size)
        assertEquals(51, rows.size)
        assertEquals(expected, rows.map { ep ->
            val coverage = ep.description!!.substringBefore("<br><br>").removePrefix("Covers original episodes ")
            val label = if ("<br><br>" in ep.description!!) coverage else ep.episode.toString()
            "${ep.data.substringAfterLast('/')}\t${ep.name}\t$label"
        })
    }

    @Test
    fun lateWanoAddsCoverageOnlyWhenTheBaselineRecognizesTheEdit() = runBlocking {
        val dev = EggheadDevProvider()
        val baseline = savedSeries()
        val unrecognized = baseline.episodes.single { it.data.endsWith("/8ZxdEP7k") }
        unrecognized.name = "One Piece"
        val originalSynopsis = unrecognized.description
        val after = dev.developmentSeries(baseline).episodes.single { it.data == unrecognized.data }
        assertEquals("One Piece", after.name)
        assertEquals(originalSynopsis, after.description)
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
        val dev = EggheadDevProvider()
        val series = dev.developmentSeries(savedSeries())
        assertEquals(listOf("Fish-Man Island Arc"), series.seasonNames!!.mapNotNull { it.name }.filter { "Fish-Man" in it })
        val episode = series.episodes.single { it.data.endsWith("/G3sZ216k") }
        assertEquals(9 to 553, episode.season to episode.episode)
        assertFalse(series.episodes.any { it.data.endsWith("/DujFEHwH") || it.season == 10 })
        for (id in listOf(main.fileId, alternate.fileId)) {
            val url = "https://pixeldrain.dev/api/file/$id"
            val links = mutableListOf<ExtractorLink>()
            assertTrue(dev.loadLinks(url, false, {}, links::add))
            assertEquals(url, links.single().url)
        }
    }

    @Test
    fun eggheadUsesPublishedTitlesAndPreservesCommunityReleaseIdentities() = runBlocking {
        val series = EggheadDevProvider().developmentSeries(savedSeries())
        val titles = series.episodes.filter { it.season == 17 }.drop(21).map { it.name }
        assertEquals(listOf(
            "Kuma Bear",
            "A Fleeting Moment of Happiness - Kumachi and Ginny",
            "A Pledge to Ginny - Kuma Becomes a Father",
            "To Save His Daughter - Kuma the Timid Pacifist",
            "Cruel Fate - Kuma's Decision as a Father",
            "To the Sea Where My Father is! The Future Bonney Chooses",
            "Kuma's Life",
            "Thank You, Daddy",
            "The Height of Folly",
        ), titles)
        val releases = (23..30).map { reviewedEggheadReleases.getValue("17/$it") }
        assertTrue(releases.all { it.file.type == SourceType.COMMUNITY_EDIT })
        assertEquals((1131..1136).map { "Kuma Cut $it" } + listOf("Shaved Egghead 1137+8", "Shaved Egghead 1139+40"),
            releases.map { it.releaseName })
        assertEquals(listOf("usp6W28S", "2A2TWcz8"), releases.takeLast(2).map { it.file.id })
        val reserved = ExpansionMetadata.episodes.filter { it.preferred == SourceType.ORIGINAL }
        assertEquals((1131..1136).toSet() + (1141..1155), eggheadAnimeTitles.keys)
        assertTrue(reserved.all { it.title == eggheadAnimeTitles.getValue(it.originalEpisodes.single()) })
        assertTrue(series.episodes.none { it.season == 17 && it.episode!! > 1140 })
    }

    @Test
    fun singleOriginalsKeepTheExactSynopsisAndDisjointCoverageKeepsItsGaps() {
        val dev = EggheadDevProvider()
        val synopsis = "The crew returns.\nTheir story continues."
        assertEquals(synopsis, dev.descriptionWithCoverage(synopsis, listOf(955)))
        assertEquals(synopsis, dev.descriptionWithCoverage(synopsis, listOf(955, 955)))
        assertNull(dev.descriptionWithCoverage(null, listOf(955)))
        assertEquals(synopsis, dev.descriptionWithCoverage(synopsis, emptyList()))
        assertEquals("Covers original episodes 290, 293<br><br>$synopsis",
            dev.descriptionWithCoverage(synopsis, listOf(290, 293)))
        assertEquals("Covers original episodes 954–955", dev.descriptionWithCoverage(null, listOf(954, 955)))
    }

    @Test
    fun all303DescriptionsUseReviewedCoverageAndKeepTheOriginalSynopsis() = runBlocking {
        val baseline = savedSeries().episodes.associateBy { it.data }
        val rows = EggheadDevProvider().developmentSeries(savedSeries()).episodes
        assertEquals(310, rows.size)
        assertEquals(16, rows.map { it.season }.distinct().size)
        assertEquals("3D2Y", rows.single { it.data.endsWith("/r8HSo1Gp") }.name)
        val emperor = rows.single { it.data.endsWith("/UaEAvqjm") }
        assertEquals("Emperor of the Sea, Charlotte Linlin", emperor.name)
        assertEquals("Covers original episodes 788–790<br><br>${baseline.getValue(emperor.data).description}", emperor.description)
        var singleOriginals = 0
        for (ep in rows) {
            val originals = reviewedOriginals(ep.data)
            assertTrue(ep.data, originals.isNotEmpty())
            val synopsis = if ("/one-piece/" in ep.data) {
                reviewedReleases.getValue(ep.data.substringAfter("/one-piece/")).synopsis
            } else baseline.getValue(ep.data).description
            if (originals.size == 1) {
                singleOriginals++
                assertEquals(originals.single(), ep.episode)
                assertEquals(ep.data, synopsis, ep.description)
            } else {
                val label = originalEpisodeLabel(originals).replace('-', '–')
                assertEquals(ep.data, "Covers original episodes $label<br><br>$synopsis", ep.description)
            }
        }
        assertEquals(12, singleOriginals)
    }

    @Test
    fun staleSourceIdentityCannotAcquireAnAcceptedRangeOrHideAPlayableRow() = runBlocking {
        val rows = JSONArray(savedFiles.getValue("QZw3Ejpy").toString())
        val first = (0 until rows.length()).map(rows::getJSONObject).first { it.getString("id") == "6dQ6oqti" }
        first.put("hash_sha256", "0".repeat(64))
        val late = JSONArray(savedFiles.getValue("sF9stHJo").toString())
        val robin = (0 until late.length()).map(late::getJSONObject).single { it.getString("id") == "8ZxdEP7k" }
        robin.put("hash_sha256", "0".repeat(64))
        val result = EggheadDevProvider().developmentSeries(savedSeries(savedFiles + mapOf("QZw3Ejpy" to rows, "sF9stHJo" to late)))
        for (id in listOf("6dQ6oqti", "8ZxdEP7k")) {
            val unrecognized = result.episodes.single { it.data.endsWith("/$id") }
            assertEquals("One Piece", unrecognized.name)
            assertTrue(unrecognized.description.isNullOrEmpty())
        }
        assertEquals(310, result.episodes.size)
    }

    @Test
    fun reverieAndOpeningWanoUseOriginalNumbersOnlyOnTheNumberedSeries() = runBlocking {
        val provider = EggheadDevProvider(loadBaseline = { savedSeries() })
        val numbered = provider.load(provider.seriesUrl)!!
        val fills = numbered.episodes.filter { it.data.startsWith(provider.previousSeriesUrl) && it.season!! < 17 }
        assertEquals(listOf(15 to 880, 15 to 885, 15 to 889, 16 to 891, 16 to 894, 16 to 897, 16 to 899),
            fills.map { it.season to it.episode })
        assertEquals(listOf("The Fifth Emperor", "A Beautiful World", "The Empty Throne", "Onward to Wano",
            "Seppuku", "Amigasa Village", "Tsuru Returns the Favor"), fills.map { it.name })
        val ids = listOf("k9TAcApV", "XTYkykTo", "7N72un1a", "LMSmTxDn", "YizsqMyh", "gc6YnZSs", "QP29aCmT")
        for ((ep, id) in fills.zip(ids)) {
            val release = reviewedGapFillReleases.getValue(ep.data.substringAfter("/one-piece/"))
            assertEquals(id, release.file.id)
            assertEquals("${gapFillArtwork(REVERIE_WANO_STILLS)}/$id.jpg", ep.posterUrl)
            val label = originalEpisodeLabel(release.file.originalEpisodes).replace('-', '–')
            assertEquals("Covers original episodes $label<br><br>${release.synopsis}", ep.description)
        }
        assertEquals("Covers original episodes 894, 897", fills[5].description!!.substringBefore("<br>"))
        // Wano 05 follows directly in the same season.
        val wano = numbered.episodes.filter { it.season == 16 }
        assertEquals("https://pixeldrain.dev/api/file/yTL9wksM", wano[4].data)
        assertEquals(902, wano[4].episode)
        assertEquals("Reverie Arc", numbered.seasonNames!!.single { it.season == 15 }.name)
        assertEquals("Wano Arc", numbered.seasonNames!!.single { it.season == 16 }.name)
        assertEquals(provider.seriesUrl, provider.search("Reverie").single().url)
        // The older series keeps its v5 layout for saved entries.
        val previous = provider.load(provider.previousSeriesUrl)!!
        assertTrue(previous.episodes.none { it.season == 16 || it.data.removePrefix(provider.previousSeriesUrl).startsWith("/15/") })
        assertEquals("Wano Arc", previous.seasonNames!!.single { it.season == 15 }.name)
    }

    @Test
    fun deletedMuhnPaceEditsAreReplacedByOnePaceOnlyOnTheNumberedSeriesWhileTheirFilesAreGone() = runBlocking {
        val gone = setOf("A7NRZuaf", "8ZxdEP7k")
        val live = savedFiles.mapValues { (_, rows) ->
            JSONArray((0 until rows.length()).map(rows::getJSONObject).filter { it.getString("id") !in gone })
        }
        val full = EggheadDevProvider(loadBaseline = { savedSeries() })
        val provider = EggheadDevProvider(loadBaseline = { savedSeries(live) })
        val fillRoutes = setOf("${provider.previousSeriesUrl}/9/1", "${provider.previousSeriesUrl}/16/63")
        val before = full.load(full.seriesUrl)!!.episodes
        assertTrue(before.none { it.data in fillRoutes })
        val numbered = provider.load(provider.seriesUrl)!!.episodes
        assertEquals(310, numbered.size)
        assertEquals(before.filterNot { it.data.substringAfterLast('/') in gone }, numbered.filterNot { it.data in fillRoutes })
        assertEquals(numbered.sortedWith(compareBy({ it.season }, { it.episode })), numbered)
        val fishMan = numbered.single { it.data == "${provider.previousSeriesUrl}/9/1" }
        val ham = numbered.single { it.data == "${provider.previousSeriesUrl}/16/63" }
        // Each takes the original-episode number the deleted Muhn Pace edit had.
        for ((ep, lost) in listOf(fishMan to "A7NRZuaf", ham to "8ZxdEP7k")) {
            assertEquals(before.single { it.data.endsWith("/$lost") }.let { it.season to it.episode }, ep.season to ep.episode)
        }
        assertEquals(9 to 527, fishMan.season to fishMan.episode)
        assertEquals(16 to 1036, ham.season to ham.episode)
        assertEquals(listOf("10,000 Meters Under the Sea", "The Ham"), listOf(fishMan.name, ham.name))
        for ((ep, id) in listOf(fishMan to "aEb7DHcf", ham to "BA1YiBCW")) {
            val release = reviewedGapFillReleases.getValue(ep.data.substringAfter("/one-piece/"))
            assertEquals(id, release.file.id)
            assertEquals(setOf("en"), release.file.audioTracks)
            assertEquals("${gapFillArtwork(REPLACEMENT_STILLS)}/$id.jpg", ep.posterUrl)
            val label = originalEpisodeLabel(release.file.originalEpisodes).replace('-', '–')
            assertEquals("Covers original episodes $label<br><br>${release.synopsis}", ep.description)
        }
        // The older series keeps its v5 layout: it neither gains the fills nor loses its numbers.
        val previous = provider.load(provider.previousSeriesUrl)!!.episodes
        assertTrue(previous.none { it.data in fillRoutes })
    }

    @Test
    fun allReviewedReleasesUseTheNativeV2Adapter() = runBlocking {
        val catalogue = ExpansionCatalogue()
        for (story in catalogue.availableEpisodes) {
            val source = catalogue.choices(story).single()
            val url = "https://pixeldrain.dev/api/file/${source.id}"
            val requests = mutableListOf<String>()
            val provider = EggheadDevProvider(catalogue, PixeldrainDubAdapter { request, headers ->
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
            assertTrue(provider.loadLinks("${provider.previousSeriesUrl}/${story.key}", false, {}, links::add))
            val link = links.single()
            assertEquals(listOf("$url/info", url), requests)
            assertEquals(url, link.url)
            assertEquals(ExtractorLinkType.VIDEO, link.type)
            assertEquals("${story.preferred.label} • English dub", link.name)
            assertEquals(1080, link.quality)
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
