package com.hci.voicefood.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hci.voicefood.BuildConfig
import com.hci.voicefood.data.SearchOption
import com.hci.voicefood.graphics.FlyToCartOverlay
import com.hci.voicefood.graphics.rememberFlyToCartState

// ============================ Restaurants ============================

@Composable
fun RestaurantsScreen(vm: AppViewModel) {
    Scaffold(
        topBar = {
            AppTopBar(title = "Voice Food Assistant", onBack = null) {
                IconButton(onClick = { vm.go(Screen.Orders) }) { Icon(Icons.AutoMirrored.Filled.ListAlt, "Past orders") }
                IconButton(onClick = { vm.go(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Settings") }
            }
        },
        bottomBar = { AssistantPanel(vm, null) },
    ) { pad ->
        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.padding(pad)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(vm.locationNote, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp))
                }
                ErrorBanner(vm.error, onDismiss = vm::clearError, onRetry = vm::loadRestaurants)
                if (vm.loading) CircularProgressIndicator(Modifier.padding(16.dp))
            }

            if (vm.searchResults.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Anything you can tap, you can say. Try:", fontWeight = FontWeight.Bold)
                            listOf(
                                "Tell me the good burgers in my area",
                                "Select the cheap one with large size and fast delivery",
                                "What is the vendor's name and rating?",
                                "Is there any discount?",
                                "Add to cart and tell me the full total",
                                "Take my home location and place it",
                                "Open Desi Dhaba \u00B7 read the menu \u00B7 go back",
                                "Open my cart \u00B7 past orders \u00B7 speak slower",
                            ).forEach { Text("\u201C$it\u201D", style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            } else {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text(
                            "Results: ${vm.searchTitle}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                    }
                    Text("Say \u201Cselect the cheapest\u201D, \u201Cthe second one\u201D, or tap a result.", style = MaterialTheme.typography.bodySmall)
                }
                itemsIndexed(vm.searchResults, key = { _, o -> "${o.restaurantId}/${o.itemId}" }) { index, o ->
                    SearchResultCard(index, o, selected = vm.selectedOption?.itemId == o.itemId, onClick = { vm.selectOption(o) })
                }
            }

            item { SectionTitle("Restaurants near you") }
            items(vm.restaurants, key = { it.id }) { r ->
                Card(
                    onClick = { vm.openRestaurant(r.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .heightIn(min = 72.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Restaurant, contentDescription = null, modifier = Modifier.size(36.dp))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(r.name, style = MaterialTheme.typography.titleLarge)
                            Text("${r.cuisine} · ${r.area}")
                            Text("${ratingText(r.rating, r.ratingCount)} · ${r.distanceKm} km · about ${r.etaMinutes} min")
                            r.discountText?.let { DiscountTag(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(index: Int, o: SearchOption, selected: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .heightIn(min = 64.dp)
            .semantics {
                contentDescription = "Result ${index + 1}: ${o.itemName} from ${o.restaurantName}, ${o.price} rupees, " +
                    "rated ${o.rating}, about ${o.etaMinutes} minutes" + (if (selected) ", selected" else "")
            },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(o.itemName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("${o.restaurantName} · ${ratingText(o.rating, o.ratingCount)}")
                Text("${rupees(o.price)} · about ${o.etaMinutes} min · ${o.distanceKm} km")
                o.discountText?.let { DiscountTag(it) }
            }
            if (selected) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Discount label: icon + text, not colour alone. */
@Composable
fun DiscountTag(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(Icons.Filled.LocalOffer, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(start = 4.dp))
    }
}

// ============================ Menu (main ordering screen) ============================

@Composable
fun MenuScreen(vm: AppViewModel) {
    val restaurant = vm.restaurant ?: return
    val scope = rememberCoroutineScope()
    val fly = rememberFlyToCartState(scope)
    var origin by remember { mutableStateOf(Offset.Zero) }
    val cartCount = vm.cart.sumOf { it.quantity }

    LaunchedEffect(fly) {
        vm.added.collect { e -> fly.launch(e.itemId, "+${e.count}", e.fromVoice, vm.reduceMotion) }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Scaffold(
            topBar = {
                AppTopBar(title = restaurant.name, onBack = vm::back) {
                    IconButton(onClick = { vm.go(Screen.Settings) }) { Icon(Icons.Filled.Settings, "Settings") }
                    BadgedBox(
                        badge = { if (cartCount > 0) Badge { Text("$cartCount") } },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .graphicsLayer {
                                scaleX = fly.cartScale.value
                                scaleY = fly.cartScale.value
                            }
                            .onGloballyPositioned { fly.cartAnchor = it.boundsInRoot().center },
                    ) {
                        IconButton(
                            onClick = vm::openReview,
                            modifier = Modifier.semantics { contentDescription = "Cart, $cartCount items. Review order" },
                        ) { Icon(Icons.Filled.ShoppingCart, contentDescription = null) }
                    }
                }
            },
            bottomBar = { AssistantPanel(vm, fly) },
        ) { pad ->
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.padding(pad),
            ) {
                item { ErrorBanner(vm.error, onDismiss = vm::clearError) }
                if (vm.studyEnabled) item { StudyBar(vm) }
                item {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("${restaurant.cuisine} · ${restaurant.area}", style = MaterialTheme.typography.bodyMedium)
                        Text("${ratingText(restaurant.rating, restaurant.ratingCount)} · delivery ${rupees(restaurant.deliveryFee)}")
                        restaurant.discounts.forEach { DiscountTag(it) }
                    }
                }

                if (vm.cart.isNotEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Your cart", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() })
                                vm.cart.forEach { line ->
                                    CartLineRow(line, { vm.decrement(line) }, { vm.increment(line) }, { vm.removeLine(line) })
                                }
                                TotalsBlock(vm.totals)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    OutlinedButton(onClick = vm::readCartAloud, modifier = Modifier.heightIn(min = 48.dp)) { Text("Read cart") }
                                    Button(onClick = vm::openReview, modifier = Modifier.heightIn(min = 48.dp)) { Text("Checkout") }
                                }
                            }
                        }
                    }
                }

                restaurant.items.groupBy { it.category }.forEach { (category, catItems) ->
                    item(key = "cat-$category") {
                        Text(
                            category,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                        )
                    }
                    items(catItems, key = { it.id }) { item ->
                        val isSelected = vm.selectedOption?.itemId == item.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .then(if (isSelected) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier)
                                .padding(vertical = 2.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (isSelected) "${item.name} (selected)" else item.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    if (item.available) rupees(item.price) else "${rupees(item.price)} · Not available",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (item.available) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                )
                            }
                            val inCart = vm.cart.firstOrNull { it.itemId == item.id }?.quantity ?: 0
                            if (inCart > 0) Text("×$inCart in cart", modifier = Modifier.padding(end = 8.dp))
                            FilledTonalIconButton(
                                onClick = { vm.addItem(item) },
                                enabled = item.available,
                                modifier = Modifier
                                    .size(48.dp)
                                    .onGloballyPositioned { fly.itemAnchors[item.id] = it.boundsInRoot().center },
                            ) { Icon(Icons.Filled.Add, contentDescription = "Add ${item.name}") }
                        }
                        HorizontalDivider()
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
        FlyToCartOverlay(fly, origin, MaterialTheme.colorScheme.primary, Modifier.fillMaxSize())
    }
}

@Composable
private fun StudyBar(vm: AppViewModel) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Study: participant ${vm.participantId}, ${vm.studyCondition} condition", fontWeight = FontWeight.Bold)
            val task = vm.studyTask
            if (task == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("T1", "T2", "T3", "T4").forEach { id ->
                        OutlinedButton(onClick = { vm.startTask(id) }) { Text("Start $id") }
                    }
                }
            } else {
                Text("Task ${task.taskId} running")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.endTask(true) }) { Text("Completed") }
                    OutlinedButton(onClick = { vm.endTask(false) }) { Text("Gave up") }
                }
            }
        }
    }
}

