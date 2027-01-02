package app.vee

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class Appointment(val id:Long,val title:String,val start:Long,val end:Long)
object LocalAgenda {
    val writes=setOf("calendar_create_event","calendar_update_event","calendar_delete_event")
    const val OPEN="calendar_open_event"
    private val format=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm",java.util.Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)
    fun parse(raw:String,zone:ZoneId=ZoneId.systemDefault()):Appointment{
        val parts=raw.split('|').map{it.trim()}
        require(parts.size==4)
        val id=parts[0].toLong().also{require(it>0)}
        val title=parts[1]
        require(title.length in 1..100 && title.none{it.isISOControl()} && !UiLookup.hasSensitiveOrBidi(title))
        val local=LocalDateTime.parse(parts[2],format)
        val offset=zone.rules.getValidOffsets(local).single()
        val start=local.toInstant(offset).toEpochMilli()
        val duration=parts[3].toInt().also{require(it in 1..1440)}
        return Appointment(id,title,start,start+duration*60000L)
    }
    fun hint(id:String)=when(id){
        "calendar_create_event" -> "رقم التقويم المحلي | العنوان | 2027-05-20 14:00 | المدة بالدقائق"
        "calendar_update_event" -> "رقم الحدث | العنوان الجديد | 2027-05-20 14:00 | المدة بالدقائق"
        "calendar_delete_event" -> "رقم الحدث | العنوان الحالي | التاريخ والوقت الحاليين | المدة بالدقائق"
        else -> "رقم الحدث"
    }
    private const val simple="account_type=? AND deleted=0 AND allDay=0 AND (rrule IS NULL OR rrule='') AND (rdate IS NULL OR rdate='') AND original_id IS NULL AND hasAttendeeData=0"
    private fun event(c:Context,id:Long,local:Boolean):Appointment?{
        require(id>0)
        val uri=ContentUris.withAppendedId(Events.CONTENT_URI,id)
        return requireNotNull(c.contentResolver.query(uri,arrayOf(Events.CALENDAR_ID,Events.TITLE,Events.DTSTART,Events.DTEND),
            if(local)simple else "deleted=0",if(local)arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL) else null,null)).use{
            if(!it.moveToFirst())null else Appointment(it.getLong(0),it.getString(1).orEmpty(),it.getLong(2),it.getLong(3))
        }
    }
    private fun requireCalendar(c:Context,id:Long){
        require(id>0)
        requireNotNull(c.contentResolver.query(ContentUris.withAppendedId(Calendars.CONTENT_URI,id),
            arrayOf(Calendars.ACCOUNT_TYPE,Calendars.CALENDAR_ACCESS_LEVEL),null,null,null)).use{
            check(it.moveToFirst() && it.getString(0)==CalendarContract.ACCOUNT_TYPE_LOCAL &&
                it.getInt(1)>=Calendars.CAL_ACCESS_CONTRIBUTOR)
        }
    }
    @Synchronized fun execute(c:Context,tool:String,raw:String,live:()->Boolean):String{
        fun guard(){check(live() && TaskClock.unlocked(c) && ToolCatalog.available(c,tool) &&
            !PlanRunner.isActive() && Handoff.current==null)}
        guard()
        if(tool==OPEN){
            val row=requireNotNull(event(c,raw.trim().toLong(),false))
            return row.title.take(160)+" • "+format.format(Instant.ofEpochMilli(row.start).atZone(ZoneId.systemDefault()))+
                if(row.end>row.start)" • "+(row.end-row.start)/60000+" دقيقة" else ""
        }
        require(tool in writes)
        check(c.allowedSource(Source.CALENDAR) &&
            c.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR)==android.content.pm.PackageManager.PERMISSION_GRANTED)
        val spec=parse(raw)
        val create=tool=="calendar_create_event"
        val remove=tool=="calendar_delete_event"
        val old=if(create)null else requireNotNull(event(c,spec.id,true))
        val cal=old?.id ?: spec.id
        requireCalendar(c,cal)
        val wanted=spec.copy(id=cal)
        val values=ContentValues().apply{
            put(Events.TITLE,spec.title)
            put(Events.DTSTART,spec.start)
            put(Events.DTEND,spec.end)
            put(Events.EVENT_TIMEZONE,ZoneId.systemDefault().id)
        }
        val resolver=c.contentResolver
        if(create){
            values.put(Events.CALENDAR_ID,cal)
            requireNotNull(resolver.query(Events.CONTENT_URI,arrayOf(Events._ID),
                "calendar_id=? AND title=? AND dtstart=? AND deleted=0",
                arrayOf(cal.toString(),spec.title,spec.start.toString()),null)).use{check(!it.moveToFirst())}
            guard()
            val id=ContentUris.parseId(requireNotNull(resolver.insert(Events.CONTENT_URI,values)))
            check(event(c,id,true)==wanted)
            return "حفظت الموعد المحلي رقم "+id
        }
        requireNotNull(old)
        val where="_id=? AND calendar_id=? AND title=? AND dtstart=? AND dtend=? AND "+simple.substringAfter("account_type=? AND ")
        val args=arrayOf(spec.id.toString(),cal.toString(),old.title,old.start.toString(),old.end.toString())
        guard()
        if(remove){
            check(wanted==old)
            check(resolver.delete(Events.CONTENT_URI,where,args)==1)
            check(event(c,spec.id,false)==null)
            return "حذفت الموعد المحلي رقم "+spec.id
        }
        check(resolver.update(Events.CONTENT_URI,values,where,args)==1)
        check(event(c,spec.id,true)==wanted)
        return "حدّثت الموعد المحلي رقم "+spec.id
    }
}
