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

/** Visible, single-turn microphone owner. No microphone foreground service for a tap. */
class TapVoice:Activity() {
    companion object {
        var active:TapVoice?=null
            private set
        private val decode=Executors.newSingleThreadExecutor()
    }
    private val main=Handler(Looper.getMainLooper())
    private val voice by lazy { Voice(this) }
    private lateinit var title:TextView
    private lateinit var input:EditText
    private lateinit var run:Button
    private var system:SpeechRecognizer?=null
    private var started=false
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
        active=this
        DeviceIndex.start(this)
        Bubble.running?.engaged(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes=window.attributes.apply { y=dp(48) }
        setFinishOnTouchOutside(true)
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18),dp(8),dp(18),dp(8))
            background=GradientDrawable().apply { cornerRadius=dp(24).toFloat();setColor(Color.rgb(34,29,49)) }
        }
        val head=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        title=TextView(this).apply {text="بجهّز الميكروفون…"; textSize=17f; setTextColor(Color.WHITE)}
        head.addView(title,LinearLayout.LayoutParams(0,-2,1f))
        head.addView(Button(this).apply{
            text="×";textSize=22f;contentDescription="إغلاق";setTextColor(Color.WHITE);background=null
            setOnClickListener { finish() }
        },dp(48),dp(48))
        body.addView(head)
        input=EditText(this).apply{
            isSaveEnabled=false
            setTextColor(Color.WHITE);setHintTextColor(Color.LTGRAY)
            hint="صحّح الأمر هنا";maxLines=4;visibility=View.GONE
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        body.addView(input)
        run=Button(this).apply{
            text="نفّذ";visibility=View.GONE
            setOnClickListener { if(input.text.isNotBlank()) execute(input.text.toString(),true) }
        }
        body.addView(run)
        setContentView(body)
        window.setLayout(min(dp(346),resources.displayMetrics.widthPixels-dp(28)),ViewGroup.LayoutParams.WRAP_CONTENT)
        voice.start()
    }

    override fun onResume(){
        super.onResume()
        if(started || !canRun())return
        started=true
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            edit("","فعّل الميكروفون من إعدادات Vee");return
        }
        main.postDelayed({ if(!isFinishing && !fallback) capture() },1500)
        if(Build.VERSION.SDK_INT>=33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){
            runCatching {
                val local=SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                system=local
                val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-EG")
                local.checkRecognitionSupport(intent,mainExecutor,object:RecognitionSupportCallback{
                    override fun onError(error:Int){capture()}
                    override fun onSupportResult(support:RecognitionSupport){
                        if(fallback || !canRun())return
                        val lang=support.installedOnDeviceLanguages.firstOrNull { it.equals("ar-EG",true) || it=="ar" }
                        if(lang==null){capture();return}
                        main.removeCallbacksAndMessages(null)
                        local.setRecognitionListener(object:RecognitionListener{
                            override fun onReadyForSpeech(params:Bundle?){ title.text="سامعاك • محلي" }
                            override fun onBeginningOfSpeech(){}
                            override fun onRmsChanged(rmsdB:Float){}
                            override fun onBufferReceived(buffer:ByteArray?){}
                            override fun onEndOfSpeech(){ title.text="بفهم طلبك…" }
                            override fun onPartialResults(partialResults:Bundle?){}
                            override fun onEvent(eventType:Int,params:Bundle?){}
                            override fun onError(error:Int){ if(system===local)capture() }
                            override fun onResults(results:Bundle?){
                                if(system!==local)return
                                system=null;local.destroy()
                                execute(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                            }
                        })
                        main.postDelayed({ if(system===local)finish() },14000)
                        runCatching {local.startListening(intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,lang))}.onFailure {capture()}
                    }
                })
                return
            }
        }
        capture()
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
                main.post { if(canRun()) title.text="سامعاك • أمر واحد" }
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
            val data=clip
            if(data==null){main.post { if(canRun())edit("","مسمعتش بوضوح • الميكروفون اتقفل") };return@Thread}
            main.post { if(canRun())title.text="بفهم طلبك • الميكروفون اتقفل" }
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
    }

    private fun execute(raw:String,corrected:Boolean=false){
        if(!canRun()){finish();return}
        val line=DeviceLanguage.clean(raw)
        if(line.isEmpty()){edit(raw,"مسمعتش بوضوح، تقصد إيه؟");return}
        if(Spoken.stop(line)){finish();return}
        val decision=decideLocal(Understanding(),line,SystemClock.elapsedRealtime())
        if(decision is Decision.Say && decision.unknown){
            edit(raw,"ده اللي سمعته، تقصد إيه؟");return
        }
        if(!corrected && decision is Decision.Run && decision.task.skill==Skill.OPEN &&
            decision.task.packages.isEmpty() && deviceMatch(decision.task.value) is AppMatch.NotFound){
            edit(raw,"مش لاقية التطبيق، تقصد إيه؟");return
        }
        if(decision is Decision.Say && decision.waiting){
            Main.transcript=Main.Companion.Heard(raw)
            startActivity(Intent(this,Main::class.java));finish();return
        }
        val result=handle(decision)
        if(Handoff.current!=null){
            startActivity(Intent(this,Main::class.java));finish();return
        }
        if(decision.quiet(result)){finish();return}
        if(result.mood==Mood.Confused){edit(raw,result.text);return}
        title.text=result.text
        input.visibility=View.GONE;run.visibility=View.GONE
        if(currentStyle()!=Style.FOCUS)voice.say(result.text)
        main.postDelayed({finish()},6000)
    }

    override fun onStop(){
        super.onStop()
        cancel()
        finish()
    }
    private fun cancel(){
        if(cancelled)return
        cancelled=true
        main.removeCallbacksAndMessages(null)
        runCatching { mic?.stop() }
        val local=system;system=null;local?.destroy()
        if(active===this){active=null;Bubble.running?.engaged(false);voice.close()}
    }
    override fun onDestroy(){cancel();super.onDestroy()}
}
