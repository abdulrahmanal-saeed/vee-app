package app.vee

import android.content.*
import android.net.Uri
import android.provider.AlarmClock
import org.json.JSONArray

data class Reply(val text:String,val mood:Mood)

fun Context.notes():List<String>{
    val array=JSONArray(prefs.getString("notes","[]"))
    return List(array.length()){ array.getString(it) }
}

private fun String.normal()=lowercase().replace(Regex("[أإآ]"),"ا").replace("ى","ي")
    .replace(Regex("[ًٌٍَُِّْـ]"),"").trim()

fun Context.respond(decision:Decision):Reply {
    if(decision is Decision.Say) return Reply(decision.message,if(decision.waiting) Mood.Listening else Mood.Wink)
    if(decision is Decision.Prepare)return handle(decision)
    val task=(decision as Decision.Run).task
    fun failed(msg:String)=Reply(msg,Mood.Confused)
    fun launch(intent:Intent?,msg:String):Reply {
        if(intent==null) return failed("مش لاقية التطبيق ده")
        return try {
            if(this !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Reply(msg,Mood.Wink)
        } catch (_:ActivityNotFoundException){ failed("مفيش تطبيق متاح للأمر ده") }
          catch (_:SecurityException){ failed("الموبايل منع فتح التطبيق") }
    }
    if(task.missing!=null)return failed(task.skill.slot)
    when(task.skill){
        Skill.HELLO -> return Reply("أهلاً، أنا معاك. تحب أعمل إيه على الموبايل؟",Mood.Wink)
        Skill.TIME -> return Reply(android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date()),Mood.Speaking)
        Skill.NOTE -> {
            prefs.edit().putString("notes",JSONArray(listOf(task.value)+notes()).toString()).apply()
            return Reply("حفظت الملاحظة على الموبايل",Mood.Delight)
        }
        Skill.MAP -> return launch(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(task.value))),"طلبت فتح الخريطة")
        Skill.ALARM -> {
            val h=task.value.substringBefore(":").toIntOrNull()
            val m=task.value.substringAfter(":","").toIntOrNull()
            if(h==null || m==null || h !in 0..23 || m !in 0..59)return failed("راجع وقت المنبّه")
            return launch(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,h)
                .putExtra(AlarmClock.EXTRA_MINUTES,m).putExtra(AlarmClock.EXTRA_SKIP_UI,false),"راجع المنبه في تطبيق الساعة")
        }
        Skill.OPEN -> Unit
    }
    val name=task.value.normal().trimEnd('.','!','؟','?','،')
    if(task.packages.isNotEmpty()){
        if(PlanRunner.isActive())return failed("فيه خطة شغالة، استنى لما تخلص")
        val steps=task.packages.mapIndexed { i,pkg ->
            PlanStep("s$i",PlanOp.APP_OPEN,pkg,dependsOn=if(i==0)emptyList() else listOf("s"+(i-1)),
                onFail=OnFailPolicy.STOP_HANDOVER)
        }
        PlanRunner.start(this,StructuredPlan(PlanSchema.VERSION,"local-"+java.util.UUID.randomUUID(),
            "فتح التطبيقات بالترتيب",PlanRisk.SAFE,true,steps))
        return Reply("بدأت فتح التطبيقات بالترتيب",Mood.Wink)
    }
    val match=deviceMatch(name)
    if(match is AppMatch.Blocked) return failed("التطبيق محمي أو مستبعد من التحكم")
    if(match is AppMatch.Ambiguous) {
        val spec=ActionSpec(Operation.APP,name,choices=match.candidates.map { it.pkg }.toSet())
        return handle(Decision.Prepare(spec))
    }
    if(match !is AppMatch.Exact) {
        if(name in listOf("الاعدادات","settings","الضبط") && "com.android.settings" !in book().excluded)
            return launch(Intent(android.provider.Settings.ACTION_SETTINGS),"طلبت فتح الإعدادات")
        if(MemoryBook.validAlias(name) && !Normalizer.isMultiStep(name)){
            val excluded=book().excluded
            val apps=directory().filter { it.pkg !in excluded && !PlanSchema.isBlockedPackage(it.pkg) }
            return handle(AppKnowledge.ask(name,apps))
        }
        return failed("مش لاقية التطبيق بالاسم ده. اكتب اسمه زي ما ظاهر في تطبيقاتك أو علّمني اسم بديل.")
    }
    val app=match.app
    val result=launch(packageManager.getLaunchIntentForPackage(app.pkg),"طلبت فتح "+app.label)
    if(task.timeAnswer.isNotEmpty()) {
        android.widget.Toast.makeText(this,task.timeAnswer,android.widget.Toast.LENGTH_LONG).show()
    }
    IntentKnowledge.launched(app.pkg,result.mood==Mood.Wink)
    if(result.mood==Mood.Wink)openedFromVee(app.pkg)
    return if(task.timeAnswer.isBlank()) result else result.copy(text=task.timeAnswer+" • "+result.text)
}
