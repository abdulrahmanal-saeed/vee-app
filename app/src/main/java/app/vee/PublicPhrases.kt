package app.vee

// Exact replies only. Neither dictated content nor app labels can become a speech request.
object PublicPhrases {
    fun key(text:String):String? = when(text){
        "أهلاً، أنا معاك. تحب أعمل إيه على الموبايل؟" -> "hello"
        "تقصد أعمل إيه على الموبايل؟ قول «افتح الكاميرا» أو «ابعت لأحمد على واتساب قوله أنا وصلت»." -> "clarify"
        "مش لاقية التطبيق بالاسم ده. اكتب اسمه زي ما ظاهر في تطبيقاتك أو علّمني اسم بديل." -> "missing"
        "أفتح أنهي تطبيق؟" -> "choose"
        "راجع الطلب في Vee خلال ٣٠ ثانية","المسيني لمراجعة الطلب" -> "review"
        "تمام، لغيت الطلب" -> "cancel"
        "مسمعتش بوضوح، ممكن تعيد؟" -> "repeat"
        "العفو يا بيبو" -> "thanks"
        else -> null
    }
}
