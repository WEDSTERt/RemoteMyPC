package ru.pult.android.net

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Шина событий ПК для экранов (версия 1.15). Канал [EventChannel] публикует сюда все события,
 * экраны подписываются на нужные. Буфер небольшой: при перегрузке старые события не нужны,
 * список всё равно перечитывается.
 */
object PcEvents {
    private val flow = MutableSharedFlow<PcEvent>(extraBufferCapacity = 16)

    val events: SharedFlow<PcEvent> = flow.asSharedFlow()

    fun publish(event: PcEvent) {
        flow.tryEmit(event)
    }
}