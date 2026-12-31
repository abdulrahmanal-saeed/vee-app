package app.vee

import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException

enum class Provider { OpenAI, Gemini, Claude }
enum class Purpose { SUMMARY, TRANSLATION }
data class Offer(val provider:Provider,val model:String,val units:Int,val tasks:Set<Purpose>,val available:Boolean=true){
    init { require(units>0 && model.matches(Regex("[a-zA-Z0-9._-]+"))) }
}
data class Payload(val purpose:Purpose,val text:String,val privacy:Privacy)
data class Envelope(val provider:Provider,val url:String,val json:String)
fun interface Transport { fun send(request:Envelope):String }

// Authentication and transport are deliberately absent from the offline build.
object TextCodec {
    fun encode(offer:Offer,payload:Payload):Envelope {
        require(payload.privacy!=Privacy.PROTECTED)
        val instruction=when(payload.purpose){
            Purpose.SUMMARY -> "لخّص النص التالي بالمصري"
            Purpose.TRANSLATION -> "ترجم النص التالي للإنجليزية"
        }
        val text=instruction+"\n"+payload.text
        val messages=JSONArray().put(JSONObject().put("role","user").put("content",text))
        val body=JSONObject()
        val url=when(offer.provider){
            Provider.OpenAI -> {
                body.put("model",offer.model).put("messages",messages).put("max_completion_tokens",512).put("store",false)
                "https://api.openai.com/v1/chat/completions"
            }
            Provider.Claude -> {
                body.put("model",offer.model).put("messages",messages).put("max_tokens",512)
                "https://api.anthropic.com/v1/messages"
            }
            Provider.Gemini -> {
                val parts=JSONArray().put(JSONObject().put("text",text))
                body.put("contents",JSONArray().put(JSONObject().put("parts",parts)))
                    .put("generationConfig",JSONObject().put("maxOutputTokens",512))
                "https://generativelanguage.googleapis.com/v1beta/models/"+offer.model+":generateContent"
            }
        }
        return Envelope(offer.provider,url,body.toString())
    }
    fun decode(provider:Provider,response:String):String {
        val obj=JSONObject(response)
        return when(provider){
            Provider.OpenAI -> obj.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            Provider.Claude -> obj.getJSONArray("content").getJSONObject(0).getString("text")
            Provider.Gemini -> obj.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0).getString("text")
        }.also {require(it.isNotBlank())}
    }
}

interface Meter {
    fun used():Int
    fun reserve(units:Int,limit:Int):Boolean
}
data class Policy(val localOnly:Boolean=true,val limit:Int=0,val allowed:Set<Provider> = emptySet())
sealed interface Route {
    data class Review(val id:Long,val offer:Offer,val payload:Payload,val expires:Long):Route
    data class Closed(val reason:String):Route
    // Output is display-only. Never pass it to the skill interpreter.
    data class Answer(val text:String):Route
}

/** Single session. Recheck policy at approval and request new consent for every destination. */
class Router(private val offers:List<Offer>,private val policy:()->Policy,private val meter:Meter,
             private val transport:Transport,private val clock:()->Long){
    private var pending:Route.Review?=null
    private var id=0L
    private val tried=mutableSetOf<Provider>()
    fun cancel(){ pending=null;tried.clear() }
    fun start(payload:Payload):Route {
        cancel()
        return select(payload)
    }
    private fun select(payload:Payload):Route {
        val p=policy()
        if(p.localOnly || payload.privacy==Privacy.PROTECTED || payload.text.isBlank())
            return Route.Closed("المحتوى هيفضل على الجهاز")
        val offer=offers.filter { it.provider in p.allowed && it.provider !in tried && it.available && payload.purpose in it.tasks }
            .minByOrNull {it.units} ?: return Route.Closed("مفيش مزوّد مسموح ومتاح للمهمة")
        if(p.limit<=0 || meter.used().toLong()+offer.units>p.limit)return Route.Closed("السقف الشهري مش كفاية")
        return Route.Review(++id,offer,payload,clock()+30000).also {pending=it}
    }
    fun decide(ticket:Long,accept:Boolean):Route {
        val request=pending?.takeIf {it.id==ticket} ?: return Route.Closed("الطلب مش متاح")
        pending=null
        val p=policy()
        val offer=request.offer
        if(!accept || clock()>=request.expires || p.localOnly || offer.provider !in p.allowed)
            return Route.Closed("اتلغى الطلب قبل المشاركة")
        if(!meter.reserve(offer.units,p.limit))return Route.Closed("السقف الشهري مش كفاية")
        tried+=offer.provider
        return try {
            val response=transport.send(TextCodec.encode(offer,request.payload))
            Route.Answer(TextCodec.decode(offer.provider,response))
        } catch(_:IOException){
            // Keep the reservation on ambiguous failure. No automatic resubmission.
            select(request.payload)
        } catch(_:org.json.JSONException){ Route.Closed("رد غير صالح") }
          catch(_:IllegalArgumentException){ Route.Closed("رد غير صالح") }
    }
}
