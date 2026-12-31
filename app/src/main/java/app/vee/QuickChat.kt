package app.vee

data class Dictation(val target:String,val text:String,val app:String)
object QuickChat{
    fun parse(raw:String,current:String?):Dictation?{
        val s=raw.trim()
        val clean=Actions.key(s)
        val chain=Regex("""^(?:افتحي|افتح|افتحيلي) +(الواتساب|واتساب|واتس اب|الواتس اب|واتساب بيزنس|واتس بيزنس|whatsapp) +و((?:كلمي|ابعتي|ابعت|ارسلي|ارسل) .+)$""").matchEntire(clean)
        if(chain!=null){
            val app=if(chain.groupValues[1].contains("بيزنس"))Messenger.BUSINESS.pkg else Messenger.PERSONAL.pkg
            return parse(s.substring(chain.groups[2]!!.range),app)?.takeIf{it.app==app}
        }
        if(current in Messenger.entries.map{it.pkg}){
            val both=Regex("""^(?:كلمي|كلم|افتحي شات|افتح شات) +(.+?) +و(?:ابعتي|ابعت|ارسلي|ارسل) +(?:(?:له|لها|ليه|ليها) +)?(?:بالنص +)?(.+)$""").matchEntire(clean)
            if(both!=null)return Dictation(s.substring(both.groups[1]!!.range),s.substring(both.groups[2]!!.range),current!!)
        }
        if(!Regex("""^(?:ابعتي|ابعت|ارسلي|ارسل|send) """).containsMatchIn(clean))return null
        if(Regex("""^(?:ابعتي|ابعت|ارسلي|ارسل|send) (?:ايميل|email|بريد|sms) """).containsMatchIn(clean))return null
        val named=Actions.parse(s)
        if(named?.op==Operation.CHAT && named.app.isNotEmpty() && named.target.isNotBlank() && named.body.isNotBlank()){
            if(named.alias.isNotEmpty())return null
            return Dictation(named.target,named.body,named.app)
        }
        if(current !in Messenger.entries.map{it.pkg})return null
        val parts=Regex("""^(?:ابعتي|ابعت|ارسلي|ارسل|send) +(?:رسالة |رساله |message )?(?:الي |ل|to )?(.+?)(?:[:،] *| +(?:بالنص|قوليله|قوليلها|قوله|قولها|ان|saying|text) +)(.+)$""").matchEntire(clean)?:return null
        return Dictation(s.substring(parts.groups[1]!!.range).trim(),s.substring(parts.groups[2]!!.range),current!!)
    }
    fun thread(raw:String):String?{
        val m=Regex("""^(?:كلمي|كلم|افتحي شات|افتح شات|افتحي محادثة|افتح محادثة) +(?:مع +)?(.+)$""").matchEntire(Actions.key(raw))?:return null
        return raw.substring(m.groups[1]!!.range).trimEnd('.','؟','!').takeIf{it.isNotBlank() && !it.contains(" وابع")}
    }
    fun followup(raw:String):String?{
        val m=Regex("""^(?:ابعتي|ابعت|ارسلي|ارسل) +(?:له|لها|ليه|ليها) +(?:بالنص +)?(.+)$""").matchEntire(Actions.key(raw))?:return null
        return raw.substring(m.groups[1]!!.range)
    }
    fun allowed(d:Dictation)=d.target.isNotBlank() && d.text.isNotBlank() && d.text.length<=500 &&
        !VisionText.sensitive(d.text) && !Regex("""[\p{Cc}\u202a-\u202e\u2066-\u2069]""").containsMatchIn(d.text) &&
        d.app in Messenger.entries.map{it.pkg}
    fun matches(d:Dictation,p:Person,header:String,entry:String):Boolean{
        val digits=Actions.international(p.number)?:return false
        val exact=p.name.isNotBlank() && header.trim()==p.name.trim() && !p.name.all{it.isDigit()}
        return allowed(d) && (exact || Actions.international(header)==digits) && entry==d.text
    }
}
fun Decision.quiet(reply:Reply)=this is Decision.Run && task.skill in setOf(Skill.OPEN,Skill.MAP,Skill.NOTE,Skill.ALARM) && reply.mood!=Mood.Confused

