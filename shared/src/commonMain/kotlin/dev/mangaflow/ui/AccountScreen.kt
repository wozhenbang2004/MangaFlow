package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.AccountUiState
import dev.mangaflow.account.CloudHistoryEntry
import dev.mangaflow.account.CopyLoginRoute
import dev.mangaflow.account.CopyShelfMetadata
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.*
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.ChapterProgress
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.MotionButton as Button
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import dev.mangaflow.ui.motion.MotionIconButton as IconButton
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import dev.mangaflow.ui.platform.*

@Composable
fun AccountScreen(
    state: AccountUiState,
    repository: MangaRepository,
    onLoginWithPassword: (String, String, CopyLoginRoute) -> Unit,
    onBeginWebsiteLogin: () -> Long,
    onCancelWebsiteLogin: (Long) -> Unit,
    onWebsiteCredential: (Long, String) -> Unit,
    active: Boolean,
    onLogout: () -> Unit,
    onCancelLogin: () -> Unit,
    onRefresh: () -> Unit,
    onMoreFavorites: () -> Unit,
    onMoreHistory: () -> Unit,
    onOpen: (Manga) -> Unit,
    onContinue: (CloudHistoryEntry) -> Unit,
    onSetFavorite: (Manga, Boolean) -> Unit,
    onRetrySync: () -> Unit,
    backdrop: HazeState,
    navigation: @Composable () -> Unit,
    localFavorites: List<Manga>,
    localHistory: List<ReadingProgress>,
    chapterHistoryRevision: Long,
    readChapterProgress: suspend (String, String) -> ChapterProgress?,
    onAddToLibrary: (Manga) -> Unit,
    onContinueLocal: (ReadingProgress) -> Unit,
    onRefreshFavorites: () -> Unit,
    onRefreshHistory: () -> Unit,
    onSearch: (() -> Unit)? = null,
    favoriteAddedAt: (String) -> Long? = { null },
    onOpenSync: (() -> Unit)? = null,
    cloudMetadata: Map<String, CopyShelfMetadata> = emptyMap(),
    metadataLoading: Boolean = false,
    metadataError: String? = null,
    onRetryMetadata: (() -> Unit)? = null,
    onGoShelf: () -> Unit = {},
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val profile = state.profile
    val bottomInset = screenFitContentInsets().asPaddingValues().calculateBottomPadding()
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var showWebsiteLogin by remember { mutableStateOf(false) }
    var showDirectLogin by remember { mutableStateOf(false) }
    var loginRoute by remember { mutableStateOf(CopyLoginRoute.COPY_SETTINGS) }
    val clearSecrets = {
        password = ""
        showSecret = false
    }
    val clearInputs = {
        clearSecrets()
        keyboard?.hide()
        focus.clearFocus()
    }
    LaunchedEffect(state.busy) { if (!state.busy) submitting = false }
    LaunchedEffect(active, profile?.username) {
        if (!active || profile != null) {
            showWebsiteLogin = false
            showDirectLogin = false
            loginRoute = CopyLoginRoute.COPY_SETTINGS
            clearInputs()
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clearSecrets()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); clearSecrets() }
    }
    val busy = state.busy || submitting
    val submitPassword = {
        if (active && !state.busy && !submitting && username.isNotBlank() && password.isNotEmpty()) {
            val submittedUsername = username.trim()
            val submittedPassword = password
            val submittedRoute = loginRoute
            submitting = true
            clearInputs()
            onLoginWithPassword(submittedUsername, submittedPassword, submittedRoute)
        }
    }

    val websiteLoginVisible = desktop && active && profile == null && showWebsiteLogin
    val contentTopPadding = HeaderContentGap
    // Measure the actual, font-aware header and collection in one pass, without a one-frame inset jump.
    Layout(modifier = Modifier.fillMaxSize().background(colors.background.copy(alpha = .98f)), content = {
    CloudAccountHeader(
        state = state, backdrop = backdrop, navigation = navigation, active = active,
        refreshing = state.favoritesLoading,
        refreshError = state.favoritesError,
        onSearch = onSearch,
        onRefresh = if (profile == null) onRefresh else onRefreshFavorites,
        onRetrySync = onRetrySync,
        onLogout = { clearInputs(); onLogout() },
        modifier = Modifier.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top)),
        onOpenSync = onOpenSync,
    )
    CopyShelfArrival(profile?.username, active) {
    if (websiteLoginVisible) {
        Column(Modifier.fillMaxSize().mangaHazeSource(backdrop)
            .padding(start = 24.dp, end = 24.dp, top = contentTopPadding + 12.dp, bottom = 16.dp + bottomInset),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("拷贝官网登录与注册", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { showWebsiteLogin = false }) { Text("关闭") }
            }
            Text("官网登录与账号验证使用系统网络。", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            WebsiteAccountLogin(
                modifier = Modifier.fillMaxWidth().weight(1f),
                onBegin = onBeginWebsiteLogin,
                onCancel = onCancelWebsiteLogin,
                onCredential = { attempt, token ->
                    onWebsiteCredential(attempt, token)
                    showWebsiteLogin = false
                },
            )
        }
    } else if (profile == null) {
        AccountWorkspace(Modifier.fillMaxSize().mangaHazeSource(backdrop).imePadding(), mobileWidth = Dp.Infinity,
            top = contentTopPadding + 18.dp, bottom = 16.dp + bottomInset, sideInset = 24.dp,
            overview = { wide ->
                if (desktop) DesktopAccountIdentity(state, wide)
                else AccountIdentity("匿名阅读已启用", if (wide) "登录后可导入拷贝收藏。"
                    else "连接账号可导入拷贝收藏。阅读进度可在漫画详情中选择采用。", wide)
            }) { wide ->
            if (state.savedCredentialPresent) {
                if (desktop) PreferenceSectionLabel("连接状态", Modifier.padding(bottom = 10.dp))
                Text(if (state.autoRestorePending)
                    "账号凭据已安全保留，客户端会自动重试恢复连接，无需重复登录。"
                    else "旧凭据仍安全保留，请重新登录确认身份。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp))
                if (state.autoRestorePending) Button(onClick = onRefresh, enabled = active && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp)) { Text(if (desktop) "重试连接" else "立即重试（可选）") }
                TextButton(onClick = { clearInputs(); onLogout() }, enabled = active && !busy) {
                    Text("退出并切换账号", style = MaterialTheme.typography.bodySmall)
                }
            }
            val showLoginChoices = !state.savedCredentialPresent || !state.autoRestorePending
            if (desktop && showLoginChoices) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        clearInputs()
                        showWebsiteLogin = true
                    }, enabled = active && !busy, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("在应用内登录或注册")
                    }
                    TextButton(onClick = {
                        clearInputs()
                        showDirectLogin = !showDirectLogin
                    }, enabled = active && !busy) {
                        Text(if (showDirectLogin) "收起密码表单" else "使用密码表单")
                    }
                }
            }
            if (showLoginChoices && (!desktop || showDirectLogin)) Column(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide && !desktop) 8.dp else 12.dp),
            ) {
                val formActive = active
                val landscapeForm = wide && !desktop
                if (desktop) PreferenceSectionLabel("密码登录")
                else if (landscapeForm) Text("密码登录", style = MaterialTheme.typography.titleMedium)
                val passwordFocus = remember { FocusRequester() }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val inline = landscapeForm && maxWidth >= 390.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val shape = RoundedCornerShape(12.dp)
                    Layout(modifier = Modifier.fillMaxWidth(), content = {
                        OutlinedTextField(
                            value = username, onValueChange = { if (formActive) username = it },
                            modifier = Modifier.fillMaxWidth(), enabled = formActive && !busy, singleLine = true,
                            label = { Text("账号") },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                            shape = if (inline) shape else RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 5.dp, bottomEnd = 5.dp),
                            colors = settingsInputColors(),
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { if (formActive) password = it },
                            modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus), enabled = formActive && !busy, singleLine = true,
                            label = { Text("密码") },
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { SecretVisibility(showSecret, formActive && !busy) { showSecret = !showSecret } },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitPassword() }),
                            shape = if (inline) shape else RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
                            colors = settingsInputColors(),
                        )
                    }) { fields, bounds ->
                        val gap = (if (inline) 8.dp else 3.dp).roundToPx()
                        val firstWidth = if (inline) (bounds.maxWidth - gap) / 2 else bounds.maxWidth
                        val secondWidth = if (inline) bounds.maxWidth - gap - firstWidth else bounds.maxWidth
                        val first = fields[0].measure(bounds.copy(minWidth = firstWidth, maxWidth = firstWidth, minHeight = 0))
                        val second = fields[1].measure(bounds.copy(minWidth = secondWidth, maxWidth = secondWidth, minHeight = 0))
                        val height = if (inline) maxOf(first.height, second.height) else first.height + gap + second.height
                        layout(bounds.maxWidth, height.coerceIn(bounds.minHeight, bounds.maxHeight)) {
                            first.placeRelative(0, 0)
                            second.placeRelative(if (inline) firstWidth + gap else 0, if (inline) 0 else first.height + gap)
                        }
                    }
                }
                val routeTabs: @Composable (Modifier) -> Unit = { modifier ->
                    MotionTabs(loginRoute.ordinal, CopyLoginRoute.entries.map { it.label },
                        onSelect = { if (formActive && !busy) loginRoute = CopyLoginRoute.entries[it] },
                        modifier = modifier.motionInputGate(formActive && !busy),
                        foreground = if (landscapeForm) colors.primary else colors.onSurface,
                        track = if (landscapeForm) Color.Transparent else colors.surfaceVariant,
                        indicator = if (landscapeForm) colors.primary else colors.surface,
                        controlHeight = if (landscapeForm) 48.dp else 44.dp,
                        treatment = if (landscapeForm) MotionTabTreatment.Underline else MotionTabTreatment.Soft,
                        fontSize = if (landscapeForm) 12.sp else 13.sp,
                        fullWidthIndicator = !landscapeForm, role = Role.RadioButton)
                }
                val routeLabel: @Composable () -> Unit = {
                    Text("登录线路", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                Column(verticalArrangement = Arrangement.spacedBy(if (landscapeForm) 3.dp else 6.dp)) {
                    if (landscapeForm) BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val typeScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                        if (maxWidth >= 300.dp * typeScale) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                routeLabel()
                                routeTabs(Modifier.weight(1f, fill = false).widthIn(max = 226.dp * typeScale))
                            }
                        } else Column {
                            routeLabel()
                            routeTabs(Modifier)
                        }
                    } else {
                        routeLabel()
                        routeTabs(Modifier)
                    }
                    if (loginRoute == CopyLoginRoute.SYSTEM) Text("仅用于密码提交。设备的系统 VPN 仍可能接管。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Button(
                    onClick = submitPassword,
                    enabled = formActive && !busy && username.isNotBlank() && password.isNotEmpty(),
                    modifier = (if (desktop || wide) Modifier.align(Alignment.End)
                        .widthIn(min = if (landscapeForm) 108.dp else 136.dp) else Modifier.fillMaxWidth())
                        .heightIn(min = 48.dp), shape = RoundedCornerShape(if (desktop) 12.dp else 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary,
                        disabledContainerColor = colors.surfaceVariant, disabledContentColor = colors.onSurfaceVariant),
                ) { Text("登录") }
            }
            CopyShelfReveal(state.busy) {
                Box(Modifier.padding(bottom = 12.dp)) {
                    AccountBusyRow("正在登录账号…") { if (active && state.busy) { clearInputs(); onCancelLogin() } }
                }
            }
            CopyShelfValue(state.error) { message ->
                Box(Modifier.fillMaxWidth().padding(bottom = 12.dp).then(if (desktop) Modifier.accountReviewRow()
                    else Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()))) {
                    AccountError(message, state.busy, onRetry = if (state.canRetryConnection && !state.savedCredentialPresent) onRefresh else null)
                }
            }

        }
    } else {
        key(profile.username) {
            AccountWorkspace(Modifier.fillMaxSize().mangaHazeSource(backdrop), mobileWidth = 480.dp,
                top = contentTopPadding + 18.dp, bottom = 16.dp + bottomInset, sideInset = 24.dp,
                overview = { wide ->
                    if (desktop) DesktopAccountIdentity(state, wide)
                    else AccountIdentity(if (profile.locallyRestored) "本地会话已恢复" else "拷贝已连接",
                        when {
                            profile.locallyRestored && wide -> "等待联网验证。"
                            profile.locallyRestored -> "尚未联网确认有效性，收藏和历史请求会显示各自实际结果。"
                            wide -> "本机与拷贝收藏已汇入书架。"
                            else -> "本机与拷贝收藏已汇入同一个书架。云端独有作品可直接查看，删除、同步与阅读进度仍分别管理。"
                        }, wide)
                }) { wide ->
                if (desktop || wide) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PreferenceSectionLabel("书架与同步", Modifier.padding(bottom = 6.dp))
                    SettingsLinkRow("统一书架", "本机收藏 ${localFavorites.size} 本", Icons.AutoMirrored.Outlined.MenuBook,
                        inlineDetail = true, compact = !desktop, enabled = active, onClick = onGoShelf)
                    if (onOpenSync != null) SettingsLinkRow("拷贝同步差异",
                        state.syncMessage.orEmpty().ifBlank { if (state.canRetrySync) "有待同步内容" else "比较本机与拷贝收藏" },
                        Icons.Outlined.Sync, inlineDetail = !desktop, compact = !desktop, enabled = active, onClick = onOpenSync)
                    if (state.favoritesError != null) TextButton(onClick = onRefreshFavorites, enabled = active && !state.favoritesLoading) {
                        Text("拷贝收藏读取失败 · 重试", color = colors.error)
                    }
                } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onGoShelf, enabled = active,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp)) { Text("打开统一书架") }
                    if (onOpenSync != null) TextButton(onClick = onOpenSync, enabled = active,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                        Text("查看拷贝同步差异")
                    }
                    if (state.favoritesError != null) TextButton(onClick = onRefreshFavorites,
                        enabled = active && !state.favoritesLoading) {
                        Text("拷贝收藏读取失败 · 重试", color = colors.error)
                    }
                }
            }
        }
    }
    }
    }) { measurables, constraints ->
        val header = measurables[0].measure(constraints.copy(minHeight = 0))
        val contentHeight = (constraints.maxHeight - header.height).coerceAtLeast(0)
        val content = measurables[1].measure(constraints.copy(minHeight = contentHeight, maxHeight = contentHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            content.placeRelative(0, header.height)
            header.placeRelative(0, 0)
        }
    }

}

