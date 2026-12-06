package dev.wristlink

import android.annotation.TargetApi
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.OutcomeReceiver
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A short WristLink "call" (Android's self-managed calls, as VoIP apps use), so the watch sees a call in
 * progress and keeps its microphone open. Without a call it closes the audio link after about a second.
 */
object VoiceCall {
    @Volatile var connection: VoiceConnection? = null
    @Volatile var ready = CountDownLatch(1)
    @Volatile var failure: String? = null
    /** CallEndpoint objects (API 34+), kept untyped so older Android never loads the class. */
    @Volatile var endpoints: List<Any> = emptyList()

    private fun handle(app: Context) =
        PhoneAccountHandle(ComponentName(app, VoiceCallService::class.java), "voice-reply")

    /** Starts the call; returns null once it's active, otherwise why it didn't start. */
    fun start(app: Context): String? {
        val tm = app.getSystemService(TelecomManager::class.java)
        val h = handle(app)
        tm.registerPhoneAccount(
            PhoneAccount.builder(h, "WristLink")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_SIP))
                .build(),
        )
        ready = CountDownLatch(1)
        failure = null
        connection = null
        endpoints = emptyList()
        if (!tm.isOutgoingCallPermitted(h)) return "Android doesn’t allow a WristLink call right now (another call going on?)"
        tm.placeCall(
            Uri.fromParts(PhoneAccount.SCHEME_SIP, "WristLink", null),
            Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h) },
        )
        if (!ready.await(5, TimeUnit.SECONDS)) return "the WristLink call didn’t start (no answer from Android)"
        return failure
    }

    /** Moves the call's audio to the watch if Android offers it. */
    @TargetApi(34)
    fun toBluetooth(app: Context): String {
        val c = connection ?: return "no call"
        val all = endpoints.filterIsInstance<CallEndpoint>()
        val bt = all.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
            ?: return "Android offers no Bluetooth audio for the call (offered: " +
                all.joinToString { "${it.endpointName} (${endpointType(it.endpointType)})" } + ")"
        val done = CountDownLatch(1)
        var result = "no answer"
        c.requestCallEndpointChange(bt, app.mainExecutor, object : OutcomeReceiver<Void?, CallEndpointException> {
            override fun onResult(r: Void?) {
                result = "done"
                done.countDown()
            }

            override fun onError(e: CallEndpointException) {
                result = "refused (${e.message})"
                done.countDown()
            }
        })
        done.await(3, TimeUnit.SECONDS)
        return "moving call audio to ${bt.endpointName}: $result"
    }

    fun end() {
        connection?.let {
            it.setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
            it.destroy()
        }
        connection = null
    }

    fun endpointType(t: Int) = when (t) {
        1 -> "earpiece"
        2 -> "Bluetooth"
        3 -> "wired headset"
        4 -> "speaker"
        5 -> "streaming"
        else -> "type $t"
    }
}

class VoiceCallService : ConnectionService() {
    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection {
        val c = VoiceConnection()
        c.connectionProperties = Connection.PROPERTY_SELF_MANAGED
        c.audioModeIsVoip = true
        c.setAddress(request?.address, TelecomManager.PRESENTATION_ALLOWED)
        c.setCallerDisplayName("WristLink", TelecomManager.PRESENTATION_ALLOWED)
        c.setActive()
        VoiceCall.connection = c
        WatchLink.log("Mic test: WristLink call active")
        VoiceCall.ready.countDown()
        return c
    }

    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        VoiceCall.failure = "Android refused the WristLink call"
        VoiceCall.ready.countDown()
    }
}

class VoiceConnection : Connection() {
    override fun onDisconnect() {
        WatchLink.log("Mic test: call hung up from outside (watch or Android)")
        setDisconnected(DisconnectCause(DisconnectCause.REMOTE))
        destroy()
        VoiceCall.connection = null
    }

    override fun onAbort() = onDisconnect()

    @TargetApi(34)
    override fun onCallEndpointChanged(endpoint: CallEndpoint) {
        WatchLink.log("Mic test: call audio on ${endpoint.endpointName} (${VoiceCall.endpointType(endpoint.endpointType)})")
    }

    @TargetApi(34)
    override fun onAvailableCallEndpointsChanged(available: List<CallEndpoint>) {
        VoiceCall.endpoints = available
        WatchLink.log("Mic test: call audio options: " +
            available.joinToString { "${it.endpointName} (${VoiceCall.endpointType(it.endpointType)})" })
    }
}
