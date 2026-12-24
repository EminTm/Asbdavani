package com.asbai.predictor.network

import com.asbai.predictor.engine.ParsedRaceContext
import com.asbai.predictor.model.ParsedHorseRow
import com.asbai.predictor.model.SiteOddsInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

@Serializable
data class HubRaceSummary(
    val id: String = "",
    @SerialName("race_date") val raceDate: String = "",
    val track: String = "",
    @SerialName("race_number") val raceNumber: Int = 1,
    val title: String = "",
    @SerialName("distance_m") val distanceMeters: Int? = null,
    val surface: String = "",
    @SerialName("start_time") val startTime: String = "",
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class HubRacesResponse(
    val date: String = "",
    val races: List<HubRaceSummary> = emptyList()
)

@Serializable
data class HubSiteOddsDto(
    @SerialName("opening_odds") val openingOdds: Double? = null,
    @SerialName("live_odds") val liveOdds: Double? = null,
    @SerialName("fair_prob_pct") val fairProbPct: Double? = null
)

@Serializable
data class HubHorseDto(
    val number: String = "-",
    val gate: Int? = null,
    val name: String = "",
    @SerialName("weight_kg") val weightKg: Double? = null,
    val rating: Double? = null,
    @SerialName("form_string") val formString: String? = null,
    @SerialName("recent_digits") val recentDigits: List<Int> = emptyList(),
    @SerialName("days_since_last") val daysSinceLast: Int? = null,
    @SerialName("best_time_sec") val bestTimeSec: Double? = null,
    @SerialName("s20_score") val s20Score: Int? = null,
    val jockey: String = "",
    val trainer: String = "",
    val owner: String = "",
    @SerialName("market_consensus_pct") val marketConsensusPct: Double? = null,
    val sites: Map<String, HubSiteOddsDto> = emptyMap()
)

@Serializable
data class HubRaceDetailResponse(
    val race: HubRaceSummary,
    val horses: List<HubHorseDto> = emptyList()
)

@Serializable
data class HubIngestHorse(
    val number: String,
    val gate: Int? = null,
    val name: String,
    @SerialName("weight_kg") val weightKg: Double? = null,
    val rating: Double? = null,
    @SerialName("form_string") val formString: String? = null,
    @SerialName("recent_digits") val recentDigits: List<Int> = emptyList(),
    @SerialName("days_since_last") val daysSinceLast: Int? = null,
    @SerialName("best_time_sec") val bestTimeSec: Double? = null,
    @SerialName("s20_score") val s20Score: Int? = null,
    val jockey: String = "",
    val trainer: String = "",
    val owner: String = "",
    val odds: Double? = null,
    val pct: Double? = null
)

@Serializable
data class HubIngestPayload(
    @SerialName("race_id") val raceId: String,
    @SerialName("race_date") val raceDate: String,
    val track: String,
    @SerialName("race_number") val raceNumber: Int,
    val title: String,
    @SerialName("distance_m") val distanceMeters: Int? = null,
    val surface: String = "",
    @SerialName("start_time") val startTime: String = "",
    val source: String,
    val horses: List<HubIngestHorse>
)

data class HubRaceLoaded(
    val summary: HubRaceSummary,
    val context: ParsedRaceContext,
    val sourceLabel: String
)

object HubClient {

    private val client = HttpClientProvider.sharedClient

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun fetchRaces(hubBaseUrl: String, dateStr: String): Result<List<HubRaceSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = hubBaseUrl.trim().trimEnd('/')
                require(base.startsWith("http")) { "آدرس مخزن کلودفلر معتبر نیست." }
                val url = "$base/api/races?date=${URLEncoder.encode(dateStr, "UTF-8")}"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("خطای مخزن کلودفلر (کد ${res.code})")
                    val body = res.body?.string().orEmpty()
                    json.decodeFromString<HubRacesResponse>(body).races
                }
            }
        }

    suspend fun fetchRaceDetail(hubBaseUrl: String, raceId: String): Result<HubRaceLoaded> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = hubBaseUrl.trim().trimEnd('/')
                val encodedId = URLEncoder.encode(raceId, "UTF-8").replace("+", "%20")
                val req = Request.Builder().url("$base/api/races/$encodedId").get().build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("خطای دریافت کورس از مخزن (کد ${res.code})")
                    val body = res.body?.string().orEmpty()
                    val detail = json.decodeFromString<HubRaceDetailResponse>(body)

                    val horses = detail.horses.map { h ->
                        val breakdown = h.sites.mapValues { (_, dto) ->
                            SiteOddsInfo(
                                openingOdds = dto.openingOdds,
                                liveOdds = dto.liveOdds,
                                fairProbPct = dto.fairProbPct
                            )
                        }
                        val matchedSites = h.sites.values.filter {
                            (it.openingOdds ?: 0.0) > 1.0 && (it.liveOdds ?: 0.0) > 1.0
                        }
                        val avgOpening = if (matchedSites.isNotEmpty()) {
                            matchedSites.mapNotNull { it.openingOdds }.average()
                        } else null
                        val liveOddsList = h.sites.values.mapNotNull { it.liveOdds?.takeIf { o -> o > 1.0 } }
                        val avgLiveOdds = if (liveOddsList.isNotEmpty()) liveOddsList.average() else null

                        ParsedHorseRow(
                            number = h.number,
                            gate = h.gate,
                            horseName = h.name,
                            weightKg = h.weightKg,
                            rating = h.rating,
                            formString = h.formString,
                            recentDigits = h.recentDigits,
                            daysSinceLast = h.daysSinceLast,
                            bestTimeSec = h.bestTimeSec,
                            s20Score = h.s20Score,
                            openingOdds = avgOpening,
                            marketOdds = avgLiveOdds,
                            marketAgfPct = h.marketConsensusPct,
                            owner = h.owner,
                            trainer = h.trainer,
                            jockey = h.jockey,
                            marketConsensusPct = h.marketConsensusPct,
                            siteBreakdown = breakdown
                        )
                    }

                    val titleWithTime = buildString {
                        append(detail.race.title)
                        if (detail.race.startTime.isNotBlank()) append(" (${detail.race.startTime})")
                    }
                    val siteNames = detail.horses.flatMap { it.sites.keys }.distinct()
                    val sitesTxt = if (siteNames.isNotEmpty()) " | سایت‌ها: ${siteNames.joinToString("، ")}" else ""

                    HubRaceLoaded(
                        summary = detail.race,
                        context = ParsedRaceContext(
                            raceTitle = titleWithTime,
                            distanceMeters = detail.race.distanceMeters,
                            surface = detail.race.surface,
                            horses = horses
                        ),
                        sourceLabel = "مخزن آنلاین کلودفلر (${horses.size} اسب$sitesTxt ✅)"
                    )
                }
            }
        }

    suspend fun ingestRace(hubBaseUrl: String, ingestSecret: String, payload: HubIngestPayload): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = hubBaseUrl.trim().trimEnd('/')
                require(base.startsWith("http")) { "آدرس مخزن معتبر نیست." }
                require(ingestSecret.isNotBlank()) { "رمز ارسال به مخزن (INGEST_SECRET) در تب کالیبراسیون وارد نشده است." }

                val body = json.encodeToString(payload)
                    .toRequestBody("application/json; charset=utf-8".toMediaType())

                val req = Request.Builder()
                    .url("$base/api/ingest")
                    .header("Authorization", "Bearer ${ingestSecret.trim()}")
                    .post(body)
                    .build()

                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("خطا در ثبت داخل مخزن (کد ${res.code})")
                }
            }
        }
}
