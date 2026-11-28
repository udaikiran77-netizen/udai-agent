package com.udai.agent

import androidx.compose.runtime.mutableStateListOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live activity log — agent abhi kya kar raha hai, step by step.
 * Chat screen aur floating bubble dono yahin se padhte hain.
 */
object AgentLog {
    val entries = mutableStateListOf<String>()

    @Volatile
    var currentStep: String = ""
        private set

    @Volatile
    var running: Boolean = false

    private val fmt = SimpleDateFormat("hh:mm:ss a", Locale.ENGLISH)

    fun start(task: String) {
        running = true
        currentStep = task
        add("▶ Shuru: $task")
    }

    fun step(msg: String) {
        currentStep = msg
        add("• $msg")
    }

    fun ok(msg: String) {
        currentStep = msg
        add("✓ $msg")
    }

    fun fail(msg: String) {
        currentStep = msg
        add("✗ $msg")
    }

    fun done(msg: String) {
        add("■ $msg")
        currentStep = msg
        running = false
    }

    private fun add(msg: String) {
        entries.add("${fmt.format(Date())}  $msg")
        while (entries.size > 120) entries.removeAt(0)
    }

    fun clear() {
        entries.clear()
        currentStep = ""
    }
}
