# جرد Tool Management على Android

مراجعة Vee 0.53 (58) • ١٤٠ من أول ١٤١ معرّف مطابقين بالاسم، وfoneclaw_permission_status له اسم بديل في Vee هو device_permission_status. حالة الصفوف في الجدول تخص تحقق الهاتف. [تسليم 0.53](OPENCODE-0.53.md) بيوضح حدود المطابقة الوظيفية، خصوصًا الميزانية التجريبية والإضافات المحلية والاختصارات الداخلية. اختبار GuideLibraryTest.inventory بيقارن الأسماء عند البناء.

FoneClaw 0.4.8 (50) على Galaxy A15. ظهرت ١٤١ من ١٤١ مفعّلة، ووضع الموافقة Follow tool policy. حالة السماح بالأداة منفصلة عن إذن أندرويد. تصنيف المخاطر والسياسة من تعريفات السجل الافتراضية، مش قراءة لكل تخصيص للمستخدم. ما اتغيّرش أي مفتاح.

المقارنة مع ملفات FoneClaw-Reference بتاريخ ٢ يناير ٢٠٢٧. استخرجنا ١٦٠ معرّفًا مميزًا مع المخاطر والسياسة من تعريفات vf2 في نفس [بصمة الحزمة](foneclaw-internals.md). ٨٩ معرّفًا ظهروا بالنص. علامة ≈ تعني مطابقة وصفية بالوظيفة والمجموعة والترتيب لـ٥٢ عنوانًا. أيقونة أو اسم وصفي زي Open a photo مش دليل قاطع على اسم الدالة. الجزء الأخير فيه ١٩ معرّفًا لم نطابق لهم صفًا مستقلًا.

| المخاطر | الواجهة حسب المطابقة | كل السجل | السياسة الافتراضية |
|---|---:|---:|---|
| LOW | 28 | 34 | AUTO |
| SENSITIVE_READ | 37 | 44 | REQUIRE_APPROVAL |
| DEVICE_CONTROL | 55 | 59 | REQUIRE_APPROVAL |
| EXTERNAL_EFFECT | 12 | 12 | REQUIRE_APPROVAL |
| DESTRUCTIVE | 9 | 11 | REQUIRE_APPROVAL |

السياسات الافتراضية في السجل ٣٤ تلقائي و١٢٦ بموافقة. في الواجهة حسب المطابقة ٢٨ و١١٣. الاختيار DENY متاح ضمن قيم السياسة. أي سياسة تخص Vee تحتاج مراجعة منفصلة. [تعليمات التنفيذ والمتابعة](OPENCODE-tools.md).

## الجهاز والنظام • 54

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 1 | `alarm_modify_alarm` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 2 | `alarm_set_alarm` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 3 | `bluetooth_connected_devices` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 4 | `bluetooth_nearby_devices` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 5 | `bluetooth_pair_device` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 6 | `bluetooth_paired_devices` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 7 | `bluetooth_state` | نفس المعرّف | LOW | AUTO | مطلوب |
| 8 | `close_bluetooth` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 9 | `device_app_activity_snapshot` | ≈ Recent app activity | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 10 | `device_app_permission_audit` | ≈ App permissions | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 11 | `device_app_sensitive_audit` | ≈ Sensitive app permissions | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 12 | `device_battery_status` | ≈ Check battery status | LOW | AUTO | مطلوب |
| 13 | `device_health_check` | ≈ Device Health | LOW | AUTO | مطلوب |
| 14 | `device_hidden_app_check` | ≈ Hidden apps | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 15 | `device_memory_status` | ≈ Memory | LOW | AUTO | مطلوب |
| 16 | `device_network_status` | ≈ Network connection | LOW | AUTO | مطلوب |
| 17 | `device_storage_status` | ≈ Storage | LOW | AUTO | مطلوب |
| 18 | `device_time_status` | ≈ Check date and time | LOW | AUTO | مطلوب |
| 19 | `dnd_open_policy_access_settings` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 20 | `dnd_set_mode` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 21 | `dnd_status` | ≈ Do Not Disturb | LOW | AUTO | مطلوب |
| 22 | `flashlight_set_enabled` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 23 | `flashlight_status` | ≈ Flashlight | LOW | AUTO | مطلوب |
| 24 | `flashlight_toggle` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 25 | `foneclaw_permission_status` | نفس المعرّف | LOW | AUTO | مطلوب |
| 26 | `open_bluetooth` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 27 | `system_panel_open` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 28 | `system_settings_open_battery_optimization_entry` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 29 | `system_settings_open_battery_saver_settings` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 30 | `system_settings_open_date_time_settings` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 31 | `system_settings_open_hotspot_entry` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 32 | `system_settings_open_location_entry` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 33 | `system_settings_set_auto_rotate` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 34 | `system_settings_set_brightness` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 35 | `system_settings_set_eye_comfort` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 36 | `system_settings_set_font_scale` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 37 | `system_settings_set_haptic_feedback` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 38 | `system_settings_set_screen_timeout` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 39 | `system_settings_set_touch_sounds` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 40 | `system_settings_set_user_rotation` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 41 | `system_settings_status` | ≈ System settings | LOW | AUTO | مطلوب |
| 42 | `volume_adjust_stream` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 43 | `volume_set_all_streams_muted` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 44 | `volume_set_ringer_mode` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 45 | `volume_set_stream` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 46 | `volume_set_stream_muted` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 47 | `volume_status` | ≈ Volume | LOW | AUTO | مطلوب |
| 48 | `wifi_configured_networks` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 49 | `wifi_connect` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 50 | `wifi_disconnect` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 51 | `wifi_forget` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 52 | `wifi_scan_networks` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 53 | `wifi_set_enabled` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 54 | `wifi_status` | ≈ Wi-Fi status | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |

