package app.vee

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore

object ReviewedMedia {
    val ids=setOf("screenshot_open","screenshot_open_latest","camera_open_latest_photo")
    fun accepts(id:String,arg:String)=when(id){
        "screenshot_open"->arg.matches(Regex("[1-9][0-9]{0,18}")) && arg.toLongOrNull()!=null
        "screenshot_open_latest","camera_open_latest_photo"->arg.isEmpty()
        else->false
    }
    fun load(c:Context,id:String,arg:String):Bitmap{
        check(accepts(id,arg) && c.allowedSource(Source.GALLERY) && ToolCatalog.available(c,id) && TaskClock.unlocked(c))
        val uri=MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val buckets=arrayOf("Screenshots","Screen captures","لقطات الشاشة")
        val selection=when(id){
            "camera_open_latest_photo"->null
            "screenshot_open"->"bucket_display_name IN (?,?,?) AND _id=?"
            else->"bucket_display_name IN (?,?,?)"
        }
        val args=when(id){
            "camera_open_latest_photo"->null
            "screenshot_open"->buckets+arg
            else->buckets
        }
        val key=requireNotNull(c.contentResolver.query(uri,arrayOf("_id"),selection,args,"date_added DESC, _id DESC")).use{
            check(it.moveToFirst())
            it.getLong(0)
        }
        val target=ContentUris.withAppendedId(uri,key)
        check(c.contentResolver.getType(target)?.startsWith("image/")==true)
        return VisionOcr.load(c,target,1).first
    }
}
