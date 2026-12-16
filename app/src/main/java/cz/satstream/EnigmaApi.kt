package cz.satstream

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Channel(
    val name: String,
    val sref: String
)

data class Bouquet(
    val name: String,
    val sref: String,
    val channels: List<Channel>
)

data class EpgEvent(
    val title: String,
    val beginSec: Long,
    val durationSec: Long,
    val nowSec: Long,
    val description: String = ""
) {
    val endSec: Long get() = beginSec + durationSec
    val progress: Int
        get() {
            val current = System.currentTimeMillis() / 1000L
            val refNow = if (current > beginSec) current else nowSec
            return if (durationSec > 0) {
                (((refNow - beginSec) * 100L) / durationSec).toInt().coerceIn(0, 100)
            } else 0
        }
}

data class ChannelEpg(
    val now: EpgEvent? = null,
    val nextList: List<EpgEvent> = emptyList()
)

data class EpgCacheResult(
    val data: Map<String, ChannelEpg>,
    val savedAtMs: Long
)

object EnigmaApi {

    private fun extractDescription(eObj: JSONObject): String {
        val shortDesc = eObj.optString("shortdesc", "").trim()
        val longDesc = eObj.optString("longdesc", "").trim()
        return when {
            longDesc.isNotEmpty() && shortDesc.isNotEmpty() && !longDesc.contains(shortDesc, ignoreCase = true) ->
                "$shortDesc\n\n$longDesc"
            longDesc.isNotEmpty() -> longDesc
            shortDesc.isNotEmpty() -> shortDesc
            else -> ""
        }
    }

