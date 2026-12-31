package ir.vibracenter.hamseda

/** Shared state between the activity and the background notification poller. */
object AppState {
    /** true while the app is visible on screen; native poller stays quiet then (the site itself notifies). */
    @Volatile
    var visible: Boolean = false
}
