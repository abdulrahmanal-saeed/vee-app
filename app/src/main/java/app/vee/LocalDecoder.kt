package app.vee

import android.content.Context
import java.io.File

/** One decoder per worker. Serialize model installation across microphone and picked audio. */
class LocalDecoder(private val context:Context):AutoCloseable {
    companion object {private val installLock=Any()}
    private var ptr=0L
    private external fun open(path:String):Long
    private external fun decode(handle:Long,samples:ShortArray,shortContext:Boolean,guided:Boolean):ByteArray?
    private external fun release(handle:Long)
    fun prepare(){
            if(ptr==0L){
                System.loadLibrary("vee_local")
                val path=File(context.noBackupFilesDir,"ggml-base-q5_1.bin")
                synchronized(installLock){
                    if(path.length()!=59707625L){
                        val pending=File(path.parent,"model.partial")
                        context.assets.open(path.name).use { src -> pending.outputStream().use { out -> src.copyTo(out) } }
                        check(pending.length()==59707625L && pending.renameTo(path))
                    }
                }
                ptr=open(path.absolutePath)
                check(ptr!=0L)
            }
    }
    fun transcribe(samples:ShortArray,live:Boolean=false,guided:Boolean=false):String {
        try{
            prepare()
            val quick=live && !guided && samples.size<=96000 && context.prefs.getBoolean("quickDecode",true) &&
                !context.prefs.getBoolean("directSend",false)
            fun run(short:Boolean)=decode(ptr,samples,short,guided)?.toString(Charsets.UTF_8)?.trim().orEmpty()
            val answer=run(quick)
            return if(quick && answer.isBlank())run(false) else answer
        } finally {samples.fill(0)}
    }
    override fun close(){ if(ptr!=0L) release(ptr);ptr=0L }
}
