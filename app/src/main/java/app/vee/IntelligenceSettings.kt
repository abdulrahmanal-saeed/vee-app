package app.vee

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import kotlinx.coroutines.delay

class MonthlyMeter(private val prefs:SharedPreferences):Meter {
    private fun key()="demoUnits-"+YearMonth.now()
    override fun used()=prefs.getInt(key(),0)
    override fun reserve(units:Int,limit:Int):Boolean = synchronized(prefs){
        val month=key()
        val before=prefs.getInt(month,0)
        units>0 && before.toLong()+units<=limit && prefs.edit().putInt(month,before+units).commit()
    }
}

@Composable fun IntelligenceSettings(){
    val prefs=LocalContext.current.prefs
    val meter=remember { MonthlyMeter(prefs) }
    var used by remember { mutableIntStateOf(meter.used()) }
    var limit by remember { mutableStateOf(prefs.getInt("demoCap",0).toString()) }
    var local by remember { mutableStateOf(true) }
    var allowed by remember { mutableStateOf(emptySet<Provider>()) }
    var result by remember { mutableStateOf<Route?>(null) }
    var outage by remember { mutableStateOf(false) }
    val router=remember {
        val offers=Provider.entries.mapIndexed { index,p -> Offer(p,"demo",index+1,Purpose.entries.toSet()) }
        Router(offers,{Policy(local,limit.toIntOrNull() ?: 0,allowed)},meter,Transport {
            if(outage && it.provider==Provider.OpenAI)throw java.io.IOException()
            val summary="تمت المحاكاة مع "+it.provider+" من غير اتصال"
            when(it.provider){
                Provider.OpenAI -> """{"choices":[{"message":{"content":"$summary"}}]}"""
                Provider.Claude -> """{"content":[{"text":"$summary"}]}"""
                Provider.Gemini -> """{"candidates":[{"content":{"parts":[{"text":"$summary"}]}}]}"""
            }
        },SystemClock::elapsedRealtime)
    }
    fun reset(){ router.cancel();result=null }
    val review=result as? Route.Review
    LaunchedEffect(review?.id){
        if(review!=null){
            delay((review.expires-SystemClock.elapsedRealtime()).coerceAtLeast(0))
            if(result==review){ reset();result=Route.Closed("انتهت المهلة واتلغى الطلب") }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical=12.dp).background(Color.White.copy(alpha=.8f),RoundedCornerShape(24.dp))
        .padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        CloudSettings()
        Text("فهم الأوامر",style=MaterialTheme.typography.titleLarge)
        Text("جرّب «فكريني الساعة خمسة» وبعدها «لا خليها ستة». أكّد الوقت خلال ٣٠ ثانية أو قول إلغاء.")
        HorizontalDivider()
        var demo by remember { mutableStateOf(false) }
        TextButton(onClick={demo=!demo;reset()}){Text(if(demo)"إغلاق المحاكاة" else "تجربة الخصوصية والتكلفة بدون إنترنت")}
        if(!demo)return@Column
        Text("محاكاة بس. المحاكاة منفصلة عن الحساب الحقيقي، ومفيش خصم منها.")
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("محلي فقط في التجربة",Modifier.weight(1f))
            Switch(local,{reset();local=it})
        }
        Text("استهلاك الشهر في المحاكاة  •  $used وحدة")
        OutlinedTextField(limit,{ value->
            if(value.length<=6 && value.all {it.isDigit()}){
                reset()
                limit=value
                prefs.edit().putInt("demoCap",value.toIntOrNull() ?: 0).apply()
            }
        },label={Text("سقف شهري بوحدات تجريبية")},singleLine=true)
        if(!local){
            Provider.entries.forEachIndexed { i,p ->
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(p in allowed,{on->reset();allowed=if(on)allowed+p else allowed-p})
                    Text(p.name+"  •  "+(i+1)+" وحدة")
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(outage,{reset();outage=it})
                Text("جرّب انقطاع OpenAI")
            }
        }
        Button(onClick={result=router.start(Payload(Purpose.SUMMARY,"اتفقنا على الاجتماع يوم الخميس الساعة ١٠.",Privacy.PERSONAL))},
            enabled=review==null){Text("جرّب تلخيص رسالة وهمية")}
        when(val r=result){
            is Route.Review -> {
                Text("محاكاة تلخيص مع "+r.offer.provider+" مقابل "+r.offer.units+" وحدة. الموافقة صالحة ٣٠ ثانية.")
                Text(r.payload.text)
                Row{
                    Button(onClick={result=router.decide(r.id,true);used=meter.used()}){Text("موافق للتجربة")}
                    TextButton(onClick={result=router.decide(r.id,false)}){Text("رفض")}
                }
            }
            is Route.Answer -> Text(r.text)
            is Route.Closed -> Text(r.reason)
            null -> Unit
        }
    }
}