    private fun httpGet(urlStr: String, readTimeoutMs: Int = 10000): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3000
            readTimeout = readTimeoutMs
            setRequestProperty("Connection", "close")
        }
        try {
            if (conn.responseCode != 200) {
                throw RuntimeException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun zap(ip: String, channelRef: String): Boolean {
        val encodedRef = URLEncoder.encode(channelRef, "UTF-8")
        val body = httpGet("http://$ip/api/zap?sRef=$encodedRef", readTimeoutMs = 4000)
        return try {
            val root = JSONObject(body)
            root.optBoolean("result", true)
        } catch (_: Exception) {
            true
        }
    }

    fun restartSoftcam(ip: String): Boolean {
        val endpoints = listOf(
            "http://$ip/api/restartsoftcam",
            "http://$ip/web/restartsoftcam"
        )
        for (url in endpoints) {
            try {
                val body = httpGet(url, readTimeoutMs = 5000)
                if (body.contains("\"result\":true", ignoreCase = true) ||
                    body.contains("<e2state>True</e2state>", ignoreCase = true) ||
                    body.isNotBlank()
                ) {
                    return true
                }
            } catch (_: Exception) {
                // Try fallback endpoint
            }
        }
        return false
    }

    fun fetchCurrentServiceRef(ip: String): String? {
        return try {
            val body = httpGet("http://$ip/api/getcurrent", readTimeoutMs = 5000)
            val root = JSONObject(body)
            val info = root.optJSONObject("info")
            val now = root.optJSONObject("now")
            val candidates = listOf(
                info?.optString("ref", "") ?: "",
                info?.optString("sref", "") ?: "",
                now?.optString("sref", "") ?: ""
            )
            candidates.firstOrNull { it.isNotBlank() && it != "N/A" }?.trim()
        } catch (_: Exception) {
            null
        }
    }

    fun fetchBouquets(ip: String): List<Bouquet> {
        val body = httpGet("http://$ip/api/getallservices")
        val root = JSONObject(body)
        val services = root.optJSONArray("services") ?: return emptyList()
        val result = mutableListOf<Bouquet>()

        for (i in 0 until services.length()) {
            val bObj = services.getJSONObject(i)
            val bName = bObj.optString("servicename", "Buket ${i + 1}")
            val bRef = bObj.optString("servicereference", "")
            val sub = bObj.optJSONArray("subservices") ?: continue

            val channels = mutableListOf<Channel>()
            for (j in 0 until sub.length()) {
                val cObj = sub.getJSONObject(j)
                val cName = cObj.optString("servicename", "").trim()
                val cRef = cObj.optString("servicereference", "").trim()
                if (cName.isNotEmpty() && cRef.isNotEmpty() &&
                    !cRef.startsWith("1:64:") && !cRef.startsWith("1:320:")
                ) {
                    channels.add(Channel(cName, cRef))
                }
            }
            if (channels.isNotEmpty()) {
                result.add(Bouquet(bName, bRef, channels))
            }
        }
        return result
    }

    fun fetchNowNextEpg(ip: String, bouquetRef: String): Map<String, ChannelEpg> {
        val encodedRef = URLEncoder.encode(bouquetRef, "UTF-8")
        val body = httpGet("http://$ip/api/epgnownext?bRef=$encodedRef", readTimeoutMs = 5000)
        return parseEventsJson(body, maxNext = 2)
    }

    fun fetchMultiEpg(ip: String, bouquetRef: String, maxNext: Int = 40): Map<String, ChannelEpg> {
        val encodedRef = URLEncoder.encode(bouquetRef, "UTF-8")
        val body = try {
            httpGet("http://$ip/api/epgmulti?bRef=$encodedRef", readTimeoutMs = 15000)
        } catch (_: Exception) {
            httpGet("http://$ip/api/epgnownext?bRef=$encodedRef", readTimeoutMs = 10000)
        }
        return parseEventsJson(body, maxNext)
    }

    fun fetchChannelEpg(ip: String, channelRef: String, maxNext: Int = 40): ChannelEpg {
        val encodedRef = URLEncoder.encode(channelRef, "UTF-8")
        val body = httpGet("http://$ip/api/epgservice?sRef=$encodedRef", readTimeoutMs = 8000)
        val root = JSONObject(body)
        val events = root.optJSONArray("events") ?: return ChannelEpg()

        val fallbackNow = System.currentTimeMillis() / 1000L
        val upcoming = mutableListOf<EpgEvent>()

        for (i in 0 until events.length()) {
            val eObj = events.getJSONObject(i)
            val title = eObj.optString("title", "").trim()
            if (title.isEmpty()) continue

            val beginSec = eObj.optLong("begin_timestamp", 0L)
            val durationSec = eObj.optLong("duration_sec", 0L)
            val nowSec = eObj.optLong("now_timestamp", fallbackNow)

            if (beginSec + durationSec > nowSec) {
                upcoming.add(
                    EpgEvent(
                        title = title,
                        beginSec = beginSec,
                        durationSec = durationSec,
                        nowSec = nowSec,
                        description = extractDescription(eObj)
                    )
                )
            }
        }

        upcoming.sortBy { it.beginSec }
        val nowEv = upcoming.firstOrNull()
        val nextEvs = if (upcoming.size > 1) upcoming.drop(1).take(maxNext) else emptyList()
        return ChannelEpg(now = nowEv, nextList = nextEvs)
    }

    private fun parseEventsJson(body: String, maxNext: Int): Map<String, ChannelEpg> {
        val root = JSONObject(body)
        val events = root.optJSONArray("events") ?: return emptyMap()

        val grouped = mutableMapOf<String, MutableList<EpgEvent>>()
        val fallbackNow = System.currentTimeMillis() / 1000L

        for (i in 0 until events.length()) {
            val eObj = events.getJSONObject(i)
            val sref = eObj.optString("sref", "").trim()
            val title = eObj.optString("title", "").trim()
            if (sref.isEmpty() || title.isEmpty()) continue

            val beginSec = eObj.optLong("begin_timestamp", 0L)
            val durationSec = eObj.optLong("duration_sec", 0L)
            val nowSec = eObj.optLong("now_timestamp", fallbackNow)

            if (beginSec + durationSec > nowSec) {
                grouped.getOrPut(sref) { mutableListOf() }.add(
                    EpgEvent(title, beginSec, durationSec, nowSec, extractDescription(eObj))
                )
            }
        }

        val map = mutableMapOf<String, ChannelEpg>()
        for ((sref, list) in grouped) {
            list.sortBy { it.beginSec }
            val nowEv = list.firstOrNull()
            val nextList = if (list.size > 1) list.drop(1).take(maxNext) else emptyList()
            map[sref] = ChannelEpg(now = nowEv, nextList = nextList)
        }
        return map
    }

    fun saveEpgCache(cacheDir: File, ip: String, bouquetRef: String, epgMap: Map<String, ChannelEpg>) {
        try {
            val root = JSONObject()
            root.put("savedAt", System.currentTimeMillis())
            val channelsObj = JSONObject()
            for ((sref, chEpg) in epgMap) {
                val arr = JSONArray()
                val all = mutableListOf<EpgEvent>()
                if (chEpg.now != null) all.add(chEpg.now)
                all.addAll(chEpg.nextList)
                for (ev in all) {
                    val o = JSONObject()
                    o.put("t", ev.title)
                    o.put("b", ev.beginSec)
                    o.put("d", ev.durationSec)
                    if (ev.description.isNotEmpty()) o.put("desc", ev.description)
                    arr.put(o)
                }
                channelsObj.put(sref, arr)
            }
            root.put("data", channelsObj)
            val f = File(cacheDir, "epg_${ip.hashCode()}_${bouquetRef.hashCode()}.json")
            f.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Cache write error is non-fatal
        }
    }

    fun loadEpgCache(cacheDir: File, ip: String, bouquetRef: String, maxNext: Int = 40): Map<String, ChannelEpg> {
        return loadEpgCacheWithMeta(cacheDir, ip, bouquetRef, maxNext).data
    }

    fun loadEpgCacheWithMeta(cacheDir: File, ip: String, bouquetRef: String, maxNext: Int = 40): EpgCacheResult {
        return try {
            val f = File(cacheDir, "epg_${ip.hashCode()}_${bouquetRef.hashCode()}.json")
            if (!f.exists()) return EpgCacheResult(emptyMap(), 0L)
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val savedAt = root.optLong("savedAt", 0L)
            val data = root.optJSONObject("data") ?: return EpgCacheResult(emptyMap(), savedAt)
            val nowSec = System.currentTimeMillis() / 1000L
            val result = mutableMapOf<String, ChannelEpg>()

            val keys = data.keys()
            while (keys.hasNext()) {
                val sref = keys.next()
                val arr = data.optJSONArray(sref) ?: continue
                val upcoming = mutableListOf<EpgEvent>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val b = o.optLong("b", 0L)
                    val d = o.optLong("d", 0L)
                    val t = o.optString("t", "")
                    val desc = o.optString("desc", "")
                    if (t.isNotEmpty() && b + d > nowSec) {
                        upcoming.add(EpgEvent(t, b, d, nowSec, desc))
                    }
                }
                upcoming.sortBy { it.beginSec }
                if (upcoming.isNotEmpty()) {
                    result[sref] = ChannelEpg(
                        now = upcoming.firstOrNull(),
                        nextList = if (upcoming.size > 1) upcoming.drop(1).take(maxNext) else emptyList()
                    )
                }
            }
            EpgCacheResult(result, savedAt)
        } catch (_: Exception) {
            EpgCacheResult(emptyMap(), 0L)
        }
    }

    fun streamUrl(ip: String, channelRef: String): String {
        return "http://$ip:8001/$channelRef"
    }
}
