package com.winlator.cmod.steam

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.uiStr

class SteamFriendsActivity : ImmersiveSteamActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent { WinZTheme { SteamFriendsScreen(onBack = { finish() }) } }
    }
}

@Composable
fun SteamFriendsScreen(
    onBack: (() -> Unit)? = null,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val friends by SteamSocial.friends.collectAsState()
    val messages by SteamSocial.messages.collectAsState()
    val status by SteamSocial.status.collectAsState()
    val steamState = observeSteam()
    val apps = rememberSteamLibrary(context, steamState.library)
    val installedApps = remember(apps) {
        apps.filter { it.containerName == "Steam · Installed" }
            .mapNotNull { item -> SteamLibrary.appId(item.shortcutPath)?.let { it to item.name } }
    }

    var selected by remember { mutableLongStateOf(0L) }
    var draft by remember(selected) { mutableStateOf("") }
    var inviteDialogFriend by remember { mutableStateOf<SteamSocial.Friend?>(null) }
    var showInviteLinkDialog by remember { mutableStateOf(false) }

    val sortedFriends = remember(friends) {
        friends.sortedWith(
            compareByDescending<SteamSocial.Friend> { it.app > 0 }
                .thenByDescending { it.state > 0 }
                .thenBy { it.name.lowercase() }
        )
    }

    LaunchedEffect(Unit) { SteamSocial.appEvent(context) }
    LaunchedEffect(selected) { if (selected != 0L) SteamSocial.history(context, selected) }

    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!embedded || selected != 0L) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (selected != 0L || onBack != null) {
                    IconButton(
                        onClick = { if (selected != 0L) selected = 0L else onBack?.invoke() },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.ui_back))
                    }
                }
                Text(
                    friends.firstOrNull { it.id == selected }?.name ?: uiStr(R.string.steam_friends),
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (selected != 0L) {
                    val activeFriend = friends.firstOrNull { it.id == selected }
                    if (activeFriend != null && SteamSocial.enabled(context)) {
                        FilledTonalButton(
                            onClick = { inviteDialogFriend = activeFriend },
                            modifier = Modifier.gamepadFocusRing(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.PersonAddAlt1, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(uiStr(R.string.steam_invite_friend), maxLines = 1)
                        }
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = { showInviteLinkDialog = true },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Icon(Icons.Outlined.Link, uiStr(R.string.steam_invite_link), Modifier.size(18.dp))
                    }
                }
            }
            if (selected == 0L && SteamSocial.enabled(context)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val firstOnline = sortedFriends.firstOrNull { it.state > 0 || it.app > 0 } ?: sortedFriends.firstOrNull()
                            if (firstOnline != null) inviteDialogFriend = firstOnline else showInviteLinkDialog = true
                        },
                        modifier = Modifier.weight(1f).height(34.dp).gamepadFocusRing(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Outlined.PersonAddAlt1, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(uiStr(R.string.steam_invite_friend), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showInviteLinkDialog = true },
                        modifier = Modifier.weight(1f).height(34.dp).gamepadFocusRing(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(uiStr(R.string.steam_invite_link), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    uiStr(R.string.steam_friends),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { showInviteLinkDialog = true },
                    modifier = Modifier.gamepadFocusRing(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Link, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiStr(R.string.steam_invite_link), maxLines = 1)
                }
            }
        }

        if (!SteamSocial.enabled(context)) {
            Text(
                uiStr(R.string.steam_social_disabled),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            if (status.isNotBlank()) {
                Text(
                    status,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected == 0L) {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (sortedFriends.isEmpty()) {
                        item {
                            Text(
                                uiStr(R.string.steam_friends_empty),
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(sortedFriends, key = { it.id }) { friend ->
                        val statusColor = when {
                            friend.app > 0 -> SteamOsPalette.Green
                            friend.state > 0 -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        }
                        Surface(
                            onClick = { selected = friend.id },
                            modifier = Modifier.fillMaxWidth().gamepadFocusRing(14.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SteamFriendAvatar(friend)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        friend.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(Modifier.size(7.dp).background(statusColor, CircleShape))
                                        Text(
                                            when {
                                                friend.app > 0 -> uiStr(R.string.steam_friend_ingame)
                                                friend.state > 0 -> uiStr(R.string.steam_ui_connected)
                                                else -> uiStr(R.string.steam_ui_offline)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { inviteDialogFriend = friend },
                                    modifier = Modifier.gamepadFocusRing(10.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.PersonAddAlt1,
                                        contentDescription = uiStr(R.string.steam_invite_friend),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val chat = messages[selected].orEmpty()
                LazyColumn(
                    Modifier.weight(1f),
                    reverseLayout = true,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(chat.asReversed(), key = { it.key }) { message ->
                        Surface(
                            color = if (message.self) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(
                                (if (message.self) uiStr(R.string.steam_chat_you) + ": " else "") + message.text,
                                Modifier.padding(12.dp)
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        draft,
                        { draft = it.take(2048) },
                        Modifier.weight(1f),
                        label = { Text(uiStr(R.string.steam_chat_message)) },
                        maxLines = 3
                    )
                    IconButton(
                        enabled = draft.isNotBlank(),
                        onClick = { if (SteamSocial.send(context, selected, draft)) draft = "" },
                        modifier = Modifier.gamepadFocusRing(10.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, uiStr(R.string.steam_chat_send))
                    }
                }
            }
        }
    }

    val targetFriend = inviteDialogFriend
    if (targetFriend != null || showInviteLinkDialog) {
        SteamInviteDialog(
            context = context,
            targetFriend = targetFriend,
            friends = sortedFriends,
            installedApps = installedApps,
            onDismiss = {
                inviteDialogFriend = null
                showInviteLinkDialog = false
            }
        )
    }
}

@Composable
private fun SteamInviteDialog(
    context: Context,
    targetFriend: SteamSocial.Friend?,
    friends: List<SteamSocial.Friend>,
    installedApps: List<Pair<Int, String>>,
    onDismiss: () -> Unit
) {
    val activeId = SteamSocial.activeGameAppId
    val selfSid = remember(context) { SteamSocial.selfSteamId(context) }
    val friendCode = remember(context) { SteamSocial.selfFriendCode(context) }
    val defaultGame = remember(activeId, installedApps) {
        installedApps.firstOrNull { it.first == activeId }
            ?: installedApps.firstOrNull()
            ?: (activeId to (if (activeId > 0) "App $activeId" else "Steam"))
    }
    var selectedAppId by remember { mutableIntStateOf(defaultGame.first) }
    var selectedGameName by remember { mutableStateOf(defaultGame.second) }
    var lobbyOrLink by remember { mutableStateOf("") }
    var chosenFriend by remember { mutableStateOf(targetFriend) }
    var gameMenu by remember { mutableStateOf(false) }
    var friendMenu by remember { mutableStateOf(false) }

    val inviteLink = SteamSocial.buildInviteLink(selectedAppId, lobbyOrLink, selfSid)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                targetFriend?.let { "${uiStr(R.string.steam_invite_friend)} · ${it.name}" }
                    ?: uiStr(R.string.steam_invite_link),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (friendCode != null) {
                    Surface(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Steam Friend Code", friendCode))
                            Toast.makeText(context, uiStr(R.string.steam_friend_code_copied), Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().gamepadFocusRing(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(uiStr(R.string.steam_friend_code), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(friendCode, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Icon(Icons.Outlined.ContentCopy, uiStr(R.string.steam_invite_copy_link), Modifier.size(18.dp))
                        }
                    }
                }
                if (installedApps.isNotEmpty()) {
                    Box {
                        OutlinedButton(
                            onClick = { gameMenu = true },
                            modifier = Modifier.fillMaxWidth().gamepadFocusRing(10.dp)
                        ) {
                            Icon(Icons.Outlined.SportsEsports, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(selectedGameName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.ArrowDropDown, null)
                        }
                        DropdownMenu(gameMenu, { gameMenu = false }) {
                            installedApps.forEach { (appId, name) ->
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = {
                                        selectedAppId = appId
                                        selectedGameName = name
                                        gameMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                if (targetFriend == null && friends.isNotEmpty()) {
                    Box {
                        OutlinedButton(
                            onClick = { friendMenu = true },
                            modifier = Modifier.fillMaxWidth().gamepadFocusRing(10.dp)
                        ) {
                            Icon(Icons.Outlined.PersonOutline, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                chosenFriend?.name ?: uiStr(R.string.steam_friends),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(Icons.Outlined.ArrowDropDown, null)
                        }
                        DropdownMenu(friendMenu, { friendMenu = false }) {
                            friends.forEach { f ->
                                DropdownMenuItem(
                                    text = { Text(f.name) },
                                    onClick = { chosenFriend = f; friendMenu = false }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = lobbyOrLink,
                    onValueChange = { lobbyOrLink = it },
                    singleLine = true,
                    label = { Text(uiStr(R.string.steam_invite_lobby_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = inviteLink,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Steam Invite", inviteLink))
                            Toast.makeText(context, uiStr(R.string.steam_invite_link_copied), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f).gamepadFocusRing(10.dp)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(uiStr(R.string.steam_invite_copy_link), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "$selectedGameName — $inviteLink")
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, uiStr(R.string.steam_invite_link))) }
                        },
                        modifier = Modifier.weight(1f).gamepadFocusRing(10.dp)
                    ) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(uiStr(R.string.steam_invite_share_link), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) }
        },
        confirmButton = {
            val recipient = chosenFriend
            Button(
                enabled = recipient != null && SteamSocial.enabled(context),
                onClick = {
                    if (recipient != null && SteamSocial.sendGameInvite(context, recipient.id, selectedAppId, selectedGameName, lobbyOrLink)) {
                        Toast.makeText(context, uiStr(R.string.steam_invite_sent, recipient.name), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(uiStr(R.string.steam_invite_send))
            }
        }
    )
}
