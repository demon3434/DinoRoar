package com.example.dinoroar.ui.person

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 人物编辑页保存结果轻量事件总线，用于自动将新建或转正后的人物回选到当前日记中。
 */
object PersonEditResultBus {
    private val _editedPersonUuid = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val editedPersonUuid = _editedPersonUuid.asSharedFlow()

    fun postPersonSaved(uuid: String) {
        _editedPersonUuid.tryEmit(uuid)
    }
}

