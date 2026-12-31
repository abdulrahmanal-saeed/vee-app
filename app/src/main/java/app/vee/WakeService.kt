package app.vee

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.service.notification.*
import androidx.compose.runtime.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.zip.ZipInputStream
import java.util.concurrent.Executors

class Alerts:NotificationListenerService(){
    override fun onNotificationPosted(sbn:StatusBarNotification,rankings:RankingMap){
        if(sbn.packageName==packageName || sbn.isOngoing || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY!=0) return
        val rank=Ranking()
        if(sbn.notification.visibility==Notification.VISIBILITY_SECRET)return
        val high=rankings.getRanking(sbn.key,rank) && rank.importance>=NotificationManager.IMPORTANCE_HIGH && rank.matchesInterruptionFilter()
        TaskClock.notification(this,sbn.packageName,sbn.key,sbn.postTime,high){
            val extras=sbn.notification.extras
            listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE),extras.getCharSequence(Notification.EXTRA_TEXT)).joinToString(" ")
        }
    }
    override fun onListenerDisconnected(){
        TaskClock.disconnected(this)
        super.onListenerDisconnected()
    }
}


class WakeService:Service(){
    companion object {
        var status by mutableStateOf("")
        var review by mutableStateOf<CloudPlan?>(null)
            private set
        var caption by mutableStateOf("")
        var phase by mutableStateOf(Turn.IDLE)
        var current:WakeService?=null
            private set
        private val worker=Executors.newSingleThreadExecutor()
        @Volatile var paused=false
    }
    private val main=Handler(Looper.getMainLooper())
    private val conversation=Conversation()
    private val voice by lazy { Voice(this) }
    private val panel by lazy { Caption(this,{ if(review!=null || Handoff.current!=null || TaskClock.request!=null)openReview() else interrupt() },{ end() }) }
    private val keyguard by lazy {getSystemService(KeyguardManager::class.java)}
    private val power by lazy {getSystemService(PowerManager::class.java)}
    private val audioManager by lazy {getSystemService(AudioManager::class.java)}
    @Volatile private var alive=true
    @Volatile private var listenForWake=false
    @Volatile private var captureTurn=Turn.IDLE
    @Volatile private var generation=0
    @Volatile private var allowLocked=false
    private var started=false
    private val understanding=Understanding()
    private var voiceTicket:Ticket?=null
    private var beganLocked=false

