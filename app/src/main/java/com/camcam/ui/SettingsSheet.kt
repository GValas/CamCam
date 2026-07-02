package com.camcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Bottom sheet for the lightweight settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    confThreshold: Float,
    labelsVisible: Boolean,
    speakEnabled: Boolean,
    onConfThreshold: (Float) -> Unit,
    onConfThresholdDone: () -> Unit,
    onLabelsVisible: (Boolean) -> Unit,
    onSpeakEnabled: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Réglages", fontWeight = FontWeight.Bold, fontSize = 20.sp)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Seuil de confiance : ${(confThreshold * 100).roundToInt()} %")
                Slider(
                    value = confThreshold,
                    onValueChange = onConfThreshold,
                    // Une seule écriture SharedPreferences en fin de geste (pas à chaque tick).
                    onValueChangeFinished = onConfThresholdDone,
                    valueRange = 0.05f..0.8f,
                )
                Text(
                    "Plus bas = détecte plus (mais plus d'erreurs).",
                    fontSize = 12.sp,
                )
            }

            ToggleRow("Afficher les labels", labelsVisible, onLabelsVisible)
            ToggleRow("Lire la description à voix haute", speakEnabled, onSpeakEnabled)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
