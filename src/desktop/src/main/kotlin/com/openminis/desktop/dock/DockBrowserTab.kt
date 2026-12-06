package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.MinisApp
import com.openminis.app.browser.BrowserHistoryStore
import com.openminis.app.browser.BrowserTabPool
import com.openminis.app.ui.browser.BrowserWebView
import com.openminis.app.ui.preview.WebPreviewDockContent
import com.openminis.desktop.web.CefRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * 浏览器 tab: the *same* browser the agent drives.
 *
 * `CefTabs`/`CefBrowserSurface` already bind one Chromium browser to every
 * [BrowserTabPool.Tab], so mounting the dock here does not create a second
 * browser: `browser_use` actions and the user look at the same page, and the
 * page survives closing the dock. When the chat's browser sheet (now a dock
 * request) hands over its pool, the dock shows that pool; opened from the tab
 * strip it falls back to the app-wide pool used by shell-invoked
 * `minis-browser-use`.
 *
 * A web preview request (`WebPreviewBottomSheet`, `WebPreviewFullscreenScreen`)
 * takes the whole tab: it is a page too, and hosting it here is what removes the
 * last full-screen takeover from the chat.
 */
@Composable
fun DockBrowserTab() {
    val target by DockController.browserTarget.collectAsState()
    val preview by DockController.previewTarget.collectAsState()

    preview?.let { active ->
        // A preview request owns the tab *while it is valid*: its holder may have
        // been destroyed by its owner (the chat closed the page), and mounting a
        // dead holder left a blank pane with no controls at all (v0.8.5).
        if (active.holder.isDead || active.holder.currentUrl.isNullOrBlank()) {
            ClosedPreview(
                title = active.title,
                onBack = { DockController.closePreview() },
            )
        } else {
            WebPreviewDockContent(
                holder = active.holder,
                fallbackTitle = active.title,
                onClose = { DockController.closePreview() },
            )
        }
        return
    }

    // v0.8.5: this used to be `remember { … }`, which pinned a null for the whole
    // session when the lazy pool threw or the subsystems were not up yet — the
    // browser tab then said "还没有可用的标签池" until the app restarted. It is now
    // re-evaluated whenever Chromium's phase changes, and retried while it is
    // still starting.
    val phase by CefRuntime.phase.collectAsState()
    val fallbackPool by produceState<BrowserTabPool?>(initialValue = null, phase) {
        var attempts = 0
        while (value == null && attempts < 20) {
            if (phase is CefRuntime.Phase.Failed) break
            value = withContext(Dispatchers.IO) {
                runCatching { MinisApp.sharedBrowserTabPool }.getOrNull()
            }
            if (value == null) {
                attempts++
                delay(500)
            }
        }
    }
    val pool: BrowserTabPool? = target?.pool ?: fallbackPool
    if (pool == null) {
        DockEmpty(
            when (phase) {
                is CefRuntime.Phase.Failed -> "浏览器引擎未能启动：${(phase as CefRuntime.Phase.Failed).reason}"
                is CefRuntime.Phase.Ready -> "标签池还在创建，稍等一下…"
                else -> "浏览器还没有可用的标签池（Chromium 启动中）。"
            },
        )
        return
    }

    val tabs by pool.tabs.collectAsState()
    val selectedId by pool.selectedTabId.collectAsState()
    val tab = tabs.firstOrNull { it.id == selectedId } ?: tabs.lastOrNull()
    // Placeholders so every collectAsState() below is called unconditionally.
    val emptyUrl = remember { MutableStateFlow("") }
    val falseFlow = remember { MutableStateFlow(false) }
    val currentUrl by (tab?.manager?.currentURL ?: emptyUrl).collectAsState()
    val pageTitle by (tab?.manager?.pageTitle ?: emptyUrl).collectAsState()
    val isLoading by (tab?.manager?.isLoading ?: falseFlow).collectAsState()
    val canGoBack by (tab?.manager?.canGoBack ?: falseFlow).collectAsState()
    val canGoForward by (tab?.manager?.canGoForward ?: falseFlow).collectAsState()

    // A request either names a URL to open or just wants the browser up.
    LaunchedEffect(target?.seq, pool) {
        val wanted = target?.url
        if (!wanted.isNullOrBlank()) {
            pool.selectOrCreateTabForURL(wanted)?.let { pool.selectTab(it.id) }
            // Applied once: re-entering the tab must not reload the request's URL.
            DockController.consumeBrowserUrl()
        } else {
            pool.ensureTabForUI()
        }
    }

    var address by remember(tab?.id, currentUrl) { mutableStateOf(currentUrl) }
    val panel = target?.panel ?: BrowserPanel.NONE

    Column(Modifier.fillMaxSize()) {
        BrowserToolbar(
            address = address,
            onAddressChange = { address = it },
            onSubmit = {
                val url = normalizeInput(address)
                if (url.isNotBlank()) {
                    val target2 = pool.selectOrCreateTabForURL(url)
                    if (target2 != null) {
                        pool.selectTab(target2.id)
                        target2.manager.loadURL(url)
                    }
                }
            },
            title = pageTitle,
            isLoading = isLoading,
            canGoBack = canGoBack,
            canGoForward = canGoForward,
            onBack = { tab?.manager?.goBack() },
            onForward = { tab?.manager?.goForward() },
            onReload = { tab?.manager?.reload() },
            onExternal = { currentUrl.takeIf { it.isNotBlank() }?.let { CefRuntime.openExternally(it) } },
            onPanel = { panelWanted ->
                DockController.openBrowser(
                    pool = pool,
                    panel = if (panel == panelWanted) BrowserPanel.NONE else panelWanted,
                    historyStore = target?.historyStore,
                    onNavigate = target?.onNavigate,
                    onClose = target?.onClose,
                )
            },
        )
        BrowserTabStrip(
            pool = pool,
            tabs = tabs,
            selectedId = selectedId,
        )
        HorizontalDivider()
        when (panel) {
            BrowserPanel.NONE -> Box(Modifier.fillMaxWidth().weight(1f)) {
                if (tab != null) {
                    BrowserWebView(webView = tab.manager.webView, modifier = Modifier.fillMaxSize())
                } else {
                    DockEmpty("没有打开的标签页，输入网址开始。")
                }
            }
            BrowserPanel.DOWNLOADS -> DownloadsPanel(pool, Modifier.fillMaxWidth().weight(1f))
            BrowserPanel.HISTORY -> HistoryPanel(pool, target, Modifier.fillMaxWidth().weight(1f))
            BrowserPanel.SETTINGS -> SettingsPanel(pool, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/**
 * The preview request's holder is gone (the chat closed the page, or its owner
 * dropped it): say so instead of mounting nothing.
 */
@Composable
private fun ClosedPreview(title: String, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("此页面已关闭", style = MaterialTheme.typography.titleSmall)
        if (title.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onBack) { Text("返回网页") }
    }
}

@Composable
private fun BrowserToolbar(
    address: String,
    onAddressChange: (String) -> Unit,
    onSubmit: () -> Unit,
    title: String,
    isLoading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onExternal: () -> Unit,
    onPanel: (BrowserPanel) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = canGoBack, modifier = Modifier.size(30.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "后退", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onForward, enabled = canGoForward, modifier = Modifier.size(30.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "前进", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onReload, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", modifier = Modifier.size(16.dp))
            }
            if (isLoading) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(4.dp))
            }
            OutlinedTextField(
                value = address,
                onValueChange = onAddressChange,
                modifier = Modifier.weight(1f).onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                placeholder = { Text("输入网址或搜索", style = MaterialTheme.typography.bodySmall) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSubmit() }),
            )
            IconButton(onClick = onExternal, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.OpenInBrowser, contentDescription = "在系统浏览器中打开", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { onPanel(BrowserPanel.DOWNLOADS) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.Download, contentDescription = "下载", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { onPanel(BrowserPanel.HISTORY) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.History, contentDescription = "历史", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { onPanel(BrowserPanel.SETTINGS) }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.Settings, contentDescription = "浏览器设置", modifier = Modifier.size(16.dp))
            }
        }
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 34.dp),
            )
        }
    }
}

