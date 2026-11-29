package app.outage.shell

import android.content.Context
import app.outage.alarm.AlarmState
import app.outage.onboarding.OnboardingFacts
import app.outage.onboarding.OnboardingFlow
import app.outage.onboarding.OnboardingStore
import app.outage.onboarding.PrefsOnboardingStore
import app.outage.sensor.SensorState
import app.outage.ui.FeatureRegistry
import app.outage.places.PlacePick

/**
 * The shell's long-lived objects, built once in [app.outage.OutageApp]. Nothing starts here (R1.4); the sensor starts
 * after first run and when the app is shown (ADR 0032), through [sensorStarter].
 */
class ShellGraph(context: Context) {
    val store: ShellStore = PrefsShellStore(context)
    val areaCache = PrefsAreaCache(context)
    val connectivity: Connectivity = AndroidConnectivity(context)

    /** Set by the sensor feature. Called after first run and on each app resume once set up. */
    var sensorStarter: () -> Unit = {}

    /** Set by the shell while it is shown, so a feature screen can open another feature or go back. */
    var openFeature: (String) -> Unit = {}
    var goBack: () -> Unit = {}

    /** Set by the sensor feature; Home shows it (app-shell R2.1). */
    var sensorState: () -> SensorState? = { null }

    /** Set by the Power Log: hours with power seen today, null with nothing watched today. Read off the main thread. */
    var todayPowerHours: () -> Double? = { null }

    /** Set by the Light Alarm feature; Home shows it (app-shell R2.5). Read off the main thread. */
    var alarmState: () -> AlarmState? = { null }

    /** Set by the spot feature: saves the cell and "Ward, LGA" picked in first run (ADR 0056). False when it was not saved. */
    var saveSpot: (PlacePick) -> Boolean = { false }

    /** Set by the places feature: saved places beyond Home, their power and alerts (ADR 0065). */
    var myPlaces: app.outage.places.MyPlacesHub? = null

    /**
     * Set by the "Where I charge" feature (ADR 0063): first run calls it with the answer to the opt-in card shown after the
     * spot is picked (true after Allow). Null hides the card.
     */
    var chargePlaceChoice: ((Boolean) -> Unit)? = null

    /** The short value a Settings row shows on its right ("On", "Off"), as a string resource, or null for none. */
    var settingsValue: (Context, String) -> Int? = { _, _ -> null }

    /** Set when the build has a Worker address: asks the Worker for the spot's state (real mode only). */
    var areaSync: AreaStatusSync? = null

    val sources: StatusSources = object : StatusSources by NoStatusSources {
        override fun areaStatus(): AreaStatus? = areaCache.read()
        override fun refreshArea(): Boolean = areaSync?.refresh() ?: false
        override fun sensorState(): SensorState? = this@ShellGraph.sensorState()
        override fun todayPowerHours(): Double? = this@ShellGraph.todayPowerHours()
        override fun alarmState(): AlarmState? = this@ShellGraph.alarmState()
    }
    val onboarding: OnboardingStore = PrefsOnboardingStore(context)
    val deletes = DeleteRegistry(store).also {
        it.register("shell") { store.clearAll() }
        it.register("area_cache") { areaCache.clear() }
        it.register("onboarding") { onboarding.clear() }
    }
    val features = FeatureRegistry(deletes)

    /** First run is one screen with one button (ADR 0026), so it is needed until it has been done once. */
    fun onboardingNeeded(): Boolean = !store.onboardingDone

    /** The OK button: records consent and finishes setup in one step. Returns false if the record could not be written. */
    fun completeFirstRun(nowMs: Long): Boolean {
        val flow = OnboardingFlow.open(onboarding, OnboardingFacts(notificationsOk = true, fullScreenOk = true, batteryExempt = false))
        val ok = flow.firstRun(OnboardingFlow.CONSENT_VERSION, nowMs)
        if (ok) {
            store.onboardingDone = true
            sensorStarter()
        }
        return ok
    }
}
