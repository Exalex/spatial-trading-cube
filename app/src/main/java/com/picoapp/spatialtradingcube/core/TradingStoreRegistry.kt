package com.picoapp.spatialtradingcube.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide singleton registry ensuring all PICO OS 6 Shared Space multi-window containers
 * (Desk Dock, multiple independent 3D Volumetric Ticker windows, AI Intel Alert window, and the
 * optional Full-Space Immersive Hall Stage) share ONE live TradingStore & real-time feed ticker.
 */
object TradingStoreRegistry {
    @Volatile
    private var instance: TradingStore? = null

    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun get(context: Context): TradingStore {
        return instance ?: synchronized(this) {
            instance ?: TradingStore(
                persistence = VaultPersistenceStore.forDirectory(context.applicationContext.filesDir),
            ).also { store ->
                store.startTicker(appScope)
                instance = store
            }
        }
    }
}
