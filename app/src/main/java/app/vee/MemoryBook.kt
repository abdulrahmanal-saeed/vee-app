package app.vee

import org.json.JSONArray
import org.json.JSONObject

enum class Audience(val label:String,val professional:Boolean){
    FRIEND("صديق",false),CLIENT("عميل",true),MANAGER("مدير",true),FAMILY("عيلة",false),
    LINKEDIN("LinkedIn",true),OFFICIAL("رسمي",true)
}
enum class Greeting(val text:String){ NONE(""),HELLO("أهلاً"),MORNING("صباح الخير"),EVENING("مساء الخير"),PEACE("السلام عليكم"),DEAR("عزيزي") }
data class Tone(val greeting:Greeting,val formal:Boolean,val brief:Boolean,val heart:Boolean){
    fun describe()=listOf(if(formal)"مهني" else "مصري ودي",if(brief)"مختصر" else "مفصّل",
        greeting.text.ifBlank{"بدون تحية"},if(heart)"قلب في النهاية" else "بدون رموز").joinToString(" • ")
    fun encode()=listOf(greeting.name,formal,brief,heart).joinToString("|")
    fun writingRequest(a:Audience,prompt:String):String =
        "اكتب نص الرسالة فقط. المستلم "+a.label+"، الأسلوب "+describe()+". "+prompt
    fun apology():String {
        val start=if(greeting==Greeting.NONE)"" else greeting.text+"، "
        val apology=if(formal)"أعتذر لحضرتك عن عدم تمكّني من الحضور اليوم." else "معلش، مش هقدر أحضر النهارده."
        val extra=if(brief)"" else if(formal)" يسعدني نحدد موعدًا آخر يناسب حضرتك." else " نعوّضها قريب إن شاء الله."
        return start+apology+extra+if(heart)" ❤️" else ""
    }
    companion object{
        fun default(a:Audience)=Tone(if(a.professional)Greeting.HELLO else Greeting.NONE,a.professional,!a.professional,false)
        fun decode(text:String):Tone?=runCatching{
            val parts=text.split('|')
            Tone(Greeting.valueOf(parts[0]),parts[1].toBooleanStrict(),parts[2].toBooleanStrict(),parts[3].toBooleanStrict())
        }.getOrNull()
        fun learn(a:Audience,example:String):Tone? {
            val s=Spoken.normalized(example)
            if(!MemoryBook.safe(example) || s.length !in 4..800)return null
            val greeting=Greeting.entries.firstOrNull{it!=Greeting.NONE && s.startsWith(Spoken.normalized(it.text))} ?: Greeting.NONE
            val formal=when {
                Regex("حضرت|استاذ|سيادت|تحياتي|اتشرف|اعتذر|لكم").containsMatchIn(s)->true
                Regex("معلش|يا صاحبي|ازيك|حبيبي|مش ه").containsMatchIn(s)->false
                else -> a.professional
            }
            return Tone(greeting,formal,s.split(" ").size<=12,example.contains("❤")||example.contains("♥"))
        }
    }
}
enum class MemoryType(val title:String){ ROUTE("خطة بين التطبيقات"), TOOL("أداة محلية"), SEARCH("بحث مؤكد"), TAB("تبويب متكرر"), SEQUENCE("تطبيقين بالترتيب"), ALIAS("اسم بديل"),CHOICE("اختيار تطبيق"),ROUTINE("عادة فتح"),TONE("أسلوب كتابة") }
enum class Origin(val title:String){ VERIFIED("تعلّم بعد فتح ناجح"), USER("تعليم مباشر"),PICK("اختيارك في المراجعة"),CHANGE("تصحيحك"),OPEN("فتح من Vee"),SAMPLE("مثال اخترته") }
data class MemoryItem(val type:MemoryType,val key:String,val scope:String,val value:String,val origin:Origin,
                      val count:Int=1,val lastDay:Long=0,val previousPkg:String="",val missedDay:Long=-1,val timeBand:Int=-1,val timeHits:Int=0){
    val firstApp get()=if(type==MemoryType.SEQUENCE)key.substringBefore('|') else ""
    fun sameSlot(other:MemoryItem)=type==other.type && key==other.key && scope==other.scope
}
fun MemoryItem.tabRequest():ScreenFind? {
    val parts=key.split('|')
    if(type!=MemoryType.TAB || parts.size !in 2..3 || parts.first()!=value)return null
    val label=TabNavigation.key(parts[1]) ?: return null
    val direction=parts.getOrNull(2) ?: ""
    if(parts.size==3 && direction !in setOf("up","down"))return null
    return ScreenFind(value,label,true,direction)
}

