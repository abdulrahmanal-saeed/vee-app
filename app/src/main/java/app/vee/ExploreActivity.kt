package app.vee

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Local discovery only. Never keep node objects or replay a previous screen position. */
class ExploreActivity:ComponentActivity(){
    private var active by mutableStateOf(false)
    private var tabs by mutableStateOf<List<Pair<String,Boolean>>>(emptyList())
    private var status by mutableStateOf("")
    private var guides by mutableStateOf<List<Pair<String,String>>>(emptyList())
    private var guiding=false
    private var canvas=false
    private var reading=false
    private var visual by mutableStateOf(false)
    private var received=false
    private var navigating=false
    private var pkg=""
    private var scopeName=""
    private var expires=0L
    private fun live()=TaskClock.unlocked(this) && SystemClock.elapsedRealtime()<expires && currentStyle().name==scopeName &&
        CrossPlan.permitted(pkg) && pkg !in book().excluded && Domain.VISION !in SkillClock.off(this) &&
        ToolCatalog.available(this,"launch_app") && ToolCatalog.available(this,"get_screen_info") &&
        !PlanRunner.isActive() && Handoff.current==null
    override fun onPause(){active=false;super.onPause()}
    override fun onResume(){
        super.onResume()
        if(!live()){finish();return}
        if(reading){
            if(guiding){guiding=false;ScreenVisit.cancel();status=if(canvas)"راجع نتيجة الطلب في التطبيق. مش هكرر الضغطة." else "رجعت للاستكشاف. مفيش ضغطة تلقائية.";canvas=false}
            else if(!received){ScreenVisit.cancel();status="القراءة ما اكتملتش. جرّب تاني بعد تحميل الشاشة."}
            reading=false
        }
        if(navigating){
            navigating=false
            status=ScreenVisit.takeResult() ?: "مقدرتش أتأكد من الاختيار"
            ScreenVisit.cancel()
        }
        active=true
    }
    fun receive(source:String,map:ScreenMap.Overview,visualSummary:String?,options:List<Pair<String,String>>){
        if(source!=pkg || !reading || !live())return
        received=true
        guiding=false
        guides=options
        tabs=map.choices.filter{map.target(it.label)!=null}.take(14).map{it.label to it.node.selected}
        status="لقيت ${map.lists} قوائم قابلة للتمرير و${map.fields} خانات كتابة. "+
            if(tabs.isEmpty())"ملقتش تبويبات واضحة." else "اختار تبويب عشان أراجع مكانه من جديد."
        if(visualSummary!=null)status+="\n"+visualSummary.ifBlank{"مفيش عناوين بصرية أقدر أأكدها."}
        runCatching{getSystemService(android.app.ActivityManager::class.java).appTasks.singleOrNull{it.taskInfo.topActivity?.className==ExploreActivity::class.java.name}?.moveToFront()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        pkg=intent.getStringExtra("pkg").orEmpty()
        scopeName=currentStyle().name
        expires=SystemClock.elapsedRealtime()+120000
        if(savedInstanceState!=null || !live()){finish();return}
        setContent{VeeTheme(accentColor=accent,themeMode=themeMode){
            if(active){
                val vc=LocalVeeColors.current
                Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding()
                    .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("استكشاف التطبيق",color=vc.text,style=MaterialTheme.typography.headlineMedium)
                    Text(pkg,color=vc.muted)
                    Text("هفتح التطبيق وأراجع عناصر الشاشة محليًا من غير ضغط أو كتابة. لو ما رجعتش تلقائيًا، ارجع لـ Vee.",color=vc.text)
                    VisualConsent(visual){visual=it}
                    Button(onClick={
                        if(!active || reading || navigating || !live())return@Button
                        tabs=emptyList()
                        guides=emptyList()
                        received=false
                        reading=ScreenVisit.explore(this@ExploreActivity,pkg,visual)
                        visual=false
                        if(!reading)status="راجع تسهيل الاستخدام وحالة التطبيق"
                    }){Text("اقري الشاشة مرة واحدة")}
                    Text(status,color=vc.text)
                    if(guides.isNotEmpty() && WindowReader.available(this@ExploreActivity)){
                        Text("الشاشة مرسومة. اختار رمز عشان أقرأ النافذة تاني محليًا وأعلّم مكانه ٤ ثواني. راجع الرمز قبل ما تضغط بنفسك.",color=vc.text)
                        guides.forEach{(name,title)->
                            OutlinedButton(onClick={
                                if(live() && active && !reading && !navigating){
                                    received=false
                                    canvas=false
                                    guiding=ScreenVisit.explore(this@ExploreActivity,pkg,true,name)
                                    reading=guiding
                                    guides=emptyList()
                                    visual=false
                                    if(!reading)status="تعذّر تحديد الرمز"
                                }
                            }){Text("ورّيني مكان "+title)}
                            if(name in CanvasAction.names && ToolCatalog.available(this@ExploreActivity,"tap_node")){
                                Text("لو الرمز في شريط واضح وثابت في لقطتين جديدتين هضغط عليه مرة واحدة. شكل الرمز مش ضمان لوظيفته.",color=vc.muted)
                                OutlinedButton(onClick={
                                    if(live() && active && !reading && !navigating){
                                        received=false
                                        canvas=true
                                        guiding=ScreenVisit.explore(this@ExploreActivity,pkg,true,name,true)
                                        reading=guiding
                                        guides=emptyList()
                                        visual=false
                                        if(!reading)status="تعذّر بدء الطلب"
                                    }
                                }){Text("اسمحي بضغطة واحدة على "+title)}
                            }
                        }
                    }
                    tabs.forEach{(name,selected)->
                        OutlinedButton(enabled=!selected && ToolCatalog.available(this@ExploreActivity,"tap_node"),onClick={
                            if(live() && active && !reading && !navigating){
                                navigating=ScreenVisit.begin(this@ExploreActivity,pkg,name,true,visual=visual)
                                visual=false
                                if(navigating)tabs=emptyList() else status="اتعذّر فتح التبويب"
                            }
                        }){Text(if(selected)"✓ $name" else "اختاري $name")}
                    }
                    TextButton(onClick={finish()}){Text("إغلاق")}
                }
            }
        }}
    }
}
