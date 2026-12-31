package app.vee

import android.content.Context
import android.hardware.*
import android.os.SystemClock
import kotlin.math.*

/**
 * The behaviours lab's phone sensors for Vee:
 * - Gyro parallax: TYPE_GAME_ROTATION_VECTOR (no compass) gives the tilt; [tx]/[ty] go -1..1 with a soft spring,
 *   and the rest position slowly follows how you hold the phone.
 * - Shake: TYPE_ACCELEROMETER; |a| - g above 12 m/s² twice within 500 ms is a shake.
 * Listen only while Vee is on screen: call [start] and [stop] with her visibility.
 */
internal class VeeMotion(context:Context,private val onShake:(()->Unit)?):SensorEventListener {
    private val sensors=context.getSystemService(SensorManager::class.java)
    @Volatile var tx=0f; private set
    @Volatile var ty=0f; private set
    private var baseRoll=Float.NaN; private var basePitch=0f
    private val matrix=FloatArray(9); private val angles=FloatArray(3)
    private var lastMag=0f; private val peaks=ArrayDeque<Long>(); private var lastShake=0L
    private var on=false

    fun start(tilt:Boolean){
        if(on) stop()
        val s=sensors ?: return
        if(tilt) s.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { s.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }
        if(onShake!=null) s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { s.registerListener(this,it,SensorManager.SENSOR_DELAY_UI) }
        on=true
    }
    fun stop(){
        if(!on) return
        sensors?.unregisterListener(this)
        on=false; tx=0f; ty=0f; baseRoll=Float.NaN
    }

    override fun onSensorChanged(e:SensorEvent){
        when(e.sensor.type){
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(matrix,e.values)
                SensorManager.getOrientation(matrix,angles)
                val pitch=angles[1]; val roll=angles[2]
                if(baseRoll.isNaN()){ baseRoll=roll; basePitch=pitch }
                baseRoll+=(roll-baseRoll)*.01f; basePitch+=(pitch-basePitch)*.01f
                val nx=((roll-baseRoll)/.35f).coerceIn(-1f,1f); val ny=((pitch-basePitch)/.35f).coerceIn(-1f,1f)
                tx+=(nx-tx)*.15f; ty+=(ny-ty)*.15f
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val v=e.values
                val mag=abs(sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])-9.81f)
                val now=SystemClock.uptimeMillis()
                if(mag>12f && lastMag<=12f){
                    while(peaks.isNotEmpty() && now-peaks.first()>500) peaks.removeFirst()
                    peaks.addLast(now)
                    if(peaks.size>=2 && now-lastShake>1500){ lastShake=now; peaks.clear(); onShake?.invoke() }
                }
                lastMag=mag
            }
        }
    }
    override fun onAccuracyChanged(s:Sensor?,a:Int){}
}
