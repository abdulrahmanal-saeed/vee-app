package app.vee

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.os.*
import android.speech.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors
import kotlin.math.*
import kotlinx.coroutines.*

/** Visible, single-turn microphone owner. No microphone foreground service for a tap. */
class TapVoice:Activity() {
    companion object {
        var active:TapVoice?=null
            private set
        private val decode=Executors.newSingleThreadExecutor()
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val main=Handler(Looper.getMainLooper())
    private val voice by lazy { Voice(this) }
    private lateinit var title:TextView
    private lateinit var input:EditText
    private lateinit var run:Button
    private lateinit var example:Button
    private var system:SpeechRecognizer?=null
    private var started=false
    @Volatile private var utteranceEnd=0L
    private var alternatives=emptyList<String>()
    private var fallback=false
    @Volatile private var cancelled=false
    @Volatile private var mic:AudioRecord?=null
    private val lock by lazy { getSystemService(KeyguardManager::class.java) }
    private fun canRun() = !cancelled && !isFinishing && !lock.isDeviceLocked &&
        getSystemService(AudioManager::class.java).mode !in listOf(AudioManager.MODE_IN_CALL,AudioManager.MODE_IN_COMMUNICATION)
    private fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()

    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(state!=null || !canRun()){finish();return}
        Lang.load(this)
        active=this
        DeviceIndex.start(this)
        Bubble.running?.engaged(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes=window.attributes.apply { y=dp(48) }
        setFinishOnTouchOutside(true)
        // Light sheet by default (design 2027-01); dark only when the app is set to dark.
        val dark=isDarkUi()
        val ink=if(dark) Color.WHITE else Color.rgb(28,24,20)
        val muted=if(dark) Color.LTGRAY else Color.rgb(110,100,90)
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            layoutDirection=if(Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18),dp(8),dp(18),dp(8))
            background=GradientDrawable().apply {
                cornerRadius=dp(24).toFloat()
                setColor(if(dark) Color.rgb(34,29,49) else Color.WHITE)
                if(!dark) setStroke(dp(1),Color.rgb(232,225,216))
            }
        }
        val head=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        title=TextView(this).apply {text=tr("بجهّز الميكروفون…", "Getting the mic ready…"); textSize=17f; setTextColor(ink)}
        head.addView(title,LinearLayout.LayoutParams(0,-2,1f))
        head.addView(Button(this).apply{
            text="×";textSize=22f;contentDescription=tr("إغلاق", "Close");setTextColor(ink);background=null
            setOnClickListener { finish() }
        },dp(48),dp(48))
        body.addView(head)
        input=EditText(this).apply{
            isSaveEnabled=false
            setTextColor(ink);setHintTextColor(muted)
            hint=tr("صحّح الأمر هنا", "Fix the command here");maxLines=4;visibility=View.GONE
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        body.addView(input)
        run=Button(this).apply{
            text=tr("نفّذ", "Run");visibility=View.GONE
            setOnClickListener { if(input.text.isNotBlank()) execute(input.text.toString(),true) }
        }
        body.addView(run)
        example=Button(this).apply {
            text=tr("مثال المشوار", "Trip example"); visibility=View.GONE
            setOnClickListener {
                if(input.text.isBlank()){
                    input.setText(TripPlan.EXAMPLE)
                    visibility=View.GONE
                }
            }
        }
        body.addView(example)
        setContentView(body)
        window.setLayout(min(dp(346),resources.displayMetrics.widthPixels-dp(28)),ViewGroup.LayoutParams.WRAP_CONTENT)
        voice.start()
    }

