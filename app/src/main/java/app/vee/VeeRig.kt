package app.vee

import kotlin.math.*

/*
 * Vee's motion rig, ported from "Claude Duet/rig/vee-rig.js" in the vee-character repo so the app and the
 * live pages move her the same way. Rig units: shell centre (500,500), shell radius 300; +y is down.
 * VeeArt draws her from these poses with Android's Canvas, the same layers as the rig's render().
 * No Android types here, so the timings and poses are covered by plain JUnit tests.
 */

object VeeColor {
    const val ACCENT=0xFF614FAF.toInt()
    const val SCREEN=0xFF201E36.toInt()
    const val EYE=0xFFE6E4FF.toInt()
    const val CHARGE=0xFF166D55.toInt()
    const val WHITE=0xFFFFFFFF.toInt()
    const val BLACK=0xFF000000.toInt()
    /** Shell colours from the rig (the app's own palette also works: any colour can be the accent). */
    val THEMES=listOf("لافندر" to 0xFF614FAF.toInt(),"نعناعي" to 0xFF08786F.toInt(),"وردي" to 0xFFA53D66.toInt(),
        "أزرق" to 0xFF315BB0.toInt(),"نحاسي" to 0xFF9B531B.toInt(),"جرافيت" to 0xFF4A4E5C.toInt(),"لؤلؤي" to 0xFF8C86A8.toInt())
    /** Same as the rig's mix(): straight sRGB blend, rounded. */
    fun mix(a:Int,b:Int,t:Float):Int {
        fun ch(c:Int,s:Int)=(c shr s) and 0xff
        fun m(s:Int)=(ch(a,s)+(ch(b,s)-ch(a,s))*t).roundToInt().coerceIn(0,255)
        return (0xff shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
}

internal fun clamp(v:Float,a:Float,b:Float)=max(a,min(b,v))
internal fun ease(t:Float)=if(t<0) 0f else if(t>1) 1f else t*t*(3-2*t)
/** 0 outside [a,b], rises to 1 in the middle, smooth both ends. */
internal fun bump(t:Float,a:Float,b:Float):Float { if(t<=a || t>=b) return 0f; return sin(PI.toFloat()*(t-a)/(b-a)) }
/** 0 before a, 1 after b, smooth in between. */
internal fun ramp(t:Float,a:Float,b:Float)=ease((t-a)/(b-a))
/** Eye openness with a blink centred at c (duration d). */
internal fun blink(t:Float,c:Float,d:Float=.06f):Float { val x=abs(t-c)/(d/2); return if(x>=1) 1f else .08f+.92f*x*x }
private const val TAU=(PI*2).toFloat()
private val PIf=PI.toFloat()

/** Particles and on-screen effects; null means off, like the rig's missing keys. */
class VeeFx {
    var zzz:Float?=null; var hearts:Float?=null; var sparkle:Float?=null; var waves:Float?=null; var wavesPhase=0f
    var check:Float?=null; var notes:Float?=null; var dizzy:Float?=null; var dizzyAmt:Float?=null; var question:Float?=null
    var battery:Float?=null; var batteryColor:Int?=null; var batteryPulse=0f; var dots:Float?=null; var scan:Float?=null; var blush:Float?=null
    var rain=0f; var sun=0f
    var weather:String?=null
    val particles get()=zzz!=null || hearts!=null || (sparkle?:0f)>0f || (waves?:0f)>0f || (check?:0f)>0f || notes!=null || dizzy!=null ||
        (question?:0f)>0f || weather=="rain" || weather=="sun"
}

/** One frame of Vee. Defaults match the rig's defaultPose(). */
class VeePose {
    var x=0f; var y=0f; var tilt=0f; var sx=1f; var sy=1f
    var lookX=0f; var lookY=0f
    var eye="oval"; var eyeR:String?=null
    var openL=1f; var openR=1f; var eyeScale=1f; var eyeGap=1f
    var lid=0f; var lidR:Float?=null
    var eyeX=0f; var eyeY=0f
    var mouth="smile"; var mouthOpen=0f; var mouthW=1f
    var glow=1f
    var ringPhase=0f; var ringGlow=1f; var ringColor:Int?=null; var ringTilt=0f; var ringComet=true; var ringScale=1f
    var spin:Float?=null; var eyeSpin=0f; var beat=0f; var screenDim=0f
    /** sun | rain | cloud | night, or null */
    var weather:String?=null
    var acc:List<String> = emptyList()
    val fx=VeeFx()
}

class VeeExpression(val id:String,val title:String,val apply:VeePose.()->Unit)
class VeeGesture(val id:String,val title:String,val role:String,val at:VeePose.(Float)->Unit)

object VeeRig {
    /** Gestures last 3 seconds (30 frames x 100ms in the GIF spec). */
    const val GESTURE_MS=3000L

    val EXPRESSIONS=listOf(
        VeeExpression("Idle","هادية"){},
        VeeExpression("Happy","مبسوطة"){ eye="happy";mouth="grin" },
        VeeExpression("Wink","غمزة"){ eyeR="closed";mouth="grin";tilt=-6f },
        VeeExpression("Curious","فضولية"){ tilt=10f;lookX=.35f;lid=0f;lidR=-.35f;mouth="small" },
        VeeExpression("Worried","قلقانة"){ lid=.45f;mouth="wavy";lookY=.15f },
        VeeExpression("Surprised","متفاجئة"){ eye="wide";mouth="o";sy=1.04f;sx=.97f;y=-10f },
        VeeExpression("Focus","تركيز"){ eye="line";mouth="flat";ringGlow=.5f;screenDim=.15f;acc=listOf("glasses") },
        VeeExpression("Love","امتنان"){ eye="heart";mouth="grin";fx.blush=1f },
        VeeExpression("StarStruck","منبهرة"){ eye="star";mouth="open";mouthOpen=.6f },
        VeeExpression("Sleepy","نعسانة"){ eye="closed";mouth="small";screenDim=.4f;ringGlow=.5f;acc=listOf("nightcap");fx.zzz=.2f },
        VeeExpression("Charging","بتشحن"){ eye="closed";fx.battery=.7f;ringColor=0xFF7CF5C8.toInt() },
        VeeExpression("Listening","بتسمع"){ lookX=.3f;tilt=6f;mouth="small";fx.waves=1f;fx.wavesPhase=.2f })

    private fun VeePose.breathe(t:Float){ y=sin(t*TAU)*6; sy=1+sin(t*TAU)*.008f }

    val GESTURES=listOf(
        VeeGesture("Charging","الشحن","لما الموبايل يتوصل بالشاحن"){ t ->
            breathe(t); eye="closed"; ringColor=0xFF7CF5C8.toInt(); ringGlow=1.15f; ringPhase=t
            fx.battery=.2f+.8f*ramp(t,.05f,.85f); fx.batteryPulse=t*3; screenDim=.05f },
        VeeGesture("Summoned","النداء","لما تقول Hey Vee أو تدوس عليها"){ t ->
            val wake=ramp(t,.22f,.32f); val back=ramp(t,.86f,1f); val jump=bump(t,.26f,.46f)
            val squash=bump(t,.2f,.28f); val turn=bump(t,.34f,.86f); val drowsy=(1-wake)+back
            y=12*drowsy-46*jump+6*sin(t*6.283f); sx=1+.05f*squash-.03f*jump; sy=1-.06f*squash+.04f*jump
            lookY=.32f*drowsy-.1f*jump; lookX=.45f*turn; tilt=7*turn
            val o=if(drowsy>.5f) .42f else 1.08f*blink(t,.62f); openL=o; openR=o
            eye=if(t>.27f && t<.38f) "wide" else "oval"; lid=.25f*drowsy
            mouth=if(t<.27f || t>.9f) "small" else if(t<.4f) "o" else "grin"
            fx.waves=min(1f,bump(t,.08f,.42f)*1.4f); fx.wavesPhase=t*3
            fx.sparkle=if(bump(t,.3f,.6f)>0) (t-.3f)/.3f else 0f
            ringPhase=t*1.5f; ringGlow=.7f+.5f*wake*(1-back) },
        VeeGesture("Nod","الموافقة","تمام / اتنفذ"){ t ->
            breathe(t); val n=bump(t,.08f,.3f)+bump(t,.32f,.54f)
            lookY=.55f*n; y=14*n+sin(t*6.283f)*4; tilt=0f
            eye=if(t>.06f && t<.92f) "happy" else "oval"; mouth="grin"
            fx.check=if(t>.55f && t<.95f) (t-.55f)/.4f else 0f; ringPhase=t },
        VeeGesture("Shake","الاعتذار","مقدرتش أنفذ / مش متاح دلوقتي"){ t ->
            breathe(t); val sh=sin(ramp(t,.1f,.62f)*PIf*4)*bump(t,.08f,.66f)
            val sad=ramp(t,.05f,.15f)*(1-ramp(t,.8f,.95f))
            lookX=.6f*sh; tilt=-5*sh; lid=.45f*sad; lookY=.12f*sad
            mouth=if(sad>.5f) (if(t<.68f) "wavy" else "flat") else "smile"; eyeScale=1-.08f*sad
            ringPhase=t; ringGlow=1-.3f*sad },
        VeeGesture("Searching","البحث","بتدوّر في الملفات أو النت"){ t ->
            breathe(t)
            lookX=-.5f*bump(t,.06f,.3f)+.55f*bump(t,.3f,.55f)+.3f*bump(t,.55f,.78f); lookY=-.35f*bump(t,.55f,.78f)
            val found=bump(t,.8f,.98f)
            eyeScale=.9f+.2f*found; eye=if(found>.3f) "wide" else "oval"; mouth=if(found>.3f) "grin" else "small"
            openL=blink(t,.29f); openR=blink(t,.29f)
            fx.scan=if(t<.78f) (t*2.56f)%1f else null; fx.sparkle=if(found>0) (t-.8f)/.18f else 0f
            ringPhase=t*3; ringGlow=1.1f; acc=listOf("glasses") },
        VeeGesture("Thanks","الامتنان","لما تقول شكرًا أو تمدحها"){ t ->
            breathe(t); val inH=t>.2f && t<.86f; val pop=bump(t,.14f,.26f)+bump(t,.8f,.92f)
            val k=if(inH) 1+.25f*bump(t,.2f,.32f) else 1f
            eye=if(inH) "heart" else "oval"; eyeScale=(1-.85f*pop)*k; mouth="grin"
            tilt=if(inH) 7*sin(ramp(t,.2f,.86f)*PIf*4) else 0f
            fx.hearts=if(inH) (t-.2f)/.66f*1.3f else null; fx.blush=if(inH) ramp(t,.2f,.3f) else 0f; ringPhase=t },
        VeeGesture("WakeUp","الصحيان","أول ما الموبايل يتفتح الصبح"){ t ->
            val stretch=bump(t,.18f,.5f); val awake=ramp(t,.5f,.6f)*(1-ramp(t,.92f,1f)); val yawn=bump(t,.2f,.48f)
            y=10*(1-awake)-26*stretch; sy=1+.08f*stretch-.04f*bump(t,.48f,.56f); sx=1-.04f*stretch+.04f*bump(t,.48f,.56f)
            eye=if(awake>.5f) "oval" else "closed"
            val o=if(awake>.5f) min(1f,.35f+awake)*blink(t,.66f) else 1f; openL=o; openR=o
            mouth=if(yawn>.15f) "open" else if(awake>.5f) "grin" else "small"; mouthOpen=1.3f*yawn
            screenDim=.4f*(1-awake); ringGlow=.5f+.6f*awake; ringPhase=t*.8f
            lookY=-.25f*stretch; tilt=4*sin(t*TAU)*awake
            fx.sparkle=if(t>.62f && t<.86f) (t-.62f)/.24f else 0f; fx.zzz=if(awake<.3f && t<.2f) t*3 else null },
        VeeGesture("Dizzy","الدوخة","لما تحدفها من طرف لطرف أو تهز الموبايل جامد"){ t ->
            val env=if(bump(t,.02f,.86f)>0) min(1f,bump(t,.02f,.86f)*1.6f) else 0f
            val a=t*PIf*6; val dz=t>.06f && t<.8f
            x=22*cos(a)*env; y=10*sin(a)*env; tilt=13*sin(a)*env; lookX=.25f*sin(a)*env
            eye=if(dz) "spiral" else "oval"; eyeSpin=t*1080; mouth=if(dz) "wavy" else "smile"
            openL=blink(t,.9f); openR=blink(t,.9f); ringTilt=10*sin(a*.5f)*env; ringPhase=t*2
            fx.dizzy=if(dz) t else null; fx.dizzyAmt=min(1f,env*1.4f) },
        VeeGesture("Giggle","الضحك","نكتة أو رد ظريف"){ t ->
            val env=if(bump(t,.05f,.9f)>0) min(1f,bump(t,.05f,.9f)*1.5f) else 0f
            val hop=abs(sin(t*PIf*8))*env
            y=-16*hop; sy=1-.03f*(1-hop)*env; sx=1+.03f*(1-hop)*env; tilt=6*sin(t*PIf*4)*env
            eye=if(env>.2f) "happy" else "oval"; mouth="grin"; mouthOpen=.5f*hop; ringPhase=t*1.5f; fx.blush=.6f*env },
        VeeGesture("Peek","البصبصة","إشعار جديد وصل"){ t ->
            breathe(t); val lean=if(bump(t,.06f,.82f)>0) min(1f,bump(t,.06f,.82f)*1.5f) else 0f
            x=40*lean; tilt=22*lean; lookX=.85f*lean; lookY=-.1f*lean; lid=-.25f*lean; eyeScale=1-.1f*lean
            openL=blink(t,.45f); openR=blink(t,.45f); mouth=if(lean>.5f) "small" else "smile"
            eye=if(t>.84f) "happy" else "oval"; ringPhase=t },
        VeeGesture("Spin","اللفة","احتفال كبير"){ t ->
            val turn=ease(ramp(t,.12f,.7f)); val up=bump(t,.08f,.74f)
            spin=turn%1f; y=-50*up+8*bump(t,.74f,.86f); sy=1-.05f*bump(t,.04f,.12f)+.03f*up; sx=1+.05f*bump(t,.04f,.12f)
            ringTilt=14*up; ringPhase=t*3; eye=if(t>.72f) "happy" else "oval"; mouth="grin"
            fx.sparkle=if(t>.7f && t<.96f) (t-.7f)/.26f else 0f },
        VeeGesture("Shy","الكسوف","لما تمدحها جامد"){ t ->
            breathe(t); val shy=min(1f,bump(t,.04f,.94f)*1.6f); val glance=bump(t,.42f,.58f)
            lookY=(.35f-.45f*glance)*shy; lookX=-.35f*shy; tilt=(-8+3*sin(t*PIf*6))*shy
            eye=if(shy>.3f && glance<.5f) "happy" else "oval"; eyeScale=1-.15f*shy; openL=blink(t,.5f); openR=blink(t,.5f)
            mouth=if(shy>.3f) "cat" else "smile"; mouthW=.8f; ringGlow=1-.2f*shy; ringPhase=t; fx.blush=shy },
        VeeGesture("Dance","الرقص","وأنت بتشغل مزيكا"){ t ->
            val beatV=abs(cos(t*PIf*4)).pow(6)
            y=-18*abs(sin(t*PIf*4)); tilt=11*sin(t*PIf*4); lookX=.3f*sin(t*PIf*4)
            sy=1-.035f*beatV; sx=1+.035f*beatV; eye="happy"; mouth="grin"; mouthOpen=.3f*beatV
            ringGlow=.8f+.5f*beatV; ringScale=1+.04f*beatV; ringPhase=t*2; beat=beatV; fx.notes=t },
        VeeGesture("LowBattery","البطارية الضعيفة","البطارية أقل من ١٥٪"){ t ->
            val sigh=bump(t,.4f,.66f); val flick=.35f+.15f*sin(t*PIf*14)+.1f*sin(t*PIf*34)
            y=12+4*sin(t*TAU)-6*sigh; sy=.97f+.04f*sigh; sx=1.02f-.02f*sigh
            lookY=.25f; eye="oval"; openL=.45f*blink(t,.8f,.12f); openR=.45f*blink(t,.8f,.12f); lid=.3f
            screenDim=.25f; ringGlow=flick; ringPhase=t*.4f
            fx.battery=.12f; fx.batteryColor=0xFFFF5A6A.toInt(); fx.batteryPulse=t*2 },
        VeeGesture("Waiting","الانتظار","مستنية ردك أو تأكيدك"){ t ->
            breathe(t); val roll=bump(t,.45f,.7f)
            eyeY=-26*roll; eyeX=30*sin(roll*PIf); openL=blink(t,.2f)*(1-.15f*roll); openR=blink(t,.2f)*(1-.15f*roll)
            tilt=4*sin(t*TAU); ringPhase=t; fx.dots=t; fx.battery=null; mouth="none" })

    fun expression(id:String)=EXPRESSIONS.firstOrNull { it.id==id } ?: EXPRESSIONS[0]
    fun gesture(id:String)=GESTURES.firstOrNull { it.id==id }

    /** The idle loop of the live pages: gentle bob, slow ring, two blinks every six seconds. */
    fun VeePose.idle(sec:Float){
        val t=(sec%6f)/6f
        val bl=min(blink(t,.35f,.03f),blink(t,.83f,.03f))
        y=sin(sec*1.3f)*8; sy=1+sin(sec*1.3f)*.008f; ringPhase=sec/5; openL=bl; openR=bl
    }

    /** Pose of a held expression at time sec, with its looping effects running, like the live pages. */
    fun held(id:String,sec:Float)=VeePose().apply {
        idle(sec)
        expression(id).apply(this)
        if(fx.zzz!=null) fx.zzz=(sec/3)%1f
        if(fx.battery!=null){ fx.battery=(sec/6)%1f; fx.batteryPulse=sec }
        if(fx.waves!=null) fx.wavesPhase=sec
    }

    /** Pose of a gesture at t in [0,1). */
    fun gestureAt(id:String,t:Float)=VeePose().apply { gesture(id)?.at?.invoke(this,t.coerceIn(0f,.9999f)) }

    // ------------------------------------------------------------------ 2D geometry, as in render()
    const val EAR_DX=272f; const val EAR_RX=52f; const val EAR_RY=134f
    /** The two orbit rings: radii, rotation (degrees) and drop below the centre. */
    val RINGS=listOf(floatArrayOf(392f,118f,15f,52f),floatArrayOf(392f,118f,-15f,52f))

    /** Where an ear sits: centre, width factor k, side s (-1 left, 1 right) and z (<=0 behind the shell while spinning). */
    class Ear(val cx:Float,val cy:Float,val k:Float,val s:Float,val z:Float)
    fun earPos(p:VeePose,side:String):Ear {
        val s=if(side=="L") -1f else 1f
        p.spin?.let { sp ->
            val a=sp*TAU+s*PIf/2
            return Ear(500+EAR_DX*sin(a),500f,.35f+.65f*abs(sin(a)),s,cos(a))
        }
        val toward=s*p.lookX>0
        val k=if(toward) 1-.45f*abs(p.lookX) else 1f
        val cx=500+s*EAR_DX*(if(toward) 1+.06f*abs(p.lookX) else 1-.12f*abs(p.lookX))+p.lookX*24
        return Ear(cx,500+p.lookY*20,k,s,1f)
    }

    /** A point on ring [r] at angle [ang]: x, y, and sin(ang) (> 0 means in front of her). */
    fun ringPoint(r:FloatArray,ang:Float,extraRot:Float,sc:Float,out:FloatArray=FloatArray(3)):FloatArray {
        val a=(r[2]+extraRot)*PIf/180
        val px=r[0]*sc*cos(ang); val py=r[1]*sc*sin(ang)
        out[0]=500+px*cos(a)-py*sin(a); out[1]=500+r[3]+px*sin(a)+py*cos(a); out[2]=sin(ang)
        return out
    }

    /** Where the screen goes for a pose: centre shift x, y, scale x, y, and whether she faces away. */
    fun screenAt(p:VeePose):FloatArray {
        var sdx=p.lookX*72; val sdy=p.lookY*52
        var ssx=1-.12f*abs(p.lookX); val ssy=1-.1f*abs(p.lookY)
        var away=0f
        p.spin?.let { sp -> val a=sp*TAU; sdx=205*sin(a); ssx=max(.05f,cos(a)); if(cos(a)<.08f) away=1f }
        return floatArrayOf(sdx,sdy,ssx,ssy,away)
    }
}

/** How the app's moods map onto the rig: a held expression, an optional gesture first, and extras. */
class VeeAct(val expression:String,val gesture:String?=null,val loop:Boolean=false,
             val talking:Boolean=false,val question:Boolean=false,val extra:List<String> = emptyList())

val Mood.act get()=when(this){
    Mood.Idle -> VeeAct("Idle")
    Mood.Listening -> VeeAct("Listening")
    Mood.Thinking -> VeeAct("Idle","Waiting",loop=true,extra=listOf("glasses"))
    Mood.Speaking -> VeeAct("Idle",talking=true)
    Mood.Wink -> VeeAct("Wink","Nod")
    Mood.Delight -> VeeAct("Happy","Spin")
    Mood.Confused -> VeeAct("Curious",question=true)
    Mood.Shield -> VeeAct("Idle",extra=listOf("visor"))
    Mood.Alert -> VeeAct("Curious","Peek")
    Mood.Surprised -> VeeAct("Surprised")
    Mood.Sleepy -> VeeAct("Sleepy")
}

/** Talking mouth for speech: open and close at a word-like rhythm. */
fun VeePose.talk(sec:Float){
    mouth="open"
    mouthOpen=(.18f+.5f*abs(sin(sec*9.1f))*(.6f+.4f*sin(sec*2.3f))).coerceIn(0f,1f)
}

/** Weather on the rings and around her, as in the behaviours lab: warm glints when sunny, soft drops of light when raining. */
fun VeePose.weatherAt(w:String?,sec:Float,accent:Int){
    weather=w; fx.weather=w
    if(w==null) return
    fx.rain=sec/1.6f; fx.sun=sec/4f
    if(ringColor==null) ringColor=when(w){
        "sun" -> 0xFFFFD98A.toInt()
        "rain" -> VeeColor.mix(accent,0xFFBFE6FF.toInt(),.75f)
        "cloud" -> VeeColor.mix(accent,0xFFD9DCE6.toInt(),.7f)
        else -> VeeColor.mix(accent,0xFF9FA8FF.toInt(),.6f)
    }
    if(w=="night") ringGlow*=.75f
}

/** Live voice ring: while she listens, her mouth and rings follow how loud you speak (0..1). */
fun VeePose.voice(level:Float){
    if(level<=.02f) return
    mouth="open"; mouthOpen=max(mouthOpen,level)
    ringScale*=1+.08f*level; ringGlow=max(ringGlow,1+.4f*level)
}

/** Idle glances when nothing else moves her, so she never looks frozen. */
fun VeePose.glance(sec:Float){
    lookX+=.22f*sin(sec*.41f)*sin(sec*.17f+1f)
    lookY+=.08f*sin(sec*.29f+2f)
}