fun MemoryItem.tabDescription():String {
    val request=tabRequest() ?: return "—"
    return request.term+when(request.direction){
        "up" -> tr(" ثم لفوق"," then up")
        "down" -> tr(" ثم لتحت"," then down")
        else -> ""
    }
}

data class MemoryBook(val enabled:Boolean=true,val excluded:Set<String> = emptySet(),val items:List<MemoryItem> = emptyList()){
    fun canLearn(pkg:String)=enabled && pkg !in excluded && pkg.isNotBlank() && !protectedPackage.containsMatchIn(pkg)
    private fun put(m:MemoryItem):MemoryBook {
        if(!enabled || (m.type!=MemoryType.TONE && !canLearn(m.value)))return this
        val rest=items.filterNot{it.sameSlot(m)}
        val merged=listOf(m)+rest
        val habits=setOf(MemoryType.ROUTE,MemoryType.TOOL,MemoryType.SEARCH,MemoryType.ROUTINE,MemoryType.SEQUENCE,MemoryType.TAB)
        return copy(items=merged.filter{it.type !in habits}+merged.filter{it.type in habits}.take(80))
    }
    fun forget(m:MemoryItem)=copy(items=items.filterNot{it.sameSlot(m)})
    fun wipe()=copy(items=emptyList())
    fun exclude(pkg:String,block:Boolean)=if(block)copy(excluded=excluded+pkg,items=items.filterNot{it.value==pkg || it.firstApp==pkg || (it.type==MemoryType.ROUTE && RouteLearning.decode(it.key)?.any{step->step.pkg==pkg}!=false)}.map { if(it.previousPkg==pkg)it.copy(previousPkg="") else it })
        else copy(excluded=excluded-pkg)
    fun alias(label:String,pkg:String,origin:Origin=Origin.USER,scope:String="*"):MemoryBook {
        if(!validAlias(label))return this
        val entry=MemoryItem(MemoryType.ALIAS,Spoken.normalized(label),scope,pkg,origin)
        val old=items.find(entry::sameSlot)
        if(old?.value==pkg)return this
        return put(entry.copy(previousPkg=old?.value.orEmpty()))
    }
    fun undoAlias(entry:MemoryItem):MemoryBook {
        if(entry.type!=MemoryType.ALIAS || entry !in items || !canLearn(entry.previousPkg) ||
            PlanSchema.isBlockedPackage(entry.previousPkg))return this
        return put(entry.copy(value=entry.previousPkg,previousPkg="",origin=Origin.CHANGE))
    }
    fun resolve(label:String,scope:String):String? {
        val key=Spoken.normalized(label)
        val options=items.filter{it.type==MemoryType.ALIAS && it.key==key && it.value !in excluded}
        return (options.find{it.scope==scope} ?: options.find{it.scope=="*"})?.value
    }
    fun prefer(op:Operation,scope:String,pkg:String,origin:Origin)=
        if(op !in setOf(Operation.CHAT,Operation.RIDE))this
        else put(MemoryItem(MemoryType.CHOICE,op.name,scope,pkg,origin))
    fun preferred(op:Operation,scope:String)=items.find{it.type==MemoryType.CHOICE && it.key==op.name && it.scope==scope && it.value !in excluded}?.value
    fun prepare(s:ActionSpec,scope:String):ActionSpec {
        if(s.op==Operation.CHAT && s.alias.isNotEmpty()){
            val learned=resolve(s.alias,scope)
            return s.copy(app=learned?.takeIf{p->Messenger.entries.any{it.pkg==p}}.orEmpty())
        }
        if(s.app.isNotBlank())return s
        return when(s.op){
            Operation.CHAT,Operation.RIDE -> s.copy(app=preferred(s.op,scope).orEmpty())
            else -> s
        }
    }
    fun opened(pkg:String,scope:String,day:Long):MemoryBook {
        if(!canLearn(pkg))return this
        val old=items.find {it.type==MemoryType.ROUTINE && it.scope==scope && it.value==pkg}
        if(old!=null && old.lastDay>=day)return this
        return put(MemoryItem(MemoryType.ROUTINE,pkg,scope,pkg,Origin.OPEN,(old?.count?:0)+1,day))
    }
    fun suggestions(scope:String)=items.filter {enabled && it.type==MemoryType.ROUTINE && it.scope==scope && it.count>=3 && it.value !in excluded}
    fun verifiedSequence(first:String,second:String,scope:String,day:Long):MemoryBook {
        if(first==second || listOf(first,second).any { !canLearn(it) || PlanSchema.isBlockedPackage(it) })return this
        val row=MemoryItem(MemoryType.SEQUENCE,"$first|$second",scope,second,Origin.VERIFIED,lastDay=day)
        val old=items.find(row::sameSlot)
        if(old!=null && old.lastDay>=day)return this
        return put(row.copy(count=(old?.count ?: 0)+1))
    }
    fun verifiedRoute(steps:List<CrossStep>,scope:String,day:Long,hour:Int=-1):MemoryBook {
        if(steps.any{!canLearn(it.pkg)})return this
        val key=RouteLearning.key(RouteLearning.template(steps) ?: return this) ?: return this
        val slot=MemoryItem(MemoryType.ROUTE,key,scope,steps.first().pkg,Origin.VERIFIED,lastDay=day)
        val old=items.find(slot::sameSlot)
        if(old!=null && day<=old.lastDay)return this
        val band=if(hour in 0..23)hour/4 else -1
        val recent=old?.takeIf{day-it.lastDay<=14}
        val hits=when{
            band<0 -> 0
            recent?.timeBand==band -> recent.timeHits+1
            else -> 1
        }
        return put(slot.copy(count=(recent?.count ?: 0)+1,timeBand=band,timeHits=hits))
    }
    // A confirmed miss withdraws a stale suggestion. No failed query or screen data is stored.
    fun missedSearch(pkg:String,term:String,scope:String,day:Long):MemoryBook {
        val label=TabNavigation.key(term) ?: return this
        if(!canLearn(pkg))return this
        return copy(items=items.map{m->
            val affected=m.scope==scope && m.origin==Origin.VERIFIED && m.lastDay<day && m.missedDay<day && when(m.type){
            MemoryType.SEARCH -> m.value==pkg && m.key=="$pkg|$label"
            MemoryType.ROUTE -> RouteLearning.decode(m.key)?.any{it.pkg==pkg && !it.request.navigate && it.request.term==label}==true
                else -> false
            }
            if(affected)m.copy(count=(m.count-1).coerceAtLeast(0),missedDay=day) else m
        })
    }
    fun verifiedSearch(pkg:String,term:String,scope:String,day:Long,matches:Int):MemoryBook {
        if(matches!=1 || !canLearn(pkg) || PlanSchema.isBlockedPackage(pkg))return this
        val label=TabNavigation.key(term) ?: return this
        val slot=MemoryItem(MemoryType.SEARCH,"$pkg|$label",scope,pkg,Origin.VERIFIED,lastDay=day)
        val old=items.find(slot::sameSlot)
        if(old!=null && day<=old.lastDay)return this
        return put(slot.copy(count=(old?.count ?: 0)+1))
    }

