package app.vee

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.PixelFormat
import android.view.animation.PathInterpolator
import android.os.*
import android.provider.Settings
import android.view.*
import kotlin.math.*

val Context.prefs get() = getSharedPreferences("vee",Context.MODE_PRIVATE)
val themes=listOf(0xff614faf.toInt(),0xff08786f.toInt(),0xffa53d66.toInt(),0xff315bb0.toInt(),0xff9b531b.toInt(),
    0xff4a4e5c.toInt(),0xff8c86a8.toInt()) // + graphite and pearl from the vee-character rig
val Context.accent get()=prefs.getInt("accent",themes.first())

class Bubble:Service(){
    companion object { @Volatile var running:Bubble?=null; private set }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val d get()=resources.displayMetrics.density
    private val size by lazy { (56*d).roundToInt() }
    private lateinit var view:Orb
    private val p by lazy {
        WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply {
            gravity=Gravity.TOP or Gravity.LEFT
            softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title="VeeOrb"
        }
    }
    private var w=0
    private var h=0
    private var keyboard=0
    private var localIme=0
    private var systemIme=0
    private var visibleIme=0
    private val visibleFrame=android.graphics.Rect()
    fun keyboardHeight(px:Int){
        localIme=px
        avoidKeyboard()
    }
    private fun avoidKeyboard(){
        val next=maxOf(localIme,systemIme,visibleIme)
        if(next==keyboard) return
        keyboard=next
        if(!pressed && stage!=Stage.WAKE && stage!=Stage.PEEK) change(stage)
    }
    private var immersive=false
    private var charging=false
    private var screen=true
    private var right=true
    private var homeY=0f
    private var x=0f
    private var y=0f
    private var fromX=0f
    private var fromY=0f
    private var fromSleep=0f
    private var fromTab=0f
    private var fromScale=1f
    private var stage=Stage.ACTIVE
    private var since=0L
    private val presence=Presence()
    private var style=Style.HOME
    private var nextStyleCheck=0L
    private var lastTilt=0f
    private var dockY=0f
    private var fullyCharged=false
    private var motion=1f
    private var gazeTime=0L
    private var peekBack=Stage.TUCK
    private var pressed=false
    private var dragging=false
    private var tracker:VelocityTracker?=null
    private var manualTuck=false
    private var lastPeek=-20000L
    private var hold=false
    private var dragMinX=0f
    private var dragMaxX=0f
    /** Shake the phone to wake her from a nap, the tucked tab or charging (behaviours lab). */
    private val sensors by lazy { VeeMotion(this){ if(stage==Stage.TUCK || stage==Stage.SLEEPY || stage==Stage.CHARGE || stage==Stage.PEEK) wake() } }
    private fun now()=SystemClock.elapsedRealtime()
    private val maxX get()=max(0,w-size)
    private val maxY get()=max(0,h-size-keyboard)
    private fun anchor()=if(right) maxX.toFloat() else 0f
    private fun bounds(){
        val metrics=resources.displayMetrics
        w=metrics.widthPixels
        h=metrics.heightPixels
        if(Build.VERSION.SDK_INT>=30){
            val m=wm.currentWindowMetrics
            val inset=m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            w=m.bounds.width()-inset.left-inset.right
            h=m.bounds.height()-inset.top-inset.bottom
        }
    }
    private val events=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){
            when(intent.action){
                Intent.ACTION_SCREEN_OFF -> {
                    screen=false; view.removeCallbacks(tick);cancelPress(); sensors.stop()
                    if(stage==Stage.SUMMON) dropSummon()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screen=true
                    sensors.start(false)
                    if(stage==Stage.DRAG) reset() else schedule()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val full=intent.getIntExtra(BatteryManager.EXTRA_STATUS,0)==BatteryManager.BATTERY_STATUS_FULL
                    if(full && !fullyCharged && charging && !presence.engaged && !manualTuck && !immersive) peek(true)
                    fullyCharged=full
                }
                Intent.ACTION_POWER_CONNECTED,Intent.ACTION_POWER_DISCONNECTED -> {
                    val connected=intent.action==Intent.ACTION_POWER_CONNECTED
                    if(charging!=connected){
                        charging=connected
                        powerEvent(connected)
                    }
                }
            }
        }
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        Lang.load(this)
        if(intent?.action=="stop" || !Settings.canDrawOverlays(this) || !prefs.getBoolean("float",false)){
            prefs.edit().putBoolean("float",false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        val channel="bubble"
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel,"Vee",NotificationManager.IMPORTANCE_LOW))
        fun action(name:String)=PendingIntent.getService(this,1,Intent(this,Bubble::class.java).setAction(name),PendingIntent.FLAG_IMMUTABLE)
        startForeground(1,Notification.Builder(this,channel).setContentTitle(tr("Vee • الاختصار العائم", "Vee • floating shortcut"))
            .setContentIntent(action("wake")).setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,tr("إيقاف", "Stop"),action("stop")).build()).build())
        try {
            if(!::view.isInitialized) attach()
            if(view.tint!=accent){ view.tint=accent; reset() }
            if(intent?.action=="wake") wake()
        } catch(_:WindowManager.BadTokenException){disable()}
          catch(_:SecurityException){disable()}
        return START_NOT_STICKY
    }
    private fun attach(){
        bounds()
        right=prefs.getInt("x",maxX)>maxX/2
        homeY=prefs.getInt("y",h/3).coerceIn(0,maxY).toFloat()
        x=anchor()
        y=homeY
        p.x=x.toInt();p.y=y.toInt()
        view=Orb(this,size)
        view.setOnClickListener {
            if(PlanRunner.isActive()){
                PlanRunner.cancel("المستخدم وقف الخطة من الكرة")
                return@setOnClickListener
            }
            if(TapVoice.active!=null){TapVoice.active?.finish();return@setOnClickListener}
            if(WakeService.phase!=Turn.IDLE) WakeService.current?.end()
            else if(WakeService.current!=null && prefs.getBoolean("wakeOptIn",false)) WakeService.current?.begin()
            else if(!getSystemService(KeyguardManager::class.java).isDeviceLocked){
                wake()
                val target=if(Handoff.current!=null) Main::class.java else TapVoice::class.java
                // Only compare the package under this tap. Never read or persist its contents.
                val source=if(target==TapVoice::class.java)runCatching {
                    ChatAccess.current?.rootInActiveWindow?.packageName?.toString()
                }.getOrNull() else null
                startActivity(Intent(this,target).putExtra("dot",true).putExtra("underDot",source)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        view.setOnTouchListener { _,ev -> touch(ev) }
        view.setOnApplyWindowInsetsListener { _,insets ->
            if(Build.VERSION.SDK_INT>=30){
                val bars=insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
                val kb=(insets.getInsets(WindowInsets.Type.ime()).bottom-bars.bottom).coerceAtLeast(0)
                val full=!insets.isVisible(WindowInsets.Type.statusBars())
                systemIme=kb
                avoidKeyboard()
                if(full!=immersive){
                    immersive=full
                    if(!pressed){
                        if(stage!=Stage.WAKE && stage!=Stage.PEEK) change(rest())
                    }
                }
            }
            insets
        }
        view.viewTreeObserver.addOnGlobalLayoutListener {
            view.getWindowVisibleDisplayFrame(visibleFrame)
            val lost=h-visibleFrame.height()
            visibleIme=if(lost>90*d && visibleFrame.height()>0) lost else 0
            avoidKeyboard()
        }
        wm.addView(view,p)
        running=this
        val battery=registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        charging=(battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) ?: 0)!=0
        fullyCharged=battery?.getIntExtra(BatteryManager.EXTRA_STATUS,0)==BatteryManager.BATTERY_STATUS_FULL
        registerReceiver(events,IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED);addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF)
        })
        powerEvent(charging)
        sensors.start(false)
    }
    private fun powerEvent(connected:Boolean){
        if(!presence.power(connected,now(),pressed || stage==Stage.WAKE || stage==Stage.PEEK)) return
        if(connected) dockY=(maxY-26*d).coerceAtLeast(0f)
        if(!manualTuck) change(rest())
    }
    fun previewCharge(){
        if(pressed || presence.engaged) return
        manualTuck=false
        powerEvent(true)
    }
    private fun rest()=presence.resting(now(),manualTuck || (immersive && keyboard==0))
    private fun reset(){
        presence.interact(now())
        manualTuck=false
        change(rest())
    }
    fun refreshStyle(){
        style=currentStyle()
        motion=style.motion*prefs.getFloat("motion",1f)
        nextStyleCheck=now()+15000
    }
    fun engaged(active:Boolean){
        if(active && !Main.foreground && stage!=Stage.SUMMON) summon()
        if(!active && WakeService.phase!=Turn.IDLE) return
        if(active==presence.engaged) return
        presence.engage(active,now())
        if(!pressed && !manualTuck && stage!=Stage.WAKE) change(rest())
    }
    fun endSession(){
        engaged(false)
        if(stage==Stage.SUMMON){ manualTuck=true; collapse(Stage.TUCK); return }
        if(!pressed && view.isAttachedToWindow){
            manualTuck=true
            change(Stage.TUCK)
        }
    }
    fun wake(){
        if(!screen || pressed || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        presence.interact(now())
        manualTuck=false
        // Called from outside the app (tap on the dot, "Hey Vee", the notification): she grows to the middle.
        if(!Main.foreground && summon()) return
        change(Stage.WAKE)
    }

    // ---- Summoned Vee: grows from the dot to a big square in the middle of the screen, then shrinks back ----
    private var collapsing=false
    private var summonBox=Summon.Box(0,0,0)
    private var summonSince=0L
    private var quietSince=0L
    private var summonAnim:ValueAnimator?=null
    private var pendingLayout:ViewTreeObserver.OnPreDrawListener?=null
    private val growCurve=PathInterpolator(.2f,0f,0f,1f)
    private val shrinkCurve=PathInterpolator(.3f,0f,.8f,.15f)
    private fun summonActive()=WakeService.phase!=Turn.IDLE || TapVoice.active!=null

    /**
     * Move the window, then run [after] in the first frame that already has the new size, so the
     * texture transform and the window position change together and nothing jumps.
     */
    private fun relayout(left:Int,top:Int,width:Int,height:Int,touchable:Boolean,after:()->Unit){
        pendingLayout?.let { view.viewTreeObserver.removeOnPreDrawListener(it) }
        p.x=left;p.y=top;p.width=width;p.height=height
        p.flags=if(touchable) p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        var done=false
        val listener=object:ViewTreeObserver.OnPreDrawListener{
            override fun onPreDraw():Boolean {
                if(!done && view.width==width && view.height==height){
                    done=true
                    view.viewTreeObserver.removeOnPreDrawListener(this)
                    if(pendingLayout===this) pendingLayout=null
                    after()
                }
                return true
            }
        }
        pendingLayout=listener
        view.viewTreeObserver.addOnPreDrawListener(listener)
        try { wm.updateViewLayout(view,p) } catch(_:IllegalArgumentException){ return }
        view.invalidate()
        // Safety net if the system skips the frame (screen off, window hidden).
        view.postDelayed({
            if(!done){
                done=true
                view.viewTreeObserver.removeOnPreDrawListener(listener)
                if(pendingLayout===listener) pendingLayout=null
                after()
            }
        },250)
    }

    private fun animateSummon(grow:Boolean,step:(Float)->Unit,end:()->Unit){
        summonAnim?.cancel()
        val reduced=motion<.2f
        summonAnim=ValueAnimator.ofFloat(0f,1f).apply {
            duration=if(reduced) 0L else if(grow) 460L else 360L
            interpolator=if(grow) growCurve else shrinkCurve
            addUpdateListener { step(it.animatedValue as Float) }
            addListener(object:AnimatorListenerAdapter(){
                var cancelled=false
                override fun onAnimationCancel(animation:Animator){ cancelled=true }
                override fun onAnimationEnd(animation:Animator){
                    if(summonAnim===animation) summonAnim=null
                    if(!cancelled) end()
                }
            })
            start()
        }
    }

    /** Grow to the middle of the screen. Returns false when she can't be summoned right now. */
    fun summon():Boolean {
        if(!::view.isInitialized || !view.isAttachedToWindow || !screen || pressed) return false
        if(getSystemService(KeyguardManager::class.java).isKeyguardLocked) return false
        presence.interact(now())
        manualTuck=false
        quietSince=0L
        summonSince=now()
        if(stage==Stage.SUMMON) return true
        view.removeCallbacks(tick)
        bounds()
        val box=Summon.box(w,h,keyboard,size)
        summonBox=box
        val dotX=p.x.toFloat()
        val dotY=p.y.toFloat()
        val fromScale=size.toFloat()/box.size
        stage=Stage.SUMMON
        since=now()
        view.closed=0f;view.tab=0f;view.compact=1f;view.tilt=0f;view.wink=0f;view.pulse=0f;view.spark=0f
        view.shift=0f;view.shiftY=0f
        view.contentDescription="إيقاف Vee"
        view.grow(box.size)
        // Full-screen, pass-through window only while she grows, so she is never clipped.
        relayout(0,0,w,h,false){
            view.summonFrame(fromScale,dotX,dotY)
            animateSummon(true,{ f ->
                view.summonFrame(Summon.mix(fromScale,1f,f),Summon.mix(dotX,box.left.toFloat(),f),Summon.mix(dotY,box.top.toFloat(),f))
            }){
                // Settle into the centred square only: the rest of the screen stays usable.
                relayout(box.left,box.top,box.size,box.size,true){ view.summonFrame(1f,0f,0f) }
                schedule()
            }
        }
        schedule()
        return true
    }

    /** Shrink back to the dot's resting place, then continue as [next]. */
    private fun collapse(next:Stage){
        if(stage!=Stage.SUMMON || collapsing) return
        collapsing=true
        view.removeCallbacks(tick)
        summonAnim?.cancel()
        val box=summonBox
        val sign=if(right) 1 else -1
        val restX=(if(next==Stage.TUCK) anchor() else anchor()-sign*9*d).coerceIn(0f,maxX.toFloat())
        val restY=(if(presence.docked) dockY else homeY).coerceIn(0f,maxY.toFloat())
        val toScale=size.toFloat()/box.size
        relayout(0,0,w,h,false){
            view.summonFrame(1f,box.left.toFloat(),box.top.toFloat())
            animateSummon(false,{ f ->
                view.summonFrame(Summon.mix(1f,toScale,f),Summon.mix(box.left.toFloat(),restX,f),Summon.mix(box.top.toFloat(),restY,f))
            }){
                x=restX;y=restY
                relayout(restX.roundToInt(),restY.roundToInt(),size,size,true){
                    view.summonFrame(toScale,0f,0f)
                    view.post {
                        view.shrinkBack()
                        stage=Stage.ACTIVE
                        change(next)
                        collapsing=false
                    }
                }
            }
        }
    }

    /** Rotation or screen off while big: back to the dot at once, without animation. */
    private fun dropSummon(){
        if(stage!=Stage.SUMMON) return
        summonAnim?.cancel();summonAnim=null
        pendingLayout?.let { view.viewTreeObserver.removeOnPreDrawListener(it) };pendingLayout=null
        collapsing=true
        view.shrinkBack()
        x=anchor();y=homeY.coerceIn(0f,maxY.toFloat())
        p.x=x.roundToInt();p.y=y.roundToInt();p.width=size;p.height=size
        p.flags=p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        runCatching { wm.updateViewLayout(view,p) }
        stage=Stage.ACTIVE
        change(rest())
        collapsing=false
    }

    /** Big-Vee frame: blink, gaze, the listening and speaking face. No movement, no window updates. */
    private fun bigFrame(time:Long){
        if(collapsing || summonAnim!=null){ nextTick(time,100L); return }
        if(summonActive()) quietSince=0L else if(quietSince==0L) quietSince=time
        if(Summon.shouldRelease(summonActive(),time,summonSince,quietSince)){ collapse(rest()); return }
        val age=time-presence.lastInteraction
        view.closed=(1f-abs((age%4750L)-3300L)/145f).coerceAtLeast(0f)
        if(time-gazeTime>650){view.gazeX*=.8f;view.gazeY*=.8f}
        view.invalidate()
        // 20 fps while she listens or talks, 10 fps otherwise.
        nextTick(time,if(WakeService.phase!=Turn.IDLE) 50L else 100L)
    }
    fun peek(preview:Boolean=false){
        if(!screen || pressed || stage==Stage.WAKE || stage==Stage.PEEK || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        if(presence.engaged || (!preview && (now()-lastPeek<15000 || immersive || manualTuck || currentStyle()==Style.FOCUS))) return
        lastPeek=now()
        peekBack=stage
        change(Stage.PEEK)
    }
    fun look(px:Float,py:Float){
        if(stage!=Stage.ACTIVE && stage!=Stage.WAKE && stage!=Stage.DRAG && stage!=Stage.CHARGE && stage!=Stage.SUMMON) return
        val loc=IntArray(2)
        view.getLocationOnScreen(loc)
        val box=if(stage==Stage.SUMMON && !collapsing && summonAnim==null) summonBox.size else size
        view.gazeX=((px-loc[0]-box/2)/box).coerceIn(-1f,1f)
        view.gazeY=((py-loc[1]-box/2)/box).coerceIn(-1f,1f)
        gazeTime=now()
        view.invalidate()
    }
    private fun change(next:Stage){
        // While she is summoned only the collapse may move her; keyboard, power and style changes wait.
        if(stage==Stage.SUMMON && !collapsing) return
        lastTilt=view.tilt
        fromX=x;fromY=y
        fromSleep=view.closed;fromTab=view.tab;fromScale=view.compact
        stage=next
        since=now()
        view.contentDescription=if(next==Stage.TUCK) "إيقاظ Vee" else "فتح Vee"
        android.util.Log.d("VeeMotion","$stage side="+(if(right) "R" else "L")+" ime=$keyboard")
        schedule()
    }
    private fun schedule(){
        MotionSample.bubble.pause()
        view.removeCallbacks(tick)
        if(screen) view.postOnAnimation(tick)
    }
    private val tick=Runnable { frame() }
    private fun nextTick(start:Long,period:Long){
        if(!screen || !view.isAttachedToWindow || pressed)return
        val end=now()
        MotionSample.bubble.schedule(start,end,period)
        val delay=BubblePace.delay(period,end-start,view.display?.refreshRate ?: 60f)
        if(delay==0L)view.postOnAnimation(tick) else view.postOnAnimationDelayed(tick,delay)
    }
    private fun frame(){
        if(!screen || !view.isAttachedToWindow || pressed) return
        val time=now()
        MotionSample.bubble.arrive(time)
        if(time>=nextStyleCheck) refreshStyle()
        if(stage==Stage.SUMMON){ bigFrame(time); return }
        val age=time-presence.lastInteraction
        val elapsed=time-since
        when(stage){
            Stage.ACTIVE,Stage.SLEEPY,Stage.CHARGE -> {
                val next=rest()
                if(stage!=next){change(next);return}
            }
            Stage.WAKE -> if(elapsed>=2400){change(rest());return}
            Stage.PEEK -> if(elapsed>=3100){change(if(peekBack==Stage.TUCK) Stage.TUCK else rest());return}
            else -> Unit
        }
        val t=elapsed/1000f
        val u=(elapsed/when(stage){Stage.WAKE->650f;Stage.CHARGE->1050f;Stage.TUCK->520f;else->450f}).coerceIn(0f,1f)
        val a=u*u*(3-2*u)
        val sign=if(right) 1 else -1
        val nap=stage==Stage.SLEEPY
        val tuck=stage==Stage.TUCK
        val drift=if(stage==Stage.ACTIVE) 9f+motion*6f*sin(.83f*t) else 5f
        var tx=anchor()-sign*d*drift
        var ty=(if(presence.docked) dockY else homeY).coerceIn(0f,maxY.toFloat())
        if(keyboard>0) ty=min(ty,maxY-8*d)
        when(stage){
            Stage.ACTIVE -> ty+=motion*d*5*sin(1.17f*t)
            Stage.SLEEPY,Stage.CHARGE -> {
                if(presence.docked){
                    // Leave the centre free for the microphone and the navigation gesture.
                    tx=anchor()-sign*d*(if(keyboard>0) 4 else 24)
                    ty=(maxY-26*d).coerceAtLeast(0f)
                    dockY=ty
                }
                ty+=motion*d*(if(nap) 2 else 3)*sin(.79f*t)
                if(!nap && t<2.3f) ty-=motion*d*11*abs(sin(t*5f))*(1-t/2.3f)
            }
            Stage.TUCK -> {tx=anchor()+sign*size;ty=fromY.coerceIn(0f,maxY.toFloat())}
            Stage.PEEK -> tx=anchor()+sign*size*.49f
            Stage.WAKE -> {tx=maxX*.5f;ty=maxY*.41f}
            else -> Unit
        }
        x=fromX+(tx-fromX)*a
        y=fromY+(ty-fromY)*a
        if(stage==Stage.WAKE) y-=4*a*(1-a)*min(66*d,min(fromY,ty)*.65f)
        view.tab=fromTab+((if(tuck) 1f else 0f)-fromTab)*a
        val blink=if(stage==Stage.ACTIVE || stage==Stage.CHARGE)
            (1f-abs((age%4750L)-3300L)/145f).coerceAtLeast(0f) else 0f
        view.closed=fromSleep+((if(nap || tuck) 1f else blink)-fromSleep)*a
        view.spark=if(stage==Stage.CHARGE) ((4200-age)/800f).coerceIn(0f,1f)*a else 0f
        val scale=if(keyboard>0) .73f else if(nap) .91f+.018f*sin(.95f*t) else 1f
        view.compact=fromScale+(scale-fromScale)*a
        val desiredTilt=when(stage){
            Stage.WAKE -> sign*13f*sin(((t-.4f)/1.8f).coerceIn(0f,1f)*PI.toFloat())
            Stage.SLEEPY -> sign*8f
            Stage.CHARGE -> sign*9f*sin(t*5f)*(1-t/3f).coerceAtLeast(0f)
            else -> 0f
        }
        view.tilt=lastTilt+(desiredTilt*motion-lastTilt)*a
        view.wink=when(stage){
            Stage.WAKE -> (1f-abs(t-1.44f)*5f).coerceAtLeast(0f)
            Stage.CHARGE -> (1f-abs(age/1000f-1.85f)*4f).coerceAtLeast(0f)
            else -> 0f
        }
        view.pulse=if(stage==Stage.PEEK) (.55f+.45f*sin(8*t))*a else when(WakeService.phase){
            Turn.LISTEN,Turn.FOLLOW,Turn.WAIT -> .5f+.4f*sin(t*5)
            else -> 0f
        }
        if(time-gazeTime>650){view.gazeX*=.8f;view.gazeY*=.8f}
        // Float inside the existing window. Move the window only for drags and transitions.
        if(u>=1f && (stage==Stage.ACTIVE || nap)){
            val baseX=anchor()-sign*d*(if(nap && presence.docked){if(keyboard>0)4f else 24f}else if(nap)5f else 9f)
            val baseY=(if(presence.docked)dockY else homeY).coerceIn(0f,maxY.toFloat())
            place(baseX,if(keyboard>0)min(baseY,maxY-8*d) else baseY)
        }else place()
        if(tuck && u>=1f) return
        nextTick(time,if(u<1f || stage==Stage.WAKE) 33L else if(nap) 100L else if(WakeService.phase==Turn.IDLE) 66L else 50L)
    }
    private var lastShift=Float.NaN
    private var lastShiftY=Float.NaN
    private var lastVisualSig=0
    private var lastPoseAt=0L
    private fun place(windowX:Float=x,windowY:Float=y){
        val left=windowX.roundToInt().coerceIn(0,maxX)
        val top=windowY.roundToInt().coerceIn(0,maxY)
        val width=if(view.tab>=1f) (19*d).roundToInt() else if(stage==Stage.PEEK && abs(x-anchor())>=size*.48f) size/2 else size
        val xx=if(right && width<size) w-width else left
        val nextShift=x-xx
        val nextShiftY=(y-windowY).coerceIn(-8*d,8*d)
        view.onRight=right
        view.shift=nextShift
        view.shiftY=nextShiftY
        val edgeSnap=(xx==0 || xx==maxX) && p.x!=xx
        val ySnap=(top==0 || top==maxY) && p.y!=top
        val moved=abs(p.x-xx)>1 || abs(p.y-top)>1 || p.width!=width || p.height!=size || edgeSnap || ySnap
        if(moved){
            p.x=xx;p.y=top;p.width=width;p.height=size
            wm.updateViewLayout(view,p)
        }
        var sig=if(right)1 else 0
        sig=31*sig+(view.closed*100).roundToInt()
        sig=31*sig+(view.tab*100).roundToInt()
        sig=31*sig+(view.compact*100).roundToInt()
        sig=31*sig+(view.tilt*10).roundToInt()
        sig=31*sig+(view.wink*100).roundToInt()
        sig=31*sig+(view.pulse*100).roundToInt()
        sig=31*sig+(view.spark*100).roundToInt()
        sig=31*sig+(view.gazeX*50).roundToInt()
        sig=31*sig+(view.gazeY*50).roundToInt()
        val shifted=!lastShift.isFinite() || abs(nextShift-lastShift)>0.25f || abs(nextShiftY-lastShiftY)>0.25f
        if(moved || shifted || sig!=lastVisualSig){
            val time=now()
            val redraw=sig!=lastVisualSig || WakeService.phase!=Turn.IDLE ||
                time-lastPoseAt>=180L || stage==Stage.WAKE
            lastShift=nextShift;lastShiftY=nextShiftY;lastVisualSig=sig
            if(redraw){lastPoseAt=time;view.invalidate()}else view.translateOnly()
        }
    }
    private var startX=0f
    private var startY=0f
    private var oldX=0f
    private var oldY=0f
    private val slop by lazy {ViewConfiguration.get(this).scaledTouchSlop}
    private val longPress=Runnable {
        if(pressed && !dragging){
            hold=true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    private var dragPending=false
    private val dragFrame=Runnable{
        dragPending=false
        if(pressed && dragging && screen && view.isAttachedToWindow && stage==Stage.DRAG)place()
    }
    private fun cancelPress(){
        if(dragPending){view.removeCallbacks(dragFrame);dragPending=false}
        pressed=false;dragging=false;hold=false
        view.removeCallbacks(longPress)
        tracker?.recycle();tracker=null
    }
    private fun touch(e:MotionEvent):Boolean {
        if(stage==Stage.SUMMON){
            // Big Vee: a tap stops the turn or closes the mic sheet. No dragging, no tuck.
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN -> look(e.rawX,e.rawY)
                MotionEvent.ACTION_UP -> if(!collapsing && summonAnim==null) view.performClick()
            }
            return true
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN){
            cancelPress()
            pressed=true
            startX=e.rawX;startY=e.rawY
            oldX=x.coerceIn(0f,maxX.toFloat());oldY=y
            dragMinX=oldX;dragMaxX=oldX
            tracker=VelocityTracker.obtain()
            view.postDelayed(longPress,550)
            look(e.rawX,e.rawY)
        }
        val raw=MotionEvent.obtain(e)
        raw.offsetLocation(e.rawX-e.x,e.rawY-e.y)
        tracker?.addMovement(raw);raw.recycle()
        when(e.actionMasked){
            MotionEvent.ACTION_MOVE -> {
                val dx=e.rawX-startX;val dy=e.rawY-startY
                if(!dragging && hypot(dx,dy)>slop){
                    dragging=true;hold=false
                    stage=Stage.DRAG
                    view.closed=0f;view.tab=0f;view.compact=1f;view.tilt=0f;view.wink=0f;view.pulse=0f;view.spark=0f
                }
                if(dragging){
                    x=(oldX+dx).coerceIn(0f,maxX.toFloat())
                    y=(oldY+dy).coerceIn(0f,maxY.toFloat())
                    dragMinX=min(dragMinX,x);dragMaxX=max(dragMaxX,x)
                    look(e.rawX,e.rawY)
                    if(!dragPending){dragPending=true;view.postOnAnimation(dragFrame)}
                }
            }
            MotionEvent.ACTION_UP -> {
                if(dragPending){
                    view.removeCallbacks(dragFrame)
                    dragPending=false
                    if(dragging && view.isAttachedToWindow)place()
                }
                pressed=false
                if(dragging){
                    tracker?.computeCurrentVelocity(1000)
                    val vx=tracker?.xVelocity ?: 0f
                    val vy=tracker?.yVelocity ?: 0f
                    right=x>=maxX/2f
                    homeY=y
                    prefs.edit().putInt("x",anchor().toInt()).putInt("y",y.toInt()).apply()
                    if((dragMaxX-dragMinX)>.6f*w && abs(vx)>720*d){
                        // flung from one side of the screen to the other: she gets dizzy, then settles back
                        reset();view.play("Dizzy")
                    } else if(abs(vx)>720*d && abs(vx)>abs(vy) && (vx>0)==right){
                        manualTuck=true;change(Stage.TUCK)
                    } else {
                        reset()
                    }
                } else if(hold && stage!=Stage.TUCK){WakeService.current?.end();manualTuck=true;change(Stage.TUCK)}
                else view.performClick()
                cancelPress()
            }
            MotionEvent.ACTION_CANCEL -> {cancelPress();reset()}
        }
        return true
    }
    private fun disable(){ prefs.edit().putBoolean("float",false).apply();stopSelf() }
    override fun onConfigurationChanged(config:Configuration){
        super.onConfigurationChanged(config)
        if(running!=this) return
        bounds()
        if(stage==Stage.SUMMON){ dropSummon(); return }
        change(rest())
    }
    override fun onDestroy(){
        MotionSample.bubble.pause()
        if(running===this){
            running=null
            summonAnim?.cancel()
            cancelPress()
            view.removeCallbacks(tick)
            unregisterReceiver(events)
            sensors.stop()
            wm.removeViewImmediate(view)
        }
        stopService(Intent(this,WakeService::class.java))
        super.onDestroy()
    }
}

