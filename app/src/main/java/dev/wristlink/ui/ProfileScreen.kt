package dev.wristlink.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.wristlink.Prefs
import dev.wristlink.R
import dev.wristlink.health.WalkAnalysis
import java.time.Year

/** Birth year, weight and sex, for WristLink's own calorie and heart-rate-zone sums. Saved as you type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val thisYear = Year.now().value
    var year by remember { mutableStateOf(Prefs.birthYear(ctx).takeIf { it > 0 }?.toString().orEmpty()) }
    var weight by remember { mutableStateOf(Prefs.weight10(ctx).takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.ROOT, it / 10.0).removeSuffix(".0") }.orEmpty()) }
    var sex by remember { mutableStateOf(Prefs.sex(ctx)) }

    val yearValue = year.toIntOrNull()?.takeIf { it in 1920..thisYear - 5 }
    val yearBad = year.isNotEmpty() && yearValue == null
    val weightValue = weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 25.0..300.0 }
    val weightBad = weight.isNotEmpty() && weightValue == null

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.profile_title)) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        })
    }) { pad ->
        Column(Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.profile_intro), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = year,
                onValueChange = { v ->
                    year = v.filter { it.isDigit() }.take(4)
                    Prefs.setBirthYear(ctx, year.toIntOrNull()?.takeIf { it in 1920..thisYear - 5 } ?: 0)
                },
                label = { Text(stringResource(R.string.profile_year)) },
                isError = yearBad,
                supportingText = {
                    Text(when {
                        yearBad -> stringResource(R.string.profile_year_bad)
                        yearValue != null -> stringResource(R.string.profile_year_hint, WalkAnalysis.maxHrFor(thisYear - yearValue))
                        else -> stringResource(R.string.profile_year_use)
                    })
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = weight,
                onValueChange = { v ->
                    weight = v.filter { it.isDigit() || it == '.' || it == ',' }.take(5)
                    Prefs.setWeight10(ctx, weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 25.0..300.0 }?.let { (it * 10).toInt() } ?: 0)
                },
                label = { Text(stringResource(R.string.profile_weight)) },
                isError = weightBad,
                supportingText = { Text(stringResource(if (weightBad) R.string.profile_weight_bad else R.string.profile_weight_use)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.profile_sex), style = MaterialTheme.typography.titleSmall)
                val options = listOf("" to R.string.profile_sex_none, "f" to R.string.profile_sex_f, "m" to R.string.profile_sex_m)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (key, label) ->
                        SegmentedButton(
                            selected = sex == key,
                            onClick = { sex = key; Prefs.setSex(ctx, key) },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
                Text(stringResource(R.string.profile_sex_use), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