// ============================ Review and confirm ============================

@Composable
fun ReviewScreen(vm: AppViewModel) {
    val restaurant = vm.restaurant ?: return
    var confirmCancel by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { AppTopBar(title = "Review your order", onBack = vm::back) },
        bottomBar = { AssistantPanel(vm, null) },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            ErrorBanner(vm.error, onDismiss = vm::clearError)
            Text(restaurant.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (vm.cart.isEmpty()) {
                Text("Your cart is empty.", modifier = Modifier.padding(vertical = 16.dp))
                OutlinedButton(onClick = vm::back) { Text("Back to menu") }
                return@Column
            }
            vm.cart.forEach { line ->
                CartLineRow(line, { vm.decrement(line) }, { vm.increment(line) }, { vm.removeLine(line) })
            }
            TotalsBlock(vm.totals)
            Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Home, contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text("Deliver to", fontWeight = FontWeight.Bold)
                        Text(vm.deliveryAddressText())
                    }
                    TextButton(onClick = { vm.go(Screen.Settings) }) { Text("Change") }
                }
            }
            Text(
                "Nothing is ordered until you confirm. You can also say “confirm” or “cancel”.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Button(
                onClick = vm::confirmOrder,
                enabled = !vm.loading,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null)
                Text("Confirm order · ${rupees(vm.totals.total)}", modifier = Modifier.padding(start = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = vm::readCartAloud, modifier = Modifier.heightIn(min = 48.dp)) { Text("Read aloud") }
                OutlinedButton(onClick = vm::back, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edit") }
                OutlinedButton(onClick = { confirmCancel = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        }
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Cancel this order?") },
            text = { Text("Your cart will be kept so you can come back to it.") },
            confirmButton = { TextButton(onClick = { confirmCancel = false; vm.cancelReview() }) { Text("Yes, cancel") } },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Keep reviewing") } },
        )
    }
}

