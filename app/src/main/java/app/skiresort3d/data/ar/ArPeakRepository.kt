package app.skiresort3d.data.ar

import app.skiresort3d.data.repository.PackRepository
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline peak database combining:
 * 1. Curated Japan 100 Famous Mountains & major alpine peaks (works anywhere in Japan offline).
 * 2. Local resort pack landmarks.json peaks (high-density local ridges & summits within 32 km).
 */
class ArPeakRepository(
    private val packRepository: PackRepository,
) {
    fun loadPeaksForResort(resortId: String?): List<ArPeak> {
        val merged = ArrayList<ArPeak>(JAPAN_PEAKS_OFFLINE.size + 40)
        if (!resortId.isNullOrBlank()) {
            merged.addAll(loadPackLandmarks(resortId))
        }
        // Append curated Japan peaks that are not duplicates of pack landmarks (within 350 m)
        for (jp in JAPAN_PEAKS_OFFLINE) {
            val isDup = merged.any { existing ->
                val (dist, _) = ArPeakMath.distanceAndBearing(
                    existing.lat,
                    existing.lon,
                    jp.lat,
                    jp.lon,
                )
                dist < 350.0
            }
            if (!isDup) merged.add(jp)
        }
        return merged
    }

    private fun loadPackLandmarks(resortId: String): List<ArPeak> {
        val manifestText = packRepository.openPackAsset(resortId, "manifest.json")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return emptyList()
        val manifest = runCatching { JSONObject(manifestText) }.getOrNull() ?: return emptyList()
        val origin = manifest.optJSONObject("origin") ?: return emptyList()
        val originLat = origin.optDouble("lat", Double.NaN)
        val originLon = origin.optDouble("lon", Double.NaN)
        if (!originLat.isFinite() || !originLon.isFinite()) return emptyList()

        val lmUrl = manifest.optJSONObject("layers")
            ?.optJSONObject("landmarks")
            ?.optString("url", "landmarks.json")
            ?.takeIf { it.isNotBlank() } ?: "landmarks.json"

        val lmText = packRepository.openPackAsset(resortId, lmUrl)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return emptyList()

        return parseLandmarksJson(lmText, resortId, originLat, originLon)
    }

    companion object {
        fun parseLandmarksJson(
            jsonText: String,
            resortId: String,
            originLat: Double,
            originLon: Double,
        ): List<ArPeak> {
            val arr = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
            val out = ArrayList<ArPeak>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val kind = obj.optString("kind", "peak")
                if (kind != "peak" && kind != "volcano" && kind != "saddle") continue
                val x = obj.optDouble("x", Double.NaN)
                val z = obj.optDouble("z", Double.NaN)
                val ele = obj.optDouble("elevation", Double.NaN)
                if (!x.isFinite() || !z.isFinite() || !ele.isFinite()) continue

                val ja = obj.optString("ja", "").takeIf { it != "null" }.orEmpty()
                val en = obj.optString("en", "").takeIf { it != "null" }.orEmpty()
                val zh = obj.optString("zh", "").takeIf { it != "null" }.orEmpty()
                if (ja.isBlank() && en.isBlank() && zh.isBlank()) continue

                val (lat, lon) = ArPeakMath.worldToLatLon(originLat, originLon, x, z)
                out.add(
                    ArPeak(
                        id = "pack-$resortId-$i",
                        nameZh = zh.ifBlank { ja.ifBlank { en } },
                        nameJa = ja.ifBlank { zh.ifBlank { en } },
                        nameEn = en.ifBlank { ja.ifBlank { zh } },
                        lat = lat,
                        lon = lon,
                        elevationM = ele,
                        source = "pack",
                    ),
                )
            }
            return out
        }

        val JAPAN_PEAKS_OFFLINE: List<ArPeak> = listOf(
            // Hokkaido
            ArPeak("jp-rishiri", "利尻山", "利尻山", "Mt. Rishiri", 45.1822, 141.2422, 1721.0),
            ArPeak("jp-asahidake", "大雪山旭岳", "大雪山旭岳", "Mt. Asahidake", 43.6636, 142.8542, 2291.0),
            ArPeak("jp-kurodake", "黑岳", "黒岳", "Mt. Kurodake", 43.6975, 142.9203, 1984.0),
            ArPeak("jp-tomuraushi", "富良牛山", "トムラウシ山", "Mt. Tomuraushi", 43.5272, 142.8489, 2141.0),
            ArPeak("jp-tokachi", "十勝岳", "十勝岳", "Mt. Tokachi", 43.4178, 142.6861, 2077.0),
            ArPeak("jp-yotei", "羊蹄山", "羊蹄山", "Mt. Yotei", 42.8267, 140.8114, 1898.0),
            ArPeak("jp-niseko-annupuri", "二世谷安努普利", "ニセコアンヌプリ", "Mt. Niseko-Annupuri", 42.8753, 140.6586, 1308.0),
            ArPeak("jp-shiribetsu", "尻別岳", "尻別岳", "Mt. Shiribetsu", 42.7703, 140.9161, 1107.0),
            ArPeak("jp-rausu", "羅臼岳", "羅臼岳", "Mt. Rausu", 44.0758, 145.1219, 1661.0),
            ArPeak("jp-poroshiri", "幌尻岳", "幌尻岳", "Mt. Poroshiri", 42.7192, 142.6828, 2052.0),
            // Tohoku
            ArPeak("jp-iwaki", "岩木山", "岩木山", "Mt. Iwaki", 40.6561, 140.3033, 1625.0),
            ArPeak("jp-hakkoda", "八甲田山", "八甲田山", "Mt. Hakkoda", 40.6589, 140.8772, 1584.0),
            ArPeak("jp-hachimantai", "八幡平", "八幡平", "Mt. Hachimantai", 39.9578, 140.8542, 1613.0),
            ArPeak("jp-iwate", "岩手山", "岩手山", "Mt. Iwate", 39.8528, 141.0011, 2038.0),
            ArPeak("jp-akita-koma", "秋田駒岳", "秋田駒ヶ岳", "Mt. Akita-Komagatake", 39.7611, 140.7997, 1637.0),
            ArPeak("jp-chokai", "鳥海山", "鳥海山", "Mt. Chokai", 39.0992, 140.0511, 2236.0),
            ArPeak("jp-gassan", "月山", "月山", "Mt. Gassan", 38.5486, 140.0267, 1984.0),
            ArPeak("jp-zao", "藏王山（熊野岳）", "蔵王山（熊野岳）", "Mt. Zao", 38.1442, 140.4408, 1841.0),
            ArPeak("jp-bandai", "磐梯山", "磐梯山", "Mt. Bandai", 37.6011, 140.0722, 1816.0),
            ArPeak("jp-azuma", "西吾妻山", "西吾妻山", "Mt. Nishi-Azuma", 37.7347, 140.2442, 2035.0),
            // Kanto / Joshinetsu
            ArPeak("jp-nikko-shirane", "日光白根山", "日光白根山", "Mt. Nikko-Shirane", 36.7986, 139.3761, 2578.0),
            ArPeak("jp-hiuchi", "燧岳", "燧ヶ岳", "Mt. Hiuchigatake", 36.9531, 139.2886, 2356.0),
            ArPeak("jp-shibutsu", "至佛山", "至仏山", "Mt. Shibutsu", 36.9036, 139.1731, 2228.0),
            ArPeak("jp-tanigawa", "谷川岳", "谷川岳", "Mt. Tanigawa", 36.8372, 138.9300, 1977.0),
            ArPeak("jp-naeba", "苗場山", "苗場山", "Mt. Naeba", 36.8458, 138.6903, 2145.0),
            ArPeak("jp-myoko", "妙高山", "妙高山", "Mt. Myoko", 36.8908, 138.1133, 2454.0),
            ArPeak("jp-hiuchiyama", "火打山", "火打山", "Mt. Hiuchiyama", 36.9242, 138.0672, 2462.0),
            ArPeak("jp-asama", "淺間山", "浅間山", "Mt. Asama", 36.4064, 138.5231, 2568.0),
            // Northern / Central / Southern Alps & Fuji
            ArPeak("jp-shirouma", "白馬岳", "白馬岳", "Mt. Shirouma", 36.7586, 137.7586, 2932.0),
            ArPeak("jp-shakushi", "杓子岳", "杓子岳", "Mt. Shakushi", 36.7408, 137.7594, 2812.0),
            ArPeak("jp-yarigatake-hakuba", "白馬鑓岳", "白馬鑓ヶ岳", "Mt. Hakuba-Yari", 36.7314, 137.7556, 2903.0),
            ArPeak("jp-karamatsu", "唐松岳", "唐松岳", "Mt. Karamatsu", 36.6872, 137.7547, 2696.0),
            ArPeak("jp-goryu", "五龍岳", "五竜岳", "Mt. Goryu", 36.6583, 137.7528, 2814.0),
            ArPeak("jp-kashimayari", "鹿島槍岳", "鹿島槍ヶ岳", "Mt. Kashimayari", 36.6247, 137.7472, 2889.0),
            ArPeak("jp-tsurugi", "劍岳", "剱岳", "Mt. Tsurugi", 36.6233, 137.6175, 2999.0),
            ArPeak("jp-tateyama", "立山（大汝山）", "立山（大汝山）", "Mt. Tateyama", 36.5758, 137.6194, 3015.0),
            ArPeak("jp-yari", "槍岳", "槍ヶ岳", "Mt. Yarigatake", 36.3419, 137.6475, 3180.0),
            ArPeak("jp-hotaka", "奧穗高岳", "奥穂高岳", "Mt. Okuhotaka", 36.2892, 137.6481, 3190.0),
            ArPeak("jp-norikura", "乘鞍岳（劍峰）", "乗鞍岳（剣ヶ峰）", "Mt. Norikura", 36.1064, 137.5536, 3026.0),
            ArPeak("jp-ontake", "御嶽山", "御嶽山", "Mt. Ontake", 35.8928, 137.4803, 3067.0),
            ArPeak("jp-kisokoma", "木曾駒岳", "木曽駒ヶ岳", "Mt. Kisokoma", 35.7894, 137.8044, 2956.0),
            ArPeak("jp-yatsugatake", "赤岳（八岳）", "赤岳（八ヶ岳）", "Mt. Akadake", 35.9708, 138.3700, 2899.0),
            ArPeak("jp-kitadake", "北岳", "北岳", "Mt. Kitadake", 35.6744, 138.2389, 3193.0),
            ArPeak("jp-fuji", "富士山", "富士山", "Mt. Fuji", 35.3606, 138.7274, 3776.0),
            // West Japan
            ArPeak("jp-hakusan", "白山", "白山", "Mt. Hakusan", 36.1550, 136.7714, 2702.0),
            ArPeak("jp-ibuki", "伊吹山", "伊吹山", "Mt. Ibuki", 35.4178, 136.4064, 1377.0),
            ArPeak("jp-daisen", "大山", "大山", "Mt. Daisen", 35.3711, 133.5419, 1729.0),
        )
    }
}
