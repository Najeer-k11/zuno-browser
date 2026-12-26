package com.zuno.browser.ui.browser

import com.zuno.browser.ui.AppIcons

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zuno.browser.browser.PromptRequest
import com.zuno.browser.ui.SheetHeaderButton
import com.zuno.browser.ui.SheetShape
import com.zuno.browser.ui.ExpressiveDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import com.zuno.browser.ui.elasticClickable
import androidx.compose.ui.text.input.VisualTransformation
import java.util.Calendar
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/** Renders whichever web prompt is pending. [onDone] clears it from the store. */
@Composable
fun PromptHost(request: PromptRequest, onDone: () -> Unit) {
    fun finish(block: () -> Unit) { block(); onDone() }
    when (val p = request.prompt) {
        is AlertPrompt -> ExpressiveDialog(
            onDismiss = { finish { request.dismiss() } },
            icon = AppIcons.Info,
            title = p.title?.takeIf { it.isNotBlank() } ?: "This page says",
            text = p.message.orEmpty(),
            confirmLabel = "OK",
        )
        is ButtonPrompt -> ExpressiveDialog(
            onDismiss = { finish { request.complete(p.confirm(ButtonPrompt.Type.NEGATIVE)) } },
            icon = AppIcons.HelpOutline,
            title = p.title?.takeIf { it.isNotBlank() } ?: "This page asks",
            text = p.message.orEmpty(),
            confirmLabel = "OK",
            onConfirm = { finish { request.complete(p.confirm(ButtonPrompt.Type.POSITIVE)) } },
            dismissLabel = "Cancel",
        )
        is TextPrompt -> {
            var text by remember { mutableStateOf(p.defaultValue.orEmpty()) }
            val cs = MaterialTheme.colorScheme
            ExpressiveDialog(
                onDismiss = { finish { request.dismiss() } },
                icon = AppIcons.EditNote,
                title = p.title?.takeIf { it.isNotBlank() } ?: "This page asks",
                text = p.message?.takeIf { it.isNotBlank() },
                confirmLabel = "OK",
                onConfirm = { finish { request.complete(p.confirm(text)) } },
                dismissLabel = "Cancel",
            ) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .07f))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    BasicTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary), modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        is RepostConfirmPrompt -> ExpressiveDialog(
            onDismiss = { finish { request.complete(p.confirm(AllowOrDeny.DENY)) } },
            icon = AppIcons.Replay,
            title = "Resend data?",
            text = "This page needs to resend information you entered earlier. Repeating an order or payment is possible.",
            confirmLabel = "Resend",
            onConfirm = { finish { request.complete(p.confirm(AllowOrDeny.ALLOW)) } },
            dismissLabel = "Cancel",
        )
        is ChoicePrompt -> ChoiceSheet(p, request, onDone)
        is AuthPrompt -> AuthDialog(p, request, onDone)
        is ColorPrompt -> ColorPicker(p, request, onDone)
        is DateTimePrompt -> DateTimePicker(p, request, onDone)
        is FilePrompt -> FilePicker(p, request, onDone)
        else -> LaunchedEffect(p) { finish { request.dismiss() } }
    }
}

