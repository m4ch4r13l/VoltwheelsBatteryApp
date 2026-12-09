package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.ElectricBolt
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BmsTelemetry
import com.example.model.ChargeFlowState
import com.example.model.TemperatureLevel
import com.example.ui.theme.LocalDalyColors
import com.example.ui.theme.NumericDisplayFontFamily
import com.example.ui.theme.TABULAR_NUMBERS_FEATURE
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HeroTelemetryCard(
    telemetry: BmsTelemetry,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalDalyColors.current

    val primaryArcColor by animateColorAsState(
        targetValue = when {
            !telemetry.hasLiveData -> colors.textMuted
            telemetry.socPercent <= 15.0 -> colors.crimson
            telemetry.socPercent <= 30.0 -> colors.brandOrange
            telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.green
            else -> colors.brandBlue
        },
        label = "arc_primary"
    )
    val secondaryArcColor by animateColorAsState(
        targetValue = when {
            !telemetry.hasLiveData -> colors.panelBorder
            telemetry.socPercent <= 15.0 -> colors.brandOrange
            telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.brandBlue
            else -> colors.brandGold
        },
        label = "arc_secondary"
    )

    val statusText = when {
        !isConnected -> stringResource(R.string.state_waiting_connection)
        !telemetry.hasLiveData -> stringResource(R.string.status_preparing)
        telemetry.chargeFlowState == ChargeFlowState.CHARGING -> stringResource(R.string.state_charging)
        telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> stringResource(R.string.state_in_use)
        else -> stringResource(R.string.state_standby)
    }

    val statusColor = when {
        !isConnected || !telemetry.hasLiveData -> colors.textSecondary
        telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.green
        telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> colors.brandOrange
        else -> colors.brandBlueDeep
    }

    val statusBg = when {
        !isConnected || !telemetry.hasLiveData -> colors.panelElevated
        telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.greenContainer
        telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> colors.brandOrangeSoft
        else -> colors.brandBlueSoft
    }

    val statusIcon = when {
        !isConnected || !telemetry.hasLiveData -> Icons.Rounded.PauseCircleOutline
        telemetry.chargeFlowState == ChargeFlowState.CHARGING -> Icons.Rounded.BatteryChargingFull
        telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> Icons.Rounded.Bolt
        else -> Icons.Rounded.PauseCircleOutline
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("battery_monitor_card"),
        shape = RoundedCornerShape(28.dp),
        color = colors.panel,
        border = BorderStroke(1.dp, colors.panelBorder),
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Signature VoltWheels accent stripe
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                colors.brandBlueDeep,
                                colors.brandBlue,
                                colors.brandGold,
                                colors.brandOrange
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Big centered circular battery gauge
                VoltSocCircularGauge(
                    socPercent = if (telemetry.hasLiveData) telemetry.socPercent.toFloat() else 0f,
                    hasLiveData = telemetry.hasLiveData,
                    startColor = primaryArcColor,
                    endColor = secondaryArcColor,
                    modifier = Modifier
                        .fillMaxWidth(0.68f)
                        .sizeIn(minWidth = 176.dp, maxWidth = 224.dp)
                        .aspectRatio(1f)
                )

                Spacer(Modifier.height(10.dp))

                // Clear human-readable battery activity pill
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusBg,
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge,
                            color = statusColor,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                HorizontalDivider(
                    color = colors.panelBorder.copy(alpha = 0.8f),
                    thickness = 1.dp
                )

                Spacer(Modifier.height(16.dp))

                // Essential 2x2 metric grid: Current (A), Voltage (V), Power (W), Temperature (°C)
                val currentValue = when {
                    !telemetry.hasLiveData -> "--"
                    telemetry.chargeFlowState == ChargeFlowState.CHARGING ->
                        String.format(Locale.US, "+%.1f", abs(telemetry.currentA))
                    telemetry.chargeFlowState == ChargeFlowState.DISCHARGING ->
                        String.format(Locale.US, "-%.1f", abs(telemetry.currentA))
                    else -> "0.0"
                }
                val currentAccent = when {
                    !telemetry.hasLiveData -> colors.textMuted
                    telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.green
                    telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> colors.brandOrange
                    else -> colors.textSecondary
                }
                val currentBg = when {
                    !telemetry.hasLiveData -> colors.panelElevated
                    telemetry.chargeFlowState == ChargeFlowState.CHARGING -> colors.greenContainer
                    telemetry.chargeFlowState == ChargeFlowState.DISCHARGING -> colors.brandOrangeSoft
                    else -> colors.panelElevated
                }
                val currentIcon = when (telemetry.chargeFlowState) {
                    ChargeFlowState.CHARGING -> Icons.Rounded.NorthEast
                    ChargeFlowState.DISCHARGING -> Icons.Rounded.SouthWest
                    ChargeFlowState.STANDBY -> Icons.Rounded.Bolt
                }
                val currentDirectionLabel = if (telemetry.hasLiveData) {
                    when (telemetry.chargeFlowState) {
                        ChargeFlowState.CHARGING -> stringResource(R.string.current_charging)
                        ChargeFlowState.DISCHARGING -> stringResource(R.string.current_consuming)
                        ChargeFlowState.STANDBY -> stringResource(R.string.current_idle)
                    }
                } else {
                    null
                }

                val voltageValue = if (telemetry.hasLiveData) {
                    String.format(Locale.US, "%.1f", telemetry.totalVoltageV)
                } else {
                    "--"
                }

                val powerAbs = abs(telemetry.powerWatts)
                val powerFormatted = when {
                    !telemetry.hasLiveData -> "--"
                    powerAbs >= 1000.0 -> String.format(Locale.US, "%.1f", powerAbs / 1000.0)
                    else -> String.format(Locale.US, "%.0f", powerAbs)
                }
                val powerUnit = if (telemetry.hasLiveData && powerAbs >= 1000.0) "kW" else "W"
                val powerAccent = when (telemetry.chargeFlowState) {
                    ChargeFlowState.CHARGING -> colors.green
                    ChargeFlowState.DISCHARGING -> colors.brandOrange
                    ChargeFlowState.STANDBY -> colors.brandBlueDeep
                }
                val powerBg = when (telemetry.chargeFlowState) {
                    ChargeFlowState.CHARGING -> colors.greenContainer
                    ChargeFlowState.DISCHARGING -> colors.brandOrangeSoft
                    ChargeFlowState.STANDBY -> colors.brandBlueSoft
                }

                val tempAccent = when {
                    !telemetry.hasTempData -> colors.textMuted
                    telemetry.temperatureLevel == TemperatureLevel.HOT -> colors.crimson
                    telemetry.temperatureLevel == TemperatureLevel.WARM -> colors.brandOrange
                    telemetry.temperatureLevel == TemperatureLevel.COLD -> colors.brandBlue
                    else -> colors.green
                }
                val tempBg = when {
                    !telemetry.hasTempData -> colors.panelElevated
                    telemetry.temperatureLevel == TemperatureLevel.HOT -> colors.crimsonContainer
                    telemetry.temperatureLevel == TemperatureLevel.WARM -> colors.brandOrangeSoft
                    telemetry.temperatureLevel == TemperatureLevel.COLD -> colors.brandBlueSoft
                    else -> colors.greenContainer
                }
                val tempStatusLabel = if (telemetry.hasTempData) {
                    when (telemetry.temperatureLevel) {
                        TemperatureLevel.COLD -> stringResource(R.string.temp_cold)
                        TemperatureLevel.NORMAL -> stringResource(R.string.temp_normal)
                        TemperatureLevel.WARM -> stringResource(R.string.temp_warm)
                        TemperatureLevel.HOT -> stringResource(R.string.temp_hot)
                    }
                } else {
                    null
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SimpleMetricTile(
                            label = stringResource(R.string.label_current),
                            value = currentValue,
                            unit = "A",
                            subtitle = currentDirectionLabel,
                            icon = currentIcon,
                            accent = currentAccent,
                            accentBg = currentBg,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("metric_current_tile")
                        )

                        SimpleMetricTile(
                            label = stringResource(R.string.label_voltage),
                            value = voltageValue,
                            unit = "V",
                            subtitle = null,
                            icon = Icons.Rounded.ElectricBolt,
                            accent = colors.brandBlue,
                            accentBg = colors.brandBlueSoft,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("metric_voltage_tile")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SimpleMetricTile(
                            label = stringResource(R.string.label_power),
                            value = powerFormatted,
                            unit = powerUnit,
                            subtitle = null,
                            icon = Icons.Rounded.Speed,
                            accent = powerAccent,
                            accentBg = powerBg,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("metric_power_tile")
                        )

                        SimpleMetricTile(
                            label = stringResource(R.string.label_temperature),
                            value = if (telemetry.hasTempData) "${telemetry.maxTempC}" else "--",
                            unit = "°C",
                            subtitle = tempStatusLabel,
                            icon = Icons.Rounded.DeviceThermostat,
                            accent = tempAccent,
                            accentBg = tempBg,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("metric_temp_tile")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoltSocCircularGauge(
    socPercent: Float,
    hasLiveData: Boolean,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalDalyColors.current
    val animatedSoc by animateFloatAsState(
        targetValue = socPercent.coerceIn(0f, 100f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "soc_sweep_basic"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = (size.minDimension * 0.09f).coerceIn(12.dp.toPx(), 18.dp.toPx())
            val inset = strokePx / 2f + 10.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerTickRadius = size.minDimension / 2f - 1.dp.toPx()
            val innerTickRadius = outerTickRadius - 5.dp.toPx()

            val startAngle = 135f
            val totalSweep = 270f

            // Subtle perimeter ticks
            val tickCount = 20
            for (i in 0..tickCount) {
                val fraction = i / tickCount.toFloat()
                val deg = startAngle + totalSweep * fraction
                val rad = deg * (PI / 180.0)
                val isMajor = i % 5 == 0
                val innerR = if (isMajor) innerTickRadius - 2.dp.toPx() else innerTickRadius
                val start = Offset(
                    x = center.x + (cos(rad) * innerR).toFloat(),
                    y = center.y + (sin(rad) * innerR).toFloat()
                )
                val end = Offset(
                    x = center.x + (cos(rad) * outerTickRadius).toFloat(),
                    y = center.y + (sin(rad) * outerTickRadius).toFloat()
                )
                val activeTick = hasLiveData && (fraction * 100f <= animatedSoc)
                drawLine(
                    color = when {
                        activeTick -> startColor.copy(alpha = if (isMajor) 0.9f else 0.5f)
                        isMajor -> colors.panelBorder
                        else -> colors.panelBorder.copy(alpha = 0.5f)
                    },
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Soft ice background track
            drawArc(
                color = colors.panelElevated,
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Smooth gradient sweep
            if (hasLiveData && animatedSoc > 0.5f) {
                val sweep = totalSweep * (animatedSoc / 100f)

                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(startColor, endColor),
                        start = Offset(0f, size.height),
                        end = Offset(size.width, 0f)
                    ),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                val tipRad = (startAngle + sweep) * (PI / 180.0)
                val arcRadius = arcSize.width / 2f
                val tipPos = Offset(
                    x = center.x + (cos(tipRad) * arcRadius).toFloat(),
                    y = center.y + (sin(tipRad) * arcRadius).toFloat()
                )
                drawCircle(
                    color = Color.White,
                    radius = 5.dp.toPx(),
                    center = tipPos
                )
                drawCircle(
                    color = endColor,
                    radius = 2.8.dp.toPx(),
                    center = tipPos
                )
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.label_battery),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                letterSpacing = 1.4.sp,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.height(4.dp))
            AutoSizeValueWithUnit(
                value = if (hasLiveData) String.format(Locale.US, "%.0f", animatedSoc) else "--",
                unit = "%",
                valueColor = if (hasLiveData) colors.textPrimary else colors.textMuted,
                unitColor = if (hasLiveData) colors.brandOrange else colors.textMuted,
                maxValueFontSize = 46.sp,
                maxUnitFontSize = 22.sp,
                spaceBetweenValueAndUnit = false
            )
        }
    }
}

@Composable
private fun SimpleMetricTile(
    label: String,
    value: String,
    unit: String,
    subtitle: String?,
    icon: ImageVector,
    accent: Color,
    accentBg: Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalDalyColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = colors.panelElevated,
        border = BorderStroke(1.dp, colors.panelBorder.copy(alpha = 0.8f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accentBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(6.dp))

            AutoSizeValueWithUnit(
                value = value,
                unit = unit,
                valueColor = colors.textPrimary,
                unitColor = colors.textSecondary,
                maxValueFontSize = 20.sp,
                maxUnitFontSize = 13.sp,
                spaceBetweenValueAndUnit = true
            )

            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentBg
                ) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Texto numérico auto-ajustable (Space Grotesk + tnum) que evita recortes o saltos de línea.
 */
@Composable
fun AutoSizeValueWithUnit(
    value: String,
    unit: String,
    valueColor: Color,
    unitColor: Color,
    maxValueFontSize: TextUnit,
    maxUnitFontSize: TextUnit,
    spaceBetweenValueAndUnit: Boolean = true,
    modifier: Modifier = Modifier
) {
    val contentKey = "$value|$unit|${maxValueFontSize.value}"
    var scale by remember(contentKey) { mutableFloatStateOf(1f) }
    var readyToDraw by remember(contentKey) { mutableStateOf(false) }

    val scaledValueSize = (maxValueFontSize.value * scale).sp
    val scaledUnitSize = (maxUnitFontSize.value * scale).sp

    val styledText = remember(value, unit, valueColor, unitColor, scaledValueSize, scaledUnitSize, spaceBetweenValueAndUnit) {
        buildAnnotatedString {
            withStyle(
                SpanStyle(
                    fontFamily = NumericDisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = scaledValueSize,
                    color = valueColor,
                    fontFeatureSettings = TABULAR_NUMBERS_FEATURE
                )
            ) {
                append(value)
            }
            if (unit.isNotEmpty()) {
                if (spaceBetweenValueAndUnit) {
                    append(" ")
                }
                withStyle(
                    SpanStyle(
                        fontFamily = NumericDisplayFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = scaledUnitSize,
                        color = unitColor,
                        fontFeatureSettings = TABULAR_NUMBERS_FEATURE
                    )
                ) {
                    append(unit)
                }
            }
        }
    }

    Text(
        text = styledText,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        style = TextStyle(
            fontFamily = NumericDisplayFontFamily,
            fontFeatureSettings = TABULAR_NUMBERS_FEATURE
        ),
        onTextLayout = { result ->
            if (result.didOverflowWidth && scale > 0.55f) {
                scale = (scale * 0.9f).coerceAtLeast(0.55f)
            } else {
                readyToDraw = true
            }
        },
        modifier = modifier.drawWithContent {
            if (readyToDraw) {
                drawContent()
            }
        }
    )
}
