package app.vee

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class IconMapTest {
    private fun image(invert:Boolean=false,draw:(Int,Int)->Boolean)=IntArray(144*160){
        if(draw(it%144-20,it/144-40) xor invert)0 else 255
    }
    private fun lens(x:Int,y:Int)=hypot(x-9.0,y-9.0) in 6.3..9.7 ||
        (x in 14..23 && y in 14..23 && abs(x-y)<=2)
    @Test fun findsMagnifierInBothThemes(){
        for(theme in listOf(false,true)){
            val icon=IconMap.detect(image(theme,::lens),144,160,288,320).single()
            assertEquals("Search",icon.name)
            assertTrue(icon.box.x in 40..44)
            assertEquals(128,icon.box.bottom)
        }
    }
    @Test fun distinguishesOutlines(){
        fun check(name:String,vararg coords:Int){
            val points=coords.toList().chunked(2)
            val bitmap=image{x,y->points.zipWithNext().any{(a,b)->
                val dx=b[0]-a[0]
                val dy=b[1]-a[1]
                val px=x-a[0]
                val py=y-a[1]
                val t=((dx*px+dy*py).toDouble()/(dx*dx+dy*dy)).coerceIn(0.0,1.0)
                hypot(px-dx*t,py-dy*t)<=1.6
            }}
            assertEquals(name,IconMap.detect(bitmap,144,160).singleOrNull()?.name)
        }
        check("Home",1,10,11,1,22,10,22,22,14,22,14,15,9,15,9,22,1,22,1,10)
        check("Saved",1,22,1,1,22,1,22,22,11,16,1,22)
        check("Favorites",11,22,2,12,1,7,2,3,6,1,9,2,11,4,14,2,18,1,21,3,22,7,21,12,11,22)
    }
    @Test fun noGuessOnCircleBlankOrNoise(){
        assertTrue(IconMap.detect(image{x,y->hypot(x-10.0,y-10.0) in 8.0..11.0},144,160).isEmpty())
        assertTrue(IconMap.detect(IntArray(144*160),144,160).isEmpty())
        assertTrue(IconMap.detect(IntArray(144*160){it%2*255},144,160).isEmpty())
    }
    private val pkg="org.example.reader"
    private val root=RawUiNode(pkg=pkg,nodeId="r",className="TabLayout",box=PixelBox(0,0,400,800))
    private val icons=listOf(Glyph("Home",PixelBox(70,670,110,710),93),Glyph("Search",PixelBox(270,670,310,710),92))
    private val frame=WindowRead(listOf(root),emptyList(),400,800,icons)
    @Test fun guideRequiresUniqueUnobstructedIcon(){
        assertEquals(icons.last(),IconMap.guide(frame,"Search"))
        assertNull(IconMap.guide(frame.copy(icons=icons+icons),"Search"))
        assertNull(IconMap.guide(frame.copy(width=401),"Search"))
        assertNull(IconMap.guide(frame.copy(nodes=listOf(root.copy(editable=true))),"Search"))
        assertNull(IconMap.guide(frame.copy(lines=listOf(VisualLine("01234567890",icons.first().box,95f))),"Search"))
    }
    @Test fun onlyStructuralUnambiguousTabs(){
        val first=RawUiNode(pkg=pkg,nodeId="1",parentId="r",parentGroup=1,box=PixelBox(0,610,200,760),selected=true)
        val second=first.copy(nodeId="2",selected=false,clickable=true,box=PixelBox(200,610,400,760))
        val f=frame.copy(nodes=listOf(root,first,second))
        fun hit(a:WindowRead)=TabNavigation.target(pkg,"البحث",VisualPlan.enrich(pkg,a))
        assertEquals("2",hit(f)?.nodeId)
        assertNull(hit(f.copy(icons=icons+icons)))
        assertNull(hit(f.copy(nodes=listOf(root.copy(className="View"),first,second))))
        assertNull(hit(f.copy(icons=listOf(icons.first(),icons.last().copy(score=83)))))
    }
    @Test fun unchangedScrollCanUseReviewedAlternative(){
        val rows=listOf(root.copy(text="Books"))
        val hash=SearchPlan.signature(rows)
        val stuck=SearchPlan.Next.Unclear
        assertEquals(SearchPlan.Next.Alternative,VisualPlan.recoverScroll(stuck,1,hash,rows,true))
        assertEquals(stuck,VisualPlan.recoverScroll(stuck,1,hash,rows,false))
        assertEquals(stuck,VisualPlan.recoverScroll(stuck,1,hash+1,rows,true))
        assertEquals(stuck,VisualPlan.recoverScroll(stuck,0,hash,rows,true))
    }
}
