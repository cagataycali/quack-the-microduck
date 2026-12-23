import Foundation

extension CareDesk {
    /// Puts another version of a program on the robot and believes it only when the robot itself says that it runs.
    /// The robot restarts parts of itself while it does this, so its first answer alone proves nothing.
    /// Returns what to tell the person; throws when the change is not confirmed.
    public func change(_ duck: String, _ program: String, _ call: String, version: String? = nil, onlyCheck: Bool = false) async throws -> String {
        // Progress keeps arriving when the page is closed.
        flock.watch("care change", .updates)
        defer { flock.watch("care change", nil) }
        var params: [String: JSON] = ["component": .string(program)]
        if let version { params["version"] = .string(version) }
        if onlyCheck { params["dry_run"] = true }
        let answer: JSON
        do { answer = try await ask(duck, call, .object(params)) }
        catch { await look(duck, program); throw error }
        let installed = await look(duck, program)
        if answer["outcome"].string == "dry_run_passed" { return "\(answer["candidate"].string ?? version ?? "The version") fits this robot. Nothing was changed." }
        let wanted = answer["to"].string ?? answer["version"].string
        let active = installed.releases.first(where: \.active)?.id, runs = installed.program
        guard answer["started"].bool != true, let wanted, wanted == active, wanted == runs?.installed, runs?.healthy != false else {
            throw QuackError.refused((answer["started"].bool == true ? CareWords.away : "The change is not confirmed.") + " In use: \(active ?? "unknown"). Look at the earlier updates below.")
        }
        guard answer["outcome"].string == "already_current" else { return "\(wanted) runs now" }
        let stale = (answer["stale"].array ?? []).compactMap(\.string)
        return "\(wanted) runs already" + (stale.isEmpty ? "" : ". Still to restart: \(stale.joined(separator: ", "))")
    }
    @discardableResult
    private func look(_ duck: String, _ program: String) async -> (releases: [CareRelease], program: CareProgram?) {
        let releases = (try? await ask(duck, "update.listInstalled", ["component": .string(program)])).map(CareRelease.list) ?? []
        let programs = (try? await ask(duck, "update.status")).map(CareProgram.list) ?? []
        _ = try? await ask(duck, "update.log")
        return (releases, programs.first { $0.id == program })
    }
}
