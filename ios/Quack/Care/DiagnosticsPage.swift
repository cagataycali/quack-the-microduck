import QuackKit
import SwiftUI

/// What the sensors say now, for people who look closely.
struct DiagnosticsPage: View {
    let care: Care
    @State private var head = false
    var body: some View {
        CarePage(topic: .diagnostics) {
            LiveValues(care: care)
            Section {
                Toggle("Read the head's motion sensor", isOn: $head).tint(Theme.green)
                if head { HeadValues(care: care) }
            } footer: { Text("Opens a second connection to the robot. The values use the sensor's own tilted axes, and some boards have it switched off.") }
            JobNote(care: care, topic: .diagnostics)
            VideoSending(care: care)
            Reading(care: care, call: "hello") { json in Section("Connection") { ForEach(CareFact.all(json)) { FactRow($0) } } }
        }
        .onAppear { care.desk.flock.watch("care diagnostics", .diagnostics) }
        .onDisappear { care.desk.flock.watch("care diagnostics", nil); care.desk.flock.watch("care head", nil) }
        .onChange(of: head) { _, on in care.desk.flock.watch("care head", on ? .imu : nil) }
    }
}

private struct HeadValues: View {
    let care: Care
    var body: some View {
        let imu = care.duck.live.imu
        if let info = imu?.info { ForEach(CareFact.all(info)) { FactRow($0) } }
        if let seen = imu?.seen { ForEach(CareFact.all(seen)) { FactRow($0) } } else { Text(imu?.trouble ?? "Waiting for the head…").foregroundStyle(Theme.sub) }
    }
}

private struct LiveValues: View {
    let care: Care
    private let groups = [("imu", "Balance sensor"), ("odom", "Steps since it started"), ("frames", "Where its sensors sit"), ("camera", "Camera"), ("detectors", "Recognition timing"),
                          ("soccer", "Ball"), ("laser", "Laser dot"), ("follow", "Following"), ("theremin", "Theremin"), ("chorale", "Choir")]
    var body: some View {
        let duck = care.duck
        if let d = duck.live.diagnostics {
            Section {
                if let ms = d["sample_time_ms"].double { FactRow("Robot clock", Date(timeIntervalSince1970: ms / 1000).formatted(date: .abbreviated, time: .standard)) }
                FactRow("Picture age", d["frame_age_ms"].double.map { CareWords.number($0, "ms") })
                if d["hearing"].object != nil {
                    FactRow("Sharp sounds", CareWords.plain(d["hearing"]["noises"]))
                    FactRow("Voices", CareWords.plain(d["hearing"]["voices"]))
                }
                ForEach(groups, id: \.0) { key, title in MoreFacts(title: title, facts: CareFact.all(d[key])) }
                if let guards = d["impact_guard"].array { MoreFacts(title: "Joint protection", facts: guarded(guards, d["model"]["joint_names"])) }
                if d["skeleton"].array != nil || d["model"]["trunk_height_m"].double != nil { MoreFacts(title: "Measured pose", facts: pose(d)) }
            } header: { Text("Now") } footer: { if d["hearing"].object != nil { Text("Voices can include the duck's own sounds.") } }
        } else {
            Section { Text(duck.live.online ? "Waiting for the sensors…" : "Its sensors cannot be read while it is offline.").foregroundStyle(Theme.sub) }
        }
    }
    private func guarded(_ states: [JSON], _ names: JSON) -> [CareFact] {
        states.enumerated().map { i, state in
            let words = ["Armed", "Braking", "Holding softly"], at = state.int ?? -1
            return CareFact(CareWords.spoken(names[i].string ?? "Joint \(i + 1)"), words.indices.contains(at) ? words[at] : "—")
        }
    }
    private func pose(_ d: JSON) -> [CareFact] {
        let links = d["model"]["skeleton"].array ?? []
        return CareFact.list([("Trunk height", d["model"]["trunk_height_m"].double.map { CareWords.number($0, "m") }),
                              ("Depth field of view", d["model"]["tof_fov_deg"].isNull ? nil : CareWords.plain(d["model"]["tof_fov_deg"]) + "°")])
            + (d["skeleton"].array ?? []).enumerated().map { i, p in
                let link = i < links.count ? links[i] : .null, parent = link["parent"].int.flatMap { links.indices.contains($0) ? links[$0]["name"].string : nil }
                return CareFact((link["name"].string.map(CareWords.spoken) ?? "Part \(i + 1)") + (parent.map { " from " + CareWords.spoken($0).lowercased() } ?? ""), CareWords.plain(p))
            }
    }
}

/// Sends camera frames to a computer the owner named on the dashboard. It goes on until somebody stops it.
private struct VideoSending: View {
    let care: Care
    @State private var jpeg = false
    @State private var fps = 5.0
    @State private var longest = 640.0
    @State private var quality = 70.0
    @State private var sure: Sure?
    var body: some View {
        Reading(care: care, call: "media.stream", every: 5) { json in
            let sends = json["streaming"].bool == true, receiver = care.links?.receiver ?? ""
            Section {
                if sends {
                    Label("It sends its camera now", systemImage: "dot.radiowaves.left.and.right").foregroundStyle(Theme.amberText)
                    MoreFacts(title: "Details", facts: CareFact.all(json))
                    Button("Stop sending", role: .destructive) { care.run("Stopping", on: .diagnostics) { _ = try await care.ask("media.stream", ["action": "stop"]); _ = try? await care.ask("media.stream"); return "It sends no video" } }
                } else if receiver.isEmpty { Text("No receiver is set up on the dashboard's computer.").foregroundStyle(Theme.sub) }
                else {
                    FactRow("To", receiver)
                    DisclosureGroup("Picture") {
                        Picker("Encoding", selection: $jpeg) { Text("H.264").tag(false); Text("JPEG").tag(true) }
                        Stepper("\(Int(fps)) frames per second", value: $fps, in: 1...30)
                        Stepper("Longest side \(Int(longest)) px", value: $longest, in: 64...1920, step: 64)
                        Stepper("Quality \(Int(quality))", value: $quality, in: 5...100, step: 5)
                    }
                    Button("Send video…") {
                        sure = Sure(symbol: "video.fill", title: "Send live video?", text: "\(receiver) gets what the duck sees until you stop it here, also when Quack is closed. The robot may also send its Hugging Face access token. Go on only if you trust this receiver.", button: "Send video") {
                            care.run("Starting", on: .diagnostics) {
                                _ = try await care.ask("media.stream", ["action": "start", "encoding": jpeg ? "jpeg" : "h264", "fps": .number(fps), "quality": .number(quality), "longest": .number(longest)])
                                _ = try? await care.ask("media.stream")
                                return "It sends its camera"
                            }
                        }
                    }
                }
            } header: { Text("Sending video") }
            .disabled(care.isBusy(.diagnostics))
        }
        .sure($sure)
    }
}
