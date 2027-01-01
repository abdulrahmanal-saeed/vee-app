package app.vee

import android.app.*
import android.os.*
import android.content.*
import android.provider.Settings
import android.net.Uri
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class Source(val ar:String,val en:String,val permission:String="",val release:Int=43){
    GALLERY("الصور","Gallery","READ_MEDIA_IMAGES",44),
    SMS("قراءة الرسائل القصيرة","SMS","READ_SMS",48),
    CALLS("سجل المكالمات","Call log","READ_CALL_LOG",48),
    PEOPLE("جهات الاتصال","Contacts","READ_CONTACTS"),
    CALENDAR("قراءة التقويم","Calendar","READ_CALENDAR",44),
    GPS("الموقع الدقيق","Fine location","ACCESS_FINE_LOCATION",44),
    BACKGROUND("الموقع في الخلفية","Background location","ACCESS_BACKGROUND_LOCATION",44),
    LAN("الشبكة المحلية","Local network","ACCESS_LOCAL_NETWORK",47),
    WIFI("أجهزة واي فاي القريبة","Nearby Wi-Fi","NEARBY_WIFI_DEVICES",47),
    SCAN("البحث بالبلوتوث","Bluetooth scan","BLUETOOTH_SCAN",47),
    CONNECT("اتصال بلوتوث","Bluetooth connect","BLUETOOTH_CONNECT",47),
    MIC("الميكروفون","Microphone","RECORD_AUDIO"),
    CAMERA("الكاميرا","Camera","CAMERA",44),
    ACCESS("تسهيل الاستخدام","Accessibility"),
    ALERTS("قراءة الإشعارات","Notification listener"),
    OVERLAY("الظهور فوق التطبيقات","Overlay"),
    BATTERY("استثناء البطارية","Battery optimization exemption",release=45),
    USAGE("استخدام التطبيقات","Usage access",release=45),
    WRITE("تعديل إعدادات النظام","Modify system settings",release=46),
    DND("عدم الإزعاج","Do Not Disturb",release=46);

    fun runtime(api:Int):List<String> {
        val keys=when {
            this==GPS -> listOf("ACCESS_COARSE_LOCATION",permission)
            this==GALLERY && api<33 -> listOf("READ_EXTERNAL_STORAGE")
            this==GALLERY && api>=34 -> listOf(permission,"READ_MEDIA_VISUAL_USER_SELECTED")
            this==BACKGROUND && api<29 -> listOf("ACCESS_FINE_LOCATION")
            this==WIFI && api<33 || this==SCAN && api<31 -> listOf("ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION")
            this==CONNECT && api<31 -> listOf("BLUETOOTH")
            this==LAN && api<37 || permission.isEmpty() -> emptyList()
            else -> listOf(permission)
        }
        return keys.map { "android.permission."+it }
    }
}

fun Context.allowedSource(s:Source):Boolean=runCatching {
    val api=Build.VERSION.SDK_INT
    when(s){
        Source.ACCESS -> isChatAccessibilityEnabled(this)
        Source.ALERTS -> TaskClock.access(this)
        Source.OVERLAY -> Settings.canDrawOverlays(this)
        Source.BATTERY -> getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        Source.WRITE -> Settings.System.canWrite(this)
        Source.DND -> getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Source.USAGE -> getSystemService(AppOpsManager::class.java)
            .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,applicationInfo.uid,packageName)==AppOpsManager.MODE_ALLOWED
        else -> s.runtime(api).let { list ->
            list.isNotEmpty() && checkSelfPermission(if(s==Source.GALLERY)list.first() else list.last())==0
        }
    }
}.getOrDefault(false)

class AccessHub:ComponentActivity(){
    private var tick by mutableIntStateOf(0)
    private var hubActive by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private val ask=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        tick++
        notice=tr("راجعت النتيجة. تقدر تغيّر اختيارك من إعدادات التطبيق.","Access refreshed. You can change it in app settings.")
    }
    private fun manage(s:Source){
        if(!hubActive || !TaskClock.unlocked(this))return
        val api=Build.VERSION.SDK_INT
        val uri=Uri.parse("package:"+packageName)
        val settings=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)
        val link=when(s){
            Source.ACCESS -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            Source.ALERTS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            Source.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,uri)
            Source.BATTERY -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            Source.USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            Source.WRITE -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,uri)
            Source.DND -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            Source.BACKGROUND -> if(!allowedSource(Source.GPS)){
                notice=tr("راجع الموقع الدقيق الأول","Review precise location first");return
            }else if(api>=30)settings else null
            else -> null
        }
        runCatching {
            if(link!=null || allowedSource(s))startActivity(link ?: settings)
            else ask.launch(s.runtime(api).toTypedArray())
        }.onFailure { notice=tr("مش متاح على النظام ده","Unavailable on this device") }
    }
    override fun onPause(){hubActive=false;super.onPause()}
    override fun onResume(){super.onResume();tick++;hubActive=TaskClock.unlocked(this)}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { VeeTheme { if(hubActive){
            val vc=LocalVeeColors.current
            Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().padding(16.dp)){
                Text(tr("الصلاحيات والأدوات","Permissions and tools"),style=MaterialTheme.typography.headlineSmall,color=vc.text)
                Text(tr("اختار المصدر اللي محتاجه بس. السماح مش بيشغّل مهمة.","Choose only the sources you need. Granting access runs no task."),color=vc.muted)
                if(notice.isNotEmpty())Text(notice,color=vc.accent)
                val declared=remember(tick){
                    packageManager.getPackageInfo(packageName,android.content.pm.PackageManager.GET_PERMISSIONS)
                        .requestedPermissions.orEmpty()
                }
                LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    items(Source.entries,key={it.name}) { s ->
                        val active=remember(tick){
                            s.runtime(Build.VERSION.SDK_INT).all { it in declared }
                        }
                        val ok=remember(tick){allowedSource(s)}
                        val legacy=s==Source.LAN && Build.VERSION.SDK_INT<37
                        val partial=s==Source.GALLERY && Build.VERSION.SDK_INT>=34 &&
                            checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")==0
                        VeeCard {
                            Text(tr(s.ar,s.en),color=vc.text)
                            Text(when {
                                !active -> tr("غير مدعوم في البناء ده","Not declared in this build")
                                legacy -> tr("مفيش إذن منفصل على الإصدار ده","No separate permission on this OS")
                                ok -> tr("مسموح من النظام","Allowed by Android")
                                partial -> tr("صور مختارة بس","Selected photos only")
                                else -> tr("غير مفعّل","Not granted")
                            },color=vc.muted)
                            if(s==Source.SMS || s==Source.CALLS)Text(tr("النظام ممكن يمنع الإذن حسب طريقة التثبيت.","Android may restrict access depending on the installer."),color=vc.muted)
                            if(s==Source.BACKGROUND)Text(tr("يسمح بالموقع والتطبيق مقفول. مفيش تتبع تلقائي.","Allows location in the background. No automatic tracking."),color=vc.muted)
                            if(active && !legacy)TextButton(onClick={manage(s)}){ Text(tr("مراجعة الإذن","Review access")) }
                        }
                    }
                }
            }
        } } }
    }
}
