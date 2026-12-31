package app.vee

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import java.time.*

@Composable fun installedApps(c:Main):List<Installed>{
    var apps by remember {mutableStateOf(emptyList<Installed>())}
    LaunchedEffect(Unit){apps=withContext(Dispatchers.IO){c.directory()}}
    return apps
}
@Composable fun AppDirectory(c:Main,choose:(ActionSpec)->Unit){
    val apps=installedApps(c)
    var filter by remember {mutableStateOf("")}
    var history by remember {mutableStateOf(false)}
    var lines by remember {mutableStateOf(c.activityLog())}
    Column(Modifier.fillMaxWidth().padding(top=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row {
            TextButton(onClick={history=false}){Text("تجهيز طلب")}
            TextButton(onClick={history=true}){Text("آخر الإجراءات")}
        }
        if(history){
            Text("آخر ٣٠ خطوة على الجهاز من غير أرقام أو نصوص الرسائل.")
            if(lines.isEmpty())Text("لسه مفيش إجراءات")
            lines.forEach{Text(it);HorizontalDivider()}
            TextButton(onClick={c.prefs.edit().remove("activityLog").apply();lines=emptyList()}){Text("مسح السجل")}
        }else{
            Operation.entries.filter{it!=Operation.APP}.chunked(2).forEach {pair->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    pair.forEach {op->FilledTonalButton(onClick={choose(ActionSpec(op))},modifier=Modifier.weight(1f)){Text(op.title)}}
                }
            }
            val suggestions=c.book().suggestions(c.currentStyle().name).mapNotNull {m->apps.find{it.pkg==m.value}}.take(4)
            if(suggestions.isNotEmpty()){
                Text("اقتراحات لوضع "+c.currentStyle().title)
                suggestions.forEach{app->TextButton(onClick={choose(ActionSpec(Operation.APP,app.label,app=app.pkg))}){Text(app.label)}}
            }
            Text("التطبيقات المتاحة • فتح فقط",style=MaterialTheme.typography.titleMedium)
            OutlinedTextField(filter,{filter=it},Modifier.fillMaxWidth(),label={Text("ابحث بالاسم أو الحزمة")})
            apps.filter {it.label.contains(filter,true)||it.pkg.contains(filter,true)}.forEach {app->
                TextButton(onClick={choose(ActionSpec(Operation.APP,app.label,app=app.pkg))}){
                    Text(app.label+" • "+app.pkg)
                }
            }
        }
    }
}

