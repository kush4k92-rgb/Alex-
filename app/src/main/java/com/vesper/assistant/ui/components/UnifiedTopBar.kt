package com.vesper.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesper.assistant.R
import com.vesper.assistant.ui.theme.CrispWhite
import com.vesper.assistant.ui.theme.SlateBorder
import com.vesper.assistant.ui.theme.SlateSurface

/**
 * Shared top bar for Home Screen and Chat Mode.
 * Left: rounded dark Menu button. Center: bold VESPER wordmark. Right: rounded dark Settings button.
 */
@Composable
fun UnifiedTopBar(
    onOpenMenu: () -> Unit,
    onOpenAiHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onOpenMenu,
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier
                .size(48.dp)
                .testTag("open_menu_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.cd_open_menu),
                    tint = CrispWhite,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Text(
            text = stringResource(R.string.brand_wordmark),
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.5.sp
            ),
            color = CrispWhite
        )

        Surface(
            onClick = onOpenAiHub,
            shape = RoundedCornerShape(14.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier
                .size(48.dp)
                .testTag("open_ai_hub_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_open_settings),
                    tint = CrispWhite,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
