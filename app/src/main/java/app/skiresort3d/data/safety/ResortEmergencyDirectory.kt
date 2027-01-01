package app.skiresort3d.data.safety

data class ResortEmergencyInfo(
    val resortId: String?,
    val patrolLabel: String?,
    val patrolPhone: String?,
    val emergencyPhone: String = "119",
    val policePhone: String = "110",
)

/**
 * Curated ski patrol / rescue directory for major Japanese ski resorts.
 * Always falls back cleanly to Japan's national emergency number (119 / 110)
 * when no resort-specific patrol phone number is available.
 *
 * NOTE: Verify patrol numbers with local resort announcements each season.
 */
object ResortEmergencyDirectory {
    private val patrolByResortId: Map<String, Pair<String, String>> = mapOf(
        "niseko-united" to ("Niseko Patrol (Grand Hirafu)" to "+81-136-22-0109"),
        "rusutsu" to ("Rusutsu Ski Patrol" to "+81-136-46-3331"),
        "furano" to ("Furano Ski Patrol" to "+81-167-22-1111"),
        "kiroro" to ("Kiroro Ski Patrol" to "+81-135-34-7111"),
        "hoshino-tomamu" to ("Tomamu Resort Patrol" to "+81-167-58-1111"),
        "sapporo-teine" to ("Sapporo Teine Patrol" to "+81-11-682-6000"),
        "sapporo-kokusai" to ("Sapporo Kokusai Patrol" to "+81-11-598-4511"),
        "kamui-ski-links" to ("Kamui Ski Links" to "+81-166-72-2311"),
        "sahoro" to ("Sahoro Resort Patrol" to "+81-156-64-4121"),
        "hakuba-happo-one" to ("Happo-One Patrol" to "+81-261-72-3280"),
        "hakuba-goryu-47" to ("Hakuba Goryu / 47 Patrol" to "+81-261-75-2101"),
        "tsugaike" to ("Tsugaike Kogen Patrol" to "+81-261-83-2255"),
        "hakuba-iwatake" to ("Hakuba Iwatake Patrol" to "+81-261-72-2474"),
        "hakuba-cortina" to ("Hakuba Cortina Patrol" to "+81-261-82-2236"),
        "hakuba-norikura" to ("Hakuba Norikura Patrol" to "+81-261-82-2821"),
        "nozawa-onsen" to ("Nozawa Onsen Patrol" to "+81-269-85-3166"),
        "shiga-kogen" to ("Shiga Kogen Rescue" to "+81-269-34-2404"),
        "shiga-yokoteyama" to ("Yokoteyama Ski Patrol" to "+81-269-34-2600"),
        "myoko" to ("Myoko Akakura / Suginohara" to "+81-255-87-2125"),
        "madarao" to ("Madarao Kogen Patrol" to "+81-269-64-3214"),
        "karuizawa-prince" to ("Karuizawa Prince Patrol" to "+81-267-42-5588"),
        "naeba" to ("Naeba Ski Patrol" to "+81-25-789-4117"),
        "yuzawa-snow-link" to ("GALA / Ishiuchi Patrol" to "+81-25-785-6543"),
        "zao-onsen" to ("Zao Onsen Patrol" to "+81-23-694-9328"),
        "appi-kogen" to ("Appi Kogen Patrol" to "+81-195-73-5111"),
        "geto-kogen" to ("Geto Kogen Patrol" to "+81-197-65-9000"),
        "lotte-arai" to ("Lotte Arai Patrol" to "+81-255-75-1100"),
        "nekoma-mountain" to ("Nekoma Mountain Patrol" to "+81-242-74-5000"),
    )

    fun lookup(resortId: String?): ResortEmergencyInfo {
        val entry = resortId?.trim()?.lowercase()?.let { patrolByResortId[it] }
        return ResortEmergencyInfo(
            resortId = resortId,
            patrolLabel = entry?.first,
            patrolPhone = entry?.second,
            emergencyPhone = "119",
            policePhone = "110",
        )
    }

    fun allPatrolResortIds(): Set<String> = patrolByResortId.keys
}
