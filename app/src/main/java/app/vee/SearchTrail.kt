package app.vee

/** A reviewed search gets a fixed queue. Never revisit an app or extend the deadline. */
class SearchTrail(primary:String,candidates:List<String>){
    private val pending=ArrayDeque(if(valid(primary,candidates))candidates else emptyList())
    val available get()=pending.isNotEmpty()
    var attempts=0
        private set
    fun take(allowed:(String)->Boolean):String?{
        while(pending.isNotEmpty()){
            val id=pending.removeFirst()
            if(allowed(id)){
                attempts++
                return id
            }
        }
        return null
    }
    companion object{
        fun valid(primary:String,candidates:List<String>)=candidates.size<=2 &&
            (listOf(primary)+candidates).distinct().size==candidates.size+1 &&
            (listOf(primary)+candidates).all{CrossPlan.permitted(it)}
    }
}
