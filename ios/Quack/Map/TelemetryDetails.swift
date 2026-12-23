import QuackKit
import SwiftUI

private func yes(_ v: Bool?, _ yes: String, _ no: String) -> String { v.map { $0 ? yes : no } ?? "—" }

struct ReadyRows: View {
    var duck: Duck
    static func summary(_ duck: Duck) -> String {
        if duck.live.safety?.fallen == true { return "Not while it lies on the floor" }
        if duck.live.safety?.pickedUp == true { return "Not while somebody holds it" }
        if let why = duck.live.control.blocked, !why.isEmpty { return why }
        if duck.live.readiness.homed == false { return "It has not found its starting position yet" }
        if duck.live.readiness.enabled == false { return "Its motors are asleep" }
        return duck.live.seat == true ? "Everything answers. It is sitting." : "Everything answers"
    }
    var body: some View {
        let live = duck.live, safety = live.safety
        if let reason = live.health.reason, !reason.isEmpty { Label(reason, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
        Fact("Board", yes(live.health.healthy, "Healthy", "Needs a look"), warn: live.health.healthy == false)
        Fact("Starting position", yes(live.readiness.homed, "Found", "Not yet"), warn: live.readiness.homed == false)
        Fact("Motor control", yes(live.readiness.enabled, "On", "Asleep"), warn: live.readiness.enabled == false)
        Fact("Posture", yes(live.readiness.sitting, "Sitting", "Standing"))
        if duck.isReal { Fact("Camera", live.camera ? "Fresh pictures" : "No pictures", warn: !live.camera) }
        Divider()
        Fact("On its feet", yes(safety?.fallen.map(!), "Yes", "Fallen"), warn: safety?.fallen == true)
        Fact("In somebody’s hands", yes(safety?.pickedUp, "Yes", "No"), warn: safety?.pickedUp == true)
        Fact("Limp", yes(safety?.limp, "Yes", "No"), warn: safety?.limp == true)
        if live.petted { Fact("Petted", "Now") }
    }
}

/// What was asked of the legs and what they do: the bar is applied, the line is requested.
struct WalkRows: View {
    @Environment(AppModel.self) private var model
    var duck: Duck
    static func summary(_ duck: Duck) -> String {
        guard let move = duck.live.move, move.applied.count == 3 else { return "Nothing reported" }
        if !move.limitedBy.isEmpty { return "Held back by " + move.limitedBy.map { $0.titled.lowercased() }.joined(separator: ", ") }
        return move.applied.allSatisfy { abs($0) < 0.01 } ? "Standing still" : "On the move"
    }
    var body: some View {
        let move = duck.live.move, top = model.settings?.reach.speed ?? Reach.usual.speed
        Fact("Doing", duck.live.policy?.titled ?? "—")
        if let how = duck.live.locomotion { Fact("Moves on", how == "roller" ? "Skates" : "Feet") }
        VStack(alignment: .leading, spacing: 14) {
            axis("Forward and back", "Forward", "Back", 0, top, "m/s")
            axis("Sideways", "Left", "Right", 1, top, "m/s")
            axis("Turning", "Left", "Right", 2, 1, "rad/s")
        }
        HStack(spacing: 16) {
            HStack(spacing: 6) { Capsule().fill(Theme.green).frame(width: 16, height: 8); Text("Applied") }
            HStack(spacing: 6) { Capsule().fill(Theme.ink).frame(width: 3, height: 14); Text("Requested") }
        }
        .font(.caption).foregroundStyle(Theme.sub).accessibilityHidden(true)
        Divider()
        Fact("Held back by", move.map { $0.limitedBy.isEmpty ? "Nothing" : $0.limitedBy.map(\.titled).joined(separator: ", ") } ?? "—", warn: move?.limitedBy.isEmpty == false)
        if let source = move?.source { Fact("Last driven by", source.titled) }
    }
    private func axis(_ title: String, _ plus: String, _ minus: String, _ i: Int, _ top: Double, _ unit: String) -> some View {
        let move = duck.live.move
        let applied = move.flatMap { $0.applied.indices.contains(i) ? $0.applied[i] : nil }, asked = move.flatMap { $0.requested.indices.contains(i) ? $0.requested[i] : nil }
        func words(_ v: Double?) -> String { v.map { abs($0) < 0.005 ? "0" : String(format: "%.2f", abs($0)) + " \(unit) " + ($0 > 0 ? plus : minus).lowercased() } ?? "—" }
        return VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .firstTextBaseline) {
                Text(title).foregroundStyle(Theme.sub)
                Spacer()
                Text(words(applied)).fontWeight(.medium).monospacedDigit().contentTransition(.numericText())
            }
            .font(.subheadline)
            CentredBar(value: (applied ?? 0) / top, mark: asked.map { $0 / top })
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title).accessibilityValue("Applied \(words(applied)), requested \(words(asked))")
    }
}

