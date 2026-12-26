package com.asbai.predictor.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.asbai.predictor.data.SettingsRepository
import com.asbai.predictor.engine.PageReaderEngine
import com.asbai.predictor.engine.ParsedRaceContext
import com.asbai.predictor.engine.QuantPredictor
import com.asbai.predictor.engine.RaceSection
import com.asbai.predictor.model.DiscoveredLink
import com.asbai.predictor.model.ModelWeights
import com.asbai.predictor.model.PreScoredHorse
import com.asbai.predictor.model.PredictionReport
import com.asbai.predictor.model.RiskProfile
import com.asbai.predictor.model.SavedPrediction
import com.asbai.predictor.network.AsbdavaniScraper
import com.asbai.predictor.network.HubClient
import com.asbai.predictor.network.HubIngestHorse
import com.asbai.predictor.network.HubIngestPayload
import com.asbai.predictor.network.HubRaceSummary
import com.asbai.predictor.util.AppUpdateInfo
import com.asbai.predictor.util.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class AppTab(val title: String) {
    PREDICT("پیش‌بینی"),
    BROWSER("مرورگر سایت"),
    HISTORY("تاریخچه"),
    SETTINGS("کالیبراسیون")
}

private fun dateWithOffset(offsetDays: Int = 0, zoneId: String? = null): String {
    val tz = zoneId?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()
    val cal = Calendar.getInstance(tz).apply { add(Calendar.DAY_OF_YEAR, offsetDays) }
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(cal.time)
}

/** تاریخ امروز به وقت محل مسابقه (همان منطقی که کالکتورها استفاده می‌کنند). */
private fun raceLocalToday(sourceName: String): String = when (sourceName) {
    "tjk" -> dateWithOffset(0, "Europe/Istanbul")
    "asbdavani" -> dateWithOffset(0, "Asia/Tehran")
    else -> dateWithOffset(0)
}

