package app.vee

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

object ContactInsert {
    const val ID="contacts_create"
    const val warning="الحفظ في جهات اتصال الجهاز. ممكن يتزامن مع حساباتك حسب إعدادات أندرويد."
    fun parse(input:String):Pair<String,String>{
        val fields=input.split('|').map{it.trim()}
        require(fields.size==2)
        val name=fields.first()
        require(name.length in 2..70 && name.matches(Regex("""[\p{L}\p{M}][\p{L}\p{M} .'-]+""")))
        val phone=fields.last().map{it.digitToIntOrNull()?.digitToChar() ?: it}
            .filterNot{it in " -()"}.joinToString("")
        require(phone.matches(Regex("""[+]?[0-9]{7,15}""")))
        return name to phone
    }
    @Synchronized fun save(c:Context,raw:String,live:()->Boolean):String{
        val (name,phone)=parse(raw)
        val resolver=c.contentResolver
        fun guard(){
            check(live() && TaskClock.unlocked(c) && ToolCatalog.available(c,ID) && c.allowedSource(Source.PEOPLE) &&
                c.checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS)==android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !PlanRunner.isActive() && Handoff.current==null)
        }
        guard()
        val lookup=Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(phone))
        requireNotNull(resolver.query(lookup,arrayOf("_id"),null,null,null)).use{check(!it.moveToFirst())}
        val ops=arrayListOf(
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_NAME,null).withValue(RawContacts.ACCOUNT_TYPE,null).build(),
            ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID,0).withValue(Data.MIMETYPE,StructuredName.CONTENT_ITEM_TYPE)
                .withValue(StructuredName.DISPLAY_NAME,name).build(),
            ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID,0).withValue(Data.MIMETYPE,Phone.CONTENT_ITEM_TYPE)
                .withValue(Phone.NUMBER,phone).withValue(Phone.TYPE,Phone.TYPE_MOBILE).build()
        )
        guard()
        val result=resolver.applyBatch(ContactsContract.AUTHORITY,ops)
        val id=ContentUris.parseId(requireNotNull(result.first().uri))
        guard()
        requireNotNull(resolver.query(Data.CONTENT_URI,arrayOf(Data.MIMETYPE,Data.DATA1),
            "raw_contact_id=?",arrayOf(id.toString()),null)).use{
            var foundName=false
            var foundPhone=false
            while(it.moveToNext())when(it.getString(0)){
                StructuredName.CONTENT_ITEM_TYPE->foundName=it.getString(1)==name
                Phone.CONTENT_ITEM_TYPE->foundPhone=it.getString(1)==phone
            }
            check(foundName && foundPhone)
        }
        return "اتأكدت من حفظ الاسم والرقم"
    }
}

object ReviewedWrite {
    val ids=LocalAgenda.writes+ContactInsert.ID
    fun valid(id:String,text:String)=runCatching{
        if(id==ContactInsert.ID)ContactInsert.parse(text) else LocalAgenda.parse(text)
    }.isSuccess
    fun execute(c:Context,id:String,text:String,live:()->Boolean):String{
        require(id in ids)
        return if(id==ContactInsert.ID)ContactInsert.save(c,text,live) else LocalAgenda.execute(c,id,text,live)
    }
}
