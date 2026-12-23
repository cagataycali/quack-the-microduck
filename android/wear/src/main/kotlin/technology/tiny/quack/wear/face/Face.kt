package technology.tiny.quack.wear.face

import android.content.Context

/** What on a watch face changes with the ducks. */
val faces: List<Class<*>> = listOf(BatteryFace::class.java, MoodFace::class.java)

/** Which duck somebody chose for a place on the watch face. */
class FaceChoices(context: Context) {
    private val store = context.getSharedPreferences("faces", Context.MODE_PRIVATE)
    operator fun get(place: Int): String? = store.getString(place.toString(), null)
    operator fun set(place: Int, duck: String?) = store.edit().putString(place.toString(), duck).apply()
}
