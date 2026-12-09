package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ElectricBolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BmsTelemetry
import com.example.ui.theme.LocalDalyColors

@Composable
fun PowerControlsCard(
    isConnected: Boolean,
    telemetry: BmsTelemetry,
    isChargePending: Boolean,
    isDischargePending: Boolean,
    onSetChargeEnabled: (Boolean) -> Unit,
    onSetDischargeEnabled: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalDalyColors.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("power_controls_card"),
        shape = RoundedCornerShape(24.dp),
        color = colors.panel,
        border = BorderStroke(1.dp, colors.panelBorder),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.section_energy_controls),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold
            )

            PowerToggleItem(
                title = stringResource(R.string.control_charge_title),
                description = when {
                    !isConnected -> stringResource(R.string.status_disconnected)
                    telemetry.chargeMosfetActive -> stringResource(R.string.control_charge_on_desc)
                    else -> stringResource(R.string.control_charge_off_desc)
                },
                icon = Icons.Rounded.BatteryChargingFull,
                checked = isConnected && telemetry.chargeMosfetActive,
                enabled = isConnected && !isChargePending,
                isPending = isChargePending,
                activeColor = colors.green,
                activeBg = colors.greenContainer,
                switchDescription = stringResource(R.string.cd_charge_switch),
                testTag = "charge_power_switch",
                onCheckedChange = onSetChargeEnabled
            )

            PowerToggleItem(
                title = stringResource(R.string.control_discharge_title),
                description = when {
                    !isConnected -> stringResource(R.string.status_disconnected)
                    telemetry.dischargeMosfetActive -> stringResource(R.string.control_discharge_on_desc)
                    else -> stringResource(R.string.control_discharge_off_desc)
                },
                icon = Icons.Rounded.ElectricBolt,
                checked = isConnected && telemetry.dischargeMosfetActive,
                enabled = isConnected && !isDischargePending,
                isPending = isDischargePending,
                activeColor = colors.brandBlue,
                activeBg = colors.brandBlueSoft,
                switchDescription = stringResource(R.string.cd_discharge_switch),
                testTag = "discharge_power_switch",
                onCheckedChange = onSetDischargeEnabled
            )

            if (!isConnected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.controls_disconnected_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PowerToggleItem(
    title: String,
    description: String,
    icon: ImageVector,
    checked: Boolean,
    enabled: Boolean,
    isPending: Boolean,
    activeColor: Color,
    activeBg: Color,
    switchDescription: String,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalDalyColors.current

    val cardBg by animateColorAsState(
        targetValue = when {
            !enabled && !isPending -> colors.panelElevated
            checked -> activeBg.copy(alpha = 0.55f)
            else -> colors.panelElevated
        },
        label = "toggle_card_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled && !isPending -> colors.panelBorder
            checked -> activeColor.copy(alpha = 0.55f)
            else -> colors.panelBorder
        },
        label = "toggle_card_border"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            !enabled && !isPending -> colors.textMuted
            checked -> activeColor
            else -> colors.textSecondary
        },
        label = "toggle_icon_tint"
    )
    val iconContainer by animateColorAsState(
        targetValue = when {
            !enabled && !isPending -> colors.panel
            checked -> colors.panel
            else -> colors.panel
        },
        label = "toggle_icon_bg"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled || isPending) 1f else 0.7f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .testTag("${testTag}_row"),
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (enabled || isPending) {
                        val badgeColor = if (checked) activeColor else colors.textSecondary
                        val badgeBg = if (checked) colors.panel else colors.panel
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = badgeBg
                        ) {
                            Text(
                                text = stringResource(
                                    if (checked) R.string.switch_state_on else R.string.switch_state_off
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(10.dp))

            if (isPending) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = activeColor
                    )
                }
            } else {
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onBrand,
                        checkedTrackColor = activeColor,
                        uncheckedThumbColor = colors.panel,
                        uncheckedTrackColor = colors.panelBorder,
                        uncheckedBorderColor = colors.textMuted.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .semantics { contentDescription = switchDescription }
                        .testTag(testTag)
                )
            }
        }
    }
}