## الشاشة والتطبيقات والوسائط • 15

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 55 | `camera_open_photo` | ≈ Open a photo | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 56 | `camera_take_photo` | ≈ Take a photo | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 57 | `cross_app_read_screen` | نفس المعرّف | LOW | AUTO | مطلوب |
| 58 | `get_installed_map_apps` | نفس المعرّف | LOW | AUTO | مطلوب |
| 59 | `get_screen_info` | ≈ Read the screen | LOW | AUTO | مطلوب |
| 60 | `input_text` | ≈ Text input | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 61 | `launch_app` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 62 | `play_store_check_app` | نفس المعرّف | LOW | AUTO | مطلوب |
| 63 | `play_store_install` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 64 | `screen_ime_enter` | ≈ Submit keyboard action | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 65 | `screen_run_segment` | ≈ Operate on screen | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 66 | `screenshot_open` | ≈ Open a screenshot | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 67 | `screenshot_take` | ≈ Take a screenshot | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 68 | `scroll` | ≈ Scroll | LOW | AUTO | مطلوب |
| 69 | `tap_node` | ≈ Tap on the screen | LOW | AUTO | مطلوب |

## الاتصالات • 6

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 70 | `call_log_list` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 71 | `contacts_create` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 72 | `contacts_list` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 73 | `phone_dial` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 74 | `send_to_sms_message` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 75 | `sms_list` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |

## المهارات والإضافات • 31

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 76 | `accept_skill_proposal` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 77 | `add_skill` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 78 | `disable_skill` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 79 | `enable_skill` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 80 | `list_skill_proposals` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 81 | `list_skills` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 82 | `load_skill_detail` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 83 | `plugin_request_install` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 84 | `plugin_search` | نفس المعرّف | LOW | AUTO | مطلوب |
| 85 | `preview_skill_import` | نفس المعرّف | LOW | AUTO | مطلوب |
| 86 | `purchase_query` | نفس المعرّف | LOW | AUTO | مطلوب |
| 87 | `purchase_recommendations` | نفس المعرّف | LOW | AUTO | مطلوب |
| 88 | `reject_skill_proposal` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 89 | `remove_skill` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 90 | `rollback_skill` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 91 | `save_skill_draft` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 92 | `scheduled_task_create` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 93 | `scheduled_task_delete` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 94 | `scheduled_task_list` | نفس المعرّف | LOW | AUTO | مطلوب |
| 95 | `scheduled_task_run_now` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 96 | `scheduled_task_set_enabled` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 97 | `scheduled_task_update` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 98 | `travel_plan_append_days` | ≈ Extend travel plan | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 99 | `travel_plan_create` | ≈ Create travel plan | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 100 | `travel_plan_exists` | ≈ Check for saved travel plans | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 101 | `travel_plan_list` | ≈ List saved travel plans | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 102 | `travel_plan_read` | ≈ Read travel plan | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 103 | `travel_plan_update` | ≈ Update travel plan | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 104 | `update_skill` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 105 | `voice_memo_read` | ≈ Read voice memo | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 106 | `voice_memo_update` | ≈ Edit voice memo | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |

