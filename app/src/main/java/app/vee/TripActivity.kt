package app.vee

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

fun Activity.startTrip(command:String):Boolean {
    if (TripPlan.parse(command)==null) return false
    if (TaskClock.unlocked(this) && Handoff.current==null && !PlanRunner.isActive())
        startActivity(Intent(this,TripActivity::class.java).putExtra("command",command))
    else Toast.makeText(this,"خلّص الطلب الحالي الأول",Toast.LENGTH_SHORT).show()
    return true
}

/** In-memory, one foreground visit. Only numeric alternatives leave the maps screen. */
object TripVisit {
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var owner:Any?=null
    private var until=0L
    private var entered=false
    private var last=emptyList<TravelEstimate>()
    private var matches=emptyList<TravelEstimate>()
    fun arm(token:Any) {
        clear()
        owner=token
        until=SystemClock.elapsedRealtime()+60_000
        handler.postDelayed({if(owner===token) clear()},60_000)
    }
    fun clear(){if(owner!=null)handler.removeCallbacksAndMessages(null);owner=null; entered=false; matches=emptyList(); last=emptyList()}
    fun take(token:Any):List<TravelEstimate> {
        if(owner!==token)return emptyList()
        val result=if(SystemClock.elapsedRealtime()<until) matches else emptyList()
        clear()
        return result
    }
    fun observe(service:ChatAccess,pkg:String,windowChanged:Boolean) {
        if(owner==null)return
        if(SystemClock.elapsedRealtime()>=until || !TaskClock.unlocked(service))return clear()
        if(pkg!=AppRecipes.MAPS){
            if(entered && windowChanged && pkg!=service.packageName)clear()
            return
        }
        handler.removeCallbacks(recheck)
        capture(service,pkg)
        if(owner!=null)handler.postDelayed(recheck,500)
    }
    private val recheck=Runnable {
        val service=ChatAccess.current
        if(service==null || !TaskClock.unlocked(service) || SystemClock.elapsedRealtime()>=until)clear()
        else runCatching { capture(service,AppRecipes.MAPS) }.onFailure { clear() }
    }
    private fun capture(service:ChatAccess,pkg:String){
        if(pkg in service.book().excluded || SkillClock.off(service).any { it==Domain.MAP || it==Domain.VISION }
            || service.busy() || PlanRunner.isActive())return clear()
        val root=service.rootInActiveWindow ?: return
        if(root.packageName?.toString()!=pkg)return
        entered=true
        val nodes=UiDriver.collectTree(root,pkg).rawNodes
        val found=TravelEstimate.candidates(nodes,pkg)
        matches=if(found==last)found else emptyList()
        last=found
    }
}

class TripActivity:ComponentActivity(){
    private val token=Any()
    private var waiting=false
    private var active by mutableStateOf(false)
    private var choices by mutableStateOf(emptyList<TravelEstimate>())
    private var message by mutableStateOf("")
    private var selected by mutableStateOf<TravelEstimate?>(null)
    private var trip by mutableStateOf(TripPlan("","",""))
    private var manual by mutableStateOf("")

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        trip=TripPlan.parse(intent.getStringExtra("command").orEmpty()) ?: run { finish();return }
        setIntent(Intent())
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){ if(active) Panel() } }
    }
    override fun onResume(){
        super.onResume()
        active=TaskClock.unlocked(this)
        if(!active){finish();return}
        if(waiting){
            choices=TripVisit.take(token)
            waiting=false
            message=if(choices.isEmpty()) "مقدرتش أتأكد من بيانات الطريق. اكتب المدة والمسافة من نفس الاختيار."
                else "راجع الطريق ووسيلة المواصلات واختار النتيجة الصح."
        }
    }
    override fun onPause(){active=false;super.onPause()}
    override fun onDestroy(){TripVisit.take(token);super.onDestroy()}

    private fun showMap(read:Boolean){
        if(!active || !TaskClock.unlocked(this))return
        val off=SkillClock.off(this)
        if(Domain.MAP in off || AppRecipes.MAPS in book().excluded){message="الخرائط مستبعدة";return}
        if(read && (Domain.VISION in off || ChatAccess.current==null || PlanRunner.isActive())){
            message="قراءة الشاشة مش متاحة. افتح الخريطة من غير قراءة.";return
        }
        val url=Uri.parse("https://www.google.com/maps/dir/").buildUpon()
            .appendQueryParameter("api","1").appendQueryParameter("origin",trip.origin)
            .appendQueryParameter("destination",trip.destination)
            .appendQueryParameter("travelmode",if(trip.walking)"walking" else "driving").build()
        manual=""
        selected=null
        choices=emptyList()
        waiting=true
        if(read)TripVisit.arm(token)
        try { startActivity(Intent(Intent.ACTION_VIEW,url).setPackage(AppRecipes.MAPS)) }
        catch(_:Exception){TripVisit.take(token);waiting=false;message="تعذّر فتح خرائط Google. ممكن تدخل بيانات الطريق يدويًا."}
    }

    @Composable private fun Panel(){
        val vc=LocalVeeColors.current
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text("الطريق ورسالة واتساب",style=MaterialTheme.typography.headlineSmall,color=vc.text)
            Text("من "+trip.origin+" إلى "+trip.destination+" • "+trip.mode,color=vc.text)
            OutlinedButton(onClick={
                trip=trip.copy(walking=!trip.walking)
                selected=null;manual="";choices=emptyList()
                message="غيّرت الوسيلة. هات نتيجة جديدة للطريق."
            }){ Text(if(trip.walking)"خليها بالعربية" else "خليها مشي") }
            Text("هشارك البداية والوجهة مع خرائط Google. لو اخترت القراءة هراجع أرقام الطريق محليًا لمدة دقيقة. ارجع هنا بعد ظهور الطريق.",color=vc.muted)
            Button(onClick={showMap(true)}){Text("افتحي واقري الطريق المرة دي")}
            OutlinedButton(onClick={showMap(false)}){Text("فتح من غير قراءة")}
            if(message.isNotEmpty())Text(message,color=vc.text)
            choices.forEach { option -> OutlinedButton(onClick={manual="";selected=option}){ Text(option.label) } }
            OutlinedTextField(manual,{manual=it.take(60);selected=null},singleLine=true,
                label={Text("بديل يدوي • مثال ٨ كم ٢٥ دقيقة")},modifier=Modifier.fillMaxWidth())
            val value=selected ?: TravelEstimate.parse(manual)
            if(value!=null){
                val draft=trip.draft(value)
                Text("مسودة إلى "+trip.recipient+"\n"+draft.body,color=vc.text)
                Button(onClick={
                    if(active && TaskClock.unlocked(this@TripActivity) && Handoff.current==null &&
                        Domain.CHAT !in SkillClock.off(this@TripActivity)){
                        val result=handle(Decision.Prepare(draft))
                        if(Handoff.current!=null){
                            startActivity(Intent(this@TripActivity,Main::class.java))
                            finish()
                        }else message=result.text
                    }else message="راجع تفعيل التواصل والطلب الحالي"
                }){ Text("مراجعة المستلم والمسودة • من غير إرسال") }
            }
            TextButton(onClick={finish()}){Text("إلغاء")}
        }
    }
}
