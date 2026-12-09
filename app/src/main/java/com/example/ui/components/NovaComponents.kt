package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ai.SensitiveActionRequest
import com.example.data.local.ActionVerificationStatus
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.PrecisionEmeraldContainer
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import com.example.voice.VoicePhase

@Composable
fun NovaSurfaceCard(
    modifier: Modifier = Modifier,
    borderColor: Color = ObsidianBorder,
    containerColor: Color = ObsidianSurfaceContainer,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }
    Card(
        modifier = cardModifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun ReactiveVoiceOrb(
    phase: VoicePhase,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 156.dp,
    tag: String = "voice_orb_button"
) {
    val infiniteTransition = rememberInfiniteTransition(label = "novaOrbPulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    VoicePhase.LISTENING -> 700
                    VoicePhase.PROCESSING -> 950
                    VoicePhase.SPEAKING -> 650
                    else -> 2200
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )

    val ringColor = when (phase) {
        VoicePhase.LISTENING -> ElectricCyan
        VoicePhase.PROCESSING -> NeuralIndigo
        VoicePhase.SPEAKING -> PrecisionEmerald
        VoicePhase.ERROR -> AlertCoral
        VoicePhase.IDLE -> ElectricCyan.copy(alpha = 0.72f)
    }

    val secondaryColor = when (phase) {
        VoicePhase.SPEAKING -> ElectricCyan
        VoicePhase.ERROR -> SignalAmber
        else -> NeuralIndigo
    }

    val actionDesc = when (phase) {
        VoicePhase.LISTENING -> "Listening. Tap to stop."
        VoicePhase.PROCESSING -> "Processing your request."
        VoicePhase.SPEAKING -> "Nova is speaking. Tap to interrupt."
        VoicePhase.ERROR -> "Voice error. Tap to retry."
        VoicePhase.IDLE -> "Tap to speak with Nova AI."
    }

    Box(
        modifier = modifier
            .size(orbSize)
            .minimumInteractiveComponentSize()
            .testTag(tag)
            .semantics { contentDescription = actionDesc }
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.34f
            val dynamicBoost = if (phase == VoicePhase.LISTENING) rmsLevel * (size.minDimension * 0.12f) else 0f

            // Outer atmospheric glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = 0.32f),
                        secondaryColor.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.5f
                ),
                radius = (size.minDimension * 0.48f) * pulse,
                center = center
            )

            // Outer telemetry ring
            drawCircle(
                color = ringColor.copy(alpha = 0.45f),
                radius = (baseRadius + 16f + dynamicBoost) * pulse,
                center = center,
                style = Stroke(width = 2.5f)
            )

            // Inner acoustic ring
            drawCircle(
                color = secondaryColor.copy(alpha = 0.55f),
                radius = (baseRadius + 6f + dynamicBoost * 0.5f),
                center = center,
                style = Stroke(width = 2f)
            )

            // Core glowing sphere
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(ringColor, secondaryColor),
                    start = Offset(center.x - baseRadius, center.y - baseRadius),
                    end = Offset(center.x + baseRadius, center.y + baseRadius)
                ),
                radius = baseRadius,
                center = center
            )
        }

        val icon = when (phase) {
            VoicePhase.LISTENING -> Icons.Default.GraphicEq
            VoicePhase.SPEAKING -> Icons.Default.Stop
            VoicePhase.PROCESSING -> Icons.Default.Pending
            VoicePhase.ERROR -> Icons.Default.ErrorOutline
            VoicePhase.IDLE -> Icons.Default.Mic
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(orbSize * 0.24f)
        )
    }
}

@Composable
fun VerificationStatusPill(
    status: ActionVerificationStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (status) {
        ActionVerificationStatus.COMPLETED -> Triple(PrecisionEmeraldContainer, PrecisionEmerald, Icons.Default.CheckCircle)
        ActionVerificationStatus.ATTEMPTED -> Triple(MaterialTheme.colorScheme.primaryContainer, ElectricCyan, Icons.Default.Pending)
        ActionVerificationStatus.AWAITING_PERMISSION -> Triple(SignalAmberContainer, SignalAmber, Icons.Default.Shield)
        ActionVerificationStatus.REQUIRES_CONFIRMATION -> Triple(SignalAmberContainer, SignalAmber, Icons.Default.Security)
        ActionVerificationStatus.UNSUPPORTED -> Triple(ObsidianSurfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Default.WarningAmber)
        ActionVerificationStatus.FAILED -> Triple(AlertCoralContainer, AlertCoral, Icons.Default.ErrorOutline)
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ConnectionBadge(
    isOnline: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    val fg = if (isOnline) PrecisionEmerald else SignalAmber
    val bg = if (isOnline) PrecisionEmeraldContainer else SignalAmberContainer
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = if (isOnline) "Online • $label" else "Offline Mode",
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold
        )
        if (actionLabel != null && onActionClick != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
fun NovaEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    NovaSurfaceCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SensitiveActionConfirmationDialog(
    request: SensitiveActionRequest,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = ObsidianSurfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = "Safety confirmation",
                tint = SignalAmber
            )
        },
        title = {
            Text(
                text = "Confirm Sensitive Action",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = request.action.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = ElectricCyan
                )
                Text(
                    text = request.action.sensitivityReason.ifBlank { request.summary },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (request.action.query.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = request.action.query,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_sensitive_action_button"),
                colors = ButtonDefaults.buttonColors(containerColor = SignalAmber, contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                Text("Confirm & Proceed")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_sensitive_action_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
