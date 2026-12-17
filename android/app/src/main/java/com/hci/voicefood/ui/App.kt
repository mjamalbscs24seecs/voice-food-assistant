package com.hci.voicefood.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun App(vm: AppViewModel) {
    VoiceFoodTheme(largeText = vm.largeText) {
        BackHandler(enabled = vm.screen != Screen.Restaurants) { vm.back() }
        when (vm.screen) {
            Screen.Restaurants -> RestaurantsScreen(vm)
            Screen.Menu -> MenuScreen(vm)
            Screen.Review -> ReviewScreen(vm)
            Screen.Confirmed -> ConfirmedScreen(vm)
            Screen.Orders -> OrdersScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
        }
        if (vm.showConsent) MicConsentDialog(onAnswer = vm::onConsentAnswered)
        vm.pendingRatingFor?.let { RatingDialog(taskId = it, onSubmit = vm::submitRating) }
    }
}

/** Explains what happens to the user's voice before the microphone is used for the first time. */
@Composable
fun MicConsentDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text("Before you use voice") },
        text = {
            Text(
                "The app listens only after you press the microphone. Android's speech service turns your " +
                    "words into text, and that text (with the menu and your cart) is sent to our server and a " +
                    "language model to understand your order. We never store audio. You can switch this off in " +
                    "Settings and use the buttons instead.",
            )
        },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text("I agree, use voice") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Not now") } },
    )
}

/** 1–5 ease-of-use rating shown after each study task. */
@Composable
fun RatingDialog(taskId: String, onSubmit: (Int, String) -> Unit) {
    var ease by remember { mutableIntStateOf(0) }
    var comment by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("How easy was task $taskId?") },
        text = {
            Column {
                Text("1 = very difficult, 5 = very easy")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { n ->
                        FilterChip(
                            selected = ease == n,
                            onClick = { ease = n },
                            label = { Text("$n") },
                            modifier = Modifier.semantics { contentDescription = "Rating $n of 5" },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Comments (optional)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(enabled = ease > 0, onClick = { onSubmit(ease, comment) }) { Text("Save") } },
    )
}
