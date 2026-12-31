package app.vee

enum class Tier(val label:String){
    EASY("OpenCode • DeepSeek Flash"), NORMAL("OpenAI • GPT-4.1 mini"), HARD("Anthropic • Claude Sonnet 4.6")
}
data class CloudPlan(val text:String,val tier:Tier,val audio:Boolean,val until:Long){
    val destination get()=tier.label+if(audio)" + OpenAI للصوت" else ""
    companion object {
        private val secret=Regex("""(?i)(?:sk-[a-z0-9_-]{8}|api[_ -]?key|password|passcode|token|كلمة (?:المرور|السر)|باسورد|رمز (?:الدخول|الربط|التحقق)|\botp\b|(?:\p{Nd}[- ]?){12}|[0-9a-f]{4}(?:-[0-9a-f]{4}){5}|[a-z0-9_-]{24,})""")
        fun create(text:String,audio:Boolean,now:Long):CloudPlan? {
            val n=Spoken.normalized(text)
            if(n.isBlank() || text.toByteArray().size>8000 || secret.containsMatchIn(n) || secret.containsMatchIn(text) || Regex("""[\u202A-\u202E\u2066-\u2069]""").containsMatchIn(text))return null
            val tier=when {
                n.length>1400 || Regex("حلل|تحليل|استنتج|خطه مفصله|خطة مفصلة|معقد|برمج|debug|architecture|analy[sz]e|reason step").containsMatchIn(n) -> Tier.HARD
                n.length>160 || Regex("اكتب|اكتبي|اشرح|صيغ|قارن|compare|write|explain").containsMatchIn(n) -> Tier.NORMAL
                else -> Tier.EASY
            }
            return CloudPlan(text,tier,audio,now+30000)
        }
    }
}
