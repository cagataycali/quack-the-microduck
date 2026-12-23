package technology.tiny.quack.kit

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The private dashboard that scripts/kit.sh started for this process of the test run. Without one, live tests are skipped. */
fun testDashboard(): String {
    val all = System.getenv("QUACK_TEST_URL").orEmpty().split(" ").filter { it.isNotEmpty() }
    assumeTrue("No dashboard to test against", all.isNotEmpty())
    return all[(System.getProperty("org.gradle.test.worker")?.toIntOrNull() ?: 0) % all.size]
}

class HarnessTest {
    @Test
    fun theRealDashboardAnswers() {
        OkHttpClient().newCall(Request.Builder().url(testDashboard() + "/api/health").build()).execute().use {
            assertEquals("""{"ok":true}""", it.body.string())
        }
    }
}
