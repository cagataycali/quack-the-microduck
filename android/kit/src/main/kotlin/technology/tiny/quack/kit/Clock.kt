package technology.tiny.quack.kit

/**
 * Seconds that only go forward. Java's own clock stands still while the phone sleeps, and an old state would then pass
 * for a new one, so the app sets `Clock.nanos = SystemClock::elapsedRealtimeNanos` at launch.
 */
object Clock {
    @Volatile var nanos: () -> Long = System::nanoTime
    fun now(): Double = nanos() / 1e9
}
