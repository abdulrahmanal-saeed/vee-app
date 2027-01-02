package app.vee

/** Reserve half a display interval for vsync alignment, drop overdue ticks. */
object BubblePace {
    fun delay(period:Long,work:Long,hz:Float):Long{
        val rate=if(hz in 24f..240f)hz else 60f
        return (period-work.coerceIn(0L,period)-(500f/rate).toLong()).coerceAtLeast(0L)
    }
}