/// A value from −1 to 1 growing from the middle, right for more, with a line for what was wanted.
struct CentredBar: View {
    var value: Double
    var mark: Double?
    var body: some View {
        GeometryReader { box in
            let half = box.size.width / 2, v = min(1, max(-1, value)), m = mark.map { min(1, max(-1, $0)) }
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.base).frame(height: 8)
                Rectangle().fill(Theme.line).frame(width: 1, height: 14).offset(x: half)
                Capsule().fill(Theme.green).frame(width: max(abs(v) * half, v == 0 ? 0 : 3), height: 8).offset(x: v < 0 ? half + v * half : half)
                if let m, abs(m) > 0.005 || abs(v) > 0.005 { Capsule().fill(Theme.ink).frame(width: 3, height: 14).offset(x: half + m * half - 1.5) }
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: 14).animation(.smooth(duration: 0.25), value: value)
    }
}

/// Which way the body leans, as a ball in a dish.
struct BalanceRows: View {
    @Environment(Flock.self) private var flock
    var duck: Duck
    @State private var head = false
    static func summary(_ duck: Duck) -> String {
        guard let lean = duck.live.safety?.lean else { return "Not reported" }
        let most = max(abs(lean.side), abs(lean.front))
        return most < 3 ? "Upright" : words(lean)
    }
    private static func words(_ lean: (side: Double, front: Double)) -> String {
        [abs(lean.front) >= 1 ? "\(Int(near: abs(lean.front)))° \(lean.front > 0 ? "forward" : "back")" : nil,
         abs(lean.side) >= 1 ? "\(Int(near: abs(lean.side)))° to the \(lean.side > 0 ? "right" : "left")" : nil].compactMap { $0 }.joined(separator: ", ")
    }
    var body: some View {
        let lean = duck.live.safety?.lean, body = duck.live.diagnostics?["imu"]
        HStack(spacing: 18) {
            Canvas { c, size in
                let r = size.width / 2, middle = CGPoint(x: r, y: r)
                c.fill(Path(ellipseIn: CGRect(around: middle, radius: r)), with: .color(Theme.base))
                for share in [1.0 / 3, 2.0 / 3] { c.stroke(Path(ellipseIn: CGRect(around: middle, radius: r * share)), with: .color(Theme.line), lineWidth: 1) }
                var cross = Path(); cross.move(to: CGPoint(x: 0, y: r)); cross.addLine(to: CGPoint(x: size.width, y: r)); cross.move(to: CGPoint(x: r, y: 0)); cross.addLine(to: CGPoint(x: r, y: size.height))
                c.stroke(cross, with: .color(Theme.line), lineWidth: 1)
                guard let lean else { return }
                // The rim is 45°: past that the duck has fallen anyway.
                let far = min(1, hypot(lean.side, lean.front) / 45), way = atan2(-lean.front, lean.side)
                let ball = CGPoint(x: r + cos(way) * far * (r - 9), y: r + sin(way) * far * (r - 9))
                c.fill(Path(ellipseIn: CGRect(around: ball, radius: 9)), with: .color(Theme.paper))
                c.fill(Path(ellipseIn: CGRect(around: ball, radius: 7)), with: .color(far > 0.67 ? Theme.amber : Theme.green))
            }
            .frame(width: 108, height: 108).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(BalanceRows.summary(duck)).font(.system(.title3, design: .rounded, weight: .semibold))
                Text("Up is forward. The rings are 15° and 30°.").font(.caption).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
        if let body, let values = body.object { ForEach(values.sorted { $0.key < $1.key }, id: \.key) { Fact(Diagnostic.name($0.key), Diagnostic.words($0.value)) } }
        if duck.isReal {
            Divider()
            Toggle(isOn: $head) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Read the head’s motion sensor").font(.subheadline)
                    Text("Opens a second session with the robot. Some boards have it switched off.").font(.caption).foregroundStyle(Theme.sub)
                }
            }
            .onChange(of: head) { _, on in flock.watch("telemetry head", on ? .imu : nil) }
            if head {
                if let seen = duck.live.imu?.seen?.object { ForEach(seen.sorted { $0.key < $1.key }, id: \.key) { Fact(Diagnostic.name($0.key), Diagnostic.words($0.value)) } }
                else { Text(duck.live.imu?.trouble ?? "Waiting for the head sensor").font(.subheadline).foregroundStyle(Theme.sub) }
            }
        }
        Color.clear.frame(height: 0)
            .onAppear { flock.watch("telemetry balance", duck.isReal ? .diagnostics : nil) }
            .onDisappear { flock.watch("telemetry balance", nil); flock.watch("telemetry head", nil) }
    }
}

