package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.models.SmartActionSpec
import com.example.data.models.SmartAdvisorState
import com.example.data.models.SmartAdvisorTone
import com.example.data.models.SmartQuickAction
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OledPillFill
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber

/**
 * 3.0 Pure-Black Borderless Smart Tank Advisor:
 * - Zero box boundaries or outer frames
 * - Subtle localized GPU draw-phase radial glow reflecting live water health
 * - Open plain-English guidance, unboxed fault checklist, and borderless pill 1-tap actions
 */
@Composable
fun SmartAdvisorCard(
    advisor: SmartAdvisorState,
    isBusy: Boolean,
    isAuthLoading: Boolean,
    onActionClick: (SmartQuickAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = when (advisor.tone) {
            SmartAdvisorTone.HEALTHY -> SuccessGreen
            SmartAdvisorTone.ACTIVE -> ElectricCyan
            SmartAdvisorTone.ATTENTION -> WarningAmber
            SmartAdvisorTone.CRITICAL -> ErrorRed
        },
        animationSpec = tween(durationMillis = 360),
        label = "advisorAccent"
    )

    val toneIcon = when (advisor.tone) {
        SmartAdvisorTone.HEALTHY -> Icons.Default.CheckCircle
        SmartAdvisorTone.ACTIVE -> Icons.Default.AutoAwesome
        SmartAdvisorTone.ATTENTION -> Icons.Default.WarningAmber
        SmartAdvisorTone.CRITICAL -> Icons.Default.ErrorOutline
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                // Soft localized radial wash behind the advisor headline (no edges or borders)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.14f),
                            accentColor.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.18f, size.height * 0.16f),
                        radius = size.width * 0.72f
                    )
                )
            }
            .padding(vertical = 4.dp)
            .testTag("smart_advisor_card"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Eyebrow row: Smart Advisor + Borderless ETA pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(accentColor.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = toneIcon,
                        contentDescription = "Smart Advisor Status",
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = "SMART ADVISOR",
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    letterSpacing = 1.2.sp
                )
            }

            advisor.etaLabel?.let { eta ->
                Row(
                    modifier = Modifier
                        .background(accentColor.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (advisor.activeMacroStatus != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(10.dp),
                            strokeWidth = 1.5.dp,
                            color = accentColor
                        )
                    }
                    Text(
                        text = eta,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Open typographic headline + friendly guidance
        AnimatedContent(
            targetState = advisor.headline to advisor.guidanceText,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
            label = "advisorCopyTransition"
        ) { (headline, guidance) ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = guidance,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 14.sp,
                    color = TextSecondary,
                    lineHeight = 20.sp
                )
            }
        }

        // Open borderless recovery checklist during faults
        AnimatedVisibility(
            visible = advisor.checklistSteps.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "HOW TO FIX IT",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = accentColor
                )
                advisor.checklistSteps.forEachIndexed { idx, step ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .background(accentColor.copy(alpha = 0.18f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = accentColor
                            )
                        }
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 13.sp,
                            color = TextPrimary.copy(alpha = 0.92f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Guided 1-Tap Borderless Pill Action Buttons
        val primary = advisor.primaryAction
        val secondary = advisor.secondaryAction
        AnimatedVisibility(
            visible = primary != null || secondary != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                primary?.let { spec ->
                    val loading = isBusy || (spec.action == SmartQuickAction.GOOGLE_SIGN_IN && isAuthLoading)
                    SmartActionButton(
                        spec = spec,
                        accentColor = if (spec.action == SmartQuickAction.GOOGLE_SIGN_IN) AccentBlue else accentColor,
                        isLoading = loading,
                        enabled = !loading,
                        onClick = { onActionClick(spec.action) },
                        modifier = Modifier.weight(1f)
                    )
                }
                secondary?.let { spec ->
                    val loading = isBusy
                    SmartActionButton(
                        spec = spec,
                        accentColor = ElectricCyan,
                        isLoading = false,
                        enabled = !loading,
                        onClick = { onActionClick(spec.action) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartActionButton(
    spec: SmartActionSpec,
    accentColor: Color,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val icon: ImageVector = when (spec.action) {
        SmartQuickAction.SAFE_TOP_UP -> Icons.Default.WaterDrop
        SmartQuickAction.RESUME_AUTO -> Icons.Default.Tune
        SmartQuickAction.RESET_FAULT -> Icons.Default.Refresh
        SmartQuickAction.RECONNECT -> Icons.Default.Refresh
        SmartQuickAction.GOOGLE_SIGN_IN -> Icons.AutoMirrored.Filled.Login
        SmartQuickAction.TRY_DEMO -> Icons.Default.Science
        SmartQuickAction.SWITCH_LOCAL_LAN -> Icons.Default.PlayArrow
    }

    val container = if (spec.isPrimary) accentColor else OledPillFill
    val content = if (spec.isPrimary) {
        if (accentColor == WarningAmber || accentColor == SuccessGreen || accentColor == ElectricCyan) {
            Color(0xFF041016)
        } else {
            Color.White
        }
    } else {
        ElectricCyan
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactilePressScale(interactionSource)
            .testTag("smart_action_${spec.action.name.lowercase()}"),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.35f),
            disabledContentColor = content.copy(alpha = 0.6f)
        )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = content
            )
        } else {
            Icon(icon, contentDescription = spec.label, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
