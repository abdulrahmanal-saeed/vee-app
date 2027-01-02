package app.vee

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudiencePicker(selected: Audience, onSelect: (Audience) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Audience.entries.forEach { a -> FilterChip(selected == a, { onSelect(a) }, { Text(a.label) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Main.MemoryPanel() {
    val vc = LocalVeeColors.current
    var state by remember { mutableStateOf(book()) }
    val apps = installedApps(this)
    var section by remember { mutableIntStateOf(0) }
    var alias by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("*") }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var audience by remember { mutableStateOf(Audience.FRIEND) }
    var sample by remember { mutableStateOf("") }
    var wipe by remember { mutableStateOf(false) }

    val labels = listOf(tr("المحفوظ", "Saved"), tr("اسم بديل", "Other name"), tr("الكتابة", "Writing"), tr("استبعاد", "Exclude"))
    val scopes = Style.entries.associate { it.name to it.label } + ("*" to tr("كل الأوضاع", "All modes"))
    fun label(pkg: String) = apps.find { it.pkg == pkg }?.label ?: Messenger.entries.find { it.pkg == pkg }?.title?.let(::shown) ?: pkg
    fun save(fn: (MemoryBook) -> MemoryBook) { state = changeBook(fn) }
    fun reset() { editing = null; alias = ""; scope = "*"; query = ""; sample = "" }

    DisposableEffect(Unit) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "veeMemory1") state = book()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    if (wipe) {
        AlertDialog(
            onDismissRequest = { wipe = false },
            containerColor = vc.card,
            title = { Text(tr("نسيان كل اللي اتعلمته؟", "Forget everything I learned?"), color = vc.text) },
            text = {
                Text(
                    tr("همسح الأسماء والعادات والاختيارات وأساليب الكتابة. هسيب الاستبعادات وإعداد التعلّم والملاحظات وسجل الإجراءات زي ما هم.", "I'll erase names, habits, choices and writing styles. Exclusions, the learning setting, notes and the activity log stay as they are."),
                    color = vc.muted
                )
            },
            confirmButton = {
                TextButton(onClick = { save { it.wipe() }; reset(); wipe = false; section = 0 }) {
                    Text(tr("مسح الذاكرة", "Erase memory"), color = vc.danger)
                }
            },
            dismissButton = { TextButton(onClick = { wipe = false }) { Text(tr("رجوع", "Back")) } }
        )
    }

    val choice = editing?.takeIf { it.type == MemoryType.CHOICE }
    val filteredApps = remember(apps, state.excluded, query, section, alias, choice) {
        val all = if (section == 3) apps + state.excluded.filter { pkg -> apps.none { it.pkg == pkg } }.map { Installed(it, it) } else apps
        all.filter { it.label.contains(query, true) || it.pkg.contains(query, true) }
            .filter { a ->
                section == 3 ||
                    (choice?.key != "CHAT" && Spoken.normalized(alias) != "واتس الشغل") ||
                    Messenger.entries.any { it.pkg == a.pkg }
            }
            .sortedByDescending { it.pkg in state.excluded }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            VeeCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("التعلّم المحلي", "On-phone learning"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(state.enabled, { on -> save { it.copy(enabled = on) }; reset(); section = 0 })
                }
                Text(
                    if (state.enabled) tr("بتعلّم من اختياراتك داخل Vee. بعد ٣ أيام في نفس الوضع ممكن أقترح التطبيق في «تطبيقاتي».", "I learn from your choices inside Vee. After 3 days in the same mode I may suggest the app in My apps.")
                    else tr("التعلّم متوقف. المعلومات المحفوظة لسه متاحة لحد ما تمسحها.", "Learning is off. What's saved stays until you erase it."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEachIndexed { i, title ->
                        FilterChip(selected = section == i, onClick = { reset(); section = i }, label = { Text(title) })
                    }
                }
            }
        }

        when (section) {
            0 -> {
                if (state.items.isEmpty()) {
                    item(key = "empty") {
                        VeeCard {
                            Text(
                                tr("لسه مفيش حاجة محفوظة. جرّب «افتكري واتس الشغل يعني واتساب بيزنس».", "Nothing saved yet. Try: remember work WhatsApp means WhatsApp Business."),
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                    }
                } else {
                    items(state.items, key = { "${it.type}_${it.key}_${it.scope}_${it.value}" }) { m ->
                        val name = when (m.type) {
                            MemoryType.ALIAS -> "${m.key} ← ${label(m.value)}"
                            MemoryType.CHOICE -> "${shown(Operation.valueOf(m.key).title)} ← ${label(m.value)}"
                            MemoryType.ROUTE -> RouteLearning.decode(m.key).orEmpty().joinToString(" ← "){label(it.pkg)+" "+it.request.term.replace(RouteLearning.SLOT,"بحث متغيّر")}+" • "+m.count+tr(" أيام"," days")
                            MemoryType.TOOL -> m.key.split("+").joinToString(" ← "){ToolCatalog.byId(it)?.nameAr ?: it}+" • "+m.count+tr(" أيام"," days")
                            MemoryType.SEARCH -> tr("بحث عن ","Search for ")+m.key.substringAfter('|')+" • "+label(m.value)+" • "+m.count+tr(" أيام"," days")
                            MemoryType.TAB -> label(m.value)+" • "+m.tabDescription()+" • "+m.count+tr(" أيام", " days")
                            MemoryType.SEQUENCE -> tr("${label(m.firstApp)} ثم ${label(m.value)} • ${m.count} أيام", "${label(m.firstApp)} then ${label(m.value)} • ${m.count} days")
                            MemoryType.ROUTINE -> tr("${label(m.value)} • ${m.count} أيام", "${label(m.value)} • ${m.count} days")
                            MemoryType.TONE -> "${Audience.valueOf(m.key).label} • ${state.tone(Audience.valueOf(m.key)).describe()}"
                        }
                        VeeCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                StatusPill(shown(m.type.title), vc.subtle, vc.muted)
                            }
                            Text(
                                "${shown(m.origin.title)} • ${scopes[m.scope]}",
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                            if(m.type==MemoryType.ALIAS && m.previousPkg.isNotEmpty() && apps.any { it.pkg==m.previousPkg }){
                                TextButton(enabled=state.canLearn(m.previousPkg),onClick={save { it.undoAlias(m) }}){
                                    Text(tr("رجّعي الاسم لـ ", "Point the name back to ")+label(m.previousPkg))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (m.type !in setOf(MemoryType.ROUTINE,MemoryType.SEQUENCE,MemoryType.TAB,MemoryType.SEARCH,MemoryType.TOOL,MemoryType.ROUTE)) {
                                    TextButton(enabled = state.enabled, onClick = {
                                        reset(); editing = m
                                        if (m.type == MemoryType.TONE) { audience = Audience.valueOf(m.key); section = 2 }
                                        else { scope = m.scope; alias = if (m.type == MemoryType.ALIAS) m.key else ""; section = 1 }
                                    }) { Text(tr("تعديل", "Edit")) }
                                }
                                TextButton(onClick = { save { it.forget(m) } }) { Text(tr("نسيان", "Forget"), color = vc.danger) }
                            }
                        }
                    }
                    item(key = "wipe") {
                        OutlinedButton(
                            onClick = { wipe = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape
                        ) { Text(tr("مسح كل الذاكرة", "Erase all memory"), color = vc.danger) }
                    }
                }
            }
            1, 3 -> {
                item(key = "form") {
                    VeeCard {
                        if (section == 1) {
                            if (choice == null) {
                                OutlinedTextField(
                                    value = alias,
                                    onValueChange = { alias = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(tr("الاسم اللي هتستخدمه", "The name you'll use")) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                Text(
                                    tr("اختار اسم قصير من غير أسرار أو بيانات شخصية، وبعدين اضغط على التطبيق للحفظ.", "Pick a short name with no secrets or personal data, then tap the app to save."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = vc.muted
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    scopes.forEach { (id, title) ->
                                        FilterChip(scope == id, { scope = id }, { Text(title) })
                                    }
                                }
                            } else {
                                Text(tr("تغيير اختيار ${Operation.valueOf(choice.key).title} • ${scopes[scope]}", "Change choice for ${shown(Operation.valueOf(choice.key).title)} • ${scopes[scope]}"), style = MaterialTheme.typography.titleSmall)
                            }
                        } else {
                            Text(
                                tr("استبعاد تطبيق يمسح ارتباطاته وعاداته فورًا ويوقف التعلّم منه.", "Excluding an app erases its links and habits at once and stops learning from it."),
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("ابحث عن تطبيق", "Search for an app")) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
                items(filteredApps, key = { it.pkg }) { a ->
                    val blocked = a.pkg in state.excluded
                    VeeCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(a.label, style = MaterialTheme.typography.titleSmall)
                                LtrText(a.pkg, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                            }
                            if (section == 3) {
                                Checkbox(blocked, { on -> save { it.exclude(a.pkg, on) } })
                            } else {
                                FilledTonalButton(
                                    enabled = state.canLearn(a.pkg) && (choice != null || MemoryBook.validAlias(alias)),
                                    shape = CircleShape,
                                    onClick = {
                                        save { b ->
                                            if (choice != null) b.prefer(Operation.valueOf(choice.key), choice.scope, a.pkg, Origin.CHANGE)
                                            else (editing?.takeUnless { it.scope==scope && it.key==Spoken.normalized(alias) }?.let { b.forget(it) } ?: b).alias(alias, a.pkg, if (editing == null) Origin.USER else Origin.CHANGE, scope)
                                        }
                                        reset(); section = 0
                                    }
                                ) {
                                    Text(if (blocked) tr("مستبعد", "Excluded") else if (!state.canLearn(a.pkg)) tr("غير متاح", "Not available") else tr("حفظ", "Save"))
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                item(key = "tone") {
                    VeeCard {
                        Text(
                            tr("اختر نوع المستلم، واكتب مثال من أسلوبك من غير أسماء أو أرقام أو أسرار. بنحفظ النبرة والطول والتحية فقط.", "Pick the kind of recipient and write an example in your style with no names, numbers or secrets. I keep only the tone, length and greeting."),
                            style = MaterialTheme.typography.bodySmall,
                            color = vc.muted
                        )
                        AudiencePicker(audience) { audience = it; sample = "" }
                        OutlinedTextField(
                            value = sample,
                            onValueChange = { sample = it.take(800) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("مثال تختاره بنفسك", "An example you choose")) },
                            minLines = 3,
                            shape = RoundedCornerShape(14.dp)
                        )
                        val tone = Tone.learn(audience, sample)
                        if (sample.isNotBlank() && tone == null) {
                            Text(tr("راجع المثال واحذف أي أرقام أو بيانات حساسة", "Check the example and remove any numbers or sensitive data"), style = MaterialTheme.typography.bodySmall, color = vc.danger)
                        }
                        val preview = tone ?: state.tone(audience)
                        Text(preview.describe(), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        VeeCard(containerColor = vc.subtle) {
                            Text(tr("معاينة اعتذار", "Apology preview"), style = MaterialTheme.typography.labelMedium, color = vc.muted)
                            Text(preview.apology(), style = MaterialTheme.typography.titleSmall)
                        }
                        Button(
                            enabled = tone != null && state.enabled,
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (tone != null) {
                                    save { it.learnTone(audience, tone, Origin.SAMPLE) }
                                    reset(); section = 0
                                }
                            }
                        ) { Text(tr("حفظ السمات بدون نص المثال", "Save the style without the example text")) }
                    }
                }
            }
        }
    }
}
