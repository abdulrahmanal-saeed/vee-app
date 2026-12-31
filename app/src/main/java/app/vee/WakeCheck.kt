package app.vee

import org.json.JSONObject

object WakeCheck {
    // A partial phonetic match in a long background utterance must not start a command.
    fun confident(result:JSONObject,phrase:String):Boolean{
        val list=result.optJSONArray("result")?:return false
        val pair=phrase.split(' ')
        if(pair.size!=2)return false
        for(i in 0 until minOf(2,list.length()-1)){
            val a=list.optJSONObject(i)?:return false
            val b=list.optJSONObject(i+1)?:return false
            if(a.optString("word")!=pair[0] || b.optString("word")!=pair[1])continue
            val span=b.optDouble("end")-a.optDouble("start")
            val conf=minOf(a.optDouble("conf"),b.optDouble("conf"))
            return span in 0.16..1.65 && conf>=0.80
        }
        return false
    }
}