@Composable fun ActionReview(c:Main,ticket:Ticket,finish:(String)->Unit){
    val initial=ticket.spec
    val op=initial.op
    val zone=remember{ZoneId.systemDefault()}
    var draft by remember {mutableStateOf(initial.copy(day=Actions.date(initial.day,LocalDate.now(zone))?.toString().orEmpty()))}
    val apps=installedApps(c)
    var filter by remember {mutableStateOf("")}
    var people by remember{mutableStateOf(emptyList<Person>())}
    var chosen by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    var confirmed by remember{mutableStateOf<ActionSpec?>(null)}
    var remaining by remember{mutableIntStateOf(30)}
    var busy by remember{mutableStateOf(false)}
    var audience by remember{mutableStateOf(if(c.currentStyle()==Style.WORK)Audience.CLIENT else Audience.FRIEND)}
    var autoApology by remember{mutableStateOf(initial.apology)}
    val memory=remember{c.book()}
    var prompt by remember{mutableStateOf("")}
    var offer by remember{mutableStateOf<CloudPlan?>(null)}
    val scope=rememberCoroutineScope()
    val communication=op==Operation.CHAT || op==Operation.DIAL
    fun update(s:ActionSpec){
        draft=s
        confirmed=null
        status=""
        offer=null
    }
    LaunchedEffect(audience,draft.app,autoApology){
        if(autoApology){
            val selected=if(draft.app in memory.excluded)Tone.default(audience) else memory.tone(audience)
            update(draft.copy(body=selected.apology(),authored=true))
        }
    }
    fun lookup(){
        val query=draft.target
        scope.launch {
            val result=withContext(Dispatchers.IO){runCatching{c.searchPeople(query)}}
            if(draft.target!=query || Handoff.current!==ticket)return@launch
            people=result.getOrDefault(emptyList())
            status=when{
                result.isFailure -> "مقدرش أقرأ الأسماء. اكتب الرقم بنفسك"
                people.isEmpty() -> "مفيش تطابق. راجع الاسم أو اكتب الرقم"
                people.size>1 -> "فيه أكتر من رقم. اختار المقصود"
                else -> "اختار الرقم لتأكيد المستلم"
            }
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->
        if(ok && Handoff.current===ticket)lookup() else status="مش هقرأ جهات الاتصال. تقدر تكتب الرقم يدويًا"
    }
    fun cancel(){
        Handoff.cancel(c,ticket)
        finish("اتلغى الطلب")
    }
    LaunchedEffect(ticket){
        while(isActive){
            remaining=((ticket.expires-SystemClock.elapsedRealtime()+999)/1000).toInt().coerceAtLeast(0)
            if(remaining==0){
                Handoff.cancel(c,ticket,"انتهت المهلة")
                finish("انتهت المهلة واتلغى الطلب")
                break
            }
            delay(250)
        }
    }
    val event=Actions.event(draft.day,draft.time,zone,Instant.now())
    val phone=Actions.international(draft.target)
    val valid=when(op){
        Operation.CHAT -> phone!=null && draft.body.isNotBlank() && apps.any{it.pkg==draft.app}
        Operation.DIAL -> Actions.number(draft.target)!=null
        Operation.EVENT -> event!=null && draft.target.isNotBlank()
        Operation.EMAIL -> android.util.Patterns.EMAIL_ADDRESS.matcher(draft.target).matches() && draft.body.isNotBlank()
        Operation.RIDE -> draft.target.isNotBlank() && apps.any{it.pkg==draft.app}
        Operation.APP -> apps.any{it.pkg==draft.app}
        Operation.PDF -> true
    }
    val review=confirmed==draft
    val cloud=offer
    AlertDialog(onDismissRequest={cancel()},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(op.title+" • "+remaining+" ث")},
        text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(op.next)
            if(cloud!=null){
                Text("صياغة فقط عبر Cloudflare إلى "+cloud.destination)
                Text(cloud.text)
                Text("مش هنبعت الرقم أو الاسم من جهات الاتصال.")
                Button(enabled=!busy,onClick={
                    offer=null
                    busy=true
                    scope.launch{
                        val r=withContext(Dispatchers.IO){Cloud.ask(c,cloud)}
                        busy=false
                        if(Handoff.current!==ticket || SystemClock.elapsedRealtime()>=ticket.expires || !Cloud.enabled(c))return@launch
                        if(r.generated){autoApology=false;update(draft.copy(body=r.text,authored=true))} else status=r.text
                    }
                }){Text("موافق على الصياغة فقط")}
                TextButton(onClick={offer=null}){Text("رجوع من غير مشاركة")}
            } else if(busy)Text("بجهّز المسودة…")
            else if(review){
                Text("راجع البيانات قبل فتح التطبيق",style=MaterialTheme.typography.titleMedium)
                if(chosen.isNotEmpty())Text(chosen)
                if(draft.app.isNotBlank())Text(apps.find{it.pkg==draft.app}?.label.orEmpty()+" • "+draft.app)
                if(op==Operation.CHAT)Text("+"+phone) else if(draft.target.isNotEmpty())Text(draft.target)
                if(op==Operation.EVENT)Text(event.toString()+" • ساعة واحدة")
                if(draft.body.isNotEmpty())Text(draft.body)
                TextButton(onClick={confirmed=null}){Text("تعديل وإعادة المراجعة")}
            } else {
                if(op==Operation.CHAT){
                    Messenger.entries.forEach {m->
                        val installed=apps.any{it.pkg==m.pkg}
                        TextButton(enabled=installed,onClick={update(draft.copy(app=m.pkg))}){
                            Text((if(draft.app==m.pkg)"✓ " else "")+m.title+(if(installed)"" else " • غير متاح"))
                        }
                    }
                }
                if(op!=Operation.PDF && op!=Operation.APP){
                    OutlinedTextField(draft.target,{
                        chosen="";people=emptyList()
                        update(draft.copy(target=it))
                    },label={Text(when(op){
                        Operation.DIAL,Operation.CHAT->"الاسم أو الرقم"
                        Operation.EMAIL->"البريد الإلكتروني"
                        Operation.EVENT->"عنوان الموعد"
                        else->"الوجهة"
                    })},singleLine=true)
                }
                if(communication){
                    if(chosen.isNotEmpty())Text(chosen)
                    if(draft.target.isNotBlank() && Actions.number(draft.target)==null){
                        TextButton(onClick={
                            if(c.checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED)lookup()
                            else permission.launch(Manifest.permission.READ_CONTACTS)
                        }){Text("بحث محلي في جهات الاتصال")}
                        people.forEach{ person->
                            TextButton(onClick={
                                chosen=person.name;people=emptyList()
                                update(draft.copy(target=person.number))
                            }){Text(person.name+" • "+person.number)}
                        }
                    }else if(op==Operation.CHAT)Text(if(phone!=null)"رقم واتساب +"+phone else "اكتب الرقم مع مفتاح الدولة أو موبايل مصري")
                }
                if(op==Operation.CHAT || op==Operation.EMAIL){
                    OutlinedTextField(draft.body,{autoApology=false;update(draft.copy(body=it))},label={Text(if(draft.authored)"مسودة Vee • راجعها" else "نص الرسالة")})
                    val available=draft.app !in memory.excluded
                    val tone=if(available)memory.tone(audience) else Tone.default(audience)
                    Text("اختار أسلوب المسودة")
                    AudiencePicker(audience){audience=it}
                    Text(tone.describe(),style=MaterialTheme.typography.bodySmall)
                    if(autoApology)Text("تغيير المستلم هنا بيعدّل صيغة الاعتذار لحد ما تكتب بنفسك.")
                    else if(draft.body.isNotBlank())Text("تغيير الأسلوب ينطبق على الصياغة الجديدة. نصك الحالي محفوظ زي ما هو.")
                    if(!available)Text("التطبيق مستبعد. بستخدم الأسلوب الافتراضي بس.")
                    if(draft.body.isBlank())TextButton(onClick={autoApology=true;update(draft.copy(body=tone.apology(),authored=true))}){Text("جهّزي اعتذار عن الحضور محليًا")}
                    if(Cloud.enabled(c)){
                        OutlinedTextField(prompt,{prompt=it},label={Text("اختياري • تعليمات صياغة لـ Vee")})
                        TextButton(enabled=prompt.isNotBlank(),onClick={
                            offer=CloudPlan.create(tone.writingRequest(audience,prompt),false,SystemClock.elapsedRealtime())?.copy(until=ticket.expires)
                            if(offer==null)status="راجع التعليمات واحذف أي أسرار"
                        }){Text("مراجعة طلب الصياغة")}
                    }
                }
                if(op==Operation.EVENT){
                    Text("وقت الجهاز • "+zone.id+" • مدة الموعد ساعة")
                    val h=draft.time.substringBefore(":").toIntOrNull()
                    if(h!=null && h in 0..23 && ":" in draft.time){
                        val m=draft.time.substringAfter(":")
                        Row{
                            TextButton(onClick={update(draft.copy(time=(h%12).toString()+":"+m))}){Text("صباحًا")}
                            TextButton(onClick={update(draft.copy(time=(h%12+12).toString()+":"+m))}){Text("مساءً")}
                        }
                    }
                    OutlinedTextField(draft.day,{update(draft.copy(day=it))},label={Text("التاريخ YYYY-MM-DD")},singleLine=true)
                    Row{
                        TextButton(onClick={update(draft.copy(day=LocalDate.now(zone).toString()))}){Text("النهارده")}
                        TextButton(onClick={update(draft.copy(day=LocalDate.now(zone).plusDays(1).toString()))}){Text("بكرة")}
                    }
                    OutlinedTextField(draft.time,{update(draft.copy(time=it))},label={Text("الساعة بنظام ٢٤ ساعة HH:mm")},singleLine=true)
                    if(event==null)Text("اختار وقت مستقبلي صالح في منطقتك")
                }
                if(op==Operation.RIDE){
                    Text("هفتح التطبيق بس. الوجهة مش هتتنقل تلقائيًا.")
                    if(initial.app.isNotEmpty())Text("طلبت "+initial.app+"، اختار التطبيق من القائمة")
                    OutlinedTextField(filter,{filter=it},label={Text("اختار تطبيق التوصيل")})
                    val matches=apps.filter{a->if(filter.isBlank())Regex("careem|uber|indrive|in.driver|didi|كريم|أوبر|ديدي|اندرايف",RegexOption.IGNORE_CASE).containsMatchIn(a.label+" "+a.pkg) else a.label.contains(filter,true)}
                    if(matches.isEmpty())Text("ابحث باسم التطبيق المثبّت")
                    matches.forEach{a->TextButton(onClick={update(draft.copy(app=a.pkg))}){Text((if(a.pkg==draft.app)"✓ " else "")+a.label+" • "+a.pkg)}}
                }
                if(op==Operation.APP){
                    Text(draft.target)
                    apps.filter { a-> if(initial.alias=="واتس الشغل")Messenger.entries.any{it.pkg==a.pkg} else if(initial.app.isEmpty())Actions.key(a.label)==Actions.key(initial.target) else a.pkg==initial.app }.forEach { app->
                        TextButton(onClick={update(draft.copy(app=app.pkg))}){
                            Text((if(app.pkg==draft.app)"✓ " else "")+app.pkg)
                        }
                    }
                }
                if(status.isNotEmpty())Text(status)
            }
        }},
        confirmButton={TextButton(enabled=valid && !busy && offer==null,onClick={
            if(!review)confirmed=draft else finish(Handoff.dispatch(c,ticket,draft,zone))
        }){Text(if(review)"فتح التطبيق" else "مراجعة")}},
        dismissButton={TextButton(onClick={cancel()}){Text("إلغاء")}})
}
