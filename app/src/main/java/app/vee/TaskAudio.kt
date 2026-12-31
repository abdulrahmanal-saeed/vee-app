package app.vee

import android.content.Context
import android.media.*
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.nio.ByteOrder

/** Decode only the user-picked clip. Native recognizer accepts 0.2 to 20 seconds at 16 kHz. */
private suspend fun transcribeClip(c:Context,uri:Uri):String {
    require(uri.scheme=="content")
    val extractor=MediaExtractor()
    val pcm=ShortArray(320000)
    var count=0
    try {
        extractor.setDataSource(c,uri,null)
        val index=(0 until extractor.trackCount).first{
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        }
        extractor.selectTrack(index)
        val input=extractor.getTrackFormat(index)
        val codec=MediaCodec.createDecoderByType(requireNotNull(input.getString(MediaFormat.KEY_MIME)))
        try{
            codec.configure(input,null,null,0)
            codec.start()
            val info=MediaCodec.BufferInfo()
            var ended=false
            var phase=0
            val until=SystemClock.elapsedRealtime()+25000
            while(count<pcm.size){
                currentCoroutineContext().ensureActive()
                check(SystemClock.elapsedRealtime()<until)
                val slot=if(ended)-1 else codec.dequeueInputBuffer(5000)
                if(slot>=0){
                    val dst=requireNotNull(codec.getInputBuffer(slot))
                    val len=extractor.readSampleData(dst,0)
                    if(len<0){
                        codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ended=true
                    }else{
                        codec.queueInputBuffer(slot,0,len,extractor.sampleTime,0)
                        extractor.advance()
                    }
                }
                val out=codec.dequeueOutputBuffer(info,5000)
                if(out<0)continue
                try{
                    if(info.size>0){
                        val fmt=codec.getOutputFormat(out)
                        val rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        require(rate in 8000..192000 && channels in 1..8)
                        require(!fmt.containsKey(MediaFormat.KEY_PCM_ENCODING) || fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT)
                        val data=requireNotNull(codec.getOutputBuffer(out)).order(ByteOrder.nativeOrder()).asShortBuffer()
                        while(data.remaining()>=channels && count<pcm.size){
                            var sum=0
                            repeat(channels){sum+=data.get().toInt()}
                            phase+=16000
                            while(phase>=rate && count<pcm.size){
                                pcm[count++]=(sum/channels).toShort()
                                phase-=rate
                            }
                        }
                    }
                }finally{codec.releaseOutputBuffer(out,false)}
                if((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break
            }
        }finally{codec.release()}
        require(count>=3200)
        return LocalDecoder(c).use { it.transcribe(pcm.copyOf(count)) }
    }finally{
        pcm.fill(0)
        extractor.release()
    }
}

@Composable fun Main.TaskAudio(){
    var text by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri==null)return@rememberLauncherForActivityResult
        busy=true
        text=""
        scope.launch{
            try{
                val result=withContext(Dispatchers.IO){transcribeClip(applicationContext,uri)}
                text=if(Signals.sensitive(result))"النص ممكن يحتوي بيانات حساسة" else result.ifBlank{"مفيش كلام واضح"}
            }catch(e:CancellationException){throw e}
             catch(_:Exception){text="تعذّر قراءة الصوت. جرّب ملف صوت متاح على الجهاز"}
             catch(_:UnsatisfiedLinkError){text="التفريغ المحلي مش متاح"}
            finally{busy=false}
        }
    }
    TextButton(enabled=!busy,onClick={pick.launch(arrayOf("audio/*"))}){
        Text(if(busy)"بفرّغ محليًا…" else "اختار صوت للتفريغ محليًا • أول ٢٠ ثانية")
    }
    if(text.isNotBlank()){
        Text(text)
        TextButton(onClick={text=""}){Text("إخفاء النص")}
    }
}
