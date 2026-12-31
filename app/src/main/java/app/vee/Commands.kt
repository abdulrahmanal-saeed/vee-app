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
        Skill.HELLO -> return Reply(currentStyle().ready,Mood.Wink)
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
    if(name in listOf("الاعدادات","settings")) return launch(Intent(android.provider.Settings.ACTION_SETTINGS),"طلبت فتح الإعدادات")
    val learned=book().resolve(name,currentStyle().name)
    if(name=="واتس الشغل" && learned==null)
        return handle(Decision.Prepare(ActionSpec(Operation.APP,name,alias=name)))
    val alias=learned ?: when(name){
        "whatsapp business","واتساب بيزنس","واتس بيزنس" -> "com.whatsapp.w4b"
        "whatsapp","واتس","الواتس","واتساب","الواتساب","واتس اب","الواتس اب" -> "com.whatsapp"
        "الايميل","جيميل" -> "com.google.android.gm"
        "الخرائط","خرائط" -> "com.google.android.apps.maps"
        "youtube","يوتيوب","اليوتيوب" -> "com.google.android.youtube"
        else -> null
    }
    val pm=packageManager
    val matches=if(alias==null)directory().filter {it.label.normal()==name} else emptyList()
    if(matches.size>1)return handle(Decision.Prepare(ActionSpec(Operation.APP,task.value)))
    val pkg=alias ?: matches.singleOrNull()?.pkg
    val result=launch(pkg?.let { pm.getLaunchIntentForPackage(it) },"طلبت فتح $name")
    if(pkg!=null && result.mood==Mood.Wink)openedFromVee(pkg)
    return result
}
