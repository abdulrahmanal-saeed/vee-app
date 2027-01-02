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
                "المساحه الفاضيه","المساحة الفاضية","فاضل مساحة قد ايه","المساحة المتاحة" -> return STORAGE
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
    if(this !is ToolProbe){
        val appName=Regex("""^(?:استكشفي|استكشف|explore) (?:تطبيق )?(.{1,44})$""",RegexOption.IGNORE_CASE)
            .matchEntire(Spoken.commandText(command))?.groupValues?.get(1)
        if(appName!=null){
            if(!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current!=null)return Reply("راجعي حالة الجهاز",Mood.Confused)
            val pkg=(resolveApp(appName) as? AppMatch.Exact)?.app?.pkg
            if(pkg==null || !CrossPlan.permitted(pkg) || pkg in book().excluded ||
                !ToolCatalog.available(this,"launch_app") || !ToolCatalog.available(this,"get_screen_info") ||
                Domain.VISION in SkillClock.off(this))return Reply("راجع اسم التطبيق وأدوات الفتح وقراءة الشاشة",Mood.Confused)
            startActivity(Intent(this,ExploreActivity::class.java).putExtra("pkg",pkg))
            return Reply("راجع الاستكشاف",Mood.Idle)
        }
    }
    if(this !is ToolProbe && CrossPlan.parse(command)!=null){
        if(!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current!=null)return Reply("في طلب شغال أو الجهاز مقفول",Mood.Confused)
        startActivity(Intent(this,CrossReview::class.java).putExtra("goal",command))
        return Reply("براجع التطبيقات بالترتيب",Mood.Idle)
    }
    if(this !is ToolProbe && ScreenFind.parse(command)!=null)return null
    if(this !is ToolProbe && TaskClock.unlocked(this) && !PlanRunner.isActive() && Handoff.current==null &&
        (command.startsWith("خططي ") || OpenTools.separator.containsMatchIn(command) || ToolCatalog.byId(command.substringBefore(':').trim())!=null)){
        val goal=command.removePrefix("خططي ").trim()
        val planned=if(this is android.app.Activity)runCatching{OpenTools.bindAll(this,goal)}.getOrNull() else null
        if(planned!=null || OpenTools.separator.containsMatchIn(goal) || ToolCatalog.byId(goal.substringBefore(':').trim())!=null){
            startActivity(Intent(this,OpenExecution::class.java).putExtra("goal",goal))
            return Reply("براجع الخطوات",Mood.Idle)
        }
        return null
    }
    ExtraRequests.match(command)?.let { id -> return extraTool(id) }
    if(Spoken.normalized(Spoken.commandText(command)) in setOf("خدي لقطه شاشه","خدي لقطة شاشة","صوري الشاشه","صوري الشاشة","take screenshot"))
        return guarded("screenshot_take",command){
            startActivity(Intent(this,Vision::class.java))
            Reply(tr("اختار التقاط الشاشة ووافق على لقطة واحدة","Select screen capture and approve one frame"),Mood.Wink)
        }
    if(ScreenFind.parse(command)!=null || command.startsWith("خططي "))return null
    complexTool(command)?.let { return it }
    notesTool(command)?.let { return it }
    deviceTool(command)?.let { return it }
    screenTool(command)?.let { return it }
    systemTool(command)?.let { return it }
    networkTool(command)?.let { return it }
    appTool(command)?.let { return it }
    personalTool(command)?.let { return it }
    webTool(command)?.let { return it }
    automationTool(command)?.let { return it }
    quickTool(command)?.let { return it }
    val op=LocalControl.parse(command) ?: return null
    val id=when(op){
        LocalControl.POWER -> "device_battery_status"
        LocalControl.STORAGE -> "device_storage_status"
        LocalControl.VOLUME -> "volume_status"
        LocalControl.LOUDER,LocalControl.QUIETER -> "volume_adjust_stream"
        LocalControl.LOCATION -> "system_settings_open_location_entry"
        LocalControl.BATTERY -> "system_settings_open_battery_saver_settings"
        else -> "system_panel_open"
    }
    return guarded(id,command){ performControl(op) }
}

private fun Context.performControl(op:LocalControl):Reply {
    fun failed(text:String)=Reply(text,Mood.Confused)
    if(!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current!=null)
        return failed(tr("افتح القفل وخلّص الطلب الحالي الأول", "Unlock the phone and finish the current request first"))
    return try {
        when(op){
            LocalControl.POWER -> {
                val battery=getSystemService(BatteryManager::class.java)
                val percent=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if(percent !in 0..100)return failed(tr("مش قادرة أقرا نسبة الشحن", "I can't read the battery level"))
                Reply(tr("البطارية $percent٪", "Battery $percent%")+if(battery.isCharging)tr(" وبتشحن دلوقتي", " and charging now") else "",Mood.Speaking)
            }
            LocalControl.STORAGE -> {
                val gb=StatFs(Environment.getDataDirectory().path).availableBytes/1_000_000_000.0
                Reply(tr("فاضل حوالي ", "About ")+String.format(java.util.Locale.ROOT,"%.1f",gb)+tr(" جيجابايت", " GB free"),Mood.Speaking)
            }
            LocalControl.VOLUME,LocalControl.LOUDER,LocalControl.QUIETER -> {
                val audio=getSystemService(AudioManager::class.java)
                val stream=AudioManager.STREAM_MUSIC
                val before=audio.getStreamVolume(stream)
                if(op!=LocalControl.VOLUME)audio.adjustStreamVolume(stream,
                    if(op==LocalControl.LOUDER)AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,AudioManager.FLAG_SHOW_UI)
                val after=audio.getStreamVolume(stream)
                val label=tr("صوت الميديا $after من ", "Media volume $after of ")+audio.getStreamMaxVolume(stream)
                if(op!=LocalControl.VOLUME && after==before)failed(tr("المستوى متغيّرش • ", "The level didn't change • ")+label)
                else Reply(label,Mood.Speaking)
            }
            else -> {
                val pkg="com.android.settings"
                if(pkg in book().excluded)return failed(tr("الإعدادات مستبعدة", "Settings is excluded"))
                val target=Intent(requireNotNull(op.panel)).setPackage(pkg)
                val specific=target.resolveActivity(packageManager)!=null
                val intent=if(specific)target else Intent(Settings.ACTION_SETTINGS).setPackage(pkg)
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Reply(if(specific)tr("طلبت فتح الإعداد المطلوب، راجعه بنفسك", "Asked to open that setting, check it yourself") else tr("طلبت فتح الإعدادات العامة، اختار القسم بنفسك", "Asked to open Settings, pick the section yourself"),Mood.Wink)
            }
        }
    }catch(_:Exception){failed(tr("مش قادرة أتأكد من النتيجة، راجعها على الموبايل", "I can't confirm the result, check it on the phone"))}
}
