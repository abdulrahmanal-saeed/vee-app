package app.vee

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.*
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.view.WindowManager
import androidx.compose.runtime.*

/** One explicit system grant, a single frame and no file or network output. */
object SingleFrame {
    var image by mutableStateOf<Bitmap?>(null)
    var status by mutableStateOf("")
    var active by mutableStateOf(false)
    var until=0L
    var token=0L
    fun expired(key:Long)=key!=token || !active
    fun clear(){
        token++
        active=false
        image=null
        status=""
    }
}
class ScreenGrab:Service(){
    private val handler=Handler(Looper.getMainLooper())
    private var projection:MediaProjection?=null
    private var display:VirtualDisplay?=null
    private var reader:ImageReader?=null
    private var stopped=false
    private var key=0L
    private val callback=object:MediaProjection.Callback(){
        override fun onStop(){finishFrame(null,"انتهت المشاركة قبل الالتقاط")}
    }
    override fun onBind(intent:Intent?)=null
    @Suppress("DEPRECATION")
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="cancel"){finishFrame(null,"اتلغت المشاركة");return START_NOT_STICKY}
        if(projection!=null)return START_NOT_STICKY
        key=intent?.getLongExtra("token",-1L)?:-1
        try{
            check(!SingleFrame.expired(key))
            val grant=requireNotNull(intent?.getParcelableExtra<Intent>("grant"))
            val nm=getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("frame","مشاركة لقطة واحدة",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,771,Intent(this,ScreenGrab::class.java).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,"frame").setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Vee • لقطة واحدة").setContentText("المس للإلغاء").setContentIntent(stop).setOngoing(true).build()
            if(Build.VERSION.SDK_INT>=29)startForeground(771,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(771,notification)
            val mp=getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK,grant)!!
            projection=mp
            mp.registerCallback(callback,handler)
            val size=Point()
            val wm=getSystemService(WindowManager::class.java)
            if(Build.VERSION.SDK_INT>=30)wm.maximumWindowMetrics.bounds.let{size.set(it.width(),it.height())}
            else wm.defaultDisplay.getRealSize(size)
            val scale=minOf(1f,2304f/maxOf(size.x,size.y))
            val w=(size.x*scale).toInt()
            val h=(size.y*scale).toInt()
            val sink=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2)
            reader=sink
            // Give the user time to return to the selected app. Never accept another frame.
            handler.postDelayed({
                if(stopped || SingleFrame.expired(key) || getSystemService(KeyguardManager::class.java).isDeviceLocked){
                    finishFrame(null,"اتلغى الالتقاط");return@postDelayed
                }
                try{
                    sink.setOnImageAvailableListener({source->
                        if(stopped)return@setOnImageAvailableListener
                        if(SingleFrame.expired(key) || getSystemService(KeyguardManager::class.java).isDeviceLocked){
                            finishFrame(null,"اتلغى الالتقاط")
                            return@setOnImageAvailableListener
                        }
                        val result=runCatching {
                            source.acquireLatestImage()?.use {frame->
                                val plane=frame.planes[0]
                                val stride=plane.rowStride
                                require(plane.pixelStride==4)
                                val pixels=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                                val data=java.nio.ByteBuffer.allocateDirect(w*h*4)
                                val buffer=plane.buffer
                                for(row in 0 until h){
                                    buffer.limit(row*stride+w*4)
                                    buffer.position(row*stride)
                                    data.put(buffer)
                                }
                                data.flip()
                                pixels.copyPixelsFromBuffer(data)
                                pixels
                            }
                        }.getOrNull()
                        if(result!=null)finishFrame(result,"انتهت المشاركة • راجع اللقطة")
                        else finishFrame(null,"مفيش صورة متاحة")
                    },handler)
                    display=mp.createVirtualDisplay("Vee One Frame",w,h,resources.displayMetrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,sink.surface,null,handler)
                }catch(_:Exception){finishFrame(null,"الشاشة مش متاحة")}
            },2500)
            handler.postDelayed({finishFrame(null,"انتهت مهلة اللقطة")},10000)
        }catch(_:Exception){finishFrame(null,"تعذّرت مشاركة الشاشة")}
        return START_NOT_STICKY
    }
    private fun finishFrame(bitmap:Bitmap?,message:String){
        if(stopped)return
        stopped=true
        handler.removeCallbacksAndMessages(null)
        runCatching{display?.release()}
        runCatching{reader?.close()}
        runCatching{projection?.unregisterCallback(callback);projection?.stop()}
        if(!SingleFrame.expired(key)){
            val locked=getSystemService(KeyguardManager::class.java).isDeviceLocked
            SingleFrame.until=SystemClock.elapsedRealtime()+60000
            SingleFrame.active=false
            SingleFrame.status=if(locked)"اتلغت اللقطة مع القفل" else message
            SingleFrame.image=if(locked)null else bitmap
            Handler(Looper.getMainLooper()).postDelayed({
                if(key==SingleFrame.token && SingleFrame.image!=null)SingleFrame.clear()
            },60000)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy(){finishFrame(null,"المشاركة وقفت");super.onDestroy()}
}
