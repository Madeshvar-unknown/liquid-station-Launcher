package com.liquidstation.engine

import android.content.res.AssetManager

object NativeBridge {
    init {
        System.loadLibrary("liquid_station_engine")
    }

    @JvmStatic
    external fun nativeInit(assetManager: AssetManager, width: Int, height: Int)

    @JvmStatic
    external fun nativeResize(width: Int, height: Int)

    @JvmStatic
    external fun nativeRender(deltaTimeSec: Float, scrollOffset: Float, drawerProgress: Float)

    @JvmStatic
    external fun nativeOnTouch(x: Float, y: Float, action: Int)

    @JvmStatic
    external fun nativeSetGlass(data: FloatArray)

    @JvmStatic
    external fun nativeRipple(normX: Float, normY: Float)

    @JvmStatic
    external fun nativeDestroy()
}
