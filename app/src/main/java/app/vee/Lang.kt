package app.vee

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** App language from Settings › Vee › Language. Arabic stays the default, as before. */
enum class UiLang(val key:String) {
    AR("AR"), EN("EN"), SYSTEM("SYSTEM");
    val label get()=when(this){ AR->"العربية"; EN->"English"; SYSTEM->tr("زي الموبايل","Like the phone") }
    companion object { fun fromKey(raw:String?)=entries.firstOrNull { it.key==raw } ?: AR }
}

object Lang {
    var choice by mutableStateOf(UiLang.AR)
        private set
    @Volatile private var loaded=false
    /** English UI and left-to-right layout. Reading this inside Compose recomposes on change. */
    val english:Boolean get()=when(choice){
        UiLang.EN->true
        UiLang.AR->false
        UiLang.SYSTEM->Locale.getDefault().language!="ar"
    }
    fun load(c:Context){ if(!loaded){ loaded=true; choice=UiLang.fromKey(c.prefs.getString("uiLang",null)) } }
    fun set(c:Context,lang:UiLang){ loaded=true; choice=lang; c.prefs.edit().putString("uiLang",lang.key).apply() }
}

/** Pick the Arabic or English text for the current app language. */
fun tr(ar:String,en:String)=if(Lang.english) en else ar
