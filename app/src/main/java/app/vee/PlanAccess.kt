package app.vee

import android.content.Context

object PlanAccess {
    fun tools(op:PlanOp):Set<String> = when(op){
        PlanOp.APP_OPEN,PlanOp.OPEN_DEEPLINK -> setOf("launch_app")
        PlanOp.UI_SEARCH -> setOf("get_screen_info","scroll")
        PlanOp.UI_FIND_AND_ACT,PlanOp.UI_TAP_NAV,PlanOp.UI_TAP_SUBMIT,PlanOp.CHAT_SEND -> setOf("get_screen_info","tap_node")
        PlanOp.CHAT_PREPARE -> setOf("launch_app","input_text")
        PlanOp.EMAIL_DRAFT -> setOf("mail_send")
        PlanOp.DIAL_PREPARE -> setOf("phone_dial")
        PlanOp.ALARM_SET -> setOf("alarm_set_alarm")
        PlanOp.REMINDER_CREATE -> setOf("scheduled_task_create")
        PlanOp.CALENDAR_INSERT -> setOf("calendar_create_event")
        PlanOp.NOTE_SAVE -> setOf("memo_create")
        PlanOp.TIME_READ -> setOf("device_time_status")
        PlanOp.MAP_OPEN -> setOf("map_navigate")
        PlanOp.UI_SCROLL -> setOf("get_screen_info","scroll")
        PlanOp.UI_TYPE_TEXT -> setOf("get_screen_info","input_text")
        PlanOp.UI_BACK,PlanOp.UI_HOME,PlanOp.WAIT_FOR -> setOf("screen_run_segment")
        PlanOp.MEDIA_CONTROL -> emptySet()
    }
    fun allowed(c:Context,op:PlanOp)=tools(op).all{ToolCatalog.available(c,it)}
    fun moveAllowed(c:Context,move:Move?):Boolean {
        val id=when(move){
            Move.APP -> "launch_app"
            Move.ALARM -> "alarm_set_alarm"
            Move.READ -> "get_screen_info"
            Move.ROUTE -> "map_navigate"
            Move.MEET -> "calendar_create_event"
            Move.POWER -> "device_battery_status"
            else -> return true
        }
        return ToolCatalog.available(c,id)
    }

    // Only exact labels and known identifiers can open forms. Never interpret Markdown as actions.
    fun forms(text:String):List<String>{
        val parts=text.trim().split(Regex("""\s+(?:وبعدين|ثم|then)\s+""",RegexOption.IGNORE_CASE))
        if(parts.size !in 1..6)return emptyList()
        return parts.map{part->
            part.takeIf{it in ExtraRequests.labels} ?: ExtraRequests.match(part) ?: return emptyList()
        }
    }
}
