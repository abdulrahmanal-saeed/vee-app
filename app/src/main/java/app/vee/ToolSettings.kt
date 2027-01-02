package app.vee

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * شاشة إدارة الأدوات — تعرض سجل الأدوات مصنّف حسب المجال،
 * مع بحث وشارة مخاطر ومحدد موافقة ومفتاح تفعيل لكل أداة.
 * مستوحاة من شاشة Tool Management في FoneClaw.
 */

private fun ToolRisk.pillColors(vc: VeeColors): Pair<Color, Color> =
    when (this) {
        ToolRisk.SAFE -> vc.success to vc.success
        ToolRisk.SENSITIVE -> vc.warning to vc.warning
        ToolRisk.DESTRUCTIVE -> vc.danger to vc.danger
    }

@Composable
private fun ToolRow(tool: Tool, onChanged: () -> Unit) {
    val vc = LocalVeeColors.current
    val ctx = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val enabled = ToolCatalog.isEnabled(ctx, tool.id)
    val policy = ToolCatalog.policyFor(ctx, tool)
    val (pillBg, pillFg) = tool.risk.pillColors(vc)
    val planned = tool.status in setOf(ToolStatus.PLANNED,ToolStatus.UNVERIFIED)

    VeeCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = tr(tool.nameAr, tool.nameEn),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (planned) vc.muted else vc.text
                    )
                    StatusPill(
                        text = tr(tool.risk.ar, tool.risk.en),
                        container = pillBg.copy(alpha = 0.16f),
                        contentColor = pillFg,
                        dotColor = pillBg
                    )
                    if(tool.status==ToolStatus.HANDOFF)Text(tr("إكمال يدوي","Hand-off"),color=vc.muted)
                    if (planned) {
                        StatusPill(
                            text = if(tool.status==ToolStatus.UNVERIFIED)tr("قيد التحقق","Unverified") else tr("قريبًا", "Soon"),
                            container = vc.subtle,
                            contentColor = vc.muted
                        )
                    }
                }
                if (tool.permission.isNotEmpty()) {
                    Text(
                        text = tool.permission.substringAfterLast('.'),
                        style = MaterialTheme.typography.labelSmall,
                        color = vc.muted
                    )
                }
            }
            if(enabled && policy!=ToolPolicy.DENY && !planned && tool.id !in ExtraRequests.labels){
                TextButton(onClick={ctx.reviewTools(tool.id)}){Text(tr("خططي","Plan"))}
            }
            if(tool.id in ExtraRequests.labels && enabled && policy!=ToolPolicy.DENY){
                TextButton(onClick={ctx.extraTool(tool.id)}){ Text(tr("فتح","Open")) }
            }
            Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    ToolCatalog.setEnabled(ctx, tool.id, on)
                    onChanged()
                },
                enabled = !planned
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !planned) { menuOpen = true }
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = tr("الموافقة", "Approval"),
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
            Box {
                Text(
                    text = tr(policy.ar, policy.en),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (planned) vc.muted else vc.accent
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    ToolPolicy.entries.filter { tool.risk!=ToolRisk.DESTRUCTIVE || it==ToolPolicy.DENY || it==ToolPolicy.ASK_EVERY }.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(tr(p.ar, p.en)) },
                            onClick = {
                                ToolCatalog.setPolicy(ctx, tool.id, p)
                                menuOpen = false
                                onChanged()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ToolSettings() {
    val vc = LocalVeeColors.current
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var collapsed by remember { mutableStateOf(setOf<ToolDomain>()) }

    val tools = remember(query, tick) { ToolCatalog.search(query) }
    val grouped = remember(tools) { tools.groupBy { it.domain } }
    val enabledCount = remember(tick) { ToolCatalog.live().count { ToolCatalog.isEnabled(ctx,it.id) && ToolCatalog.policyFor(ctx,it)!=ToolPolicy.DENY } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "summary") {
            VeeCard {
                Text(
                    text = tr(
                        "الأدوات المفعّلة: $enabledCount / ${ToolCatalog.live().size}",
                        "Allowed tools: $enabledCount / ${ToolCatalog.live().size}"
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = vc.text
                )
                Text(
                    text = tr(
                        "السياسة للأوامر المحلية. الإكمال اليدوي بيحتاج خطوة منك. المهارات القديمة لها إعدادات منفصلة.",
                        "Policies apply to local commands. Hand-offs require your input. Existing skills have separate controls."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
            }
        }

        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(tr("ابحث في الأدوات", "Search tools")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            )
        }

        for (domain in ToolDomain.entries) {
            val domainTools = grouped[domain] ?: continue
            item(key = "hdr_${domain.name}") {
                SectionHeader(
                    title = tr(domain.ar, domain.en) + " • " + domainTools.size,
                    actionLabel = if (domain in collapsed) tr("عرض", "Show") else tr("طيّ", "Hide")
                ) {
                    collapsed = if (domain in collapsed) collapsed - domain else collapsed + domain
                }
            }
            if (domain !in collapsed) {
                items(domainTools, key = { it.id }) { tool ->
                    ToolRow(tool) { tick++ }
                }
            }
        }
    }
}
