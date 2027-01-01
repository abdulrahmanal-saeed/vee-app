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
    private fun label(n:RawUiNode):String? {
        if(n.editable || n.password || !n.enabled || !n.visible || n.toggle || n.scrollable)return null
        val names=listOf(n.text,n.desc).filter { it.isNotBlank() }
        if(names.isEmpty())return null
        return names.map { key(it) ?: return null }.distinct().singleOrNull()
    }
    fun target(pkg:String,term:String,nodes:List<RawUiNode>):RawUiNode? {
        val requested=key(term) ?: return null
        val rows=nodes.filter { it.pkg==pkg && it.parentGroup>0 && it.visible }
        val children=nodes.filter { it.parentId.isNotBlank() && it.pkg==pkg && it.visible }.groupBy { it.parentId }
        fun name(n:RawUiNode):String? {
            if(n.text.isNotBlank() || n.desc.isNotBlank())return label(n)
            if(n.editable || n.password || n.toggle || !n.enabled || n.scrollable)return null
            val child=children[n.nodeId] ?: return null
            if(child.size>5 || child.any { it.editable || it.clickable || it.password || it.toggle })return null
            return child.filter { it.text.isNotBlank() || it.desc.isNotBlank() }.singleOrNull()?.let(::label)
        }
        return rows.groupBy { it.parentGroup }.values.mapNotNull { group ->
            if(group.size !in 2..10 || group.count { it.selected }!=1)return@mapNotNull null
            val nav=group.filter { (it.clickable || it.selected) && name(it)!=null }
            if(nav.size<2 || nav.none { it.selected })return@mapNotNull null
            nav.singleOrNull { name(it)==requested }
        }.singleOrNull()
    }
}
