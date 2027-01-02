package app.vee

/** Navigation only. Resolve from a fresh sibling group; never replay a position. */
object TabNavigation {
    private val labels=listOf(
        "Stopwatch|ساعة الإيقاف|ستوب ووتش", "Timer|المؤقت|تايمر", "World clock|الساعة العالمية",
        "Alarm|المنبه|المنبهات", "Search|بحث|البحث", "Home|الرئيسية", "Games|الألعاب|ألعاب",
        "Apps|التطبيقات|تطبيقات", "Books|الكتب|كتب", "Library|المكتبة", "Updates|التحديثات",
        "Explore|استكشاف", "Videos|الفيديوهات", "Music|الموسيقى", "Albums|ألبومات|الألبومات",
        "Photos|الصور", "Favorites|المفضلة", "Recent|الأخيرة", "Files|الملفات", "History|السجل",
        "Calendar|التقويم", "Today|اليوم", "Week|الأسبوع", "Month|الشهر", "Tasks|المهام",
        "Chats|الدردشات", "Status|الحالة", "Settings|الإعدادات", "Categories|الفئات",
        "Downloads|التنزيلات|التحميلات", "Documents|المستندات", "Folders|المجلدات",
        "Audio|الصوتيات", "Playlists|قوائم التشغيل", "Artists|الفنانين", "Podcasts|البودكاست",
        "Subscriptions|الاشتراكات", "Shorts|الفيديوهات القصيرة", "Saved|المحفوظات",
        "Collections|المجموعات", "News|الأخبار"
    )
    private val keys=labels.flatMap { row ->
        val names=row.split('|')
        names.map { Spoken.normalized(it) to names.first() }
    }.toMap()
    fun key(label:String)=if(label.length in 2..40)keys[Spoken.normalized(label)] else null
    fun equivalents(term:String):List<String> {
        val canonical=key(term) ?: return emptyList()
        return keys.filterValues { it==canonical }.keys.toList()
    }
    fun target(pkg:String,term:String,nodes:List<RawUiNode>):RawUiNode? =
        ScreenMap.inspect(pkg,nodes).target(term)
}
