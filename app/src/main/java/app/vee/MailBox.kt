package app.vee

import com.sun.mail.imap.IMAPFolder
import java.util.Properties
import javax.mail.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MailBox {
    fun valid(host:String,user:String)=host.length<=253 &&
        host.matches(Regex("""(?:[a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}""")) &&
        user.matches(Regex("""[^\s@]+@[^\s@]+\.[^\s@]+"""))
    private fun plain(part:Part,depth:Int=0):String {
        if(depth>3 || part.size !in 0..262144 || part.disposition.equals(Part.ATTACHMENT,true))return ""
        if(part.isMimeType("text/plain"))return (part.content as? String).orEmpty().take(3000)
        if(part.isMimeType("multipart/*")){
            val parts=part.content as? Multipart ?: return ""
            for(i in 0 until minOf(12,parts.count)){
                val value=plain(parts.getBodyPart(i),depth+1)
                if(value.isNotBlank())return value
            }
        }
        return ""
    }
    suspend fun inbox(host:String,user:String,password:String,id:Long?,validity:Long?,delete:Boolean,allowed:()->Boolean):String =
        withContext(Dispatchers.IO){
            require(valid(host,user) && password.isNotEmpty() && allowed())
            val settings=Properties().apply{
                setProperty("mail.imaps.ssl.checkserveridentity","true")
                for(key in listOf("connectiontimeout","timeout","writetimeout"))setProperty("mail.imaps."+key,"12000")
            }
            val store=Session.getInstance(settings).getStore("imaps")
            try {
                store.connect(host,993,user,password)
                val folder=store.getFolder("INBOX") as IMAPFolder
                try {
                    folder.open(if(delete)Folder.READ_WRITE else Folder.READ_ONLY)
                    check(allowed())
                    if(id==null){
                        require(!delete)
                        val n=folder.messageCount
                        if(n==0)return@withContext "البريد فاضي"
                        return@withContext folder.getMessages(maxOf(1,n-9),n).reversed().joinToString("\n"){
                            "${folder.uidValidity}/${folder.getUID(it)} • "+it.subject.orEmpty().take(120)
                        }
                    }
                    require(validity==folder.uidValidity && id>0)
                    val message=requireNotNull(folder.getMessageByUID(id))
                    if(!delete)return@withContext message.subject.orEmpty().take(120)+"\n"+
                        plain(message).ifBlank { "مفيش نص بسيط متاح للمعاينة" }
                    check(allowed())
                    message.setFlag(Flags.Flag.DELETED,true)
                    "اتعلّمت الرسالة للحذف على الخادم. مفيش تفريغ لصندوق البريد."
                } finally { if(folder.isOpen)folder.close(false) }
            } finally { if(store.isConnected)store.close() }
        }
}
