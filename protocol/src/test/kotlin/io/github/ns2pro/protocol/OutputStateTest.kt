package io.github.ns2pro.protocol

import org.junit.Assert.*
import org.junit.Test

class OutputStateTest {
    private val on = OutputState(Access.GRANTED,true,true,false,true,true,true,1)

    @Test fun recognitionNeedsPermissionAndActiveDevice() {
        assertEquals(GameStep.READY,on.game)
        assertEquals(GameStep.ENABLE,on.copy(enabled=false).game)
        assertEquals(GameStep.CHECK,on.copy(recognized=false).game)
        for (a in Access.entries.filter { it != Access.GRANTED }) {
            assertEquals(2,on.copy(access=a).game.stage)
        }
    }

    @Test fun noReadyStatusDuringDisconnectTimeoutOrCapture() {
        for ((o,expected) in listOf(on.copy(running=false) to GameStep.CONNECT,
            on.copy(input=false) to GameStep.WAIT_INPUT,on.copy(capturing=true) to GameStep.RESUME)) {
            assertEquals(expected,o.game)
            assertFalse(o.sendingDsu)
        }
    }

    @Test fun connectFirstAndRevokingDoesNotDisableDsu() {
        val offline = on.copy(running=false,input=false,enabled=false,recognized=false)
        val sequence = listOf(Access.MISSING,Access.STOPPED,Access.REQUEST,Access.MANAGE,Access.GRANTED)
        for (a in sequence) {
            assertEquals(GameStep.CONNECT,offline.copy(access=a).game)
            assertEquals(GameStep.WAIT_INPUT,offline.copy(access=a,running=true).game)
            assertEquals(GameStep.RESUME,on.copy(access=a,capturing=true).game)
        }
        for (a in sequence) assertTrue(on.copy(access=a).sendingDsu)
    }

    @Test fun followRealPrerequisitesAndSkipCompletedSteps() {
        val linked = on.copy(enabled=false,recognized=false)
        assertEquals(listOf(GameStep.INSTALL,GameStep.START,GameStep.AUTHORIZE,GameStep.MANAGE,GameStep.ENABLE),
            listOf(Access.MISSING,Access.STOPPED,Access.REQUEST,Access.MANAGE,Access.GRANTED)
                .map { linked.copy(access=it).game })
        assertEquals(GameStep.WAIT_INPUT,linked.copy(input=false,access=Access.STOPPED).game)
        assertEquals(GameStep.CHECK,linked.copy(enabled=true).game)
        assertEquals(GameStep.READY,on.game)
    }

    @Test fun dsuRequiresClientButNoShizuku() {
        assertTrue(on.copy(access=Access.MISSING,enabled=false,recognized=false).sendingDsu)
        assertFalse(on.copy(clients=0).sendingDsu)
        assertFalse(on.copy(dsu=false).sendingDsu)
    }
}
