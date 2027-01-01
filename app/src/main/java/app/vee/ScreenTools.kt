package app.vee

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/**
 * أدوات الشاشة المستقلة — الموجة 2.
 * قراءة/نقر/كتابة/تمرير/إدخال في التطبيق اللي قدام، بأمان (غير محظور وغير مستبعد ومشفر).
 * بتتنادى من LocalControls.localControl بعد deviceTool.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.readScreen(): Reply {
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول» عشان أقرا الشاشة", "Enable Accessibility so I can read the screen"))
    val (pkg, tree) = svc.captureForeground() ?: return fail(tr("مش قادرة أقرا الشاشة دي", "I can't read this screen"))
    val snapshot = UiLookup.buildRedactedSnapshot(
        pkg = pkg, screenHint = tree.headerText, rawNodes = tree.rawNodes, excludedPackages = book().excluded
    ) ?: return fail(tr("الشاشة دي محمية أو مستبعدة", "This screen is protected or excluded"))
    val items = snapshot.nodes
        .filter { it.text.isNotBlank() || it.desc.isNotBlank() }
        .take(15)
        .map { it.text.ifBlank { it.desc } }
        .filter { it.isNotBlank() }
    val summary = items.joinToString(" • ")
    return if (summary.isBlank()) {
        Reply(tr("الشاشة فاضية أو مفيش نص مقروء", "The screen is empty or has no readable text"), Mood.Speaking)
    } else {
        Reply(tr("على الشاشة: ", "On screen: ") + summary, Mood.Speaking)
    }
}

private fun Context.tapScreen(query: String): Reply {
    if (query.isBlank()) return fail(tr("قولي أدوس على إيه", "Tell me what to tap"))
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول» عشان أدوس", "Enable Accessibility so I can tap"))
    val (pkg, tree) = svc.captureForeground() ?: return fail(tr("مش قادرة أشوف الشاشة", "I can't see the screen"))
    val node = tree.rawNodes.singleOrNull { n ->
        n.visible && n.enabled && n.clickable && !n.editable && !n.toggle && !n.password &&
        listOf(n.text,n.desc).any { it.isNotBlank() && Spoken.normalized(it)==Spoken.normalized(query) }
    }
        ?: return fail(tr("مش لاقية عنصر «$query» على الشاشة", "I can't find \"$query\" on the screen"))
    return if (UiDriver.tap(tree.nodeMap[node.nodeId])) {
        Reply(tr("دست على «$query»", "Tapped \"$query\""), Mood.Wink)
    } else {
        fail(tr("مش قادرة أدوس على «$query»", "I can't tap \"$query\""))
    }
}

private fun Context.typeScreen(text: String): Reply {
    if (text.isBlank()) return fail(tr("قولي أكتب إيه", "Tell me what to type"))
    if (UiLookup.hasSensitiveOrBidi(text)) return fail(tr("النص ده حساس ومش هكتبه", "That text is sensitive and I won't type it"))
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول» عشان أكتب", "Enable Accessibility so I can type"))
    val (pkg, tree) = svc.captureForeground() ?: return fail(tr("مش قادرة أشوف الشاشة", "I can't see the screen"))
    val editable = tree.rawNodes.singleOrNull { it.editable && it.enabled && it.visible }
    val info = editable?.let { tree.nodeMap[it.nodeId] }
        ?: return fail(tr("مفيش خانة كتابة في الشاشة دي", "There's no text field on this screen"))
    return if (info.refresh() && info.text.isNullOrBlank() && UiDriver.typeText(this, info, text)) {
        Reply(tr("كتبت النص", "Typed the text"), Mood.Wink)
    } else {
        fail(tr("مش قادرة أكتب النص", "I can't type the text"))
    }
}

private fun Context.scrollScreen(direction: String): Reply {
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول» عشان أمرر", "Enable Accessibility so I can scroll"))
    val (pkg, tree) = svc.captureForeground() ?: return fail(tr("مش قادرة أشوف الشاشة", "I can't see the screen"))
    val scrollable = ScreenFind.listFor(pkg,tree.rawNodes,direction)
    val info = scrollable?.let { tree.nodeMap[it.nodeId] }
    return if (UiDriver.scroll(info, direction)) {
        Reply(tr("مرّرت الشاشة", "Scrolled the screen"), Mood.Wink)
    } else {
        fail(tr("مش قادرة أمرر الشاشة", "I can't scroll the screen"))
    }
}

private fun Context.imeEnter(): Reply {
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول» عشان أبعث", "Enable Accessibility so I can submit"))
    val (pkg, tree) = svc.captureForeground() ?: return fail(tr("مش قادرة أشوف الشاشة", "I can't see the screen"))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return fail(tr("مش مدعوم على الإصدار ده", "Not supported on this OS"))
    val editable = tree.rawNodes.singleOrNull { it.editable && it.enabled && it.visible }
    val info = editable?.let { tree.nodeMap[it.nodeId] }
        ?: return fail(tr("مفيش خانة كتابة عشان أبعث", "No text field to submit"))
    return if (runCatching { info.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) }.getOrDefault(false)) {
        Reply(tr("طلبت تنفيذ زر الإدخال، راجع النتيجة", "Requested Enter. Check the result."), Mood.Wink)
    } else {
        fail(tr("مش قادرة أبعث الإدخال", "I can't submit"))
    }
}

fun Context.screenTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // قراءة الشاشة
    if (line in setOf("اقرا الشاشه", "اقرا الشاشة", "اقرئي الشاشة", "شوف الشاشه", "شوف الشاشة", "وصف الشاشه", "وصف الشاشة") ||
        line.contains("ايه اللي على الشاشه") || line.contains("ايه اللي على الشاشة") ||
        line.contains("ايه على الشاشه") || line.contains("ايه على الشاشة") ||
        line.contains("شوف ايه على الشاشه") || line.contains("شوف ايه على الشاشة")
    ) {
        return guarded("get_screen_info", command) { readScreen() }
    }

    // الإدخال (IME enter)
    if (line in setOf("دوس انتر", "اضغط انتر", "اعمل انتر", "دوس enter", "اضغط enter")) {
        return guarded("screen_ime_enter", command) { imeEnter() }
    }

    // التمرير
    val scrollDown = line in setOf("مرر لتحت", "مرر للتحت", "انزلي", "انزل", "مرر تحت", "اسكرول لتحت") || line.contains("مرر لتحت") || line.contains("انزل")
    val scrollUp = line in setOf("مرر لفوق", "مرر للفوق", "اطلعي", "اطلع", "مرر فوق", "اسكرول لفوق") || line.contains("مرر لفوق") || line.contains("اطلع")
    if (scrollDown || scrollUp) {
        return guarded("scroll", command) { scrollScreen(if (scrollUp) "up" else "down") }
    }

    // النقر
    val tap = Regex("""^(?:دوس|اضغط|ادوس|اعملي كليك|اعمل كليك|كليك)(?: +علي | +على | +ع | +)(.+)$""").find(line)
    if (tap != null) return guarded("tap_node", command) { tapScreen(tap.groupValues[1].trim()) }

    // الكتابة
    val type = Regex("""^(?:اكتب|اكتبي|اكتبيلي)(?: +)(.+)$""").find(line)
    if (type != null) return guarded("input_text", command) { typeScreen(Spoken.commandText(command).substringAfter(" ").trim()) }

    return null
}