/** <select> and menus as an expressive bottom sheet. */
@Composable
private fun ChoiceSheet(p: ChoicePrompt, request: PromptRequest, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val multiple = p.type == ChoicePrompt.Type.MULTIPLE
    val flat = remember(p) {
        buildList {
            fun add(choices: Array<out ChoicePrompt.Choice>, depth: Int) {
                choices.forEach { c ->
                    if (c.separator) return@forEach
                    add(c to depth)
                    c.items?.let { add(it, depth + 1) }
                }
            }
            add(p.choices, 0)
        }
    }
    val selected = remember(p) { mutableStateListOf<String>().apply { addAll(flat.filter { it.first.selected }.map { it.first.id }) } }
    ModalBottomSheet(
        onDismissRequest = { request.dismiss(); onDone() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SheetShape,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SheetHeaderButton("Cancel", primary = false, onClick = { request.dismiss(); onDone() })
                Text(p.title?.takeIf { it.isNotBlank() } ?: "Choose", style = MaterialTheme.typography.titleLargeEmphasized, color = cs.onSurface)
                if (multiple) {
                    SheetHeaderButton("Done", primary = true, icon = AppIcons.Check, onClick = { request.complete(p.confirm(selected.toTypedArray())); onDone() })
                } else Spacer(Modifier.width(80.dp))
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainerHigh),
            ) {
                items(flat, key = { it.first.id + it.second }) { (c, depth) ->
                    val isGroup = c.items != null
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .elasticClickable(enabled = !c.disabled && !isGroup) {
                                if (multiple) {
                                    if (c.id in selected) selected.remove(c.id) else selected.add(c.id)
                                } else {
                                    request.complete(p.confirm(c)); onDone()
                                }
                            }
                            .padding(start = 16.dp + 16.dp * depth, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isGroup) {
                            Text(c.label.uppercase(), style = MaterialTheme.typography.labelLargeEmphasized, color = cs.onSurfaceVariant)
                        } else {
                            if (multiple) Checkbox(checked = c.id in selected, onCheckedChange = null, enabled = !c.disabled)
                            else RadioButton(selected = c.selected, onClick = null, enabled = !c.disabled)
                            Spacer(Modifier.width(12.dp))
                            Text(c.label, style = MaterialTheme.typography.bodyLarge, color = if (c.disabled) cs.onSurface.copy(alpha = .38f) else cs.onSurface)
                        }
                    }
                }
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            Spacer(Modifier.width(16.dp))
        }
    }
}

@Composable
private fun FilePicker(p: FilePrompt, request: PromptRequest, onDone: () -> Unit) {
    val context = LocalContext.current
    val multiple = p.type == FilePrompt.Type.MULTIPLE
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) request.complete(p.confirm(context, uri)) else request.dismiss()
        onDone()
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) request.complete(p.confirm(context, uris.toTypedArray())) else request.dismiss()
        onDone()
    }
    LaunchedEffect(p) {
        val types = p.mimeTypes?.filter { it.isNotBlank() }?.map { if (it.startsWith(".")) "*/*" else it }?.ifEmpty { null }?.toTypedArray() ?: arrayOf("*/*")
        runCatching { if (multiple) many.launch(types) else single.launch(types) }
            .onFailure { request.dismiss(); onDone() }
    }
}

/** HTTP-auth prompt (<input> credentials via 401): username + password fields on the standard dialog. */
@Composable
private fun AuthDialog(p: AuthPrompt, request: PromptRequest, onDone: () -> Unit) {
    fun finish(block: () -> Unit) { block(); onDone() }
    var user by remember(p) { mutableStateOf(p.authOptions?.username.orEmpty()) }
    var pass by remember(p) { mutableStateOf(p.authOptions?.password.orEmpty()) }
    val passwordOnly = (p.authOptions?.flags ?: 0) and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
    ExpressiveDialog(
        onDismiss = { finish { request.dismiss() } },
        icon = AppIcons.Lock,
        title = p.title?.takeIf { it.isNotBlank() } ?: "Sign in",
        text = p.message?.takeIf { it.isNotBlank() },
        confirmLabel = "Sign in",
        onConfirm = { finish { request.complete(if (passwordOnly) p.confirm(pass) else p.confirm(user, pass)) } },
        dismissLabel = "Cancel",
    ) {
        if (!passwordOnly) {
            PromptTextField(user, { user = it }, "Username", password = false)
            Spacer(Modifier.height(10.dp))
        }
        PromptTextField(pass, { pass = it }, "Password", password = true)
    }
}

