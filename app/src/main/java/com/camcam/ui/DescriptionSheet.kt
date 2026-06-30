package com.camcam.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Bottom sheet that surfaces the on-demand scene description. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DescriptionSheet(
    state: DescriptionState,
    onDismiss: () -> Unit,
    onReplay: () -> Unit = {},
) {
    if (state is DescriptionState.Idle) return
    val context = LocalContext.current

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
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onReplay) {
                            Icon(Icons.Filled.VolumeUp, contentDescription = null)
                            Text("  Écouter")
                        }
                        OutlinedButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, state.text)
                            }
                            context.startActivity(
                                Intent.createChooser(send, "Partager la description")
                            )
                        }) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Text("  Partager")
                        }
                    }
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
