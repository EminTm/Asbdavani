package com.asbai.predictor.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

private data class GlossaryItem(val term: String, val desc: String)

@Composable
fun SettingsGuideCard() {
    var expanded by remember { mutableStateOf(false) }

    val horseTerms = remember {
        listOf(
            GlossaryItem("IOR / HP (ریتینگ و هندیکپ)", "امتیاز رسمی قدرت اسب. هرچه عدد بالاتر باشد، اسب در کلاس بالاتری مسابقه داده و از نظر فنی قوی‌تر است (در ایران IOR و در ترکیه HP)."),
            GlossaryItem("KGS (روزهای استراحت)", "تعداد روزهایی که از آخرین مسابقه اسب گذشته است. معمولاً بازه ۸ تا ۲۸ روز بهترین آمادگی بدنی را نشان می‌دهد؛ استراحت بالای ۶۰ روز ریسک ناآمادگی دارد."),
            GlossaryItem("S20 (امتیاز آمادگی ترکیه)", "شاخص فرم و آمادگی کوتاه‌مدت اسب در ۲۰ روز اخیر که سایت TJK منتشر می‌کند (مقادیر بالاتر نشان‌دهنده آمادگی بهتر است)."),
            GlossaryItem("فرم کلی (مثل 2-1-3/12)", "یعنی از ۱۲ مسابقه کل: ۲ بار اول، ۱ بار دوم و ۳ بار سوم شده است. رتبه‌های اخیر (مثل 1-2-4) نشان‌دهنده روند صعودی یا نزولی اسب است."),
            GlossaryItem("دپار نسبی (draw_pct)", "موقعیت باکس شروع بین ۰ تا ۱. عدد نزدیک ۰ یعنی خط داخلی (مزیت در مسافت‌های کوتاه) و عدد نزدیک ۱ یعنی خط بیرونی.")
        )
    }

    val marketTerms = remember {
        listOf(
            GlossaryItem("AGF (درصد اقبال مردمی)", "درصد سرمایه یا رأی عمومی که روی آن اسب در سایت TJK بسته شده است."),
            GlossaryItem("GNY (ضریب گانیان)", "ضریب پرداختی احتمالی برای برد اسب در کورس‌های ترکیه."),
            GlossaryItem("De-vig (درصد خالص سایت‌ها)", "حذف حاشیه سود (کمیسیون) سایت‌های شرط‌بندی تا شانس واقعی و خالص بازار به دست آید."),
            GlossaryItem("ضریب منصفانه و باارزش (Fair / Min Value)", "Fair Odds ضریب واقعی اسب بر اساس مدل برنامه است. Min Value Odds با ۱۵٪ حاشیه امن حساب می‌شود؛ اگر ضریب سایت بالاتر از این عدد بود، شرط ارزش اقتصادی دارد.")
        )
    }

    val signalTerms = remember {
        listOf(
            GlossaryItem("Edge (ارزش پنهان)", "اختلاف درصد مدل برنامه با درصد خالص سایت‌ها. Edge مثبت (به‌خصوص بالای +۱۲٪) یعنی سایت‌ها این اسب را دست‌کم گرفته‌اند و پتانسیل شگفتی دارد."),
            GlossaryItem("Kelly (مدیریت سرمایه کِلی)", "درصد پیشنهادی از کل سرمایه برای شرط روی یک اسب با روش محافظه‌کارانه ربع-کلی (Quarter Kelly) بر اساس Edge و ضریب."),
            GlossaryItem("🔥 پول هوشمند (Steamer)", "وقتی ضریب یک اسب از لحظه باز شدن تا لحظه مسابقه به شکل معنادار افت کند، نشانه ورود سرمایه سنگین و اطلاعاتی از سمت حرفه‌ای‌هاست."),
            GlossaryItem("علائم جدولی (◎ ○ ▲ ☆ △)", "◎ مدعی اول، ○ مدعی دوم، ▲ مدعی سوم، ☆ شکار ارزش (Edge بالا)، △ گزینه ذخیره."),
            GlossaryItem("کالیبراسیون خودآموز و خط‌خورد", "با زدن دکمه «خط‌خورد»، اسب کناره‌گیری‌کرده از تحلیل حذف می‌شود. با ثبت برنده واقعی بعد از کورس، وزن‌های مدل خودکار به سمت عوامل برنده اصلاح می‌شوند.")
        )
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFFF3F7FA))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, tint = Color(0xFF1A4B7C))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "📖 راهنمای برنامه و واژه‌نامه اصطلاحات",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A4B7C)
                    )
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                GlossarySection("۱. شاخص‌های فنی اسب", horseTerms)
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                GlossarySection("۲. ضرایب و اصطلاحات بازار", marketTerms)
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                GlossarySection("۳. سیگنال‌های هوشمند و روش کار", signalTerms)
            } else {
                Spacer(Modifier.height(4.dp))
                Text(
                    "برای مشاهده توضیح کامل اصطلاحات (IOR، KGS، AGF، Edge، Kelly، پول هوشمند و...) لمس کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GlossarySection(title: String, items: List<GlossaryItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        items.forEach { item ->
            Column {
                Text(
                    "• ${item.term}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1E293B)
                )
                Text(
                    item.desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF475569),
                    modifier = Modifier.padding(start = 10.dp, top = 2.dp)
                )
            }
        }
    }
}
