package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class TokenAction { NONE, EDIT, REPLACE, REMOVE }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalTouchGalSettings(
    enabled: Boolean = true, ownsPage: () -> Boolean = { true },
    account: TouchGalAccount = rememberTouchGalAccount(),
) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    val scope = rememberCoroutineScope()
    val owner = account.owner
    val active by rememberUpdatedState(enabled)
    val owns by rememberUpdatedState(ownsPage)
    // Never restore an old draft or confirmation into another authorization session.
    var action by remember(context, owner) { mutableStateOf(TokenAction.NONE) }
    var input by remember(context, owner) { mutableStateOf("") }
    var busy by remember(context) { mutableStateOf(false) }
    var error by remember(context, owner) { mutableStateOf<String?>(null) }
    fun current() = active && owns() && owner === touchGalSessionChanges.value
    val available = enabled && !busy
    val colors = MaterialTheme.colorScheme
    val typed = input.trim()
    val valid = input.length <= 500 && isGalTouchGalToken(typed)
    val replacing = account.saved || account.failed || account.rejected
    fun edit(next: TokenAction) {
        if (!current() || busy) return
        if (next == TokenAction.NONE) input = ""
        action = next
        error = null
    }
    fun commit(value: String?) {
        if (!current() || busy || account.reading) return
        if (value == null) {
            if (action != TokenAction.REMOVE || !account.saved) return
        } else if (!valid || input.trim() != value ||
            action != (if (replacing) TokenAction.REPLACE else TokenAction.EDIT)) return
        busy = true
        error = null
        scope.launch {
            try {
                if (current()) updateGalTouchGalToken(context, owner, value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "未能确认更改，请重新核对本机授权。游戏记录和存档已保留。"
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val tone = if (account.needsAttention) colors.error else colors.primary
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (account.needsAttention) Icons.Outlined.Warning else Icons.Outlined.Lock,
                null, Modifier.size(19.dp), tint = tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (busy) "正在更新本机授权…" else "TouchGal · ${account.status}",
                    style = MaterialTheme.typography.titleSmall, color = tone)
                Text(account.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (account.reading) return@Column
        when (action) {
            TokenAction.EDIT -> {
                MangaFormField(input, { if (!busy && action == TokenAction.EDIT) input = it.take(501) },
                    label = { Text("TouchGal API Token") },
                    placeholder = { Text("tgal_live_…") },
                    singleLine = true, enabled = available, isError = input.isNotEmpty() && !valid,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth())
                val issue = input.isNotEmpty() && !valid
                Text(when {
                    input.length > 500 -> "内容过长，请只粘贴完整的 Token。"
                    issue -> "请粘贴以 tgal_live_ 开头的 Token，无需 Bearer 前缀。"
                    else -> "仅保存到本机安全存储，保存时不会发送验证请求。"
                }, style = MaterialTheme.typography.bodySmall, color = if (issue) colors.error else colors.onSurfaceVariant)
            }
            TokenAction.REPLACE -> Text("更换后会清除本次在线搜索和旧账号的来源结果。游戏库、游玩记录与存档保留。",
                style = MaterialTheme.typography.bodyMedium)
            TokenAction.REMOVE -> Text("仅从本机移除 Token，并清除本次在线搜索。不会撤销原站授权或删除游戏记录和存档。",
                style = MaterialTheme.typography.bodyMedium)
            TokenAction.NONE -> Unit
        }
        error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            when (action) {
                TokenAction.EDIT -> MotionButton(onClick = {
                    if (valid && input.trim() == typed) {
                        if (replacing) edit(TokenAction.REPLACE) else commit(typed)
                    }
                }, enabled = available && valid) { Text(if (replacing) "下一步" else "保存到本机") }
                TokenAction.REPLACE -> MotionButton(onClick = { commit(typed) }, enabled = available && valid) { Text("确认更换") }
                TokenAction.REMOVE -> MotionButton(onClick = { commit(null) }, enabled = available) { Text("确认移除") }
                TokenAction.NONE -> {
                    if (account.failed) MotionTextButton(onClick = {
                        if (current() && !busy) { error = null; account.retry() }
                    }, enabled = available) { Text("重新读取") }
                    MotionTextButton(onClick = { edit(TokenAction.EDIT) }, enabled = available) {
                        Text(if (replacing) "更换 Token" else "填写 Token")
                    }
                    if (account.saved) MotionTextButton(onClick = { edit(TokenAction.REMOVE) },
                        enabled = available) { Text("移除授权") }
                    MotionTextButton(onClick = {
                        if (current() && !busy && !openWebsite(TOUCHGAL_DEVELOPER_PAGE, "TouchGal 开发者门户"))
                            error = "无法打开 TouchGal 开发者门户。"
                    }, enabled = available) { Text("开发者门户") }
                }
            }
            if (action != TokenAction.NONE) MotionTextButton(onClick = { edit(TokenAction.NONE) }, enabled = available) {
                Text("取消")
            }
        }
    }
}
