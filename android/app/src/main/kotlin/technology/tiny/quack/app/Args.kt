package technology.tiny.quack.app

import android.content.Intent
import android.os.Bundle
import technology.tiny.quack.BuildConfig

/**
 * What a debug build was started with, for pictures and tests: `am start … --es screen drive --ez demo true`.
 * Always empty in a release, because any other app can start this one with anything.
 *
 * `demo` with `demoScene` (see `DemoScene`), `dashboard` with `token`, `fresh` (as if nothing was paired), `screen`, `onboarding`,
 * `fps` (how often the 3D duck is drawn); screens may read their own.
 */
object Args {
    private var extras: Bundle = Bundle.EMPTY
    fun take(intent: Intent) { if (BuildConfig.DEBUG) extras = intent.extras ?: Bundle.EMPTY }
    fun string(key: String): String? = if (BuildConfig.DEBUG) extras.getString(key) else null
    fun bool(key: String): Boolean = BuildConfig.DEBUG && (extras.getBoolean(key) || extras.getString(key)?.uppercase() in setOf("YES", "TRUE", "1"))
}
