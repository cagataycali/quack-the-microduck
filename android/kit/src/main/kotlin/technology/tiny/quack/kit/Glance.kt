package technology.tiny.quack.kit

import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The flock as widgets, complications and the watch show it: small, and good enough when nothing can be loaded. */
data class Glance(val dashboard: String, val date: Instant = Instant.now(), val birds: List<Bird>) : Writes {
    data class Bird(
        val id: String,
        val name: String,
        val color: Shell,
        val isReal: Boolean,
        val online: Boolean,
        val battery: Int?,
        val mood: String,
        val warn: Boolean,
        /** Plays something now, or a game runs. */
        val doing: String,
        val thinker: Boolean,
        val call: Boolean,
        /** It sits, or its joints are soft. */
        val rests: Boolean = false,
    ) : Writes {
        constructor(duck: Duck, thinker: Boolean = false, call: Boolean = false) : this(
            duck.id, duck.name, duck.color, duck.isReal, duck.live.online, duck.battery, duck.mood.text, duck.mood.warn,
            duck.performing.ifEmpty { duck.live.games.firstOrNull()?.name?.titled ?: "" }, thinker, call,
            rests = duck.live.seat == true || duck.live.safety?.limp == true,
        )
        override val json: JSON
            get() = json(
                "id" to id, "name" to name, "color" to color, "isReal" to isReal, "online" to online, "battery" to battery,
                "mood" to mood, "warn" to warn, "doing" to doing, "thinker" to thinker, "call" to call, "rests" to rests,
            )
        companion object : Reads<Bird> {
            override fun read(json: JSON): Bird? {
                val id = json["id"].string ?: return null
                return Bird(
                    id, json["name"].string ?: id, json["color"].one() ?: Shell.cream, json["isReal"].bool ?: true, json["online"].bool ?: false, json["battery"].int,
                    json["mood"].string ?: "", json["warn"].bool ?: false, json["doing"].string ?: "", json["thinker"].bool ?: false, json["call"].bool ?: false,
                    json["rests"].bool ?: false,
                )
            }
        }
    }
    override val json: JSON get() = json("dashboard" to dashboard, "date" to date.toEpochMilli() / 1000.0, "birds" to birds)
    fun save() = Vault.defaults.keep(KEY, this)

    companion object : Reads<Glance> {
        private const val KEY = "glance"
        override fun read(json: JSON): Glance? = Glance(json["dashboard"].string ?: return null, instant(json["date"].double ?: 0.0), json["birds"].list(Bird) ?: return null)
        fun saved(): Glance? = Vault.defaults.read(KEY, Glance)
        fun clear() { Vault.defaults[KEY] = null }

        /** Asks the dashboard now, over plain HTTP, so it also works on the watch and in a widget. */
        suspend fun load(api: API): Glance = coroutineScope {
            val agents = async { maybe { api.agents() } }
            val records = api.duckRecords()
            val info = agents.await()
            Glance(api.dashboard.dashboard, birds = records.mapNotNull { record ->
                val duck = maybe { api.state(record.id) } ?: return@mapNotNull null
                Bird(duck, info?.thinkers?.get(record.id)?.on ?: false, info?.voice?.devices?.firstOrNull { it.slug == record.id }?.active ?: false)
            })
        }
    }
}

/** Null when it fails. Unlike `runCatching` it lets a cancelled job end. */
internal suspend fun <T> maybe(job: suspend () -> T): T? = try { job() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
