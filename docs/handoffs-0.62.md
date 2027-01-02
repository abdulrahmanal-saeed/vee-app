# الأدوات في Vee 0.62

المصدر هو ToolCatalog ومسارات التنفيذ المحلية. فيه ١٤٦ معرّف، منهم ٢٣ بحالة HANDOFF، و١٢٣ بحالة LIVE. وصف LIVE يعبّر عن وجود مسار في الكود. بعض المسارات بتفتح نموذج أو بتعتمد على موافقة أندرويد أو موافقة صاحب الجهاز، وبعض الأوامر بتنتهي بتسليم حتى لو الأداة نفسها LIVE. راجع OpenTools.external وOpenExecution وToolForm قبل اعتبار أي أداة مستقلة.

## اتنقل للتنفيذ داخل Vee من 0.60

| المجموعة | المعرّفات | حدود التحقق |
|---|---|---|
| التقويم | `calendar_open_event`، `calendar_create_event`، `calendar_update_event`، `calendar_delete_event` | قراءة الحدث بالرقم. الكتابة في تقويم محلي فقط، تعديل وحذف المواعيد البسيطة بعد التأكيد وإعادة القراءة. |
| جهة الاتصال | `contacts_create` | فحص التكرار والكتابة والتحقق بعد الموافقة. المزامنة حسب إعدادات الجهاز. |
| لقطات الشاشة | `screenshot_open`، `screenshot_open_latest` | عرض لقطة من مجلد معروف باستخدام صلاحية الصور. |
| الويب | `web_fetch`، `web_search` | طلب HTTPS بعد مراجعة، واستخراج نص أو عناوين. مفيش اختبار شبكة حي، وممكن يتغيّر تنسيق الموقع. |

## لسه بتعتمد على النظام أو تطبيق خارجي

| المجال | المعرّفات | المطلوب للتأكد |
|---|---|---|
| الشبكات | `wifi_forget`، `wifi_set_enabled`، `wifi_disconnect`، `open_bluetooth`، `close_bluetooth` | تحكم أندرويد وإذن القراءة. فحص حالة التشغيل في خطة الأدوات عند توفره. النسيان وقطع الاتصال محتاجين دليل منفصل. |
| الإعدادات | `system_settings_set_eye_comfort`، `system_settings_open_battery_optimization_entry`، `system_settings_open_battery_saver_settings`، `system_settings_open_date_time_settings`، `system_settings_open_hotspot_entry`، `system_settings_open_location_entry` | مراجعة شاشة النظام، وفصل فتح الصفحة عن تغيير القيمة. |
| الكاميرا والمتجر | `camera_take_photo`، `play_store_install`، `play_store_open_app_page`، `play_store_check_app` | تسليم للكاميرا أو المتجر. فتح المتجر ما يضمنش توفر التطبيق أو تثبيته. |
| التواصل | `send_to_sms_message`، `phone_dial`، `mail_send` | مراجعة المسودة أو شاشة الاتصال. التصنيف يخص مسار التسليم المحدد، مش كل أدوات الرسائل. |
| الخرائط والأسعار | `shopping_compare`، `map_navigate`، `location_search_nearby_place` | مقارنة الأسعار الحالية بحث خارجي. الخرائط محتاجة مراجعة النتيجة في التطبيق. |
| المنبّه | `alarm_modify_alarm`، `alarm_set_alarm` | مراجعة المنبّه في تطبيق الساعة بعد التسليم. |

الاختبار على SM-A155F مطلوب للأداء ولتحديد المسارات المدعومة فعليًا على نسخة النظام المثبتة. ما تستخدمش الضغط البصري لقبول أذونات أو لتجاوز تأكيدات أندرويد.
