package app.vee

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** A missing public phone intent can use a classifier, never a free-form answer. */
object IntentKnowledge {
    // Unknown words could be names. Do not forward them, even if a privacy regex missed them.
    private val vocabulary = """
        عايز عاوز عايزة عاوزه عايزه عاوزة نفسي محتاج محتاجة ممكن لو سمحت سمحتي خليني خلينيلي
        انا افتح افتحي افتحلي افتحيلي هات هاتي هاتلي هاتيلي وريني وديني خدني دخلني شغل شغلي
        طلع طلعلي طلعي طلعيلي روح روحي خش خشي علي في بتاع بتاعة بتاعه برنامج تطبيق بتاعتي
        عشان علشان اقدر اعمل اخد اخذ التقط اصور اتصور صور صورة صوره سيلفي سلفي selfie
        فيديو فيديوهات لقطه لقطة الكاميرا كاميرا فوتو اسجل اشوف اعرض البوم الصور المعرض
        اعدل تعديل امنتج اقطع قص فلتر فلاتر افتكر احسب اجمع اطرح اضرب اقسم الحساب الالة
        الحاسبة الحاسبه حسابات عمليات رياضية رياضيه ارقام عملية عمليه حسابية حسابيه حسبة حسبه
        منبه المنبه الساعة الساعه الوقت كام دلوقتي حاليا موقت مؤقت تايمر تايم اعرف التقويم
        التاريخ النتيجة المواعيد اتصفح ادخل النت الانترنت الويب متصفح المتصفح براوزر كروم
        الملفات مدير ملفات اشغل اسمع اغنية اغنيه اغاني موسيقي مزيكا صوت ميوزك سبوتيفاي
        اتفرج اشاهد مشاهدة مشاهده مسلسل فيلم افلام نتفلكس يوتيوب اليوتيوب تيوب يو
        الخريطة الخريطه الخرائط خرايط خرائط ملاحة اروح اعدادات الاعدادات الضبط اغير اظبط
        الموبايل التليفون الجهاز النظام الانستا انستا انستجرام فيس الفيس فيسبوك تليجرام
        لي ل اللي حاجة حاجه بقى بقي كده كدا بليز بسرعة بسرعه بتفتح بتشغل اقدر منه عليه
        please take a photo selfie picture camera show me calculator math timer browser watch
        video music play open launch go to app clock time settings gallery files youtube chrome
        netflix spotify instagram facebook telegram
    """.trimIndent().split(Regex("""\s+""")).toSet()
    private val apps = mapOf("camera" to "الكاميرا","calculator" to "الحاسبة","clock" to "الساعة",
        "calendar" to "التقويم","settings" to "الإعدادات","youtube" to "يوتيوب","chrome" to "كروم",
        "netflix" to "نتفلكس","spotify" to "سبوتيفاي","telegram" to "تليجرام","instagram" to "انستا","facebook" to "فيسبوك")
    private val roles = mapOf("gallery" to "عرض الصور","editphoto" to "تعديل الصور","browser" to "تصفح الانترنت",
        "files" to "ادارة الملفات","music" to "تشغيل موسيقى","video" to "مشاهدة فيديو","maps" to "خرائط وملاحة")

    fun publicKey(input:String):String? {
        if(input.length>115 || !MemoryBook.safe(input) || Normalizer.isMultiStep(input))return null
        val key=Spoken.normalized(input)
        return key.takeIf { it.length in 3..100 && it.split(' ').all { word -> word in vocabulary } }
    }

    fun localResult(code:String,appsOnDevice:List<Installed>,memory:MemoryBook,scope:String):Decision? {
        if(code=="time")return Decision.Run(Task(Skill.TIME))
        roles[code]?.let { role ->
            if(appsOnDevice.none { AppKnowledge.description(it)==role })return null
            return AppKnowledge.choose(role,appsOnDevice,memory,scope)
        }
        val name=apps[code] ?: return null
        return when(val result=AppResolver.resolve(name,appsOnDevice,memory,scope)){
            is AppMatch.Exact -> Decision.Run(Task(Skill.OPEN,result.app.pkg))
            is AppMatch.Ambiguous -> AppKnowledge.ask(name,result.candidates)
            else -> null
        }
    }

    fun learned(key:String,installed:List<Installed>,book:MemoryBook,scope:String):Decision.Run? {
        val pkg=book.resolve(key,scope) ?: return null
        if(PlanSchema.isBlockedPackage(pkg) || installed.none { it.pkg==pkg })return null
        return Decision.Run(Task(Skill.OPEN,pkg))
    }

