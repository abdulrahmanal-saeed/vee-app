package app.vee

import android.content.Context
import org.json.JSONObject

/** One piece of Vee's 3D wardrobe. Face pieces are drawn on her screen; the rest are 3D meshes. */
class VeeItem(val id:String,val slot:String,val title:String)

/** What Vee wears and her ear colour, kept in the app's settings and shared by every 3D Vee on screen. */
object VeeLook {
    val ITEMS=listOf(
        VeeItem("beanie","head","طاقية صوف"),VeeItem("partyhat","head","قبعة الحفلة"),VeeItem("crown","head","تاج العيد"),
        VeeItem("nightcap","head","طاقية النوم"),VeeItem("headphones","ears","سماعة مزيكا"),VeeItem("earmuffs","ears","غطا ودان"),
        VeeItem("scarf","body","كوفية"),VeeItem("glasses","face","نضارة القراءة"),VeeItem("sunglasses","face","نضارة شمس شفافة"),
        VeeItem("visor","face","قناع الخصوصية"))
    val EARS=listOf("silver" to "فضي ساتان","gold" to "ذهبي مطفي","copper" to "نحاسي دافي","ice" to "زجاج ثلجي")
    fun item(id:String)=ITEMS.firstOrNull { it.id==id }

    @Volatile var ear="silver"; private set
    /** slot -> item id */
    @Volatile var worn:Map<String,String> = emptyMap(); private set
    private var loaded=false
    private val listeners=java.util.concurrent.CopyOnWriteArrayList<()->Unit>()

    fun load(c:Context){
        if(loaded) return
        loaded=true
        val p=c.prefs
        ear=p.getString("veeEar","silver")?.takeIf { id -> EARS.any { it.first==id } } ?: "silver"
        worn=runCatching { JSONObject(p.getString("veeWorn","{}") ?: "{}").let { j -> j.keys().asSequence().associateWith { j.getString(it) } } }
            .getOrDefault(emptyMap()).filter { (slot,id) -> item(id)?.slot==slot }
    }
    fun listen(f:()->Unit){ listeners+=f }
    fun unlisten(f:()->Unit){ listeners-=f }

    fun setEar(c:Context,id:String){
        ear=id
        c.prefs.edit().putString("veeEar",id).apply()
        listeners.forEach { it() }
    }
    /** Put an item on; tapping what she already wears takes it off. One item per slot. */
    fun toggle(c:Context,id:String){
        val it=item(id) ?: return
        worn=if(worn[it.slot]==id) worn-it.slot else worn+(it.slot to id)
        c.prefs.edit().putString("veeWorn",JSONObject(worn).toString()).apply()
        listeners.forEach { l -> l() }
    }
    fun clear(c:Context){
        worn=emptyMap()
        c.prefs.edit().putString("veeWorn","{}").apply()
        listeners.forEach { it() }
    }
}
