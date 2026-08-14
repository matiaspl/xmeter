package com.mstarzak.xmeter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mstarzak.xmeter.BuildConfig
import com.mstarzak.xmeter.MeterReadingUi
import com.mstarzak.xmeter.MeterScreen
import com.mstarzak.xmeter.MeterUiState
import com.mstarzak.xmeter.MeterViewModel
import java.text.DecimalFormat
import java.util.Locale

@Composable
fun XMeterApp(viewModel: MeterViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BackHandler(enabled = state.screen == MeterScreen.ANSI, onBack = viewModel::showLightMeter)
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
    ) {
        when (state.screen) {
            MeterScreen.LIGHT_METER -> LightMeterScreen(
                state = state,
                onMeasure = viewModel::measureOnce,
                onContinuous = viewModel::toggleContinuous,
                onAnsi = viewModel::showAnsi,
                onFindMeter = viewModel::rescan,
            )
            MeterScreen.ANSI -> AnsiLumensScreen(
                state = state,
                onBack = viewModel::showLightMeter,
                onWidthChange = viewModel::updateAnsiWidth,
                onHeightChange = viewModel::updateAnsiHeight,
                onCapture = viewModel::captureAnsiPoint,
                onReset = viewModel::resetAnsi,
            )
        }
    }
}

@Composable
private fun LightMeterScreen(
    state: MeterUiState,
    onMeasure: () -> Unit,
    onContinuous: () -> Unit,
    onAnsi: () -> Unit,
    onFindMeter: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        BrandHeader(title = "Light meter")
        Spacer(Modifier.height(24.dp))
        StatusCard(state.status, state.statusIsError)
        Spacer(Modifier.height(28.dp))
        ReadingPanel(state.reading, state.diffuserExtended)
        Spacer(Modifier.height(28.dp))
        MetricsCard(state.reading)
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = if (state.connected) onMeasure else onFindMeter,
            enabled = !state.busy && !state.continuous,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Rounded.LightMode, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text(if (state.busy) "Please wait…" else if (state.connected) "Measure" else "Find meter")
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onContinuous,
            enabled = state.connected && (!state.busy || state.continuous),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(if (state.continuous) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text(if (state.continuous) "Stop continuous" else "Start continuous")
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onAnsi,
            enabled = !state.busy && !state.continuous,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Rounded.Calculate, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("ANSI lumen test")
        }
        if (state.deviceInfo.isNotBlank()) {
            Spacer(Modifier.height(20.dp))
            Text(state.deviceInfo, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(24.dp))
        VersionFooter()
    }
}

@Composable
private fun BrandHeader(title: String) {
    Column {
        Text(
            text = "XMETER",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 2.4.sp),
        )
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.displaySmall)
    }
}

@Composable
private fun StatusCard(message: String, error: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReadingPanel(reading: MeterReadingUi?, diffuserExtended: Boolean?) {
    val unit = when {
        reading != null -> if (reading.ambient) "lux" else "cd/m²"
        diffuserExtended == true -> "lux"
        else -> "cd/m²"
    }
    val mode = when (diffuserExtended) {
        true -> "Diffuser extended · incident illuminance"
        false -> "Diffuser retracted · luminance from a surface or display"
        null -> "Diffuser position unavailable"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = reading?.level?.let(::formatLevel) ?: "—",
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(unit, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(10.dp))
        Text(mode, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MetricsCard(reading: MeterReadingUi?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CHROMATICITY", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    reading?.let { String.format(Locale.US, "x  %.4f\ny  %.4f", it.chromaticityX, it.chromaticityY) } ?: "x  —\ny  —",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Box(Modifier.width(1.dp).height(58.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("CCT", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    reading?.cct?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.0f K", it) } ?: "— K",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun AnsiLumensScreen(
    state: MeterUiState,
    onBack: () -> Unit,
    onWidthChange: (String) -> Unit,
    onHeightChange: (String) -> Unit,
    onCapture: () -> Unit,
    onReset: () -> Unit,
) {
    val point = state.ansiPoint
    val diffuserReady = state.diffuserExtended == true
    val statusMessage = when {
        state.statusIsError -> state.status
        state.busy -> state.status
        !state.connected -> state.status
        !diffuserReady -> "Extend the diffuser for illuminance measurements"
        else -> state.status
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        TextButton(onClick = onBack, contentPadding = ButtonDefaults.TextButtonContentPadding) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Light meter")
        }
        Text("ANSI lumen test", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Project full white. Measure at the screen plane with the diffuser extended and facing the projector.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DimensionField("Width (m)", state.ansiWidth, onWidthChange, Modifier.weight(1f), point > 0)
            DimensionField("Height (m)", state.ansiHeight, onHeightChange, Modifier.weight(1f), point > 0)
        }
        Spacer(Modifier.height(18.dp))
        StatusCard(statusMessage, state.statusIsError || (state.connected && !diffuserReady))
        Spacer(Modifier.height(22.dp))
        Text(
            if (point < 9) "Point ${point + 1} of 9 · ${MeterViewModel.ANSI_POSITIONS[point]}" else "All nine points complete",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        MeasurementGrid(state.ansiReadings, point)
        Spacer(Modifier.height(18.dp))
        ResultCard(state)
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onCapture,
            enabled = state.connected && diffuserReady && !state.busy && point < 9,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Rounded.LightMode, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text(if (point < 9) "Measure point ${point + 1}" else "Test complete")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onReset, enabled = !state.busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Rounded.Refresh, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Reset test")
        }
        Spacer(Modifier.height(20.dp))
        VersionFooter()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun VersionFooter() {
    Text(
        text = if (BuildConfig.DEBUG) {
            buildString {
                append("DBG")
                if (BuildConfig.COMMIT_HASH.isNotBlank()) append(" · ${BuildConfig.COMMIT_HASH}")
            }
        } else {
            "v${BuildConfig.VERSION_NAME}"
        },
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun DimensionField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier, locked: Boolean) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        enabled = !locked,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun MeasurementGrid(readings: List<Double?>, point: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                repeat(3) { column ->
                    val index = row * 3 + column
                    val selected = index == point && point < 9
                    val measured = readings[index]
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.35f)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(12.dp),
                            ),
                    ) {
                        Text(
                            text = measured?.let { String.format(Locale.US, "%d\n%.0f lux", index + 1, it) } ?: "${index + 1}",
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else if (measured != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(state: MeterUiState) {
    val result = state.ansiResult
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        if (result == null) {
            Text(
                "Complete all nine points to calculate lumens",
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Estimated ANSI lumens", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Text(String.format(Locale.US, "%,.0f lm", result.lumens), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(String.format(Locale.US, "Average  %,.0f lux", result.averageLux))
                Text(String.format(Locale.US, "Range  %,.0f–%,.0f lux", result.minimumLux, result.maximumLux))
                Text(String.format(Locale.US, "Uniformity (min/max)  %.1f%%", result.uniformityPercent))
            }
        }
    }
}

private fun formatLevel(number: Double): String {
    val format = when {
        number < 10 -> DecimalFormat("0.00")
        number < 100 -> DecimalFormat("0.0")
        else -> DecimalFormat("0")
    }
    return format.format(number)
}
