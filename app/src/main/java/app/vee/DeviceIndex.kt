package app.vee

import android.content.*
import android.content.res.Configuration
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Process-only catalogue. Never write launcher labels or package inventories to disk. */
object DeviceIndex {
    val session = AppSession()
    private val worker = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger()
    private var registered = false
    val apps = mutableStateOf<List<Installed>?>(null)
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context:Context, intent:Intent) {
            session.clear()
            IntentKnowledge.cancel()
            IntentKnowledge.forgetVisit()
            ClockContext.live.clear()
            ScreenVisit.cancel()
            TripVisit.clear()
            TripDraft.cancel()
            if(intent.action==Intent.ACTION_SCREEN_OFF && PlanRunner.isActive())PlanRunner.cancel("الشاشة اتقفلت")
            if (intent.action!=Intent.ACTION_SCREEN_OFF) refresh(context)
        }
    }

    @Synchronized fun start(context:Context) {
        if (registered) return
        val app = context.applicationContext
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        for (filter in listOf(packages, IntentFilter(Intent.ACTION_LOCALE_CHANGED),IntentFilter(Intent.ACTION_SCREEN_OFF))) {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(changes,filter,Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(changes,filter)
        }
        registered = true
        refresh(app)
    }

    private fun refresh(context: Context) {
        val id = generation.incrementAndGet()
        val app = context.applicationContext
        apps.value = null
        worker.execute {
            if (generation.get()!=id) return@execute
            val base = scan(app)
            if (generation.get()!=id) return@execute
            apps.value = base
            val localized = base.map { item ->
                if (generation.get()!=id) return@execute
                val labels = runCatching {
                    val pkg = app.createPackageContext(item.pkg,0)
                    val label = pkg.applicationInfo.labelRes
                    if (label==0) emptySet() else listOf("ar","en").mapNotNull { lang ->
                        val config = Configuration().apply { setLocale(Locale.forLanguageTag(lang)) }
                        runCatching { pkg.createConfigurationContext(config).getString(label) }.getOrNull()
                    }.toSet() - item.label
                }.getOrDefault(emptySet())
                item.copy(otherLabels=labels).also { it.keys }
            }
            if (generation.get()==id) apps.value = localized
        }
    }

    private fun scan(context:Context): List<Installed> {
        val pm=context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .filter { it.activityInfo.exported && it.activityInfo.packageName!=context.packageName }
            .map { Installed(it.loadLabel(pm).toString(),it.activityInfo.packageName,category=it.activityInfo.applicationInfo.category) }
            .distinctBy { it.pkg }.sortedBy { it.label }
    }

    fun list(context:Context):List<Installed> {
        start(context)
        return apps.value ?: scan(context)
    }
}
