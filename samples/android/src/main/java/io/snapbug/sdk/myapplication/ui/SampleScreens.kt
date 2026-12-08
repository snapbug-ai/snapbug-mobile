package io.snapbug.sdk.myapplication.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.widget.Toast
import coil3.compose.AsyncImage

// ── Data ─────────────────────────────────────────────────────────────

private data class Product(val id: Int, val name: String, val price: String, val imageId: Int, val description: String)
private data class Review(val id: Int, val author: String, val rating: Int, val text: String)

private val sampleProducts = listOf(
    Product(1, "Wireless Headphones", "$79.99", 10, "Premium noise-cancelling wireless headphones with 30h battery life. Deep bass and crystal-clear highs."),
    Product(2, "Smart Watch", "$199.99", 20, "Track your fitness, receive notifications, and monitor your health with this sleek smartwatch."),
    Product(3, "Portable Speaker", "$49.99", 30, "Waterproof Bluetooth speaker with 360-degree sound. Perfect for outdoor adventures."),
    Product(4, "USB-C Hub", "$34.99", 40, "7-in-1 USB-C hub with HDMI, USB 3.0, SD card reader, and 100W power delivery."),
    Product(5, "Mechanical Keyboard", "$129.99", 50, "RGB mechanical keyboard with hot-swappable switches and aluminum frame."),
    Product(6, "Webcam 4K", "$89.99", 60, "Ultra HD webcam with auto-focus, noise-cancelling mic, and privacy shutter."),
    Product(7, "Phone Stand", "$19.99", 70, "Adjustable aluminum phone/tablet stand. Foldable and portable."),
    Product(8, "Power Bank", "$39.99", 80, "20000mAh power bank with fast charging. Charges 3 devices simultaneously."),
)

private fun reviewsFor(productId: Int): List<Review> = listOf(
    Review(1, "Alice", 5, "Absolutely love it! Best purchase this year. The quality is outstanding."),
    Review(2, "Bob", 4, "Good product, fast shipping. Minor issue with packaging but the item itself is perfect."),
    Review(3, "Charlie", 3, "Decent for the price. Works as described but nothing extraordinary."),
    Review(4, "Diana", 5, "Exceeded my expectations! Would recommend to everyone."),
    Review(5, "Eve", 2, "Had some issues with connectivity. Customer support was helpful though."),
    Review(6, "Frank", 4, "Solid build quality. Using it daily without any problems."),
)

// ── Product List ─────────────────────────────────────────────────────

@Composable
fun ProductListScreen(
    modifier: Modifier = Modifier,
    onProductClick: (Int) -> Unit,
    onSettingsClick: () -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Products", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = onSettingsClick) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Settings",
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            items(sampleProducts, key = { it.id }) { product ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onProductClick(product.id) },
                    shape = RoundedCornerShape(12.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = "https://picsum.photos/id/${product.imageId}/200/200",
                            contentDescription = null,
                            modifier = Modifier.size(80.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.size(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(product.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(product.price, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

// ── Product Detail ───────────────────────────────────────────────────

@Composable
fun ProductDetailScreen(
    modifier: Modifier = Modifier,
    productId: Int,
    onReviewsClick: () -> Unit,
    onBack: () -> Unit,
) {
    val product = sampleProducts.find { it.id == productId } ?: return
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(product.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        AsyncImage(
            model = "https://picsum.photos/id/${product.imageId}/800/400",
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        )

        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(product.price, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text(product.description, style = MaterialTheme.typography.bodyLarge)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    logAnalytics("add_to_cart", "product_id" to "$productId", "product" to product.name, "price" to product.price)
                    Toast.makeText(context, "${product.name} added to cart", Toast.LENGTH_SHORT).show()
                }) { Text("Add to Cart") }
                OutlinedButton(onClick = { logAnalytics("buy_now", "product_id" to "$productId", "product" to product.name, "price" to product.price) }) { Text("Buy Now") }
            }

            Button(onClick = onReviewsClick, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Reviews (${reviewsFor(productId).size})")
            }
        }
    }
}

// ── Review List ──────────────────────────────────────────────────────

@Composable
fun ReviewListScreen(
    modifier: Modifier = Modifier,
    productId: Int,
    onReviewClick: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val reviews = reviewsFor(productId)
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Reviews", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            items(reviews, key = { it.id }) { review ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onReviewClick(review.id) },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(review.author, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            repeat(review.rating) {
                                Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(review.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                }
            }
        }
    }
}

// ── Review Detail ────────────────────────────────────────────────────

@Composable
fun ReviewDetailScreen(
    modifier: Modifier = Modifier,
    productId: Int,
    reviewId: Int,
    onBack: () -> Unit,
) {
    val review = reviewsFor(productId).find { it.id == reviewId } ?: return
    val product = sampleProducts.find { it.id == productId }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Review by ${review.author}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (product != null) {
                Text("Product: ${product.name}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.secondary)
            }
            Row {
                repeat(5) { i ->
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (i < review.rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            Text(review.text, style = MaterialTheme.typography.bodyLarge)

            Spacer(Modifier.height(16.dp))
            Text("Was this review helpful?", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { logAnalytics("review_helpful", "review_id" to "$reviewId", "helpful" to "yes") }) { Text("Yes") }
                OutlinedButton(onClick = { logAnalytics("review_helpful", "review_id" to "$reviewId", "helpful" to "no") }) { Text("No") }
                TextButton(onClick = { logAnalytics("review_report", "review_id" to "$reviewId") }) { Text("Report") }
            }
        }
    }
}

// ── Settings ─────────────────────────────────────────────────────────

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onAboutClick: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            var notifications by remember { mutableStateOf(true) }
            var darkMode by remember { mutableStateOf(false) }
            var analytics by remember { mutableStateOf(true) }

            SettingsToggle("Push Notifications", notifications) { notifications = it; logAnalytics("setting_changed", "setting" to "notifications", "value" to "$it") }
            SettingsToggle("Dark Mode", darkMode) { darkMode = it; logAnalytics("setting_changed", "setting" to "dark_mode", "value" to "$it") }
            SettingsToggle("Analytics", analytics) { analytics = it; logAnalytics("setting_changed", "setting" to "analytics", "value" to "$it") }

            Spacer(Modifier.height(16.dp))
            Button(onClick = { logAnalytics("button_tap", "button" to "clear_cache") }, modifier = Modifier.fillMaxWidth()) { Text("Clear Cache") }
            OutlinedButton(onClick = { logAnalytics("button_tap", "button" to "export_data") }, modifier = Modifier.fillMaxWidth()) { Text("Export Data") }
            OutlinedButton(onClick = onAboutClick, modifier = Modifier.fillMaxWidth()) { Text("About") }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { logAnalytics("button_tap", "button" to "log_out") }, modifier = Modifier.fillMaxWidth()) {
                Text("Log Out", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SettingsToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// ── About ────────────────────────────────────────────────────────────

@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("About", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Text("Snapbug Sample", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Version 1.0.0", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Text("A sample app to demonstrate Snapbug SDK capabilities.", style = MaterialTheme.typography.bodyMedium)
            Text("Built with Jetpack Compose", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = { logAnalytics("button_tap", "button" to "privacy_policy") }) { Text("Privacy Policy") }
            OutlinedButton(onClick = { logAnalytics("button_tap", "button" to "terms_of_service") }) { Text("Terms of Service") }
            OutlinedButton(onClick = { logAnalytics("button_tap", "button" to "open_source_licenses") }) { Text("Open Source Licenses") }
        }
    }
}
