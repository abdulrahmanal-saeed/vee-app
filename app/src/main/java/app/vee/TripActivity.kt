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
    else Toast.makeText(this,tr("خلّص الطلب الحالي الأول", "Finish the current request first"),Toast.LENGTH_SHORT).show()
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
    private var request:TripPlan?=null
    private var returning=false
    fun arm(token:Any,plan:TripPlan) {
        clear()
        owner=token
        request=plan
        until=SystemClock.elapsedRealtime()+60_000
        handler.postDelayed({if(owner===token) clear()},60_000)
        handler.postDelayed(recheck,700)
    }
    fun clear(){if(owner!=null)handler.removeCallbacksAndMessages(null);owner=null; request=null; returning=false; entered=false; matches=emptyList(); last=emptyList()}
    fun take(token:Any):List<TravelEstimate> {
        if(owner!==token)return emptyList()
        val result=if(SystemClock.elapsedRealtime()<until) matches else emptyList()
        clear()
        return result
    }
    fun observe(service:ChatAccess,pkg:String,windowChanged:Boolean) {
        if(owner==null || returning)return
        if(SystemClock.elapsedRealtime()>=until || !TaskClock.unlocked(service))return clear()
        if(pkg!=AppRecipes.MAPS){
            if(entered && windowChanged && pkg!=service.packageName)clear()
            return
        }
    }
    // A fresh sample after layout settles, even when Maps delivers no further events.
    private val recheck=object:Runnable {
        override fun run(){
            if(owner==null || returning)return
            val service=ChatAccess.current
            if(service==null || !TaskClock.unlocked(service) || SystemClock.elapsedRealtime()>=until)return clear()
            runCatching { capture(service,AppRecipes.MAPS) }.onFailure { clear() }
            if(owner!=null && !returning)handler.postDelayed(this,750)
        }
    }
    private fun capture(service:ChatAccess,pkg:String){
        if(pkg in service.book().excluded || SkillClock.off(service).any { it==Domain.MAP || it==Domain.VISION }
            || service.busy() || PlanRunner.isActive())return clear()
        val root=service.rootInActiveWindow ?: return
        if(root.packageName?.toString()!=pkg){
            last=emptyList()
            if(entered && root.packageName!=service.packageName)clear()
            return
        }
        entered=true
        val nodes=UiDriver.collectTree(root,pkg,limit=400).rawNodes
        val found=listOfNotNull(MapRoute.verified(request ?: return,nodes,pkg))
        matches=if(found==last)found else emptyList()
        last=found
        // Hand back control if the same provider is still loading after 20s.
        if((matches.isNotEmpty() || SystemClock.elapsedRealtime()>=until-40_000) && !returning){
            returning=true
            runCatching {
                val tasks=service.getSystemService(android.app.ActivityManager::class.java).appTasks
                tasks.singleOrNull { it.taskInfo.topActivity?.className==TripActivity::class.java.name }
                    ?.moveToFront() ?: service.startActivity(Intent(service,TripActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
    }
}

class TripActivity:ComponentActivity(){
    private val token=Any()
    private var waiting=false
    private var reading=false
    private var place by mutableStateOf("")
    private var drafting=false
    private var active by mutableStateOf(false)
    private var choices by mutableStateOf(emptyList<TravelEstimate>())
    private var message by mutableStateOf("")
    private var selected by mutableStateOf<TravelEstimate?>(null)
    private var trip by mutableStateOf(TripPlan("","",""))
    private var recipient by mutableStateOf("")
    private var manual by mutableStateOf("")

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        trip=TripPlan.parse(intent.getStringExtra("command").orEmpty()) ?: run { finish();return }
        recipient=trip.recipient
        setIntent(Intent())
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){ if(active) Panel() } }
    }
    override fun onResume(){
        super.onResume()
        TripDraft.cancel()
        active=TaskClock.unlocked(this)
        if(!active){finish();return}
        if(drafting){message=TripDraft.result();drafting=false}
        if(waiting){
            choices=TripVisit.take(token)
            selected=choices.singleOrNull()
            waiting=false
            message=if(!reading)tr("اكتب المدة والمسافة من نفس الطريق.", "Type the time and distance from the same route.")
                else if(choices.isEmpty()) tr("مقدرتش أتأكد من الطريق. جرّب تاني أو اكتب المدة والمسافة من نفس الاختيار.", "I couldn't confirm the route. Try again or type the time and distance from the same choice.")
                else tr("راجعت البداية والوجهة والوسيلة. راجع المسودة قبل ما نكمّل.", "I checked the start, destination and way of travel. Check the draft before we go on.")
        }
    }
    override fun onPause(){active=false;super.onPause()}
    override fun onDestroy(){TripVisit.take(token);super.onDestroy()}

    private fun showMap(read:Boolean){
        if(!active || waiting || trip.needsStart || !TaskClock.unlocked(this))return
        manual=""
        selected=null
        choices=emptyList()
        val off=SkillClock.off(this)
        if(Domain.MAP in off || AppRecipes.MAPS in book().excluded){message=tr("الخرائط مستبعدة", "Maps is excluded");return}
        if(read && (Domain.VISION in off || ChatAccess.current==null || PlanRunner.isActive())){
            message=tr("قراءة الشاشة مش متاحة. افتح الخريطة من غير قراءة.", "Screen reading isn't available. Open the map without reading.");return
        }
        val url=Uri.parse("https://www.google.com/maps/dir/").buildUpon()
            .appendQueryParameter("api","1").appendQueryParameter("origin",trip.origin)
            .appendQueryParameter("destination",trip.destination)
            .appendQueryParameter("travelmode",if(trip.walking)"walking" else "driving").build()
        reading=read
        waiting=true
        if(read)TripVisit.arm(token,trip)
        try { startActivity(Intent(Intent.ACTION_VIEW,url).setPackage(AppRecipes.MAPS)) }
        catch(_:Exception){TripVisit.take(token);waiting=false;message=tr("تعذّر فتح خرائط Google. ممكن تدخل بيانات الطريق يدويًا.", "Couldn't open Google Maps. You can enter the route details yourself.")}
    }

    @Composable private fun Panel(){
        val vc=LocalVeeColors.current
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text(tr("الطريق ورسالة واتساب", "Route and WhatsApp message"),style=MaterialTheme.typography.headlineSmall,color=vc.text)
            Text(tr("من ", "From ")+trip.origin+tr(" إلى ", " to ")+trip.destination+" • "+trip.mode,color=vc.text)
            if(trip.needsStart){
                Text(tr("هتبدأ منين؟ اكتب مكان واضح من غير استخدام موقعك.", "Where do you start? Write a clear place. I don't use your location."),color=vc.text)
                OutlinedTextField(place,{place=it.take(80)},singleLine=true,label={Text(tr("نقطة البداية", "Starting point"))})
                val updated=trip.withStart(place)
                Button(enabled=updated!=null,onClick={updated?.let { trip=it };place=""}){Text(tr("كمّلي", "Continue"))}
                TextButton(onClick={finish()}){Text(tr("إلغاء", "Cancel"))}
                return@Column
            }
            val from=MapRoute.needsCity(trip.origin)
            if(from || MapRoute.needsCity(trip.destination)){
                Text(tr("محطة مصر في أنهي مدينة؟", "Which city's Misr station?"),color=vc.text)
                listOf("الإسكندرية","القاهرة").forEach { city ->
                    OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={
                        trip=if(from)trip.copy(origin="محطة مصر $city") else trip.copy(destination="محطة مصر $city")
                    }){Text(city)}
                }
                TextButton(onClick={finish()}){Text(tr("إلغاء", "Cancel"))}
                return@Column
            }
            OutlinedButton(onClick={
                trip=trip.copy(walking=!trip.walking)
                selected=null;manual="";choices=emptyList()
                message=tr("غيّرت الوسيلة. هات نتيجة جديدة للطريق.", "You changed the way of travel. Get a new route result.")
            }){ Text(if(trip.walking)tr("خليها بالعربية", "By car") else tr("خليها مشي", "Walking")) }
            Text(tr("هشارك البداية والوجهة مع خرائط Google. لو اخترت القراءة هراجع الطريق محليًا لمدة ٢٠ ثانية بعد فتح الخريطة وهرجع بالنتيجة. لو ما رجعتش، ارجع هنا.", "I'll share the start and destination with Google Maps. If you choose reading, I'll check the route on the phone for 20 seconds after the map opens and come back with the result. If I don't, come back here."),color=vc.muted)
            Button(onClick={showMap(true)}){Text(tr("افتحي واقري الطريق المرة دي", "Open and read the route this time"))}
            OutlinedButton(onClick={showMap(false)}){Text(tr("فتح من غير قراءة", "Open without reading"))}
            if(message.isNotEmpty())Text(message,color=vc.text)
            choices.forEach { option -> OutlinedButton(onClick={manual="";selected=option}){ Text(option.label) } }
            OutlinedTextField(manual,{manual=it.take(60);selected=null},singleLine=true,
                label={Text(tr("بديل يدوي • مثال ٨ كم ٢٥ دقيقة", "Manual entry • e.g. 8 km 25 min"))},modifier=Modifier.fillMaxWidth())
            val value=selected ?: TravelEstimate.parse(manual)
            if(value!=null){
                OutlinedTextField(recipient,{recipient=it.take(45)},singleLine=true,
                    label={Text(tr("اسم المستلم زي ما ظاهر في واتساب", "Recipient name as it shows in WhatsApp"))},modifier=Modifier.fillMaxWidth())
                val draft=trip.copy(recipient=recipient.trim()).draft(value)
                Text(tr("مسودة إلى ", "Draft to ")+recipient.trim()+"\n"+draft.body,color=vc.text)
                if(!TripDraft.valid(recipient,draft.body)){
                    Text(tr("راجع الاسم والنص قبل المتابعة", "Check the name and text before going on"),color=vc.text)
                    TextButton(onClick={finish()}){Text(tr("إلغاء", "Cancel"))}
                    return@Column
                }
                Text(tr("اختار المحادثة الصح وأكّد الاسم خلال دقيقة. مش هغيّر أي نص موجود.", "Pick the right chat and confirm the name within a minute. I won't change any existing text."),color=vc.muted)
                Button(onClick={
                    drafting=active && TripDraft.begin(this@TripActivity,recipient.trim(),draft.body)
                    if(!drafting)
                        message=tr("مش متاح أكتب في واتساب. راجع المسودة هنا.", "I can't write in WhatsApp. Check the draft here.")
                }){Text(tr("حطّي المسودة في واتساب من غير إرسال", "Put the draft in WhatsApp without sending"))}
                OutlinedButton(onClick={
                    if(active && TaskClock.unlocked(this@TripActivity) && Handoff.current==null &&
                        Domain.CHAT !in SkillClock.off(this@TripActivity)){
                        val result=handle(Decision.Prepare(draft))
                        if(Handoff.current!=null){
                            startActivity(Intent(this@TripActivity,Main::class.java))
                            finish()
                        }else message=result.text
                    }else message=tr("راجع تفعيل التواصل والطلب الحالي", "Check that messaging is on and the current request")
                }){ Text(tr("مراجعة المستلم والمسودة • من غير إرسال", "Review recipient and draft • no sending")) }
            }
            TextButton(onClick={finish()}){Text(tr("إلغاء", "Cancel"))}
        }
    }
}