    private var captureReady=false
    private var decodingSince=0L
    private fun now()=SystemClock.elapsedRealtime()
    private fun locked()=keyguard.isDeviceLocked || !power.isInteractive
    private fun callInProgress()=audioManager.mode in listOf(AudioManager.MODE_IN_CALL,AudioManager.MODE_IN_COMMUNICATION)
    private fun defaultMode()=ChatMode.entries.firstOrNull {it.name==prefs.getString("chatMode","SMART")} ?: ChatMode.SMART
    private val preference=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        when(key){
            "lockedWake" -> {allowLocked=prefs.getBoolean("lockedWake",false);if(!allowLocked && locked())end()}
            "voice" -> if(!prefs.getBoolean("voice",true) && phase==Turn.SPEAKING) interrupt()
            "wake","float" -> {
                listenForWake=prefs.getBoolean("wake",false) && prefs.getBoolean("float",false)
                if(!listenForWake && !conversation.active) stopSelf()
            }
        }
    }
    override fun onCreate(){
        super.onCreate()
        current=this
        voice.start()
        prefs.registerOnSharedPreferenceChangeListener(preference)
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val manual=intent?.action=="manual"
        listenForWake=prefs.getBoolean("wake",false) && prefs.getBoolean("float",false)
        allowLocked=prefs.getBoolean("lockedWake",false)
        if(intent?.action=="stop" || (!manual && !listenForWake) ||
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            prefs.edit().putBoolean("wake",false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if(!started){
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("wake","Hey Vee",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,2,Intent(this,WakeService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            startForeground(2,Notification.Builder(this,"wake").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Vee • استماع محلي").setContentText("تقدر توقف الميكروفون من هنا").setOngoing(true)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"إيقاف الميكروفون",stop).build()).build())
            started=true
            status="تجهيز الصوت المحلي…"
            worker.execute {
                try { listen() }
                catch(err:Throwable){
                    android.util.Log.e("VeeWake","Audio unavailable: "+err.javaClass.simpleName)
                    main.post { if(alive){
                        android.widget.Toast.makeText(this,"الصوت المحلي مش متاح، اكتب طلبك",android.widget.Toast.LENGTH_LONG).show()
                        prefs.edit().putBoolean("wake",false).apply()
                        stopSelf()
                    } }
                }
            }
        }
        if(manual){
            if(callInProgress()){
                android.widget.Toast.makeText(this,"جرّب بعد انتهاء المكالمة",android.widget.Toast.LENGTH_SHORT).show()
                if(!listenForWake)stopSelf()
            } else begin()
        }
        return START_NOT_STICKY
    }
    private fun sync(){
        phase=conversation.turn
        if(phase==Turn.DECODING) decodingSince=now()
        generation=conversation.generation
        captureTurn=phase
        Bubble.running?.engaged(conversation.active)
    }
    private fun display(message:String){
        if(locked()){panel.clear();caption="";return}
        caption=message
        panel.show(message)
    }
    private val timer=object:Runnable{
        override fun run(){
            if(!alive || !conversation.active) return
            if(!listenForWake && !Main.foreground){end();return}
            if(phase==Turn.DECODING && now()-decodingSince>45000){end();return}
            if((locked() && !beganLocked) || callInProgress() || conversation.expire(now())){
                end()
                return
            }
            main.postDelayed(this,180)
        }
    }
    private fun openReview(){
        if(!locked())runCatching {
            startActivity(Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    fun approve(plan:CloudPlan,yes:Boolean){
        if(review!==plan)return
        review=null
        if(!yes || locked() || !conversation.active || now()>=plan.until){end();return}
        voice.stop()
        val token=conversation.decode()
        sync()
        display("بجهّز الرد…")
        Thread {
            val result=Cloud.ask(this,plan)
            main.post {
                if(!alive || conversation.generation!=token)return@post
                if(locked() || !Cloud.enabled(this) || callInProgress()){end();return@post}
                answer(result.text,cloud=result)
            }
        }.start()
    }
    fun begin(){
        if(Handoff.current!=null || TaskClock.request!=null)return
        if(!alive || callInProgress() || (locked() && !allowLocked))return
        voice.stop()
        understanding.clear()
        review=null

        beganLocked=locked()
        conversation.begin(if(beganLocked)ChatMode.ONE else defaultMode(),now())
        sync()
        if(!beganLocked) Bubble.running?.wake()
        display(if(captureReady) "سامعاك…  •  "+conversation.mode.label else "بجهّز الميكروفون…")
        main.removeCallbacks(timer)
        main.post(timer)
    }
    fun interrupt(){
        if(review!=null || Handoff.current!=null || TaskClock.request!=null){openReview();return}
        if(!conversation.active)return
        voice.stop()
        conversation.interrupt(now())
        sync()
        display("سامعاك…")
    }
    fun end(){
        if(conversation.active && phase==Turn.DECODING && TaskClock.request!=null)TaskClock.clear()
        voiceTicket?.let {Handoff.cancel(this,it)}
        voiceTicket=null
        voice.stop()
        conversation.cancel()
        understanding.clear()
        review=null

        main.removeCallbacks(timer)
        sync()
        panel.clear();caption=""
        Bubble.running?.endSession()
        if(!listenForWake)stopSelf()
    }
    private fun answer(text:String,wait:Boolean=false,cloud:CloudReply?=null){
        val id=conversation.answer(wait)
        sync()
        display(text)

        val finished={
            if(alive && conversation.generation==id && conversation.turn==Turn.SPEAKING){
                conversation.finishReply(now(),id)
                if(!conversation.active) end() else {
                    sync()
                    display(text+if(wait) "  •  مستنية ردّك" else "  •  سامعاك")
                }
            }
        }
        if((voice.ready || cloud?.audio!=null) && prefs.getBoolean("voice",true) && currentStyle()!=Style.FOCUS){
            if(cloud!=null)voice.play(cloud,finished) else voice.say(text,finished)
            main.postDelayed({if(conversation.generation==id){voice.stop();finished()}},30000)
        } else main.postDelayed({finished()},if(!wait && conversation.mode==ChatMode.ONE) 2400 else 0)
    }
    private fun process(raw:String){
        if(!conversation.active || !alive)return
        if(locked() && !beganLocked){end();return}
        val text=Spoken.afterCall(raw)
        val norm=Spoken.normalized(text)
        if(text.isBlank() || norm in setOf("شكرا","شكرا علي المشاهدة","اشتركوا في القناة")){
            if(beganLocked){end();return}
            answer("مسمعتش بوضوح، ممكن تعيد؟",true)
            return
        }
        if(Spoken.stop(text)){end();return}
        if(beganLocked || locked()){
            answer(if(Spoken.safeLocked(text)) respond(Decision.Run(Task(Skill.TIME))).text else "افتح القفل الأول واطلب تاني")
            return
        }
        if(Spoken.pause(text)){answer("تمام، سامعاك",true);return}
        Spoken.mode(text)?.let {
            understanding.clear()
            conversation.begin(it,now())
            answer("وضع "+it.label)
            return
        }
        val original=Spoken.commandText(raw)
        val taskDraft=TaskDraft.parse(original,java.time.LocalDate.now())
        if(taskDraft!=null){
            understanding.clear()
            TaskClock.propose(this,taskDraft)
            val proposal=TaskClock.request
            val generationId=conversation.decode()
            sync()
            display("اضغط لمراجعة التذكير في Vee خلال ٣٠ ثانية")
            fun waitForReview(){
                if(!alive || conversation.generation!=generationId)return
                if(locked() || TaskClock.request!==proposal){end();return}
                main.postDelayed({waitForReview()},300)
            }
            waitForReview()
            return
        }
        val decision=decideLocal(understanding,if(Actions.parse(original)!=null)original else text,now())
        if(decision is Decision.Say && decision.unknown){
            val plan=Cloud.propose(this,text)
            if(plan!=null){
                review=plan
                conversation.decode()
                sync()
                display("لمراجعة السؤال قبل الإرسال اضغط هنا أو افتح Vee")
                main.postDelayed({if(review===plan)end()},30000)
                return
            }
        }
        val reply=handle(decision)
        val ticket=Handoff.current
        if(ticket!=null){
            voiceTicket=ticket
            conversation.decode()
            sync()
            display("اضغط لمراجعة الطلب في Vee خلال ٣٠ ثانية")
            fun checkReview(){
                if(!alive || voiceTicket!==ticket || !conversation.active || phase!=Turn.DECODING)return
                if(Handoff.current!==ticket){end();return}
                if(locked()){end();return}
                main.postDelayed({checkReview()},250)
            }
            checkReview()
            return
        }
        answer(reply.text,decision is Decision.Say && decision.waiting)
    }
    private fun onUtteranceReady(token:Int){
        if(!alive || token!=conversation.generation || !conversation.active)return
        if(conversation.expire(now())){end();return}
        conversation.decode()
        sync()
        display("بفهم طلبك…")
    }
    private fun handleAudio(token:Int,pcm:ShortArray,decoder:LocalDecoder,afterWake:Boolean=false){
        // Decode off the main thread. UI cancellation or locking invalidates the token.
        val result=try { decoder.transcribe(pcm) } catch(_:Exception){""} catch(_:UnsatisfiedLinkError){""}
        main.post {
            if(!alive || generation!=token || phase!=Turn.DECODING)return@post
            if(callInProgress() || (locked() && !beganLocked)){ end();return@post }
            if(afterWake && (Spoken.afterCall(result).isBlank() || result.isBlank())) begin()
            else process(result)
        }
    }
    private fun modelPath():String{
        val base=File(noBackupFilesDir,"vosk-model-small-en-us-0.15")
        val marker=File(base,".ready")
        if(!marker.exists()){
            ZipInputStream(assets.open("wake.zip").buffered()).use { zip ->
                while(true){
                    val file=zip.nextEntry ?: break
                    if(file.isDirectory) continue
                    val target=File(noBackupFilesDir,file.name)
                    require(target.canonicalPath.startsWith(base.canonicalPath+File.separator))
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            marker.createNewFile()
        }
        return base.absolutePath
    }
    private fun canListen()=alive && !paused && !callInProgress() &&
        (!locked() || (allowLocked && listenForWake)) &&
        (captureTurn!=Turn.IDLE || listenForWake && Bubble.running!=null)

    private fun listen(){
        val rate=16000
        val mono=AudioFormat.CHANNEL_IN_MONO
        val pcm=AudioFormat.ENCODING_PCM_16BIT
        val buffer=ShortArray(800)
        val samples=Samples()
        val wakePattern=Regex("""\b(?:hey|yeah|yah|ya) (?:v|vee|fee)\b""")
        var lastWake=-5000L
        LocalDecoder(this).use { decoder ->
            Model(modelPath()).use { model ->
                Recognizer(model,rate.toFloat(),"""["hey v","hey vee","yeah v","ya v","yah v","ya fee","yeah fee","hey fee","[unk]"]""").use { recognizer ->
                    while(alive) {
                        if(!canListen()){Thread.sleep(350);continue}
                        val audio=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,rate,mono,pcm,
                            maxOf(32000,AudioRecord.getMinBufferSize(rate,mono,pcm)))
                        val echo=runCatching {
                            if(android.media.audiofx.AcousticEchoCanceler.isAvailable())
                                android.media.audiofx.AcousticEchoCanceler.create(audio.audioSessionId)?.apply { enabled=true }
                            else null
                        }.getOrNull()
                        try {
                            audio.startRecording()
                            check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                            main.post {
                                if(alive){
                                    captureReady=true
                                    status="جاهزة للنداء • محلي على الجهاز"
                                    if(phase==Turn.LISTEN) display("سامعاك…")
                                    android.util.Log.i("VeeWake","Local recognition ready")
                                }
                            }
                            var activeId=-1
                            var silence=0
                            var voiced=0
                            var noise=85.0
                            var onset=-1L
                            var lastCheck=0L
                            var silenced=false
                            var becameActive=now()
                            while(canListen()){
                                val count=audio.read(buffer,0,buffer.size)
                                if(count<=0)throw IllegalStateException("Audio capture unavailable")
                                val time=now()
                                if(time-lastCheck>=750 && Build.VERSION.SDK_INT>=29){
                                    lastCheck=time
                                    val muted=audio.activeRecordingConfiguration?.isClientSilenced==true
                                    if(muted!=silenced){
                                        silenced=muted
                                        main.post { if(alive){
                                            status=if(muted)"الميكروفون مش متاح حاليًا" else "جاهزة للنداء • محلي على الجهاز"
                                            if(muted && conversation.active)end()
                                        }}
                                    }
                                }
                                if(silenced)continue
                                val token=generation
                                val turn=captureTurn
                                if(activeId!=token){
                                    activeId=token
                                    samples.clear()
                                    silence=0;voiced=0;onset=-1
                                    becameActive=time
                                    if(turn==Turn.IDLE) recognizer.reset()
                                }
                                if(turn==Turn.DECODING)continue
                                samples.add(buffer,count)
                                if(turn==Turn.IDLE){
                                    if(!recognizer.acceptWaveForm(buffer,count))continue
                                    val words=JSONObject(recognizer.result).optString("text").trim()
                                    val match=wakePattern.find(words)
                                    if(match!=null && time-lastWake>2400){
                                        lastWake=time
                                        val combined=match.range.last<words.lastIndex
                                        val audioCopy=if(combined) samples.take() else null
                                        main.post {
                                            if(alive && token==generation && canListen()){
                                                begin()
                                                if(combined && conversation.active) onUtteranceReady(generation)
                                            }
                                        }
                                        if(audioCopy!=null) handleAudio(token+2,audioCopy,decoder,true)
                                    }
                                    samples.clear()
                                    continue
                                }
                                var sum=0.0
                                for(i in 0 until count)sum+=buffer[i].toDouble()*buffer[i]
                                val rms=kotlin.math.sqrt(sum/count)
                                VeeSignals.mic(rms,SystemClock.uptimeMillis())
                                val talking=turn==Turn.SPEAKING
                                val threshold=if(talking) maxOf(1150.0,noise*5.0) else maxOf(225.0,noise*2.7)
                                if(rms>threshold && (!talking || time-becameActive>340)){
                                    if(onset<0)onset=time
                                    voiced++
                                    silence=0
                                } else {
                                    if(!talking && onset<0) noise=(noise*.94+.06*rms).coerceIn(35.0,600.0)
                                    silence++
                                }
                                if(talking && voiced>=4 && silence==0){
                                    main.post { if(alive && generation==token)interrupt() }
                                    // Keep speech onset over the transition into the listening turn.
                                    activeId=token+1
                                    continue
                                }
                                if(voiced<3 && silence>4){onset=-1;voiced=0}
                                if(!talking && voiced>=3 && (silence>=14 || time-onset>=10800)){
                                    val length=((time-onset+300)*16).toInt()
                                    val clip=samples.take(length)
                                    main.post { onUtteranceReady(token) }
                                    handleAudio(token+1,clip,decoder)
                                    samples.clear()
                                    onset=-1;voiced=0;silence=0
                                    // Discard frames accumulated during inference, including stale commands.
                                    if(canListen()){
                                        audio.stop()
                                        audio.startRecording()
                                    }
                                }
                            }
                        } finally {
                            echo?.release()
                            audio.release()
                            samples.clear()
                            buffer.fill(0)
                            main.post { if(alive){
                                captureReady=false
                                status="الاستماع متوقف مؤقتًا"
                                if(conversation.active && !canListen()) end()
                            } }
                        }
                    }
                }
            }
        }
    }
    override fun onDestroy(){
        review=null
        alive=false
        main.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(preference)
        current=null
        voice.close()
        panel.clear()
        Bubble.running?.engaged(false)
        status="";phase=Turn.IDLE;caption=""
        super.onDestroy()
    }
}
