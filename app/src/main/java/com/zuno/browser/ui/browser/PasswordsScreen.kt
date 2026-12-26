package com.zuno.browser.ui.browser

import com.zuno.browser.ui.AppIcons

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zuno.browser.browser.BrowserStore
import com.zuno.browser.browser.PasswordEntry
import com.zuno.browser.ui.BackTitleBar
import com.zuno.browser.ui.BigActionButton
import com.zuno.browser.ui.ExpressiveDialog
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.groupContainer
import com.zuno.browser.ui.luminousElasticClickable

/**
 * The password vault. Viewing it always needs a fresh device check: each time the screen opens and
 * again after Zuno comes back from the background. The decrypted entries may stay in memory for
 * autofill (see BrowserStore), but the list is only shown after the check passes here.
 */
@Composable
fun PasswordsScreen(store: BrowserStore, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val auth = rememberDeviceAuth("Unlock passwords", "Confirm it's you to open the vault")
    var authed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PasswordEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf<Set<String>>(emptySet()) }
    val canAuth = auth.available()

    fun unlock() = auth.authenticate {
        if (store.vaultUnlocked || store.unlockVault()) authed = true
        else store.message("Couldn't open the vault")
    }

    LaunchedEffect(Unit) { if (canAuth) unlock() }

    // Re-lock the view whenever Zuno leaves the foreground (but not for the auth prompt itself).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !auth.settling()) {
                authed = false
                revealed = emptySet()
                editing = null
                adding = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val open = authed && store.vaultUnlocked

    Column(
        Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        BackTitleBar("Passwords", onBack)

        if (!open) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                HeroShapes(outer = 200.dp, inner = 110.dp) {
                    Icon(AppIcons.Lock, null, Modifier.size(44.dp), tint = cs.onPrimary)
                }
                Spacer(Modifier.height(28.dp))
                Text("Vault locked", style = MaterialTheme.typography.displaySmallEmphasized, color = cs.onSurface, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (canAuth) "Unlock with your fingerprint, face, or screen lock to see saved logins."
                    else "Set a screen lock (PIN, pattern or password) in Android Settings to use the vault.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (canAuth) {
                    Spacer(Modifier.height(28.dp))
                    BigActionButton("Unlock", { unlock() }, Modifier.fillMaxWidth(), icon = AppIcons.Lock)
                }
            }
        } else {
            SearchField(query, { query = it }, "Search passwords")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "${store.passwordEntries.size} saved",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                if (store.passwordEntries.isNotEmpty()) {
                    DestructivePill("Remove all", AppIcons.DeleteSweep) { confirmClearAll = true }
                }
                SheetHeaderButton("Add", primary = true, icon = AppIcons.Add, onClick = { adding = true })
            }

            val q = query.trim()
            val shown = if (q.isEmpty()) store.passwordEntries.toList()
            else store.passwordEntries.filter { it.host.contains(q, true) || it.username.contains(q, true) }

            if (shown.isEmpty()) {
                val none = q.isEmpty() && store.passwordEntries.isEmpty()
                EmptyState(
                    AppIcons.Lock,
                    if (none) "No saved passwords" else "No matches",
                    if (none) "When you sign in somewhere, Zuno will offer to remember it here." else "Nothing matches \"$q\".",
                    Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown, key = { it.id }) { entry ->
                        val showPw = entry.id in revealed
                        val shape = RoundedCornerShape(24.dp)
                        Row(
                            Modifier.fillMaxWidth().clip(shape).background(groupContainer())
                                .luminousElasticClickable(shape = shape, onClick = { editing = entry })
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SiteBadge(entry.host, 44.dp, bitmap = store.faviconForHost(entry.host))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.username.ifBlank { entry.host },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (showPw) entry.password else entry.host,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            RowIconAction(
                                if (showPw) AppIcons.VisibilityOff else AppIcons.Visibility,
                                if (showPw) "Hide password" else "Show password",
                            ) { revealed = if (showPw) revealed - entry.id else revealed + entry.id }
                        }
                    }
                    item(key = "spacer") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                }
            }
        }
    }

    if (open && adding) {
        PasswordEditSheet(store, existing = null, onDismiss = { adding = false })
    }
    if (open) editing?.let { entry ->
        PasswordEditSheet(store, existing = entry, onDismiss = { editing = null })
    }
    if (confirmClearAll) {
        ExpressiveDialog(
            onDismiss = { confirmClearAll = false },
            icon = AppIcons.DeleteSweep,
            title = "Remove all passwords?",
            text = "Every saved login will be permanently deleted from the vault.",
            confirmLabel = "Remove all",
            dismissLabel = "Cancel",
            destructive = true,
            onConfirm = {
                store.clearVault()
                confirmClearAll = false
                store.message("Vault emptied")
            },
        )
    }
}

/** Add / edit one login as a Cancel · title · Save sheet. Existing entries get copy + delete. */
@Composable
private fun PasswordEditSheet(store: BrowserStore, existing: PasswordEntry?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var host by remember(existing?.id) { mutableStateOf(existing?.host.orEmpty()) }
    var username by remember(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember(existing?.id) { mutableStateOf(existing?.password.orEmpty()) }
    var showPassword by remember(existing?.id) { mutableStateOf(false) }
    var confirmDelete by remember(existing?.id) { mutableStateOf(false) }

    EditSheet(
        title = if (existing == null) "New login" else "Edit login",
        canSave = host.isNotBlank() && password.isNotEmpty(),
        onSave = {
            if (existing == null) store.addPasswordEntry(host, username, password)
            else store.updatePasswordEntry(existing.id, host, username, password)
            store.message("Login saved")
            onDismiss()
        },
        onDismiss = onDismiss,
    ) {
        LabeledField("Site", host, { host = it })
        LabeledField("Username", username, { username = it })
        LabeledField(
            "Password",
            password,
            { password = it },
            password = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                RowIconAction(
                    if (showPassword) AppIcons.VisibilityOff else AppIcons.Visibility,
                    if (showPassword) "Hide password" else "Show password",
                ) { showPassword = !showPassword }
            },
        )
        if (existing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetHeaderButton("Copy username", primary = false, icon = AppIcons.ContentCopy, onClick = {
                    copyToClipboard(context, existing.username)
                    store.message("Username copied")
                })
                SheetHeaderButton("Copy password", primary = false, icon = AppIcons.ContentCopy, onClick = {
                    copyToClipboard(context, existing.password)
                    store.message("Password copied")
                })
            }
            BigActionButton(
                "Delete login",
                { confirmDelete = true },
                Modifier.fillMaxWidth(),
                container = cs.errorContainer,
                content = cs.onErrorContainer,
                icon = AppIcons.Delete,
            )
        }
    }

    if (existing != null && confirmDelete) {
        ExpressiveDialog(
            onDismiss = { confirmDelete = false },
            icon = AppIcons.Delete,
            title = "Delete login?",
            text = "The saved login for ${existing.host} will be permanently removed.",
            confirmLabel = "Delete",
            dismissLabel = "Cancel",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                store.deletePasswordEntry(existing.id)
                store.message("Login deleted")
                onDismiss()
            },
        )
    }
}
