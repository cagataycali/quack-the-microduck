package technology.tiny.quack.kit

// What a pinned favourite sends and when it may be played: the dashboard's own rules for each kind.

val DrivePin.action: String
    get() = when (kind) { DrivePin.Kind.face -> "express"; DrivePin.Kind.sound -> "sound"; DrivePin.Kind.move -> "move"; DrivePin.Kind.combo -> "combo" }
val DrivePin.parameters: JSON get() = if (kind == DrivePin.Kind.combo) json("steps" to steps) else json("name" to name)
fun DrivePin.label(duck: About): String = if (kind == DrivePin.Kind.move) duck.moves.firstOrNull { it.name == name }?.label ?: name.titled else name.titled

/** The duck knows it. Sounds belong to the dashboard, and combinations are checked by it step by step. */
fun DrivePin.isKnown(duck: About, sounds: List<String>): Boolean = when (kind) {
    DrivePin.Kind.face -> name in duck.expressions
    DrivePin.Kind.move -> duck.moves.any { it.name == name }
    DrivePin.Kind.sound -> name in sounds
    DrivePin.Kind.combo -> steps.isNotEmpty()
}
fun DrivePin.isAble(duck: Duck): Boolean = when (kind) {
    DrivePin.Kind.face -> duck.free && name in duck.about.expressions
    DrivePin.Kind.sound -> duck.ready
    DrivePin.Kind.move -> duck.ready && GameName.solo !in duck.live.games && duck.about.moves.any { it.name == name }
    DrivePin.Kind.combo -> duck.free
}
/** Why to ask a person before it is played, or null. `sitting` are the expressions that also sit the duck down. */
fun DrivePin.warning(duck: About, sitting: List<String>): String? = when {
    kind == DrivePin.Kind.face && name in sitting -> "${duck.name} also sits down for this one. Check that nothing is behind it."
    kind == DrivePin.Kind.move && duck.mode == Mode.robot && duck.moves.firstOrNull { it.name == name }?.trusted == false -> "It fell over in its rehearsal. Play it on ${duck.name} anyway?"
    kind == DrivePin.Kind.combo && duck.mode == Mode.robot -> Steps.question(steps, duck.name, duck.moves)?.message
    else -> null
}

/** What a row of favourites shows for this duck: the person's pins it knows, or a few of its own to start with. */
fun DriveShelf.shown(duck: About, sounds: List<String>): List<DrivePin> =
    pins?.filter { it.isKnown(duck, sounds) } ?: DriveShelf.usual(duck.expressions, duck.moves.filter { it.trusted }.map { it.name }, sounds)
fun DriveShelf.shown(duck: Duck, sounds: List<String>): List<DrivePin> = shown(duck.about, sounds)
