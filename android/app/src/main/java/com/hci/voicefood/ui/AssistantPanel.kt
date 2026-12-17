package com.hci.voicefood.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hci.voicefood.graphics.FlyToCartState
import com.hci.voicefood.graphics.MicButton
import com.hci.voicefood.graphics.VoiceWaveform

/**
 * Bottom panel: labelled status, waveform, what was heard, the assistant's reply,
 * clarification choices, and the microphone with Undo and Type alternatives.
 */
@Composable
fun AssistantPanel(vm: AppViewModel, fly: FlyToCartState?) {
    val colors = MaterialTheme.colorScheme
    var typing by remember { mutableStateOf(false) }

    Surface(tonalElevation = 6.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // Status: icon + text, so colour is never the only cue.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (icon, tint) = when (vm.assistant) {
                    AssistantState.Listening -> Icons.Filled.Hearing to colors.primary
                    AssistantState.Processing -> Icons.Filled.HourglassTop to colors.secondary
                    AssistantState.Ready -> Icons.Filled.CheckCircle to colors.tertiary
                }
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Text(
                    vm.assistant.label,
                    fontWeight = FontWeight.Bold,
                    color = tint,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.weight(1f))
                VoiceWaveform(
                    state = vm.assistant,
                    level = vm.speech.level,
                    reduceMotion = vm.reduceMotion,
                    listeningColor = colors.primary,
                    processingColor = colors.secondary,
                    idleColor = colors.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(width = 170.dp, height = 40.dp),
                )
            }

            val heard = if (vm.assistant == AssistantState.Listening) vm.speech.partial else vm.transcript
            if (heard.isNotBlank()) {
                Text(
                    "You said: “$heard”",
                    fontStyle = FontStyle.Italic,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (vm.reply.isNotBlank()) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        vm.reply,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 24.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(onClick = vm::repeatReply) {
                        Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Repeat", modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }

            vm.clarification?.let { c ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 4.dp),
                ) {
                    c.candidates.forEach { cand ->
                        AssistChip(
                            onClick = { vm.chooseCandidate(cand) },
                            label = { Text("${cand.name} · ${rupees(cand.price)}") },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    AssistChip(onClick = vm::dismissClarification, label = { Text("None of these") }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(onClick = vm::undo, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                    Text("Undo", modifier = Modifier.padding(start = 4.dp))
                }
                MicButton(
                    state = vm.assistant,
                    reduceMotion = vm.reduceMotion,
                    color = colors.primary,
                    onClick = vm::onMicPressed,
                    modifier = Modifier.onGloballyPositioned { fly?.micAnchor = it.boundsInRoot().center },
                )
                OutlinedButton(onClick = { typing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Keyboard, contentDescription = null)
                    Text("Type", modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }

    if (typing) TypeCommandDialog(onDismiss = { typing = false }, onSend = { typing = false; vm.onTranscript(it) })
}

/** Typed commands go through exactly the same path as speech (useful in noisy places and on emulators). */
@Composable
private fun TypeCommandDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type a command") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("e.g. do zinger burger add kar do") },
                singleLine = true,
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSend(text.trim()) }) { Text("Send") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