@Composable
private fun BrowserTabStrip(pool: BrowserTabPool, tabs: List<BrowserTabPool.Tab>, selectedId: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { tab ->
            // One composable per tab, and it *collects* the title (audit B item 8).
            // The strip used to read `tab.manager.pageTitle.value` inline: reading a
            // StateFlow's value inside composition does not subscribe to it, so a
            // page that renamed itself after the load event (SPA route change, PDF,
            // video, a redirect) left its tab showing "新标签页" or the old title
            // until something else forced a recomposition.
            BrowserTabChip(pool = pool, tab = tab, selected = tab.id == selectedId)
        }
        // A real new tab: `ensureTabForUI()` only *selects* the first existing
        // tab, so "+" did nothing visible (v0.8.5).
        IconButton(
            onClick = {
                pool.selectOrCreateTabForURL("about:blank")?.let { pool.selectTab(it.id) }
            },
            modifier = Modifier.size(26.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "新标签页", modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * One tab in the strip: collect its title/URL so a rename shows up live.
 * Placeholders (`emptyFlow`) are not needed here — a tab always has a manager.
 */
@Composable
private fun BrowserTabChip(
    pool: BrowserTabPool,
    tab: BrowserTabPool.Tab,
    selected: Boolean,
) {
    val pageTitle by tab.manager.pageTitle.collectAsState()
    val currentUrl by tab.manager.currentURL.collectAsState()
    val label = pageTitle.ifBlank { currentUrl.ifBlank { "新标签页" } }
    Row(
        modifier = Modifier
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                MaterialTheme.shapes.small,
            )
            .clickable { pool.selectTab(tab.id) }
            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = BrowserTabPool.middleTruncated(label),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
        IconButton(onClick = { pool.closeTab(tab.id) }, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭标签页", modifier = Modifier.size(12.dp))
        }
    }
}

@Composable
private fun PanelHeader(title: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onClose) { Text("返回网页") }
    }
    HorizontalDivider()
}

