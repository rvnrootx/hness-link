package com.hnesslink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hnesslink.R
import com.hnesslink.ui.theme.HnessColors

/** Background colour for a tile or row: lighter green-charcoal when the bike keys select it. */
fun tileColor(selected: Boolean): Color =
    if (selected) HnessColors.SelectedSurface else HnessColors.Surface

/** Strong mint outline for the selected tile or row, easy to see from arm's length. */
fun Modifier.selectedBorder(selected: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    if (selected) border(3.dp, HnessColors.Mint, shape) else this

/** Round dark icon button, like the back and menu buttons in RoadSync. */
@Composable
fun RsCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Int = 56,
    iconSize: Int = 30,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(HnessColors.Surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(iconSize.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/** Square Navigation tile with a live map preview inside. */
@Composable
fun RsNavMenuTile(
    label: String,
    iconRes: Int,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    detail: String? = null,
    mapContent: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(HnessColors.Surface)
            .selectedBorder(selected, shape),
    ) {
        mapContent()
        // Transparent layer so a tap still opens Navigation while the map is under it.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(onClick = onClick),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(150.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xE60B100F)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    fontSize = 18.sp,
                    color = HnessColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    text = label,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HnessColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Large dark menu tile with a coloured icon and big label. */
@Composable
fun RsMenuTile(
    label: String,
    iconRes: Int,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    height: Int = 96,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(shape)
            .background(tileColor(selected))
            .selectedBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(36.dp),
        )
        Spacer(Modifier.width(24.dp))
        Text(
            text = label,
            fontSize = 30.sp,
            fontWeight = FontWeight.SemiBold,
            color = HnessColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Grey "Return to Menu" tile. */
@Composable
fun RsReturnTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.rs_return_to_menu),
    height: Int = 96,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(HnessColors.SurfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_menu_lines),
            contentDescription = null,
            tint = HnessColors.TextPrimary,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(22.dp))
        Text(
            text = label,
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = HnessColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Big square action tile (pause, next, hang up, reply). */
@Composable
fun RsActionTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = HnessColors.SurfaceVariant,
    height: Int = 108,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .height(height.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Round avatar with the first letter of a name. */
@Composable
fun RsAvatar(name: String, modifier: Modifier = Modifier, size: Int = 150) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(HnessColors.SurfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            fontSize = (size * 0.44f).sp,
            fontWeight = FontWeight.SemiBold,
            color = HnessColors.TextPrimary,
        )
    }
}

/** Small header used above lists on the sub screens. */
@Composable
fun RsSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Medium,
        color = HnessColors.TextSecondary,
        modifier = modifier,
    )
}

/** Full-width dark tile used for lists such as favorites, recent calls and settings. */
@Composable
fun RsListTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: String? = null,
    selected: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tileColor(selected))
            .selectedBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                color = HnessColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 17.sp,
                    color = HnessColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = trailing,
                fontSize = 17.sp,
                color = HnessColors.TextSecondary,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Back button used in the top-left corner of sub screens. */
@Composable
fun RsBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    RsCircleButton(
        onClick = onClick,
        contentDescription = stringResource(R.string.common_back),
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_back),
            contentDescription = null,
            tint = HnessColors.TextPrimary,
            modifier = Modifier.size(30.dp),
        )
    }
}
