package com.asbai.predictor.engine

import com.asbai.predictor.model.ParsedHorseRow

object TjkReader {

    private val agfRegex = Regex("""%\s*(\d+(?:[.,]\d+)?)|(\d+(?:[.,]\d+)?)\s*%""")
    private val timeDotRegex = Regex("""\b(\d)[.:](\d{2})[.:](\d{2})\b""")
    private val tooltipRegex = Regex(
        """(?:kapal[ıi]\s*g[öo]zl[üu]k|dilinin\s*ba[ğg]lanaca[ğg][ıi]n[ıi]|kulakl[ıi]k\s*tak[ıi]laca[ğg][ıi]n[ıi]|ring\s*mahalinden|starta\s*kadar|tak[ıi]laca[ğg][ıi]n[ıi]\s*ifade|ba[ğg]lanaca[ğg][ıi]n[ıi]\s*ifade|ifade\s*eder).*$""",
        RegexOption.IGNORE_CASE
    )
    private val equipRegex = Regex("""\b(?:KG|DB|SKG|SK|GKR|YP|ÖG|TGK|DS|BB|K)\b""")

    private fun normTr(s: String): String {
        return s.replace("\u0307", "")
            .replace('İ', 'I').replace('ı', 'i')
            .replace('Ş', 'S').replace('ş', 's')
            .replace('Ğ', 'G').replace('ğ', 'g')
            .replace('Ü', 'U').replace('ü', 'u')
            .replace('Ö', 'O').replace('ö', 'o')
            .replace('Ç', 'C').replace('ç', 'c')
            .lowercase()
            .trim()
    }

    fun splitSections(rawText: String): List<RaceSection> {
        val lines = PageReaderEngine.toAsciiDigits(rawText).lines()
        val headerIndices = mutableListOf<Int>()

        for (i in lines.indices) {
            val ln = lines[i]
            if (!ln.contains("|")) continue
            val cells = ln.split("|").map { normTr(it) }
            val hasAt = cells.any { Regex("""at\s*ism""").containsMatchIn(it) }
            val hasJokey = cells.any { "jokey" in it }
            if (hasAt && hasJokey) headerIndices.add(i)
        }

        if (headerIndices.size <= 1) return emptyList()

        return headerIndices.mapIndexed { k, hIdx ->
            val start = maxOf(0, hIdx - 8)
            val end = headerIndices.getOrNull(k + 1)?.let { maxOf(start + 1, it - 8) } ?: lines.size
            val chunk = lines.subList(start, end).joinToString("\n")
            val kosu = Regex("""(\d+)\.\s*kosu""").find(normTr(chunk))?.groupValues?.get(1)
            RaceSection(label = kosu?.let { "دور $it" } ?: "دور ${k + 1}", rawChunk = chunk)
        }
    }

