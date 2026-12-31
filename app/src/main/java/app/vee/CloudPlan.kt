package app.vee

enum class Tier(val label:String){
    EASY("OpenCode • DeepSeek Flash"), NORMAL("OpenAI • GPT-4.1 mini"), HARD("Anthropic • Claude Sonnet 4.6")
}
data class CloudPlan(val text:String,val tier:Tier,val audio:Boolean,val until:Long,val fast:Boolean=false,val eleven:Boolean=false){
    fun ordinary():Boolean{
        if(text.length>450 || VisionText.sensitive(text))return false
        val s=Spoken.normalized(text)
        return !Regex("""(?i)\p{Nd}{5}|@|https?://|www\.|رسائ|رساله|رسالة|واتس|محادث|حساب|بطاق|رقمي|عنواني|مكاني|صحتي|بنك|فلوس|باسبور|بياناتي|ملفاتي|صوري|ابعتي|ابعت|اتصلي|كلمي|تليفون|ايميل|contact|address|private|payment|bank|email|whatsapp|message|phone|send""").containsMatchIn(s)
    }
    val destination get()=(if(fast)"OpenAI • GPT-5.4 mini" else tier.label)+if(!audio)"" else if(eleven)" + ElevenLabs للصوت" else " + OpenAI للصوت"
    companion object {
        private val secret=Regex("""(?i)(?:sk-[a-z0-9_-]{8}|api[_ -]?key|password|passcode|token|كلمة (?:المرور|السر)|باسورد|رمز (?:الدخول|الربط|التحقق)|\botp\b|(?:\p{Nd}[- ]?){12}|[0-9a-f]{4}(?:-[0-9a-f]{4}){5}|[a-z0-9_-]{24,})""")
        private val bidi=Regex("""[\u202A-\u202E\u2066-\u2069]""")
        fun containsSecret(text:String):Boolean=secret.containsMatchIn(text) || secret.containsMatchIn(Spoken.normalized(text))
        fun hasBidi(text:String):Boolean=bidi.containsMatchIn(text)
        fun create(text:String,audio:Boolean,now:Long):CloudPlan? {
            val n=Spoken.normalized(text)
            if(n.isBlank() || text.toByteArray().size>8000 || containsSecret(text) || hasBidi(text))return null
            val tier=when {
                n.length>1400 || Regex("حلل|تحليل|استنتج|خطه مفصله|خطة مفصلة|معقد|برمج|debug|architecture|analy[sz]e|reason step").containsMatchIn(n) -> Tier.HARD
                n.length>160 || Regex("اكتب|اكتبي|اشرح|صيغ|قارن|compare|write|explain").containsMatchIn(n) -> Tier.NORMAL
                else -> Tier.EASY
            }
            return CloudPlan(text,tier,audio,now+30000)
        }
    }
}
