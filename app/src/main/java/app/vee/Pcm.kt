package app.vee

import android.media.*
import android.os.SystemClock
import java.io.InputStream

internal fun playPcm(input:InputStream,current:()->Boolean,first:()->Unit):Boolean{
    var frames=0
    var track:AudioTrack?=null
    try{
        val format=AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val audio=AudioTrack.Builder().setAudioFormat(format)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setBufferSizeInBytes(maxOf(8192,AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT))).build()
        track=audio
        val data=ByteArray(2048)
        var carry=0
        audio.play()
        while(current() && frames<16000*45){
            val n=input.read(data,carry,data.size-carry)
            if(n<0 || !current())break
            val bytes=n+carry
            val size=bytes and -2
            var pos=0
            while(pos<size && current()){
                val written=audio.write(data,pos,size-pos)
                check(written>0)
                if(frames==0)first()
                frames+=written/2;pos+=written
            }
            carry=bytes-size
            if(carry==1)data[0]=data[size]
        }
        val deadline=SystemClock.elapsedRealtime()+1500
        while(current() && audio.playbackHeadPosition<frames && SystemClock.elapsedRealtime()<deadline)Thread.sleep(15)
    }catch(_:Exception){}finally{
        runCatching{track?.pause();track?.flush()}
        runCatching{track?.release()}
        runCatching{input.close()}
    }
    return frames>0
}
