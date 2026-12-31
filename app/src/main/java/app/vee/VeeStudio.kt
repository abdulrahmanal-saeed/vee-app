package app.vee

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

/**
 * Vee studio (the old "faces" page): everything from the preview, wardrobe, behaviours lab and 3D pages,
 * driving the 3D Vee shown above it: 12 expressions, 15 gestures, all 21 wardrobe pieces by slot, the 13 ready looks
 * (plus Vee picks one, a random one and up to 6 saved looks), 4 ear colours, 7 shell colours, weather and tilt.
 * What she wears, her ear colour, weather and tilt are saved and show everywhere she appears.
 */
@Composable
fun VeeStudio(vee:Vee3DView?,ink:Color,glass:Color,accent:Int,choose:(Int)->Unit){
    val context=LocalContext.current
    var expression by remember { mutableStateOf("Idle") }
    var gesture by remember { mutableStateOf<String?>(null) }
    var worn by remember { mutableStateOf(VeeLook.worn) }
    var ear by remember { mutableStateOf(VeeLook.ear) }
    var weather by remember { mutableStateOf(VeeLook.weather) }
    var tilt by remember { mutableStateOf(VeeLook.tilt) }
    var mine by remember { mutableStateOf(VeeLook.mine) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(vee){ vee?.express(expression) }
    fun refresh(){ worn=VeeLook.worn; ear=VeeLook.ear; mine=VeeLook.mine }
    fun wearLook(l:VeeLookSet){
        VeeLook.wear(context,VeeLook.wornOf(l),l.ear); refresh()
        expression=""; gesture=null; vee?.lookFace(l.pose)
        note="طقم "+l.title+": "+l.whenText
    }

    @Composable fun chips(items:List<Pair<String,String>>,selected:(String)->Boolean,pick:(String)->Unit){
        items.chunked(3).forEach { row ->
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                row.forEach { (id,title) ->
                    val on=selected(id)
                    Button(onClick={pick(id)},modifier=Modifier.weight(1f).heightIn(min=48.dp),contentPadding=PaddingValues(4.dp),
                        colors=ButtonDefaults.buttonColors(containerColor=if(on) ink else glass,contentColor=if(on) Color.White else ink)){
                        Text(title,fontSize=13.sp,maxLines=2)
                    }
                }
                repeat(3-row.size){ Spacer(Modifier.weight(1f)) }
            }
        }
    }
    @Composable fun heading(text:String){ Text(text,Modifier.fillMaxWidth().padding(top=18.dp),fontSize=16.sp,fontWeight=FontWeight.Bold) }
    @Composable fun sub(text:String){ Text(text,Modifier.fillMaxWidth().padding(top=10.dp),fontSize=13.sp,fontWeight=FontWeight.Bold) }

    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        Text("اسحب عشان تلف حواليها، وقرّب بصباعين. دوستين يرجّعوها قدامك.",fontSize=13.sp)
        if(note.isNotEmpty()) Text(note,Modifier.padding(top=6.dp),fontSize=13.sp)
        heading("التعبير")
        chips(VeeRig.EXPRESSIONS.map { it.id to it.title },{ it==expression && gesture==null }){
            expression=it; gesture=null; note=""; vee?.express(it)
        }
        heading("الحركات (٣ ثواني)")
        chips(VeeRig.GESTURES.map { it.id to it.title },{ it==gesture }){
            gesture=it; vee?.play(it); note=VeeRig.gesture(it)?.role ?: ""
        }
        heading("الدولاب (حاجة واحدة في كل مكان)")
        for((slot,title) in VeeLook.SLOTS){
            sub(title)
            chips(VeeLook.ITEMS.filter { it.slot==slot }.map { it.id to it.title },{ it in worn.values }){
                VeeLook.toggle(context,it); refresh(); vee?.hop()
            }
        }
        heading("الأطقم الجاهزة")
        chips(VeeLook.LOOKS.map { it.id to it.title },{ l -> VeeLook.look(l)?.let { VeeLook.wornOf(it)==worn } == true }){ id ->
            VeeLook.look(id)?.let { wearLook(it) }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilledTonalButton(onClick={
                val c=Calendar.getInstance()
                val l=VeeLook.autoLook(c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MONTH)+1,c.get(Calendar.DAY_OF_MONTH),(c.get(Calendar.DAY_OF_WEEK)+5)%7+1)
                wearLook(l); note+=" (اختارته Vee حسب الساعة والشهر)"
            },modifier=Modifier.weight(1f)){ Text("Vee تختار",fontSize=13.sp) }
            FilledTonalButton(onClick={ VeeLook.random(context); refresh(); vee?.hop(); note="طقم عشوائي" },modifier=Modifier.weight(1f)){ Text("عشوائي",fontSize=13.sp) }
            FilledTonalButton(onClick={
                if(worn.isEmpty()) note="لبّس Vee حاجة الأول." else { VeeLook.saveMine(context); refresh(); note="اتحفظ الطقم." }
            },modifier=Modifier.weight(1f)){ Text("احفظ الطقم",fontSize=13.sp) }
        }
        if(mine.isNotEmpty()){
            sub("أطقمي (لحد ٦)")
            chips(mine.mapIndexed { i,m -> i.toString() to ("طقمي "+(i+1)+": "+m.values.mapNotNull { VeeLook.item(it)?.title }.joinToString("، ")) },{ false }){ i ->
                mine.getOrNull(i.toInt())?.let { VeeLook.wear(context,it); refresh(); vee?.hop() }
            }
        }
        heading("لون الودان")
        chips(VeeLook.EARS,{ it==ear }){ VeeLook.setEar(context,it); ear=it }
        heading("لون القشرة")
        chips(VeeColor.THEMES.map { (name,c) -> c.toString() to name },{ it==accent.toString() }){ choose(it.toInt()) }
        heading("الطقس")
        chips(VeeLook.WEATHER,{ it==weather }){ VeeLook.setWeather(context,it); weather=it }
        Row(Modifier.fillMaxWidth().padding(top=14.dp),verticalAlignment=Alignment.CenterVertically){
            Text("تتحرك مع ميل الموبايل",Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Bold)
            Switch(checked=tilt,onCheckedChange={ VeeLook.setTilt(context,it); tilt=it })
        }
        Text("هزّ الموبايل: لو نعسانة بتصحى، ولو صاحية بتدوخ. واحدف الكرة العايمة من طرف الشاشة للطرف التاني عشان تدوخ. وهي بتسمعك فمها وحلقتها بيتحركوا مع صوتك.",
            Modifier.padding(top=6.dp),fontSize=12.sp)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilledTonalButton(onClick={ vee?.front() },modifier=Modifier.weight(1f)){ Text("رجّعها قدامي") }
            FilledTonalButton(onClick={ VeeLook.clear(context); refresh(); note="Vee قلعت كل حاجة." },modifier=Modifier.weight(1f)){ Text("اقلعها كل حاجة") }
        }
    }
}
