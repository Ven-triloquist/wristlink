package dev.wristlink.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.Water

/** Add a bottle, take one back, and choose the bottle and the target. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WaterCard(todayMl: Int) {
    val ctx = LocalContext.current
    val size = Prefs.waterSize(ctx)
    val goal = Prefs.waterGoal(ctx)
    var picking by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.water_track)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Water.tap(ctx) }) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.water_add, size))
            }
            if (todayMl > 0) TextButton(onClick = { Water.tap(ctx, undo = true) }) { Text(stringResource(R.string.water_undo)) }
        }
        Text(stringResource(R.string.water_size), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Prefs.WATER_SIZES.forEach { ml ->
                FilterChip(selected = ml == size, onClick = { Prefs.setWaterSize(ctx, ml); Water.changed(ctx) }, label = { Text(stringResource(R.string.ml_n, ml)) })
            }
        }
        OutlinedButton(onClick = { picking = true }) { Text(stringResource(R.string.water_goal_n, Water.litres(goal))) }
        Text(stringResource(R.string.water_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (picking) SliderDialog(stringResource(R.string.water_goal), goal, 1000, 3500, 250, { stringResource(R.string.litres_n, Water.litres(it)) },
        { picking = false }, stringResource(R.string.water_goal_note)) { Prefs.setWaterGoal(ctx, it); Water.changed(ctx) }
}