@Composable
private fun DownloadsPanel(pool: BrowserTabPool, modifier: Modifier) {
    val downloads by pool.downloads.collectAsState()
    Column(modifier) {
        PanelHeader("下载") { DockController.closePanel() }
        if (downloads.isEmpty()) {
            DockEmpty("还没有下载。浏览器下载会保存到 %LOCALAPPDATA%\\Minis\\downloads。")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(downloads) { entry ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(entry.fileName, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(
                            if (entry.done) "完成" else "${(entry.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                }
            }
            TextButton(onClick = { pool.clearDownloads() }, modifier = Modifier.padding(horizontal = 6.dp)) { Text("清空") }
        }
    }
}

@Composable
private fun HistoryPanel(pool: BrowserTabPool, target: BrowserTarget?, modifier: Modifier) {
    val store = remember { target?.historyStore ?: BrowserHistoryStore.shared() }
    var query by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }
    val entries = remember(revision, query, store) { store.search(query) }
    Column(modifier) {
        PanelHeader("历史") { DockController.closePanel() }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            textStyle = MaterialTheme.typography.bodySmall,
            placeholder = { Text("搜索历史", style = MaterialTheme.typography.bodySmall) },
        )
        if (entries.isEmpty()) {
            DockEmpty("没有记录。")
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(entries) { entry ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            val hook = target?.onNavigate
                            if (hook != null) {
                                hook(entry.url)
                            } else {
                                pool.selectOrCreateTabForURL(entry.url)?.let { pool.selectTab(it.id) }
                            }
                            DockController.closePanel()
                        }.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(entry.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            entry.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider()
                }
            }
            TextButton(onClick = { store.clear(); revision++ }, modifier = Modifier.padding(horizontal = 6.dp)) { Text("清空") }
        }
    }
}

@Composable
private fun SettingsPanel(pool: BrowserTabPool, modifier: Modifier) {
    val phase by CefRuntime.phase.collectAsState()
    val profile by pool.currentUserAgentProfile.collectAsState()
    Column(modifier) {
        PanelHeader("浏览器设置") { DockController.closePanel() }
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("引擎", style = MaterialTheme.typography.labelMedium)
            Text(
                text = when (val current = phase) {
                    is CefRuntime.Phase.Ready -> "Chromium ${current.version}"
                    is CefRuntime.Phase.Failed -> "Chromium 未能启动：${current.reason}"
                    is CefRuntime.Phase.Starting -> "Chromium 启动中：${current.message}"
                    else -> "Chromium 未初始化"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text("User agent", style = MaterialTheme.typography.labelMedium)
            Text(profile.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                "标签、下载、历史和 cookie 都由随包的 Chromium 承担；引擎参数仍在 设置 → 浏览器 里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DockEmpty(text: String) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "example.com" / "how tall is everest" → a URL the embedded browser can load. */
internal fun normalizeInput(raw: String): String {
    val input = raw.trim()
    if (input.isEmpty()) return ""
    val lower = input.lowercase()
    if (listOf("http://", "https://", "file://", "minis://", "about:", "data:", "chrome://").any { lower.startsWith(it) }) {
        return input
    }
    val looksLikeHost = !input.contains(' ') && (input.contains('.') || input.startsWith("localhost"))
    return if (looksLikeHost) "https://$input" else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(input, "UTF-8")
}
