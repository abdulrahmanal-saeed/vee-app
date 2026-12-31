package app.vee

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun AudiencePicker(selected:Audience,onSelect:(Audience)->Unit){
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Audience.entries.forEach {a->FilterChip(selected==a,{onSelect(a)},{Text(a.label)})}
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Main.MemoryPanel(){
    var state by remember{mutableStateOf(book())}
    val apps=installedApps(this)
    var section by remember{mutableIntStateOf(0)}
    var alias by remember{mutableStateOf("")}
    var scope by remember{mutableStateOf("*")}
    var query by remember{mutableStateOf("")}
    var editing by remember{mutableStateOf<MemoryItem?>(null)}
    var audience by remember{mutableStateOf(Audience.FRIEND)}
    var sample by remember{mutableStateOf("")}
    var wipe by remember{mutableStateOf(false)}
    val labels=listOf("المحفوظ","اسم بديل","الكتابة","استبعاد")
    val scopes=Style.entries.associate{it.name to it.title}+("*" to "كل الأوضاع")
    fun label(pkg:String)=apps.find{it.pkg==pkg}?.label ?: Messenger.entries.find{it.pkg==pkg}?.title ?: pkg
    fun save(fn:(MemoryBook)->MemoryBook){state=changeBook(fn)}
    fun reset(){
        editing=null;alias="";scope="*";query="";sample=""
    }
    DisposableEffect(Unit){
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key=="veeMemory1")state=book()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    if(wipe)AlertDialog(onDismissRequest={wipe=false},title={Text("نسيان كل اللي اتعلمته؟")},
        text={Text("همسح الأسماء والعادات والاختيارات وأساليب الكتابة. هسيب الاستبعادات وإعداد التعلّم والملاحظات وسجل الإجراءات زي ما هم.")},
        confirmButton={TextButton(onClick={save{it.wipe()};reset();wipe=false;section=0}){Text("مسح الذاكرة")}},
        dismissButton={TextButton(onClick={wipe=false}){Text("رجوع")}})
    Column(Modifier.fillMaxWidth().padding(vertical=12.dp).background(Color.White.copy(alpha=.8f),RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("التعلّم المحلي",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            Switch(state.enabled,{on->save{it.copy(enabled=on)};reset();section=0})
        }
        Text(if(state.enabled)"بتعلّم من اختياراتك داخل Vee. بعد ٣ أيام مختلفة في نفس الوضع، ممكن أقترح التطبيق في «تطبيقاتي»." else "التعلّم متوقف. المعلومات المحفوظة لسه متاحة لحد ما تمسحها.")
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            labels.forEachIndexed { i,title->FilterChip(section==i,{reset();section=i},{Text(title)})}
        }
        HorizontalDivider()
        when(section){
            0->{
                if(state.items.isEmpty())Text("لسه مفيش حاجة محفوظة. جرّب «افتكري واتس الشغل يعني واتساب بيزنس».")
                state.items.forEach {m->
                    val name=when(m.type){
                        MemoryType.ALIAS -> m.key+" ← "+label(m.value)
                        MemoryType.CHOICE -> Operation.valueOf(m.key).title+" ← "+label(m.value)
                        MemoryType.ROUTINE -> label(m.value)+" • "+m.count+" أيام"
                        MemoryType.TONE -> Audience.valueOf(m.key).label+" • "+state.tone(Audience.valueOf(m.key)).describe()
                    }
                    Text(name,style=MaterialTheme.typography.titleMedium)
                    Text(m.type.title+" • "+m.origin.title+" • "+scopes[m.scope],style=MaterialTheme.typography.bodySmall)
                    Row {
                        if(m.type!=MemoryType.ROUTINE)TextButton(enabled=state.enabled,onClick={
                            reset()
                            editing=m
                            if(m.type==MemoryType.TONE){audience=Audience.valueOf(m.key);section=2}
                            else{scope=m.scope;alias=if(m.type==MemoryType.ALIAS)m.key else "";section=1}
                        }){Text("تعديل")}
                        TextButton(onClick={save{it.forget(m)}}){Text("نسيان")}
                    }
                    HorizontalDivider()
                }
                OutlinedButton(enabled=state.items.isNotEmpty(),onClick={wipe=true}){Text("مسح كل الذاكرة")}
            }
            1,3->{
                val choice=editing?.takeIf{it.type==MemoryType.CHOICE}
                if(section==1){
                    if(choice==null){
                        OutlinedTextField(alias,{alias=it},label={Text("الاسم اللي هتستخدمه")},singleLine=true)
                        Text("اختار اسم قصير من غير أسرار أو بيانات شخصية، وبعدين اضغط على التطبيق للحفظ.")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            scopes.forEach{(id,title)->FilterChip(scope==id,{scope=id},{Text(title)})}
                        }
                    }else Text("تغيير اختيار "+Operation.valueOf(choice.key).title+" • "+scopes[scope])
                }else Text("استبعاد تطبيق يمسح ارتباطاته وعاداته فورًا ويوقف التعلّم منه. إلغاء الاستبعاد مش هيرجّع القديم.")
                OutlinedTextField(query,{query=it},label={Text("ابحث عن تطبيق")},singleLine=true)
                val all=if(section==3)apps+state.excluded.filter{pkg->apps.none{it.pkg==pkg}}.map{Installed(it,it)} else apps
                all.filter{it.label.contains(query,true)||it.pkg.contains(query,true)}
                    .filter {a-> section==3 || (choice?.key!="CHAT" && Spoken.normalized(alias)!="واتس الشغل") || Messenger.entries.any{it.pkg==a.pkg} }
                    .sortedByDescending{it.pkg in state.excluded}.forEach {a->
                        val blocked=a.pkg in state.excluded
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Text(a.label)
                                Text(a.pkg,style=MaterialTheme.typography.bodySmall)
                            }
                            if(section==3)Checkbox(blocked,{on->save{it.exclude(a.pkg,on)}})
                            else TextButton(enabled=state.canLearn(a.pkg) && (choice!=null || MemoryBook.validAlias(alias)),onClick={
                                save {b->
                                    if(choice!=null)b.prefer(Operation.valueOf(choice.key),choice.scope,a.pkg,Origin.CHANGE)
                                    else (editing?.let{b.forget(it)}?:b).alias(alias,a.pkg,if(editing==null)Origin.USER else Origin.CHANGE,scope)
                                }
                                reset();section=0
                            }){Text(if(blocked)"مستبعد" else if(!state.canLearn(a.pkg))"غير متاح" else "حفظ")}
                        }
                    }
            }
            2->{
                Text("اختر نوع المستلم، واكتب مثال من أسلوبك من غير أسماء أو أرقام أو أسرار. هنحفظ التحية والنبرة والطول واستخدام القلب فقط.")
                AudiencePicker(audience){audience=it;sample=""}
                OutlinedTextField(sample,{sample=it.take(800)},label={Text("مثال تختاره بنفسك")},minLines=3)
                val tone=Tone.learn(audience,sample)
                if(sample.isNotBlank() && tone==null)Text("راجع المثال واحذف أي أرقام أو بيانات حساسة")
                val preview=tone ?: state.tone(audience)
                Text(preview.describe())
                Text("معاينة اعتذار")
                Text(preview.apology(),style=MaterialTheme.typography.titleMedium)
                Button(enabled=tone!=null && state.enabled,onClick={
                    if(tone!=null){
                        save{it.learnTone(audience,tone,Origin.SAMPLE)}
                        reset();section=0
                    }
                }){Text("حفظ السمات بدون نص المثال")}
            }
        }
    }
}