@Composable
private fun SecretVisibility(visible: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        MotionSwap(visible, Modifier.size(20.dp)) { shown ->
            Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = if (shown) "隐藏输入" else "显示输入", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DesktopAccountIdentity(state: AccountUiState, wide: Boolean) {
    val colors = MaterialTheme.colorScheme
    val profile = state.profile
    val name = profile?.let { it.nickname.ifBlank { it.username } } ?: "匿名读者"
    val status = when {
        profile?.locallyRestored == true -> "本地会话 · 等待验证"
        profile != null -> "拷贝已连接"
        state.savedCredentialPresent -> "本机凭据已保留"
        else -> "未连接拷贝"
    }
    val text: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            SelectionContainer { PreferenceHeading(name, maxLines = Int.MAX_VALUE) }
            profile?.username?.takeIf { it.isNotBlank() && it != name }?.let { handle ->
                SelectionContainer { Text(handle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            }
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(7.dp).background(if (profile != null && !profile.locallyRestored) mangaStatusColors().success
                    else colors.onSurfaceVariant, androidx.compose.foundation.shape.CircleShape))
                Text(status, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        }
    }
    if (wide) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ChapterSourceLogo("copy", "拷贝", Modifier.size(54.dp))
        text()
    } else Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ChapterSourceLogo("copy", "拷贝", Modifier.size(48.dp))
        Box(Modifier.weight(1f)) { text() }
    }
}

@Composable
private fun AccountIdentity(title: String, detail: String, wide: Boolean) {
    if (wide) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ChapterSourceLogo("copy", "拷贝", Modifier.size(30.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        ChapterSourceLogo("copy", "拷贝", Modifier.size(44.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PreferenceHeading(title)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccountBusyRow(message: String, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 1.6.dp)
        Text(message, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onCancel) { Text("取消") }
    }
}

@Composable
internal fun AccountError(message: String, busy: Boolean, onRetry: (() -> Unit)? = null) {
    val clipboard = LocalClipboardManager.current
    val versionName = platformVersion(LocalContext.current)
    var copied by remember(message) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SelectionContainer {
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString("$APP_DISPLAY_NAME $versionName\n$message"))
                copied = true
            }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                MotionSwap(copied, scaleContent = false) { done -> Text(if (done) "已复制" else "复制错误") }
            }
            if (onRetry != null) TextButton(onClick = onRetry, enabled = !busy,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) { Text("重试") }
        }
    }
}

