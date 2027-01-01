package app.vee

/**
 * English names for the Arabic labels that are stored inside enums and data (wardrobe, moves, skill
 * steps, memory kinds). The Arabic stays the source because saved data and tests use it.
 * Use [shown] only where a label is put on screen.
 */
private val lexicon = mapOf(
    // Colours and wardrobe
    "لافندر" to "Lavender", "نعناعي" to "Mint", "وردي" to "Pink", "أزرق" to "Blue", "نحاسي" to "Copper", "جرافيت" to "Graphite", "لؤلؤي" to "Pearl",
    "طاقية النوم" to "Sleep cap", "قبعة الحفلة" to "Party hat", "قبعة التخرج" to "Graduation cap", "كاب الشمس" to "Sun cap",
    "سماعة المكالمات" to "Call headset", "هودي قطن" to "Cotton hoodie", "طاقية صوف" to "Wool beanie", "تاج ورد" to "Flower crown",
    "تاج العيد" to "Eid crown", "غطا ودان" to "Ear muffs", "سماعة مزيكا" to "Music headphones", "نضارة القراءة" to "Reading glasses",
    "نضارة شمس شفافة" to "Clear sunglasses", "قناع الخصوصية" to "Privacy mask", "كوفية الشتا" to "Winter scarf", "بيبيونة" to "Bow tie",
    "بدلة الاجتماعات" to "Meeting suit", "عباية/كاب" to "Cape", "فانوس رمضان" to "Ramadan lantern", "شمسية" to "Umbrella", "بالونة" to "Balloon",
    "الراس" to "Head", "الودان" to "Ears", "الوش" to "Face", "الجسم" to "Body", "تعليقة" to "Charm",
    "النوم" to "Sleep", "بعد منتصف الليل" to "After midnight", "الدفا" to "Cosy", "يوم هادي في البيت" to "A quiet day at home",
    "الشتا" to "Winter", "الحرارة أقل من ١٥°" to "Below 15°", "الاجتماع" to "Meeting", "في الكالندر اجتماع دلوقتي" to "A meeting on the calendar now",
    "الصيف" to "Summer", "مشمس وحر" to "Sunny and hot", "الحفلة" to "Party", "عيد ميلاد / رأس السنة" to "Birthday / New Year",
    "رمضان" to "Ramadan", "من أول رمضان" to "From the start of Ramadan", "العيد" to "Eid", "يوم العيد" to "Eid day",
    "المزيكا" to "Music", "بتشغل مزيكا" to "Music is playing", "المطر" to "Rain", "الطقس بيقول مطر" to "Rain in the forecast",
    "الربيع" to "Spring", "يوم حلو" to "A nice day", "التخرج" to "Graduation", "خلصت كورس / هدف" to "Finished a course or goal",
    "الخصوصية" to "Privacy", "المايك والكاميرا مقفولين" to "Mic and camera are off", "عادي" to "Normal", "مشمس" to "Sunny", "مطر" to "Rain",
    "غيم" to "Cloudy", "ليل" to "Night", "فضي ساتان" to "Satin silver", "ذهبي مطفي" to "Matte gold", "نحاسي دافي" to "Warm copper", "زجاج ثلجي" to "Frosted glass",
    // Expressions and moves
    "هادية" to "Calm", "مبسوطة" to "Happy", "غمزة" to "Wink", "فضولية" to "Curious", "قلقانة" to "Worried", "متفاجئة" to "Surprised",
    "تركيز" to "Focus", "امتنان" to "Grateful", "منبهرة" to "Amazed", "نعسانة" to "Sleepy", "بتشحن" to "Charging", "بتسمع" to "Listening",
    "الشحن" to "Charging", "لما الموبايل يتوصل بالشاحن" to "When the phone is plugged in", "النداء" to "Called",
    "لما تقول Hey Vee أو تدوس عليها" to "When you say Hey Vee or tap her", "الموافقة" to "Nod", "تمام / اتنفذ" to "OK / done",
    "الاعتذار" to "Sorry", "مقدرتش أنفذ / مش متاح دلوقتي" to "Couldn't do it / not available now", "البحث" to "Searching",
    "بتدوّر في الملفات أو النت" to "Looking in files or online", "الامتنان" to "Thanks", "لما تقول شكرًا أو تمدحها" to "When you say thanks or praise her",
    "الصحيان" to "Wake up", "أول ما الموبايل يتفتح الصبح" to "First unlock in the morning", "الدوخة" to "Dizzy",
    "لما تحدفها من طرف لطرف أو تهز الموبايل جامد" to "When you fling her across or shake the phone hard", "الضحك" to "Giggle",
    "نكتة أو رد ظريف" to "A joke or a funny reply", "البصبصة" to "Peek", "إشعار جديد وصل" to "A new notification", "اللفة" to "Spin",
    "احتفال كبير" to "A big celebration", "الكسوف" to "Shy", "لما تمدحها جامد" to "When you praise her a lot", "الرقص" to "Dance",
    "وأنت بتشغل مزيكا" to "While you play music", "البطارية الضعيفة" to "Low battery", "البطارية أقل من ١٥٪" to "Battery below 15%",
    "الانتظار" to "Waiting", "مستنية ردك أو تأكيدك" to "Waiting for your reply or confirmation",
    // Moods
    "الإنصات" to "Listening", "التفكير" to "Thinking", "الكلام" to "Speaking", "التأكيد" to "Confirming", "الاحتفال" to "Celebrating",
    "عدم الفهم" to "Confused", "الحماية" to "Protecting", "التنبيه" to "Alert", "المفاجأة" to "Surprise", "النعاس" to "Sleepy",
    // Actions and messengers
    "واتساب" to "WhatsApp", "واتس الشغل" to "WhatsApp Business", "مكالمة" to "Call", "موعد" to "Event", "توصيل" to "Ride",
    "بريد إلكتروني" to "Email", "ملف PDF" to "PDF file", "فتح تطبيق" to "Open app",
    // Memory kinds and sources
    "تبويب متكرر" to "Repeated tab", "تطبيقين بالترتيب" to "Two apps in order", "اسم بديل" to "Other name", "اختيار تطبيق" to "App choice",
    "عادة فتح" to "Opening habit", "أسلوب كتابة" to "Writing style", "تعلّم بعد فتح ناجح" to "Learned after a successful open",
    "تعليم مباشر" to "Taught directly", "اختيارك في المراجعة" to "Your pick in review", "تصحيحك" to "Your correction",
    "فتح من Vee" to "Opened from Vee", "مثال اخترته" to "An example you chose",
    // Skill areas, start rules and steps
    "التواصل" to "Messaging", "البريد" to "Mail", "المواصلات" to "Transport", "الخرائط" to "Maps", "التقويم" to "Calendar", "الشغل" to "Work",
    "الملفات" to "Files", "التخصيص" to "Personalising", "المنزل الذكي" to "Smart home", "الصلاة" to "Prayer", "الأتمتة" to "Automation", "الرؤية" to "Vision",
    "يدوي" to "Manual", "كل يوم" to "Every day", "الشغل • الأحد للخميس" to "Work • Sunday to Thursday", "البيت • يدوي" to "Home • manual",
    "القيادة • قبل التحرك" to "Driving • before leaving", "عند الشحن" to "When charging", "بطارية ٢٠٪ أو أقل" to "Battery 20% or less",
    "تقرير مهام النهارده" to "Today's task report", "حالة الطاقة" to "Power status", "إضافة اجتماع" to "Add a meeting", "مسار للوجهة" to "Route to destination",
    "تذكير قبل الاجتماع" to "Reminder before the meeting", "مراجعة منبّه" to "Review an alarm", "فتح فهم الشاشة" to "Open screen reading", "فتح تطبيق محدد" to "Open a chosen app",
    // Conversation modes and styles
    "ذكي" to "Smart", "مفتوح" to "Open", "أمر واحد" to "One command", "البيت" to "Home", "بالليل" to "Night",
)

/** The label in the app language. Parts joined with " • " are looked up one by one. */
fun shown(ar: String): String {
    if (!Lang.english) return ar
    lexicon[ar]?.let { return it }
    if (" • " in ar) return ar.split(" • ").joinToString(" • ") { lexicon[it] ?: it }
    return ar
}
