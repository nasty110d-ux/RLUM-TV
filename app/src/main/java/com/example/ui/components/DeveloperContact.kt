package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DeepSurface
import com.example.ui.theme.LumGold
import com.example.ui.theme.LumYellow
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

object DeveloperLinks {
    const val TELEGRAM_URL = "https://t.me/Nasty110D"
    const val TELEGRAM_HANDLE = "@Nasty110D"
    const val INSTAGRAM_URL = "https://www.instagram.com/nasty110d"
    const val INSTAGRAM_HANDLE = "@nasty110d"
}

fun openExternalContactUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Unable to open $url", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun TelegramVectorIcon(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = Color(0xFF38BDF8)
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val plane = Path().apply {
            moveTo(w * 0.92f, h * 0.14f)
            lineTo(w * 0.08f, h * 0.48f)
            lineTo(w * 0.38f, h * 0.59f)
            lineTo(w * 0.78f, h * 0.28f)
            lineTo(w * 0.46f, h * 0.65f)
            lineTo(w * 0.74f, h * 0.86f)
            close()
        }
        drawPath(path = plane, color = tint)
        val fold = Path().apply {
            moveTo(w * 0.38f, h * 0.59f)
            lineTo(w * 0.43f, h * 0.84f)
            lineTo(w * 0.56f, h * 0.72f)
        }
        drawPath(
            path = fold,
            color = tint.copy(alpha = 0.75f),
            style = Stroke(width = w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun InstagramVectorIcon(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    val igBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFF59E0B),
            Color(0xFFEC4899),
            Color(0xFFFB7185)
        )
    )
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = w * 0.11f
        val pad = strokeW * 0.7f
        drawRoundRect(
            brush = igBrush,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2, h - pad * 2),
            cornerRadius = CornerRadius(w * 0.28f, w * 0.28f),
            style = Stroke(width = strokeW)
        )
        drawCircle(
            brush = igBrush,
            radius = w * 0.21f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = strokeW)
        )
        drawCircle(
            color = Color(0xFFF472B6),
            radius = w * 0.07f,
            center = Offset(w * 0.74f, h * 0.26f)
        )
    }
}

@Composable
fun DeveloperContactPills(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            onClick = { openExternalContactUrl(context, DeveloperLinks.TELEGRAM_URL) },
            shape = RoundedCornerShape(14.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.35f)),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("dev_contact_telegram")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                TelegramVectorIcon(size = 18.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Telegram",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            onClick = { openExternalContactUrl(context, DeveloperLinks.INSTAGRAM_URL) },
            shape = RoundedCornerShape(14.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Color(0xFFEC4899).copy(alpha = 0.35f)),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("dev_contact_instagram")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                InstagramVectorIcon(size = 18.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Instagram",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun DeveloperContactDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = DeepSurface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, LumGold.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("developer_contact_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(LumGold.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = null,
                                tint = LumGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Developer Contact",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = "Reach out directly",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = TextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                ContactLinkRow(
                    title = "Telegram",
                    handle = DeveloperLinks.TELEGRAM_HANDLE,
                    accentColor = Color(0xFF38BDF8),
                    icon = { TelegramVectorIcon(size = 20.dp) },
                    onClick = {
                        openExternalContactUrl(context, DeveloperLinks.TELEGRAM_URL)
                        onDismiss()
                    },
                    testTag = "dialog_contact_telegram"
                )

                Spacer(modifier = Modifier.height(10.dp))

                ContactLinkRow(
                    title = "Instagram",
                    handle = DeveloperLinks.INSTAGRAM_HANDLE,
                    accentColor = Color(0xFFEC4899),
                    icon = { InstagramVectorIcon(size = 20.dp) },
                    onClick = {
                        openExternalContactUrl(context, DeveloperLinks.INSTAGRAM_URL)
                        onDismiss()
                    },
                    testTag = "dialog_contact_instagram"
                )
            }
        }
    }
}

@Composable
private fun ContactLinkRow(
    title: String,
    handle: String,
    accentColor: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                icon()
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = handle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LumYellow
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open $title",
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
