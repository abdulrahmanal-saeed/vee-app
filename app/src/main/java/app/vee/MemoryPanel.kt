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

    val labels = listOf("المحفوظ", "اسم بديل", "الكتابة", "استبعاد")
    val scopes = Style.entries.associate { it.name to it.title } + ("*" to "كل الأوضاع")
    fun label(pkg: String) = apps.find { it.pkg == pkg }?.label ?: Messenger.entries.find { it.pkg == pkg }?.title ?: pkg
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
            title = { Text("نسيان كل اللي اتعلمته؟", color = vc.text) },
            text = {
                Text(
                    "همسح الأسماء والعادات والاختيارات وأساليب الكتابة. هسيب الاستبعادات وإعداد التعلّم والملاحظات وسجل الإجراءات زي ما هم.",
                    color = vc.muted
                )
            },
            confirmButton = {
                TextButton(onClick = { save { it.wipe() }; reset(); wipe = false; section = 0 }) {
                    Text("مسح الذاكرة", color = vc.danger)
                }
            },
            dismissButton = { TextButton(onClick = { wipe = false }) { Text("رجوع") } }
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
                    Text("التعلّم المحلي", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(state.enabled, { on -> save { it.copy(enabled = on) }; reset(); section = 0 })
                }
                Text(
                    if (state.enabled) "بتعلّم من اختياراتك داخل Vee. بعد ٣ أيام في نفس الوضع ممكن أقترح التطبيق في «تطبيقاتي»."
                    else "التعلّم متوقف. المعلومات المحفوظة لسه متاحة لحد ما تمسحها.",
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
                                "لسه مفيش حاجة محفوظة. جرّب «افتكري واتس الشغل يعني واتساب بيزنس».",
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                    }
                } else {
                    items(state.items, key = { "${it.type}_${it.key}_${it.scope}_${it.value}" }) { m ->
                        val name = when (m.type) {
                            MemoryType.ALIAS -> "${m.key} ← ${label(m.value)}"
                            MemoryType.CHOICE -> "${Operation.valueOf(m.key).title} ← ${label(m.value)}"
                            MemoryType.TAB -> label(m.value)+" • "+m.key.substringAfter('|')+" • "+m.count+" أيام"
                            MemoryType.SEQUENCE -> "${label(m.firstApp)} ثم ${label(m.value)} • ${m.count} أيام"
                            MemoryType.ROUTINE -> "${label(m.value)} • ${m.count} أيام"
                            MemoryType.TONE -> "${Audience.valueOf(m.key).label} • ${state.tone(Audience.valueOf(m.key)).describe()}"
                        }
                        VeeCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                StatusPill(m.type.title, vc.subtle, vc.muted)
                            }
                            Text(
                                "${m.origin.title} • ${scopes[m.scope]}",
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                            if(m.type==MemoryType.ALIAS && m.previousPkg.isNotEmpty() && apps.any { it.pkg==m.previousPkg }){
                                TextButton(enabled=state.canLearn(m.previousPkg),onClick={save { it.undoAlias(m) }}){
                                    Text("رجّعي الاسم لـ "+label(m.previousPkg))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (m.type !in setOf(MemoryType.ROUTINE,MemoryType.SEQUENCE,MemoryType.TAB)) {
                                    TextButton(enabled = state.enabled, onClick = {
                                        reset(); editing = m
                                        if (m.type == MemoryType.TONE) { audience = Audience.valueOf(m.key); section = 2 }
                                        else { scope = m.scope; alias = if (m.type == MemoryType.ALIAS) m.key else ""; section = 1 }
                                    }) { Text("تعديل") }
                                }
                                TextButton(onClick = { save { it.forget(m) } }) { Text("نسيان", color = vc.danger) }
                            }
                        }
                    }
                    item(key = "wipe") {
                        OutlinedButton(
                            onClick = { wipe = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape
                        ) { Text("مسح كل الذاكرة", color = vc.danger) }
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
                                    label = { Text("الاسم اللي هتستخدمه") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                Text(
                                    "اختار اسم قصير من غير أسرار أو بيانات شخصية، وبعدين اضغط على التطبيق للحفظ.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = vc.muted
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    scopes.forEach { (id, title) ->
                                        FilterChip(scope == id, { scope = id }, { Text(title) })
                                    }
                                }
                            } else {
                                Text("تغيير اختيار ${Operation.valueOf(choice.key).title} • ${scopes[scope]}", style = MaterialTheme.typography.titleSmall)
                            }
                        } else {
                            Text(
                                "استبعاد تطبيق يمسح ارتباطاته وعاداته فورًا ويوقف التعلّم منه.",
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("ابحث عن تطبيق") },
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
                                    Text(if (blocked) "مستبعد" else if (!state.canLearn(a.pkg)) "غير متاح" else "حفظ")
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
                            "اختر نوع المستلم، واكتب مثال من أسلوبك من غير أسماء أو أرقام أو أسرار. بنحفظ النبرة والطول والتحية فقط.",
                            style = MaterialTheme.typography.bodySmall,
                            color = vc.muted
                        )
                        AudiencePicker(audience) { audience = it; sample = "" }
                        OutlinedTextField(
                            value = sample,
                            onValueChange = { sample = it.take(800) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("مثال تختاره بنفسك") },
                            minLines = 3,
                            shape = RoundedCornerShape(14.dp)
                        )
                        val tone = Tone.learn(audience, sample)
                        if (sample.isNotBlank() && tone == null) {
                            Text("راجع المثال واحذف أي أرقام أو بيانات حساسة", style = MaterialTheme.typography.bodySmall, color = vc.danger)
                        }
                        val preview = tone ?: state.tone(audience)
                        Text(preview.describe(), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        VeeCard(containerColor = vc.subtle) {
                            Text("معاينة اعتذار", style = MaterialTheme.typography.labelMedium, color = vc.muted)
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
                        ) { Text("حفظ السمات بدون نص المثال") }
                    }
                }
            }
        }
    }
}
