package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.sessions.SessionRecord
import com.example.ui.theme.CallRed
import com.example.ui.theme.CoolGrey
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.CyanBlueBrush
import com.example.ui.theme.CyanGlowBorder
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavyNavBar
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceAlt

/**
 * Slide-out Menu Drawer (Screen 4):
 * Slides smoothly from left (~80% screen width) over a dimmed dark backdrop.
 * Header: VESPER + close (✕). Full-width gradient + New Chat button. Recent history cards.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MenuDrawer(
    visible: Boolean,
    sessions: List<SessionRecord>,
    activeSessionId: String?,
    onDismiss: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSession: (SessionRecord) -> Unit,
    onDeleteSession: (String) -> Unit
) {
    var pendingDelete by remember { mutableStateOf<SessionRecord?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(260)),
            exit = slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(220))
        ) {
            Surface(
                color = NavyNavBar,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.80f)
                    .testTag("menu_drawer")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    // Drawer header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.brand_wordmark),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.2.sp
                            ),
                            color = CrispWhite
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("close_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = CoolGrey
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Full-width cyan-to-blue gradient + New Chat button
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CyanBlueBrush)
                            .clickable(onClick = onNewChat)
                            .testTag("new_chat_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = NavyBackground,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.drawer_new_chat),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = NavyBackground
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))
                    HorizontalDivider(thickness = 1.dp, color = SlateBorder)
                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = stringResource(R.string.drawer_recent),
                        style = MaterialTheme.typography.labelLarge,
                        color = CoolGrey
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    if (sessions.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = SlateSurface,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.drawer_empty_recent),
                                style = MaterialTheme.typography.bodyMedium,
                                color = CoolGrey,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(sessions, key = { it.id }) { session ->
                                val isActive = session.id == activeSessionId
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isActive) SlateSurfaceAlt else SlateSurface,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (isActive) CyanGlowBorder else SlateBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .combinedClickable(
                                            onClick = { onOpenSession(session) },
                                            onLongClick = { pendingDelete = session }
                                        )
                                        .testTag("drawer_session_${session.id}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = session.title,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = if (isActive) NeonCyan else CrispWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = SessionRecord.formatRelativeDate(session.timestampMs),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CoolGrey
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = SlateSurface,
            title = {
                Text(
                    text = stringResource(R.string.delete_session_title),
                    color = CrispWhite
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.delete_session_body, target.title),
                    color = CoolGrey
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSession(target.id)
                        pendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_session_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = CallRed
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = CoolGrey
                    )
                }
            }
        )
    }
}
