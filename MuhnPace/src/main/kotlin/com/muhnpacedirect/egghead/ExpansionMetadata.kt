package com.muhnpacedirect.egghead

internal enum class SourceType(val label: String) {
    MUHN_PACE("Muhn Pace"), ONE_PACE("One Pace"), COMMUNITY_EDIT("Community edit"), ORIGINAL("Original anime")
}

internal data class EggheadRelease(
    val file: ApprovedFile,
    val releaseName: String,
    val synopsis: String,
    val artworkBase: String = EGGHEAD_ARTWORK,
) {
    val thumbnailUrl get() = "$artworkBase/${file.id}.jpg"
}

internal const val EGGHEAD_ARTWORK = "https://raw.githubusercontent.com/lincutto/MuhnPaceCloudstream/" +
    "e998a8b732cd90684e5cd368e8308c9fa4189daa/assets/egghead/episodes"
// Stills for the One Pace Reverie and Wano 01–04 gap fills, pinned to the commit that added them.
internal const val GAP_FILL_ARTWORK = "https://raw.githubusercontent.com/lincutto/MuhnPaceCloudstream/" +
    "71818398402ecd6d3a3e6b8eef38fc7e787d8194/assets/expansion/episodes"

/** Every reviewed release the provider can play, keyed by "season/position". */
internal val reviewedReleases: Map<String, EggheadRelease> by lazy { reviewedEggheadReleases + reviewedGapFillReleases }

internal data class ExpansionEpisode(
    val season: Int,
    val number: Int,
    val title: String,
    val originalEpisodes: List<Int>,
    val preferred: SourceType,
) {
    val key: String get() = "$season/$number"
}

/** Release facts only. Source approvals and availability are evaluated separately. */
internal object ExpansionMetadata {
    const val REVERIE_SEASON = 15
    const val WANO_SEASON = 16
    val seasonNames = mapOf(REVERIE_SEASON to "Reverie Arc", WANO_SEASON to "Wano Arc", 17 to "Egghead Arc")

    private fun onePace(number: Int, title: String, vararg originals: Int) = onePace(17, number, title, *originals)

    private fun onePace(season: Int, number: Int, title: String, vararg originals: Int) =
        ExpansionEpisode(season, number, title, originals.toList(), SourceType.ONE_PACE)

    // Muhn Pace never released Reverie or Wano 01–04. Coverage from onepace.net/en/watch#reverie and #wano.
    // Wano positions equal edit numbers, so these sit directly before Muhn Pace Wano 05.
    val gapFills = listOf(
        onePace(REVERIE_SEASON, 1, "The Fifth Emperor", 878, 879, 880),
        onePace(REVERIE_SEASON, 2, "A Beautiful World", 881, 882, 883, 884, 885),
        onePace(REVERIE_SEASON, 3, "The Empty Throne", 886, 887, 888, 889),
        onePace(WANO_SEASON, 1, "Onward to Wano", 890, 891),
        onePace(WANO_SEASON, 2, "Seppuku", 892, 893, 894),
        onePace(WANO_SEASON, 3, "Amigasa Village", 894, 897),
        onePace(WANO_SEASON, 4, "Tsuru Returns the Favor", 898, 899),
    )

    // Release order and original-anime coverage from onepace.net/en/watch#egghead.
    // Edits can use different scenes from the same original episode.
    val egghead = listOf(
        onePace(1, "New Emperors", 1086, 1087, 1088),
        onePace(2, "The Matter Involving Captain Koby", 1087, 1088),
        onePace(3, "Future Island Egghead", 1089, 1090),
        onePace(4, "Adventure in the Land of Science", 1091, 1092, 1093),
        onePace(5, "The Six Vegapunks", 1093, 1094, 1095),
        onePace(6, "The Will of Ohara", 1096, 1097),
        onePace(7, "Punk Records", 1097, 1098, 1099),
        onePace(8, "The Strongest Form of Humanity", 1099, 1100, 1101, 1102),
        onePace(9, "The Weight of Memory", 1102, 1103, 1104),
        onePace(10, "Miss Buckingham Stussy", 1104, 1105, 1106, 1107),
        onePace(11, "Labophase Death Game", 1107, 1108, 1109),
        onePace(12, "Escape Limit", 1108, 1110, 1111),
        onePace(13, "The Emperor's Crew, The Red Hair Pirates", 1112),
        onePace(14, "The Legendary Hero", 1113, 1114, 1115),
        onePace(15, "Let's Go and Take It!!", 1116, 1117),
        onePace(16, "The Attempted Murder of a Celestial Dragon", 1118, 1119),
        onePace(17, "The Five Elders", 1119, 1120),
        onePace(18, "The Final Lesson", 1121, 1122),
        onePace(19, "Hostage Situation", 1123, 1124),
        onePace(20, "Sentomaru", 1125, 1126),
        onePace(21, "Luffy vs. Kizaru", 1127, 1128),
        onePace(22, "Kuma Bear", 1129, 1130),
    ) + (1131..1136).map { original ->
        ExpansionEpisode(17, 23 + original - 1131, eggheadAnimeTitles.getValue(original), listOf(original), SourceType.COMMUNITY_EDIT)
    } + listOf(
        // Titles embedded by the editor in the two combined MP4s (usp6W28S and 2A2TWcz8).
        ExpansionEpisode(17, 29, "Thank You, Daddy", listOf(1137, 1138), SourceType.COMMUNITY_EDIT),
        ExpansionEpisode(17, 30, "The Height of Folly", listOf(1139, 1140), SourceType.COMMUNITY_EDIT),
    ) + (1141..1155).map { original ->
        ExpansionEpisode(17, 31 + original - 1141, eggheadAnimeTitles.getValue(original), listOf(original), SourceType.ORIGINAL)
    }

    // Chronological: Reverie and early Wano precede Egghead.
    val episodes = gapFills + egghead
}
