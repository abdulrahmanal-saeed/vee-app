package app.vee

import android.content.Context
import java.io.File

/** Called only on the recognizer worker. Keep one context per active service. */
class LocalDecoder(private val context:Context):AutoCloseable {
    private var ptr=0L
    private external fun open(path:String):Long
    private external fun decode(handle:Long,samples:ShortArray):ByteArray?
    private external fun release(handle:Long)
    fun transcribe(samples:ShortArray):String {
        try {
            if(ptr==0L){
                System.loadLibrary("vee_local")
                val path=File(context.noBackupFilesDir,"ggml-base-q5_1.bin")
                if(path.length()!=59707625L){
                    val pending=File(path.parent,"model.partial")
                    context.assets.open(path.name).use { src -> pending.outputStream().use { out -> src.copyTo(out) } }
                    check(pending.length()==59707625L && pending.renameTo(path))
                }
                ptr=open(path.absolutePath)
                check(ptr!=0L)
            }
            return decode(ptr,samples)?.toString(Charsets.UTF_8)?.trim().orEmpty()
        } finally {samples.fill(0)}
    }
    override fun close(){ if(ptr!=0L) release(ptr);ptr=0L }
}
