package com.andrerinas.openheadunit.host

import android.content.Context
import android.content.Intent
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapNavigation
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.connection.ConnectionStageTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What a host app needs to switch to and from the Android Auto screen: whether a phone is
 * connected, whether the projection is in front, and the intent that brings it forward.
 */
object HostBridge {
    // Nothing can be connected before the component exists, so asking must not build it.
    @JvmStatic
    fun isConnected(context: Context): Boolean =
        try { App.get(context).componentIfReady?.commManager?.isConnected ?: false } catch (e: Exception) { false }

    /** True while Android Auto is calling a phone or bringing its connection up, but not merely waiting for one. */
    @JvmStatic
    fun isCallingPhone(): Boolean = when (ConnectionStageTracker.stage.value) {
        null, ConnectionStage.WAITING_FOR_PHONE -> false
        else -> true
    }

    /** True while the connected phone guides along a route (a map that is only open does not count). */
    @JvmStatic
    fun isNavigating(): Boolean = AapNavigation.navigating

    /** The next step of the running route, or null. */
    @JvmStatic
    fun nextTurn(): NextTurn? = AapNavigation.nextTurn

    fun interface ConnectionListener { fun onConnectionChanged(connected: Boolean) }

    @Volatile private var connectionListener: ConnectionListener? = null

    /** Told, on the main thread, whenever a phone connects or leaves. Set it when the process starts. */
    @JvmStatic
    fun setConnectionListener(listener: ConnectionListener) { connectionListener = listener }

    internal fun watch(commManager: CommManager) {
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            commManager.connectionState.map { commManager.isConnected }.distinctUntilChanged()
                .collect { connectionListener?.onConnectionChanged(it) }
        }
    }

    @JvmStatic
    fun isProjectionForeground(): Boolean = AapProjectionActivity.isForeground

    /** Brings the projection screen to the front (it lives in its own task). */
    @JvmStatic
    fun projectionIntent(context: Context): Intent =
        Intent(context, AapProjectionActivity::class.java)
            .putExtra(AapProjectionActivity.EXTRA_FOCUS, true)
}
