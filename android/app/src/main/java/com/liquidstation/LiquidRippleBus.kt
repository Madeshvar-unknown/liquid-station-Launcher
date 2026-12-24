package com.liquidstation

import java.lang.ref.WeakReference

object LiquidRippleBus {
    @Volatile
    var listener: WeakReference<((Float, Float) -> Unit)>? = null

    fun emit(normX: Float, normY: Float) {
        listener?.get()?.invoke(normX, normY)
    }
}
