package app.vee

import android.app.NotificationManager
import android.content.*
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Calendar
import kotlin.math.roundToInt

fun Context.currentStyle():Style {
    val cal=Calendar.getInstance()
    val audio=getSystemService(AudioManager::class.java)
    val quiet=audio.mode==AudioManager.MODE_IN_CALL || audio.mode==AudioManager.MODE_IN_COMMUNICATION ||
        getSystemService(NotificationManager::class.java).currentInterruptionFilter in 2..4
    return resolveStyle(prefs.getString("style","AUTO") ?: "AUTO",cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.DAY_OF_WEEK),prefs.getInt("start",9),prefs.getInt("end",17),quiet)
}

@Composable
fun Main.Personality(style:Style,name:String,onName:(String)->Unit,onChange:()->Unit){
    var mode by remember { mutableStateOf(prefs.getString("style","AUTO") ?: "AUTO") }
    var start by remember { mutableIntStateOf(prefs.getInt("start",9)) }
    var end by remember { mutableIntStateOf(prefs.getInt("end",17)) }
    var strength by remember { mutableFloatStateOf(prefs.getFloat("motion",1f)) }
    var edit by remember { mutableStateOf(name) }
    val panel=Modifier.fillMaxWidth().background(Color.White.copy(.74f),RoundedCornerShape(26.dp)).padding(18.dp)
    Column(panel,verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text("الشخصية دلوقتي • "+style.title,fontSize=19.sp,fontWeight=FontWeight.Bold)
        Text(style.greeting,fontSize=14.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilterChip(mode=="AUTO",{
                mode="AUTO"
                prefs.edit().putString("style",mode).apply()
                onChange()
            },{Text("تلقائي")})
            Text("وقت المكالمات وعدم الإزعاج، بتشتغل في وضع التركيز.",fontSize=12.sp, lineHeight=18.sp,modifier=Modifier.weight(1f))
        }
        Style.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                pair.forEach { option ->
                    FilterChip(mode==option.name,{
                        mode=option.name
                        prefs.edit().putString("style",mode).apply()
                        onChange()
                    },{Text(option.title)},modifier=Modifier.weight(1f))
                }
            }
        }
        if(mode=="AUTO"){
            Text("الشغل من الأحد للخميس • $start:00 – $end:00",fontWeight=FontWeight.Bold)
            RangeSlider(value=start.toFloat()..end.toFloat(),onValueChange={
                val a=it.start.roundToInt()
                val b=it.endInclusive.roundToInt()
                if(a<b){
                    start=a;end=b
                    prefs.edit().putInt("start",a).putInt("end",b).apply()
                    onChange()
                }
            },valueRange=7f..22f,steps=14)
            Text("الليل من ١٠ مساءً لـ٧ صباحًا، وباقي الوقت وضع البيت. الاختيار حسب المواعيد من غير تتبّع موقعك.",fontSize=13.sp)
        }
        HorizontalDivider(Modifier.padding(vertical=6.dp))
        Text("حركة الطفو • "+(strength*100).roundToInt()+"٪")
        Slider(strength,{strength=it; prefs.edit().putFloat("motion",it).apply();onChange()},valueRange=0f..1f)
    }
    Spacer(Modifier.height(12.dp))
    Column(panel){
        OutlinedTextField(edit,{edit=it.take(16)},singleLine=true,label={Text("اسم الشخصية على الشاشة")},modifier=Modifier.fillMaxWidth())
        Text("النداء الصوتي هيفضل «يا Vee» أو Hey Vee.",fontSize=13.sp,modifier=Modifier.padding(vertical=8.dp))
        Button(onClick={onName(edit.trim())},enabled=edit.isNotBlank() && edit.trim()!=name,modifier=Modifier.fillMaxWidth()){Text("حفظ الاسم")}
    }
}

@Composable
fun Main.Designer(tone:Color){
    var dark by remember {mutableStateOf(prefs.getBoolean("darkWall",false))}
    var status by remember {mutableStateOf("")}
    Column(Modifier.fillMaxWidth().background(Color.White.copy(.72f),RoundedCornerShape(24.dp)).padding(16.dp)){
        Text("خلفية بلون الشخصية",fontWeight=FontWeight.Bold,fontSize=18.sp)
        Text("عاين الخلفية هنا، وبعدها اختار تطبيقها من شاشة النظام.",fontSize=14.sp)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.align(Alignment.CenterHorizontally).size(142.dp,258.dp).border(1.dp,Color.LightGray,RoundedCornerShape(20.dp)).padding(2.dp)){
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))){
                drawContext.canvas.nativeCanvas.let { WallpaperArt.draw(it,size.width,size.height,tone.toArgb(),dark) }
            }
            // the 3D Vee where the live wallpaper puts her (centre 42% down, 62% of the width)
            AndroidView(factory={ Vee3DView(it) },modifier=Modifier.align(Alignment.TopCenter).offset(y=(254*WallpaperArt.VEE_Y-138*WallpaperArt.VEE_SIZE/2).dp)
                .size((138*WallpaperArt.VEE_SIZE).dp),update={ it.recolor(tone.toArgb()); it.show(Mood.Idle) })
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("خلفية داكنة",Modifier.weight(1f))
            Switch(dark,{dark=it})
        }
        Button(onClick={
            prefs.edit().putBoolean("darkWall",dark).apply()
            try {
                startActivity(Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,ComponentName(this@Designer,VeeWallpaper::class.java)))
            } catch(_:ActivityNotFoundException){status="المعاينة المباشرة مش متاحة على الجهاز."}
        },modifier=Modifier.fillMaxWidth()){Text("معاينة في النظام")}
        if(status.isNotEmpty()) Text(status)
        TextButton(onClick={
            try {startActivity(Intent(Intent.ACTION_SET_WALLPAPER))}
            catch(_:ActivityNotFoundException){startActivity(Intent(Settings.ACTION_SETTINGS))}
        }){ Text("اختيار خلفية تانية من النظام") }
        Text("لو اخترت خلفية Vee، لونها بيتغيّر مع لون الشخصية. ترتيب الأيقونات وحجمها من إعدادات اللانشر.",fontSize=13.sp)
    }
}