@Composable
fun ConfirmedScreen(vm: AppViewModel) {
    val order = vm.lastOrder
    Scaffold(topBar = { AppTopBar(title = "Order placed", onBack = null) }) { pad ->
        Column(
            Modifier.padding(pad).padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(96.dp))
            Text("Your order is placed", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
            Text("This is a simulated order. Nothing will be delivered or charged.", modifier = Modifier.padding(top = 4.dp))
            if (order != null) {
                Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(order.restaurantName, fontWeight = FontWeight.Bold)
                        order.lines.forEach { Text("${it.quantity} × ${it.name} — ${rupees(it.lineTotal)}") }
                        if (order.discount > 0) Text("Discount − ${rupees(order.discount)}")
                        Text("Total ${rupees(order.total)}", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        order.addressText?.let { Text("Deliver to $it") }
                        Text("Estimated delivery: about ${order.etaMinutes} minutes")
                    }
                }
            }
            Button(onClick = { vm.go(Screen.Restaurants) }, modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp)) {
                Text("Back to restaurants")
            }
            OutlinedButton(onClick = { vm.go(Screen.Orders) }, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                Text("Past orders")
            }
        }
    }
}

// ============================ Past orders ============================

@Composable
fun OrdersScreen(vm: AppViewModel) {
    var askDelete by remember { mutableStateOf(false) }
    Scaffold(topBar = { AppTopBar(title = "Past orders", onBack = vm::back) }) { pad ->
        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.padding(pad)) {
            item {
                ErrorBanner(vm.error, onDismiss = vm::clearError, onRetry = vm::refreshOrders)
                if (vm.orders.isEmpty() && !vm.loading) Text("No saved orders.")
            }
            items(vm.orders, key = { it.id }) { o ->
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(o.restaurantName, fontWeight = FontWeight.Bold)
                        Text(o.createdAt.take(16).replace('T', ' '), style = MaterialTheme.typography.bodySmall)
                        o.lines.forEach { Text("${it.quantity} × ${it.name}") }
                        Text("Total ${rupees(o.total)} · ordered by ${o.inputMode}")
                        o.addressText?.let { Text("To $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (vm.orders.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { askDelete = true }, modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp)) {
                        Text("Delete my order history")
                    }
                }
            }
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Delete all saved orders?") },
            text = { Text("This removes your order history from the server. It cannot be undone.") },
            confirmButton = { TextButton(onClick = { askDelete = false; vm.deleteHistory() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Keep") } },
        )
    }
}

// ============================ Settings ============================

private val LANGUAGES = listOf(
    "en-IN" to "English / Roman Urdu (recommended)",
    "en-PK" to "English (Pakistan)",
    "en-US" to "English (US)",
    "ur-PK" to "Urdu script",
)

@Composable
fun SettingsScreen(vm: AppViewModel) {
    Scaffold(topBar = { AppTopBar(title = "Settings", onBack = vm::back) }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SectionTitle("Home delivery address")
            Text(
                vm.home?.let { "Saved: ${it.text}" } ?: "Not saved yet. Orders go to your current location until you save one.",
                style = MaterialTheme.typography.bodyMedium,
            )
            var details by remember { mutableStateOf("") }
            OutlinedTextField(
                value = details,
                onValueChange = { details = it },
                label = { Text("House / flat, street (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { vm.saveCurrentLocationAsHome(details) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Use my current location as home")
                }
                if (vm.home != null) OutlinedButton(onClick = vm::clearHome, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
            }
            Text(vm.locationNote, style = MaterialTheme.typography.bodySmall)

            SectionTitle("Feedback and display")
            SwitchRow("Speak replies aloud", vm.speakReplies, vm::updateSpeakReplies)
            SwitchRow("Hands-free: keep listening after each reply", vm.handsFree, vm::updateHandsFree)
            SwitchRow("Reduce motion", vm.reduceMotion, vm::updateReduceMotion)
            SwitchRow("Larger text", vm.largeText, vm::updateLargeText)
            Text("Speech rate: ${"%.1f".format(vm.speechRate)}x")
            Slider(
                value = vm.speechRate,
                onValueChange = vm::updateSpeechRate,
                valueRange = 0.6f..1.6f,
                steps = 9,
                modifier = Modifier.semantics { contentDescription = "Speech rate" },
            )

            SectionTitle("Speech recognition language")
            LANGUAGES.forEach { (tag, label) ->
                FilterChip(
                    selected = vm.recognitionLanguage == tag,
                    onClick = { vm.updateRecognitionLanguage(tag) },
                    label = { Text(label) },
                    modifier = Modifier.padding(vertical = 2.dp).heightIn(min = 48.dp),
                )
            }

            SectionTitle("Privacy")
            Text(
                "The microphone is used only after you press it. Audio is not stored. Recognized text is sent to " +
                    "the server and a language model provider to understand your order.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = vm::revokeMicConsent, modifier = Modifier.padding(top = 6.dp).heightIn(min = 48.dp)) {
                Text("Ask for voice consent again")
            }
            OutlinedButton(onClick = { vm.go(Screen.Orders) }, modifier = Modifier.padding(top = 6.dp).heightIn(min = 48.dp)) {
                Text("View or delete order history")
            }

            SectionTitle("Usability study")
            Text(
                "Enter an anonymous participant code (e.g. P01) to show task buttons and log time, taps and corrections. " +
                    "Leave empty for normal use.",
                style = MaterialTheme.typography.bodyMedium,
            )
            var pid by remember { mutableStateOf(vm.participantId) }
            OutlinedTextField(
                value = pid,
                onValueChange = { pid = it; vm.updateParticipant(it) },
                label = { Text("Participant code") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf("voice", "touch").forEach { c ->
                    FilterChip(selected = vm.studyCondition == c, onClick = { vm.updateCondition(c) }, label = { Text("$c condition") })
                }
            }

            SectionTitle("Voice agent in other apps")
            val ctx = androidx.compose.ui.platform.LocalContext.current
            fun agentEnabled(): Boolean {
                val enabled = android.provider.Settings.Secure.getString(
                    ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ).orEmpty()
                return com.hci.voicefood.agent.AgentService.instance != null ||
                    (enabled.contains("${ctx.packageName}/") && enabled.contains("AgentService"))
            }
            var agentOn by remember { mutableStateOf(agentEnabled()) }
            // Re-check every 2 seconds so the screen updates after you come back from Android's settings.
            LaunchedEffect(Unit) {
                while (true) { kotlinx.coroutines.delay(2000); agentOn = agentEnabled() }
            }
            Text(
                if (agentOn) "The agent is on. A red mic bubble floats over every app. Tap it and say, for example: " +
                    "\"Foodpanda se sasta zinger burger cart mein daalo\". Tap it again to stop."
                else "Turn on the agent to order by voice inside Foodpanda and other apps. It reads the screen and taps " +
                    "for you, step by step. It never presses pay or place order, and never types passwords or codes.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!agentOn) {
                Text(
                    "Open the settings below, tap Downloaded apps (or Installed apps), then Voice Food agent, and turn it on. " +
                        "If the switch is greyed out: open App info for Voice Food Assistant, tap the three dots at the top, " +
                        "choose Allow restricted settings, then try again.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(
                    onClick = {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(if (agentOn) "Agent settings" else "Turn on agent") }
                if (agentOn) {
                    OutlinedButton(
                        onClick = { com.hci.voicefood.agent.AgentService.instance?.resetBubble() },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Show bubble") }
                }
                OutlinedButton(
                    onClick = {
                        ctx.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:${ctx.packageName}"),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("App info") }
            }

            SectionTitle("Server")
            Text(
                "Address of the backend on your PC, for example 192.168.1.5:3000. The phone and PC must be on the same Wi-Fi.",
                style = MaterialTheme.typography.bodyMedium,
            )
            var server by remember { mutableStateOf(vm.serverUrl) }
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { Text("Server address") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { vm.updateServerUrl(server); server = vm.serverUrl }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Save and connect")
                }
                OutlinedButton(
                    onClick = { vm.findServerNow() },
                    enabled = !vm.searchingServer,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (vm.searchingServer) "Searching..." else "Find server")
                }
            }
            LaunchedEffect(vm.serverUrl) { server = vm.serverUrl }

            SectionTitle("About")
            Text("Backend: ${vm.serverUrl}", style = MaterialTheme.typography.bodySmall)
            Text(
                "Academic prototype for an HCI course at NUST SEECS. Not affiliated with any food delivery company.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
