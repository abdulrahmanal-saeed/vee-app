package app.vee

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.*
import androidx.compose.runtime.*
import java.util.Locale

class Voice(private val context:Context){
    companion object {
        var lastSource by mutableStateOf("")
            private set
        private val clips=mutableMapOf<String,ByteArray>()
    }
    var onAudio:(()->Unit)?=null
    private val handler=Handler(Looper.getMainLooper())
    private var engine:TextToSpeech?=null
    private var closed=false
    @Volatile private var serial=0
    private var finished:(()->Unit)?=null
    var options by mutableStateOf<List<String>>(emptyList())
        private set
    private var installed=listOf<android.speech.tts.Voice>()
    var speaking by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var status by mutableStateOf(tr("بجهّز الصوت…", "Getting the voice ready…"))
        private set

    fun start(pkg:String?=null){
        engine=TextToSpeech(context,{ result ->
            handler.post {
                if(closed) return@post
                val tts=engine ?: return@post
                if(result==TextToSpeech.SUCCESS){
                    val arabic=tts.voices.orEmpty().filter {
                        it.locale.language=="ar" && !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                    }.sortedByDescending { (if(it.locale.country=="EG") 1000 else 0)+it.quality }
                    installed=arabic
                    options=arabic.map { it.name }
                    val voice=arabic.firstOrNull { tts.setVoice(it)==TextToSpeech.SUCCESS }
                    if(voice!=null){
                        tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                            override fun onStart(id:String?)=update(id,true)
                            override fun onDone(id:String?)=update(id,false)
                            override fun onError(id:String?)=update(id,false,true)
                        })
                        ready=true
                        status=tr("صوت الجهاز • ", "Phone voice • ")+voice.locale.toLanguageTag()
                        android.util.Log.i("VeeVoice","Ready: "+voice.locale.toLanguageTag())
                        return@post
                    }
                }
                tts.shutdown()
                engine=null
                when(pkg){
                    null -> start("com.google.android.tts")
                    "com.google.android.tts" -> start("com.samsung.SMT")
                    else -> status=tr("نزّل صوت عربي من إعدادات تحويل النص لكلام على الجهاز", "Install an Arabic voice in the phone's text-to-speech settings")
                }
            }
        },pkg)
    }
    private fun update(id:String?,active:Boolean,error:Boolean=false){
        handler.post {
            if(!closed && id==serial.toString()){
                speaking=active
                if(active){lastSource="صوت الجهاز";onAudio?.invoke()}
                if(!active){val callback=finished;finished=null;callback?.invoke()}
                if(error) status=tr("تعذّر تشغيل الصوت العربي", "Couldn't play the Arabic voice")
                android.util.Log.i("VeeVoice",if(error) "Error" else if(active) "Playing" else "Done")
            }
        }
    }
    fun say(text:String,done:(()->Unit)?=null){
        val phrase=PublicPhrases.key(text)
        if(phrase==null || !Cloud.publicVoice(context)){local(text,done);return}
        stop()
        val id=serial
        speaking=true
        fun speak(bytes:ByteArray){
            play(CloudReply(text,generated=true,pcm=bytes.inputStream()),done)
        }
        clips[phrase]?.let { speak(it);return }
        Thread {
            val clip=Cloud.publicClip(context,phrase)
            val data=clip?.pcm?.use { it.readBytes() }
            handler.post {
                if(id!=serial || closed)return@post
                if(data==null || !Cloud.publicVoice(context)){
                    speaking=false
                    local(text,done)
                }else{
                    clips[phrase]=data
                    speak(data)
                }
            }
        }.start()
    }
    private fun local(text:String,done:(()->Unit)?=null){
        if(!ready || !context.prefs.getBoolean("voice",true)){ done?.invoke(); return }
        val selected=context.prefs.getString("ttsName","")
        // English app language: read a reply with no Arabic letters in an English voice.
        if(Lang.english && text.none { it in '\u0600'..'\u06FF' }) engine?.setLanguage(Locale.US)
        else (installed.firstOrNull { it.name==selected } ?: installed.firstOrNull())?.let {engine?.voice=it}
        engine?.setSpeechRate(context.prefs.getFloat("speechRate",1f))
        finished=done
        val id=(++serial).toString()
        if(engine?.speak(text,TextToSpeech.QUEUE_FLUSH,null,id)!=TextToSpeech.SUCCESS) update(id,false,true)
    }
    private var player:android.media.MediaPlayer?=null
    private var streaming:CloudReply?=null
    fun play(reply:CloudReply,done:(()->Unit)?=null){
        if(closed || !context.prefs.getBoolean("voice",true)){reply.discard();done?.invoke();return}
        if(reply.pcm!=null){
            stop()
            val id=serial
            streaming=reply
            speaking=true
            Thread{
                val played=playPcm(reply.pcm,{serial==id}){handler.post{if(id==serial){lastSource="ElevenLabs • Flash";onAudio?.invoke()}}}
                handler.post{
                    if(id==serial){
                        streaming=null;speaking=false
                        if(!played)local(reply.text,done) else done?.invoke()
                    }
                }
            }.start()
            return
        }
        val bytes=reply.audio
        if(bytes==null){local(reply.text,done);return}
        if(!context.prefs.getBoolean("voice",true)){done?.invoke();return}
        stop()
        val id=serial
        val mp=android.media.MediaPlayer()
        player=mp
        speaking=true
        fun finish(failed:Boolean){
            if(id!=serial || player!==mp)return
            stop()
            if(failed)local(reply.text,done) else done?.invoke()
        }
        try{
            mp.setDataSource(object:android.media.MediaDataSource(){
                override fun getSize()=bytes.size.toLong()
                override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int {
                    if(position<0 || position>=bytes.size)return -1
                    val count=minOf(size,bytes.size-position.toInt())
                    bytes.copyInto(buffer,offset,position.toInt(),position.toInt()+count)
                    return count
                }
                override fun close(){bytes.fill(0)}
            })
            mp.setOnPreparedListener {if(id==serial){it.start();lastSource="OpenAI • Nova";onAudio?.invoke()}}
            mp.setOnCompletionListener {finish(false)}
            mp.setOnErrorListener {_,_,_->finish(true);true}
            mp.prepareAsync()
        }catch(_:Exception){finish(true)}
    }
    fun stop(){
        serial++
        streaming?.discard();streaming=null
        player?.release();player=null
        finished=null
        speaking=false
        engine?.stop()
    }
    fun close(){
        closed=true
        stop()
        engine?.shutdown()
        engine=null
    }
}

