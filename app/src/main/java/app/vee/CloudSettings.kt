package app.vee

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable fun CloudSettings(){
    val c=LocalContext.current
    val prefs=c.prefs
    val scope=rememberCoroutineScope()
    var paired by remember { mutableStateOf(prefs.contains("paired")) }
    var active by remember { mutableStateOf(prefs.getBoolean("cloud",false)) }
    var speech by remember { mutableStateOf(prefs.getBoolean("aiVoice",true)) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Text("ربط Vee الخاص",style=MaterialTheme.typography.titleLarge)
    Text("السقف ٢٠ دولار شهريًا شامل الصوت. كل مزوّد له حد ١٠ دولارات من بداية الربط. التقديرات تخص Vee فقط.")
    if(!paired){
        Text("أدخل رمز الربط من نافذة الكمبيوتر. مفاتيح المزوّدين تفضل على الخادم.")
        OutlinedTextField(code,{code=it.take(32)},label={Text("رمز الربط")},singleLine=true,
            visualTransformation=PasswordVisualTransformation(),enabled=!busy)
    }
    val token=code.replace("-","").trim().lowercase()
    Button(enabled=!busy && (paired || token.matches(Regex("[a-f0-9]{24}"))),onClick={
        busy=true
        scope.launch {
            try{
                status=withContext(Dispatchers.IO){Cloud.usage(c,if(paired)null else token)}
                if(!paired){Cloud.save(c,token);paired=true;code=""}
            }catch(_:Exception){status="راجع الرمز واتصال الإنترنت وإعداد المفاتيح"}
            finally{busy=false}
        }
    }){Text(if(busy)"جاري التحقق…" else if(paired)"تحديث الاستهلاك" else "تحقق واربط من غير استهلاك")}
    if(status.isNotEmpty())Text(status)
    if(paired){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("السماح بطلبات سحابية بعد المراجعة",Modifier.weight(1f))
            Switch(active,{active=it;prefs.edit().putBoolean("cloud",it).apply()})
        }
        if(active){
            Text("بنختار المزوّد حسب صعوبة السؤال. بنعرض النص والوجهة قبل كل إرسال. ما تكتبش أسرار في الطلب.")
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("صوت مولّد بالذكاء الاصطناعي • Nova",Modifier.weight(1f))
                Switch(speech,{speech=it;prefs.edit().putBoolean("aiVoice",it).apply()})
            }
            Text("لو الصوت مفعّل هنبعت نص الرد لـ OpenAI. لو الرد طويل أو الصوت تعذّر هنستخدم صوت الموبايل.")
        }
        TextButton(enabled=!busy,onClick={
            active=false;paired=false;status=""
            prefs.edit().remove("paired").putBoolean("cloud",false).apply()
        }){Text("فصل الموبايل")}
    }
    HorizontalDivider()
}
