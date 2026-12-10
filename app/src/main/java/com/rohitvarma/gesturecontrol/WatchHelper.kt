package com.rohitvarma.gesturecontrol

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Talks to Gesture Control's watch helper (the :wear module) over the Wearable Data Layer, for
 * Quick Controls' Watch tile. Blocking: call off the main thread.
 */
internal object WatchHelper {
    private const val TAG = "GestureWatchHelper"
    private const val START = "/gc/watch-debug/start"
    private const val STOP = "/gc/watch-debug/stop"
    // Opens the watch's Developer options (there is no way straight to Wireless debugging).
    private const val PAIR = "/gc/watch-debug/pair"
    const val ADDRESS = "/gc/watch-debug/address"

    // While a tap's search runs, every address the watch sends lands here, through either the
    // message listener below or WatchAddressListener (it also reports by itself on joining Wi-Fi).
    private val live = LinkedBlockingQueue<String>()
    @Volatile
    private var searching = false
    private val listener = MessageClient.OnMessageReceivedListener { event ->
        if (event.path == ADDRESS) deliver(String(event.data)) { offer(it) }
    }
    // The watch sends "ip:0" when it doesn't know its debugging port (it can't find it by itself
    // without the phone asking Rohit, see WatchPort); the port is asked for here, off the thread
    // the message came on, before anyone sees the answer.
    private val asking = Executors.newCachedThreadPool()

    private fun deliver(answer: String, to: (String) -> Unit) {
        if (answer.startsWith(PAIRING)) {
            // "pairing:<code>:<ip:port>": what the watch's pairing screen shows (its reader).
            val rest = answer.removePrefix(PAIRING)
            val code = rest.substringBefore(':')
            val address = rest.substringAfter(':', "").takeIf { it.contains(':') }
            Log.i(TAG, "Watch shows its pairing code (${code.length} digits) at ${address ?: "an address it didn't show"}")
            onPairing?.invoke(code, address)
            return
        }
        if (!answer.endsWith(":0")) {
            to(answer)
            return
        }
        asking.execute { to(WatchPort.complete(answer)) }
    }

    private fun offer(answer: String) {
        if (searching) live.offer(answer)
    }

    /**
     * Asks every connected watch to bring up Wi-Fi and wireless debugging; its answers then come
     * from [next]. False when no watch with the helper could be asked.
     */
    fun begin(context: Context): Boolean {
        live.clear()
        searching = true
        val client = Wearable.getMessageClient(context)
        runCatching { Tasks.await(client.addListener(listener), 4, TimeUnit.SECONDS) }
        return send(context, START) > 0
    }

    /**
     * Asks again while a search runs, once the phone's hotspot has come up: a watch without Wi-Fi
     * then looks for networks at once instead of a minute or two later.
     */
    fun again(context: Context) {
        send(context, START)
    }

    private fun send(context: Context, path: String): Int {
        val nodes = runCatching { Tasks.await(Wearable.getNodeClient(context).connectedNodes, 4, TimeUnit.SECONDS) }
            .onFailure { Log.w(TAG, "No watch connection", it) }
            .getOrNull().orEmpty()
        val client = Wearable.getMessageClient(context)
        val sent = nodes.count { node ->
            runCatching { Tasks.await(client.sendMessage(node.id, path, ByteArray(0)), 6, TimeUnit.SECONDS) }
                .onFailure { Log.w(TAG, "Could not reach ${node.displayName}", it) }
                .isSuccess
        }
        Log.i(TAG, "Sent $path to $sent of ${nodes.size} watches")
        return sent
    }

    /** The watch's next answer ("ip:port" or "error:..."), or null after [timeoutMillis]. */
    fun next(timeoutMillis: Long): String? = live.poll(timeoutMillis, TimeUnit.MILLISECONDS)?.also { Log.i(TAG, "Watch answered $it") }

    fun end(context: Context) {
        searching = false
        live.clear()
        runCatching { Wearable.getMessageClient(context).removeListener(listener) }
    }

    private const val PAIRING = "pairing:"

    /** Set by Quick Controls: the pairing code and "ip:port" (null if not shown) on the watch's pairing screen. */
    @Volatile
    var onPairing: ((String, String?) -> Unit)? = null

    /** Set by Quick Controls: an "ip:port" (or "error:...") the watch helper sent by itself. */
    @Volatile
    var onAddress: ((String) -> Unit)? = null

    fun heard(answer: String) {
        if (!answer.startsWith(PAIRING)) Log.i(TAG, "Watch says $answer")
        deliver(answer) {
            offer(it)
            onAddress?.invoke(it)
        }
    }

    fun stop(context: Context) {
        send(context, STOP)
    }

    /** Asks the watch helper to open Developer options, for pairing the Mac again. */
    fun pair(context: Context): Boolean = send(context, PAIR) > 0
}
