package app.vee

import android.app.Activity
import android.content.*
import android.net.Uri
import android.provider.AlarmClock
import org.json.JSONObject

// Build a plan using the same command handlers as a single spoken request.
// The probe captures a deferred action at the gate. It never submits a permission request.
class ToolProbe(c:Context):ContextWrapper(c){
    var call:BoundTool?=null
    fun capture(id:String,command:String,action:(()->Reply)?):Reply{
        check(call==null)
        call=BoundTool(requireNotNull(ToolCatalog.byId(id)),command,action)
        return Reply("",Mood.Idle)
    }
}

data class BoundTool(val tool:Tool,val command:String,val action:(()->Reply)?){
    val id get()=tool.id
    val handoff get()=tool.status==ToolStatus.HANDOFF || id in OpenTools.external
}

object OpenTools {
    val external=setOf("system_panel_open","system_panel_open_notifications","system_panel_open_quick_settings",
        "launch_app","camera_open_photo","screenshot_take","dnd_open_policy_access_settings","screen_run_segment")
    val reads=setOf(LocalAgenda.OPEN,"device_time_status","device_battery_status","device_memory_status","device_storage_status",
        "device_network_status","device_health_check","device_permission_status","device_app_permission_audit",
        "device_app_activity_snapshot","device_hidden_app_check","wifi_status","wifi_configured_networks","bluetooth_state",
        "bluetooth_connected_devices","bluetooth_paired_devices","volume_status","dnd_status","system_settings_status",
        "get_installed_map_apps","memo_list","memo_search","workflow_list","sysinfo_query","contacts_list","calendar_search_events",
        "calendar_list_calendars","calendar_list_events","call_log_list","sms_list","get_location","mail_account_list",
        "travel_plan_list","travel_plan_read","travel_plan_exists","calendar_local_events","device_app_sensitive_audit","sysinfo_thread")
    val readCommands=mapOf(
        "device_battery_status" to "البطارية كام","device_storage_status" to "المساحة الفاضية",
        "device_memory_status" to "الرام","device_network_status" to "النت شغال","device_health_check" to "افحص الجهاز",
        "device_permission_status" to "الاذونات كام","device_app_permission_audit" to "صلاحيات التطبيقات",
        "device_app_activity_snapshot" to "التطبيقات النشطة","device_hidden_app_check" to "تطبيقات مخفية",
        "wifi_status" to "حالة واي فاي","wifi_configured_networks" to "شبكات محفوظة","bluetooth_state" to "حالة بلوتوث",
        "bluetooth_connected_devices" to "بلوتوث متصل","bluetooth_paired_devices" to "بلوتوث مقترن",
        "volume_status" to "الصوت كام","dnd_status" to "عدم الازعاج","flashlight_status" to "حالة الكشاف",
        "system_settings_status" to "الاعدادات كام","get_installed_map_apps" to "تطبيقات الخرائط",
        "memo_list" to "المذكرات","workflow_list" to "عرض الاتمته","sysinfo_query" to "ملخص الاشعارات",
        "contacts_list" to "جهات الاتصال","calendar_list_calendars" to "التقويمات","calendar_list_events" to "المواعيد",
        "call_log_list" to "سجل المكالمات","sms_list" to "الرسايل","get_location" to "انا فين","mail_account_list" to "حسابات البريد")
    val simple=setOf("device_time_status","travel_plan_list","calendar_local_events","device_app_sensitive_audit")
    val parameterForms=setOf("travel_plan_read","travel_plan_exists","travel_plan_append_days","travel_plan_create","travel_plan_update","sysinfo_thread")
    val separator=Regex("""\s+(?:وبعدين|وبعدها|وبعد كده|ثم|then)\s+""",RegexOption.IGNORE_CASE)
    fun parts(text:String)=text.trim().split(separator).takeIf { it.size in 1..8 && it.all{p->p.isNotBlank() && p.length<=600} }
    private val names by lazy {
        ToolCatalog.live().flatMap{listOf(Spoken.normalized(it.nameAr) to it,it.nameEn.lowercase() to it)}
            .groupBy({it.first},{it.second}).mapValues{it.value.distinct().singleOrNull()}
    }
    fun named(text:String):Tool? {
        ToolCatalog.byId(text)?.let{return it}
        val n=Spoken.normalized(text)
        return names[n] ?: names[text.lowercase()]
    }
    fun fields(id:String,arg:String):Pair<String,String>?{
        if(id !in parameterForms)return null
        val p=arg.split(" | ",limit=2).map{it.trim()}
        val write=id in setOf("travel_plan_append_days","travel_plan_create","travel_plan_update")
        if(p.size!=(if(write)2 else 1) || p.any{it.isBlank()} || p.first().length>60)return null
        return p.first() to p.getOrNull(1).orEmpty()
    }
    fun bindAll(c:Activity,text:String):List<BoundTool>?{
        val list=parts(text) ?: return null
        return list.map{bind(c,it) ?: return null}
    }
    private val aliases=mapOf(
        "البطاريه كام" to "device_battery_status","الشحن كام" to "device_battery_status",
        "المساحه الفاضيه" to "device_storage_status","فاضل مساحه قد ايه" to "device_storage_status",
        "الساعه كام" to "device_time_status","الوقت دلوقتي" to "device_time_status",
        "الرام" to "device_memory_status","النت شغال" to "device_network_status")
    fun alias(text:String)=aliases[Spoken.normalized(text).replace('ة','ه')]
    fun bind(c:Activity,part:String):BoundTool?{
        val prefix=part.substringBefore(':').trim()
        val named=named(prefix) ?: (alias(prefix) ?: ExtraRequests.match(prefix))?.let(ToolCatalog::byId)
        if(named==null && ':' in part && prefix.matches(Regex("[a-zA-Z_0-9]+")))return null
        val arg=if(named!=null)part.substringAfter(':',"").trim() else part
        val id=named?.id
        fun step(key:String,action:()->Reply)=BoundTool(requireNotNull(ToolCatalog.byId(key)),part,action)
        if(id in simple && arg.isEmpty()){
            return when(id){
                "travel_plan_list"->step(id){
                    val data=JSONObject(c.prefs.getString("travelPlans","{}")!!)
                    Reply(data.keys().asSequence().joinToString("\n"){it+" • "+data.getString(it)}.ifBlank{"مفيش خطط سفر"},Mood.Idle)
                }
                "device_app_sensitive_audit","calendar_local_events"->step(id){Reply(MoreTools.run(c,id,"",""),Mood.Idle)}
                else->step("device_time_status"){Reply(java.time.LocalTime.now().withNano(0).toString(),Mood.Idle)}
            }
        }
        if(id!=null && id in WebRead.ids){
            if(runCatching{WebRead.location(id,arg)}.isFailure)return null
            return step(id){Reply("راجع الاتصال الخارجي",Mood.Confused)}
        }
        if(id==ContactInsert.ID && arg.isNotBlank()){
            if(!ReviewedWrite.valid(id,arg))return null
            return step(id){Reply("راجع إضافة جهة الاتصال داخل الخطة",Mood.Confused)}
        }
        if(id!=null && (id in LocalAgenda.writes || id==LocalAgenda.OPEN) && arg.isNotBlank()){
            if(id==LocalAgenda.OPEN){
                if((arg.toLongOrNull() ?: 0)<=0)return null
            }else if(runCatching{LocalAgenda.parse(arg)}.isFailure)return null
            return step(id){Reply(LocalAgenda.execute(c,id,arg){!c.isFinishing && !c.isDestroyed},Mood.Idle)}
        }
        if(id!=null && id in ExtraRequests.labels){
            if(arg.isBlank())return BoundTool(named,part,null)
            val (a,b)=fields(id,arg) ?: return null
            return step(id){
                if(id.startsWith("travel_plan_") && id !in reads){
                    val raw=c.prefs.getString("travelPlans","{}")!!
                    val next=if(id=="travel_plan_append_days")MoreTools.append(raw,a,b)
                        else ExtraRequests.trips(raw,a,b,id=="travel_plan_create")
                    check(c.prefs.edit().putString("travelPlans",next).commit())
                    check(c.prefs.getString("travelPlans",null)==next)
                    Reply("حفظت خطة $a",Mood.Wink)
                }else Reply(MoreTools.run(c,id,a,b),Mood.Idle)
            }
        }
        if(id==null && (part.startsWith("افتحي ") || part.startsWith("افتح "))){
            val label=part.substringAfter(" ").trim()
            if(label.isNotEmpty() && c.deviceMatch(label) is AppMatch.Exact)
                return bind(c,"launch_app: "+label)
        }
        if(id=="launch_app" && arg.isNotBlank()){
            val pkg=(c.deviceMatch(arg) as? AppMatch.Exact)?.app?.pkg ?: return null
            return step(id){
                check(pkg !in c.book().excluded && !PlanSchema.isBlockedPackage(pkg))
                val intent=requireNotNull(c.packageManager.getLaunchIntentForPackage(pkg))
                check(intent.component?.packageName==pkg)
                c.startActivity(intent)
                Reply("طلبت فتح $arg",Mood.Wink)
            }
        }
        if(id=="alarm_set_alarm" && arg.matches(Regex("""([01]\d|2[0-3]):[0-5]\d""")))return step(id){
            c.startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,arg.take(2).toInt())
                .putExtra(AlarmClock.EXTRA_MINUTES,arg.takeLast(2).toInt()).putExtra(AlarmClock.EXTRA_SKIP_UI,false))
            Reply("راجع المنبّه في الساعة",Mood.Wink)
        }
        if(id=="map_navigate" && arg.isNotEmpty())return step(id){
            c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(arg))))
            Reply("سلمت الوجهة للخرائط",Mood.Wink)
        }
        if(id=="play_store_install" && arg.isNotEmpty())return step(id){
            check(ToolCatalog.available(c,"play_store_check_app"))
            Reply(MoreTools.run(c,"play_store_check_app",arg,""),Mood.Wink)
        }
        if(id=="screen_run_segment" && ScreenFind.parse(arg)!=null)return step(id){
            check(c.assistantReview(arg));Reply("راجع خطة الشاشة",Mood.Wink)
        }
        if(id!=null && id in ReviewedMedia.ids){
            if(!ReviewedMedia.accepts(id,arg))return null
            return step(id){Reply("عرض الصور متاح داخل مراجعة الخطة",Mood.Confused)}
        }
        val cmd=when{
            id==null->part
            id=="cross_app_read_screen"->"شوف ايه على الشاشه"
            arg.isNotEmpty()->arg
            id=="screenshot_take"->"خدي لقطة شاشة"
            else->readCommands[id] ?: part
        }
        val probe=ToolProbe(c)
        // Explicit identifiers dispatch to their own domain before checking the captured id.
        when(named?.domain){
            ToolDomain.NOTES -> probe.notesTool(cmd) ?: probe.automationTool(cmd)
            ToolDomain.WEB -> probe.webTool(cmd)
            ToolDomain.SCREEN -> if(id=="screenshot_take")probe.localControl(cmd) else probe.screenTool(cmd)
            ToolDomain.CALENDAR -> probe.complexTool(cmd) ?: probe.personalTool(cmd) ?: probe.quickTool(cmd)
            ToolDomain.NOTIFY -> probe.complexTool(cmd) ?: probe.notesTool(cmd)
            ToolDomain.MAIL -> probe.webTool(cmd) ?: probe.quickTool(cmd)
            ToolDomain.COMM -> probe.personalTool(cmd) ?: probe.quickTool(cmd)
            else -> probe.localControl(cmd)
        }
        val bound=probe.call ?: return null
        if(id==null && bound.id in WebRead.ids){
            if(runCatching{WebRead.location(bound.id,bound.command)}.isFailure)return null
            return bind(c,bound.id+": "+bound.command)
        }
        if(id=="cross_app_read_screen" && bound.id=="get_screen_info")return step(id){
            check(ToolCatalog.available(c,bound.id));requireNotNull(bound.action).invoke()
        }
        if(id!=null && id!=bound.id)return null
        if(bound.id=="input_text" && id==null)return null
        return bound.copy(command=part)
    }
}