struct JointRows: View {
    var duck: Duck
    @State private var loads = false
    @State private var limb = "Head"
    var body: some View {
        let limbs = duck.live.limbs, hasLoads = duck.live.velocities != nil || duck.live.currents != nil
        Picker("Part", selection: $limb) { ForEach(limbs) { Text($0.name).tag($0.name) } }.pickerStyle(.segmented)
        if hasLoads { Picker("Values", selection: $loads.animation(.snappy)) { Text("Angles").tag(false); Text("Speed and current").tag(true) }.pickerStyle(.segmented) }
        ForEach(limbs.first { $0.name == limb }?.joints ?? []) { joint in
            if loads && hasLoads { load(joint) } else { angle(joint) }
        }
        Text(loads && hasLoads ? "Current shows how hard a motor works." : "The bar is measured, the line is the target. Ends are ±180° for turning the head and ±90° elsewhere.")
            .font(.caption).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
    }
    private func degrees(_ v: Double?) -> String { v.map { String(format: "%.1f°", $0).replacingOccurrences(of: "-", with: "−").replacingOccurrences(of: "−0.0°", with: "0.0°") } ?? "—" }
    private func angle(_ joint: Live.Joint) -> some View {
        let far = joint.id == 7 ? 180.0 : 90
        return VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .firstTextBaseline) {
                Text(joint.name).foregroundStyle(Theme.sub); Spacer()
                Text(degrees(joint.measured)).fontWeight(.medium).monospacedDigit()
            }
            .font(.subheadline)
            CentredBar(value: (joint.measured ?? 0) / far, mark: joint.target.map { $0 / far })
        }
        .accessibilityElement(children: .ignore).accessibilityLabel(joint.name)
        .accessibilityValue("Measured \(degrees(joint.measured)), target \(degrees(joint.target))")
    }
    private func load(_ joint: Live.Joint) -> some View {
        Fact(joint.name, [joint.velocity.map { String(format: "%.2f rad/s", $0).replacingOccurrences(of: "-", with: "−") }, joint.current.map { "\(Int(near: $0)) mA".replacingOccurrences(of: "-", with: "−") }].compactMap { $0 }.joined(separator: "  ·  "))
    }
}

struct NearbyRows: View {
    var duck: Duck
    var flock: [About]
    static func summary(_ duck: Duck, _ flock: [About]) -> String { duck.live.nearby.map { "\($0.name(among: flock, besides: duck.id)) \($0.nearness)" }.joined(separator: ", ") }
    var body: some View {
        ForEach(duck.live.nearby) { heard in
            Fact(heard.name(among: flock, besides: duck.id) + (heard.singing ? ", singing" : ""), heard.nearness.titled + (heard.rssi.map { " · −\(abs(Int(near: $0))) dBm" } ?? ""))
        }
        Text("Heard over Bluetooth. Walls and bodies weaken it, so this is a guess.").font(.caption).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
    }
}

