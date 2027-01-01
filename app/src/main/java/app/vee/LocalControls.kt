package app.vee

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings

enum class LocalControl(val panel:String?=null) {
    POWER, STORAGE, VOLUME, LOUDER, QUIETER,
    WIFI(Settings.ACTION_WIFI_SETTINGS), BLUETOOTH(Settings.ACTION_BLUETOOTH_SETTINGS),
    DISPLAY(Settings.ACTION_DISPLAY_SETTINGS), SOUND(Settings.ACTION_SOUND_SETTINGS),
    LOCATION(Settings.ACTION_LOCATION_SOURCE_SETTINGS), NETWORK(Settings.ACTION_WIRELESS_SETTINGS),
    APPS(Settings.ACTION_APPLICATION_SETTINGS), BATTERY(Settings.ACTION_BATTERY_SAVER_SETTINGS);

    companion object {
        fun parse(raw:String):LocalControl? {
            val line=Spoken.normalized(Spoken.commandText(raw))
            when(line){
                "البطارية كام","البطاريه كام","الشحن كام","فاضل كام في البطارية","حالة البطارية" -> return POWER
                "المساحة الفاضية","فاضل مساحة قد ايه","المساحة المتاحة" -> return STORAGE
                "صوت الميديا كام","مستوي صوت الميديا" -> return VOLUME
                "علي صوت الميديا","زودي صوت الميديا","ارفع صوت الميديا" -> return LOUDER
                "وطي صوت الميديا","قللي صوت الميديا","خفض صوت الميديا" -> return QUIETER
            }
            val name=Regex("افتحي? (?:اعدادات|ضبط) (.+)").matchEntire(line)?.groupValues?.get(1) ?: return null
            return when(name.removePrefix("ال")){
                "واي فاي","وايفاي","wifi" -> WIFI
                "بلوتوث","bluetooth" -> BLUETOOTH
                "شاشة","شاشه","سطوع" -> DISPLAY
                "صوت" -> SOUND
                "موقع" -> LOCATION
                "شبكة","شبكه","شبكات" -> NETWORK
                "تطبيقات" -> APPS
                "بطارية","بطاريه","توفير الطاقة" -> BATTERY
                else -> null
            }
        }
    }
}

fun Context.localControl(command:String):Reply? {
    val op=LocalControl.parse(command) ?: return null
    fun failed(text:String)=Reply(text,Mood.Confused)
    if(!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current!=null)
        return failed("افتح القفل وخلّص الطلب الحالي الأول")
    return try {
        when(op){
            LocalControl.POWER -> {
                val battery=getSystemService(BatteryManager::class.java)
                val percent=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if(percent !in 0..100)return failed("مش قادرة أقرا نسبة الشحن")
                Reply("البطارية $percent٪"+if(battery.isCharging)" وبتشحن دلوقتي" else "",Mood.Speaking)
            }
            LocalControl.STORAGE -> {
                val gb=StatFs(Environment.getDataDirectory().path).availableBytes/1_000_000_000.0
                Reply("فاضل حوالي "+String.format(java.util.Locale.ROOT,"%.1f",gb)+" جيجابايت",Mood.Speaking)
            }
            LocalControl.VOLUME,LocalControl.LOUDER,LocalControl.QUIETER -> {
                val audio=getSystemService(AudioManager::class.java)
                val stream=AudioManager.STREAM_MUSIC
                val before=audio.getStreamVolume(stream)
                if(op!=LocalControl.VOLUME)audio.adjustStreamVolume(stream,
                    if(op==LocalControl.LOUDER)AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,AudioManager.FLAG_SHOW_UI)
                val after=audio.getStreamVolume(stream)
                val label="صوت الميديا $after من "+audio.getStreamMaxVolume(stream)
                if(op!=LocalControl.VOLUME && after==before)failed("المستوى متغيّرش • "+label)
                else Reply(label,Mood.Speaking)
            }
            else -> {
                val pkg="com.android.settings"
                if(pkg in book().excluded)return failed("الإعدادات مستبعدة")
                val target=Intent(requireNotNull(op.panel)).setPackage(pkg)
                val specific=target.resolveActivity(packageManager)!=null
                val intent=if(specific)target else Intent(Settings.ACTION_SETTINGS).setPackage(pkg)
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Reply(if(specific)"طلبت فتح الإعداد المطلوب، راجعه بنفسك" else "طلبت فتح الإعدادات العامة، اختار القسم بنفسك",Mood.Wink)
            }
        }
    }catch(_:Exception){failed("مش قادرة أتأكد من النتيجة، راجعها على الموبايل")}
}