    fun read(cleanText: String, pageTitle: String, sourceUrl: String): ReadPageResult {
        val lines = PageReaderEngine.toAsciiDigits(cleanText).lines().map { it.trim() }.filter { it.isNotEmpty() }

        var distMeters: Int? = null
        var surface = ""
        for (ln in lines) {
            val dm = Regex("""(\d{3,4})\s*(?:m\.?\s*)?(cim|kum|sentetik)""").find(normTr(ln))
            if (dm != null) {
                val d = dm.groupValues[1].toIntOrNull()
                if (d != null && d in 800..4000) {
                    distMeters = d
                    val s = dm.groupValues[2]
                    surface = when {
                        "cim" in s -> "چمن"
                        "kum" in s -> "خاکی"
                        "sentetik" in s -> "سنتتیک"
                        else -> ""
                    }
                    break
                }
            }
        }

        val horses = parseTables(lines)
        val cityLine = lines.firstOrNull { it.startsWith("شهر فعال:") }
            ?.removePrefix("شهر فعال:")?.trim()?.substringBefore("(")?.trim().orEmpty()
        val activeKosu = lines.firstOrNull { it.startsWith("کورس فعال:") }
            ?.removePrefix("کورس فعال:")?.trim()
        // عنوان کورس = نزدیک‌ترین خط «N. Koşu» قبل از هدر جدول اسب‌ها،
        // نه اولین خط صفحه (که تب «1. Koşu 17.15» است و شماره دور را اشتباه می‌کرد)
        val kosuRegex = Regex("""\d+\.\s*kosu""")
        val headerIdx = lines.indexOfFirst { ln ->
            ln.contains("|") && ln.split("|").map { normTr(it) }.let { c ->
                c.any { Regex("""at\s*ism""").containsMatchIn(it) } && c.any { "jokey" in it }
            }
        }
        val nearestKosu = if (headerIdx > 0) {
            (headerIdx - 1 downTo maxOf(0, headerIdx - 25)).asSequence()
                .map { lines[it] }
                .firstOrNull { kosuRegex.containsMatchIn(normTr(it)) && !it.contains("|") }
                ?.let { ln -> Regex("""\d+\.\s*Ko[sş]u[^|]{0,40}""", RegexOption.IGNORE_CASE).find(ln)?.value?.trim() ?: ln.take(55) }
        } else null
        val kosuTitle = activeKosu ?: nearestKosu
            ?: lines.firstOrNull { kosuRegex.containsMatchIn(normTr(it)) }?.take(55)
        val title = when {
            cityLine.isNotBlank() && kosuTitle != null -> "$cityLine — $kosuTitle"
            kosuTitle != null -> kosuTitle
            cityLine.isNotBlank() -> cityLine
            else -> pageTitle.ifBlank { "مسابقات ترکیه (TJK)" }
        }
        val ctx = ParsedRaceContext(title, distMeters, surface, horses)
        val label = if (horses.size >= 2) "موتور اختصاصی ترکیه TJK (${horses.size} اسب ✅)" else "جدول TJK پیدا نشد"
        return ReadPageResult(ctx, label, cleanText)
    }

