package io.snapbug.sdk.myapplication.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.plugins.analytics.analytics
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.analyticsProperty

sealed interface SampleRoute {
    data object ProductList : SampleRoute
    data class ProductDetail(val productId: Int) : SampleRoute
    data class ReviewList(val productId: Int) : SampleRoute
    data class ReviewDetail(val productId: Int, val reviewId: Int) : SampleRoute
    data object Settings : SampleRoute
    data object About : SampleRoute
}

@Composable
fun SampleNavHost(
    modifier: Modifier = Modifier,
    onScreenChanged: (String) -> Unit = {},
) {
    var route: SampleRoute by remember { mutableStateOf(SampleRoute.ProductList) }

    val navigate: (SampleRoute) -> Unit = { newRoute ->
        route = newRoute
        val name = newRoute.screenName()
        onScreenChanged(name)
        logAnalytics("screen_view", "screen" to name)
    }

    val goBack: () -> Unit = {
        val from = route.screenName()
        route = when (val r = route) {
            is SampleRoute.ReviewDetail -> SampleRoute.ReviewList(r.productId)
            is SampleRoute.ReviewList -> SampleRoute.ProductDetail(r.productId)
            is SampleRoute.ProductDetail -> SampleRoute.ProductList
            is SampleRoute.About -> SampleRoute.Settings
            is SampleRoute.Settings -> SampleRoute.ProductList
            else -> SampleRoute.ProductList
        }
        val to = route.screenName()
        onScreenChanged(to)
        logAnalytics("navigate_back", "from" to from, "to" to to)
    }

    when (val r = route) {
        is SampleRoute.ProductList -> ProductListScreen(
            modifier = modifier,
            onProductClick = { navigate(SampleRoute.ProductDetail(it)) },
            onSettingsClick = { navigate(SampleRoute.Settings) },
        )
        is SampleRoute.ProductDetail -> ProductDetailScreen(
            modifier = modifier,
            productId = r.productId,
            onReviewsClick = { navigate(SampleRoute.ReviewList(r.productId)) },
            onBack = goBack,
        )
        is SampleRoute.ReviewList -> ReviewListScreen(
            modifier = modifier,
            productId = r.productId,
            onReviewClick = { navigate(SampleRoute.ReviewDetail(r.productId, it)) },
            onBack = goBack,
        )
        is SampleRoute.ReviewDetail -> ReviewDetailScreen(
            modifier = modifier,
            productId = r.productId,
            reviewId = r.reviewId,
            onBack = goBack,
        )
        is SampleRoute.Settings -> SettingsScreen(
            modifier = modifier,
            onAboutClick = { navigate(SampleRoute.About) },
            onBack = goBack,
        )
        is SampleRoute.About -> AboutScreen(
            modifier = modifier,
            onBack = goBack,
        )
    }
}

private fun SampleRoute.screenName(): String = when (this) {
    is SampleRoute.ProductList -> "ProductList"
    is SampleRoute.ProductDetail -> "ProductDetail"
    is SampleRoute.ReviewList -> "ReviewList"
    is SampleRoute.ReviewDetail -> "ReviewDetail"
    is SampleRoute.Settings -> "Settings"
    is SampleRoute.About -> "About"
}

internal fun logAnalytics(eventName: String, vararg props: Pair<String, String>) {
    Snapbug.analytics("firebase").logEvents(
        AnalyticsEvent(
            eventName = eventName,
            properties = props.map { (k, v) -> k analyticsProperty v },
        ),
    )
}
