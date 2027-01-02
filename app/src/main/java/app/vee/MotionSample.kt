package app.vee

/** Main-thread counter of scheduled callbacks. No per-frame storage or disk writes. */
class MotionSample {
    data class Report(val count:Int,val late:Int,val worst:Long,val work:Long)
    private var due=-1L
    private var count=0
    private var late=0
    private var worst=0L
    private var work=0L
    fun pause(){due=-1L}
    fun arrive(time:Long){
        if(due<0)return
        val lag=(time-due).coerceAtLeast(0L)
        due=-1L
        count++
        if(lag>=24)late++
        worst=maxOf(worst,lag)
    }
    fun schedule(start:Long,end:Long,period:Long){
        work=maxOf(work,end-start)
        due=start+period
    }
    fun report()=Report(count,late,worst,work)
    fun reset(){
        pause()
        count=0
        late=0
        worst=0
        work=0
    }
    companion object { val bubble=MotionSample() }
}
