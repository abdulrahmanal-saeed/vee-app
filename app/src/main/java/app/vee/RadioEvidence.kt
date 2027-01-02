package app.vee

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.wifi.WifiManager

object RadioEvidence {
    val tools=setOf("wifi_set_enabled","open_bluetooth","close_bluetooth")
    fun desired(id:String,command:String):Boolean?{
        val text=Spoken.normalized(command.substringAfter(':',command))
        val on=listOf("شغل","افتح","فعل").any{text.contains(it)}
        val off=listOf("قفل","طفي").any{text.contains(it)}
        if(id !in tools || on==off || (id=="open_bluetooth" && !on) || (id=="close_bluetooth" && !off))return null
        return on
    }
    fun matches(c:Context,call:BoundTool,approved:Boolean=false):Boolean=runCatching{
        val wanted=desired(call.id,call.command) ?: return false
        val status=if(call.id=="wifi_set_enabled")"wifi_status" else "bluetooth_state"
        val tool=ToolCatalog.byId(status) ?: return false
        if(!approved && ToolCatalog.policyFor(c,tool)!=ToolPolicy.AUTO)return false
        val actual=if(call.id=="wifi_set_enabled"){
            if(!ToolCatalog.available(c,"wifi_status"))return false
            when(c.applicationContext.getSystemService(WifiManager::class.java)?.wifiState){
                WifiManager.WIFI_STATE_ENABLED->true
                WifiManager.WIFI_STATE_DISABLED->false
                else->return false
            }
        }else{
            if(!ToolCatalog.available(c,"bluetooth_state"))return false
            when(c.getSystemService(BluetoothManager::class.java)?.adapter?.state){
                BluetoothAdapter.STATE_ON->true
                BluetoothAdapter.STATE_OFF->false
                else->return false
            }
        }
        actual==wanted
    }.getOrDefault(false)
}
