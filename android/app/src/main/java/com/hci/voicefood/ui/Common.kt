@file:OptIn(ExperimentalMaterial3Api::class)

package com.hci.voicefood.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hci.voicefood.data.CartLine
import com.hci.voicefood.data.Totals

fun rupees(n: Int) = "Rs $n"

/** "★ 4.3 (1240)": star plus number, so rating is not shown by colour alone. */
fun ratingText(rating: Double, count: Int) = "\u2605 %.1f (%d)".format(rating, count)

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}

@Composable
fun ErrorBanner(message: String?, onDismiss: () -> Unit, onRetry: (() -> Unit)? = null) {
    if (message == null) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Problem: $message", color = MaterialTheme.colorScheme.onErrorContainer)
            Row {
                if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry") }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

/** One cart line with 48 dp minus / plus / delete controls. */
@Composable
fun CartLineRow(line: CartLine, onMinus: () -> Unit, onPlus: () -> Unit, onDelete: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(line.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text("${rupees(line.unitPrice)} each", style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onMinus, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = "One less ${line.name}")
        }
        Text(
            "${line.quantity}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.widthIn(min = 28.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = onPlus, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "One more ${line.name}")
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove ${line.name} from cart")
        }
    }
}

@Composable
fun TotalsBlock(totals: Totals) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        TotalRow("Subtotal", totals.subtotal)
        if (totals.discount > 0) {
            TotalRow("Discount", -totals.discount)
            totals.discountText?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        TotalRow("Delivery", totals.deliveryFee)
        TotalRow("Total", totals.total, bold = true)
    }
}

@Composable
private fun TotalRow(label: String, amount: Int, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Spacer(Modifier.width(8.dp))
        Text(if (amount < 0) "− ${rupees(-amount)}" else rupees(amount), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
    Spacer(Modifier.height(2.dp))
}