/** همان الگوریتم jalali_to_gregorian کالکتور پایتون. */
private fun jalaliToGregorian(jy0: Int, jm: Int, jd: Int): String {
    val jy = jy0 + 1595
    var days = -355668 + (365 * jy) + ((jy / 33) * 8) + (((jy % 33) + 3) / 4) + jd +
        if (jm < 7) (jm - 1) * 31 else ((jm - 7) * 30) + 186
    var gy = 400 * (days / 146097)
    days %= 146097
    if (days > 36524) {
        days -= 1
        gy += 100 * (days / 36524)
        days %= 36524
        if (days >= 365) days += 1
    }
    gy += 4 * (days / 1461)
    days %= 1461
    if (days > 365) {
        gy += (days - 1) / 365
        days = (days - 1) % 365
    }
    var gd = days + 1
    val leap = (gy % 4 == 0 && gy % 100 != 0) || (gy % 400 == 0)
    val monthDays = intArrayOf(0, 31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    var gm = 0
    while (gm < 13 && gd > monthDays[gm]) {
        gd -= monthDays[gm]
        gm++
    }
    return String.format(Locale.US, "%04d-%02d-%02d", gy, gm, gd)
}

/** تاریخ کورس را از خود متن صفحه می‌خواند (میلادی یا شمسی)؛ اگر نبود، تاریخ محلی پیست. */
private fun extractRaceDate(text: String, sourceName: String): String {
    val head = PageReaderEngine.toAsciiDigits(text.take(4000))
    Regex("""\b(202\d)-(\d{1,2})-(\d{1,2})\b""").find(head)?.let { m ->
        val (y, mo, d) = m.destructured
        return String.format(Locale.US, "%04d-%02d-%02d", y.toInt(), mo.toInt(), d.toInt())
    }
    Regex("""\b(14[0-1]\d)[/\-](\d{1,2})[/\-](\d{1,2})\b""").find(head)?.let { m ->
        val (y, mo, d) = m.destructured
        runCatching { return jalaliToGregorian(y.toInt(), mo.toInt(), d.toInt()) }
    }
    if (sourceName == "tjk") {
        Regex("""\b(\d{2})[./](\d{2})[./](202\d)\b""").find(head)?.let { m ->
            val (d, mo, y) = m.destructured
            return "$y-$mo-$d"
        }
    }
    return raceLocalToday(sourceName)
}

data class MainUiState(
    val selectedTab: AppTab = AppTab.PREDICT,
    val urlInput: String = "https://asbdavani.app/racecards",
    val pageTitle: String = "مسابقات اسبدوانی",
    val raceDataInput: String = "",
    val rawPayloadWithJson: String = "",
    val newsNotesInput: String = "",
    val discoveredLinks: List<DiscoveredLink> = emptyList(),
    val raceSections: List<RaceSection> = emptyList(),
    val selectedSectionIndex: Int = 0,
    val scratchedKeys: Set<String> = emptySet(),
    val livePreScores: List<PreScoredHorse> = emptyList(),
    val isFetchingSite: Boolean = false,
    val isAnalyzing: Boolean = false,
    val needsWebViewHint: Boolean = false,
    val hubUrl: String = SettingsRepository.DEFAULT_HUB_URL,
    val ingestSecret: String = "",
    val selectedHubDate: String = dateWithOffset(0),
    val hubRaces: List<HubRaceSummary> = emptyList(),
    val selectedHubRaceId: String? = null,
    val isLoadingHub: Boolean = false,
    val isSyncingToHub: Boolean = false,
    val activeHubContext: ParsedRaceContext? = null,
    val activeHubSourceLabel: String = "",
    val currentReport: PredictionReport? = null,
    val currentPredictionId: String? = null,
    val history: List<SavedPrediction> = emptyList(),
    val weights: ModelWeights = ModelWeights(),
    val riskProfile: RiskProfile = RiskProfile.BALANCED,
    val currentVersionName: String = "1.0",
    val availableUpdate: AppUpdateInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repo = SettingsRepository(appContext)
    private val scraper = AsbdavaniScraper()
    private var splitJob: Job? = null

    private val _uiState = MutableStateFlow(
        MainUiState(
            hubUrl = repo.getHubUrl(),
            ingestSecret = repo.getIngestSecret(),
            weights = repo.getWeights(),
            riskProfile = repo.getRiskProfile(),
            history = repo.getHistory(),
            currentVersionName = AppUpdater.getCurrentVersionName(appContext)
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        checkForAppUpdate(silent = true)
        refreshHubRaces(silent = true)
    }

    fun selectHubDate(dateStr: String) {
        _uiState.update { it.copy(selectedHubDate = dateStr, selectedHubRaceId = null) }
        refreshHubRaces(silent = false)
    }

    fun refreshHubRaces(silent: Boolean = false) {
        val state = _uiState.value
        val url = state.hubUrl
        val dateStr = state.selectedHubDate
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHub = true, errorMessage = if (silent) it.errorMessage else null) }
            HubClient.fetchRaces(url, dateStr).fold(
                onSuccess = { races ->
                    _uiState.update {
                        it.copy(
                            isLoadingHub = false,
                            hubRaces = races,
                            statusMessage = if (!silent) "مخزن آنلاین بروزرسانی شد (${races.size} کورس)." else it.statusMessage
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingHub = false,
                            errorMessage = if (silent) it.errorMessage else (err.message ?: "خطا در اتصال به مخزن کلودفلر")
                        )
                    }
                }
            )
        }
    }

    fun selectHubRace(raceId: String) {
        val url = _uiState.value.hubUrl
        val hubSourceKey = "hub:$raceId"
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingHub = true,
                    selectedHubRaceId = raceId,
                    errorMessage = null,
                    statusMessage = "در حال دریافت دیتای کورس و درصد سایت‌ها..."
                )
            }
            HubClient.fetchRaceDetail(url, raceId).fold(
                onSuccess = { loaded ->
                    _uiState.update {
                        it.copy(
                            isLoadingHub = false,
                            activeHubContext = loaded.context,
                            activeHubSourceLabel = loaded.sourceLabel,
                            scratchedKeys = emptySet(),
                            raceDataInput = "",
                            rawPayloadWithJson = "",
                            raceSections = emptyList(),
                            // اگر این کورس قبلاً تحلیل شده، همان آیتم تاریخچه به‌روز شود نه آیتم تکراری
                            currentPredictionId = repo.getHistory().firstOrNull { h -> h.sourceUrl == hubSourceKey }?.id
                        )
                    }
                    analyzeCurrentRace(saveToHistory = _uiState.value.currentPredictionId == null)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingHub = false,
                            errorMessage = err.message ?: "خطا در دریافت کورس از مخزن",
                            statusMessage = null
                        )
                    }
                }
            )
        }
    }

    fun syncExtractToHub() {
        val state = _uiState.value
        val activeSection = state.raceSections.getOrNull(state.selectedSectionIndex)
        val payloadText = activeSection?.rawChunk ?: state.rawPayloadWithJson.ifBlank { state.raceDataInput }
        if (payloadText.isBlank()) {
            showError("ابتدا از سایت یا مرورگر اطلاعات کورس را استخراج کنید.")
            return
        }
        if (state.ingestSecret.isBlank()) {
            showError("برای ارسال به مخزن، ابتدا INGEST_SECRET را در تب کالیبراسیون وارد و ذخیره کنید.")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingToHub = true, errorMessage = null) }
            val readRes = withContext(Dispatchers.Default) {
                PageReaderEngine.read(payloadText, state.pageTitle, state.urlInput)
            }
            val ctx = readRes.context
            if (ctx.horses.size < 2) {
                _uiState.update { it.copy(isSyncingToHub = false, errorMessage = "داده کافی برای ارسال به مخزن پیدا نشد.") }
                return@launch
            }

            val urlLower = state.urlInput.lowercase(Locale.US)
            val sourceName = when {
                "unibet" in urlLower -> "unibet"
                "tjk" in urlLower -> "tjk"
                // همان نام منبعِ کالکتور، تا آیدی و منبع کورس یکی باشد
                "asbdavani" in urlLower -> "asbdavani"
                else -> "webview"
            }
            // تاریخ کورس از خود صفحه، نه تاریخ گوشی
            val today = extractRaceDate(payloadText, sourceName)

            val raceNum = Regex("""(\d+)\.\s*Ko[sş]u""", RegexOption.IGNORE_CASE).find(ctx.raceTitle)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""(?:دور|Race|Ko[sş]u)\s*(\d+)""", RegexOption.IGNORE_CASE).find(ctx.raceTitle)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""[?&]round=(\d+)""", RegexOption.IGNORE_CASE).find(state.urlInput)?.groupValues?.get(1)?.toIntOrNull()
                ?: 1

            val sehirFromUrl = Regex("""SehirAdi=([^&]+)""", RegexOption.IGNORE_CASE)
                .find(state.urlInput)?.groupValues?.get(1)
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.replace("+", " ")?.trim()

            val trackRaw = sehirFromUrl?.takeIf { it.isNotBlank() }
                ?: ctx.raceTitle.substringBefore("—").trim().take(35).ifBlank { sourceName }

            val asbCardId = Regex("""/racecards/([a-zA-Z0-9]{10,})""").find(state.urlInput)?.groupValues?.get(1)
            val raceId = if ("asbdavani" in urlLower && asbCardId != null) {
                "${today}_asb_${asbCardId.take(10)}_r${raceNum}"
            } else {
                val trackSlug = slugifyTr(trackRaw).ifBlank { sourceName }
                "${today}_${trackSlug}_r${raceNum}"
            }

            val ingestPayload = HubIngestPayload(
                raceId = raceId,
                raceDate = today,
                track = trackRaw.take(35),
                raceNumber = raceNum,
                title = ctx.raceTitle,
                distanceMeters = ctx.distanceMeters,
                surface = ctx.surface,
                source = sourceName,
                horses = ctx.horses.map { h ->
                    HubIngestHorse(
                        number = h.number,
                        gate = h.gate,
                        name = h.horseName,
                        weightKg = h.weightKg,
                        rating = h.rating,
                        formString = h.formString,
                        recentDigits = h.recentDigits,
                        daysSinceLast = h.daysSinceLast,
                        bestTimeSec = h.bestTimeSec,
                        s20Score = h.s20Score,
                        jockey = h.jockey,
                        trainer = h.trainer,
                        owner = h.owner,
                        odds = h.marketOdds,
                        pct = h.marketAgfPct
                    )
                }
            )

            HubClient.ingestRace(state.hubUrl, state.ingestSecret, ingestPayload).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSyncingToHub = false,
                            selectedHubDate = today,
                            statusMessage = "✅ با موفقیت به مخزن کلودفلر ارسال شد (${ctx.horses.size} اسب از $sourceName)."
                        )
                    }
                    refreshHubRaces(silent = true)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSyncingToHub = false, errorMessage = err.message ?: "خطا در ارسال به مخزن") }
                }
            )
        }
    }

    private fun slugifyTr(s: String): String {
        return s.replace("\u0307", "")
            .replace('İ', 'i').replace('I', 'i').replace('ı', 'i')
            .replace('Ş', 's').replace('ş', 's')
            .replace('Ğ', 'g').replace('ğ', 'g')
            .replace('Ü', 'u').replace('ü', 'u')
            .replace('Ö', 'o').replace('ö', 'o')
            .replace('Ç', 'c').replace('ç', 'c')
            .lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9]+"""), "_")
            .trim('_')
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(isCheckingUpdate = true, errorMessage = null, statusMessage = "در حال بررسی نسخه جدید...") }
            AppUpdater.checkForUpdate(appContext).fold(
                onSuccess = { info ->
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = info,
                            statusMessage = when {
                                info != null && !silent -> "نسخه جدید ${info.versionName} پیدا شد!"
                                info == null && !silent -> "شما در حال استفاده از آخرین نسخه (${it.currentVersionName}) هستید."
                                else -> it.statusMessage
                            }
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isCheckingUpdate = false, errorMessage = if (silent) it.errorMessage else (err.message ?: "خطا در بررسی آپدیت"), statusMessage = if (silent) it.statusMessage else null)
                    }
                }
            )
        }
    }

    fun installAvailableUpdate() {
        val update = _uiState.value.availableUpdate ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isDownloadingUpdate = true, updateDownloadProgress = 0, errorMessage = null, statusMessage = "در حال دانلود...") }
            AppUpdater.downloadAndInstall(appContext, update.downloadUrl) { pct -> _uiState.update { it.copy(updateDownloadProgress = pct) } }.fold(
                onSuccess = { started ->
                    _uiState.update { it.copy(isDownloadingUpdate = false, statusMessage = if (started) "فایل آماده شد؛ روی «به‌روزرسانی» بزنید." else "مجوز نصب را فعال کنید.") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isDownloadingUpdate = false, errorMessage = err.message ?: "خطای نصب آپدیت", statusMessage = null) }
                }
            )
        }
    }

    fun dismissUpdateBanner() { _uiState.update { it.copy(availableUpdate = null) } }
    fun selectTab(tab: AppTab) { _uiState.update { it.copy(selectedTab = tab) } }
    fun updateUrlInput(url: String) { _uiState.update { it.copy(urlInput = url) } }
    fun updateNewsNotes(text: String) { _uiState.update { it.copy(newsNotesInput = text) } }
    fun showStatus(msg: String) { _uiState.update { it.copy(statusMessage = msg, errorMessage = null) } }
    fun showError(msg: String) { _uiState.update { it.copy(errorMessage = msg, statusMessage = null) } }
    fun clearMessages() { _uiState.update { it.copy(statusMessage = null, errorMessage = null) } }

    fun updateRaceDataInput(text: String) {
        // متن باید فوری (synchronous) در state بنشیند، وگرنه TextField حروف را گم می‌کند و کرسر می‌پرد
        _uiState.update {
            it.copy(
                raceDataInput = text,
                rawPayloadWithJson = "",
                raceSections = emptyList(),
                scratchedKeys = emptySet(),
                activeHubContext = null,
                selectedHubRaceId = null,
                currentPredictionId = null
            )
        }
        // تقسیم به دورها سنگین است؛ با debounce و فقط برای آخرین متن
        splitJob?.cancel()
        splitJob = viewModelScope.launch {
            delay(350)
            val url = _uiState.value.urlInput
            val sections = withContext(Dispatchers.Default) { PageReaderEngine.splitRaceSections(text, url) }
            _uiState.update {
                if (it.raceDataInput != text) it
                else it.copy(raceSections = sections, selectedSectionIndex = 0)
            }
        }
    }

    fun selectRaceSection(index: Int) {
        if (index !in _uiState.value.raceSections.indices) return
        _uiState.update { it.copy(selectedSectionIndex = index, scratchedKeys = emptySet(), activeHubContext = null, selectedHubRaceId = null) }
        analyzeCurrentRace(saveToHistory = true)
    }

    fun toggleScratchHorse(number: String, horseName: String) {
        val st = _uiState.value
        val hasSource = st.activeHubContext != null || st.raceSections.isNotEmpty() ||
            st.raceDataInput.isNotBlank() || st.rawPayloadWithJson.isNotBlank()
        if (!hasSource) {
            showError("این گزارش از تاریخچه است و داده خامش در دسترس نیست. برای خط زدن، کورس را دوباره از مخزن یا سایت باز کنید.")
            return
        }
        val key = "$number:$horseName"
        val cur = _uiState.value.scratchedKeys.toMutableSet()
        if (key in cur) cur.remove(key) else cur.add(key)
        _uiState.update { it.copy(scratchedKeys = cur) }
        analyzeCurrentRace(saveToHistory = false)
    }

    fun fetchFromSite(customUrl: String? = null) {
        val targetUrl = (customUrl ?: _uiState.value.urlInput).trim()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingSite = true,
                    urlInput = targetUrl,
                    errorMessage = null,
                    statusMessage = "در حال دریافت صفحه...",
                    needsWebViewHint = false,
                    activeHubContext = null,
                    selectedHubRaceId = null,
                    currentPredictionId = null
                )
            }
            scraper.fetchPage(targetUrl).fold(
                onSuccess = { page ->
                    val (sections, parsedCount) = withContext(Dispatchers.Default) {
                        val secs = PageReaderEngine.splitRaceSections(page.extractedText, page.url)
                        val chunk = secs.firstOrNull()?.rawChunk ?: page.extractedText
                        val cnt = PageReaderEngine.read(chunk, page.title, page.url).context.horses.size
                        secs to cnt
                    }
                    _uiState.update {
                        it.copy(
                            isFetchingSite = false, urlInput = page.url, pageTitle = page.title,
                            raceDataInput = page.extractedText, rawPayloadWithJson = "",
                            raceSections = sections, selectedSectionIndex = 0, scratchedKeys = emptySet(),
                            discoveredLinks = page.links, needsWebViewHint = page.likelyNeedsWebView || parsedCount < 2,
                            statusMessage = if (parsedCount >= 2) "اطلاعات دریافت شد ($parsedCount اسب)." else "جدول اسب‌ها با جاوااسکریپت لود می‌شود؛ از تب «مرورگر سایت» بازش کنید."
                        )
                    }
                    if (parsedCount >= 2) analyzeCurrentRace(saveToHistory = true)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isFetchingSite = false, errorMessage = err.message ?: "خطا در ارتباط با سایت", statusMessage = null) }
                }
            )
        }
    }

    fun onWebViewExtracted(title: String, url: String, rawExtracted: String) {
        viewModelScope.launch {
            val cleanVisible = PageReaderEngine.stripCapturedJsonBlocks(rawExtracted)
            val sections = withContext(Dispatchers.Default) { PageReaderEngine.splitRaceSections(cleanVisible, url) }
            _uiState.update {
                it.copy(
                    selectedTab = AppTab.PREDICT, urlInput = url, pageTitle = title.ifBlank { "صفحه زنده مسابقات" },
                    raceDataInput = cleanVisible, rawPayloadWithJson = rawExtracted,
                    raceSections = sections, selectedSectionIndex = 0, scratchedKeys = emptySet(),
                    activeHubContext = null, selectedHubRaceId = null,
                    needsWebViewHint = false, errorMessage = null
                )
            }
            analyzeCurrentRace(saveToHistory = true)
        }
    }

    fun analyzeCurrentRace(saveToHistory: Boolean = true) {
        val state = _uiState.value
        val hubCtx = state.activeHubContext

        if (hubCtx != null) {
            viewModelScope.launch {
                _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
                val result = withContext(Dispatchers.Default) {
                    QuantPredictor.predictFromContext(
                        ctx = hubCtx,
                        sourceLabel = state.activeHubSourceLabel,
                        weights = state.weights,
                        riskProfile = state.riskProfile,
                        newsNotes = state.newsNotesInput,
                        scratchedKeys = state.scratchedKeys
                    )
                }
                val hubKey = state.selectedHubRaceId?.let { "hub:$it" } ?: state.hubUrl
                handlePredictionResult(result, hubKey, hubCtx.raceTitle, saveToHistory)
            }
            return
        }

        val activeSection = state.raceSections.getOrNull(state.selectedSectionIndex)
        val sourcePayload = activeSection?.rawChunk ?: state.rawPayloadWithJson.ifBlank { state.raceDataInput }
        if (sourcePayload.isBlank()) {
            _uiState.update { it.copy(errorMessage = "ابتدا یک کورس از مخزن آنلاین انتخاب کنید یا از سایت دریافت کنید.") }
            return
        }
        val targetTitle = if (activeSection != null) "${state.pageTitle} — ${activeSection.label}" else state.pageTitle

        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            val result = withContext(Dispatchers.Default) {
                QuantPredictor.predict(sourcePayload, targetTitle, state.urlInput, state.weights, state.riskProfile, state.newsNotesInput, state.scratchedKeys)
            }
            handlePredictionResult(result, state.urlInput, state.raceDataInput.take(300), saveToHistory)
        }
    }

    private fun handlePredictionResult(
        result: Result<com.asbai.predictor.engine.QuantPredictionOutput>,
        sourceUrl: String,
        excerpt: String,
        saveToHistory: Boolean
    ) {
        result.fold(
            onSuccess = { out ->
                val timeStr = SimpleDateFormat("yyyy/MM/dd - HH:mm", Locale.US).format(Date(System.currentTimeMillis()))
                val existingId = _uiState.value.currentPredictionId
                val existingItem = if (!saveToHistory && existingId != null) {
                    repo.getHistory().firstOrNull { it.id == existingId }
                } else null

                val targetId = if (existingItem != null) {
                    val preservedReport = out.report.copy(actualWinnerName = existingItem.report.actualWinnerName)
                    repo.updateHistoryItem(
                        existingItem.copy(
                            report = preservedReport,
                            horseFeatures = out.featureVectors
                        )
                    )
                    existingItem.id
                } else {
                    val newId = UUID.randomUUID().toString()
                    repo.addHistory(SavedPrediction(newId, timeStr, sourceUrl, excerpt, out.report, out.featureVectors))
                    newId
                }

                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        currentReport = out.report,
                        currentPredictionId = targetId,
                        livePreScores = out.report.preScores,
                        history = repo.getHistory(),
                        statusMessage = "تحلیل آماده شد (${out.report.horseAnalyses.size} اسب | ${out.report.extractionSource})"
                    )
                }
            },
            onFailure = { err ->
                _uiState.update { it.copy(isAnalyzing = false, errorMessage = err.message ?: "خطا در پردازش صفحه", statusMessage = null) }
            }
        )
    }

    fun recordActualWinner(winnerNumber: String, winnerName: String) {
        val predId = _uiState.value.currentPredictionId ?: return
        val saved = repo.getHistory().firstOrNull { it.id == predId } ?: return
        if (saved.report.actualWinnerName.isNotBlank()) { showStatus("برنده این مسابقه قبلاً ثبت شده است."); return }
        val (newWeights, hitTxt) = QuantPredictor.calibrate(_uiState.value.weights, saved, "$winnerNumber:$winnerName")
        repo.saveWeights(newWeights)
        val updatedReport = saved.report.copy(actualWinnerName = "#$winnerNumber $winnerName")
        repo.updateHistoryItem(saved.copy(report = updatedReport))
        _uiState.update {
            it.copy(weights = newWeights, currentReport = updatedReport, history = repo.getHistory(), statusMessage = "$hitTxt (دقت ۳تای اول: ${newWeights.top3Hits}/${newWeights.totalRacesLogged})")
        }
    }

    fun saveCalibration(weights: ModelWeights, riskProfile: RiskProfile) {
        repo.saveWeights(weights)
        repo.saveRiskProfile(riskProfile)
        _uiState.update { it.copy(weights = weights, riskProfile = riskProfile, statusMessage = "تنظیمات و وزن‌ها ذخیره شدند.", errorMessage = null) }
    }

    fun saveHubSettings(hubUrl: String, ingestSecret: String) {
        repo.saveHubUrl(hubUrl)
        repo.saveIngestSecret(ingestSecret)
        _uiState.update {
            it.copy(
                hubUrl = repo.getHubUrl(),
                ingestSecret = repo.getIngestSecret(),
                statusMessage = "تنظیمات مخزن کلودفلر ذخیره شد.",
                errorMessage = null
            )
        }
        refreshHubRaces(silent = false)
    }

    fun resetWeights() { _uiState.update { it.copy(weights = repo.resetWeights(), statusMessage = "وزن‌ها بازنشانی شدند.") } }

    fun openHistoryItem(item: SavedPrediction) {
        _uiState.update {
            it.copy(
                currentReport = item.report,
                currentPredictionId = item.id,
                livePreScores = item.report.preScores,
                scratchedKeys = item.report.scratchedKeys.toSet(),
                activeHubContext = null,
                selectedHubRaceId = null,
                // داده خام کورس قبلی پاک شود، وگرنه «خط زدن» کورس دیگری را تحلیل و روی این آیتم ذخیره می‌کند
                raceDataInput = "",
                rawPayloadWithJson = "",
                raceSections = emptyList(),
                selectedSectionIndex = 0,
                urlInput = item.sourceUrl.takeUnless { u -> u.startsWith("hub:") } ?: it.urlInput,
                selectedTab = AppTab.PREDICT,
                statusMessage = "گزارش تاریخچه (${item.timestamp}) بارگذاری شد."
            )
        }
    }

    fun deleteHistoryItem(id: String) {
        repo.deleteHistory(id)
        _uiState.update { it.copy(history = repo.getHistory(), statusMessage = "از تاریخچه حذف شد.") }
    }
}
