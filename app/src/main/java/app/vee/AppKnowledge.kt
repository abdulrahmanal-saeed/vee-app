package app.vee

/** Launcher metadata, known package roles and explicit user choices only. */
object AppKnowledge {
    private val roles = mapOf(
        "تصوير" to setOf("com.sec.android.app.camera","com.android.camera","com.android.camera2","com.google.android.GoogleCamera"),
        "تصفح الانترنت" to setOf("com.android.chrome","com.sec.android.app.sbrowser","org.mozilla.firefox","com.microsoft.emmx"),
        "رسايل واتساب" to Messenger.entries.map { it.pkg }.toSet(),
        "مشاهدة فيديو" to setOf("com.google.android.youtube","com.netflix.mediaclient","com.zhiliaoapp.musically"),
        "عرض الصور" to setOf("com.sec.android.gallery3d","com.google.android.apps.photos"),
        "تعديل الصور" to setOf("com.adobe.lrmobile","com.niksoftware.snapseed","com.picsart.studio"),
        "تشغيل موسيقى" to setOf("com.spotify.music","com.google.android.apps.youtube.music","com.anghami"),
        "البريد الالكتروني" to setOf("com.google.android.gm","com.microsoft.office.outlook"),
        "حسابات رياضية" to setOf("com.sec.android.app.popupcalculator","com.google.android.calculator"),
        "منبهات ومؤقت" to setOf("com.sec.android.app.clockpackage","com.google.android.deskclock"),
        "ادارة الملفات" to setOf("com.sec.android.app.myfiles","com.google.android.apps.nbu.files"),
        "خرائط وملاحة" to setOf("com.google.android.apps.maps","com.waze"),
        "طلب مشوار" to setOf("com.ubercab","com.careem.acma"),
        "مكالمات" to setOf("com.samsung.android.dialer","com.google.android.dialer"),
        "ضبط الموبايل" to setOf("com.android.settings")
    )
    private val categories=mapOf(0 to "العاب",1 to "صوت",2 to "فيديو",3 to "صور",4 to "تواصل",5 to "اخبار",6 to "خرائط",7 to "انتاجية",8 to "تسهيلات الاستخدام")
    fun description(app:Installed):String? = roles.entries.firstOrNull { app.pkg in it.value }?.key ?: categories[app.category]
    private val purposes=mapOf(
        "اصور" to "تصوير","اصور صوره" to "تصوير","اصور صورة" to "تصوير","التصوير" to "تصوير",
        "اشوف الصور" to "عرض الصور","اشوف صوري" to "عرض الصور","اعدل صور" to "تعديل الصور",
        "اعدل صورة" to "تعديل الصور","اسمع اغاني" to "تشغيل موسيقى","اسمع موسيقي" to "تشغيل موسيقى",
        "اتفرج علي فيديو" to "مشاهدة فيديو","اتصفح النت" to "تصفح الانترنت","المتصفح" to "تصفح الانترنت",
        "احسب" to "حسابات رياضية","اشوف ملفاتي" to "ادارة الملفات","اطلب عربيه" to "طلب مشوار"
    )
    private val want=Regex("""^(?:عايز|عاوز|عايزه|عاوزة|محتاج|نفسي) +(.+)$""")
    fun purpose(input:String):String? {
        val n=Spoken.normalized(input)
        val target=want.matchEntire(n)?.groupValues?.get(1) ?: DeviceLanguage.appName(input)?.lowercase() ?: n
        return purposes[target] ?: roles.keys.firstOrNull { Spoken.normalized(it)==target }
    }

    fun choose(role:String,apps:List<Installed>,book:MemoryBook,scope:String):Decision {
        val allowed=apps.filter { it.pkg !in book.excluded && !PlanSchema.isBlockedPackage(it.pkg) }
        val saved=book.resolve(role,scope)
        val matches=allowed.filter { description(it)==role }
        val app=allowed.firstOrNull { it.pkg==saved } ?: matches.singleOrNull()
        if(app!=null)return Decision.Run(Task(Skill.OPEN,app.pkg))
        return ask(role,matches.ifEmpty { allowed })
    }

    fun ask(name:String,candidates:List<Installed>):Decision {
        if(candidates.isEmpty())return Decision.Say("مفيش تطبيق متاح للمهمة دي. جرّب اسم تاني.")
        return Decision.Prepare(ActionSpec(Operation.APP,name,choices=candidates.map { it.pkg }.toSet()))
    }
}
