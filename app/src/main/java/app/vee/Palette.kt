package app.vee

import android.graphics.Color as NativeColor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.util.Locale

private fun hex(c:Int)=String.format(Locale.ROOT,"%06X",c and 0xffffff)

@Composable
fun Palette(tone:Color,choose:(Int)->Unit){
    val prefs=LocalContext.current.prefs
    var saved by remember { mutableStateOf(prefs.getString("palette","").orEmpty().split(",").mapNotNull { it.toIntOrNull() }) }
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("لون شخصية Vee",fontWeight=FontWeight.Bold,fontSize=17.sp,modifier=Modifier.weight(1f))
        TextButton(onClick={editing=true}){Text("＋ لون جديد")}
    }
    Column(Modifier.padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        (themes+saved).chunked(5).forEach { group ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                group.forEach { c ->
                    val name=when(c){
                        themes[0]->"لافندر";themes[1]->"نعناعي";themes[2]->"وردي"
                        themes[3]->"أزرق";themes[4]->"نحاسي";themes[5]->"جرافيت";themes[6]->"لؤلؤي";else->"#"+hex(c)
                    }
                    Box(Modifier.weight(1f).height(48.dp),contentAlignment=Alignment.Center){
                        Box(Modifier.sizeIn(maxWidth=48.dp).fillMaxWidth().aspectRatio(1f)
                            .clip(CircleShape).background(Color(c)).border(1.dp,Color.Black.copy(.12f),CircleShape)
                            .clickable { choose(c) }.semantics { contentDescription=name; selected=tone==Color(c) },
                            contentAlignment=Alignment.Center){
                            if(tone==Color(c)) Text("✓",color=if(tone.luminance()>.18f) Color.Black else Color.White,fontSize=20.sp)
                        }
                    }
                }
                repeat(5-group.size){ Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if(tone.toArgb() in saved){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("#"+hex(tone.toArgb()),Modifier.weight(1f))
            TextButton(onClick={
                saved=saved-tone.toArgb()
                prefs.edit().putString("palette",saved.joinToString(",")).apply()
                choose(themes.first())
            }){Text("حذف اللون")}
        }
    }
    if(editing) ColorPicker(tone.toArgb(),{editing=false}){ c ->
        if(c !in themes && c !in saved){
            saved=listOf(c)+saved
            prefs.edit().putString("palette",saved.joinToString(",")).apply()
        }
        choose(c)
        editing=false
    }
}

private fun Modifier.trackColor(onPick:(Float,Float)->Unit):Modifier=composed {
    val callback by rememberUpdatedState(onPick)
    pointerInput(Unit) {
        awaitEachGesture {
            var event=awaitFirstDown()
            while(true){
                event.consume()
                callback((event.position.x/size.width).coerceIn(0f,1f),(event.position.y/size.height).coerceIn(0f,1f))
                if(!event.pressed) break
                event=awaitPointerEvent().changes.firstOrNull { it.id==event.id } ?: break
            }
        }
    }
}

@Composable
private fun ColorPicker(initial:Int,dismiss:()->Unit,save:(Int)->Unit){
    val values=remember { FloatArray(3).also { NativeColor.colorToHSV(initial,it) } }
    var h by rememberSaveable { mutableFloatStateOf(values[0]) }
    var s by rememberSaveable { mutableFloatStateOf(values[1]) }
    var v by rememberSaveable { mutableFloatStateOf(values[2]) }
    var code by rememberSaveable { mutableStateOf(hex(initial)) }
    fun color()=NativeColor.HSVToColor(floatArrayOf(h,s,v))
    val selected=if(code.length==6) NativeColor.parseColor("#"+code) else color()
    Dialog(onDismissRequest=dismiss){
        Surface(shape=RoundedCornerShape(28.dp),color=Color(0xfffffbfa)){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text("اختار لون Vee",fontSize=20.sp,fontWeight=FontWeight.Bold)
                AndroidView(factory={Vee3DView(it)},modifier=Modifier.size(138.dp),
                    update={it.recolor(selected);it.show(Mood.Idle)})
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                    Canvas(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(16.dp))
                        .semantics {contentDescription="تشبّع اللون وسطوعه"}
                        .trackColor { x,y -> s=x;v=1f-y;code=hex(color()) }){
                        drawRect(Brush.horizontalGradient(listOf(Color.White,Color.hsv(h,1f,1f))))
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
                        val p=Offset(size.width*s,size.height*(1f-v))
                        drawCircle(Color.Black.copy(.6f),10.dp.toPx(),p,style=Stroke(4.dp.toPx()))
                        drawCircle(Color.White,10.dp.toPx(),p,style=Stroke(2.dp.toPx()))
                    }
                    Canvas(Modifier.fillMaxWidth().height(52.dp).semantics {contentDescription="درجة اللون"}
                        .trackColor { x,_ -> h=359.99f*x;code=hex(color()) }){
                        val r=10.dp.toPx()
                        drawRoundRect(Brush.horizontalGradient((0..6).map{Color.hsv(it*60f,1f,1f)}),
                            Offset(0f,center.y-r),androidx.compose.ui.geometry.Size(size.width,r*2),
                            androidx.compose.ui.geometry.CornerRadius(r))
                        val p=Offset((size.width*h/360).coerceIn(r,size.width-r),center.y)
                        drawCircle(Color.Black.copy(.32f),r*1.28f,p)
                        drawCircle(Color.White,r*1.14f,p)
                        drawCircle(Color.hsv(h,1f,1f),r*.84f,p)
                    }
                    OutlinedTextField(code,{ raw ->
                        val input=raw.trim().removePrefix("#").uppercase(Locale.ROOT)
                        if(input.length<=6 && input.all {it in "0123456789ABCDEF"}){
                            code=input
                            if(input.length==6){
                                NativeColor.colorToHSV(NativeColor.parseColor("#$code"),values)
                                h=values[0];s=values[1];v=values[2]
                            }
                        }
                    },label={Text("HEX")},prefix={Text("#")},singleLine=true,modifier=Modifier.fillMaxWidth(),
                        trailingIcon={Box(Modifier.size(28.dp).clip(CircleShape).background(Color(selected)).border(1.dp,Color.LightGray,CircleShape))},
                        shape=RoundedCornerShape(16.dp))
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment=Alignment.CenterVertically){
                    Button(onClick={save(selected)},enabled=code.length==6,modifier=Modifier.weight(1f)){Text("حفظ وتطبيق")}
                    TextButton(onClick=dismiss,modifier=Modifier.weight(.6f)){Text("إلغاء")}
                }
            }
        }
    }
}
