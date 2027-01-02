package app.vee

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.Executors

object WindowReader {
    private val worker by lazy { Executors.newSingleThreadExecutor { job -> Thread(job,"VeeWindow").apply { priority=Thread.MIN_PRIORITY } } }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    fun available(c:Context)=Build.VERSION.SDK_INT>=34 && ToolCatalog.available(c,"screenshot_take") &&
        ToolCatalog.available(c,"get_screen_info") && Domain.VISION !in SkillClock.off(c) && TaskClock.unlocked(c)
    fun read(c:ChatAccess,pkg:String,window:Int,valid:()->Boolean,compare:Boolean=false,fast:Boolean=false,done:(WindowRead)->Unit){
        if(Build.VERSION.SDK_INT<34 || !available(c) || !CrossPlan.permitted(pkg) || pkg in c.book().excluded ||
            !valid()){done(WindowRead(emptyList(),emptyList(),0,0));return}
        capture(c,window,valid,compare,fast,done)
    }
    @RequiresApi(34)
    private fun capture(c:ChatAccess,window:Int,valid:()->Boolean,compare:Boolean,fast:Boolean,done:(WindowRead)->Unit){
        val requested=android.os.SystemClock.uptimeMillis()
        fun failed(){if(valid())done(WindowRead(emptyList(),emptyList(),0,0))}
        try{
            c.takeScreenshotOfWindow(window,c.mainExecutor,object:AccessibilityService.TakeScreenshotCallback{
                override fun onFailure(errorCode:Int){failed()}
                override fun onSuccess(s:AccessibilityService.ScreenshotResult){
                    val buffer=s.hardwareBuffer
                    if(!valid() || !available(c) || buffer.width.toLong()*buffer.height>6_000_000L){
                        buffer.close()
                        failed()
                        return
                    }
                    worker.execute{
                        val result=runCatching {
                            if(!available(c))return@runCatching null
                            val hw=Bitmap.wrapHardwareBuffer(buffer,s.colorSpace) ?: return@runCatching null
                            val bitmap=try{hw.copy(Bitmap.Config.ARGB_8888,false)}finally{hw.recycle()}
                                ?: return@runCatching null
                            try{
                                val frame=if(fast)WindowRead(emptyList(),emptyList(),bitmap.width,bitmap.height)
                                    else LocalFrame.analyze(c.applicationContext,bitmap)
                                if(compare)frame.copy(pixels=LocalFrame.fingerprint(bitmap),taken=requested) else frame
                            }finally{bitmap.recycle()}
                        }.getOrNull()
                        buffer.close()
                        main.post{
                            if(valid() && available(c)){
                                if(result==null)failed() else done(result)
                            }
                        }
                    }
                }
            })
        }catch(_:Exception){failed()}
    }
}

@Composable fun VisualConsent(on:Boolean,change:(Boolean)->Unit){
    val c=LocalContext.current
    if(WindowReader.available(c)){
        TextButton(onClick={change(!on)}){
            Text(if(on)"✓ التحليل البصري مفعّل للطلب ده • إلغاء" else "استخدمي الرؤية لو العناصر مش واضحة")
        }
        if(on)Text("بموافقتك هقرأ لحد لقطتين من نوافذ التطبيقات المعروضة للطلب ده على الجهاز بس. مفيش حفظ أو إرسال للصور. الضغط على رمز مرسوم محتاج تفويض منفصل.",color=LocalVeeColors.current.muted)
    }
}
