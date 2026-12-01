// Copyright Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0


package com.amazonaws.sfc

import sun.misc.Signal
import sun.misc.SignalHandler
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Lets SFC stop in an orderly way when the process is asked to end with SIGTERM or SIGINT (Ctrl-C).
 *
 * A JVM that receives one of these signals starts its shutdown at once, and a shutdown hook is too late a place to
 * write data from. All shutdown hooks run at the same time, and those of the libraries that targets use close what
 * a write needs: a write that is started from a hook is refused by a thread pool that was shut down a moment
 * earlier, and code that wants to register a hook of its own fails with "Shutdown in progress". So these signals
 * are handled here. The action runs while the JVM is still running normally, and after it the process exits with
 * the exit code that the signal gives a process that does not handle it.
 */
internal object ShutdownSignals {

    @Volatile
    private var action: (() -> Unit)? = null

    private val signalled = AtomicBoolean(false)

    // The handlers are set once, for as long as the process runs
    private val handled: Boolean by lazy {
        listOf("TERM", "INT").map { handle(it) }.any { it }
    }

    /**
     * Sets the action to run before the process exits on SIGTERM or SIGINT. It replaces an action that was set
     * before.
     * @param action Function0<Unit> Called on the thread that handles the signal
     * @return Boolean False if neither signal can be handled, the action is then never called
     */
    fun beforeExit(action: () -> Unit): Boolean {
        this.action = action
        return handled
    }

    private fun handle(name: String): Boolean =
        try {
            val signal = Signal(name)
            val previous = Signal.handle(signal, SignalHandler { exit(it) })
            // A signal that the process was started to ignore, as SIGINT is for a background job, stays ignored
            if (previous == SignalHandler.SIG_IGN) {
                Signal.handle(signal, previous)
                false
            } else true
        } catch (_: IllegalArgumentException) {
            // The platform does not have the signal, or the JVM does not let it be handled (-Xrs)
            false
        }

    private fun exit(signal: Signal) {
        val exitCode = 128 + signal.number
        if (!signalled.compareAndSet(false, true)) {
            // The action that the first signal started is running. A second Ctrl-C ends the process without waiting
            // for it. A second SIGTERM is the same request once more, as a supervisor may send it, and changes nothing.
            if (signal.name == "INT") Runtime.getRuntime().halt(exitCode)
            return
        }
        try {
            action?.invoke()
        } finally {
            exitProcess(exitCode)
        }
    }
}
