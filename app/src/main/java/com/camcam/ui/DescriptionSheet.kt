package com.camcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Bottom sheet that surfaces the on-demand scene description. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DescriptionSheet(state: DescriptionState, onDismiss: () -> Unit) {
    if (state is DescriptionState.Idle) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state) {
                is DescriptionState.Loading -> {
                    CircularProgressIndicator()
                    Text(state.message)
                }
                is DescriptionState.Ready -> {
                    Text("Description", fontWeight = FontWeight.Bold)
                    Text(state.text, fontSize = 18.sp)
                }
                is DescriptionState.Error -> {
                    Text("Échec", fontWeight = FontWeight.Bold)
                    Text(state.message)
                }
                DescriptionState.Idle -> Unit
            }
        }
    }
}
