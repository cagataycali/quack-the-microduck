package technology.tiny.quack.kit

import technology.tiny.quack.kit.DemoSolid.Companion.at
import technology.tiny.quack.kit.DemoSolid.Companion.ball
import technology.tiny.quack.kit.DemoSolid.Companion.box
import technology.tiny.quack.kit.DemoSolid.Companion.column
import technology.tiny.quack.kit.DemoSolid.Companion.cone
import technology.tiny.quack.kit.DemoSolid.Companion.limb
import technology.tiny.quack.kit.DemoSolid.Decal as D

internal fun practiceRoom() = DemoRoom(-2.0..2.0, -2.0..2.0) {
    add(
        null,
        box(-2.05..-2.0, -2.05..2.05, 0.0..0.3, 0xC9D2CF), box(2.0..2.05, -2.05..2.05, 0.0..0.3, 0xC9D2CF),
        box(-2.05..2.05, -2.05..-2.0, 0.0..0.3, 0xC9D2CF), box(-2.05..2.05, 2.0..2.05, 0.0..0.3, 0xC9D2CF),
    )
    for ((x, y) in listOf(0.55 to 0.31, 0.55 to -0.31, 1.05 to -0.45, 1.05 to 0.09, 1.57 to 0.03, 1.57 to 0.57, -0.85 to -0.82, -0.34 to 1.45, -1.25 to 1.23)) {
        add(null, cone(x, y, 0.055, 0.194, 0xE77B2F))
    }
    floor = listOf(DemoPatch(-2.0..2.0, -2.0..2.0, 0xDFE4E3, tiles = true))
    places = listOf(Place("blue circle", -1.0, 0.0), Place("orange circle", -0.15, -1.29), Place("start", 0.0, 0.0))
    known = listOf(DemoSpot(0.0, 0.0), DemoSpot(-0.9, 0.3))
}

private const val PAINT = 0xEFE9DD
private const val WARM = 0xF2E3CF
private const val COOL = 0xDDE8E4
private const val WOOD = 0xB98B5E
private const val DARK = 0x7A5A3E
private const val WHITE = 0xF6F4EF
private const val SEAT = 0xE8A54B
private val SPINES = intArrayOf(0xD96C4F, 0x3C7A89, 0xE8A54B, 0x6E8F5E, 0x8A6BB0, 0xD9C7A5)

