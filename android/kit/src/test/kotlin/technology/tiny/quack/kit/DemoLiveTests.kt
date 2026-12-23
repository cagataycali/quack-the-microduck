package technology.tiny.quack.kit

/** The app's own link and flock on the demo, asked in the same way as a real dashboard. */
class DemoLiveTests : LiveTests() {
    override fun api() = API(Dashboard.demo, DemoTransport()).also { DemoTransport.painter = AwtPainter }
}
