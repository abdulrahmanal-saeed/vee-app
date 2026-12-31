# كوبري الذكاء الاصطناعي (`Bridge` Durable Object)

طبقة تنسيق آمنة جوه `backend/` بتخلي موبايل **Vee** وأي مساعد ذكاء خارجي يشتغلوا مع بعض في غرف مؤقتة ومحددة الصلاحيات، من غير مشاركة أرقام تليفونات أو أسرار أو صلاحية تنفيذ مباشرة للطرف الخارجي.

## البنية والتخزين
الـ `Bridge` مبني كـ Durable Object بـ SQLite (`wrangler.toml`: ربط `BRIDGE` وترحيل `v2`) وفيه 4 جداول:
- `rooms`: بيانات الغرفة (`max_turns`، `turn_count`، `ttl_ms`، `expires_at`، `status`).
- `participants`: المشاركين جوه كل غرفة بدور `phone` أو `external` و`token_hash` (هاش **SHA-256** فقط — مفيش تخزين plaintext).
- `messages`: رسائل مرتّبة بـ `seq` تصاعدي لدعم `after=seq`.
- `actions`: خطوات مقترحة بصيغة خطوة `vee.plan/v1` واحدة وحالات `pending` → `approved` → `executed` أو `rejected`.

## أدوار التوكنات والصلاحيات
| الدور | المسموح | الممنوع |
|---|---|---|
| `DEVICE_TOKEN` (admin) | إنشاء/عرض/إغلاق الغرف، إصدار وسحب توكنات المشاركين، عرض الرسائل، اعتماد/رفض الإجراءات، تشغيل `orchestrate` | — |
| `phone` | قراءة/كتابة رسائل غرفته، عرض الإجراءات، `claim` و`ack` و`reject` | إصدار/سحب توكنات، إغلاق الغرفة، الوصول لغرفة تانية، `orchestrate` |
| `external` | قراءة/كتابة رسائل غرفته، اقتراح إجراء مسموح (`POST /actions`) كـ `pending` | اعتماد/حجز/تنفيذ/رفض أي إجراء (`403`)، إصدار توكنات، الوصول لغرفة تانية |

## الحماية والحدود
- **فحص الإجراءات**: كل إجراء مقترح بيمر على `validateBridgeAction` (نفس قواعد `backend/plan.mjs` — Allowlist `SAFE`/`SENSITIVE`، رفض التطبيقات المحمية والبنكية والمحافظ، رفض حقول الباسورد/OTP/CVV/card، ورفض الإحداثيات `x/y/bounds`).
- **الخصوصية**: قبل حفظ أي رسالة بيتم حذف رموز `BiDi`، واستبدال أرقام التليفونات والإيميلات بـ `[redacted-phone]` و`[redacted-email]`، ورفض أي رسالة فيها أسرار أو مفاتيح API أو أوامر محظورة (`422`).
- **منع الحلقات والسبام**: حد أقصى للأدوار `max_turns` (افتراضي `6`، بين `1` و`20`) يرجع `429` عند تجاوزه، منع الرد على النفس (`self_reply_forbidden` `422`)، منع تكرار نفس الرسالة خلال 15 ثانية (`429`)، و`ttl_ms` افتراضي 48 ساعة (بين 1 و72 ساعة) مع تنظيف تلقائي للبيانات المنتهية.
- **الميزانية في `orchestrate`**: بيعمل `reserve` / `settle` من `Ledger` وبيستدعي `ledger.abort()` عند فشل المزوّد (`502`) عشان ما يتخصمش رصيد بالغلط.

## المسارات الأساسية
- `POST /bridge/rooms` (admin) — إنشاء غرفة.
- `GET /bridge/rooms` (admin) — عرض الغرف النشطة.
- `GET /bridge/rooms/:id` — تفاصيل الغرفة.
- `POST /bridge/rooms/:id/close` (admin) — إغلاق الغرفة.
- `POST /bridge/rooms/:id/tokens` (admin) — إصدار توكن `phone` أو `external` (يرجع مرة واحدة فقط).
- `DELETE /bridge/rooms/:id/tokens/:participantId` (admin) — سحب التوكن فوراً.
- `GET /bridge/rooms/:id/messages?after=0&limit=50` — قراءة الرسائل بالترتيب.
- `POST /bridge/rooms/:id/messages` — إرسال رسالة.
- `GET /bridge/rooms/:id/actions` — عرض الإجراءات.
- `POST /bridge/rooms/:id/actions` — اقتراح إجراء جديد (`pending`).
- `POST /bridge/rooms/:id/actions/:actionId/{claim|approve|ack|reject}` — انتقالات الحالة (غير مسموح لـ `external`).
- `POST /bridge/rooms/:id/orchestrate` (admin) — جولة تنسيق اختيارية مرتبطة بـ `Ledger`.

## أمثلة `curl`
```bash
# 1) إنشاء غرفة (بـ DEVICE_TOKEN)
curl -X POST "$VEE_WORKER/bridge/rooms" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"title":"تنسيق مهمة","max_turns":6}'

# 2) إصدار توكن لطرف خارجي
curl -X POST "$VEE_WORKER/bridge/rooms/$ROOM_ID/tokens" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"id":"ext_client","role":"external","label":"External Tool"}'

# 3) إرسال رسالة من الطرف الخارجي
curl -X POST "$VEE_WORKER/bridge/rooms/$ROOM_ID/messages" \
  -H "Authorization: Bearer $EXT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"text":"اقترح فتح نتفلكس والبحث عن Dark"}'

# 4) اقتراح خطوة مسموحة (تفضل pending لحد ما الموبايل يعتمدها)
curl -X POST "$VEE_WORKER/bridge/rooms/$ROOM_ID/actions" \
  -H "Authorization: Bearer $EXT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"step":{"op":"ui_find_and_act","app_hint":"com.netflix.mediaclient","risk":"SAFE","params":{"query":"Dark"},"expect":{"type":"screen_changed"},"on_fail":"fallback_ui","timeout_ms":10000}}'

# 5) قراءة الرسائل الجديدة بالـ seq cursor
curl "$VEE_WORKER/bridge/rooms/$ROOM_ID/messages?after=0&limit=20" \
  -H "Authorization: Bearer $PHONE_TOKEN"
```
