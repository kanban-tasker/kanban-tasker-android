package com.johnsontech.kanbantasker.core.common

import java.util.concurrent.atomic.AtomicLong

class GenerationGuard {
    private val generation = AtomicLong(0)

    fun advance(): Long = generation.incrementAndGet()

    fun current(): Long = generation.get()

    fun owns(candidate: Long): Boolean = generation.get() == candidate
}
