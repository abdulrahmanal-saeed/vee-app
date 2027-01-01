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
        val extras=sbn.notification.extras
        if(TaskClock.unlocked(this) && ToolCatalog.isEnabled(this,"sysinfo_query") &&
            ToolCatalog.policyFor(this,requireNotNull(ToolCatalog.byId("sysinfo_query")))!=ToolPolicy.DENY &&
            !PlanSchema.isBlockedPackage(sbn.packageName) && sbn.packageName !in book().excluded &&
            !UiLookup.hasSensitiveOrBidi(listOf(Notification.EXTRA_TITLE,Notification.EXTRA_TEXT).joinToString(" "){extras.getCharSequence(it).toString()}))
        NotificationLog.add(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        )
        val high=rankings.getRanking(sbn.key,rank) && rank.importance>=NotificationManager.IMPORTANCE_HIGH && rank.matchesInterruptionFilter()
        TaskClock.notification(this,sbn.packageName,sbn.key,sbn.postTime,high){
            val extras=sbn.notification.extras
            listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE),extras.getCharSequence(Notification.EXTRA_TEXT)).joinToString(" ")
        }
    }
    override fun onListenerDisconnected(){
        NotificationLog.clear()
        TaskClock.disconnected(this)
        super.onListenerDisconnected()
    }
}


