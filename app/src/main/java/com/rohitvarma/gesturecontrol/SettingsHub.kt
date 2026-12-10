package com.rohitvarma.gesturecontrol

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * True while a settings card is rendered as the body of its own page. Collapsible cards then
 * drop their header (the page already shows it) and stay open.
 */
internal val LocalSettingsCardInPage = compositionLocalOf { false }

/** Hues for the icon tiles on the settings hub. Tuned to read on both light and dark surfaces. */
internal object HubAccent {
    val Violet = Color(0xFFA78BFA)
    val Sky = Color(0xFF60A5FA)
    val Teal = Color(0xFF2DD4BF)
    val Amber = Color(0xFFFBBF24)
    val Rose = Color(0xFFFB7185)
    val Lime = Color(0xFFA3E635)
    val Orange = Color(0xFFFB923C)
    val Pink = Color(0xFFF472B6)
    val Indigo = Color(0xFF818CF8)
    val Emerald = Color(0xFF34D399)
}

@Composable
private fun isDarkSurface(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
internal fun HubIconTile(icon: ImageVector, accent: Color, size: Int = 40) {
    val dark = isDarkSurface()
    val tint = if (dark) accent else lerp(accent, Color.Black, 0.32f)
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(accent.copy(alpha = if (dark) 0.18f else 0.22f), RoundedCornerShape((size * 0.34f).dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 0.55f).dp))
    }
}

@Composable
internal fun HubSectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp),
    )
}

/** A rounded surface that stacks rows with hairline dividers between them. */
@Composable
internal fun HubGroup(
    rows: List<@Composable () -> Unit>,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 72.dp, end = 18.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
                row()
            }
        }
    }
}

@Composable
internal fun HubRowFrame(
    onClick: (() -> Unit)?,
    leading: @Composable () -> Unit,
    title: String,
    summary: String?,
    status: String?,
    statusColor: Color,
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.searchAnchor(title),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!status.isNullOrBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

/** A row that opens its own page. */
@Composable
internal fun HubNavRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    HubRowFrame(
        onClick = onClick,
        leading = leading ?: { HubIconTile(icon, accent) },
        title = title,
        summary = summary,
        status = null,
        statusColor = Color.Unspecified,
        trailing = {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/** A row whose whole surface toggles a switch. */
@Composable
internal fun HubSwitchRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    status: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    HubRowFrame(
        onClick = onClick ?: { onCheckedChange(!checked) },
        leading = leading ?: { HubIconTile(icon, accent) },
        title = title,
        summary = summary,
        status = status,
        statusColor = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        trailing = { Switch(checked = checked, onCheckedChange = onCheckedChange) },
    )
}

/** A row that runs an action, with its own trailing control. */
@Composable
internal fun HubActionRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    summary: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: @Composable RowScope.() -> Unit,
) {
    HubRowFrame(
        onClick = if (enabled) onClick else null,
        leading = { HubIconTile(icon, accent) },
        title = title,
        summary = summary,
        status = null,
        statusColor = Color.Unspecified,
        trailing = trailing,
    )
}

/** Large page header shared by every settings page. */
@Composable
internal fun SettingsPageHeader(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        IconButton(
            onClick = onBack,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(14.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** A scrolling page with the shared header. Settings cards inside render fully open. */
@Composable
internal fun SettingsPage(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The theme paints the background behind every screen.
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsPageHeader(title, subtitle, onBack, leading)
            Spacer(Modifier.height(2.dp))
            androidx.compose.runtime.CompositionLocalProvider(
                LocalSettingsCardInPage provides true,
            ) {
                content()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
internal fun HubStatusChip(
    text: String,
    dotColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** For a chip that switches something, its state; shown as a small switch at the end. */
    checked: Boolean? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (checked != null) {
                Spacer(Modifier.width(8.dp))
                MiniSwitch(checked)
            }
        }
    }
}

/** A small drawn switch for chips; the chip itself takes the tap. */
@Composable
private fun MiniSwitch(checked: Boolean) {
    val track = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val thumbOffset by animateDpAsState(if (checked) 12.dp else 0.dp, label = "miniSwitch")
    Box(
        modifier = Modifier
            .size(width = 28.dp, height = 16.dp)
            .background(track, CircleShape)
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(12.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
}