    fun searchHistory(scope:String,today:Long)=items.filter {
        val label=it.key.substringAfter('|')
        it.type==MemoryType.SEARCH && it.scope==scope && it.origin==Origin.VERIFIED && it.count>=3 &&
            it.lastDay in (today-14)..today && canLearn(it.value) && !PlanSchema.isBlockedPackage(it.value) &&
            it.key=="${it.value}|$label" && TabNavigation.key(label)==label
    }
    fun searchIdeas(scope:String,today:Long)=searchHistory(scope,today)
        .groupBy { it.key.substringAfter('|') }.values.mapNotNull { it.singleOrNull() }

    fun verifiedTab(pkg:String,term:String,scope:String,day:Long,direction:String=""):MemoryBook {
        if(direction !in setOf("","up","down"))return this
        val label=TabNavigation.key(term) ?: return this
        if(!canLearn(pkg) || PlanSchema.isBlockedPackage(pkg))return this
        val key=if(direction.isEmpty())"$pkg|$label" else "$pkg|$label|$direction"
        val slot=MemoryItem(MemoryType.TAB,key,scope,pkg,Origin.VERIFIED,lastDay=day)
        val old=items.find(slot::sameSlot)
        if(old!=null && day<=old.lastDay)return this
        return put(slot.copy(count=(old?.count ?: 0)+1))
    }
    fun verifiedChain(ids:List<String>,scope:String,day:Long):MemoryBook {
        if(ids.size !in 2..8 || ids.distinct().size!=ids.size || !learnableTools.containsAll(ids))return this
        return recordTool(ids.joinToString("+"),scope,day)
    }
    fun verifiedTool(id:String,scope:String,day:Long):MemoryBook {
        if(id !in learnableTools)return this
        return recordTool(id,scope,day)
    }
    private fun recordTool(id:String,scope:String,day:Long):MemoryBook {
        if(!canLearn("app.vee"))return this
        val slot=MemoryItem(MemoryType.TOOL,id,scope,"app.vee",Origin.VERIFIED,lastDay=day)
        val old=items.find(slot::sameSlot)
        if(old!=null && day<=old.lastDay)return this
        return put(slot.copy(count=(old?.count ?: 0)+1))
    }
    fun tools(scope:String)=items.filter{it.type==MemoryType.TOOL && it.origin==Origin.VERIFIED &&
        it.scope==scope && it.count>=3 && learnableTools.containsAll(it.key.split("+")) && it.value=="app.vee" && canLearn(it.value)}
    fun tabs(scope:String)=items.filter {
        it.type==MemoryType.TAB && it.scope==scope && it.origin==Origin.VERIFIED && it.count>=3 &&
            canLearn(it.value) && !PlanSchema.isBlockedPackage(it.value) && it.tabRequest()!=null
    }
    fun sequences(scope:String)=items.filter {
        it.type==MemoryType.SEQUENCE && it.origin==Origin.VERIFIED && it.scope==scope &&
            it.count>=3 && canLearn(it.firstApp) && canLearn(it.value)
    }
    fun tone(a:Audience)=items.find{it.type==MemoryType.TONE && it.key==a.name}?.let{Tone.decode(it.value)} ?: Tone.default(a)
    fun learnTone(a:Audience,t:Tone,source:Origin)=put(MemoryItem(MemoryType.TONE,a.name,"*",t.encode(),source))
    fun encode():String {
        val list=JSONArray()
        items.forEach { m->list.put(JSONArray(listOf(m.type.name,m.key,m.scope,m.value,m.origin.name,m.count,m.lastDay,m.previousPkg,m.missedDay,m.timeBand,m.timeHits))) }
        return JSONObject().put("enabled",enabled).put("blocked",JSONArray(excluded.toList())).put("items",list).toString()
    }
    companion object{
        val learnableTools by lazy { ToolCatalog.live().map{it.id}.toSet() }
        private val protectedPackage=Regex("vault|securefolder|password|authenticator|bitwarden|keepass|lastpass|dashlane",RegexOption.IGNORE_CASE)
        fun isProtected(pkg:String)=protectedPackage.containsMatchIn(pkg)
        fun safe(text:String):Boolean {
            val n=Spoken.normalized(text)
            return text.isNotBlank() && !Regex("""(?i)(\p{Nd}|@|https?://|www\.|كلم[هة] (ال)?(سر|مرور)|باسورد|باس وورد|سري|خزنة|خزنه|محمي|رمز|مفتاح|تحقق|كود|password|passcode|secret|private|api.?key|otp|token|pin\b|sk-|vault|[\u202a-\u202e\u2066-\u2069])""").containsMatchIn(n)
                && CloudPlan.create(text,false,0)!=null
        }
        fun validAlias(label:String)=safe(label) && label.trim().matches(Regex("""[\p{L} ]{2,32}""")) &&
            Spoken.normalized(label) !in setOf("الاعدادات","settings","واتساب","واتساب بيزنس","whatsapp","whatsapp business")
        fun decode(raw:String?):MemoryBook {
            if(raw==null)return MemoryBook()
            return runCatching{
                val json=JSONObject(raw)
                val blocked=json.getJSONArray("blocked")
                val excluded=List(blocked.length()){blocked.getString(it)}.toSet()
                val list=json.getJSONArray("items")
                val rows=List(list.length()){i->
                    val r=list.getJSONArray(i)
                    MemoryItem(MemoryType.valueOf(r.getString(0)),r.getString(1),r.getString(2),r.getString(3),
                        Origin.valueOf(r.getString(4)),r.getInt(5),r.getLong(6),r.optString(7,"").takeUnless { it in excluded }.orEmpty(),r.optLong(8,-1),r.optInt(9,-1),r.optInt(10,0))
                }.filterNot{it.value in excluded || it.firstApp in excluded ||
                    (it.type==MemoryType.ROUTE && RouteLearning.decode(it.key)?.any{step->step.pkg in excluded}!=false)}
                MemoryBook(json.getBoolean("enabled"),excluded,rows)
            }.getOrElse{MemoryBook(enabled=false)}
        }
    }
}

/** Only explicitly taught names and known shortcuts can change local routing. */
object MemoryWords {
    private val prefix=Regex("""^(?:افتكري|احفظي ان|اتعلمي ان|لما اقول|remember|انسي|انس|forget|وقفي التعلم|وقف التعلم|pause learning|امسحي الذاكر[هة])(?: |$)""")
    private val assignment=Regex("""^(?:(?:افتكري|احفظي ان|اتعلمي ان|لما اقول|remember) )?(?:لا |قصدي )?(.+?) (?:يعني|يبقي|اقصد|means) (.+)$""")
    fun instruction(n:String)=assignment.matchEntire(n)
    fun handles(input:String,b:MemoryBook):Boolean {
        val n=Spoken.normalized(input)
        if(prefix.containsMatchIn(n))return true
        val key=instruction(n)?.groupValues?.get(1) ?: return false
        return key=="واتس الشغل" || b.items.any{it.type==MemoryType.ALIAS && it.key==key}
    }
}
