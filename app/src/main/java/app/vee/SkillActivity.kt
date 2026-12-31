package app.vee

import android.content.*
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.coroutines.delay

class SkillActivity:ComponentActivity(){
    private var active by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var draft by mutableStateOf<Routine?>(null)
    private var review by mutableStateOf<Routine?>(null)
    private var until=0L
    private var expected:ComponentName?=null
    private fun live()=active && TaskClock.unlocked(this)
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(state==null && TaskClock.unlocked(this))draft=Skills.proposal(intent.getStringExtra("command").orEmpty())
        setIntent(Intent())
        setContent{
            MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xff59458b))){
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
                    if(active)Panel()
                }
            }
        }
    }
    override fun onResume(){
        super.onResume()
        active=TaskClock.unlocked(this)
        SkillClock.tick(this)
    }
    override fun onPause(){
        review=null
        active=false
        super.onPause()
    }
    private fun change(old:Routine?,new:Routine?,success:String):Boolean{
        val ok=live() && SkillClock.update(this,old,new)
        message=if(ok)success else "الحالة اتغيّرت أو الحفظ فشل. راجع المهارة"
        return ok
    }
    private fun target(r:Routine):Intent{
        val step=requireNotNull(r.next)
        return when(step.move){
            Move.READ->Intent(this,Vision::class.java)
            Move.APP->{
                val component=requireNotNull(ComponentName.unflattenFromString(step.component))
                val launch=requireNotNull(packageManager.getLaunchIntentForPackage(component.packageName))
                require(launch.component==component)
                launch
            }
            Move.ROUTE->Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/maps/dir/?api=1")
                .buildUpon().appendQueryParameter("destination",r.place).build())
            Move.MEET->{
                val start=requireNotNull(Actions.event(r.day,r.time,ZoneId.systemDefault(),Instant.now()))
                Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE,r.name).putExtra(CalendarContract.Events.EVENT_LOCATION,r.place)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,start.toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,start.plusHours(1).toInstant().toEpochMilli())
            }
            Move.ALARM->{
                val at=before(r)
                // SET_ALARM has no calendar date. Never open it for a different day's occurrence.
                val now=ZonedDateTime.now()
                val first=now.toLocalDate().atTime(at.toLocalTime()).atZone(now.zone)
                require((if(first>now)first else first.plusDays(1)).toInstant()==at.toInstant())
                Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,at.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES,at.minute).putExtra(AlarmClock.EXTRA_MESSAGE,r.name)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI,false)
            }
            else->error("local")
        }
    }
    private fun before(r:Routine):ZonedDateTime{
        val at=requireNotNull(Actions.event(r.day,r.time,ZoneId.systemDefault(),Instant.now())).minusMinutes(r.lead.toLong())
        require(at.toInstant()>Instant.now())
        return at
    }
    private fun checkStep(r:Routine):Boolean{
        if(!live() || r !in SkillClock.load(this)){message="الحالة اتغيّرت. راجع المهارة";return false}
        val reason=r.block(SkillClock.off(this),TaskClock.allowed(this),ZoneId.systemDefault())
        if(reason!=null){message=reason;return false}
        return true
    }
    private fun prepare(r:Routine){
        if(!checkStep(r))return
        val step=r.next!!
        if(step.move in listOf(Move.REPORT,Move.POWER)){
            change(r,r.complete(SkillClock.local(this,step.move)),"اكتملت الخطوة")
            return
        }
        try{
            expected=if(step.move.external)requireNotNull(target(r).resolveActivity(packageManager)) else null
            until=SystemClock.elapsedRealtime()+30000
            review=r
        }catch(_:Exception){
            message=if(step.move==Move.ALARM)"راجع تطبيق الساعة. لازم يكون التنبيه هو أقرب مرة للساعة المطلوبة" else "التطبيق أو الهدف أو التوقيت مش متاح"
        }
    }
    private fun execute(r:Routine){
        if(review!==r)return
        review=null
        if(SystemClock.elapsedRealtime()>=until || !checkStep(r))return
        try{
            if(r.next!!.move==Move.REMIND){
                val old=TaskClock.load(this).firstOrNull{it.id==r.reminderId}
                if(old==null){
                    val at=before(r)
                    val item=Reminder(r.name,Cycle.ONCE,at.toInstant().toEpochMilli(),at.toLocalDateTime().toString(),id=r.reminderId)
                    check(TaskClock.replace(this,item))
                }
                change(r,r.complete("اتحفظ في مهامي"),"راجع التذكير في مهامي")
                return
            }
            val intent=target(r)
            require(intent.resolveActivity(packageManager)==expected)
            val waiting=r.copy(pending=true)
            if(!change(r,waiting,"راجع النتيجة بعد الرجوع"))return
            try{startActivity(intent)}
            catch(_:Exception){change(waiting,r,"تعذّر فتح التطبيق. راجع الهدف")}
        }catch(_:Exception){message="الإذن أو الهدف أو التوقيت اتغيّر. اتوقفت الخطوة"}
    }
    @Composable private fun Panel(){
        val c=this
        val version=SkillClock.revision
        val rows=remember(version){SkillClock.load(c)}
        val off=remember(version){SkillClock.off(c)}
        val edit=draft
        val req=review
        var library by remember{mutableStateOf(false)}
        var removing by remember{mutableStateOf<Routine?>(null)}
        if(req!=null){
            LaunchedEffect(req){delay((until-SystemClock.elapsedRealtime()).coerceAtLeast(0));if(review===req){review=null;message="انتهت المهلة. اتلغى الطلب"}}
            AlertDialog(onDismissRequest={review=null},title={Text(req.next!!.title)},
                text={Text(details(req)+"\n"+(if(req.next!!.move==Move.ROUTE)"مشاركة الوجهة مع خرائط Google عبر التطبيق أو المتصفح" else expected?.packageName?:"مهامي")+"\nراجع الحساب والهدف بنفسك. لو الشاشة اتغيرت ارجع من غير تنفيذ.")},
                confirmButton={TextButton(onClick={execute(req)}){Text(if(req.next!!.move.external)"فتح للمراجعة" else "حفظ التذكير")}},
                dismissButton={TextButton(onClick={review=null}){Text("إلغاء")}})
        }
        removing?.let{r->AlertDialog(onDismissRequest={removing=null},title={Text("حذف "+r.name+"؟")},
            text={Text("أي تذكير أو موعد اتحفظ قبل كده هيفضل موجود.")},
            confirmButton={TextButton(onClick={change(r,null,"اتحذفت المهارة");removing=null}){Text("حذف")}},
            dismissButton={TextButton(onClick={removing=null}){Text("رجوع")}})}
        Column(Modifier.fillMaxSize().background(Color(0xfff6f3ff)).safeDrawingPadding().imePadding().padding(14.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(if(edit==null)"مهاراتي" else "علّمني • Teach Me",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                TextButton(onClick={if(edit!=null){draft=null;message=""}else finish()}){Text(if(edit!=null)"إلغاء" else "رجوع")}
            }
            if(message.isNotEmpty())Text(message,color=MaterialTheme.colorScheme.primary)
            if(SkillClock.warning.isNotEmpty())Text(SkillClock.warning)
            key(edit?.id){
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    if(edit!=null)Editor(edit)
                    else{
                        Text("اختار خطة جاهزة أو علّمني خطوة بخطوة. كل خطوة بتستنى نتيجة اللي قبلها.")
                        Button(onClick={draft=Routine("",emptyList());message=""}){Text("علّمني مهارة جديدة")}
                        Row{
                            OutlinedButton(onClick={draft=Routine("اجتماع",Skills.meeting())}){Text("خطة اجتماع")}
                            OutlinedButton(onClick={draft=Skills.morning()}){Text("تقرير الصبح")}
                        }
                        TextButton(onClick={library=!library}){Text("مكتبة المهارات • "+(Domain.entries.size-off.size)+" نطاق شغال")}
                        if(library){
                            Text("المفاتيح دي للروتينات فقط. تعطيل الأتمتة بيوقف كل الروتينات.")
                            Domain.entries.forEach{d->Toggle(d.label,d !in off){if(live())SkillClock.toggle(c,d,it)}}
                        }
                        rows.reversed().forEach{r->
                            Card(Modifier.fillMaxWidth()){
                                Column(Modifier.padding(12.dp)){
                                    Toggle(r.name,r.enabled){change(r,r.copy(enabled=it),if(it)"اتفعّلت" else "اتوقفت")}
                                    Text(details(r))
                                    r.steps.forEachIndexed{i,s->
                                        val result=r.done.getOrNull(i)?:if(i>r.done.size)"بعد خطوة "+i else if(r.pending)"محتاجة تأكيد النتيجة" else "الخطوة الحالية"
                                        Text((i+1).toString()+" · "+s.title+" — "+result,Modifier.padding(vertical=4.dp))
                                    }
                                    val stop=r.block(off,TaskClock.allowed(c),ZoneId.systemDefault())
                                    if(stop!=null)Text(stop,color=MaterialTheme.colorScheme.primary)
                                    if(r.pending && r.enabled && Domain.AUTO !in off && r.next!!.scope !in off && (!r.dated || r.zone==ZoneId.systemDefault().id)){
                                        Text("اتأكد إن الشاشة والحساب والهدف صح. لو مش متأكد سيبها متوقفة.")
                                        Button(onClick={change(r,r.complete("أكدت النتيجة"),"اتسجل التأكيد")}){Text("اتنفذت على الهدف الصح")}
                                        TextButton(onClick={change(r,r.copy(pending=false),"اتوقفت من غير إعادة")}){Text("متأكد إنها ما اتنفذتش")}
                                    }else if(stop==null)Button(onClick={prepare(r)}){Text("ابدأ • "+r.next!!.title)}
                                    else if(r.next==null && !r.dated && r.enabled && Domain.AUTO !in off)
                                        TextButton(onClick={change(r,r.restart(),"جاهزة لتشغيل جديد")}){Text("تجهيز تشغيل جديد")}
                                    TextButton(onClick={removing=r}){Text("حذف المهارة")}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    private fun details(r:Routine)=r.rule.label+(if(r.timed)" "+r.clock else "")+
        (if(r.dated)"\n"+r.day+" • "+r.time+" • قبلها "+r.lead+" دقيقة" else "")+
        (if(r.place.isNotBlank())"\n"+r.place else "")
    @OptIn(ExperimentalLayoutApi::class)
    @Composable private fun Editor(r:Routine){
        var apps by remember{mutableStateOf(false)}
        var scope by remember{mutableStateOf(Domain.WORK)}
        var query by remember{mutableStateOf("")}
        fun add(s:SkillStep){
            if(r.steps.size<12){draft=r.copy(steps=r.steps+s);message=""}else message="الحد ١٢ خطوة"
        }
        Text("الجلسة بتسجل اختياراتك هنا بس. مفيش تسجيل للشاشة أو ضغطات أو تسجيل دخول. راجع الخطوات قبل الحفظ.")
        Field("اسم المهارة",r.name){draft=r.copy(name=it.take(60))}
        Text("التشغيل")
        FlowRow{StartRule.entries.forEach{rule->
            FilterChip(r.rule==rule,{draft=r.copy(rule=rule)},label={Text(rule.label)})
        }}
        if(r.timed)Field("الساعة • 08:00",r.clock){draft=r.copy(clock=Signals.digits(it).take(5))}
        if(r.timed || r.power)Text("التقرير والطاقة تلقائيين مع إشعار. باقي الخطوات بتستنى فتحك للمهارة. التوقيت تقريبي والطاقة بتتراجع كل ربع ساعة.")
        else if(r.rule!=StartRule.MANUAL)Text("ابدأ الروتين بنفسك في الموقف المناسب. مفيش تتبع موقع أو قيادة.")
        Text("الخطوات بالترتيب",style=MaterialTheme.typography.titleMedium)
        r.steps.forEachIndexed{i,s->
            Row(verticalAlignment=Alignment.CenterVertically){
                Text((i+1).toString()+" • "+s.title,Modifier.weight(1f))
                TextButton(onClick={draft=r.copy(steps=r.steps.filterIndexed{j,_->i!=j})}){Text("إزالة")}
            }
        }
        FlowRow{Move.entries.filter{it!=Move.APP}.forEach{m->
            OutlinedButton(onClick={add(SkillStep(m))}){Text("+ "+m.label)}
        }}
        TextButton(onClick={apps=!apps}){Text("اختيار تطبيق لنطاق معين")}
        if(apps){
            Text("بيفتح التطبيق بس. الحساب وأي إجراء جوّاه تحت تحكمك.")
            FlowRow{Domain.entries.forEach{d->FilterChip(scope==d,{scope=d},label={Text(d.label)})}}
            Field("بحث في التطبيقات",query){query=it}
            val installed=remember{directory()}
            installed.filter{it.label.contains(query,true)}.take(6).forEach{app->
                TextButton(onClick={
                    val target=packageManager.getLaunchIntentForPackage(app.pkg)?.component
                    if(target==null)message="التطبيق مش متاح"
                    else{add(SkillStep(Move.APP,scope,target.flattenToString()));apps=false;query=""}
                }){Text(app.label+" • "+app.pkg)}
            }
        }
        if(r.dated){
            Field("التاريخ • 2030-06-18",r.day){draft=r.copy(day=Signals.digits(it).take(10))}
            Field("الساعة • 17:30",r.time){draft=r.copy(time=Signals.digits(it).take(5))}
            Field("دقائق قبل الموعد",if(r.lead==0)"" else r.lead.toString()){draft=r.copy(lead=Signals.digits(it).take(4).toIntOrNull()?:0)}
        }
        if(r.steps.any{it.move==Move.ROUTE || it.move==Move.MEET})
            Field("الوجهة",r.place){draft=r.copy(place=it.take(150))}
        Text("متكتبش أسرار أو بيانات دخول. الحفظ محلي. لو وقت الروتين حلّ ممكن يشتغل فور الحفظ.")
        Button(onClick={
            val clean=r.copy(name=r.name.trim(),place=r.place.trim(),clock=if(r.timed)r.clock else "08:00",
                day=if(r.dated)r.day else "",time=if(r.dated)r.time else "",zone=ZoneId.systemDefault().id)
            val error=clean.error(Instant.now(),ZoneId.systemDefault())
            if(error!=null)message=error
            else if(change(null,clean,"اتحفظت المهارة"))draft=null
        }){Text("حفظ وتفعيل")}
    }
    @Composable private fun Field(label:String,value:String,update:(String)->Unit){
        OutlinedTextField(value,update,Modifier.fillMaxWidth(),singleLine=true,label={Text(label)})
    }
    @Composable private fun Toggle(label:String,on:Boolean,update:(Boolean)->Unit){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Switch(on,update)
        }
    }
}