/** <input type=color>: HSV sliders + preview, seeded from the field's default/predefined values. */
@Composable
private fun ColorPicker(p: ColorPrompt, request: PromptRequest, onDone: () -> Unit) {
    fun finish(block: () -> Unit) { block(); onDone() }
    val hsv0 = remember(p) { androidColorToHsv(parseAndroidColor(p.defaultValue)) }
    var hue by remember(p) { mutableFloatStateOf(hsv0?.get(0) ?: 0f) }
    var sat by remember(p) { mutableFloatStateOf(hsv0?.get(1) ?: 1f) }
    var bri by remember(p) { mutableFloatStateOf(hsv0?.get(2) ?: 1f) }
    val argb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, bri))
    val cs = MaterialTheme.colorScheme
    ExpressiveDialog(
        onDismiss = { finish { request.dismiss() } },
        icon = AppIcons.Palette,
        title = p.title?.takeIf { it.isNotBlank() } ?: "Choose color",
        confirmLabel = "OK",
        onConfirm = {
            val hex = "#%02x%02x%02x".format(AndroidColor.red(argb), AndroidColor.green(argb), AndroidColor.blue(argb))
            finish { request.complete(p.confirm(hex)) }
        },
        dismissLabel = "Cancel",
    ) {
        Box(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                .background(androidx.compose.ui.graphics.Color(argb)),
        )
        Spacer(Modifier.height(8.dp))
        Text("Hue", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
        Text("Saturation", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..1f)
        Text("Brightness", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        Slider(value = bri, onValueChange = { bri = it }, valueRange = 0f..1f)
        p.predefinedValues?.takeIf { it.isNotEmpty() }?.let { values ->
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                values.mapNotNull { parseAndroidColor(it) }.take(10).forEach { c ->
                    Box(
                        Modifier.size(30.dp).clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Color(c))
                            .elasticClickable {
                                val hsv = androidColorToHsv(c)
                                if (hsv != null) { hue = hsv[0]; sat = hsv[1]; bri = hsv[2] }
                            },
                    )
                }
            }
        }
    }
}

private fun parseAndroidColor(s: String?): Int? =
    if (s.isNullOrBlank()) null else runCatching { AndroidColor.parseColor(s) }.getOrNull()

private fun androidColorToHsv(argb: Int?): FloatArray? {
    if (argb == null) return null
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argb, hsv)
    return hsv
}

private fun parseYmd(s: String?): Triple<Int, Int, Int>? =
    s?.substringBefore('T')?.split('-')?.takeIf { it.size >= 3 }?.let { parts ->
        runCatching { Triple(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()) }.getOrNull()
    }

private fun parseHm(s: String?): Pair<Int, Int>? =
    s?.split(':')?.takeIf { it.size >= 2 }?.let { parts ->
        runCatching { parts[0].toInt() to parts[1].toInt() }.getOrNull()
    }

private fun ymdMillis(y: Int, m: Int, d: Int): Long {
    val c = Calendar.getInstance()
    c.clear()
    c.set(y, m - 1, d)
    return c.timeInMillis
}

private fun fmtYmd(y: Int, m: Int, d: Int) = "%04d-%02d-%02d".format(y, m, d)

/**
 * <input type=date/time/month/week/datetime-local>. Platform pickers for date/time (they handle
 * min/max and locale), a small steppers dialog for month/week which Android has no picker for.
 */
@Composable
private fun DateTimePicker(p: DateTimePrompt, request: PromptRequest, onDone: () -> Unit) {
    if (p.type != DateTimePrompt.Type.DATE && p.type != DateTimePrompt.Type.DATETIME_LOCAL &&
        p.type != DateTimePrompt.Type.TIME
    ) {
        MonthWeekDialog(p, request, onDone)
        return
    }
    val context = LocalContext.current
    // Platform dialogs live outside composition: tie them to it, so a prompt the page withdraws
    // (navigation, Gecko dismissal) takes its picker down and a late tap can't answer — or
    // close — whatever prompt is showing by then.
    DisposableEffect(p) {
        var active = true
        var shown: android.app.Dialog? = null
        fun done(value: String?) {
            if (!active) return
            active = false
            if (value != null) request.complete(p.confirm(value)) else request.dismiss()
            onDone()
        }
        val now = Calendar.getInstance()
        val is24h = android.text.format.DateFormat.is24HourFormat(context)
        fun showTime(defaultHm: String?, onPicked: (String) -> Unit) {
            val def = parseHm(defaultHm) ?: (now.get(Calendar.HOUR_OF_DAY) to now.get(Calendar.MINUTE))
            shown = TimePickerDialog(
                context,
                { _, hh, min -> onPicked("%02d:%02d".format(hh, min)) },
                def.first, def.second, is24h,
            ).apply { setOnCancelListener { done(null) } }.also { it.show() }
        }
        if (p.type == DateTimePrompt.Type.TIME) {
            showTime(p.defaultValue) { done(it) }
        } else {
            val def = parseYmd(p.defaultValue)
            val dateTime = p.type == DateTimePrompt.Type.DATETIME_LOCAL
            shown = DatePickerDialog(
                context,
                { _, yy, mm0, dd ->
                    val date = fmtYmd(yy, mm0 + 1, dd)
                    if (!dateTime) done(date)
                    else showTime(p.defaultValue?.substringAfter('T', "")) { done(date + "T" + it) }
                },
                def?.first ?: now.get(Calendar.YEAR),
                (def?.second ?: (now.get(Calendar.MONTH) + 1)) - 1,
                def?.third ?: now.get(Calendar.DAY_OF_MONTH),
            ).apply {
                parseYmd(p.minValue)?.let { datePicker.minDate = ymdMillis(it.first, it.second, it.third) }
                parseYmd(p.maxValue)?.let { datePicker.maxDate = ymdMillis(it.first, it.second, it.third) }
                setOnCancelListener { done(null) }
            }.also { it.show() }
        }
        onDispose {
            active = false
            shown?.dismiss() // dismiss() doesn't fire the cancel listener
        }
    }
}

