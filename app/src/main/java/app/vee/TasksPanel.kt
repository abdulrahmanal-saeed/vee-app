package app.vee

import android.content.Intent
import android.os.*
import android.provider.Settings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.*
import java.time.format.DateTimeFormatter

private fun moment(ms:Long)=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy • HH:mm"))
private fun fresh():TaskDraft{
    val at=LocalDateTime.now().plusHours(1)
    return TaskDraft(date=at.toLocalDate().toString(),time=at.toLocalTime().toString().take(5))
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Main.TasksPanel(){
    val pending=TaskClock.request
    var edit by remember {mutableStateOf<Reminder?>(null)}
    var draft by remember {mutableStateOf<TaskDraft?>(null)}
    var tab by remember{mutableIntStateOf(0)}
    var message by remember {mutableStateOf("")}
    var filter by remember {mutableStateOf("")}
    val scroll=rememberScrollState()
    var saving by remember{mutableStateOf(false)}
    var remaining by remember{mutableIntStateOf(30)}
    var permissionRefresh by remember{mutableIntStateOf(0)}
    val askPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        permissionRefresh++;message=if(it)"التنبيهات متاحة" else "التنبيهات مقفولة، راجع الإذن"
    }
    val rows=remember(TaskClock.version){TaskClock.load(this)}
    val allowed=remember(TaskClock.version,permissionRefresh){TaskClock.allowed(this)}
    val access=remember(TaskClock.version,permissionRefresh){TaskClock.access(this)}
    val apps=installedApps(this)
    fun close(){TaskClock.clear();edit=null;draft=null;filter="";saving=false}
    fun replace(r:Reminder,next:Reminder?){
        message=if(TaskClock.replace(this,next,r))next?.result?:"اتمسحت المهمة" else TaskClock.warning
    }
    fun start(r:Reminder?){
        TaskClock.clear();message="";filter="";edit=r
        draft=if(r==null)fresh() else TaskDraft.edit(r,ZoneId.systemDefault(),System.currentTimeMillis())
    }
    LaunchedEffect(pending){
        if(pending!=null){
            edit=null;message="";draft=pending.draft
            while(true){
                remaining=((pending.expires-SystemClock.elapsedRealtime()+999)/1000).toInt().coerceAtLeast(0)
                if(remaining==0){close();message="انتهت المهلة من غير حفظ";break}
                delay(200)
            }
        }
    }
    var timed by remember {mutableStateOf(false)}
    LaunchedEffect(pending,draft!=null){
        if(pending!=null)timed=true
        else if(timed && draft!=null){close();message="انتهت المهلة من غير حفظ";timed=false}
        else timed=false
    }
    LaunchedEffect(draft!=null,tab){scroll.scrollTo(0)}
    LaunchedEffect(Unit){while(true){delay(2500);permissionRefresh++}}
    BackHandler(draft!=null){close();message="اتلغى التعديل"}
    Column(Modifier.fillMaxWidth().heightIn(max=720.dp).verticalScroll(scroll).padding(vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(!allowed){
            Text("التنبيهات مقفولة. تقدر تراجع المواعيد هنا حتى لو التنبيه ما ظهرش.")
            TextButton(onClick={
                if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
            }){Text("تفعيل التنبيهات")}
        }
        if(message.isNotBlank())Text(message)
        if(TaskClock.warning.isNotBlank())Text(TaskClock.warning)
        val d=draft
        if(d!=null){
            if(pending!=null)Text("مراجعة قبل الحفظ • "+remaining+" ث")
            OutlinedTextField(d.title,{draft=d.copy(title=it.take(120))},Modifier.fillMaxWidth(),label={Text("عنوان التذكير")},singleLine=true)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Cycle.entries.forEach {type->
                    FilterChip(d.cycle==type,{
                        draft=d.copy(cycle=type,minutes=if(type==Cycle.ONCE)d.minutes else "",pkg=if(type.watch)d.pkg else "")
                    },{Text(type.label)})
                }
            }
            if(d.cycle.condition){
                OutlinedTextField(d.duration,{draft=d.copy(duration=it)},label={Text("مدة المتابعة بالساعات • ١ إلى ٧٢٠")},singleLine=true)
                if(d.cycle==Cycle.LOW || d.cycle==Cycle.PRICE)
                    OutlinedTextField(d.threshold,{draft=d.copy(threshold=it)},label={Text(if(d.cycle==Cycle.LOW)"البطارية عند أو أقل من ٪" else "السعر أقل من كام جنيه؟")},singleLine=true)
                if(d.cycle.battery)Text("فحص محلي عند الحفظ وبعدها كل ١٥ دقيقة تقريبًا لحد تحقق الشرط أو انتهاء المدة.")
                if(d.cycle.watch){
                    Text("متابعة إشعارات تطبيق واحد وقت فتح القفل. بنحفظ الشرط وملخص نوع الحدث فقط. غياب إشعار مش دليل على عدم الرد.")
                    if(!access)TextButton(onClick={startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}){Text("إدارة إذن قراءة الإشعارات")}
                    val selected=apps.find{it.pkg==d.pkg}
                    if(selected==null){
                        OutlinedTextField(filter,{filter=it},label={Text("ابحث باسم تطبيق المصدر")},singleLine=true)
                        if(filter.isNotBlank())apps.filter{it.label.contains(filter,true)||it.pkg.contains(filter,true)}.take(5).forEach {a->
                            TextButton(enabled=book().copy(enabled=true).canLearn(a.pkg),onClick={draft=d.copy(pkg=a.pkg)}){Text(a.label+" • "+a.pkg)}
                        }
                    } else TextButton(onClick={draft=d.copy(pkg="")}){Text(selected.label+" • تغيير المصدر")}
                    OutlinedTextField(d.word,{draft=d.copy(word=it.take(80))},label={Text(if(d.cycle==Cycle.DOWNLOAD)"كلمة اختيارية" else "كلمة أو عبارة مطابقة")},singleLine=true)
                    if(d.cycle!=Cycle.ABSENT)FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        listOf(0,15,60,1440).forEach{m->
                            FilterChip(d.cooldown==m,{draft=d.copy(cooldown=m)},{Text(when(m){0->"مرة";15->"كل ١٥ د";60->"كل ساعة";else->"كل يوم"})})
                        }
                    }
                    Text("التكرار هو أقل فاصل بين تنبيهين عند وصول إشعارات جديدة.")
                }
            }else{
                if(d.cycle==Cycle.ONCE)OutlinedTextField(d.minutes,{draft=d.copy(minutes=it)},label={Text("بعد كام دقيقة؟ سيبه فاضي لتحديد تاريخ")},singleLine=true)
                if(d.minutes.isBlank()){
                    OutlinedTextField(d.date,{draft=d.copy(date=it)},label={Text("تاريخ البداية YYYY-MM-DD")},singleLine=true)
                    Row{
                        TextButton(onClick={draft=d.copy(date=LocalDate.now().toString())}){Text("النهارده")}
                        TextButton(onClick={draft=d.copy(date=LocalDate.now().plusDays(1).toString())}){Text("بكرة")}
                    }
                    OutlinedTextField(d.time,{draft=d.copy(time=it)},label={Text("وقت الجهاز HH:mm • ٢٤ ساعة")},singleLine=true)
                }
                Text("تنبيه محلي حسب توقيت "+ZoneId.systemDefault().id+". توفير البطارية ممكن يأخّره.")
            }
            val preview=d.build(System.currentTimeMillis(),ZoneId.systemDefault(),edit)
            val valid=preview!=null && (!d.cycle.watch || access && apps.any{it.pkg==d.pkg} && book().copy(enabled=true).canLearn(d.pkg))
            if(preview!=null)Text((if(d.cycle.condition)"تنتهي " else "المرة الجاية ")+moment(preview.due))
            if(!valid)Text("راجع العنوان والموعد أو شروط المتابعة والإذن. ما تضيفش أسرار.")
            Row{
                Button(enabled=valid && !saving,onClick={
                    if(saving || draft!==d)return@Button
                    val live=d.build(System.currentTimeMillis(),ZoneId.systemDefault(),edit)
                    if(live==null || !Main.foreground || !TaskClock.unlocked(this@TasksPanel))return@Button
                    if((pending!=null || timed) && (pending==null || pending!==TaskClock.request || pending.expires<=SystemClock.elapsedRealtime())){
                        close();message="انتهت المهلة";return@Button
                    }
                    if(live.cycle.watch && (!TaskClock.access(this@TasksPanel) || !book().copy(enabled=true).canLearn(live.pkg)))return@Button
                    saving=true
                    if(TaskClock.replace(this@TasksPanel,live,edit)){
                        close();tab=if(live.cycle.condition)1 else 0;message="حفظت المهمة على الجهاز"
                    }else saving=false
                }){Text("حفظ")}
                TextButton(onClick={close();message="اتلغى التعديل"}){Text("إلغاء")}
            }
        }else{
            Button(onClick={start(null)},modifier=Modifier.fillMaxWidth()){Text("＋ تذكير أو متابعة")}
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                listOf("القادمة","المتابعات","السابقة").forEachIndexed{i,s->FilterChip(tab==i,{tab=i;message=""},{Text(s)})}
            }
            if(tab==1)TaskAudio()
            val visible=rows.filter{r->when(tab){
                0->!r.cycle.condition && r.state in setOf(Life.ACTIVE,Life.PAUSED)
                1->r.cycle.condition && r.state in setOf(Life.ACTIVE,Life.PAUSED)
                else->r.state in setOf(Life.DONE,Life.CANCELLED) || r.lastHit>0 || r.result.contains("التنبيه")
            }}.sortedWith(compareBy<Reminder>{if(tab==2 && it.result.contains("مهم •"))0 else 1}.thenBy{if(tab==2)-it.stamp else it.next})
            if(visible.isEmpty())Text("مفيش مهام هنا دلوقتي")
            if(tab==2){
                val counts=visible.filter{it.lastHit>0}.groupBy{it.pkg}
                counts.forEach{(pkg,hits)->
                    val top=hits.count{it.result.startsWith("مهم •")}
                    Text((apps.find{it.pkg==pkg}?.label?:pkg)+" • "+hits.size+" متابعات مطابقة، منها "+top+" مهمة")
                }
            }
            visible.forEach {r->
                Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color.White.copy(.8f),RoundedCornerShape(20.dp)).padding(14.dp)){
                    Text(r.title,style=MaterialTheme.typography.titleMedium)
                    Text(r.cycle.label+" • "+(if(r.cycle.condition)"لحد " else "")+moment(r.next))
                    if(r.cycle.watch)Text((apps.find{it.pkg==r.pkg}?.label?:r.pkg)+" • "+r.word)
                    if(r.cycle.watch && r.state==Life.PAUSED)Text("المتابعة متوقفة")
                    Text(r.result,style=MaterialTheme.typography.bodySmall)
                    if(r.stamp>0)Text(moment(r.stamp),style=MaterialTheme.typography.bodySmall)
                    FlowRow{
                        if(tab!=2){
                            TextButton(onClick={start(r)}){Text("تعديل")}
                            TextButton(onClick={
                                val now=System.currentTimeMillis()
                                if(r.active)replace(r,r.change(now,"متوقفة مؤقتًا",Life.PAUSED))
                                else if(r.cycle.watch && !TaskClock.access(this@TasksPanel))message="راجع إذن المتابعة الأول"
                                else if(r.next<=now && !r.cycle.periodic)start(r)
                                else {
                                    val resumed=if(r.next<=now)r.advance(now,ZoneId.systemDefault()) else r
                                    replace(r,resumed.copy(started=now).change(now,"رجعت تشتغل",Life.ACTIVE))
                                }
                            }){Text(if(r.active)"إيقاف" else "استئناف")}
                            if(!r.cycle.condition && r.active){
                                TextButton(onClick={replace(r,r.snooze(System.currentTimeMillis()))}){Text("تأجيل ١٠ د")}
                                if(r.cycle.periodic)TextButton(onClick={
                                    val now=System.currentTimeMillis()
                                    replace(r,r.advance(now,ZoneId.systemDefault()).change(now,"تخطيت مرة"))
                                }){Text("تخطي")}
                            }
                            TextButton(onClick={replace(r,r.change(System.currentTimeMillis(),"اتلغت",Life.CANCELLED))}){Text("إلغاء")}
                        }else if(!r.active && r.state!=Life.PAUSED){
                            if(!r.cycle.condition)TextButton(onClick={replace(r,r.snooze(System.currentTimeMillis()));tab=0}){Text("تذكير بعد ١٠ د")}
                            TextButton(onClick={replace(r,null)}){Text("حذف")}
                        }
                    }
                }
            }
        }
    }
}
