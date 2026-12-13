package com.glovotracker.pro.core

fun interface Clock {
    fun nowMs(): Long
}

object SystemClockImpl : Clock {
    override fun nowMs(): Long = System.currentTimeMillis()
}
