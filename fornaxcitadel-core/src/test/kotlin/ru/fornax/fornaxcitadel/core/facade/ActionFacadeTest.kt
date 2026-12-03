package ru.fornax.fornaxcitadel.core.facade

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ActionFacadeTest {
    private interface Source
    private object Actor : Source
    private class Probe(val depth: Int = 0) : Action { override val key = Key("test", "probe") }

    private val type = Source::class.java
    private val grant = Key("test", "grant")
    private val veto = Key("test", "veto")

    @Test
    fun `a handler registered before its executor survives executor removal and reinstallation`() {
        val actions = ActionFacade { _, _ -> }
        val probe = Probe()
        var calls = 0
        actions.registerHandler(type, grant, Action::class.java) { _, _ ->
            calls++
            Result.GRANT
        }
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(type, Actor, probe))
        assertEquals(0, calls)

        actions.registerExecutor(type, Probe::class.java) { _, _ -> true }
        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, probe))
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(Actor::class.java, Actor, probe))
        actions.unregisterExecutor(type, Probe::class.java)
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(type, Actor, probe))
        assertEquals(1, calls)

        actions.registerExecutor(type, Probe::class.java) { _, _ -> true }
        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, probe))
        assertEquals(2, calls)
        actions.unregisterHandler(type, grant)
        assertEquals(DispatchResult.Failed.ABSTAIN, actions.execute(type, Actor, probe))
    }

    @Test
    fun `a duplicate executor warns once and keeps the first executor for its source`() {
        val records = mutableListOf<LogRecord>()
        val actions = ActionFacade({ _, _ -> }, recordingLogger(records))
        actions.registerExecutor(type, Probe::class.java) { _, _ -> true }
        actions.registerExecutor(type, Probe::class.java) { _, _ -> false }
        actions.registerHandler(type, grant, Probe::class.java) { _, _ -> Result.GRANT }
        actions.registerExecutor(Actor::class.java, Probe::class.java) { _, _ -> false }
        actions.registerHandler(Actor::class.java, grant, Probe::class.java) { _, _ -> Result.GRANT }

        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, Probe()))
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, actions.execute(Actor::class.java, Actor, Probe()))
        val warning = records.single()
        assertEquals(Level.WARNING, warning.level)
        assertContains(warning.message, type.name)
        assertContains(warning.message, Probe::class.java.name)
    }

    @Test
    fun `a duplicate handler key warns once even for a different action class and keeps the first handler`() {
        val records = mutableListOf<LogRecord>()
        val actions = ActionFacade({ _, _ -> }, recordingLogger(records))
        actions.registerHandler(type, grant, Action::class.java) { _, _ -> Result.GRANT }
        actions.registerHandler(type, grant, Probe::class.java) { _, _ -> Result.DENY }
        actions.registerExecutor(type, Probe::class.java) { _, _ -> true }

        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, Probe()))
        val warning = records.single()
        assertEquals(Level.WARNING, warning.level)
        assertContains(warning.message, type.name)
        assertContains(warning.message, grant.toString())
        assertContains(warning.message, Probe::class.java.name)
    }

    @Test
    fun `a veto wins in either order and only successful executions publish`() {
        for (grantFirst in listOf(true, false)) {
            val completed = mutableListOf<Action>()
            var executions = 0
            val actions = ActionFacade { _, action -> completed.add(action) }
            actions.registerExecutor(type, Probe::class.java) { _, probe ->
                executions++
                probe.depth == 0
            }
            val probe = Probe()
            assertEquals(DispatchResult.Failed.ABSTAIN, actions.execute(type, Actor, probe))
            if (grantFirst) actions.registerHandler(type, grant, Action::class.java) { _, _ -> Result.GRANT }
            actions.registerHandler(type, veto, Probe::class.java) { _, _ -> Result.DENY }
            if (!grantFirst) actions.registerHandler(type, grant, Action::class.java) { _, _ -> Result.GRANT }
            assertEquals(DispatchResult.Failed.DENY, actions.execute(type, Actor, probe))
            assertEquals(0, executions)
            actions.unregisterHandler(type, veto)
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, actions.execute(type, Actor, Probe(1)))
            assertTrue(completed.isEmpty())
            assertEquals(DispatchResult.Ok, actions.execute(type, Actor, probe))
            assertEquals(listOf<Action>(probe), completed)
            assertEquals(2, executions)
        }
    }

    @Test
    fun `executor and successful notification can synchronously run another action`() {
        val observed = mutableListOf<Int>()
        lateinit var actions: ActionFacade
        actions = ActionFacade { source, action ->
            val depth = (action as Probe).depth
            observed.add(depth)
            if (depth == 0) assertEquals(DispatchResult.Ok, actions.execute(type, type.cast(source), Probe(2)))
        }
        actions.registerHandler(type, grant, Probe::class.java) { _, _ -> Result.GRANT }
        actions.registerExecutor(type, Probe::class.java) { source, action ->
            if (action.depth == 0) assertEquals(DispatchResult.Ok, actions.execute(type, source, Probe(1)))
            true
        }

        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, Probe()))
        assertEquals(listOf(1, 0, 2), observed)
    }

    @Test
    fun `recursive voting is rejected and the next call can proceed`() {
        val actions = ActionFacade { _, _ -> }
        actions.registerExecutor(type, Probe::class.java) { _, _ -> true }
        actions.registerHandler(type, grant, Probe::class.java) { source, action ->
            if (action.depth == 0) actions.execute(type, source, Probe(1))
            Result.GRANT
        }

        assertFailsWith<IllegalStateException> { actions.execute(type, Actor, Probe()) }
        assertEquals(DispatchResult.Ok, actions.execute(type, Actor, Probe(1)))
    }

    private fun recordingLogger(records: MutableList<LogRecord>): Logger =
        Logger.getAnonymousLogger().apply {
            useParentHandlers = false
            addHandler(object : Handler() {
                override fun publish(record: LogRecord) { records.add(record) }
                override fun flush() {}
                override fun close() {}
            })
        }
}
