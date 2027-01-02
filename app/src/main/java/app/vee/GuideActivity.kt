package app.vee

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

object GuidePacks {
    val local by lazy { listOf(
        GuideFormat.make("tripReview","مراجعة رحلة محفوظة","navigation","travel_plan_exists, travel_plan_read","راجع رحلتي","اسألي عن اسم الرحلة بالضبط وراجعي وجودها قبل القراءة.","عرض تفاصيل الرحلة من غير تعديل."),
        GuideFormat.make("calendarReview","مراجعة أجندة الجهاز","app_gui","calendar_local_events, calendar_open_event","راجع اجندتي","اعرضي الأحداث وبعد اختيار رقم اعرضي تفاصيله محليًا.","ظهرت تفاصيل الحدث من غير تعديل.")
    ).map(GuideFormat::parse) }
}

class GuideActivity:ComponentActivity(){
    private var active by mutableStateOf(false)
    override fun onResume(){super.onResume();active=TaskClock.unlocked(this);if(!active)finish()}
    override fun onPause(){active=false;super.onPause()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){ if(active) Library() } }
    }
    @Composable private fun Library(){
        val vc=LocalVeeColors.current
        val entry=intent.getStringExtra("id").orEmpty()
        fun ok(id:String)=active && TaskClock.unlocked(this) && ToolCatalog.available(this,id)
        var lib by remember { mutableStateOf(runCatching{GuideStore.load(this)}.getOrNull()) }
        val data=lib
        if(data==null || !ok(entry)){Text("المكتبة غير متاحة دلوقتي");return}
        var mode by remember { mutableStateOf(when(entry){
            "add_skill","preview_skill_import","save_skill_draft"->"edit"
            "plugin_search","plugin_request_install"->"packs"
            else->"list"
        }) }
        var row by remember { mutableStateOf<GuideRow?>(null) }
        var raw by remember { mutableStateOf("") }
        var pack by remember { mutableStateOf(false) }
        var search by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf<Pair<String,(GuideLibrary)->GuideLibrary>?>(null) }
        fun home(){mode="list";row=null;raw="";pack=false;search="";message=""}
        BackHandler(mode!="list"){home()}
        fun ask(id:String,fn:(GuideLibrary)->GuideLibrary){
            if(!ok(id)){message="الأداة مقفولة";return}
            val deadline=android.os.SystemClock.elapsedRealtime()+30000
            pending=id to {library->check(android.os.SystemClock.elapsedRealtime()<deadline);fn(library)}
        }
        pending?.let { (id,fn)->
            AlertDialog(onDismissRequest={pending=null},title={Text(ToolCatalog.byId(id)!!.nameAr)},
                text={Text("تأكد التغيير ده؟ المهارة الجديدة بتتحفظ معطّلة، والتعديل بيحافظ على حالة التفعيل.")},
                confirmButton={Button(onClick={
                    pending=null
                    runCatching{check(ok(entry)&&ok(id));lib=GuideStore.change(this,fn);observeSuccess(id);lib=GuideStore.load(this);home();message="تم الحفظ"}
                        .onFailure{message="راجع التفعيل والإصدار الحالي وافتح المكتبة من جديد"}
                }){Text("تأكيد")}},dismissButton={TextButton(onClick={pending=null}){Text("إلغاء")}})
        }
        val current=row
        key(mode){
            LazyColumn(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().padding(horizontal=20.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                item {
                    TextButton(onClick={if(mode=="list")finish() else home()}){Text("رجوع")}
                    Text("إدارة المهارات",color=vc.text,style=MaterialTheme.typography.headlineMedium)
                    if(message.isNotBlank())Text(message,color=vc.text)
                }
                if(mode=="list" || mode=="packs"){
                    item { OutlinedTextField(search,{search=it.take(80)},label={Text("بحث بالاسم أو الوصف أو المجال")},modifier=Modifier.fillMaxWidth()) }
                    fun matches(g:Guide)=("${g.name} ${g.description} ${g.profiles} ${g.tools}").contains(search.trim(),true)
                    if(mode=="packs"){
                        item {Text("إضافات محلية • مستندات تعليمات فقط",color=vc.muted)}
                        if(ok("plugin_search"))items(GuidePacks.local.filter(::matches)){g->
                            Button(enabled=data.find(g.name)==null && ok("plugin_request_install"),onClick={raw=g.markdown;pack=true;mode="preview"}){Text(g.description)}
                        }
                    }else{
                        item {
                            Button(enabled=ok("preview_skill_import"),onClick={mode="edit"}){Text("إنشاء أو استيراد SKILL.md")}
                            TextButton(enabled=ok("plugin_search"),onClick={mode="packs"}){Text("الإضافات المحلية")}
                        }
                        if(ok("list_skill_proposals"))items(data.proposals.filter{GuideStore.relevant(this@GuideActivity,it)}){p->
                            ElevatedCard { Column(Modifier.padding(14.dp)){
                                Text("اقتراح • ${p.reason} • ${p.pkg}")
                                Text("أدوات جديدة • "+p.added.joinToString())
                                data.find(p.target)?.let{Text("قبل التعديل\n"+it.guide.markdown)}
                                Text(p.markdown)
                                Row{
                                    Button(onClick={ask("accept_skill_proposal"){check(GuideStore.relevant(this@GuideActivity,p) && ok("list_skill_proposals") &&
                                        ok(if(p.baseRevision==0L)"add_skill" else "update_skill"))
                                    it.decide(p,true)}}){Text("قبول")}
                                    TextButton(onClick={ask("reject_skill_proposal"){it.decide(p,false)}}){Text("رفض")}
                                }
                            }}
                        }
                        if(ok("list_skills"))items(data.rows.filter{matches(it.guide) && (it.scope=="*" || it.scope==currentStyle().name)},key={it.guide.name}){r->
                            ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp)){
                                Text(r.guide.name+" @ "+r.guide.version+" • "+r.source+" • r"+r.revision)
                                Text(r.guide.description)
                                Text(r.guide.profiles.joinToString()+" • "+if(!r.enabled)"معطلة" else if(GuideStore.allowed(this@GuideActivity,r))"جاهزة" else "راجع الأدوات والنطاق")
                                TextButton(enabled=ok("load_skill_detail"),onClick={row=r;mode="detail"}){Text("التفاصيل والإدارة")}
                            }}
                        }
                    }
                }else if(mode=="detail" && current!=null){
                    item {
                        SelectionContainer{Text(current.guide.markdown,color=vc.text)}
                        Button(onClick={ask(if(current.enabled)"disable_skill" else "enable_skill"){it.toggle(current,!current.enabled)}}){Text(if(current.enabled)"تعطيل" else "تفعيل")}
                        if(current.enabled && GuideStore.allowed(this@GuideActivity,current))
                            Button(onClick={if(GuideStore.allowed(this@GuideActivity,current))reviewTools(current.guide.tools.joinToString(" ثم "))}){Text("مراجعة أدوات المهارة بالترتيب")}
                        for(id in current.guide.tools)if(id in ExtraRequests.labels)
                            TextButton(enabled=GuideStore.allowed(this@GuideActivity,current),onClick={
                                if(GuideStore.load(this@GuideActivity).find(current.guide.name)==current && GuideStore.allowed(this@GuideActivity,current))extraTool(id)
                            }){Text("مراجعة • "+ExtraRequests.labels[id])}
                        if(!current.builtIn){
                            Button(onClick={raw=current.guide.markdown;mode="edit"}){Text("تعديل")}
                            TextButton(onClick={ask("remove_skill"){it.remove(current)}}){Text("حذف")}
                            current.archive.firstOrNull()?.let{old->
                                Text("النسخة السابقة\n"+old,color=vc.muted)
                                Button(onClick={ask("rollback_skill"){it.rollback(current)}}){Text("استرجاع النسخة دي")}
                            }
                        }
                    }
                }else if(mode=="edit"){
                    item {
                        if(raw.isBlank())TextButton(onClick={raw=GuidePacks.local.first().markdown.replace("tripReview","myGuide")}){Text("ابدأ بقالب")}
                        OutlinedTextField(raw,{raw=it;message=""},label={Text("SKILL.md")},modifier=Modifier.fillMaxWidth())
                        Button(enabled=ok("preview_skill_import"),onClick={
                            runCatching{
                                val g=GuideFormat.parse(raw)
                                require(current==null || current.guide.name==g.name){"الاسم ثابت"}
                                require(current!=null || data.find(g.name)==null){"الاسم محجوز. استخدم تعديل للمهارات الشخصية"}
                                mode="preview";message=""
                            }.onFailure{message=it.message.orEmpty()}
                        }){Text("تحقق ومعاينة")}
                    }
                }else if(mode=="preview"){
                    item {
                        Text("التحقق من التنسيق ناجح • راجع التعليمات بنفسك",color=vc.text)
                        val disabled=GuideFormat.parse(raw).tools.filterNot(::ok)
                        if(disabled.isNotEmpty())Text("أدوات غير متاحة • "+disabled.joinToString(),color=vc.muted)
                        Text(raw,color=vc.text)
                        val id=when{pack->"plugin_request_install";current!=null->"update_skill";entry=="add_skill"->"add_skill";else->"save_skill_draft"}
                        Button(onClick={ask(id){check(ok("preview_skill_import") && (current!=null || ok("add_skill")));it.save(raw,current?.revision ?: 0,if(pack)"local-pack" else "user")}}){
                            Text(if(current==null)"حفظ كمسودة معطّلة" else "حفظ التعديل")
                        }
                        if(!pack)TextButton(onClick={mode="edit"}){Text("تعديل النص")}
                    }
                }
                item {Spacer(Modifier.height(36.dp))}
            }
        }
    }
}
