package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * Over a gradient or wallpaper theme Settings' surfaces are glass (see `colorScheme(glass)` in
 * AppTheme.kt). That suits cards on the page, but a dialog or menu drawn with the same colours let
 * the rows behind it show through its text (2026-10-06). Inside this, those surfaces are the
 * theme's own solid colours again.
 */
@Composable
internal fun SolidSurfaces(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val solid = remember(scheme) {
        scheme.copy(
            surface = scheme.surface.copy(alpha = 1f),
            surfaceVariant = scheme.surfaceVariant.copy(alpha = 1f),
            surfaceContainer = scheme.surfaceContainer.copy(alpha = 1f),
            surfaceContainerHigh = scheme.surfaceContainerHigh.copy(alpha = 1f),
            surfaceContainerHighest = scheme.surfaceContainerHighest.copy(alpha = 1f),
        )
    }
    MaterialTheme(
        colorScheme = solid,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

/** Material's AlertDialog on a solid background; use it for every dialog (a test checks). */
@Composable
internal fun SolidAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    properties: DialogProperties = DialogProperties(),
) = SolidSurfaces {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        containerColor = containerColor.takeOrElse { AlertDialogDefaults.containerColor },
        properties = properties,
    )
}

/** Material's DropdownMenu on a solid background; use it for every menu (a test checks). */
@Composable
internal fun SolidDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) = SolidSurfaces {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        content = content,
    )
}
