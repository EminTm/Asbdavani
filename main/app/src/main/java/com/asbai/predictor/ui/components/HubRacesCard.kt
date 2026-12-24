package com.asbai.predictor.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asbai.predictor.network.HubRaceSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HubRacesCard(
    races: List<HubRaceSummary>,
    selectedRaceId: String?,
    selectedDate: String,
    isLoading: Boolean,
    onSelectDate: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectRace: (String) -> Unit
) {
    val dateOptions = remember(selectedDate) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        listOf(-1 to "دیروز", 0 to "امروز", 1 to "فردا").map { (offset, label) ->
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            fmt.format(cal.time) to label
        }
    }

    val grouped = remember(races) {
        races.groupBy { it.track.ifBlank { "سایر پیست‌ها" } }
    }
    val tracks = remember(grouped) { grouped.keys.toList() }

    var selectedTrack by remember(tracks, selectedRaceId) {
        mutableStateOf(
            races.firstOrNull { it.id == selectedRaceId }?.track?.ifBlank { "سایر پیست‌ها" }
                ?: tracks.firstOrNull().orEmpty()
        )
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFFE8F3EE))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "📡 مخزن آنلاین کورس‌ها",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF0A4D2E)
                )
                TextButton(onClick = onRefresh, enabled = !isLoading) {
                    if (isLoading) {
                        CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.width(18.dp).height(18.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text("بروزرسانی")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                dateOptions.forEach { (dateStr, label) ->
                    FilterChip(
                        selected = selectedDate == dateStr,
                        onClick = { onSelectDate(dateStr) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            if (races.isEmpty()) {
                Text(
                    text = if (isLoading) {
                        "در حال دریافت لیست کورس‌ها..."
                    } else {
                        "کورسی برای این تاریخ ($selectedDate) ثبت نشده است. روز دیگری را بزنید یا از مرورگر سایت استفاده کنید."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF3A5A4B)
                )
            } else {
                Text(
                    "۱) شهر / پیست را انتخاب کنید:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1F4736)
                )
                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tracks.forEach { track ->
                        val count = grouped[track]?.size ?: 0
                        val isSel = selectedTrack == track
                        FilterChip(
                            selected = isSel,
                            onClick = { selectedTrack = track },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.LocationOn,
                                    contentDescription = null,
                                    modifier = Modifier.width(16.dp).height(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF0E5A3E),
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White
                            ),
                            label = {
                                Text(
                                    "$track ($count)",
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }

                val cityRaces = grouped[selectedTrack].orEmpty().sortedBy { it.raceNumber }
                if (cityRaces.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "۲) انتخاب دور در $selectedTrack:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1F4736)
                    )
                    Spacer(Modifier.height(6.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        cityRaces.forEach { race ->
                            val isSelected = selectedRaceId == race.id
                            val bg = if (isSelected) Color(0xFF0E5A3E) else Color.White
                            val fg = if (isSelected) Color.White else Color(0xFF0E5A3E)
                            Surface(
                                color = bg,
                                shape = RoundedCornerShape(10.dp),
                                tonalElevation = if (isSelected) 3.dp else 1.dp,
                                shadowElevation = 1.dp,
                                modifier = Modifier.clickable { onSelectRace(race.id) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "دور ${race.raceNumber}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = fg
                                    )
                                    if (race.startTime.isNotBlank()) {
                                        Text(
                                            text = race.startTime,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) Color(0xFFD7F0E5) else Color(0xFF5D7268)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
