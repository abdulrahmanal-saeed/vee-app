package app.vee

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import kotlin.math.*

object VisionOcr{
    private const val MAX=2304
    fun sample():Bitmap{
        val bitmap=Bitmap.createBitmap(1200,480,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=60f}
        canvas.drawText("Vee meeting",70f,100f,paint)
        canvas.drawText("2030-06-18 17:30",70f,205f,paint)
        paint.textAlign=Paint.Align.RIGHT
        canvas.drawText("اجتماع الفريق",1120f,310f,paint)
        canvas.drawText("العنوان: شارع النيل",1120f,415f,paint)
        return bitmap
    }
    fun load(c:Context,uri:Uri,page:Int):Pair<Bitmap,Int>{
        require(uri.scheme=="content")
        val resolver=c.contentResolver
        val mime=resolver.getType(uri).orEmpty()
        if(mime=="application/pdf"){
            require(page>=1)
            resolver.openFileDescriptor(uri,"r")!!.use { fd->
                PdfRenderer(fd).use { pdf->
                    require(page<=pdf.pageCount)
                    pdf.openPage(page-1).use { p->
                        val scale=min(3f,MAX.toFloat()/max(p.width,p.height))
                        val image=Bitmap.createBitmap((p.width*scale).roundToInt(),(p.height*scale).roundToInt(),Bitmap.Config.ARGB_8888)
                        image.eraseColor(Color.WHITE)
                        p.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return image to pdf.pageCount
                    }
                }
            }
        }
        require(mime.startsWith("image/"))
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)){decoder,info,_->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val size=info.size
            val scale=minOf(1f,MAX.toFloat()/max(size.width,size.height))
            decoder.setTargetSize((size.width*scale).roundToInt().coerceAtLeast(1),(size.height*scale).roundToInt().coerceAtLeast(1))
        } to 1
    }
    @Synchronized fun scan(c:Context,image:Bitmap):String=recognize(c,image){it.getUTF8Text().orEmpty().trim()}

    @Synchronized fun locate(c:Context,image:Bitmap,retry:Boolean=true):List<VisualLine> = recognize(c,image){api->
        val level=TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
        fun pass(mode:Int):List<VisualLine>{
            api.setPageSegMode(mode)
            api.getUTF8Text()
            val cursor=api.resultIterator ?: return emptyList()
            val lines=mutableListOf<VisualLine>()
            try{
                cursor.begin()
                var visited=0
                do{
                    val text=cursor.getUTF8Text(level)?.trim().orEmpty()
                    if(text.isNotBlank()){
                        val bounds=cursor.getBoundingRect(level)
                        lines.add(VisualLine(text,PixelBox(bounds.left,bounds.top,bounds.right,bounds.bottom),cursor.confidence(level)))
                    }
                }while(++visited<120 && cursor.next(level))
            }finally{cursor.delete()}
            return lines
        }
        val sparse=pass(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
        if(retry && sparse.none{it.confidence>=70f} && sparse.none{UiLookup.hasSensitiveOrBidi(it.text)})
            pass(TessBaseAPI.PageSegMode.PSM_AUTO) else sparse
    }
    private fun <T> recognize(c:Context,image:Bitmap,read:(TessBaseAPI)->T):T{
        val folder=File(c.noBackupFilesDir,"ocr-v1")
        File(folder,"tessdata").mkdirs()
        for(lang in listOf("ara","eng")){
            val file=File(folder,"tessdata/"+lang+".traineddata")
            if(!file.isFile){
                val temp=File(folder,"tmp")
                c.assets.open("tessdata/"+file.name).use { src->temp.outputStream().use{src.copyTo(it)} }
                check(temp.renameTo(file))
            }
        }
        val api=TessBaseAPI()
        try{
            check(api.init(folder.absolutePath,"ara+eng"))
            api.setVariable("preserve_interword_spaces","1")
            api.setImage(image)
            return read(api)
        }finally{api.recycle()}
    }
}
