package com.vesper.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesper.assistant.R
import com.vesper.assistant.ui.theme.CrispWhite
import com.vesper.assistant.ui.theme.NavyBackground

/**
 * AI Hub screen inside Settings.
 * Contains 2 slim dark navigation cards: AI Provider and Voice Studio, with single-line subtitles.
 * Back arrow returns cleanly to SettingsScreen.
 */
@Composable
fun AiHubScreen(
    onOpenAiProvider: () -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("ai_hub_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = CrispWhite
                )
            }
            Text(
                text = stringResource(R.string.ai_hub_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp
                ),
                color = CrispWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsNavigationCard(
                icon = Icons.Rounded.Tune,
                title = stringResource(R.string.ai_hub_provider_title),
                subtitle = stringResource(R.string.ai_hub_provider_subtitle),
                onClick = onOpenAiProvider,
                testTag = "ai_hub_provider_card"
            )
            SettingsNavigationCard(
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(R.string.ai_hub_voice_studio_title),
                subtitle = stringResource(R.string.ai_hub_voice_studio_subtitle),
                onClick = onOpenVoiceStudio,
                testTag = "ai_hub_voice_studio_card"
            )
        }
    }
}
