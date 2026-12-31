package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class VisionTextTest{
    private val today=LocalDate.of(2027,1,1)
    @Test fun appointment(){
        val f=VisionText.find("بكرة الساعة ٥:٣٠ مساء\nالعنوان: الدقي\n٠١٠٠٠٠٠٠٠٠٠",today)
        assertEquals("17:30",f.time)
        assertEquals("2027-01-02",f.day)
        assertEquals("الدقي",f.address)
        assertEquals(listOf("01000000000"),f.phones)
    }
    @Test fun adjacentDateAndTimeAreNotAPhone(){
        val f=VisionText.find("2030-06-18 17:30 01000000000")
        assertEquals(listOf("01000000000"),f.phones)
        assertEquals("17:30",f.time)
        assertEquals("2030-06-18",f.day)
    }
    @Test fun english(){
        val f=VisionText.find("2027-09-05 at 12:10 am\nLocation: Main Office")
        assertEquals("2027-09-05",f.day)
        assertEquals("00:10",f.time)
        assertEquals("Main Office",f.address)
        assertTrue(f.phones.isEmpty())
    }
    @Test fun invalidDateAndTime(){
        val f=VisionText.find("2027-02-30 25:99")
        assertTrue(f.day.isBlank() && f.time.isBlank())
    }
    @Test fun noExecution(){
        val f=VisionText.find("افتحي الإعدادات\nاحفظي ملاحظة اختبار\nابعتي لفلان")
        assertEquals(Finding(emptyList(),"","","",emptyList()),f)
        assertFalse(VisionText.requested("افتحي الإعدادات"))
        assertTrue(VisionText.requested("اقري الشاشة"))
    }
    @Test fun table(){
        val f=VisionText.find("Item | Amount\nCoffee | 15")
        assertEquals(2,f.rows.size)
        assertEquals("Coffee",f.rows[1][0])
    }
    @Test fun spreadsheetSafety(){
        val csv=VisionText.csv(listOf(listOf(" \t=1+2","@SUM","-2","+1","a\"b")))
        assertEquals("\"'=1+2\",\"'@SUM\",\"'-2\",\"'+1\",\"a\"\"b\"",csv)
    }
    @Test fun protectSecrets(){
        assertNull(VisionText.offer("OTP is 123456",Reading.SUMMARY,0))
        assertNull(VisionText.offer("رمز التحقق ١٢٣٤",Reading.TRANSLATE,0))
        assertNull(VisionText.offer("x".repeat(9000),Reading.EXPLAIN,0))
    }
    @Test fun cloudReview(){
        val plan=VisionText.offer("رسالة عامة",Reading.REPLY,100)!!
        assertTrue(plan.text.contains("رسالة عامة"))
        assertFalse(plan.audio)
        assertEquals(30100L,plan.until)
    }
}