    override fun onResume(){
        super.onResume()
        if(started || !canRun())return
        started=true
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            edit("",tr("فعّل الميكروفون من إعدادات Vee", "Turn on the mic in Vee settings"));return
        }
        val network=getSystemService(android.net.ConnectivityManager::class.java)
        val online=network.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        val useSystem=SpeechMode.allowSystem(intent.getBooleanExtra("dot",false),
            prefs.getBoolean("dotSystemSpeech",false),online)
        if(useSystem && SpeechRecognizer.isRecognitionAvailable(this)){
            val recognizer=runCatching {SpeechRecognizer.createSpeechRecognizer(this)}.getOrNull()
            if(recognizer!=null){
                system=recognizer
                recognize(recognizer,"ar-EG",true)
                return
            }
        }
        main.postDelayed({ if(!isFinishing && !fallback) capture() },1500)
        if(Build.VERSION.SDK_INT>=33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){
            runCatching {
                val local=SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                system=local
                local.checkRecognitionSupport(request("ar-EG",false),mainExecutor,object:RecognitionSupportCallback{
                    override fun onError(error:Int){if(system===local)capture()}
                    override fun onSupportResult(support:RecognitionSupport){
                        if(system!==local || fallback || !canRun())return
                        val lang=support.installedOnDeviceLanguages.firstOrNull { it.equals("ar-EG",true) || it=="ar" }
                        if(lang==null)capture() else recognize(local,lang,false)
                    }
                })
                return
            }
        }
        capture()
    }

    private fun request(language:String,network:Boolean)=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,!network)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
        if(Build.VERSION.SDK_INT>=33){
            putExtra(RecognizerIntent.EXTRA_ENABLE_BIASING_DEVICE_CONTEXT,false)
            putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                arrayListOf("افتحلي","شغلي","خشّي على","واتساب","يوتيوب","كروم","الكاميرا","نتفلكس","ابعتي مسج"))
        }
    }

    private fun recognize(recognizer:SpeechRecognizer,language:String,network:Boolean){
        main.removeCallbacksAndMessages(null)
        var began=false
        var ready=false
        val source=if(network)tr("النظام • مصري", "System • Egyptian") else tr("محلي", "On the phone")
        title.text=tr("بجهّز السماع • ", "Getting ready to listen • ")+source
        fun release(){
            main.removeCallbacksAndMessages(null)
            system=null
            recognizer.destroy()
        }
        recognizer.setRecognitionListener(object:RecognitionListener{
            override fun onReadyForSpeech(params:Bundle?){
                if(system!==recognizer)return
                ready=true
                title.text=tr("سامعاك • ", "Listening • ")+source
            }
            override fun onBeginningOfSpeech(){began=true}
            override fun onRmsChanged(rmsdB:Float){}
            override fun onBufferReceived(buffer:ByteArray?){}
            override fun onEndOfSpeech(){
                if(system===recognizer){utteranceEnd=SystemClock.elapsedRealtime();title.text=tr("بفهم طلبك…", "Working out your request…")}
            }
            override fun onPartialResults(partialResults:Bundle?){
                if(system!==recognizer || !canRun())return
                val part=partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if(!part.isNullOrBlank())title.text=part.take(96)
            }
            override fun onEvent(eventType:Int,params:Bundle?){}
            override fun onError(error:Int){
                if(system!==recognizer)return
                release()
                if(!canRun())return
                if(!began && !ready)capture()
                else edit("",when(error){
                    SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> tr("مسمعتش بوضوح • جرّب بعد كلمة سامعاك", "I didn't hear clearly • try after Listening shows")
                    SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> tr("النت قطع • جرّب السماع المحلي", "No internet • try on-phone listening")
                    else -> tr("السماع وقف. اكتب الأمر أو المس الدوت تاني.", "Listening stopped. Type the command or tap the dot again.")
                })
            }
            override fun onResults(results:Bundle?){
                if(system!==recognizer)return
                val guesses=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val text=guesses.firstOrNull().orEmpty()
                alternatives=guesses.drop(1).take(2)
                release()
                execute(text)
            }
        })
        main.postDelayed({ if(system===recognizer && !ready && !began)capture() },4000)
        main.postDelayed({ if(system===recognizer)finish() },15000)
        runCatching {recognizer.startListening(request(language,network))}.onFailure {capture()}
    }

    private fun capture(){
        if(fallback || !canRun())return
        fallback=true
        main.removeCallbacksAndMessages(null)
        val old=system;system=null;old?.destroy()
        main.postDelayed({if(mic!=null)finish()},13000)
        Thread {
            val samples=Samples()
            val frame=ShortArray(800)
            var audio:AudioRecord?=null
            var clip:ShortArray?=null
            try {
                val mono=AudioFormat.CHANNEL_IN_MONO
                val pcm=AudioFormat.ENCODING_PCM_16BIT
                val record=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,mono,pcm,
                    max(32000,AudioRecord.getMinBufferSize(16000,mono,pcm)))
                audio=record
                mic=record
                if(!canRun())return@Thread
                record.startRecording()
                check(record.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                main.post { if(canRun()) title.text=tr("سامعاك • أمر واحد", "Listening • one command") }
                var noise=65.0
                var spoken=0
                var silent=0
                var first=0
                while(canRun() && samples.size<16000*12){
                    val count=record.read(frame,0,frame.size)
                    if(count<=0) break
                    samples.add(frame,count)
                    var energy=0.0
                    for(i in 0 until count)energy+=frame[i].toDouble()*frame[i]
                    val level=sqrt(energy/count)
                    if(level>max(145.0,noise*2.5)){
                        if(spoken==0)first=samples.size-count
                        spoken++;silent=0
                    }else {
                        silent++
                        if(spoken==0)noise=(noise*.9+.1*level).coerceIn(30.0,550.0)
                        if(spoken<3 && silent>=4)spoken=0
                    }
                    if(spoken>=4 && silent>=14)break
                    if(spoken==0 && samples.size>16000*6)break
                }
                if(canRun() && spoken>=4)clip=samples.take(samples.size-first+4800)
            }catch(_:Exception){}finally{
                runCatching { audio?.stop() };audio?.release();mic=null
                samples.clear();frame.fill(0)
            }
            if(cancelled){clip?.fill(0);return@Thread}
            utteranceEnd=SystemClock.elapsedRealtime()
            val data=clip
            if(data==null){main.post { if(canRun())edit("",tr("مسمعتش بوضوح • الميكروفون اتقفل", "I didn't hear clearly • mic closed")) };return@Thread}
            main.post { if(canRun())title.text=tr("بفهم طلبك • الميكروفون اتقفل", "Working out your request • mic closed") }
            decode.execute {
                val text=try{
                    if(cancelled) return@execute
                    LocalDecoder(applicationContext).use { it.transcribe(data,live=true,guided=true) }
                }catch(_:Exception){""}catch(_:UnsatisfiedLinkError){""}finally{data.fill(0)}
                main.post { if(canRun())execute(text) }
            }
        }.start()
    }

    private fun edit(raw:String,message:String){
        title.text=message
        input.setText(raw)
        input.visibility=View.VISIBLE
        run.visibility=View.VISIBLE
        example.visibility=if(raw.isBlank())View.VISIBLE else View.GONE
    }

    private fun execute(raw:String,corrected:Boolean=false){
        if(!canRun()){finish();return}
        val received=SystemClock.elapsedRealtime()
        val line=if(corrected)DeviceLanguage.clean(raw) else DeviceLanguage.fromSpeech(raw)
        if(line.isBlank() && raw.isNotBlank()){edit("",tr("الصوت اتكرر، اكتب الطلب أو المس الكرة تاني", "The audio repeated. Type the request or tap the bubble again"));return}
        if(line.isEmpty()){edit(raw,tr("مسمعتش بوضوح، تقصد إيه؟", "I didn't hear clearly. What did you mean?"));return}
        if(Spoken.stop(line)){
            DeviceIndex.session.clear()
            ClockContext.live.clear()
            ScreenVisit.cancel()
            TripVisit.clear()
            TripDraft.cancel()
            if(PlanRunner.isActive())PlanRunner.cancel()
            finish();return
        }
        when(DeviceLanguage.exitRequest(line,intent.getStringExtra("underDot")){deviceMatch(it)}){
            DeviceLanguage.Exit.HOME -> {
                DeviceIndex.session.clear()
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
                return
            }
            DeviceLanguage.Exit.WRONG_APP -> {
                edit(raw,tr("مش متأكدة إن ده التطبيق المفتوح. تقصد «ارجعي للهوم»؟", "I'm not sure that's the open app. Did you mean go home?"))
                return
            }
            null -> Unit
        }
        localControl(line)?.let { result ->
            if(result.mood==Mood.Thinking)return
            ClockContext.live.clear()
            if(result.mood==Mood.Wink)finish() else showReply(result,raw)
            return
        }
        if(startTrip(line) || assistantReview(line)){ClockContext.live.clear();finish();return}
        val asName=if(line.length<=40 && line.split(" ").size<=3 && DeviceLanguage.appName(line)==null &&
            !Spoken.safeLocked(line) && !Regex("""^(ابعت|ابعتي|اتصل|سجل|ملاحظة|منبه) """).containsMatchIn(line))
            deviceMatch(line) as? AppMatch.Exact else null
        val heard=asName?.app ?: DeviceLanguage.heardOpen(line){ deviceMatch(it) }
        val local=if(heard!=null)Decision.Run(Task(Skill.OPEN,heard.pkg))
            else decideLocal(Understanding(),line,SystemClock.elapsedRealtime())
        val start=if(corrected || utteranceEnd==0L)received else utteranceEnd
        run.isEnabled=false
        scope.launch {
            val decision=IntentKnowledge.route(this@TapVoice,line,local,start,received)
            if(!canRun())return@launch
            run.isEnabled=true
            if(!corrected && decision is Decision.Prepare && decision.spec.op==Operation.CHAT){
                val names=alternatives.mapNotNull { alternative ->
                    val text=DeviceLanguage.fromSpeech(alternative)
                    val parsed=DeviceLanguage.parse(text,DeviceIndex.session.recent(received)){deviceMatch(it)}
                    ((parsed as? Decision.Prepare)?.spec ?: Actions.parse(text))?.takeIf { it.op==Operation.CHAT }?.target
                }.filter { it.isNotBlank() && Spoken.normalized(it)!=Spoken.normalized(decision.spec.target) }.distinct()
                if(names.isNotEmpty()){
                    edit(raw,tr("تقصد ", "Did you mean ")+(listOf(decision.spec.target)+names).joinToString(tr(" ولا ", " or "))+tr("؟ عدّل الاسم لو محتاج.", "? Fix the name if needed."))
                    return@launch
                }
            }
            applyDecision(decision,raw,corrected,line)
        }
    }

    private fun applyDecision(decision:Decision,raw:String,corrected:Boolean,line:String){
        if(decision is Decision.Say && decision.unknown){
            edit(raw,tr("ده اللي سمعته، تقصد إيه؟", "This is what I heard. What did you mean?"));return
        }
        if(!corrected && decision is Decision.Run && decision.task.skill==Skill.OPEN &&
            decision.task.packages.isEmpty() && deviceMatch(decision.task.value) is AppMatch.NotFound){
            edit(raw,tr("مش لاقية التطبيق، تقصد إيه؟", "I can't find the app. What did you mean?"));return
        }
        if(decision is Decision.Say && decision.waiting){
            Main.transcript=Main.Companion.Heard(raw)
            startActivity(Intent(this,Main::class.java));finish();return
        }
        run.isEnabled=false
        scope.launch {
            if(sendIfExplicit(line,decision){canRun() && hasWindowFocus()}){finish();return@launch}
            if(canRun())dispatch(decision,raw)
        }
    }

    private fun dispatch(decision:Decision,raw:String){
        run.isEnabled=true
        val result=handle(decision)
        if(Handoff.current!=null){
            startActivity(Intent(this,Main::class.java));finish();return
        }
        if(decision.quiet(result)){finish();return}
        showReply(result,raw)
    }

    private fun showReply(result:Reply,raw:String){
        if(result.mood==Mood.Confused){edit(raw,result.text);return}
        title.text=result.text
        input.visibility=View.GONE;run.visibility=View.GONE;example.visibility=View.GONE
        if(currentStyle()!=Style.FOCUS)voice.say(result.text)
        main.postDelayed({finish()},6000)
    }

    override fun onStop(){
        ToolGate.end(this)
        super.onStop()
        cancel()
        finish()
    }
    private fun cancel(){
        if(cancelled)return
        cancelled=true
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        runCatching { mic?.stop() }
        val local=system;system=null;local?.destroy()
        if(active===this){active=null;Bubble.running?.engaged(false);voice.close()}
    }
    override fun onDestroy(){cancel();super.onDestroy()}
}