## البريد • 6

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 107 | `mail_account_list` | ≈ Check email accounts | LOW | AUTO | مطلوب |
| 108 | `mail_account_save` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 109 | `mail_delete` | ≈ Delete email | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 110 | `mail_list` | ≈ Check email | LOW | AUTO | مطلوب |
| 111 | `mail_read` | ≈ Read email | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 112 | `mail_send` | ≈ Send email | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |

## الأتمتة والاختصارات • 5

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 113 | `shortcut_save_agent_prompt` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 114 | `shortcut_save_direct_tool` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 115 | `workflow_delete` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 116 | `workflow_list` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 117 | `workflow_save` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |

## الموقع والملاحة • 3

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 118 | `get_location` | ≈ Get location | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 119 | `location_search_nearby_place` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 120 | `map_navigate` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |

## التقويم • 8

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 121 | `calendar_create_event` | ≈ Create a calendar event | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |
| 122 | `calendar_delete_event` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 123 | `calendar_list_calendars` | ≈ View writable Android calendars | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 124 | `calendar_list_events` | ≈ Check calendar events | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 125 | `calendar_local_events` | ≈ FoneClaw events | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 126 | `calendar_open_event` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 127 | `calendar_search_events` | ≈ Review Android calendar events | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 128 | `calendar_update_event` | نفس المعرّف | EXTERNAL_EFFECT | REQUIRE_APPROVAL | مطلوب |

## المذكرات • 6

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 129 | `memo_create` | ≈ Add to-do | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 130 | `memo_delete` | ≈ Delete to-do | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 131 | `memo_list` | ≈ View to-dos | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 132 | `memo_mark_done` | ≈ Change to-do completion | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 133 | `memo_search` | ≈ Search to-dos | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 134 | `memo_update` | ≈ Edit to-do | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |

## الإشعارات ومعلومات النظام • 4

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 135 | `sysinfo_delete` | نفس المعرّف | DESTRUCTIVE | REQUIRE_APPROVAL | مطلوب |
| 136 | `sysinfo_mark_reviewed` | نفس المعرّف | DEVICE_CONTROL | REQUIRE_APPROVAL | مطلوب |
| 137 | `sysinfo_query` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |
| 138 | `sysinfo_thread` | نفس المعرّف | SENSITIVE_READ | REQUIRE_APPROVAL | مطلوب |

## الويب والتسوق • 3

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 139 | `shopping_compare` | نفس المعرّف | LOW | AUTO | مطلوب |
| 140 | `web_fetch` | ≈ Read a webpage | LOW | AUTO | مطلوب |
| 141 | `web_search` | ≈ Search the web | LOW | AUTO | مطلوب |

## معرّفات إضافية في السجل • 19

| # | المعرّف | الاسم الظاهر | المخاطر | السياسة | تحقق Vee على الهاتف |
|---:|---|---|---|---|---|
| 142 | `camera_open_latest_photo` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 143 | `inbox_count` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 144 | `inbox_detail` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 145 | `inbox_list` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 146 | `ios_follow_up_propose` | — | LOW | AUTO | خارج العدّ |
| 147 | `ios_scheduled_task_list` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 148 | `ios_system_settings_open_app_settings` | — | DEVICE_CONTROL | REQUIRE_APPROVAL | خارج العدّ |
| 149 | `ios_volume_open_controls` | — | DEVICE_CONTROL | REQUIRE_APPROVAL | خارج العدّ |
| 150 | `memory_add` | — | LOW | AUTO | خارج العدّ |
| 151 | `memory_batch` | — | DESTRUCTIVE | REQUIRE_APPROVAL | خارج العدّ |
| 152 | `memory_remove` | — | DESTRUCTIVE | REQUIRE_APPROVAL | خارج العدّ |
| 153 | `memory_replace` | — | LOW | AUTO | خارج العدّ |
| 154 | `play_store_open_app_page` | — | DEVICE_CONTROL | REQUIRE_APPROVAL | خارج العدّ |
| 155 | `screenshot_open_latest` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 156 | `system_panel_open_notifications` | — | SENSITIVE_READ | REQUIRE_APPROVAL | خارج العدّ |
| 157 | `system_panel_open_quick_settings` | — | DEVICE_CONTROL | REQUIRE_APPROVAL | خارج العدّ |
| 158 | `task_create` | — | LOW | AUTO | خارج العدّ |
| 159 | `task_list` | — | LOW | AUTO | خارج العدّ |
| 160 | `task_update` | — | LOW | AUTO | خارج العدّ |
