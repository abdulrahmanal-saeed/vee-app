package app.vee

import org.junit.Test
import org.junit.Assert.*

class PresenceTest {
    @Test fun chargingUsesNormalDeadline(){
        val state=Presence()
        state.power(true,1000)
        assertEquals(Stage.CHARGE,state.resting(15999))
        assertEquals(Stage.SLEEPY,state.resting(16000))
        assertEquals(Stage.SLEEPY,state.resting(45999))
        assertEquals(Stage.TUCK,state.resting(46000))
        assertEquals(Stage.TUCK,state.resting(3601000))
    }
    @Test fun touchingEdgeWakesEvenOnCable(){
        val state=Presence()
        state.power(true,0)
        state.interact(60000)
        assertFalse(state.docked)
        assertEquals(Stage.ACTIVE,state.resting(74999))
        assertEquals(Stage.SLEEPY,state.resting(75000))
        assertEquals(Stage.TUCK,state.resting(105000))
    }
    @Test fun chargingDuringSpeechDoesNotInterrupt(){
        val state=Presence()
        state.engage(true,100)
        assertFalse(state.power(true,400))
        assertFalse(state.power(false,500))
        assertEquals(Stage.ACTIVE,state.resting(60000))
        state.engage(false,60001)
        assertEquals(Stage.ACTIVE,state.resting(61000))
        assertEquals(Stage.TUCK,state.resting(105001))
    }
    @Test fun chargingWhileDraggingDoesNotReset(){
        val state=Presence()
        assertFalse(state.power(true,200,true))
        assertFalse(state.docked)
        state.power(true,250)
        assertEquals(Stage.TUCK,state.resting(300,true))
    }
    @Test fun disconnectClearsDock(){
        val state=Presence()
        state.power(true,0)
        state.power(false,16000)
        assertEquals(Stage.ACTIVE,state.resting(16000))
        assertFalse(state.docked)
    }
    @Test fun autoUsesWorkHoursAndNight(){
        fun style(hour:Int,day:Int=1)=resolveStyle("AUTO",hour,day,9,17,false)
        assertEquals(Style.NIGHT,style(22))
        assertEquals(Style.NIGHT,style(6))
        assertEquals(Style.WORK,style(9))
        assertEquals(Style.HOME,style(17))
        assertEquals(Style.HOME,style(10,6))
    }
    @Test fun manualChoiceAndCallPriority(){
        assertEquals(Style.HOME,resolveStyle("HOME",12,2,9,18,false))
        assertEquals(Style.FOCUS,resolveStyle("HOME",12,2,9,18,true))
    }
}
