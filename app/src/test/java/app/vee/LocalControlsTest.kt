package app.vee

import org.junit.Assert.*
import org.junit.Test

class LocalControlsTest {
    @Test fun localCommandsOnly(){
        assertEquals(LocalControl.POWER,LocalControl.parse("يا Vee، البطارية كام؟"))
        assertEquals(LocalControl.STORAGE,LocalControl.parse("المساحة الفاضية"))
        assertEquals(LocalControl.LOUDER,LocalControl.parse("علّي صوت الميديا"))
        assertEquals(LocalControl.QUIETER,LocalControl.parse("وطّي صوت الميديا"))
        assertEquals(LocalControl.WIFI,LocalControl.parse("افتحي إعدادات الواي فاي"))
        assertEquals(LocalControl.DISPLAY,LocalControl.parse("افتحي إعدادات السطوع"))
        assertNull(LocalControl.parse("ابعتي لأحمد قولي له وطي صوت الميديا"))
        assertNull(LocalControl.parse("متفتحيش إعدادات الواي فاي"))
        assertNull(LocalControl.parse("افتحي إعدادات الموقع وبعدين افتحي الخرائط"))
    }
}
