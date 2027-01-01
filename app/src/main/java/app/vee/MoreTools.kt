package app.vee

import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import org.json.JSONObject

object MoreTools {
    val guides=setOf("list_skills","add_skill","remove_skill","enable_skill","disable_skill","update_skill",
        "preview_skill_import","save_skill_draft","load_skill_detail","rollback_skill","list_skill_proposals",
        "accept_skill_proposal","reject_skill_proposal","plugin_search","plugin_request_install")
    private val extra=setOf("device_app_sensitive_audit","system_settings_set_user_rotation","sysinfo_thread",
        "shortcut_save_agent_prompt","shortcut_save_direct_tool","play_store_check_app","calendar_local_events",
        "calendar_open_event","purchase_query","purchase_recommendations","travel_plan_append_days","travel_plan_read","travel_plan_exists")
    val labels=(guides+extra+ToolCatalog.all.map{it.id}.filter{it.startsWith("scheduled_task_") || it.startsWith("system_settings_open_")})
        .associateWith{requireNotNull(ToolCatalog.byId(it)).nameAr} + ("list_skills" to "إدارة المهارات")
    val fields=mapOf(
        "system_settings_set_user_rotation" to "اقفل التدوير التلقائي واكتب 0 أو 90 أو 180 أو 270",
        "sysinfo_thread" to "عنوان الإشعار بالضبط",
        "shortcut_save_direct_tool" to "اسم الاختصار","shortcut_save_agent_prompt" to "اسم الاختصار",
        "play_store_check_app" to "اسم الحزمة زي com.example.app",
        "calendar_open_event" to "رقم الحدث")
    val background=setOf("device_app_sensitive_audit","calendar_local_events")
    val panels=mapOf(
        "system_settings_open_battery_optimization_entry" to Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
        "system_settings_open_battery_saver_settings" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
        "system_settings_open_date_time_settings" to Settings.ACTION_DATE_SETTINGS,
        "system_settings_open_hotspot_entry" to "android.settings.TETHER_SETTINGS",
        "system_settings_open_location_entry" to Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    fun append(raw:String,name:String,days:String):String{
        require(days.isNotBlank())
        return ExtraRequests.trips(raw,name,JSONObject(raw).getString(name)+"\n"+days,false)
    }
    fun rotation(input:String)=listOf("0","90","180","270").indexOf(input).also{require(it>=0)}
    fun run(c:Context,id:String,a:String,b:String):String=with(c){
        check(TaskClock.unlocked(c) && ToolCatalog.available(c,id))
        when(id){
            in panels -> {
                startActivity(Intent(panels.getValue(id)))
                "فتحت الإعدادات. كمل اختيارك هناك."
            }
            "device_app_sensitive_audit" -> {
                val excluded=book().excluded
                val permissions=listOf("RECORD_AUDIO","CAMERA","READ_CONTACTS","ACCESS_FINE_LOCATION","READ_SMS","READ_CALL_LOG","READ_CALENDAR","READ_MEDIA_IMAGES")
                directory().distinctBy { it.pkg }.filterNot{it.pkg in excluded || PlanSchema.isBlockedPackage(it.pkg)}.mapNotNull{app->
                    val grants=permissions.filter{packageManager.checkPermission("android.permission."+it,app.pkg)==PackageManager.PERMISSION_GRANTED}
                    if(grants.isEmpty())null else app.label+" • "+grants.joinToString()
                }.joinToString("\n").ifEmpty{"مفيش صلاحيات من المجموعة المفحوصة في التطبيقات الظاهرة"}
            }
            "system_settings_set_user_rotation" -> {
                val value=rotation(a)
                check(Settings.System.canWrite(c))
                check(Settings.System.getInt(contentResolver,Settings.System.ACCELEROMETER_ROTATION)==0)
                val key=Settings.System.USER_ROTATION
                check(Settings.System.putInt(contentResolver,key,value) && Settings.System.getInt(contentResolver,key)==value)
                "اتحفظ اتجاه $a درجة. التطبيق المفتوح ممكن يفرض اتجاه تاني."
            }
            "sysinfo_thread" -> {
                check(TaskClock.access(c)&&ToolCatalog.available(c,"sysinfo_query")&&a.isNotBlank())
                NotificationLog.snapshot().filter{it.first==a}.joinToString("\n"){it.second}.ifEmpty{"مفيش تطابق في آخر ١٢ إشعار"}
            }
            "calendar_local_events" -> {
                contentResolver.query(CalendarContract.Events.CONTENT_URI,arrayOf("_id","title","dtstart"),
                    "account_type=? AND deleted=0 AND dtstart>=?",arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL,System.currentTimeMillis().toString()),"dtstart ASC")!!.use{cursor->
                    buildList {
                        while(size<30 && cursor.moveToNext())add("#"+cursor.getLong(0)+" • "+cursor.getString(1)+" • "+java.util.Date(cursor.getLong(2)))
                    }.joinToString("\n").ifEmpty{"مفيش أحداث محلية قادمة"}
                }
            }
            "calendar_open_event" -> {
                val uri=ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI,a.toLong().also{require(it>0)})
                check(contentResolver.query(uri,arrayOf("_id"),null,null,null)?.use{it.moveToFirst()}==true)
                startActivity(Intent(Intent.ACTION_VIEW,uri))
                "سلمت الحدث لتطبيق التقويم"
            }
            "play_store_check_app" -> {
                require(a.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+""")) && !PlanSchema.isBlockedPackage(a) && a !in book().excluded)
                startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=$a")).setPackage("com.android.vending"))
                "راجع التوفر في صفحة المتجر"
            }
            "travel_plan_exists","travel_plan_read","travel_plan_append_days" -> {
                require(a.isNotBlank())
                val raw=prefs.getString("travelPlans","{}")!!
                val trips=JSONObject(raw)
                when{
                    !trips.has(a) && id=="travel_plan_append_days"->error("missing trip")
                    !trips.has(a)->"الرحلة مش موجودة"
                    id=="travel_plan_exists"->"الرحلة موجودة"
                    id=="travel_plan_read"->trips.getString(a)
                    else->{prefs.edit().putString("travelPlans",append(raw,a,b)).apply();"ضفت الأيام"}
                }
            }
            "shortcut_save_agent_prompt","shortcut_save_direct_tool" -> {
                val keys=JSONObject(prefs.getString(id,"{}")!!)
                require(a.length in 1..50 && !keys.has(a) && keys.length()<40 && b.length in 1..300)
                if(id.endsWith("prompt"))require(!PlanSchema.hasSensitiveData(b)&& !PlanSchema.hasBlockedContent(b))
                else require(b in ExtraRequests.labels && !b.startsWith("shortcut_save_") && ToolCatalog.available(c,b))
                prefs.edit().putString(id,keys.put(a,b).toString()).apply()
                "حفظت الاختصار. افتح نفس الشاشة لمراجعته."
            }
            "purchase_query","purchase_recommendations" -> {
                val used=MonthlyMeter(prefs).used()
                val cap=prefs.getInt("demoCap",0)
                "محاكاة محلية فقط • $used من $cap وحدة تجريبية الشهر ده. "+when{
                    id=="purchase_query"->"مفيش فواتير أو شراء."
                    used>=cap->"استخدم التخطيط المحلي."
                    else->"فاضل ${cap-used} وحدة للمحاكاة."
                }
            }
            else->error("unknown tool")
        }
    }
}
