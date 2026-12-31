package app.vee

import android.app.role.RoleManager
import android.os.Build
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import android.content.*
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

fun Main.setWake(on:Boolean){
    prefs.edit().putBoolean("wake",on).apply()
    val intent=Intent(this,WakeService::class.java)
    if(on) startForegroundService(intent) else stopService(intent)
}
@Composable fun Main.MotionSettings(){
    var on by remember { mutableStateOf(prefs.getBoolean("wake",false)) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ ok ->
        on=ok
        if(ok) setWake(true)
    }
    DisposableEffect(Unit){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { shared,key ->
            if(key=="wake") on=shared.getBoolean("wake",false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    HorizontalDivider(Modifier.padding(vertical=12.dp))
    Text("حركة Vee",fontWeight=FontWeight.Bold,fontSize=18.sp)
    Text("حتى على الشاحن، بعد ١٥ ثانية تنعس وبعد ٤٥ ثانية تسيب طرف مضيء. ضغطة مطوّلة أو رمية للجنب تخبّيها فورًا.",fontSize=14.sp)
    TextButton(onClick={Bubble.running?.previewCharge()}){Text("جرّب حركة الشحن")}
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("Hey Vee  /  يا Vee",Modifier.weight(1f),fontWeight=FontWeight.Bold)
        Switch(checked=on,onCheckedChange={ enabled ->
            if(enabled && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                permission.launch(android.Manifest.permission.RECORD_AUDIO)
            else { on=enabled;setWake(enabled) }
        })
    }
    Text("قول «يا Vee» أو «بقولك إيه يا Vee» واستنى لحظة. النداء بيشغّل الميكروفون محليًا حسب اختيارك وقت القفل، من غير حفظ ملفات صوت. ممكن يزوّد استهلاك البطارية.",fontSize=13.sp)
    if(on) Text(WakeService.status,fontSize=13.sp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
        TextButton(onClick={Bubble.running?.wake()}){Text("جرّب النداء")}
        TextButton(onClick={Bubble.running?.peek(true)}){Text("جرّب الإطلالة")}
    }
    Text("إطلالة التنبيهات المهمة اختيارية. أندرويد يمنح إذن الوصول للإشعارات، وتستخدم Vee درجة الأهمية. لو فعّلت متابعة بتفحص إشعارات المصدر المختار محليًا بدون حفظ نص الرسالة.",fontSize=13.sp)
    TextButton(onClick={
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }){Text("إدارة إذن التنبيهات")}
}


@Composable fun Main.ConversationSettings(voice:Voice,floating:Boolean){
    var show by remember {mutableStateOf(false)}
    var mode by remember {mutableStateOf(prefs.getString("chatMode","SMART"))}
    var rate by remember {mutableFloatStateOf(prefs.getFloat("speechRate",1f))}
    var locked by remember {mutableStateOf(prefs.getBoolean("lockedWake",false))}
    var selected by remember {mutableStateOf(prefs.getString("ttsName",""))}
    var voices by remember {mutableStateOf(false)}
    val role=if(Build.VERSION.SDK_INT>=29)getSystemService(RoleManager::class.java) else null
    val request=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){}
    OutlinedButton(onClick={show=true},modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
        Text("المحادثة والصوت • "+ChatMode.entries.firstOrNull{it.name==mode}?.label.orEmpty())
    }
    if(show)Dialog(onDismissRequest={show=false}){
        Surface(shape=RoundedCornerShape(24.dp)){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)){
                Text("المحادثة والصوت",fontWeight=FontWeight.Bold,fontSize=21.sp)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    ChatMode.entries.forEach { m ->
                        FilterChip(mode==m.name,{
                            mode=m.name
                            prefs.edit().putString("chatMode",mode).apply()
                        },{Text(m.label,fontSize=13.sp)})
                    }
                }
                Text(when(mode){
                    "ONE" -> "تنجز طلب واحد وتختفي بعد الرد."
                    "OPEN" -> "تفضل سامعاك لحد ما تقول خلاص يا Vee أو تضغط ×."
                    else -> "بعد الرد عندك ١٠ ثواني تكمّل كلامك."
                },fontSize=14.sp)
                Text("لو طلبت توضيح، بعد ٣٠ ثانية من غير إجابة الطلب بيتلغي.",fontSize=13.sp)
                HorizontalDivider(Modifier.padding(vertical=10.dp))
                Text("سرعة الكلام • "+(rate*100).toInt()+"٪")
                Slider(rate,{rate=it;prefs.edit().putFloat("speechRate",it).apply()},valueRange=.7f..1.45f)
                TextButton(onClick={voices=!voices}){Text("الصوت العربي • "+selected.orEmpty().ifEmpty{"تلقائي"})}
                if(voices){
                    (listOf("")+voice.options).forEach { option ->
                        TextButton(onClick={
                            selected=option
                            prefs.edit().putString("ttsName",option).apply()
                            voices=false
                        }){Text(option.ifEmpty{"تلقائي"})}
                    }
                }
                TextButton(onClick={voice.say("أهلاً، أنا ڤي، سامعاك")}){Text("جرّب الصوت")}
                if(floating){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("النداء وقت القفل",Modifier.weight(1f))
                        Switch(checked=locked,onCheckedChange={
                            locked=it;prefs.edit().putBoolean("lockedWake",it).apply()
                        })
                    }
                    Text("اختياري مع تفعيل النداء. الميكروفون هيفضل شغال محليًا والشاشة مقفولة. المتاح وقت القفل سؤال الساعة فقط. ممكن يزيد استهلاك البطارية.",fontSize=13.sp)
                }
                if(Build.VERSION.SDK_INT>=29 && role!=null && role.isRoleAvailable(RoleManager.ROLE_ASSISTANT)){
                    TextButton(onClick={request.launch(role.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))}){
                        Text(if(role.isRoleHeld(RoleManager.ROLE_ASSISTANT)) "Vee مساعد الجهاز" else "اختيار مساعد الجهاز")
                    }
                }
                Button({show=false},modifier=Modifier.fillMaxWidth()){Text("تم")}
            }
        }
    }
}
