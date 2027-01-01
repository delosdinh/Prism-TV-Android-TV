package com.prismtv.tv.cc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.net.InternetCheck
import com.prismtv.core.net.InternetState
import com.prismtv.core.net.NetDetails
import com.prismtv.core.net.SpeedResult
import com.prismtv.core.net.SpeedState
import com.prismtv.core.net.SpeedTest
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.weather.WeatherPage
import com.prismtv.tv.accounts.Worker
import java.net.UnknownHostException

/**
 * The Control Centre's network panel (Trung's pick A6 of 1 Jan 2027: the launcher's own, behind the Network pill):
 * the network's details, an internet check and a download speed test, as the launcher's ConnectionCheck keeps them.
 * Opening it reads the network and checks the internet (a few KB); the speed test waits to be asked.
 */
class NetPanel(
    private val store: SettingsStore,
    private val worker: Worker,
    /** The box's network as Android tells it (NetInfoAndroid); blocking. */
    private val read: () -> NetDetails,
    private val internetCheck: (NetDetails) -> InternetState = InternetCheck::check,
    private val speedTest: (SpeedTest.Run, (Boolean, Double?, Float, Long) -> Unit) -> SpeedResult = SpeedTest::run,
    /** The box's clock is 24-hour ("Tested 15:42"). */
    private val h24: () -> Boolean = { false },
) {
    var details by mutableStateOf<NetDetails?>(null)
        private set
    var internet by mutableStateOf<InternetState>(InternetState.Idle)
        private set
    var speed by mutableStateOf<SpeedState>(SpeedState.Idle)
        private set

    /** The last test that measured, kept across restarts ("Tested 3:42 PM"); never in a backup (a status_ setting). */
    var last by mutableStateOf<SpeedResult?>(null)
        private set

    val testing: Boolean get() = speed is SpeedState.Running

    /** What Test Speed says: Stop while one runs, Test Again once there is a result. */
    val testLabel: String
        get() = when {
            speed is SpeedState.Running -> "Stop"
            (speed as? SpeedState.Done) != null || last != null || speed is SpeedState.Failed -> "Test Again"
            else -> "Test Speed"
        }

    /** An internet check in flight: a newer one, or a speed test, makes its answer stale. */
    private var checkGen = 0

    @Volatile
    private var run: SpeedTest.Run? = null

    /** CI's pictures: fixed values that the box's real network does not overwrite. */
    private var demo = false

    /** The panel opened: read the network and check the internet (cheap; the speed test waits to be asked). */
    fun open() {
        if (demo) return
        if (last == null) last = SpeedResult.fromKept(store[LAST_ID])
        refresh()
        checkInternet()
    }

    /** Reads the network again (signal, link rate): every couple of seconds while the panel is open. */
    fun refresh() {
        if (demo) return
        worker.launch {
            val d = io { runCatching { read() }.getOrElse { NetDetails.Offline } }
            if (!demo && d != details) details = d
        }
    }

    fun checkInternet() {
        if (demo || testing) return
        val gen = ++checkGen
        internet = InternetState.Checking
        worker.launch {
            val d = io { runCatching { read() }.getOrElse { NetDetails.Offline } }
            if (demo || gen != checkGen) return@launch
            details = d
            val state = io { runCatching { internetCheck(d) }.getOrElse { InternetState.Problem("No Internet", "The internet couldn’t be checked. Try again in a minute.") } }
            if (!demo && gen == checkGen && !testing) internet = state
        }
    }

    fun toggleSpeedTest() = if (testing) stopSpeedTest() else startSpeedTest()

    fun startSpeedTest() {
        if (demo || testing) return
        // the test pings too: it answers the internet check still running
        checkGen++
        if (internet == InternetState.Checking) internet = InternetState.Idle
        val r = SpeedTest.Run()
        run = r
        speed = SpeedState.Running(pinging = true, mbps = null, fraction = 0f, bytes = 0)
        worker.launch {
            val outcome = runCatching {
                io {
                    try {
                        speedTest(r) { pinging, mbps, fraction, bytes ->
                            if (run === r) speed = SpeedState.Running(pinging, mbps, fraction, bytes)
                        }
                    } finally {
                        r.cancel()
                    }
                }
            }
            if (run !== r) return@launch
            run = null
            outcome.fold(
                onSuccess = { res ->
                    speed = SpeedState.Done(res)
                    last = res
                    if (res.pingMs != null) internet = InternetState.Online(res.pingMs, res.jitterMs)
                    store[LAST_ID] = res.kept()
                },
                onFailure = { e ->
                    speed = SpeedState.Failed(failureText(e))
                    // say what's wrong, if it's the connection rather than the test server
                    checkInternet()
                },
            )
        }
    }

    /** Stop pressed, or the panel closed: whatever it downloaded so far is dropped. */
    fun stopSpeedTest() {
        val r = run ?: return
        run = null
        r.cancel()
        speed = SpeedState.Idle
    }

    /** The panel closed (Back, or the Control Centre gone): a test stops, a check's answer is not waited for. */
    fun closed() {
        stopSpeedTest()
        checkGen++
        if (internet == InternetState.Checking) internet = InternetState.Idle
    }

    /** "Used 50 MB · Tested 3:42 pm" (today), else "… · Tested 26 Nov". */
    fun testedLine(r: SpeedResult, now: Long = System.currentTimeMillis()): String {
        val zone = java.time.ZoneId.systemDefault()
        val at = java.time.Instant.ofEpochMilli(r.at).atZone(zone)
        val today = at.toLocalDate() == java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val whenText = if (today) WeatherPage.clock(at.toLocalDateTime().toString(), h24())
        else java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH).format(at)
        return "Used ${(r.bytes + 500_000) / 1_000_000} MB  ·  Tested $whenText"
    }

    private fun failureText(e: Throwable): String = when {
        details?.connected == false -> "The TV isn’t connected to a network."
        e is UnknownHostException -> "The TV couldn’t look up the test server. Check the internet connection."
        e is SpeedTest.NoData -> "The test server didn’t send anything. Try again in a minute."
        else -> "The test server couldn’t be reached. Try again in a minute."
    }

    /**
     * CI's pictures (debug builds, prism.net): a fixed panel (wifi, weak, ethernet, testing, offline, idle); null goes
     * back to the real network. The addresses are made up.
     */
    fun demo(kind: String?, now: Long = System.currentTimeMillis()) {
        if (kind == null) {
            if (demo) {
                demo = false
                details = null
                internet = InternetState.Idle
                speed = SpeedState.Idle
                last = null
            }
            return
        }
        stopSpeedTest()
        checkGen++
        demo = true
        val wifi = NetDetails(
            connected = true, ethernet = false, name = "Prism Home", rssi = -52, band = "5 GHz · Channel 44",
            standard = "Wi-Fi 6", linkMbps = 1201, ip = "192.168.1.42", router = "192.168.1.1", dns = "1.1.1.1, 1.0.0.1",
            validated = true,
        )
        val ethernet = NetDetails(
            connected = true, ethernet = true, name = "Ethernet", linkMbps = 1000, ip = "192.168.1.40",
            router = "192.168.1.1", dns = "192.168.1.1", validated = true,
        )
        val hourAgo = now - 3_600_000L
        when (kind) {
            "ethernet", "testing" -> {
                details = ethernet
                internet = InternetState.Online(9, 1)
                val r = SpeedResult(611.0, 9, 1, 49_800_000, hourAgo)
                last = r
                speed = if (kind == "testing") SpeedState.Running(false, 588.4, 0.46f, 23_000_000) else SpeedState.Done(r)
            }
            "offline" -> {
                details = NetDetails.Offline
                internet = InternetState.Problem("Not Connected", "Connect to Wi-Fi or plug in Ethernet in Network Settings.")
                last = null
                speed = SpeedState.Idle
            }
            "weak" -> {
                details = wifi.copy(rssi = -76, band = "2.4 GHz · Channel 6", standard = "Wi-Fi 4", linkMbps = 52)
                internet = InternetState.Online(31, 9)
                val r = SpeedResult(18.6, 31, 9, 16_400_000, now)
                last = r
                speed = SpeedState.Done(r)
            }
            "idle" -> {
                details = wifi
                internet = InternetState.Online(14, 2)
                last = null
                speed = SpeedState.Idle
            }
            else -> {
                details = wifi
                internet = InternetState.Online(14, 2)
                val r = SpeedResult(243.6, 14, 2, 50_000_000, now)
                last = r
                speed = SpeedState.Done(r)
            }
        }
    }

    companion object {
        /** The last speed test, kept on this box only (Backup leaves status_ settings out). */
        const val LAST_ID = "status_net_speed"
    }
}
