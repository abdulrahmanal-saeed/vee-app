package app.vee

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One short-lived time reference shared by typing and tap-to-talk. No transcript. */
class ClockContext {
    companion object { val live = ClockContext() }
    private var reference: ZonedDateTime? = null
    private var last = 0L
    fun clear(){ reference=null }
    private val cairo = Regex("(?:الساع[هة] كام|كام الساع[هة]|الوقت كام)(?: دلوقتي)? (?:في |بتوقيت )?القاهر[هة](?: دلوقتي)?")
    private val add = Regex("(?:زود[ي]?|ضيفي|اضيفي)(?: عليها| عليه)? (ساع[هة] و ?نص|ساع[هة]|[0-9]{1,3} (?:دقيق[هة]|دقايق))(?: و? ?افتح[ي]? (?:الحاسب[هة]|الال[هة] الحاسب[هة]|calculator))?")
    fun interpret(input:String, elapsed:Long, now:Instant=Instant.now()):Decision? {
        val line=Spoken.normalized(Spoken.commandText(input))
        val previous=reference?.takeIf { elapsed-last in 0L..30_000L }
        reference=null
        val match=add.matchEntire(line)
        val value=when {
            cairo.matches(line) -> now.atZone(ZoneId.of("Africa/Cairo"))
            match!=null -> {
                val base=previous ?: return Decision.Say("أزوّد على أنهي وقت؟ اسألني عن توقيت القاهرة الأول.")
                val duration=match.groupValues[1]
                val minutes=duration.substringBefore(' ').toLongOrNull() ?: if("نص" in duration)90L else 60L
                base.plusMinutes(minutes)
            }
            else -> return null
        }
        last=elapsed
        reference=value
        val answer="بتوقيت القاهرة "+value.format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT))+
            if(match!=null && previous?.toLocalDate()!=value.toLocalDate())" تاني يوم" else ""
        return if(match!=null && "افتح" in line) Decision.Run(Task(Skill.OPEN,"الحاسبة",timeAnswer=answer))
            else Decision.Say(answer)
    }
}
