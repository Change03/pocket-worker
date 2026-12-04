package dev.pocketworker.agent

import dev.pocketworker.agent.core.network.RelayAddress
import dev.pocketworker.agent.core.network.WorkerInvite
import org.junit.Assert.*
import org.junit.Test

class RelayAddressTest {
    @Test fun fixesManualAddressAndRejectsCredentialsOrPaths() {
        val host="sample.example"
        assertEquals("https://"+host,RelayAddress.origin("  "+host+"///  "))
        for (input in listOf("http://"+host,"https://user@"+host,host+"/path",host+"?key=1","bad input","")) {
            assertTrue(runCatching { RelayAddress.origin(input) }.isFailure)
        }
    }

    @Test fun parsesPrivateTicketOnlyFromVersionedControllerQr() {
        val ticket="123456."+"a".repeat(43)
        val start="pocketworker://enroll?v=1&relay_url=https%3A%2F%2Fsample.example"
        assertEquals(WorkerInvite("https://sample.example",ticket),WorkerInvite.parse(start+"#ticket="+ticket))
        for (value in listOf(start,start+"#ticket=123456", start.replace("v=1","v=2")+"#ticket="+ticket,
                start.replace("https%3A","http%3A")+"#ticket="+ticket)) assertTrue(runCatching {WorkerInvite.parse(value)}.isFailure)
    }
}
