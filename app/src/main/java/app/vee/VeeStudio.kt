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

/**
 * Vee studio (the old "faces" page): the 12 expressions, 15 gestures, the 3D wardrobe and ear colours,
 * driving the 3D Vee shown above it. What she wears and her ear colour are saved and show everywhere she appears.
 */
@Composable
fun VeeStudio(vee:Vee3DView?,ink:Color,glass:Color){
    val context=LocalContext.current
    var expression by remember { mutableStateOf("Idle") }
    var gesture by remember { mutableStateOf<String?>(null) }
    var worn by remember { mutableStateOf(VeeLook.worn) }
    var ear by remember { mutableStateOf(VeeLook.ear) }
    LaunchedEffect(vee){ vee?.express(expression) }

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

    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        Text("اسحب عشان تلف حواليها، وقرّب بصباعين. دوستين يرجّعوها قدامك.",fontSize=13.sp)
        heading("التعبير")
        chips(VeeRig.EXPRESSIONS.map { it.id to it.title },{ it==expression && gesture==null }){
            expression=it; gesture=null; vee?.express(it)
        }
        heading("الحركات (٣ ثواني)")
        chips(VeeRig.GESTURES.map { it.id to it.title },{ it==gesture }){
            gesture=it; vee?.play(it)
        }
        VeeRig.gesture(gesture ?: "")?.let { Text(it.role,Modifier.padding(top=6.dp),fontSize=13.sp) }
        heading("الدولاب (حاجة واحدة في كل مكان)")
        chips(VeeLook.ITEMS.map { it.id to it.title },{ it in worn.values }){
            VeeLook.toggle(context,it); worn=VeeLook.worn; vee?.hop()
        }
        heading("لون الودان")
        chips(VeeLook.EARS,{ it==ear }){ VeeLook.setEar(context,it); ear=it }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            FilledTonalButton(onClick={ vee?.front() },modifier=Modifier.weight(1f)){ Text("رجّعها قدامي") }
            FilledTonalButton(onClick={ VeeLook.clear(context); worn=VeeLook.worn },modifier=Modifier.weight(1f)){ Text("اقلعها كل حاجة") }
        }
        Text("لون القشرة من «الألوان» في الإعدادات، وبيتطبق على Vee في كل حتة.",Modifier.padding(top=10.dp),fontSize=12.sp)
    }
}
