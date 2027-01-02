package app.vee

import android.content.Context
import org.json.JSONObject

/** One piece of Vee's wardrobe. Face pieces are drawn on her screen; the rest on and around her body. */
class VeeItem(val id:String,val slot:String,val title:String)

/** A ready look: the pieces, an optional ear colour and the face she makes in it. */
class VeeLookSet(val id:String,val title:String,val whenText:String,val items:List<String>,val ear:String?=null,val pose:VeePose.()->Unit)

/** Live signals other parts of the app feed to Vee: how loud the microphone hears you right now. */
object VeeSignals {
    @Volatile private var level=0f
    @Volatile private var at=0L
    /** Called from the listening loop with the buffer's RMS (16-bit samples). */
    fun mic(rms:Double,now:Long){ level=(rms/2500.0).toFloat().coerceIn(0f,1f); at=now }
    fun voice(now:Long)=if(now-at<300) level else 0f
}

/** What Vee wears and her ear colour, kept in the app's settings and shared by every Vee on screen. */
object VeeLook {
    /** All 21 pieces of the wardrobe page, in its slot order: head, ears, face, body, charm. */
    val ITEMS=listOf(
        VeeItem("nightcap","head","طاقية النوم"),VeeItem("partyhat","head","قبعة الحفلة"),VeeItem("grad","head","قبعة التخرج"),
        VeeItem("cap","head","كاب الشمس"),VeeItem("headset","head","سماعة المكالمات"),VeeItem("hoodie","head","هودي قطن"),
        VeeItem("beanie","head","طاقية صوف"),VeeItem("flowercrown","head","تاج ورد"),VeeItem("crown","head","تاج العيد"),
        VeeItem("earmuffs","ears","غطا ودان"),VeeItem("headphones","ears","سماعة مزيكا"),
        VeeItem("glasses","face","نضارة القراءة"),VeeItem("sunglasses","face","نضارة شمس شفافة"),VeeItem("visor","face","قناع الخصوصية"),
        VeeItem("scarf","body","كوفية الشتا"),VeeItem("bowtie","body","بيبيونة"),VeeItem("suit","body","بدلة الاجتماعات"),VeeItem("cape","body","عباية/كاب"),
        VeeItem("lantern","charm","فانوس رمضان"),VeeItem("umbrella","charm","شمسية"),VeeItem("balloon","charm","بالونة"))
    val SLOTS=listOf("head" to "الراس","ears" to "الودان","face" to "الوش","body" to "الجسم","charm" to "تعليقة")
    /** The ready looks of the wardrobe page: pieces, an ear colour for some, and the face she makes. */
    val LOOKS=listOf(
        VeeLookSet("sleep","النوم","بعد منتصف الليل",listOf("nightcap")){ eye="closed";screenDim=.35f;ringGlow=.5f;mouth="small" },
        VeeLookSet("cozy","الدفا","يوم هادي في البيت",listOf("hoodie","headphones"),"copper"){ eye="happy";mouth="cat" },
        VeeLookSet("winter","الشتا","الحرارة أقل من ١٥°",listOf("beanie","scarf","earmuffs")){ eye="happy";mouth="grin" },
        VeeLookSet("meeting","الاجتماع","في الكالندر اجتماع دلوقتي",listOf("suit","glasses","headset")){ mouth="smile" },
        VeeLookSet("summer","الصيف","مشمس وحر",listOf("cap","sunglasses")){ mouth="grin" },
        VeeLookSet("party","الحفلة","عيد ميلاد / رأس السنة",listOf("partyhat","bowtie","balloon")){ eye="star";mouth="open";mouthOpen=.6f },
        VeeLookSet("ramadan","رمضان","من أول رمضان",listOf("cape","lantern")){ eye="happy";mouth="smile" },
        VeeLookSet("eid","العيد","يوم العيد",listOf("crown","bowtie","lantern")){ eye="happy";mouth="grin" },
        VeeLookSet("music","المزيكا","بتشغل مزيكا",listOf("headphones","sunglasses")){ mouth="grin";tilt+=6f },
        VeeLookSet("rain","المطر","الطقس بيقول مطر",listOf("umbrella","scarf")){ mouth="small" },
        VeeLookSet("spring","الربيع","يوم حلو",listOf("flowercrown")){ eye="happy";mouth="grin";fx.blush=.7f },
        VeeLookSet("graduation","التخرج","خلصت كورس / هدف",listOf("grad","bowtie")){ eye="happy";mouth="grin" },
        VeeLookSet("privacy","الخصوصية","المايك والكاميرا مقفولين",listOf("visor")){ mouth="flat" })
    val WEATHER=listOf("" to "عادي","sun" to "مشمس","rain" to "مطر","cloud" to "غيم","night" to "ليل")
    fun look(id:String)=LOOKS.firstOrNull { it.id==id }
    /** Vee picks a look by the hour and the month, the same rules as the wardrobe page. */
    fun autoLook(hour:Int,month:Int,day:Int,weekday:Int):VeeLookSet {
        val k=when {
            hour<6 -> "sleep"
            month==12 && day==31 -> "party"
            month in listOf(12,1,2) -> "winter"
            month in 6..8 -> "summer"
            hour in 9..16 && weekday in 1..5 -> "meeting"
            else -> "spring"
        }
        return look(k)!!
    }
    fun wornOf(look:VeeLookSet)=look.items.mapNotNull { item(it) }.associate { it.slot to it.id }

