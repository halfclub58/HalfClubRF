package com.halfclub.rf

import com.halfclub.rf.core.registry.SdrToolController
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.registry.ToolRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeController(
    override val toolId: String,
    override val category: ToolCategory = ToolCategory.Rx,
) : SdrToolController {
    override val displayName: String = toolId
    val runningFlow = MutableStateFlow(true)
    override val isRunning: StateFlow<Boolean> = runningFlow
    var stopCalls = 0
    var releaseCalls = 0

    override fun stop() {
        stopCalls++
        runningFlow.value = false
    }

    override fun release() {
        releaseCalls++
        stop()
    }
}

class ToolRegistryLifecycleTest {
    @Test
    fun acquireRadioStopsEveryOtherController() {
        val reg = ToolRegistry()
        val a = FakeController("spectrum", ToolCategory.Spectrum)
        val b = FakeController("adsb", ToolCategory.Rx)
        val c = FakeController("pocsag", ToolCategory.Rx)
        reg.register(a)
        reg.register(b)
        reg.register(c)

        reg.acquireRadio("adsb")
        assertEquals("adsb", reg.activeToolId.value)
        assertFalse(a.isRunning.value)
        assertTrue(b.isRunning.value)
        assertFalse(c.isRunning.value)
        assertEquals(1, a.stopCalls)
        assertEquals(0, b.stopCalls)
        assertEquals(1, c.stopCalls)
    }

    @Test
    fun stopAllStopsAllRegisteredControllersWithoutMissingAny() {
        val reg = ToolRegistry()
        val tools = (1..52).map { FakeController("tool_$it") }
        tools.forEach(reg::register)

        reg.acquireRadio("tool_1")
        // Re-enable all to simulate concurrent states before teardown
        tools.forEach { it.runningFlow.value = true }
        reg.stopAll()

        assertNull(reg.activeToolId.value)
        assertTrue(tools.all { !it.isRunning.value })
    }

    @Test
    fun releaseAllReleasesAndClearsRegistry() {
        val reg = ToolRegistry()
        val a = FakeController("capture", ToolCategory.Capture)
        reg.register(a)

        reg.releaseAll()
        assertEquals(1, a.releaseCalls)
        assertTrue(reg.registeredIds().isEmpty())
    }
}