class WakeService:Service(){
    companion object {
        var timing by mutableStateOf("")
            private set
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
    private var measurement:TurnTime?=null
    private fun mark(label:String){
        val m=measurement?:return
        timing=m.summary(now(),label)
        measurement=null
    }
    private val voice by lazy { Voice(this).also{it.onAudio={mark("بدء التشغيل")}} }
    private var chatApp:String?=null
    private var selected:Person?=null
    private var candidates:List<Person> =emptyList()
    private var dictated:Dictation?=null
    private var awaiting:Dictation?=null
    private fun resetChat(){
        candidates=emptyList();dictated=null;awaiting=null;chatApp=null;selected=null
        ChatAccess.current?.cancel()
    }
    private fun followQuietly(){
        mark("تسليم الأمر")
        val id=conversation.answer(false)
        conversation.finishReply(now(),id)
        if(!conversation.active)end() else {sync();display("")}
    }
    private fun deliver(d:Dictation,p:Person){
        if(locked()){end();return}
        if(Actions.international(p.number)==null){answer(tr("محتاجة رقم دولي واضح", "I need a clear international number"));return}
        if(d.text.isEmpty()){
            val number=Actions.international(p.number)?:return
            try{
                val uri=android.net.Uri.parse("whatsapp://send?phone="+number)
                startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(d.app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                selected=p
                followQuietly()
            }catch(_:Exception){answer(tr("تعذّر فتح المحادثة", "Couldn't open the chat"))}
            return
        }
        val token=conversation.decode()
        sync()
        if(!openDictation(d,p){clicked->
            if(alive && generation==token){
                if(locked())end()
                else if(clicked)followQuietly()
                else answer(tr("راجع المسودة في واتساب. ما ضغطتش إرسال", "Check the draft in WhatsApp. I didn't press send"))
            }
        })answer(tr("مش قادرة أفتح واتساب على الرقم ده", "I can't open WhatsApp on that number"))
    }
    private fun chatCommand(raw:String):Boolean{
        val options=candidates
        val pending=dictated
        if(pending!=null){
            dictated=null;candidates=emptyList()
            val n=Spoken.normalized(raw)
            val chosen=when(n){
                "الاول","الاولاني","واحد","1","١"->options.getOrNull(0)
                "التاني","الثاني","اتنين","2","٢"->options.getOrNull(1)
                "التالت","الثالث","تلاتة","3","٣"->options.getOrNull(2)
                else->options.singleOrNull{Spoken.normalized(it.name)==n}
            }
            if(chosen==null)answer(tr("الاسم مش واضح، لغيت الإرسال", "The name isn't clear, I cancelled sending")) else deliver(pending,chosen)
            return true
        }
        val prior=awaiting
        awaiting=null
        val n=Actions.key(raw)
        val app=chatApp
        val contact=selected
        selected=null
        if(app!=null && contact!=null && prior==null){
            val body=QuickChat.followup(raw)
            if(body!=null){
                val msg=Dictation(contact.name.ifBlank{contact.number},body,app)
                if(QuickChat.allowed(msg))deliver(msg,contact) else answer(tr("راجع النص بنفسك", "Check the text yourself"))
                return true
            }
        }
        val target=if(app!=null && prior==null && !n.contains("وابع") && !n.contains("وارسل"))QuickChat.thread(raw) else null
        val d=if(target!=null)Dictation(target,"",app!!) else if(prior!=null){
            if(Spoken.normalized(raw) in setOf("لا","بلاش","الغاء","خلاص","الغي")){end();return true}
            if(Regex("""^(افتح|اتصل|كلم|ابعت|ارسل|الغ|بلاش|خلاص|لا |استني)""").containsMatchIn(n)){
                answer(tr("لغيت الإرسال", "I cancelled sending"));return true
            }
            prior.copy(text=raw)
        }else QuickChat.parse(raw,chatApp) ?: run{
            if(chatApp!=null && Regex("""^(?:ابعتي|ابعت|ارسلي|ارسل) ل[^:،]+$""").matches(n) && !n.contains("واتس")){
                awaiting=Dictation(raw.substringAfter(" ").drop(1).trim(),"",chatApp!!)
                answer(tr("أبعت إيه بالنص؟", "What exactly should I send?"),true)
                return true
            }
            return false
        }
        if(target==null && !QuickChat.allowed(d)){answer(tr("مش هبعت النص ده تلقائي. راجعه بنفسك", "I won't send that text by myself. Check it yourself"));return true}
        if(target==null)chatApp=d.app
        if(Actions.international(d.target)!=null){deliver(d,Person("",d.target));return true}
        if(checkSelfPermission(android.Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED){
            answer(tr("محتاجة إذن جهات الاتصال مرة واحدة من إعدادات Vee، أو قول الرقم", "I need contacts permission once in Vee settings, or say the number"));return true
        }
        val token=conversation.decode()
        sync()
        Thread{
            val people=runCatching{searchPeople(d.target)}.getOrDefault(emptyList())
            main.post{
                if(!alive || generation!=token)return@post
                if(locked()){end();return@post}
                when(people.size){
                    0->answer(tr("مش لاقية الاسم ده في جهات الاتصال", "I can't find that name in contacts"))
                    1->deliver(d,people.single())
                    2,3->{
                        candidates=people;dictated=d
                        answer(tr("تقصد مين؟ ", "Who do you mean? ")+people.mapIndexed{i,p->(i+1).toString()+" "+p.name+" آخره "+p.number.takeLast(3)}.joinToString("، "),true)
                    }
                    else->answer(tr("في أكتر من تلاتة بالاسم ده، قول الاسم كامل", "More than three people have that name, say the full name"))
                }
            }
        }.start()
        return true
    }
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
            "wakeOptIn","float" -> {
                listenForWake=prefs.getBoolean("wakeOptIn",false) && prefs.getBoolean("float",false)
                if(!listenForWake && !conversation.active) stopSelf()
            }
        }
    }
    override fun onCreate(){
        super.onCreate()
        current=this
        DeviceIndex.start(this)
        voice.start()
        prefs.registerOnSharedPreferenceChangeListener(preference)
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==PlanRunner.ACTION_CANCEL_PLAN){
            PlanRunner.cancel("المستخدم وقف الخطة من الإشعار")
            if(!started && !(prefs.getBoolean("wakeOptIn",false) && prefs.getBoolean("float",false))) stopSelf()
            return START_NOT_STICKY
        }
        val manual=intent?.action=="manual"
        listenForWake=prefs.getBoolean("wakeOptIn",false) && prefs.getBoolean("float",false)
        allowLocked=prefs.getBoolean("lockedWake",false)
        if(intent?.action=="stop" || (!manual && !listenForWake) ||
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            if(intent?.action=="stop" && PlanRunner.isActive()) PlanRunner.cancel("اتوقفت الخدمة")
            prefs.edit().putBoolean("wakeOptIn",false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if(!started){
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("wake","Hey Vee",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,2,Intent(this,WakeService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            startForeground(2,Notification.Builder(this,"wake").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(tr("Vee • استماع محلي", "Vee • listening on the phone")).setContentText(tr("تقدر توقف الميكروفون من هنا", "You can stop the mic from here")).setOngoing(true)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"إيقاف الميكروفون",stop).build()).build())
            started=true
            status="تجهيز الصوت المحلي…"
            worker.execute {
                try { listen() }
                catch(err:Throwable){
                    android.util.Log.e("VeeWake","Audio unavailable: "+err.javaClass.simpleName)
                    main.post { if(alive){
                        android.widget.Toast.makeText(this,"الصوت المحلي مش متاح، اكتب طلبك",android.widget.Toast.LENGTH_LONG).show()
                        prefs.edit().putBoolean("wakeOptIn",false).apply()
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
        if(locked()){caption="";return}
        caption=message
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
        measurement?.networkStart=now()
        display(tr("بجهّز الرد…", "Preparing the reply…"))
        Thread {
            val result=Cloud.ask(this,plan)
            main.post {
                if(!alive || conversation.generation!=token){result.discard();return@post}
                if(locked() || !Cloud.enabled(this) || callInProgress()){result.discard();end();return@post}
                measurement?.networkEnd=now()
                answer(result.text,cloud=result)
            }
        }.start()
    }
    fun begin(){
        if(Main.transcript!=null || Handoff.current!=null || TaskClock.request!=null)return
        if(!alive || callInProgress() || (locked() && !allowLocked))return
        voice.stop()
        understanding.clear()
        review=null

        measurement=null
        resetChat()
        beganLocked=locked()
        conversation.begin(if(beganLocked)ChatMode.ONE else defaultMode(),now())
        sync()
        if(!beganLocked) Bubble.running?.wake()
        display(if(captureReady) "سامعاك…  •  "+conversation.mode.label else "بجهّز الميكروفون…")
        main.removeCallbacks(timer)
        main.post(timer)
    }
    fun interrupt(){
        if(phase==Turn.DECODING)ChatAccess.current?.cancel()
        if(review!=null || Handoff.current!=null || TaskClock.request!=null){openReview();return}
        if(!conversation.active)return
        voice.stop()
        conversation.interrupt(now())
        sync()
        display(tr("سامعاك…", "Listening…"))
    }
    fun end(){
        measurement=null
        resetChat()
        if(conversation.active && phase==Turn.DECODING && TaskClock.request!=null)TaskClock.clear()
        voiceTicket?.let {Handoff.cancel(this,it)}
        voiceTicket=null
        voice.stop()
        conversation.cancel()
        understanding.clear()
        review=null

        main.removeCallbacks(timer)
        sync()
        caption=""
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
        if((voice.ready || cloud?.audio!=null || cloud?.pcm!=null) && prefs.getBoolean("voice",true) && currentStyle()!=Style.FOCUS){
            if(cloud!=null)voice.play(cloud,finished) else voice.say(text,finished)
            main.postDelayed({if(conversation.generation==id){voice.stop();finished()}},30000)
        } else {cloud?.discard();main.postDelayed({finished()},if(!wait && conversation.mode==ChatMode.ONE) 2400 else 0)}
    }
    private fun process(raw:String){
        if(!conversation.active || !alive)return
        if(locked() && !beganLocked){end();return}
        val text=Spoken.afterCall(raw)
        val norm=Spoken.normalized(text)
        if(text.isBlank() || norm in setOf("شكرا علي المشاهدة","اشتركوا في القناة")){
            if(beganLocked){end();return}
            answer(tr("مسمعتش بوضوح، ممكن تعيد؟", "I didn't hear clearly, can you say it again?"),true)
            return
        }
        if(PlanRunner.isActive() && PlanRunner.isVoiceCancel(text)){
            PlanRunner.cancel("المستخدم وقف الخطة بالصوت")
            answer(tr("وقّفت الخطة", "I stopped the plan"))
            return
        }
        if(Spoken.stop(text)){end();return}
        if(beganLocked || locked()){
            answer(if(Spoken.safeLocked(text)) respond(Decision.Run(Task(Skill.TIME))).text else "افتح القفل الأول واطلب تاني")
            return
        }
        if(Spoken.pause(text)){answer(tr("تمام، سامعاك", "OK, I'm listening"),true);return}
        Spoken.mode(text)?.let {
            understanding.clear()
            conversation.begin(it,now())
            answer(tr("وضع ", "Mode ")+it.label)
            return
        }
        val original=DeviceLanguage.clean(raw)
        if(Main.foreground && DeviceLanguage.appName(original)==null && !Spoken.safeLocked(original)){
            end()
            Main.transcript=Main.Companion.Heard(raw)
            return
        }
        if(!Main.foreground && prefs.getBoolean("directSend",false) && chatCommand(original))return
        if(Spoken.normalized(original) in setOf("شكرا","تسلمي","ميرسي")){answer(tr("العفو يا بيبو", "You're welcome, Bebo"));return}
        if(Skills.requested(original)){
            end()
            if(Main.foreground)runCatching{startActivity(Intent(this,SkillActivity::class.java).putExtra("command",original).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            else android.widget.Toast.makeText(this,"افتح مهاراتي والروتينات من إعدادات Vee",android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if(VisionText.requested(original)){
            end()
            if(Main.foreground)runCatching{startActivity(Intent(this,Vision::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            else android.widget.Toast.makeText(this,"افتح فهم الشاشة من إعدادات Vee أو شارك المحتوى معاها",android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val taskDraft=TaskDraft.parse(original,java.time.LocalDate.now())
        if(taskDraft!=null){
            understanding.clear()
            if(TaskClock.quick(this,taskDraft,original)){followQuietly();return}
            TaskClock.propose(taskDraft)
            voice.say("محتاجة تفاصيل التذكير، المسيني للمراجعة")
            val proposal=TaskClock.request
            val generationId=conversation.decode()
            sync()
            display(tr("اضغط لمراجعة التذكير في Vee خلال ٣٠ ثانية", "Tap to review the reminder in Vee within 30 seconds"))
            fun waitForReview(){
                if(!alive || conversation.generation!=generationId)return
                if(locked() || TaskClock.request!==proposal){end();return}
                main.postDelayed({waitForReview()},300)
            }
            waitForReview()
            return
        }
        val localInput=original
        val decision=decideLocal(understanding,localInput,now())
        val reply=handle(decision)
        val ticket=Handoff.current
        if(ticket!=null){
            voice.say("المسيني لمراجعة الطلب")
            voiceTicket=ticket
            conversation.decode()
            sync()
            display(tr("اضغط عشان تكمّل الطلب", "Tap to finish the request"))
            fun checkReview(){
                if(!alive || voiceTicket!==ticket || !conversation.active || phase!=Turn.DECODING)return
                if(Handoff.current!==ticket){end();return}
                if(locked()){end();return}
                main.postDelayed({checkReview()},250)
            }
            checkReview()
            return
        }
        if(decision.quiet(reply)){
            if(decision is Decision.Run && decision.task.skill==Skill.OPEN){
                chatApp=DeviceIndex.session.recent(now())
            }
            followQuietly()
        }else answer(reply.text,decision is Decision.Say && decision.waiting)
    }
    private fun onUtteranceReady(token:Int,ended:Long?=null){
        if(!alive || token!=conversation.generation || !conversation.active)return
        if(conversation.expire(now())){end();return}
        measurement=TurnTime(ended,now())
        conversation.decode()
        sync()
        display(tr("بفهم طلبك…", "Working out your request…"))
    }
    private fun handleAudio(token:Int,pcm:ShortArray,decoder:LocalDecoder,afterWake:Boolean=false){
        // Decode off the main thread. UI cancellation or locking invalidates the token.
        val guided=Main.foreground && !afterWake && !beganLocked
        val result=try { decoder.transcribe(pcm,live=true,guided=guided) } catch(_:Exception){""} catch(_:UnsatisfiedLinkError){""}
        main.post {
            if(!alive || generation!=token || phase!=Turn.DECODING)return@post
            if(callInProgress() || (locked() && !beganLocked)){ end();return@post }
            if(guided && !Main.foreground){end();return@post}
            measurement?.recognized=now()
            if(afterWake && !Spoken.addressed(result)){end();return@post}
            if(afterWake && Spoken.afterCall(result).isBlank()) begin()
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
    private fun canListen()=alive && Main.transcript==null && !paused && !callInProgress() &&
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
            runCatching{decoder.prepare()}
            Model(modelPath()).use { model ->
                Recognizer(model,rate.toFloat(),"""["hey v","hey vee","yeah v","ya v","yah v","ya fee","yeah fee","hey fee","[unk]"]""").use { recognizer ->
                    recognizer.setWords(true)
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
                                    if(phase==Turn.LISTEN) display(tr("سامعاك…", "Listening…"))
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
                            var lastSpeech=0L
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
                                    val result=JSONObject(recognizer.result)
                                    val words=result.optString("text").trim()
                                    val match=wakePattern.find(words)
                                    if(match!=null && time-lastWake>2400 && WakeCheck.confident(result,match.value)){
                                        lastWake=time
                                        val combined=match.range.last<words.lastIndex
                                        val audioCopy=if(combined) samples.take() else null
                                        val decodeToken=java.util.concurrent.atomic.AtomicInteger(-1)
                                        val ready=java.util.concurrent.CountDownLatch(1)
                                        main.post {
                                            try {
                                                if(alive && token==generation && canListen()){
                                                    begin()
                                                    if(combined && conversation.active){
                                                        onUtteranceReady(generation)
                                                        if(phase==Turn.DECODING) decodeToken.set(generation)
                                                    }
                                                }
                                            } finally {
                                                ready.countDown()
                                            }
                                        }
                                        if(audioCopy!=null){
                                            ready.await(500,java.util.concurrent.TimeUnit.MILLISECONDS)
                                            val actual=decodeToken.get()
                                            if(actual>=0) handleAudio(actual,audioCopy,decoder,true)
                                        }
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
                                if(rms>threshold && (!talking || time-becameActive>260)){
                                    if(onset<0)onset=time
                                    lastSpeech=time
                                    voiced++
                                    silence=0
                                } else {
                                    if(!talking && onset<0) noise=(noise*.94+.06*rms).coerceIn(35.0,600.0)
                                    silence++
                                }
                                if(talking && voiced>=4 && silence==0){
                                    val nextToken=java.util.concurrent.atomic.AtomicInteger(token)
                                    val ready=java.util.concurrent.CountDownLatch(1)
                                    main.post {
                                        try {
                                            if(alive && generation==token) interrupt()
                                            nextToken.set(generation)
                                        } finally {
                                            ready.countDown()
                                        }
                                    }
                                    ready.await(500,java.util.concurrent.TimeUnit.MILLISECONDS)
                                    // Keep speech onset over the transition into the listening turn.
                                    activeId=nextToken.get()
                                    continue
                                }
                                if(voiced<3 && silence>4){onset=-1;voiced=0}
                                if(!talking && voiced>=3 && (silence>=9 || time-onset>=10800)){
                                    val length=((time-onset+300)*16).toInt()
                                    val clip=samples.take(length)
                                    val ended=lastSpeech
                                    val decodeToken=java.util.concurrent.atomic.AtomicInteger(-1)
                                    val ready=java.util.concurrent.CountDownLatch(1)
                                    main.post {
                                        try {
                                            if(alive && token==conversation.generation && conversation.active){
                                                onUtteranceReady(token,ended)
                                                if(phase==Turn.DECODING) decodeToken.set(generation)
                                            }
                                        } finally {
                                            ready.countDown()
                                        }
                                    }
                                    ready.await(500,java.util.concurrent.TimeUnit.MILLISECONDS)
                                    val actual=decodeToken.get()
                                    if(actual>=0) handleAudio(actual,clip,decoder)
                                    samples.clear()
                                    onset=-1;voiced=0;silence=0
                                    // Drain stale buffered frames without stopping/restarting AudioRecord.
                                    if(canListen()){
                                        var drained=0
                                        while(drained<40 && canListen()){
                                            val n=audio.read(buffer,0,buffer.size,AudioRecord.READ_NON_BLOCKING)
                                            if(n<=0) break
                                            drained++
                                        }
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
        resetChat()
        review=null
        alive=false
        main.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(preference)
        current=null
        voice.close()
        Bubble.running?.engaged(false)
        status="";phase=Turn.IDLE;caption=""
        super.onDestroy()
    }
}
