package app.vee

import android.content.Context

/**
 * سجل الأدوات المركزي — مصدر الحقيقة الواحد لكل قدرات Vee.
 * كل أداة ليها: اسم، تصنيف مخاطر، سياسة موافقة افتراضية، المجال، الصلاحية، وحالة التنفيذ.
 * النموذج مستوحى من FoneClaw لكن مبسّط (3 مستويات مخاطر بدل 5).
 */

enum class ToolRisk(val ar: String, val en: String) {
    SAFE("آمن", "Safe"),
    SENSITIVE("حساس", "Sensitive"),
    DESTRUCTIVE("مدمر", "Destructive")
}

enum class ToolPolicy(val ar: String, val en: String) {
    AUTO("سماح على طول", "Allow always"),
    ASK_EVERY("اسأل كل مرة", "Ask every time"),
    ASK_ONCE("اسأل مرة للجلسة", "Ask once per session"),
    DENY("مرفوض", "Deny")
}

enum class ToolDomain(val ar: String, val en: String) {
    DEVICE("حالة الجهاز", "Device status"),
    NETWORK("واي فاي وبلوتوث", "Wi-Fi & Bluetooth"),
    AUDIO("الصوت", "Audio"),
    SYSTEM("إعدادات النظام", "System settings"),
    SCREEN("الشاشة", "Screen"),
    CAMERA("الكاميرا والصور", "Camera & photos"),
    APPS("التطبيقات والمتجر", "Apps & store"),
    COMM("الاتصالات", "Communication"),
    CALENDAR("التقويم", "Calendar"),
    MAIL("البريد", "Mail"),
    NOTES("المذكرات والمهام", "Notes & tasks"),
    LOCATION("الموقع والسفر", "Location & travel"),
    NOTIFY("الإشعارات", "Notifications"),
    WEB("الويب", "Web"),
    SKILLS("المهارات والأتمتة", "Skills & automation")
}

enum class ToolStatus { PLANNED, LIVE, HANDOFF, UNVERIFIED }

data class Tool(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val risk: ToolRisk,
    val policy: ToolPolicy,
    val domain: ToolDomain,
    val permission: String = "",
    val status: ToolStatus = ToolStatus.PLANNED
)

object ToolCatalog {
    // اختصار للتسجيل — السياسة الافتراضية تتحدد من المخاطر تلقائيًا لو متمرّرش
    private fun t(
        id: String, ar: String, en: String, risk: ToolRisk, domain: ToolDomain,
        policy: ToolPolicy? = null, permission: String = "", status: ToolStatus = ToolStatus.PLANNED
    ) = Tool(
        id = id, nameAr = ar, nameEn = en, risk = risk,
        policy = policy ?: if (risk == ToolRisk.SAFE) ToolPolicy.AUTO else ToolPolicy.ASK_EVERY,
        domain = domain, permission = permission, status = status
    )

    private fun s(id: String, ar: String, en: String, risk: ToolRisk, domain: ToolDomain, permission: String = "") =
        t(id, ar, en, risk, domain, permission = permission, status = ToolStatus.LIVE)

    private fun planned(id: String, ar: String, en: String, risk: ToolRisk, domain: ToolDomain, permission: String = "") =
        t(id, ar, en, risk, domain, permission = permission, status = ToolStatus.PLANNED)

