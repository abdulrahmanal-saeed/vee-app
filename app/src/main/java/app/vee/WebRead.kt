package app.vee

import android.text.Html
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** Read-only text previews. A page is never fed back to the command parser. */
object WebRead {
    val ids=setOf("web_fetch","web_search")
    private val domain=Regex("""(?:[a-zA-Z0-9][a-zA-Z0-9-]{0,62}\.)+[a-zA-Z]{2,63}""")
    fun location(id:String,input:String):URI{
        val text=input.trim()
        require(id in ids && text.length in 2..500 && text.none{it.isISOControl()} &&
            !UiLookup.hasSensitiveOrBidi(text) && !PlanSchema.hasBlockedContent(text))
        if(id=="web_search"){
            require(text.length<=160)
            return URI("https://html.duckduckgo.com/html/?q="+URLEncoder.encode(text,"UTF-8"))
        }
        val url=URI(if("://" in text)text else "https://"+text)
        val host=requireNotNull(url.host).lowercase()
        require(url.scheme=="https" && url.port== -1 && url.userInfo==null && url.fragment==null &&
            domain.matches(host) && host.substringAfterLast('.') !in setOf("local","internal","localhost","lan","home","onion","arpa") &&
            !Regex("(?i)(token|signature|password|session|api[_-]?key|auth|secret)=").containsMatchIn(text))
        return url
    }
    fun publicAddress(ip:InetAddress):Boolean{
        if(ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isSiteLocalAddress || ip.isMulticastAddress)return false
        val b=ip.address
        val first=b[0].toInt() and 255
        val second=b[1].toInt() and 255
        return if(b.size==16)first in 32..63 else first in 1..223 && !(first==100 && second in 64..127) &&
            !(first==198 && second in 18..19)
    }
    fun bytes(input:java.io.InputStream):ByteArray{
        val out=ByteArrayOutputStream()
        val block=ByteArray(8192)
        while(true){
            val n=input.read(block)
            if(n<0)break
            check(n>0 && out.size()+n<=512*1024)
            out.write(block,0,n)
        }
        return out.toByteArray()
    }
    private val hidden=Regex("""(?is)<(script|style|noscript|svg|template)\b[^>]*>.*?</\1\s*>""")
    private val heading=Regex("""(?is)<a\b[^>]{0,3000}class=["'][^"']*\bresult__a\b[^"']*["'][^>]{0,3000}>(.{1,1800}?)</a>""")
    fun titles(html:String)=heading.findAll(html).take(6).map{it.groupValues[1]}.toList()
    private fun text(html:String)=Html.fromHtml(html,Html.FROM_HTML_MODE_COMPACT).toString()
        .replace(Regex("""[\u202a-\u202e\u2066-\u2069]"""),"").replace(Regex("""\s+""")," ").trim()
    fun read(id:String,input:String,active:()->Boolean):String{
        val url=location(id,input)
        check(active() && InetAddress.getAllByName(url.host).all(::publicAddress))
        val http=url.toURL().openConnection() as HttpsURLConnection
        try{
            http.instanceFollowRedirects=false
            http.useCaches=false
            http.connectTimeout=4500
            http.readTimeout=5000
            http.setRequestProperty("Accept","text/html,text/plain")
            http.setRequestProperty("Accept-Encoding","identity")
            http.setRequestProperty("User-Agent","Vee/0.62 (Android; text preview)")
            check(active() && http.responseCode==200)
            val type=http.contentType.orEmpty().substringBefore(';').trim().lowercase()
            check(type=="text/html" || type=="text/plain")
            val data=http.inputStream.use{bytes(it)}.toString(Charsets.UTF_8)
            check(active())
            val body=if(type=="text/html")hidden.replace(data," ") else data
            val result=when{
                id=="web_search"->titles(body).map(::text).filter{it.isNotBlank()}.joinToString("\n")
                type=="text/html"->text(body)
                else->body.trim().replace(Regex("""[\u202a-\u202e\u2066-\u2069]"""),"")
            }
            check(result.isNotBlank())
            return url.host+" • محتوى خارجي\n"+result.take(2100)
        }finally{http.disconnect()}
    }
}
