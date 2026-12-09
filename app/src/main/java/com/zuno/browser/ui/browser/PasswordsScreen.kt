package com.zuno.browser.ui.browser

import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.zuno.browser.browser.BrowserStore
import com.zuno.browser.browser.PasswordEntry
import com.zuno.browser.browser.hostOf
import com.zuno.browser.ui.BackTitleBar
import com.zuno.browser.ui.BigActionButton
import com.zuno.browser.ui.ExpressiveDialog
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.groupContainer
import com.zuno.browser.ui.luminousElasticClickable

/**
 * The password vault: biometric-gated on open, searchable, with add/edit/delete.
 * Entries only exist in plaintext while the vault is unlocked (see BrowserStore).
 */
@Composable
fun PasswordsScreen(store: BrowserStore, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val activity = LocalActivity.current
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PasswordEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun unlock() {
        val act = activity ?: return
        promptBiometric(act) {
            if (!store.unlockVault()) store.message("Couldn't open the vault")
        }
    }

    LaunchedEffect(Unit) {
        if (!store.vaultUnlocked && activity != null && canBiometricAuth(activity)) unlock()
    }

    Column(
        Modifier.fillMaxSize().background(cs.background).windowInsetsPadding(WindowInsets.statusBars),
    ) {
        BackTitleBar("Passwords", onBack)

        if (!store.vaultUnlocked) {
            val canAuth = activity != null && canBiometricAuth(activity)
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(84.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Lock, null, Modifier.size(40.dp), tint = cs.onPrimaryContainer) }
                Spacer(Modifier.height(20.dp))
                Text("Vault locked", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onSurface)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (canAuth) "Unlock with your fingerprint, face, or device PIN to see saved logins."
                    else "Set up a fingerprint, face, or PIN in Android Settings to use the vault.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (canAuth) {
                    Spacer(Modifier.height(24.dp))
                    BigActionButton("Unlock", { unlock() }, Modifier.width(220.dp))
                }
            }
        } else {
            SearchField(query, { query = it }, "Search passwords")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${store.passwordEntries.size} saved",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (store.passwordEntries.isNotEmpty()) {
                    val shape = RoundedCornerShape(20.dp)
                    Row(
                        Modifier.height(40.dp).clip(shape).background(cs.errorContainer)
                            .luminousElasticClickable(shape = shape, onClick = { confirmClearAll = true })
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, null, tint = cs.onErrorContainer, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Remove all", style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onErrorContainer)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                SheetHeaderButton("Add login", primary = true, icon = Icons.Rounded.Add, onClick = { adding = true })
            }

            val q = query.trim()
            val shown = if (q.isEmpty()) store.passwordEntries.toList()
            else store.passwordEntries.filter { it.host.contains(q, true) || it.username.contains(q, true) }

            if (shown.isEmpty()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(72.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Lock, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer) }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        if (q.isEmpty() && store.passwordEntries.isEmpty()) "No saved passwords" else "No matches",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (q.isEmpty() && store.passwordEntries.isEmpty()) "When you sign in somewhere, Zuno will offer to remember it here."
                        else "Nothing matches \"$q\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(shown, key = { it.id }) { entry ->
                        val showPw = entry.id in revealed
                        val shape = RoundedCornerShape(20.dp)
                        Row(
                            Modifier.fillMaxWidth().clip(shape).background(groupContainer())
                                .luminousElasticClickable(shape = shape, onClick = { editing = entry })
                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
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
                            Box(
                                Modifier.size(42.dp).clip(CircleShape)
                                    .luminousElasticClickable(shape = CircleShape, onClick = {
                                        revealed = if (showPw) revealed - entry.id else revealed + entry.id
                                    })
                                    .semantics { contentDescription = if (showPw) "Hide password" else "Show password" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (showPw) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                    item(key = "spacer") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                }
            }
        }
    }

    if (adding) {
        PasswordEditDialog(store, existing = null, onDismiss = { adding = false })
    }
    editing?.let { entry ->
        PasswordEditDialog(store, existing = entry, onDismiss = { editing = null })
    }
    if (confirmClearAll) {
        ExpressiveDialog(
            onDismiss = { confirmClearAll = false },
            icon = Icons.Outlined.DeleteSweep,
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

/** Add/edit one login. Existing entries get copy + delete actions inside the dialog. */
@Composable
private fun PasswordEditDialog(store: BrowserStore, existing: PasswordEntry?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var host by remember(existing?.id) { mutableStateOf(existing?.host.orEmpty()) }
    var username by remember(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember(existing?.id) { mutableStateOf(existing?.password.orEmpty()) }
    var showPassword by remember(existing?.id) { mutableStateOf(false) }

    ExpressiveDialog(
        onDismiss = onDismiss,
        icon = Icons.Outlined.Lock,
        title = if (existing == null) "Add login" else "Edit login",
        confirmLabel = "Save",
        dismissLabel = "Cancel",
        onConfirm = {
            if (host.isBlank() || password.isBlank()) {
                store.message("Enter a site and a password")
                return@ExpressiveDialog
            }
            if (existing == null) {
                store.addPasswordEntry(host, username, password)
                store.message("Login saved")
            } else {
                store.updatePasswordEntry(existing.id, host, username, password)
                store.message("Login saved")
            }
            onDismiss()
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            VaultField("Site", host) { host = it }
            VaultField("Username", username) { username = it }
            VaultField("Password", password, password = true, visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation()) { password = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("Show password" to showPassword).forEach { (label, checked) ->
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = checked, onCheckedChange = { showPassword = it })
                }
            }
            if (existing != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetHeaderButton("Copy username", primary = false, icon = Icons.Outlined.ContentCopy, onClick = {
                        copyToClipboard(context, existing.username)
                        store.message("Username copied")
                    })
                    SheetHeaderButton("Copy password", primary = false, icon = Icons.Outlined.ContentCopy, onClick = {
                        copyToClipboard(context, existing.password)
                        store.message("Password copied")
                    })
                }
                BigActionButton(
                    "Delete login",
                    { store.deletePasswordEntry(existing.id); store.message("Login deleted"); onDismiss() },
                    Modifier.fillMaxWidth(),
                    container = cs.errorContainer,
                    content = cs.onErrorContainer,
                    icon = Icons.Rounded.Delete,
                )
            }
        }
    }
}

/** Labelled borderless field inside vault dialogs (address-bar style). */
@Composable
private fun VaultField(
    label: String,
    value: String,
    password: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onChange: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(label.uppercase(), style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .07f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                visualTransformation = visualTransformation,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = if (password) {
                    androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                } else {
                    androidx.compose.foundation.text.KeyboardOptions.Default
                },
            )
        }
    }
}

private fun canBiometricAuth(activity: Activity): Boolean {
    if (Build.VERSION.SDK_INT < 28) return false
    val bm = activity.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return false
    val authenticators = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
        android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
    return bm.canAuthenticate(authenticators) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
}

private fun promptBiometric(activity: Activity, onSuccess: () -> Unit) {
    if (Build.VERSION.SDK_INT < 28) return
    val executor = ContextCompat.getMainExecutor(activity)
    val builder = android.hardware.biometrics.BiometricPrompt.Builder(activity)
        .setTitle("Unlock passwords")
        .setSubtitle("Confirm it's you to open the vault")
    if (Build.VERSION.SDK_INT >= 30) {
        builder.setAllowedAuthenticators(
            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
    } else {
        @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
    }
    builder.build().authenticate(
        android.os.CancellationSignal(),
        executor,
        object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
        },
    )
}
