@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.R
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.PaneRole

/** The widest a bar's contents get, so they stay in line with a single column of content. */
private val BarMaxWidth = 620.dp

/**
 * Page top bar. [onBack] shows a back arrow, which is hidden automatically in a detail pane
 * (LocalPaneInfo). [large] uses the large flexible app bar with a big title. The title is a heading
 * for screen readers; at large font sizes it may take two lines.
 */
@Composable
fun DialerTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    large: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val pane = LocalPaneInfo.current
    // No back arrow when the list is already beside the detail, or the rail covers going back.
    val showBack = onBack != null && pane.role != PaneRole.Detail &&
        !(pane.role == PaneRole.List && pane.hasRail)
    val navigationIcon: @Composable () -> Unit = {
        if (showBack && onBack != null) {
            IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.ui_back_description),
                )
            }
        }
    }
    val short = isShortWindow()
    val barModifier = modifier
        .fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = BarMaxWidth)
    // The bar sits on whatever the page or pane is painted with. The shell has already applied
    // the system bar insets.
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent,
        scrolledContainerColor = Color.Transparent,
    )
    val noInsets = WindowInsets(0, 0, 0, 0)
    val titleStyle = when {
        !large -> MaterialTheme.typography.titleLarge
        short -> MaterialTheme.typography.headlineSmall
        else -> MaterialTheme.typography.displaySmall
    }
    val density = LocalDensity.current
    // The bars have set heights, so they grow with the title when the font is large.
    val sizes = barSizes(
        usualCollapsed = if (short) 52.dp else TopAppBarDefaults.LargeAppBarCollapsedHeight,
        usualExpanded = when {
            large && short -> 88.dp
            large -> TopAppBarDefaults.LargeFlexibleAppBarWithoutSubtitleExpandedHeight
            short -> 52.dp
            else -> TopAppBarDefaults.TopAppBarExpandedHeight
        },
        titleLine = with(density) { if (titleStyle.lineHeight.isSp) titleStyle.lineHeight.toDp() else 0.dp },
        fontScale = density.fontScale,
        large = large,
    )
    val titleText: @Composable () -> Unit = {
        Text(
            title,
            modifier = if (title.isEmpty()) Modifier else Modifier.semantics { heading() },
            style = titleStyle,
            maxLines = sizes.titleLines,
            overflow = TextOverflow.Ellipsis,
        )
    }

    if (large) {
        LargeFlexibleTopAppBar(
            title = titleText,
            modifier = barModifier,
            navigationIcon = navigationIcon,
            actions = actions,
            collapsedHeight = sizes.collapsed,
            expandedHeight = sizes.expanded,
            windowInsets = noInsets,
            colors = colors,
        )
    } else {
        TopAppBar(
            title = titleText,
            modifier = barModifier,
            navigationIcon = navigationIcon,
            actions = actions,
            expandedHeight = sizes.expanded,
            windowInsets = noInsets,
            colors = colors,
        )
    }
}

/** Requests focus and opens the soft keyboard once when an input-first screen or dialog appears. */
@Composable
fun Modifier.autoFocusKeyboard(enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
            keyboard?.show()
        } catch (_: IllegalStateException) {
            // Ignored if the field leaves composition before focus attaches.
        }
    }
    return this.focusRequester(focusRequester)
}

/** Search field with a leading search icon and a clear button. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val container = MaterialTheme.colorScheme.surfaceBright
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).autoFocusKeyboard(autoFocus),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(placeholder, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (value.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onValueChange("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ui_search_clear_description),
                    )
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            disabledContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}