internal fun furnishedFlat() = DemoRoom(-2.4..4.4, -2.2..3.2) {
    // Outer walls, with windows and pictures on their inner sides.
    add(null, box(-2.5..-2.4, -2.3..1.1, 0.0..2.4, COOL, D("+x", -1.25, 0.05, 1.0, 2.0, 0xBFE3F2)))
    add(null, box(-2.5..-2.4, 1.1..3.3, 0.0..2.4, WARM))
    add(null, box(4.4..4.5, -2.3..3.3, 0.0..2.4, PAINT, D("-x", 0.4, 0.9, 1.0, 1.6, 0xE8A54B)))
    add(null, box(-2.4..1.5, -2.3..-2.2, 0.0..2.4, COOL, D("+y", -2.0, -1.2, 0.9, 1.5, 0xF1C75B), D("+y", -1.9, -1.3, 1.0, 1.4, 0x3C7A89)))
    add(null, box(1.5..4.4, -2.3..-2.2, 0.0..2.4, 0xF3EBD9, D("+y", 2.3, 3.4, 1.15, 1.95, 0xC9E8F5)))
    add(null, box(-2.4..4.4, 3.2..3.3, 0.0..2.4, WARM, D("-y", 0.5, 1.6, 1.0, 1.9, 0xC9E8F5), D("-y", -2.1, -1.1, 1.0, 1.8, 0xBFE3F2)))
    // Inner walls, with gaps where the doors are.
    for ((from, to) in listOf(-2.2 to -1.5, -0.5 to 0.3, 1.05 to 1.15)) { add(null, box(1.45..1.55, from..to, 0.0..2.4, PAINT)) }
    for ((from, to) in listOf(1.55 to 3.25, 4.1 to 4.4)) { add(null, box(from..to, 0.15..0.25, 0.0..2.4, 0xE9DFC9)) }
    for ((from, to) in listOf(-2.4 to -1.75, -0.85 to 1.45, 1.55 to 1.65, 2.4 to 3.15, 3.95 to 4.4)) { add(null, box(from..to, 1.05..1.15, 0.0..2.4, PAINT)) }
    add(null, box(-0.35..-0.25, 1.15..3.2, 0.0..2.4, WARM), box(2.55..2.65, 1.15..3.2, 0.0..2.4, 0xD9E6EA))

    // Living room.
    add(
        "couch",
        box(-2.36..-1.5, -1.55..0.3, 0.05..0.38, 0x3F7F86), box(-2.36..-2.12, -1.55..0.3, 0.38..0.78, 0x397379),
        box(-2.12..-1.5, -1.55..-1.38, 0.38..0.58, 0x397379), box(-2.12..-1.5, 0.13..0.3, 0.38..0.58, 0x397379),
        box(-2.12..-1.98, -1.2..-0.8, 0.38..0.7, 0xE98B6D), box(-2.12..-1.98, -0.4..-0.02, 0.38..0.7, 0xF1C75B),
    )
    for ((x, y) in listOf(-1.12 to -0.9, -1.12 to -0.24, -0.58 to -0.9, -0.58 to -0.24)) { add(null, box(x..x + 0.045, y..y + 0.045, 0.0..0.36, DARK)) }
    add(null, box(-1.15..-0.5, -0.95..-0.16, 0.36..0.4, WOOD))
    add(null, box(-0.6..0.8, -2.18..-1.82, 0.0..0.4, WOOD, D("+y", -0.55, 0.07, 0.06, 0.35, 0xA97C51), D("+y", 0.13, 0.75, 0.06, 0.35, 0xA97C51)))
    add("tv", box(-0.45..0.65, -2.08..-2.02, 0.46..1.08, 0x20262B, D("+y", -0.41, 0.61, 0.5, 1.04, 0x34596B)))
    val books = (0..2).flatMap { shelf ->
        (0..8).map { n ->
            val x = 0.2 + n * 0.118
            val low = 0.08 + shelf * 0.45
            D("-y", x, x + 0.095, low, low + 0.24 + (n * 5 + shelf * 3) % 4 * 0.03, SPINES[(n * 7 + shelf * 2) % 6])
        }
    }
    add("book", box(0.15..1.3, 0.8..1.04, 0.0..1.9, 0xC79A6B, *books.toTypedArray()))
    add(
        "potted plant",
        column(-2.1, 0.78, 0.13, 0.0..0.27, 0xC9714B), limb(at(-2.1, 0.78, 0.25), at(-1.95, 0.62, 0.72), 0.045, 0x4E8A55),
        limb(at(-2.1, 0.78, 0.25), at(-2.24, 0.68, 0.86), 0.05, 0x3E7647),
        limb(at(-2.1, 0.78, 0.25), at(-2.06, 0.92, 0.95), 0.05, 0x5B9A62),
        limb(at(-2.1, 0.78, 0.25), at(-1.92, 0.86, 0.58), 0.04, 0x6CAB6E),
    )
    add(
        "cat",
        limb(at(0.98, -1.3, 0.09), at(1.2, -1.38, 0.09), 0.085, 0xD98E4A), ball(0.88, -1.24, 0.13, 0.062, 0xE39B57),
        limb(at(0.86, -1.2, 0.18), at(0.86, -1.2, 0.2), 0.016, 0xC57B3B),
        limb(at(0.88, -1.29, 0.18), at(0.88, -1.29, 0.2), 0.016, 0xC57B3B),
        limb(at(1.28, -1.38, 0.05), at(1.12, -1.52, 0.03), 0.022, 0xC57B3B),
    )

    // Kitchen.
    add(
        "oven",
        box(2.62..3.2, -2.18..-1.62, 0.0..0.86, 0xE4E6E3, D("+y", 2.68, 3.14, 0.14, 0.58, 0x23292D), D("+y", 2.7, 3.12, 0.64, 0.67, 0x9AA3A3)),
    )
    add(
        null,
        box(1.7..2.62, -2.18..-1.62, 0.0..0.86, 0x86A89A, D("+y", 1.74, 2.14, 0.12, 0.8, 0x7A9D8F), D("+y", 2.18, 2.58, 0.12, 0.8, 0x7A9D8F)),
        box(3.2..3.7, -2.18..-1.62, 0.0..0.86, 0x86A89A, D("+y", 3.24, 3.66, 0.12, 0.8, 0x7A9D8F)),
        box(1.68..3.72, -2.19..-1.58, 0.86..0.9, 0xEDE3D2),
    )
    add(
        "refrigerator",
        box(3.76..4.36, -2.16..-1.52, 0.0..1.82, 0xDDE3E6, D("+y", 3.79, 4.33, 0.05, 1.05, 0xE9EEF0), D("+y", 3.79, 4.33, 1.09, 1.78, 0xE9EEF0), D("+y", 3.83, 3.86, 0.7, 1.0, 0x9AA3A3)),
    )
    add(
        "dining table",
        box(2.7..2.75, -0.9..-0.85, 0.0..0.7, DARK), box(3.55..3.6, -0.9..-0.85, 0.0..0.7, DARK),
        box(2.7..2.75, -0.3..-0.25, 0.0..0.7, DARK), box(3.55..3.6, -0.3..-0.25, 0.0..0.7, DARK),
        box(2.65..3.65, -0.95..-0.2, 0.7..0.74, WOOD),
    )
    for ((x, y) in listOf(2.95 to -1.22, 4.0 to -0.75)) {
        add(
            "chair",
            box(x..x + 0.035, y..y + 0.035, 0.0..0.43, DARK), box(x + 0.3..x + 0.335, y..y + 0.035, 0.0..0.43, DARK),
            box(x..x + 0.035, y + 0.3..y + 0.335, 0.0..0.43, DARK), box(x + 0.3..x + 0.335, y + 0.3..y + 0.335, 0.0..0.43, DARK),
            box(x - 0.02..x + 0.355, y - 0.02..y + 0.355, 0.43..0.47, SEAT), box(x..x + 0.335, y..y + 0.03, 0.47..0.88, SEAT),
        )
    }
    add("bowl", column(1.72, -0.28, 0.075, 0.0..0.055, 0x4C8DB5))
    add(
        "person",
        limb(at(2.2, -1.36, 0.06), at(2.2, -1.38, 0.78), 0.062, 0x3B4A66),
        limb(at(2.4, -1.36, 0.06), at(2.4, -1.38, 0.78), 0.062, 0x3B4A66), limb(at(2.2, -1.29, 0.035), at(2.2, -1.4, 0.035), 0.045, WHITE),
        limb(at(2.4, -1.29, 0.035), at(2.4, -1.4, 0.035), 0.045, WHITE), limb(at(2.3, -1.39, 0.88), at(2.3, -1.39, 1.3), 0.17, 0xD96C4F),
        limb(at(2.1, -1.36, 1.32), at(2.05, -1.42, 0.95), 0.05, 0xD96C4F),
        limb(at(2.5, -1.36, 1.32), at(2.55, -1.42, 0.95), 0.05, 0xD96C4F), ball(2.3, -1.38, 1.63, 0.11, 0xE8B894),
        ball(2.3, -1.42, 1.68, 0.11, 0x4A3527),
    )

    // Hall, bedroom, study and bathroom.
    add(
        "suitcase",
        box(4.05..4.33, 0.35..0.8, 0.04..0.66, 0x5677A8, D("-x", 0.4, 0.75, 0.2, 0.23, 0x47648F), D("-x", 0.4, 0.75, 0.4, 0.43, 0x47648F)),
    )
    add(
        "bed",
        box(0.4..1.45, 1.75..3.17, 0.12..0.3, WOOD), box(0.42..1.43, 1.72..3.1, 0.3..0.5, 0xF3EFE6),
        box(0.4..1.45, 1.7..2.6, 0.5..0.56, 0x7C93C3), box(0.4..1.45, 3.12..3.18, 0.3..0.95, WOOD),
        box(0.5..1.35, 2.72..3.05, 0.5..0.62, WHITE),
    )
    add(
        "teddy bear",
        ball(2.25, 2.75, 0.13, 0.125, 0xB07B4A), ball(2.23, 2.74, 0.31, 0.09, 0xB9854F), ball(2.2, 2.81, 0.39, 0.032, 0xA06C3D),
        ball(2.2, 2.67, 0.39, 0.032, 0xA06C3D), limb(at(2.17, 2.85, 0.05), at(2.05, 2.88, 0.05), 0.045, 0xB9854F),
        limb(at(2.17, 2.65, 0.05), at(2.05, 2.62, 0.05), 0.045, 0xB9854F),
    )
    add(
        null,
        box(-2.36..-2.31, 2.6..2.65, 0.0..0.7, DARK), box(-1.25..-1.2, 2.6..2.65, 0.0..0.7, DARK),
        box(-2.38..-1.17, 2.56..3.17, 0.7..0.74, WOOD), box(-1.7..-1.2, 2.7..3.15, 0.12..0.7, 0xC79A6B),
    )
    add(
        "chair",
        column(-1.95, 2.35, 0.03, 0.06..0.44, 0x555B60), column(-1.95, 2.35, 0.2, 0.0..0.05, 0x555B60),
        box(-2.15..-1.75, 2.15..2.55, 0.44..0.5, 0x6E8F5E), box(-2.12..-1.78, 2.13..2.17, 0.5..0.95, 0x6E8F5E),
    )
    add("backpack", box(-0.72..-0.42, 2.7..2.92, 0.0..0.42, 0xD96C4F, D("-y", -0.68, -0.46, 0.05, 0.2, 0xC45C41)))
    add("toilet", column(4.05, 2.7, 0.18, 0.0..0.4, WHITE), box(4.2..4.38, 2.5..2.9, 0.0..0.78, WHITE))
    add(null, box(2.66..3.3, 1.7..3.18, 0.0..0.52, 0xFBFBF9))

    floor = listOf(
        DemoPatch(-2.4..1.5, -2.2..1.1, 0xD9B98C, planks = true), DemoPatch(1.5..4.4, -2.2..0.2, 0xE6E2D8, tiles = true),
        DemoPatch(1.5..4.4, 0.2..1.1, 0xCFAE82, planks = true), DemoPatch(-2.4..2.6, 1.1..3.2, 0xD9BD97, planks = true),
        DemoPatch(2.6..4.4, 1.1..3.2, 0xC5D6D8, tiles = true), DemoPatch(-1.45..0.75, -1.25..0.62, 0xEFE3CE),
        DemoPatch(-1.37..0.67, -1.17..0.54, 0xE28570), DemoPatch(-1.31..0.61, -1.11..0.48, 0xF3EAD9), DemoPatch(1.75..2.45, 1.35..1.85, 0x9FB6C9),
    )
    places = listOf(Place("bookshelf", 0.75, 0.5), Place("charging spot", 0.0, 0.0), Place("hall", 2.6, 0.65), Place("kitchen", 2.05, -0.95), Place("sofa", -1.25, 0.2))
    known = listOf(DemoSpot(0.0, 0.0), DemoSpot(-0.9, 0.55), DemoSpot(0.9, -0.55), DemoSpot(1.9, -0.8), DemoSpot(2.3, 0.65))
    ball = DemoSpot(0.62, -0.72)
    dot = DemoSpot(0.7, 0.2)
}