    private data class Pending(val key:String,val pkg:String,val until:Long,val start:Long,val route:String,val dispatched:Boolean=false)
    private var pending:Pending?=null
    var status by mutableStateOf("")
        private set
    private fun now()=SystemClock.elapsedRealtime()
    fun cancel(){pending=null}
    fun launched(pkg:String,ok:Boolean){
        pending=pending?.takeIf { ok && it.pkg==pkg }?.copy(dispatched=true)
    }
    private data class Seen(val pkg:String,val style:String,val at:Long)
    private var seen:Seen?=null
    fun forgetVisit(){ seen=null }
    fun observed(c:ChatAccess,pkg:String) {
        val p=pending ?: return
        if(now()>=p.until){pending=null;return}
        if(!p.dispatched || p.pkg!=pkg || c.rootInActiveWindow?.packageName?.toString()!=pkg)return
        pending=null
        if(!TaskClock.unlocked(c))return
        val duration=now()-p.start
        val b=c.book()
        val previous=seen
        seen=null
        if(b.canLearn(pkg) && !PlanSchema.isBlockedPackage(pkg)){
            val style=c.currentStyle().name
            val at=now()
            if(previous!=null && previous.style==style && at-previous.at in 1L..120_000L){
                val day=java.time.LocalDate.now().toEpochDay()
                c.changeBook { it.verifiedSequence(previous.pkg,pkg,style,day) }
            }
            seen=Seen(pkg,style,at)
        }
        var saved=false
        if(p.key.isNotEmpty() && b.canLearn(pkg) && !PlanSchema.isBlockedPackage(pkg) &&
            b.resolve(p.key,"*")==null && MemoryBook.validAlias(p.key)){
            c.changeBook { it.alias(p.key,pkg,Origin.VERIFIED) }
            saved=true
        }
        status=p.route+" • ظهر التطبيق بعد "+duration+" مللي ثانية"+if(saved)" • اتحفظ في الذاكرة" else ""
    }

    private var active=false
    suspend fun route(c:Context,command:String,local:Decision,start:Long,heardAt:Long=start):Decision {
        pending=null
        fun finish(result:Decision,source:String,key:String=""):Decision {
            val elapsed=now()-heardAt
            val label=if(heardAt>start)"تفريغ "+(heardAt-start)+" مللي ثانية • "+source else source
            status=label+" • فهم خلال "+elapsed+" مللي ثانية"
            if(result is Decision.Run && result.task.skill==Skill.OPEN && result.task.packages.isEmpty()){
                val exact=c.deviceMatch(result.task.value) as? AppMatch.Exact
                if(exact!=null)pending=Pending(key,exact.app.pkg,now()+5000,start,status)
            }
            return result
        }
        val b=c.book()
        val scope=c.currentStyle().name
        val unknown=local is Decision.Say && local.unknown
        val opening=(local as? Decision.Run)?.task?.takeIf { it.skill==Skill.OPEN && it.packages.isEmpty() && it.value.isNotBlank() }
        if(!unknown && opening==null)return finish(local,"محلي")
        val phrase=Spoken.normalized(command)
        if(b.resolve(phrase,scope)!=null)
            learned(phrase,c.directory(),b,scope)?.let { return finish(it,"الذاكرة") }
        if(opening!=null && c.deviceMatch(opening.value) !is AppMatch.NotFound)return finish(local,"محلي")
        val key=publicKey(command) ?: return finish(local,"محلي")
        if(!Cloud.canClassify(c) || active)return finish(local,"محلي")
        val budget=(start+1950-now()).coerceAtMost(1750)
        if(budget<200)return finish(local,"المهلة خلصت")
        active=true
        val response=CompletableDeferred<String?>()
        val app=c.applicationContext
        val code=try {
            withTimeoutOrNull(budget){
                Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext,Runnable {
                    if(response.isActive)response.complete(runCatching { Cloud.classify(app,key) }.getOrNull())
                })
                response.await()
            }
        } finally { response.cancel();active=false }
        if(!Cloud.canClassify(c) || now()-start>=2000 || code==null)
            return finish(local,"تعذّر فهم AI")
        val resolved=localResult(code,c.directory(),c.book(),scope) ?: return finish(local,"AI محتاج توضيح")
        return finish(resolved,"AI",key)
    }
}