    val EARS=listOf("silver" to "فضي ساتان","gold" to "ذهبي مطفي","copper" to "نحاسي دافي","ice" to "زجاج ثلجي")
    fun item(id:String)=ITEMS.firstOrNull { it.id==id }

    @Volatile var ear="silver"; private set
    /** Weather she shows, chosen in the studio ("" = none). */
    @Volatile var weather=""; private set
    /** Tilt the phone and she moves with it (gyroscope). */
    @Volatile var tilt=true; private set
    /** Up to 6 saved looks (slot -> item maps), newest first. */
    @Volatile var mine:List<Map<String,String>> = emptyList(); private set
    /** slot -> item id */
    @Volatile var worn:Map<String,String> = emptyMap(); private set
    private var loaded=false
    private val listeners=java.util.concurrent.CopyOnWriteArrayList<()->Unit>()

    fun load(c:Context){
        if(loaded) return
        loaded=true
        val p=c.prefs
        ear=p.getString("veeEar","silver")?.takeIf { id -> EARS.any { it.first==id } } ?: "silver"
        worn=runCatching { JSONObject(p.getString("veeWorn","{}") ?: "{}").let { j -> j.keys().asSequence().associateWith { j.getString(it) } } }
            .getOrDefault(emptyMap()).filter { (slot,id) -> item(id)?.slot==slot }
        weather=p.getString("veeWeather","")?.takeIf { id -> WEATHER.any { it.first==id } } ?: ""
        tilt=p.getBoolean("veeTilt",true)
        mine=runCatching { org.json.JSONArray(p.getString("veeMine","[]") ?: "[]").let { a -> List(a.length()){ i ->
            val j=a.getJSONObject(i); j.keys().asSequence().associateWith { j.getString(it) } } } }.getOrDefault(emptyList())
    }
    private fun changed(){ listeners.forEach { it() } }
    fun setWeather(c:Context,id:String){ weather=id; c.prefs.edit().putString("veeWeather",id).apply(); changed() }
    fun setTilt(c:Context,on:Boolean){ tilt=on; c.prefs.edit().putBoolean("veeTilt",on).apply(); changed() }
    /** Wear a whole set at once (a ready look, a saved look or a random one). */
    fun wear(c:Context,set:Map<String,String>,earId:String?=null){
        worn=set.filter { (slot,id) -> item(id)?.slot==slot }
        c.prefs.edit().putString("veeWorn",JSONObject(worn).toString()).apply()
        if(earId!=null) setEar(c,earId) else changed()
    }
    fun saveMine(c:Context){
        if(worn.isEmpty()) return
        mine=(listOf(worn)+mine).take(6)
        c.prefs.edit().putString("veeMine",org.json.JSONArray(mine.map { JSONObject(it) }).toString()).apply()
    }
    /** A random outfit like the wardrobe page: head and body most of the time, the rest now and then. */
    fun random(c:Context,rnd:kotlin.random.Random=kotlin.random.Random){
        val set=HashMap<String,String>()
        for((slot,_) in SLOTS){
            val ids=ITEMS.filter { it.slot==slot }
            if(rnd.nextFloat()<(if(slot=="head" || slot=="body") .8f else .4f)) set[slot]=ids[rnd.nextInt(ids.size)].id
        }
        wear(c,set)
    }
    fun listen(f:()->Unit){ listeners+=f }
    fun unlisten(f:()->Unit){ listeners-=f }

    fun setEar(c:Context,id:String){
        ear=id
        c.prefs.edit().putString("veeEar",id).apply()
        listeners.forEach { it() }
    }
    /** Put an item on; tapping what she already wears takes it off. One item per slot. */
    fun toggle(c:Context,id:String){
        val it=item(id) ?: return
        worn=if(worn[it.slot]==id) worn-it.slot else worn+(it.slot to id)
        c.prefs.edit().putString("veeWorn",JSONObject(worn).toString()).apply()
        listeners.forEach { l -> l() }
    }
    fun clear(c:Context){
        worn=emptyMap()
        c.prefs.edit().putString("veeWorn","{}").apply()
        listeners.forEach { it() }
    }
}