/** Current ISO-8601 week (Monday start, week 1 holds Jan 4) — what HTML "YYYY-Www" values use. */
private fun isoWeekNow(): Int = Calendar.getInstance().apply {
    firstDayOfWeek = Calendar.MONDAY
    minimalDaysInFirstWeek = 4
    timeInMillis = System.currentTimeMillis()
}.get(Calendar.WEEK_OF_YEAR)

/** Month / week inputs: year stepper plus month grid (or week stepper), formatted per HTML spec. */
@Composable
private fun MonthWeekDialog(p: DateTimePrompt, request: PromptRequest, onDone: () -> Unit) {
    fun finish(block: () -> Unit) { block(); onDone() }
    val isMonth = p.type == DateTimePrompt.Type.MONTH
    val now = Calendar.getInstance()
    val defParts = p.defaultValue?.split('-')
    var year by remember(p) { mutableIntStateOf(defParts?.firstOrNull()?.toIntOrNull() ?: now.get(Calendar.YEAR)) }
    var month by remember(p) {
        mutableIntStateOf(defParts?.getOrNull(1)?.takeIf { isMonth }?.toIntOrNull() ?: (now.get(Calendar.MONTH) + 1))
    }
    var week by remember(p) {
        // Week values are "YYYY-Www": the week number is the second part, after its "W".
        mutableIntStateOf(defParts?.getOrNull(1)?.removePrefix("W")?.toIntOrNull() ?: isoWeekNow())
    }
    ExpressiveDialog(
        onDismiss = { finish { request.dismiss() } },
        icon = AppIcons.DateRange,
        title = if (isMonth) "Choose month" else "Choose week",
        confirmLabel = "OK",
        onConfirm = {
            val value = if (isMonth) "%04d-%02d".format(year, month) else "%04d-W%02d".format(year, week)
            finish { request.complete(p.confirm(value)) }
        },
        dismissLabel = "Cancel",
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { year = (year - 1).coerceAtLeast(1900) }) { Text("−") }
            Text("$year", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { year = (year + 1).coerceAtMost(2100) }) { Text("+") }
        }
        if (isMonth) {
            val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            monthNames.chunked(4).forEach { rowMonths ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    rowMonths.forEach { name ->
                        val m = monthNames.indexOf(name) + 1
                        TextButton(onClick = { month = m }) {
                            Text(
                                name,
                                color = if (m == month) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                style = if (m == month) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { week = (week - 1).coerceAtLeast(1) }) { Text("−") }
                Text("Week $week", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { week = (week + 1).coerceAtMost(53) }) { Text("+") }
            }
        }
    }
}

@Composable
private fun PromptTextField(value: String, onChange: (String) -> Unit, hint: String, password: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primary.copy(alpha = .07f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(hint, style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
                    }
                    inner()
                }
            },
        )
    }
}
