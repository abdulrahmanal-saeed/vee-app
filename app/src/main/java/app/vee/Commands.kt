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
        if(intent==null) return failed(tr("مش لاقية التطبيق ده", "I can't find that app"))
        return try {
            if(this !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Reply(msg,Mood.Wink)
        } catch (_:ActivityNotFoundException){ failed(tr("مفيش تطبيق متاح للأمر ده", "No app is available for that")) }
          catch (_:SecurityException){ failed(tr("الموبايل منع فتح التطبيق", "The phone blocked opening the app")) }
    }
    if(task.missing!=null)return failed(task.skill.slot)
    when(task.skill){
        Skill.HELLO -> return Reply(tr("أهلاً، أنا معاك. تحب أعمل إيه على الموبايل؟", "Hi, I'm with you. What should I do on the phone?"),Mood.Wink)
        Skill.TIME -> return Reply(android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date()),Mood.Speaking)
        Skill.NOTE -> {
            prefs.edit().putString("notes",JSONArray(listOf(task.value)+notes()).toString()).apply()
            return Reply(tr("حفظت الملاحظة على الموبايل", "Saved the note on the phone"),Mood.Delight)
        }
        Skill.MAP -> return launch(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(task.value))),tr("طلبت فتح الخريطة", "Asked to open the map"))
        Skill.ALARM -> {
            val h=task.value.substringBefore(":").toIntOrNull()
            val m=task.value.substringAfter(":","").toIntOrNull()
            if(h==null || m==null || h !in 0..23 || m !in 0..59)return failed(tr("راجع وقت المنبّه", "Check the alarm time"))
            return launch(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,h)
                .putExtra(AlarmClock.EXTRA_MINUTES,m).putExtra(AlarmClock.EXTRA_SKIP_UI,false),tr("راجع المنبه في تطبيق الساعة", "Check the alarm in the clock app"))
        }
        Skill.OPEN -> Unit
    }
    val name=task.value.normal().trimEnd('.','!','؟','?','،')
    if(task.packages.isNotEmpty()){
        if(PlanRunner.isActive())return failed(tr("فيه خطة شغالة، استنى لما تخلص", "A plan is running, wait for it to finish"))
        val steps=task.packages.mapIndexed { i,pkg ->
            PlanStep("s$i",PlanOp.APP_OPEN,pkg,dependsOn=if(i==0)emptyList() else listOf("s"+(i-1)),
                onFail=OnFailPolicy.STOP_HANDOVER)
        }
        PlanRunner.start(this,StructuredPlan(PlanSchema.VERSION,"local-"+java.util.UUID.randomUUID(),
            "فتح التطبيقات بالترتيب",PlanRisk.SAFE,true,steps))
        return Reply(tr("بدأت فتح التطبيقات بالترتيب", "Started opening the apps in order"),Mood.Wink)
    }
    val match=deviceMatch(name)
    if(match is AppMatch.Blocked) return failed(tr("التطبيق محمي أو مستبعد من التحكم", "The app is protected or excluded from control"))
    if(match is AppMatch.Ambiguous) {
        val spec=ActionSpec(Operation.APP,name,choices=match.candidates.map { it.pkg }.toSet())
        return handle(Decision.Prepare(spec))
    }
    if(match !is AppMatch.Exact) {
        if(name in listOf("الاعدادات","settings","الضبط") && "com.android.settings" !in book().excluded)
            return launch(Intent(android.provider.Settings.ACTION_SETTINGS),tr("طلبت فتح الإعدادات", "Asked to open Settings"))
        if(MemoryBook.validAlias(name) && !Normalizer.isMultiStep(name)){
            val excluded=book().excluded
            val apps=directory().filter { it.pkg !in excluded && !PlanSchema.isBlockedPackage(it.pkg) }
            return handle(AppKnowledge.ask(name,apps))
        }
        return failed(tr("مش لاقية التطبيق بالاسم ده. اكتب اسمه زي ما ظاهر في تطبيقاتك أو علّمني اسم بديل.", "I can't find an app with that name. Type it as it shows in your apps, or teach me another name."))
    }
    val app=match.app
    val result=launch(packageManager.getLaunchIntentForPackage(app.pkg),tr("طلبت فتح ", "Asked to open ")+app.label)
    if(task.timeAnswer.isNotEmpty()) {
        android.widget.Toast.makeText(this,task.timeAnswer,android.widget.Toast.LENGTH_LONG).show()
    }
    IntentKnowledge.launched(app.pkg,result.mood==Mood.Wink)
    if(result.mood==Mood.Wink)openedFromVee(app.pkg)
    return if(task.timeAnswer.isBlank()) result else result.copy(text=task.timeAnswer+" • "+result.text)
}
