package app.vee

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi

object CanvasAction {
    val names=setOf("Home","Search")
    fun eligible(r:ScreenFind)=r.navigate && r.followUp.isBlank() && r.direction.isBlank() &&
        r.alternative.isBlank() && r.backup.isBlank() && TabNavigation.key(r.term) in names
    fun verified(pkg:String,name:String,rows:List<RawUiNode>):Boolean{
        if(name !in names || !CrossPlan.permitted(pkg) || rows.isEmpty() ||
            rows.any{it.password || it.pkg!=pkg || it.visualLabel.isNotEmpty()})return false
        if(TabNavigation.target(pkg,name,rows)?.selected==true)return true
        if(name!="Search")return false
        val field=rows.singleOrNull{it.focused && it.editable && it.visible && it.enabled} ?: return false
        return field.text.isBlank() && listOf(field.hint,field.desc).any{TabNavigation.key(it)==name}
    }
    fun target(frame:WindowRead,name:String):PixelBox?{
        if(name !in names || frame.width<300 || frame.height<400 || frame.pixels==null ||
            frame.lines.isNotEmpty() || frame.nodes.isEmpty() || frame.nodes.any{
                it.text.isNotBlank() || it.desc.isNotBlank() || it.hint.isNotBlank() ||
                it.password || it.editable || it.toggle || it.clickable || it.scrollable
            })return null
        val hit=IconMap.guide(frame,name) ?: return null
        val b=hit.box
        val w=b.right-b.x
        val h=b.bottom-b.y
        if(hit.score<88 || w !in 20..frame.width/7 || h !in 20..frame.height/7 ||
            b.x<frame.width/40 || b.right>frame.width*39/40 || b.y<frame.height/20 ||
            b.bottom>frame.height*19/20)return null
        if(frame.icons.any{it!=hit && it.box.overlaps(b)})return null
        val row=frame.icons.filter{it.score>=86 && kotlin.math.abs(it.box.y-b.y)<h/3}
        if(row.map{it.name}.distinct().size<2 ||
            (b.y<frame.height*3/4 && b.bottom>frame.height/4))return null
        return b
    }
    fun matches(a:WindowRead,b:WindowRead):Boolean=a.pixels!=null && a.pixels==b.pixels &&
        a.width==b.width && a.height==b.height && a.nodes==b.nodes

    @RequiresApi(34)
    fun tap(c:ChatAccess,pkg:String,window:Int,first:WindowRead,second:WindowRead,name:String,
            valid:()->Boolean,done:(Boolean)->Unit):Boolean{
        if(Build.VERSION.SDK_INT<34 || !matches(first,second) || !CrossPlan.permitted(pkg) ||
            !WindowReader.available(c) || !ToolCatalog.available(c,"tap_node"))return false
        val b=target(first,name) ?: return false
        val x=(b.x+b.right)/2
        val y=(b.y+b.bottom)/2
        val bounds=Rect(0,0,first.width,first.height)
        if(c.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds!=bounds)return false
        val windows=c.windows
        val host=windows.singleOrNull{it.id==window && it.isActive && it.isFocused &&
            it.type==AccessibilityWindowInfo.TYPE_APPLICATION && it.displayId==0} ?: return false
        val rect=Rect()
        host.getBoundsInScreen(rect)
        if(rect!=bounds || windows.any{other->
            other.displayId==0 && other.layer>host.layer && Rect().also{other.getBoundsInScreen(it)}.contains(x,y)
        })return false
        val root=c.rootInActiveWindow ?: return false
        if(root.windowId!=window || root.packageName?.toString()!=pkg || pkg in c.book().excluded ||
            !valid() || SystemClock.uptimeMillis()-second.taken !in 0L..450L)return false
        val path=Path().apply{moveTo(x.toFloat(),y.toFloat())}
        val gesture=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,55)).build()
        return c.dispatchGesture(gesture,object:AccessibilityService.GestureResultCallback(){
            override fun onCompleted(gestureDescription:GestureDescription){done(true)}
            override fun onCancelled(gestureDescription:GestureDescription){done(false)}
        },null)
    }
}
