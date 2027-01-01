package app.vee

object SpeechMode {
    fun allowSystem(dotTap:Boolean, optedIn:Boolean, online:Boolean) = dotTap && optedIn && online
}