    private fun parseTables(lines: List<String>): List<ParsedHorseRow> {
        val out = mutableListOf<ParsedHorseRow>()
        var inTable = false

        var idxNum = -1; var idxName = -1; var idxWeight = -1; var idxJockey = -1
        var idxOwner = -1; var idxTrainer = -1; var idxGate = -1; var idxHp = -1
        var idxSon6 = -1; var idxKgs = -1; var idxS20 = -1; var idxBestTime = -1
        var idxGny = -1; var idxAgf = -1
        var headerCellCount = 0

        for (line in lines) {
            // پایان جدول: هر خطی بعد از جدول (منو، فوتر و لینک‌هایی که خودشان «|» دارند) دیگر ردیف اسب نیست
            if (line.startsWith("--- ")) {
                if (out.size >= 2) break
                inTable = false
                continue
            }
            if (!line.contains("|")) continue
            val rawCells = line.split("|").map { it.trim() }
            val normCells = rawCells.map { normTr(it) }
            val hasAtIsmi = normCells.any { Regex("""at\s*ism""").containsMatchIn(it) }
            val hasJokey = normCells.any { "jokey" in it }

            if (hasAtIsmi && hasJokey) {
                if (out.size >= 2) break
                inTable = true
                headerCellCount = rawCells.size
                idxNum = normCells.indexOfFirst { it == "n" || it == "#" || it == "no" }
                idxName = normCells.indexOfFirst { Regex("""at\s*ism""").containsMatchIn(it) }
                idxWeight = normCells.indexOfFirst { "siklet" in it }
                idxJockey = normCells.indexOfFirst { "jokey" in it }
                idxOwner = normCells.indexOfFirst { "sahip" in it }
                idxTrainer = normCells.indexOfFirst { "antrenor" in it }
                idxGate = normCells.indexOfFirst { Regex("""^st\.?$""").containsMatchIn(it) }
                idxHp = normCells.indexOfFirst { it == "hp" }
                idxSon6 = normCells.indexOfFirst { Regex("""son\s*6""").containsMatchIn(it) }
                idxKgs = normCells.indexOfFirst { it == "kgs" }
                idxS20 = normCells.indexOfFirst { it == "s20" }
                idxBestTime = normCells.indexOfFirst { Regex("""en\s*iyi""").containsMatchIn(it) }
                idxGny = normCells.indexOfFirst { "gny" in it || "ganyan" in it }
                idxAgf = normCells.indexOfFirst { "agf" in it }
                continue
            }

            if (!inTable || idxName < 0) continue
            // ردیف واقعی جدول تقریباً هم‌اندازه هدر است؛ خطوطی مثل «PDF Program | CSV Program» رد می‌شوند
            if (headerCellCount > 0 && rawCells.size < headerCellCount - 3) continue

            fun cellAt(idx: Int): String = if (idx >= 0) rawCells.getOrNull(idx).orEmpty() else ""

            val rawNameCell = cellAt(idxName)
            val normName = normTr(rawNameCell)
            if (rawNameCell.isBlank() || listOf("toplam", "kosmaz", "at ismi", "withdrawn").any { it in normName }) {
                continue
            }

            val firstSeg = rawNameCell.split("·").firstOrNull()?.trim().orEmpty()
            val numAndName = Regex("""^(\d{1,2})\s*[.\-)]\s*(?:\((\d{1,2})\)\s*[.\-)]?\s*)?(.+)$""").find(firstSeg)

            val explicitNum = cellAt(idxNum)
            // اسب بدون شماره معتبر، اسب نیست (قبلاً شماره ترتیبی ساختگی می‌گرفت)
            val number = Regex("""^\s*(\d{1,2})\b""").find(explicitNum)?.groupValues?.get(1)
                ?: numAndName?.groupValues?.get(1)
                ?: continue

            val cleanName = tooltipRegex.replace(numAndName?.groupValues?.get(3) ?: firstSeg, "")
                .let { Regex("""\(\d{1,2}\)""").replace(it, "") }
                .let { equipRegex.replace(it, "") }
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '.', '-')

            if (cleanName.length < 2 || Regex("""^\d+$""").matches(cleanName)) continue

            val son6Digits = cellAt(idxSon6).filter { it.isDigit() }.map { ch -> if (ch == '0') 10 else ch.digitToInt() }
            val gate = Regex("""(\d{1,2})""").find(cellAt(idxGate))?.groupValues?.get(1)?.toIntOrNull()
                ?: numAndName?.groupValues?.get(2)?.toIntOrNull()
            val weight = Regex("""(\d{2}(?:[.,]\d)?)""").find(cellAt(idxWeight))?.value?.replace(",", ".")?.toDoubleOrNull()
            val hp = cellAt(idxHp).trimEnd('.').replace(",", ".").toDoubleOrNull()
            val kgs = cellAt(idxKgs).trimEnd('.').toIntOrNull()
            val s20 = cellAt(idxS20).trimEnd('.').toIntOrNull()
            val bestTime = parseTime(cellAt(idxBestTime))
            val gny = cellAt(idxGny).replace(",", ".").toDoubleOrNull()
            val agfVals = agfRegex.findAll(cellAt(idxAgf)).mapNotNull {
                (it.groupValues[1].ifBlank { it.groupValues[2] }).replace(",", ".").toDoubleOrNull()
            }.filter { it in 0.01..100.0 }.toList()
            val agf = if (agfVals.isNotEmpty()) agfVals.average() else null

            out.add(
                ParsedHorseRow(
                    number = number,
                    gate = gate,
                    horseName = cleanName.take(45),
                    weightKg = weight,
                    rating = hp,
                    recentDigits = son6Digits,
                    daysSinceLast = kgs,
                    bestTimeSec = bestTime,
                    s20Score = s20,
                    marketOdds = gny,
                    marketAgfPct = agf,
                    owner = cellAt(idxOwner).replace("·", " ").trim(),
                    trainer = cellAt(idxTrainer).replace("·", " ").trim(),
                    jockey = cellAt(idxJockey).replace("·", " ").trim()
                )
            )
        }
        return out
    }

    private fun parseTime(raw: String): Double? {
        val m = timeDotRegex.find(raw) ?: return null
        val mins = m.groupValues[1].toIntOrNull() ?: return null
        val secs = m.groupValues[2].toIntOrNull() ?: return null
        val h = m.groupValues[3].toIntOrNull() ?: 0
        return mins * 60.0 + secs + (h / 100.0)
    }
}
