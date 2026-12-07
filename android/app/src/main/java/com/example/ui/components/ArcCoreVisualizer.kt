package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.VoiceSessionState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArcCoreVisualizer(
    voiceState: VoiceSessionState,
    sentinelActive: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 196.dp
) {
    val colorScheme = MaterialTheme.colorScheme
    val coreAccent = when (voiceState) {
        is VoiceSessionState.Listening -> colorScheme.primary
        is VoiceSessionState.Processing -> colorScheme.onPrimaryContainer
        is VoiceSessionState.Speaking -> colorScheme.primary
        is VoiceSessionState.SentinelWakeWait -> colorScheme.tertiary
        is VoiceSessionState.Error -> colorScheme.error
        is VoiceSessionState.Standby -> if (sentinelActive) colorScheme.tertiary else colorScheme.secondary
    }

    val targetRms = when (voiceState) {
        is VoiceSessionState.Listening -> voiceState.rmsNormalized.coerceIn(0.15f, 1f)
        is VoiceSessionState.Speaking -> 0.65f
        is VoiceSessionState.Processing -> 0.45f
        is VoiceSessionState.SentinelWakeWait -> 0.22f
        else -> 0.1f
    }
    val smoothRms by animateFloatAsState(
        targetValue = targetRms,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.65f),
        label = "arcRms"
    )

    val infinite = rememberInfiniteTransition(label = "arcOrbit")
    val outerAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (voiceState) {
                    is VoiceSessionState.Processing -> 2400
                    is VoiceSessionState.Listening -> 4200
                    is VoiceSessionState.Speaking -> 5200
                    else -> 12000
                },
                easing = LinearEasing
            )
        ),
        label = "outerAngle"
    )
    val innerAngle by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (voiceState) {
                    is VoiceSessionState.Processing -> 1800
                    is VoiceSessionState.Listening -> 3400
                    else -> 9000
                },
                easing = LinearEasing
            )
        ),
        label = "innerAngle"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "corePulse"
    )

    val cdText = stringResource(R.string.cd_arc_core)
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .semantics { contentDescription = cdText }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = coreAccent),
                role = Role.Button,
                onClick = onTap
            )
            .testTag("arc_core_button")
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(id = R.drawable.jarvis_core_orb),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            alpha = 0.85f,
            modifier = Modifier
                .fillMaxSize(0.76f)
                .clip(CircleShape)
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Ambient radial reactor aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreAccent.copy(alpha = 0.34f + smoothRms * 0.24f),
                        coreAccent.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius * (0.96f + smoothRms * 0.08f)
                ),
                radius = radius
            )

            // Precision tick ring
            val tickRadiusOuter = radius * 0.92f
            val tickRadiusInner = radius * 0.85f
            for (i in 0 until 36) {
                val angleRad = (i * 10.0) * PI / 180.0
                val isMajor = i % 3 == 0
                val startR = if (isMajor) tickRadiusInner - 4f else tickRadiusInner
                drawLine(
                    color = coreAccent.copy(alpha = if (isMajor) 0.55f else 0.22f),
                    start = Offset(
                        center.x + (startR * cos(angleRad)).toFloat(),
                        center.y + (startR * sin(angleRad)).toFloat()
                    ),
                    end = Offset(
                        center.x + (tickRadiusOuter * cos(angleRad)).toFloat(),
                        center.y + (tickRadiusOuter * sin(angleRad)).toFloat()
                    ),
                    strokeWidth = if (isMajor) 2.5f else 1.2f,
                    cap = StrokeCap.Round
                )
            }

            // Outer rotating segmented arc ring
            rotate(degrees = outerAngle, pivot = center) {
                val arcRadius = radius * 0.78f
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                for (segment in 0 until 4) {
                    drawArc(
                        color = coreAccent.copy(alpha = 0.75f),
                        startAngle = segment * 90f + 12f,
                        sweepAngle = 56f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                    )
                }
            }

            // Counter-rotating inner telemetry ring
            rotate(degrees = innerAngle, pivot = center) {
                val innerR = radius * (0.60f + smoothRms * 0.05f)
                val topLeft = Offset(center.x - innerR, center.y - innerR)
                val arcSize = Size(innerR * 2f, innerR * 2f)
                for (segment in 0 until 3) {
                    drawArc(
                        color = colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                        startAngle = segment * 120f + 18f,
                        sweepAngle = 72f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                    )
                }
            }

            // Reactive energy core sphere
            val coreR = radius * 0.36f * (0.94f + (pulse - 0.88f) * 0.45f + smoothRms * 0.14f)
            drawCircle(
                color = colorScheme.surfaceContainerHigh,
                radius = coreR,
                center = center
            )
            drawCircle(
                color = coreAccent,
                radius = coreR,
                center = center,
                style = Stroke(width = 3.5f)
            )
        }

        val icon = when (voiceState) {
            is VoiceSessionState.Listening -> Icons.Filled.GraphicEq
            is VoiceSessionState.Speaking -> Icons.Filled.VolumeUp
            is VoiceSessionState.SentinelWakeWait -> Icons.Filled.Hearing
            is VoiceSessionState.Error -> Icons.Filled.PriorityHigh
            else -> Icons.Filled.Mic
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = coreAccent,
            modifier = Modifier.size(34.dp)
        )
    }
}

@Composable
fun HudPanelCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun HudSectionHeader(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 14.dp)
                    .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall)
            )
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
