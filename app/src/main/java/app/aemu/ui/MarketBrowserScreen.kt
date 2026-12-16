package app.aemu.ui

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.aemu.R
import app.aemu.core.AppLog
import app.aemu.core.SafeUrls
import app.aemu.market.MarketRom
import app.aemu.market.SourceforgeLinkParser
import app.aemu.market.SourceforgeSource

/** The page the market's browser entry opens: blissroms.org, loaded in the app. */
const val MARKET_BROWSER_URL = "https://blissroms.org/"

/**
 * The in-app browser: a WebView on [startUrl] whose sourceforge.net links never leave the market. A link to a
 * project, a folder or a file is read by [SourceforgeLinkParser] and handed to [onRom], which shows the market's
 * own card for it; every other web page simply loads here.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MarketBrowserScreen(startUrl: String, onClose: () -> Unit, onRom: (MarketRom) -> Unit) {
    val ctx = LocalContext.current
    // the WebView is built once: the callback it calls has to be the current one, not the first composition's
    val rom by rememberUpdatedState(onRom)
    var progress by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf(startUrl) }

    val webView = remember {
        WebView(ctx).apply {
            settings.apply {
                // the site is a script-driven page: without script and DOM storage it stays blank
                javaScriptEnabled = true
                domStorageEnabled = true
                // nothing local is ever reachable from a web page
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // a "_blank" link loads here, so its URL passes through shouldOverrideUrlLoading
                setSupportMultipleWindows(false)
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    handleLink(request.url?.toString().orEmpty()) { rom(it) }

                override fun onPageFinished(view: WebView, url: String?) {
                    title = view.title?.takeIf { it.isNotBlank() } ?: url ?: title
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
            }
            // a link the server answers with "attachment" never reaches shouldOverrideUrlLoading
            setDownloadListener { url, _, _, _, _ ->
                if (!handleLink(url) { rom(it) }) openBrowser(ctx, url)
            }
            loadUrl(startUrl)
        }
    }
    DisposableEffect(webView) {
        onDispose { webView.stopLoading(); webView.destroy() }
    }
    BackHandler { if (webView.canGoBack()) webView.goBack() else onClose() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                IconButton(onClick = { if (webView.canGoBack()) webView.goBack() else onClose() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { webView.reload() }) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.market_refresh))
                }
            }
            if (progress in 1..99) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            } else {
                // the bar keeps its height while hidden, so the page does not jump
                Spacer(Modifier.height(4.dp))
            }
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize().weight(1f))
        }
    }
}

/**
 * What the browser does with a link: true when the market took it over, false when the WebView may load it.
 * A sourceforge project, folder or file link becomes a market card; any other sourceforge page and every link
 * that is not a web page is dropped, so the browser never leaves for sourceforge.net.
 */
private fun handleLink(url: String, onRom: (MarketRom) -> Unit): Boolean {
    val safe = SafeUrls.valid(url)
    if (safe == null) {
        AppLog.i("Market", "browser dropped a non-web link: $url")
        return true
    }
    if (!SourceforgeLinkParser.isSourceforge(safe)) return false
    val link = SourceforgeLinkParser.parse(safe)
    if (link == null) {
        // a sourceforge page that is not a project file (the directory search, a user page): nothing to show
        AppLog.i("Market", "browser dropped a sourceforge page without a project: $url")
        return true
    }
    AppLog.i("Market", "browser intercepted ${link.slug}/${link.folder}/${link.fileName.orEmpty()}")
    onRom(SourceforgeSource.romOf(link))
    return true
}

/** The market entry that opens the browser page: a wide card above the ROM grid. */
@Composable
fun MarketBrowserEntry(onOpen: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp)) {
            Icon(Icons.Rounded.Language, stringResource(R.string.market_browser_open), Modifier.size(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.market_browser_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.market_browser_subtitle), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
