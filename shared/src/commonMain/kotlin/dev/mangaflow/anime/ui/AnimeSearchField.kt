package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.SearchEditBuffer
import dev.mangaflow.ui.DesktopSearchFocus
import dev.mangaflow.ui.LocalDesktopSearchFocus
import dev.mangaflow.ui.desktopSearchResultsGroup
import dev.mangaflow.ui.desktopSearchPaneKey
import dev.mangaflow.ui.searchKeyboardVisible
import dev.mangaflow.ui.searchPaneInput
import dev.mangaflow.ui.tryAttachedFocus
import dev.mangaflow.ui.motion.MotionIconButton

/** Local to one panel. These inputs must never claim the window's title-search shortcuts. */
internal class AnimeSearchInput(initial: String, limit: Int = Int.MAX_VALUE) {
    val editor = SearchEditBuffer(initial, limit, immediateOwner = true)
    val field = FocusRequester()
    val results = FocusRequester()
    val composing get() = editor.composing
}

/** A library or episode finder must not replace the global title search's result target. */
@Composable
internal fun AnimeFindResultsBox(
    focus: DesktopSearchFocus, enabled: Boolean, modifier: Modifier, content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalDesktopSearchFocus provides focus) {
        Box(modifier.desktopSearchResultsGroup(enabled), content = content)
    }
}

internal fun Modifier.animeSearchResults(
    input: AnimeSearchInput, enabled: Boolean = true, revealField: (() -> Unit)? = null,
): Modifier {
    if (!enabled) return this
    return desktopSearchPaneKey {
        if (input.field.tryAttachedFocus()) true
        else if (revealField != null) { revealField(); true } else false
    }.focusRequester(input.results).focusGroup()
}

@Composable
internal fun AnimeSearchField(
    value: String, onValueChange: (String) -> Unit, placeholder: String,
    modifier: Modifier = Modifier, enabled: Boolean = true, onSubmit: (() -> Unit)? = null,
    emptyHint: String? = null, inputModifier: Modifier = Modifier, showLabel: Boolean = true,
    input: AnimeSearchInput = remember { AnimeSearchInput(value) }, directory: Boolean = false,
    revealResults: (() -> Unit)? = null,
) {
    val editor = input.editor
    val shown = editor.display(value)
    SideEffect { editor.acknowledge(value) }
    val pane = remember(input) { DesktopSearchFocus() }
    val latestReveal by rememberUpdatedState(revealResults)
    DisposableEffect(input, enabled) {
        pane.results = {
            if (input.results.tryAttachedFocus()) true
            else latestReveal?.let { reveal -> reveal(); true } ?: false
        }
        onDispose {
            pane.results = null
            editor.cancelComposition()
        }
    }
    val colors = MaterialTheme.colorScheme
    val android = platformKind == PlatformKind.ANDROID
    val ime = android && enabled && searchKeyboardVisible()
    fun submit() {
        if (!enabled || onSubmit == null) return
        if (editor.composing) {
            if (!ime) return
            editor.edit(editor.value.copy(composition = null), onValueChange)
        }
        onSubmit()
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (showLabel) Text(placeholder, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().heightIn(min = if (directory) 44.dp else 48.dp)
            .background(colors.surfaceContainerLow, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (directory) Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
            BasicTextField(shown, onValueChange = {
                if (enabled) editor.edit(it, onValueChange)
            }, enabled = enabled, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    .padding(start = if (directory) 8.dp else 0.dp, top = 11.dp, bottom = 11.dp)
                    .semantics { contentDescription = placeholder }.focusRequester(input.field).then(inputModifier)
                    .searchPaneInput(pane, input.field, enabled) { editor.composing },
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (shown.text.isEmpty() && emptyHint != null) Text(emptyHint,
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                })
            // The editing width must stay fixed as the first character is inserted or cleared.
            Box(Modifier.size(44.dp)) {
                if (shown.text.isNotEmpty()) MotionIconButton(
                    onClick = { if (enabled) editor.replace("", onValueChange) }, enabled = enabled,
                    modifier = Modifier.size(44.dp), tooltip = "清除搜索") {
                    Icon(Icons.Outlined.Close, "清除搜索", Modifier.size(16.dp))
                }
            }
        }
    }
}
