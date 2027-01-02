package app.vee

import kotlin.math.*

data class Glyph(val name:String,val box:PixelBox,val score:Int){
    val title get()=when(name){
        "Home"->"الرئيسية"
        "Favorites"->"المفضلة"
        "Saved"->"المحفوظات"
        else->"البحث"
    }
}

/** Compare isolated, high contrast contours to normalized outlines. No bitmaps retained. */
object IconMap {
    private const val N=24
    private val masks=buildList {
        fun outline(name:String,points:List<Pair<Double,Double>>){
            for(thickness in listOf(1.1,1.85,2.55)){
                val mask=BooleanArray(N*N)
                for((a,b) in points.zipWithNext()){
                    val dx=b.first-a.first
                    val dy=b.second-a.second
                    for(i in mask.indices){
                        val x=i%N-a.first
                        val y=i/N-a.second
                        val k=((x*dx+y*dy)/(dx*dx+dy*dy)).coerceIn(0.0,1.0)
                        if((x-k*dx).pow(2)+(y-k*dy).pow(2)<=thickness*thickness)mask[i]=true
                    }
                }
                add(name to mask)
            }
        }
        fun path(name:String,vararg p:Int)=outline(name,p.toList().chunked(2).map{it[0].toDouble() to it[1].toDouble()})
        path("Home",1,11,11,1,22,11,19,11,19,22,14,22,14,15,9,15,9,22,4,22,4,11,1,11)
        path("Home",1,10,11,1,22,10,22,22,14,22,14,15,9,15,9,22,1,22,1,10)
        path("Saved",1,22,1,1,22,1,22,22,11,16,1,22)
        path("Favorites",11,22,2,12,1,7,2,3,6,1,9,2,11,4,14,2,18,1,21,3,22,7,21,12,11,22)
        outline("Search",(0..32).map{
            val angle=PI/4+it*PI/16
            (9+8*cos(angle)) to (9+8*sin(angle))
        }+listOf(22.0 to 22.0))
    }
    private fun identify(ink:BooleanArray):Pair<String,Int>?{
        val scores=mutableMapOf<String,Int>()
        for((name,mask) in masks){
            var overlap=0
            var total=0
            for(i in ink.indices){
                if(ink[i])total++
                if(mask[i])total++
                if(ink[i] && mask[i])overlap++
            }
            scores[name]=max(scores[name]?:0,200*overlap/total)
        }
        val best=scores.maxBy{it.value}
        if(best.value<80 || scores.any{it.key!=best.key && it.value>=best.value-8})return null
        return best.toPair()
    }

    // Input is a bounded grayscale thumbnail, either polarity.
    fun detect(gray:IntArray,w:Int,h:Int,width:Int=w,height:Int=h):List<Glyph>{
        if(w !in 24..600 || h !in 24..960 || gray.size!=w*h || width<w || height<h)return emptyList()
        val seen=BooleanArray(gray.size)
        val queue=IntArray(gray.size)
        val out=mutableListOf<Glyph>()
        var candidates=0
        for(seed in gray.indices){
            if(seen[seed])continue
            val dark=gray[seed]<128
            var left=seed%w
            var top=seed/w
            var right=left
            var bottom=top
            var head=0
            var tail=1
            seen[seed]=true
            queue[0]=seed
            while(head<tail){
                val i=queue[head++]
                val x=i%w
                val y=i/w
                left=min(left,x)
                right=max(right,x)
                top=min(top,y)
                bottom=max(bottom,y)
                for(yy in max(0,y-1)..min(h-1,y+1))for(xx in max(0,x-1)..min(w-1,x+1)){
                    val j=yy*w+xx
                    if(!seen[j] && (gray[j]<128)==dark){
                        seen[j]=true
                        queue[tail++]=j
                    }
                }
            }
            val dx=right-left+1
            val dy=bottom-top+1
            if(left<2 || right>=w-2 || top<2 || bottom>=h-2 || min(dx,dy)<14 ||
                max(dx,dy)>min(w,h)/4 || dx*10 !in dy*7..dy*13 || tail*10 !in dx*dy*2..dx*dy*7)continue
            if(++candidates>96)return emptyList()
            val ink=BooleanArray(N*N)
            var contrast=0
            for(i in ink.indices){
                val x=left+((i%N)*2+1)*dx/(2*N)
                val y=top+((i/N)*2+1)*dy/(2*N)
                val value=gray[y*w+x]
                ink[i]=(value<128)==dark
                contrast+=abs(value-128)
            }
            if(contrast<N*N*48)continue
            val (name,score)=identify(ink) ?: continue
            out.add(Glyph(name,PixelBox(left*width/w,top*height/h,(right+1)*width/w,(bottom+1)*height/h),score))
            if(out.size>16)return emptyList()
        }
        return out
    }
    fun usable(frame:WindowRead):List<Glyph>{
        if(frame.lines.any{UiLookup.hasSensitiveOrBidi(it.text) || PlanSchema.hasBlockedContent(it.text)})return emptyList()
        return frame.icons.filter{g->g.score>=80 && PixelBox(0,0,frame.width,frame.height).encloses(g.box) &&
            frame.lines.none{it.confidence>=70 && it.box.overlaps(g.box)}}
    }
    fun summary(frame:WindowRead)=usable(frame).sortedBy{it.box.y}.joinToString("\n"){
        val b=it.box
        val row=listOf("فوق","الوسط","تحت")[(b.y+b.bottom)*3/(2*frame.height)]
        val col=listOf("شمال","النص","يمين")[(b.x+b.right)*3/(2*frame.width)]
        "أيقونة محتملة • "+it.title+" • "+row+" "+col
    }
    fun guide(frame:WindowRead,name:String):Glyph?{
        if(frame.nodes.firstOrNull()?.box!=PixelBox(0,0,frame.width,frame.height) ||
            frame.nodes.any{it.password || it.editable || it.toggle || it.clickable})return null
        return usable(frame).singleOrNull{it.name==name}
    }
}