    private val delegated=setOf("wifi_forget","wifi_set_enabled","wifi_disconnect","open_bluetooth","close_bluetooth",
        "system_settings_set_eye_comfort","camera_take_photo","play_store_install","play_store_open_app_page",
        "send_to_sms_message","phone_dial","contacts_create","calendar_create_event","calendar_update_event",
        "calendar_delete_event","mail_send","web_fetch","web_search","shopping_compare","map_navigate",
        "alarm_modify_alarm","alarm_set_alarm","screenshot_open","screenshot_open_latest","location_search_nearby_place",
        "calendar_open_event","system_settings_open_battery_optimization_entry","system_settings_open_battery_saver_settings","system_settings_open_date_time_settings","system_settings_open_hotspot_entry","system_settings_open_location_entry","play_store_check_app")
    val all: List<Tool> = listOf(
        s("accept_skill_proposal", "قبول اقتراح مهارة", "Accept skill proposal", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("reject_skill_proposal", "رفض اقتراح مهارة", "Reject skill proposal", ToolRisk.DESTRUCTIVE, ToolDomain.SKILLS),
        s("list_skill_proposals", "اقتراحات المهارات", "List skill proposals", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("load_skill_detail", "تفاصيل مهارة", "Load skill detail", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("preview_skill_import", "معاينة استيراد مهارة", "Preview skill import", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("rollback_skill", "استرجاع مهارة", "Rollback skill", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("save_skill_draft", "حفظ مسودة مهارة", "Save skill draft", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("plugin_search", "بحث الإضافات المحلية", "Plugin search", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("plugin_request_install", "تثبيت إضافة محلية", "Plugin request install", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("calendar_local_events", "أحداث التقويم المحلي", "Calendar local events", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.READ_CALENDAR"),
        s("calendar_open_event", "فتح حدث بالرقم", "Calendar open event", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.READ_CALENDAR"),
        s("travel_plan_append_days", "زودي أيام للرحلة", "Travel plan append days", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("travel_plan_read", "اقري خطة سفر", "Travel plan read", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("travel_plan_exists", "تحققي من خطة سفر", "Travel plan exists", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("scheduled_task_run_now", "تشغيل مهمة دلوقتي", "Scheduled task run now", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("scheduled_task_set_enabled", "تفعيل أو إيقاف مهمة", "Scheduled task set enabled", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("scheduled_task_update", "تعديل مهمة مجدولة", "Scheduled task update", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("system_settings_open_battery_optimization_entry", "افتحي تحسين البطارية", "System settings open battery optimization entry", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("system_settings_open_battery_saver_settings", "افتحي توفير الطاقة", "System settings open battery saver settings", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("system_settings_open_date_time_settings", "افتحي التاريخ والوقت", "System settings open date time settings", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("system_settings_open_hotspot_entry", "افتحي نقطة الاتصال", "System settings open hotspot entry", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("system_settings_open_location_entry", "افتحي إعدادات الموقع", "System settings open location entry", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("purchase_query", "استعلام ميزانية المحاكاة", "Purchase query", ToolRisk.SENSITIVE, ToolDomain.DEVICE),
        s("purchase_recommendations", "اقتراحات ميزانية المحاكاة", "Purchase recommendations", ToolRisk.SENSITIVE, ToolDomain.DEVICE),
        // ── حالة الجهاز (موجود جزئيًا) ──────────────────────────────
        s("device_battery_status", "حالة البطارية", "Battery status", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("device_storage_status", "مساحة التخزين", "Storage space", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("device_time_status", "قراءة الوقت", "Read time", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("alarm_set_alarm", "ضبط منبه", "Set alarm", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.SET_ALARM"),
        s("map_navigate", "بدء ملاحة", "Start navigation", ToolRisk.SENSITIVE, ToolDomain.LOCATION),
        s("launch_app", "فتح تطبيق", "Open app", ToolRisk.SENSITIVE, ToolDomain.APPS),
        s("input_text", "كتابة نص", "Type text", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("scroll", "تمرير الشاشة", "Scroll screen", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("tap_node", "نقر عنصر", "Tap element", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("get_screen_info", "قراءة الشاشة", "Read screen", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),

        // ── حالة الجهاز (جديد) ──────────────────────────────────────
        s("device_health_check", "فحص صحة الجهاز", "Device health check", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("device_memory_status", "حالة الذاكرة", "Memory status", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("device_network_status", "حالة الشبكة", "Network status", ToolRisk.SAFE, ToolDomain.DEVICE, "android.permission.ACCESS_NETWORK_STATE"),
        s("device_permission_status", "حالة الصلاحيات", "Permission status", ToolRisk.SAFE, ToolDomain.DEVICE),
        s("device_app_permission_audit", "تدقيق صلاحيات التطبيقات", "App permission audit", ToolRisk.SENSITIVE, ToolDomain.DEVICE, "android.permission.QUERY_ALL_PACKAGES"),
        s("device_app_sensitive_audit", "التطبيقات ذات الصلاحيات الحساسة", "Sensitive permission audit", ToolRisk.SENSITIVE, ToolDomain.DEVICE, "android.permission.QUERY_ALL_PACKAGES"),
        s("device_app_activity_snapshot", "التطبيقات النشطة", "Active apps snapshot", ToolRisk.SENSITIVE, ToolDomain.DEVICE, "android.permission.PACKAGE_USAGE_STATS"),
        s("device_hidden_app_check", "فحص التطبيقات المخفية", "Hidden app check", ToolRisk.SENSITIVE, ToolDomain.DEVICE, "android.permission.QUERY_ALL_PACKAGES"),

        // ── واي فاي ─────────────────────────────────────────────────
        s("wifi_status", "حالة الواي فاي", "Wi-Fi status", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.ACCESS_WIFI_STATE"),
        s("wifi_scan_networks", "مسح شبكات واي فاي", "Scan Wi-Fi networks", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.NEARBY_WIFI_DEVICES"),
        s("wifi_configured_networks", "الشبكات المحفوظة", "Saved Wi-Fi networks", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.ACCESS_WIFI_STATE"),
        s("wifi_set_enabled", "تشغيل/إيقاف واي فاي", "Toggle Wi-Fi", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.CHANGE_WIFI_STATE"),
        s("wifi_connect", "اتصال بشبكة", "Connect to Wi-Fi", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.CHANGE_WIFI_STATE"),
        s("wifi_disconnect", "قطع اتصال واي فاي", "Disconnect Wi-Fi", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.CHANGE_WIFI_STATE"),
        s("wifi_forget", "نسيان شبكة من الإعدادات", "Forget Wi-Fi in Settings", ToolRisk.DESTRUCTIVE, ToolDomain.NETWORK, "android.permission.CHANGE_WIFI_STATE"),

        // ── بلوتوث ──────────────────────────────────────────────────
        s("bluetooth_state", "حالة البلوتوث", "Bluetooth state", ToolRisk.SAFE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),
        s("bluetooth_nearby_devices", "الأجهزة القريبة", "Nearby Bluetooth devices", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_SCAN"),
        s("bluetooth_paired_devices", "الأجهزة المقترنة", "Paired Bluetooth devices", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),
        s("bluetooth_connected_devices", "الأجهزة المتصلة", "Connected Bluetooth devices", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),
        s("bluetooth_pair_device", "اقتران جهاز", "Pair Bluetooth device", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),
        s("open_bluetooth", "فتح البلوتوث", "Open Bluetooth", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),
        s("close_bluetooth", "إغلاق البلوتوث", "Close Bluetooth", ToolRisk.SENSITIVE, ToolDomain.NETWORK, "android.permission.BLUETOOTH_CONNECT"),

        // ── الصوت ───────────────────────────────────────────────────
        s("volume_adjust_stream", "رفع/خفض الصوت", "Adjust volume", ToolRisk.SENSITIVE, ToolDomain.AUDIO),
        s("volume_status", "مستوى الصوت", "Volume level", ToolRisk.SAFE, ToolDomain.AUDIO),
        s("volume_set_stream", "ضبط صوت قناة", "Set stream volume", ToolRisk.SENSITIVE, ToolDomain.AUDIO),
        s("volume_set_stream_muted", "كتم قناة", "Mute stream", ToolRisk.SENSITIVE, ToolDomain.AUDIO),

        s("volume_set_ringer_mode", "وضع الرنين", "Ringer mode", ToolRisk.SENSITIVE, ToolDomain.AUDIO, "android.permission.ACCESS_NOTIFICATION_POLICY"),
        s("volume_set_all_streams_muted", "كتم كل الأصوات", "Mute all", ToolRisk.SENSITIVE, ToolDomain.AUDIO),

        // ── كشاف و DND ومنبه ────────────────────────────────────────
        s("alarm_modify_alarm", "تعديل منبه", "Modify alarm", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("flashlight_status", "حالة الكشاف", "Flashlight status", ToolRisk.SAFE, ToolDomain.SYSTEM, "android.permission.CAMERA"),
        s("flashlight_set_enabled", "تشغيل/إيقاف الكشاف", "Set flashlight", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.CAMERA"),
        s("flashlight_toggle", "تبديل الكشاف", "Toggle flashlight", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.CAMERA"),
        s("dnd_status", "حالة عدم الإزعاج", "DND status", ToolRisk.SAFE, ToolDomain.SYSTEM, "android.permission.ACCESS_NOTIFICATION_POLICY"),
        s("dnd_set_mode", "ضبط عدم الإزعاج", "Set DND mode", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.ACCESS_NOTIFICATION_POLICY"),
        s("dnd_open_policy_access_settings", "إذن عدم الإزعاج", "DND policy access", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),

        // ── إعدادات النظام ──────────────────────────────────────────
        s("system_settings_status", "حالة إعدادات النظام", "System settings status", ToolRisk.SAFE, ToolDomain.SYSTEM),
        s("system_settings_set_brightness", "ضبط السطوع", "Set brightness", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_font_scale", "حجم الخط", "Font scale", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_screen_timeout", "مهلة الشاشة", "Screen timeout", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_auto_rotate", "التدوير التلقائي", "Auto rotate", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_user_rotation", "تثبيت الاتجاه", "Lock rotation", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_touch_sounds", "أصوات اللمس", "Touch sounds", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_haptic_feedback", "الاهتزاز", "Haptic feedback", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.WRITE_SETTINGS"),
        s("system_settings_set_eye_comfort", "راحة العين", "Eye comfort", ToolRisk.SENSITIVE, ToolDomain.SYSTEM),
        s("system_panel_open", "فتح لوحة النظام", "Open system panel", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("system_panel_open_notifications", "فتح الإشعارات", "Open notifications", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("system_panel_open_quick_settings", "فتح الإعدادات السريعة", "Open quick settings", ToolRisk.SENSITIVE, ToolDomain.SYSTEM, "android.permission.BIND_ACCESSIBILITY_SERVICE"),

        // ── الشاشة ──────────────────────────────────────────────────
        s("cross_app_read_screen", "قراءة شاشة تطبيق", "Cross-app read screen", ToolRisk.SAFE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("screen_run_segment", "تنفيذ سلسلة عمليات", "Run screen segment", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),
        s("screen_ime_enter", "زر إدخال لوحة المفاتيح", "IME enter", ToolRisk.SENSITIVE, ToolDomain.SCREEN, "android.permission.BIND_ACCESSIBILITY_SERVICE"),

        // ── كاميرا ولقطات ───────────────────────────────────────────
        s("camera_take_photo", "التقاط صورة", "Take photo", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "android.permission.CAMERA"),
        s("camera_open_latest_photo", "فتح آخر صورة", "Open latest photo", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "android.permission.READ_MEDIA_IMAGES"),
        s("camera_open_photo", "فتح صورة", "Open photo", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "android.permission.READ_MEDIA_IMAGES"),
        s("screenshot_take", "التقاط لقطة شاشة", "Take screenshot", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "MediaProjection"),
        s("screenshot_open_latest", "فتح آخر لقطة", "Open latest screenshot", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "android.permission.READ_MEDIA_IMAGES"),
        s("screenshot_open", "فتح لقطة", "Open screenshot", ToolRisk.SENSITIVE, ToolDomain.CAMERA, "android.permission.READ_MEDIA_IMAGES"),

        // ── متجر التطبيقات ──────────────────────────────────────────
        s("play_store_check_app", "التحقق من تطبيق", "Check app on Play", ToolRisk.SAFE, ToolDomain.APPS, "android.permission.INTERNET"),
        s("play_store_open_app_page", "فتح صفحة تطبيق", "Open app page", ToolRisk.SENSITIVE, ToolDomain.APPS),
        s("play_store_install", "تثبيت تطبيق", "Install app", ToolRisk.SENSITIVE, ToolDomain.APPS, "android.permission.BIND_ACCESSIBILITY_SERVICE"),

        // ── الاتصالات ───────────────────────────────────────────────
        s("sms_list", "قراءة الرسائل", "Read SMS", ToolRisk.SENSITIVE, ToolDomain.COMM, "android.permission.READ_SMS"),
        s("send_to_sms_message", "مسودة وإرسال من تطبيق الرسائل", "Review SMS in Messages", ToolRisk.SENSITIVE, ToolDomain.COMM),
        s("call_log_list", "سجل المكالمات", "Call log", ToolRisk.SENSITIVE, ToolDomain.COMM, "android.permission.READ_CALL_LOG"),
        s("phone_dial", "طلب رقم", "Dial number", ToolRisk.SENSITIVE, ToolDomain.COMM),
        s("contacts_list", "جهات الاتصال", "Contacts list", ToolRisk.SENSITIVE, ToolDomain.COMM, "android.permission.READ_CONTACTS"),
        s("contacts_create", "إضافة جهة اتصال", "Create contact", ToolRisk.SENSITIVE, ToolDomain.COMM, "android.permission.WRITE_CONTACTS"),

        // ── التقويم ─────────────────────────────────────────────────
        s("calendar_list_calendars", "قائمة التقويمات", "List calendars", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.READ_CALENDAR"),
        s("calendar_list_events", "أحداث التقويم", "Calendar events", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.READ_CALENDAR"),
        s("calendar_search_events", "بحث في الأحداث", "Search events", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.READ_CALENDAR"),
        s("calendar_create_event", "إنشاء موعد", "Create event", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.WRITE_CALENDAR"),
        s("calendar_update_event", "تعديل موعد", "Update event", ToolRisk.SENSITIVE, ToolDomain.CALENDAR, "android.permission.WRITE_CALENDAR"),
        s("calendar_delete_event", "حذف موعد", "Delete event", ToolRisk.DESTRUCTIVE, ToolDomain.CALENDAR, "android.permission.WRITE_CALENDAR"),

        // ── البريد ──────────────────────────────────────────────────
        s("mail_account_list", "حسابات البريد", "Mail accounts", ToolRisk.SENSITIVE, ToolDomain.MAIL),
        s("mail_account_save", "حفظ حساب بريد", "Save mail account", ToolRisk.SENSITIVE, ToolDomain.MAIL),
        s("mail_list", "قائمة الرسائل", "Mail list", ToolRisk.SENSITIVE, ToolDomain.MAIL),
        s("mail_read", "قراءة رسالة", "Read mail", ToolRisk.SENSITIVE, ToolDomain.MAIL),
        s("mail_send", "مسودة بريد", "Draft mail", ToolRisk.SENSITIVE, ToolDomain.MAIL),
        s("mail_delete", "حذف رسالة", "Delete mail", ToolRisk.DESTRUCTIVE, ToolDomain.MAIL),

        // ── المذكرات والمهام ────────────────────────────────────────
        s("memo_create", "إنشاء مذكرة", "Create memo", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("memo_list", "عرض المذكرات", "List memos", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("memo_search", "بحث في المذكرات", "Search memos", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("memo_update", "تعديل مذكرة", "Update memo", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("memo_mark_done", "إتمام مذكرة", "Complete memo", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("memo_delete", "حذف مذكرة", "Delete memo", ToolRisk.DESTRUCTIVE, ToolDomain.NOTES),
        s("scheduled_task_list", "المهام المجدولة", "Scheduled tasks", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("scheduled_task_create", "إنشاء مهمة مجدولة", "Create scheduled task", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("scheduled_task_delete", "حذف مهمة مجدولة", "Delete scheduled task", ToolRisk.DESTRUCTIVE, ToolDomain.NOTES),
        s("workflow_save", "حفظ أتمتة", "Save workflow", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("workflow_list", "قائمة الأتمتة", "List workflows", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("workflow_delete", "حذف أتمتة", "Delete workflow", ToolRisk.DESTRUCTIVE, ToolDomain.NOTES),
        s("voice_memo_read", "قراءة مذكرة صوتية", "Read voice memo", ToolRisk.SENSITIVE, ToolDomain.NOTES),
        s("voice_memo_update", "تسجيل أو تغيير المذكرة", "Record or replace voice memo", ToolRisk.SENSITIVE, ToolDomain.NOTES),

        // ── الموقع والسفر ───────────────────────────────────────────
        s("get_location", "الموقع الحالي", "Current location", ToolRisk.SENSITIVE, ToolDomain.LOCATION, "android.permission.ACCESS_FINE_LOCATION"),
        s("location_search_nearby_place", "أماكن قريبة", "Nearby places", ToolRisk.SENSITIVE, ToolDomain.LOCATION, "android.permission.ACCESS_FINE_LOCATION"),
        s("get_installed_map_apps", "تطبيقات الخرائط", "Map apps", ToolRisk.SAFE, ToolDomain.LOCATION),
        s("travel_plan_list", "خطط السفر", "Travel plans", ToolRisk.SENSITIVE, ToolDomain.LOCATION),
        s("travel_plan_create", "إنشاء خطة سفر", "Create travel plan", ToolRisk.SENSITIVE, ToolDomain.LOCATION),
        s("travel_plan_update", "تعديل خطة سفر", "Update travel plan", ToolRisk.SENSITIVE, ToolDomain.LOCATION),

        // ── الإشعارات ───────────────────────────────────────────────
        s("sysinfo_query", "ملخص الإشعارات", "Notification summary", ToolRisk.SENSITIVE, ToolDomain.NOTIFY),
        s("sysinfo_thread", "سياق إشعار", "Notification thread", ToolRisk.SENSITIVE, ToolDomain.NOTIFY),
        s("sysinfo_mark_reviewed", "تعليم كمُراجع", "Mark reviewed", ToolRisk.SENSITIVE, ToolDomain.NOTIFY),
        s("sysinfo_delete", "حذف إشعار", "Delete notification", ToolRisk.DESTRUCTIVE, ToolDomain.NOTIFY),

        // ── الويب ───────────────────────────────────────────────────
        s("web_search", "بحث ويب", "Web search", ToolRisk.SENSITIVE, ToolDomain.WEB, "android.permission.INTERNET"),
        s("web_fetch", "جلب صفحة", "Fetch page", ToolRisk.SENSITIVE, ToolDomain.WEB, "android.permission.INTERNET"),
        s("shopping_compare", "مقارنة أسعار", "Compare prices", ToolRisk.SENSITIVE, ToolDomain.WEB, "android.permission.INTERNET"),

        // ── المهارات ────────────────────────────────────────────────
        s("list_skills", "قائمة المهارات", "List skills", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("add_skill", "إضافة مهارة", "Add skill", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("update_skill", "تعديل مهارة", "Update skill", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("remove_skill", "حذف مهارة", "Remove skill", ToolRisk.DESTRUCTIVE, ToolDomain.SKILLS),
        s("enable_skill", "تفعيل مهارة", "Enable skill", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("disable_skill", "تعطيل مهارة", "Disable skill", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("shortcut_save_agent_prompt", "اختصار بطلب وكيل", "Save agent shortcut", ToolRisk.SENSITIVE, ToolDomain.SKILLS),
        s("shortcut_save_direct_tool", "اختصار أداة مباشرة", "Save tool shortcut", ToolRisk.SENSITIVE, ToolDomain.SKILLS)
    ).map { tool ->
        when(tool.id){
            in delegated -> tool.copy(status=ToolStatus.HANDOFF)
            else -> tool
        }
    }

    fun available(ctx:Context,id:String):Boolean {
        val tool=byId(id) ?: return false
        return tool.status in setOf(ToolStatus.LIVE,ToolStatus.HANDOFF) && isEnabled(ctx,tool.id) && policyFor(ctx,tool)!=ToolPolicy.DENY
    }
    fun byId(id: String): Tool? {
        val key=if(id=="foneclaw_permission_status")"device_permission_status" else id
        return all.firstOrNull { it.id == key }
    }
    fun byDomain(domain: ToolDomain): List<Tool> = all.filter { it.domain == domain }
    fun domains(): List<ToolDomain> = ToolDomain.entries.filter { d -> all.any { it.domain == d } }
    fun live(): List<Tool> = all.filter { it.status in setOf(ToolStatus.LIVE,ToolStatus.HANDOFF) }
    fun search(query: String): List<Tool> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter { it.nameAr.lowercase().contains(q) || it.nameEn.lowercase().contains(q) || it.id.lowercase().contains(q) }
    }

    /** هل الأداة مفعّلة من إعدادات المستخدم؟ */
    fun isEnabled(ctx: Context, id: String): Boolean = ctx.prefs.getBoolean("tool_en_$id", true)

    fun setEnabled(ctx: Context, id: String, on: Boolean) {
        ToolGate.reset()
        if(id=="sysinfo_query")NotificationLog.clear()
        ctx.prefs.edit().putBoolean("tool_en_$id", on).apply()
    }

    /** سياسة الموافقة الفعلية — تفضيل المستخدم لو موجود، غير كده الافتراضية. */
    fun policyFor(ctx: Context, tool: Tool): ToolPolicy {
        val saved = ctx.prefs.getString("tool_pol_${tool.id}", null)
            ?.let { runCatching { ToolPolicy.valueOf(it) }.getOrNull() }
        return saved ?: tool.policy
    }

    fun setPolicy(ctx: Context, id: String, policy: ToolPolicy) {
        ToolGate.reset()
        if(id=="sysinfo_query")NotificationLog.clear()
        ctx.prefs.edit().putString("tool_pol_$id", policy.name).apply()
    }
}
