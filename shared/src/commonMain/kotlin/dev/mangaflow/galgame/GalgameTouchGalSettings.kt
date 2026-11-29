package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalTouchGalSettings(onChanged: (Boolean) -> Unit) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    val scope = rememberCoroutineScope()
    val notifyChanged by rememberUpdatedState(onChanged)
    var loaded by remember(context) { mutableStateOf(false) }
    var configured by remember(context) { mutableStateOf(false) }
    var editing by remember(context) { mutableStateOf(false) }
    var busy by remember(context) { mutableStateOf(false) }
    var input by remember(context) { mutableStateOf("") }
    var error by remember(context) { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        try {
            configured = hasGalTouchGalToken(context)
            loaded = true
            notifyChanged(configured)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "无法读取本机的 TouchGal 配置。"
        }
    }

    fun applyToken(value: String?) {
        if (!loaded || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                // Saving is an explicit action. Report the resulting configuration even if the picker closes.
                withContext(NonCancellable) {
                    if (value == null) clearGalTouchGalToken(context) else saveGalTouchGalToken(context, value)
                    input = ""
                    editing = false
                    configured = value != null
                    notifyChanged(configured)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "无法更新本机的 TouchGal 配置。"
            } finally {
                busy = false
            }
        }
    }

    if (loaded) {
        Text(if (configured) "TouchGal · 本机已保存 API Token" else "TouchGal · 需要开发者 API Token",
            style = MaterialTheme.typography.bodySmall)
    }
    if (editing) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(500) },
            label = { Text("TouchGal API Token") },
            placeholder = { Text("tgal_live_…") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (editing) {
            val typed = input.trim()
            MotionButton(onClick = { applyToken(typed) }, enabled = !busy && isGalTouchGalToken(typed)) {
                Text("保存 Token")
            }
            MotionTextButton(onClick = { input = ""; editing = false }, enabled = !busy) { Text("取消") }
        } else {
            MotionTextButton(onClick = { editing = true }, enabled = loaded && !busy) {
                Text(if (configured) "更换 Token" else "填写 Token")
            }
            if (configured) MotionTextButton(onClick = { applyToken(null) }, enabled = !busy) { Text("移除 Token") }
            if (!configured) MotionTextButton(onClick = {
                if (!openWebsite(TOUCHGAL_DEVELOPER_PAGE, "TouchGal 开发者门户")) {
                    error = "无法打开 TouchGal 开发者门户。"
                }
            }) { Text("开发者门户") }
        }
    }
}
