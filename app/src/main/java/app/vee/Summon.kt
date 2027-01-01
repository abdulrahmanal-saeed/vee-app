package app.vee

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the floating Vee goes when she is called: one square, centred on the free part of the screen.
 * The dot has no background, so the square holds only Vee herself.
 * Pure math so it can be tested on the JVM.
 */
object Summon {
    /** Share of the shorter free side that the summoned Vee fills. */
    const val FILL = .5f
    /** Render at this share of the on-screen size and let the compositor scale up: less GPU work and heat. */
    const val RENDER = .75f

    data class Box(val size:Int,val left:Int,val top:Int)

    /** [width] and [height] are the overlay's usable area, [keyboard] the keyboard's height inside it. */
    fun box(width:Int,height:Int,keyboard:Int,dot:Int):Box {
        val free=max(1,height-max(0,keyboard))
        val side=max(dot,min(dot*4,(min(width,free)*FILL).roundToInt()))
        val left=((width-side)/2f).roundToInt().coerceAtLeast(0)
        val top=((free-side)/2f).roundToInt().coerceAtLeast(0)
        return Box(side,left,top)
    }

    /** Pixel size of the GL buffer for a summoned Vee of [side] pixels. */
    fun render(side:Int,dot:Int)=max(dot,(side*RENDER).roundToInt())

    /** Linear step between two values, for the grow and shrink frames. */
    fun mix(a:Float,b:Float,f:Float)=a+(b-a)*f

    /** Stay big while a voice turn or the tap-to-talk sheet is open, and for a short moment after. */
    fun shouldRelease(active:Boolean,now:Long,since:Long,quietSince:Long):Boolean =
        !active && quietSince>0 && now-quietSince>=900 && now-since>=1500
}