/// The gamepad that is paired with the robot itself, live.
struct PadRows: View {
    @Environment(Flock.self) private var flock
    var duck: Duck
    private static let faces = ["BTN_SOUTH": "A", "BTN_EAST": "B", "BTN_NORTH": "X", "BTN_WEST": "Y", "BTN_TL": "LB", "BTN_TR": "RB", "BTN_SELECT": "Select", "BTN_START": "Start", "BTN_MODE": "Home"]
    private func called(_ key: String) -> String { Self.faces[key] ?? key.replacingOccurrences(of: "BTN_", with: "").titled }
    var body: some View {
        let pad = duck.live.pad, seen = pad?.seen
        Group {
            if let trouble = pad?.trouble { Label(trouble, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
            else if let seen, !seen.isNull {
                let held = seen["held"].array?.compactMap(\.string) ?? [], axes = (seen["axes"].object ?? [:]).sorted { $0.key < $1.key }
                if let name = seen["name"].string, !name.isEmpty { Fact("Gamepad", name) }
                Fact("Pressed", held.isEmpty ? "Nothing" : held.map(called).joined(separator: " + "))
                if let last = seen["last"].string, !last.isEmpty { Fact("Last button", called(last)) }
                if !axes.isEmpty { Fact("Sticks and triggers", axes.map { "\($0.key.replacingOccurrences(of: "ABS_", with: "")) \(Diagnostic.words($0.value))" }.joined(separator: "  ")) }
                if let lost = seen["dropped"].int, lost > 0 { Fact("Lost reports", "\(lost)", warn: true) }
            } else { Text("Press a button on the gamepad to see it here.").font(.subheadline).foregroundStyle(Theme.sub) }
            if let motion = pad?.imu?.seen?.object, !motion.isEmpty { ForEach(motion.sorted { $0.key < $1.key }, id: \.key) { Fact("Motion: " + Diagnostic.name($0.key).lowercased(), Diagnostic.words($0.value)) } }
        }
        .onAppear { flock.watch("telemetry pad", .pad) }
        .onDisappear { flock.watch("telemetry pad", nil) }
    }
}

enum Diagnostic {
    static let groups = [("hearing", "Hearing"), ("odom", "Steps counted"), ("frames", "Where the sensors point"), ("camera", "Camera"), ("detectors", "Recognition"),
                         ("soccer", "Ball"), ("laser", "Laser dot"), ("follow", "Following"), ("theremin", "Theremin"), ("chorale", "Choir")]
    static func name(_ key: String) -> String { ["gyro": "Turning", "accel": "Acceleration", "quat": "Attitude", "t_ns": "Clock"][key] ?? key.titled }
    static func words(_ v: JSON) -> String {
        switch v {
        case .number(let n): (n == n.rounded() && abs(n) < 1e15 ? String(Int64(n)) : String(format: "%.3f", n)).replacingOccurrences(of: "-", with: "−")
        case .array(let a): a.map(words).joined(separator: "  ")
        case .object(let o): o.sorted { $0.key < $1.key }.map { "\(name($0.key)) \(words($0.value))" }.joined(separator: "\n")
        default: v.text
        }
    }
}

struct DiagnosticRows: View {
    @Environment(Flock.self) private var flock
    var duck: Duck
    var body: some View {
        let data = duck.live.diagnostics
        Group {
            if let data {
                if let age = data["frame_age_ms"].int { Fact("Newest camera picture", "\(age) ms old") }
                if let height = data["model"]["trunk_height_m"].double { Fact("Body height", MapLength.words(height)) }
                ForEach(Diagnostic.groups.filter { !(data[$0.0].object?.isEmpty ?? true) }, id: \.0) { key, title in
                    group(title) { ForEach((data[key].object ?? [:]).sorted { $0.key < $1.key }, id: \.key) { Fact(Diagnostic.name($0.key), Diagnostic.words($0.value)) } }
                }
                if let guards = data["impact_guard"].array {
                    let names = data["model"]["joint_names"].array ?? []
                    group("Protection against knocks") {
                        ForEach(guards.indices, id: \.self) { i in
                            let state = guards[i].int
                            Fact(names.indices.contains(i) ? (names[i].string ?? "").titled : "Joint \(i + 1)", state.map { ["Armed", "Braking", "Holding softly"].indices.contains($0) ? ["Armed", "Braking", "Holding softly"][$0] : "\($0)" } ?? "—", warn: (state ?? 0) > 0)
                        }
                    }
                }
                Text("The full report with service logs is under Care.").font(.caption).foregroundStyle(Theme.sub)
            } else { HStack(spacing: 10) { ProgressView(); Text("Asking the robot").font(.subheadline).foregroundStyle(Theme.sub) } }
        }
        .onAppear { flock.watch("telemetry diagnostics", .diagnostics) }
        .onDisappear { flock.watch("telemetry diagnostics", nil) }
    }
    private func group(_ title: String, @ViewBuilder _ rows: @escaping () -> some View) -> some View {
        DisclosureGroup { VStack(alignment: .leading, spacing: 10) { rows() }.padding(.vertical, 8) } label: { Text(title).font(.subheadline.weight(.medium)).foregroundStyle(Theme.ink) }.tint(Theme.sub)
    }
}
