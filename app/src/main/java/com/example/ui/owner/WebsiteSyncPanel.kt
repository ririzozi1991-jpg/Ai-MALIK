package com.example.ui.owner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.PlatformConfig
import com.example.data.model.PublicSiteContentRecord
import com.example.data.repository.FirestoreRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun WebsiteSyncPanel(
    userId: String,
    config: PlatformConfig,
    repository: FirestoreRepository,
    isOwner: Boolean
) {
    if (!isOwner) return

    val scope = rememberCoroutineScope()
    val siteMeta by repository.observePublicSiteMeta().collectAsState(initial = PublicSiteContentRecord())
    val tickets by repository.observeSupportTickets(userId, forOwner = true).collectAsState(initial = emptyList())

    var heroTitleAr by remember(siteMeta.heroTitleAr) { mutableStateOf(siteMeta.heroTitleAr) }
    var announcementAr by remember(siteMeta.announcementAr) { mutableStateOf(siteMeta.announcementAr) }
    var latestVersion by remember(siteMeta.latestVersion) { mutableStateOf(siteMeta.latestVersion) }
    var apkAvailable by remember(siteMeta.apkAvailable) { mutableStateOf(siteMeta.apkAvailable) }
    var apkDownloadUrl by remember(siteMeta.apkDownloadUrl) { mutableStateOf(siteMeta.apkDownloadUrl) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    var replyTargetUid by remember { mutableStateOf("") }
    var replyTargetTicketId by remember { mutableStateOf("") }
    var replyText by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MalikSurface),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.horizontalGradient(listOf(MalikCyan, MalikViolet))
        )
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Language, contentDescription = "مزامنة الموقع", tint = MalikCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "مزامنة الموقع الرسمي والتذاكر",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MalikTextPrimary
                )
            }
            Text(
                "انشر عنوان الصفحة الرئيسية، رابط APK الرسمي، وإعلانات التحديث لتظهر فوراً على الموقع الرسمي.",
                style = MaterialTheme.typography.bodySmall,
                color = MalikTextSecondary
            )

            OutlinedTextField(
                value = heroTitleAr,
                onValueChange = { heroTitleAr = it },
                label = { Text("عنوان الموقع الرئيسي (عربي)") },
                modifier = Modifier.fillMaxWidth().testTag("owner_website_hero_input"),
                singleLine = true
            )

            OutlinedTextField(
                value = announcementAr,
                onValueChange = { announcementAr = it },
                label = { Text("إعلان الموقع العام (اختياري)") },
                modifier = Modifier.fillMaxWidth().testTag("owner_website_announcement_input"),
                singleLine = true
            )

            OutlinedTextField(
                value = latestVersion,
                onValueChange = { latestVersion = it },
                label = { Text("رقم الإصدار المنشور") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = apkDownloadUrl,
                onValueChange = { apkDownloadUrl = it },
                label = { Text("رابط APK الرسمي (https:// فقط)") },
                modifier = Modifier.fillMaxWidth().testTag("owner_website_apk_url_input"),
                singleLine = true
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تفعيل زر التحميل الرسمي في /download", color = MalikTextPrimary, style = MaterialTheme.typography.bodySmall)
                Switch(
                    checked = apkAvailable,
                    onCheckedChange = { apkAvailable = it },
                    modifier = Modifier.testTag("owner_website_apk_switch")
                )
            }

            Button(
                onClick = {
                    scope.launch {
                        val updatedMeta = siteMeta.copy(
                            heroTitleAr = heroTitleAr.trim().ifBlank { siteMeta.heroTitleAr },
                            announcementAr = announcementAr.trim(),
                            latestVersion = latestVersion.trim().ifBlank { "1.0.0" },
                            apkAvailable = apkAvailable,
                            apkDownloadUrl = apkDownloadUrl.trim()
                        )
                        val pubRes = repository.publishPublicSiteMeta(updatedMeta)
                        if (pubRes.isSuccess) {
                            repository.updatePlatformConfig(
                                config.copy(
                                    latestVersion = updatedMeta.latestVersion,
                                    websiteHeroTitle = updatedMeta.heroTitleAr,
                                    websiteAnnouncement = updatedMeta.announcementAr,
                                    websiteApkAvailable = updatedMeta.apkAvailable,
                                    websiteApkDownloadUrl = updatedMeta.apkDownloadUrl
                                )
                            )
                            statusBanner = "✓ تم نشر التحديثات إلى الموقع الرسمي وقاعدة البيانات المشتركة."
                        } else {
                            statusBanner = "خطأ: ${pubRes.exceptionOrNull()?.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("publish_website_meta_button"),
                colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("حفظ ونشر على الموقع الرسمي")
            }

            if (statusBanner != null) {
                Text(statusBanner ?: "", color = MalikEmerald, style = MaterialTheme.typography.labelSmall)
            }

            HorizontalDivider(color = MalikBorder, modifier = Modifier.padding(vertical = 4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SupportAgent, contentDescription = "تذاكر الدعم", tint = MalikAmber)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "تذاكر الدعم الواردة من الموقع (${tickets.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MalikAmber
                )
            }

            if (tickets.isEmpty()) {
                Text("لا توجد تذاكر دعم مفتوحة حالياً.", color = MalikTextTertiary, style = MaterialTheme.typography.bodySmall)
            } else {
                tickets.take(5).forEach { ticket ->
                    Surface(
                        color = MalikSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ticket.subject, color = MalikTextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                Text(ticket.status, color = MalikCyan, style = MaterialTheme.typography.labelSmall)
                            }
                            Text("${ticket.email} • ${ticket.category}", color = MalikTextTertiary, style = MaterialTheme.typography.labelSmall)
                            Text(ticket.message, color = MalikTextSecondary, style = MaterialTheme.typography.bodySmall)
                            if (ticket.ownerReply.isNotBlank()) {
                                Text("الرد: ${ticket.ownerReply}", color = MalikEmerald, style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = {
                                    replyTargetUid = ticket.userId
                                    replyTargetTicketId = ticket.id
                                    replyText = ticket.ownerReply
                                }
                            ) {
                                Text("الرد وحل التذكرة", color = MalikAmber)
                            }
                        }
                    }
                }
            }
        }
    }

    if (replyTargetTicketId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { replyTargetTicketId = "" },
            title = { Text("الرد على تذكرة الدعم", color = MalikCyan) },
            text = {
                OutlinedTextField(
                    value = replyText,
                    onValueChange = { replyText = it },
                    label = { Text("نص الرد للمستخدم") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.replyToSupportTicket(replyTargetUid, replyTargetTicketId, "RESOLVED", replyText)
                            replyTargetTicketId = ""
                            statusBanner = "✓ تم إرسال الرد وتحديث حالة التذكرة."
                        }
                    }
                ) { Text("إرسال وحل") }
            },
            dismissButton = {
                TextButton(onClick = { replyTargetTicketId = "" }) { Text("إلغاء") }
            },
            containerColor = MalikSurface
        )
    }
}
