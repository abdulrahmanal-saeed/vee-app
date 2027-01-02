package app.vee

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

fun Context.reviewTools(goal:String){
    startActivity(Intent(this,OpenExecution::class.java).putExtra("goal",goal))
}

object ToolSelection {
    // The selector only returns indices into a public, fixed list. No generated arguments.
    val catalog by lazy { ToolCatalog.live().sortedBy{it.id} }
    fun parse(raw:String,count:Int):List<String>?{
        val text=raw.trim()
        if(!text.matches(Regex("""[1-9]\d{0,2}(?:\s*,\s*[1-9]\d{0,2}){0,7}""")))return null
        val choices=text.split(',').map{it.trim().toInt()}
        if(choices.size!=count)return null
        if(count !in 1..8 || choices.distinct().size!=choices.size)return null
        return choices.map{catalog.getOrNull(it-1)?.id ?: return null}
    }
    fun proposal(text:String):CloudPlan?{
        if(text.length>600 || OpenTools.parts(text)==null || PlanSchema.hasSensitiveData(text) ||
            PlanSchema.hasBlockedContent(text) || CloudPlan.create(text,false,0)?.ordinary()!=true)return null
        val names=catalog.mapIndexed{i,t->"${i+1} ${t.nameAr}"}.joinToString("\n")
        return CloudPlan.create("اختار أرقام الأدوات اللازمة للطلب بالترتيب، رقم لكل خطوة واضحة. رد بأرقام إنجليزية مفصولة بفاصلة فقط. لو غير واضح اكتب 0. لا تنفذ أي شيء.\n$names\nالطلب\n$text",false,SystemClock.elapsedRealtime())
    }
}

@Composable fun SelectTools(goal:String){
    val c=LocalContext.current
    val vc=LocalVeeColors.current
    val scope=rememberCoroutineScope()
    var loading by remember{mutableStateOf(false)}
    var feedback by remember{mutableStateOf("")}
    var preview by remember(goal){mutableStateOf<CloudPlan?>(null)}
    if(Cloud.enabled(c) && remember(goal){ToolSelection.proposal(goal)!=null}){
        TextButton(enabled=!loading,onClick={preview=ToolSelection.proposal(goal)}){Text("اقتراح أدوات بالذكاء السحابي")}
        preview?.let { p->
            Text("هيتبعت طلبك وأسماء الأدوات العامة إلى "+p.destination+" عبر خادم Vee. مفيش نتائج أو ذاكرة أو بيانات تطبيقات مرفقة. الاقتراح للمراجعة فقط.",color=vc.muted)
            Text(goal,color=vc.text)
            Button(enabled=!loading,onClick={
                if(!TaskClock.unlocked(c) || loading)return@Button
                loading=true
                scope.launch{
                    val result=withContext(Dispatchers.IO){Cloud.ask(c,p)}
                    result.discard()
                    preview=null;loading=false
                    if(!TaskClock.unlocked(c))return@launch
                    val ids=if(result.generated)ToolSelection.parse(result.text,OpenTools.parts(goal)?.size ?: 0) else null
                    if(ids!=null && ids.all{ToolCatalog.available(c,it)})c.reviewTools(ids.joinToString(" ثم "))
                    else feedback="مفيش اقتراح صالح أو فيه أداة مقفولة. ما نفذتش حاجة."
                }
            }){Text("موافقة على التحليل مرة واحدة")}
        }
    }
    if(feedback.isNotEmpty())Text(feedback,color=vc.text)
}

@Composable fun ToolEditor(goal:String,submit:(String)->Unit){
    val vc=LocalVeeColors.current
    var text by remember(goal){mutableStateOf(goal)}
    var search by remember{mutableStateOf("")}
    Text("عدّل الطلب أو اختار أداة. اكتب المعامل بعد النقطتين، زي launch_app: الساعة أو travel_plan_read: إسكندرية. لو الأداة بتحتاج أمر كامل اكتبه بعد المعرّف.",color=vc.muted)
    OutlinedTextField(text,{text=it.take(4800)},label={Text("الخطوات")},modifier=Modifier.fillMaxWidth())
    OutlinedTextField(search,{search=it.take(60)},label={Text("بحث في الأدوات")},modifier=Modifier.fillMaxWidth())
    if(search.isNotBlank())ToolCatalog.search(search).take(6).forEach{tool->
        TextButton(onClick={text=if(text.isBlank())tool.id else text+" ثم "+tool.id}){Text("+ "+tool.nameAr+" • "+tool.id)}
    }
    Button(onClick={submit(text.trim())}){Text("راجعي الخطة من جديد")}
}
