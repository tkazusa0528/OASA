package com.oas.ghio.ui.oas

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import com.oas.ghio.proot.RuntimeConnection
import com.oas.ghio.ui.ksu.AppIcon
import com.oas.ghio.ui.ksu.AppPageScaffold

/**
 * 应用内嵌完整版 OASX 网页控制台（`/gui/`）：免跳外部浏览器直接操作完整任务参数、导入导出与自定义编排。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OasWebGuiScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val targetUrl = remember { "${RuntimeConnection.endpoint.httpBase}/gui/" }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }

    BackHandler(enabled = canGoBack) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    AppPageScaffold(
        title = "OASX 完整控制台",
        onBack = onBack,
        modifier = modifier,
        collapsible = false,
        actions = {
            IconButton(
                onClick = {
                    webViewRef?.apply {
                        clearCache(true)
                        reload()
                    }
                },
            ) {
                AppIcon(Icons.Outlined.Refresh, contentDescription = "刷新")
            }
            IconButton(onClick = { uriHandler.openUri(targetUrl) }) {
                AppIcon(Icons.Outlined.OpenInBrowser, contentDescription = "浏览器打开")
            }
        },
    ) { insets ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .imePadding(),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            // 默认保留 Chromium HTTP 与 V8 字节码缓存；由后端 ETag + 版本签名控制失效，避免每次冷启动重编译 4MB JS。
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        if (consumeWebBundleChanged(ctx)) {
                            clearCache(true)
                        }
                        webViewClient = object : WebViewClient() {
                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                canGoBack = view?.canGoBack() == true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewRef = this
                        loadUrl(targetUrl)
                    }
                },
            )
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }
        }
    }
}

private const val WEB_GUI_PREFS = "oas_web_gui"
private const val KEY_WEB_BUNDLE_SIGNATURE = "bundle_signature"

/**
 * 检查容器内 `/gui/version.json`（及更新标记）是否发生变化；仅在网页控制台刚更新过时返回 true 触发清缓存。
 */
private fun consumeWebBundleChanged(context: Context): Boolean {
    val webRoot = File(File(context.filesDir, "rootfs"), "opt/oas/module/server/web")
    val versionFile = File(webRoot, "gui/version.json")
    val markerFile = File(webRoot, "gui-update-marker.json")
    val signature = buildString {
        if (versionFile.isFile) {
            append(versionFile.lastModified()).append(':').append(versionFile.length())
        }
        append('|')
        if (markerFile.isFile) {
            append(markerFile.lastModified()).append(':').append(markerFile.length())
        }
    }
    if (signature == "|") return false
    val prefs = context.getSharedPreferences(WEB_GUI_PREFS, Context.MODE_PRIVATE)
    val previous = prefs.getString(KEY_WEB_BUNDLE_SIGNATURE, null)
    if (previous == signature) return false
    prefs.edit().putString(KEY_WEB_BUNDLE_SIGNATURE, signature).apply()
    return previous != null
}
