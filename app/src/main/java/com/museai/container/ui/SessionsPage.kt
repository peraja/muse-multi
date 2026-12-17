package com.museai.container.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun SessionsPage(
    accounts: List<MuseAccount>,
    telemetry: HomeTelemetry,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String>,
    onRefreshTelemetry: () -> Unit,
    onAddAccountClick: () -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onCloseWarmTab: (MuseAccount) -> Unit,
    onCloseAllWarmTabs: () -> Unit,
    onResetSession: (MuseAccount) -> Unit,
    modifier: Modifier = Modifier
) {
    val warmAccounts = remember(accounts, warmAccountIds) {
        accounts.filter { it.id in warmAccountIds }
    }
    val cookieAccounts = remember(accounts, cookieAccountIds) {
        accounts.filter { it.id in cookieAccountIds }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "sessions_header", contentType = "header") {
            LightPageHeader(
                title = "Phiên & RAM",
                onRefresh = onRefreshTelemetry,
                onAddClick = onAddAccountClick
            )
        }

        // Compact RAM summary + free action
        item(key = "ram_summary", contentType = "summary") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(22.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${warmAccounts.size} thẻ trong RAM",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.TextPrimary
                            )
                            Text(
                                text = "Heap ${telemetry.appHeapUsedMb}/${telemetry.appHeapMaxMb} MB • ${cookieAccounts.size} cookie đã lưu",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary
                            )
                        }

                        if (warmAccounts.isNotEmpty()) {
                            Surface(
                                onClick = onCloseAllWarmTabs,
                                shape = CircleShape,
                                color = MuseColors.StatusDangerBg
                            ) {
                                Text(
                                    text = "Giải phóng",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.StatusDangerText,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "warm_section_label", contentType = "section_label") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Thẻ đang hoạt động",
                    style = MaterialTheme.typography.titleSmall,
                    color = MuseColors.TextPrimary
                )
                Text(
                    text = "${warmAccounts.size} đang chạy",
                    style = MaterialTheme.typography.bodySmall,
                    color = MuseColors.TextMuted
                )
            }
        }

        if (warmAccounts.isEmpty()) {
            item(key = "no_warm", contentType = "empty") {
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    EditorialCard(
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.BorderSubtle
                    ) {
                        Text(
                            text = "Chưa có thẻ WebView nào hoạt động trong RAM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        } else {
            items(
                items = warmAccounts,
                key = { "warm_${it.id}" },
                contentType = { "warm_card" }
            ) { account ->
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    EditorialCard(
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.BorderSubtle
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AccountAvatar(account = account, size = 44.dp, showLiveDot = true)

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Thời lượng: ${formatCompactDuration(account.totalSessionSeconds)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                            }

                            Surface(
                                onClick = { onOpenAccount(account) },
                                shape = CircleShape,
                                color = MuseColors.Accent
                            ) {
                                Text(
                                    text = "Mở",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }

                            Surface(
                                onClick = { onCloseWarmTab(account) },
                                shape = CircleShape,
                                color = MuseColors.StatusDangerBg
                            ) {
                                Text(
                                    text = "Đóng",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MuseColors.StatusDangerText,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "cookie_section_label", contentType = "section_label") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Cookie đã lưu",
                    style = MaterialTheme.typography.titleSmall,
                    color = MuseColors.TextPrimary
                )
                Text(
                    text = "${cookieAccounts.size}/${accounts.size} hồ sơ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MuseColors.TextMuted
                )
            }
        }

        if (cookieAccounts.isEmpty()) {
            item(key = "no_cookies", contentType = "empty") {
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    EditorialCard(
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.BorderSubtle
                    ) {
                        Text(
                            text = "Chưa có hồ sơ nào lưu cookie đăng nhập muse.ai.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        } else {
            items(
                items = cookieAccounts,
                key = { "cookie_${it.id}" },
                contentType = { "cookie_card" }
            ) { account ->
                Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                    EditorialCard(
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MuseColors.SurfaceWhite,
                        borderColor = MuseColors.BorderSubtle
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AccountAvatar(account = account, size = 44.dp)

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Đã mở ${account.openCount} lần • ${account.lastOpenedText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Surface(
                                onClick = { onResetSession(account) },
                                shape = CircleShape,
                                color = MuseColors.AccentSoft
                            ) {
                                Text(
                                    text = "Đặt lại",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.AccentText,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
