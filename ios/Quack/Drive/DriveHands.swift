import GameController
import QuackKit
import SwiftUI

/// Everything besides the touch sticks that can move the duck, read thirty times a second while the Drive screen is open:
/// a gamepad (sticks walk and turn, B or circle stops) and a keyboard (W A S D, Q E and the arrows, Space stops).
/// It also watches the screen itself: driving ends when something covers it.
@MainActor final class DriveHands {
    private let deck: DriveDeck
    private var link: CADisplayLink?
    private var pad = GamepadGate(), keys = GamepadGate()
    private var stopButton = GamepadPress(), stopKey = GamepadPress()
    private let stick = GamepadStick()
    private var wasLooking = false
    init(_ deck: DriveDeck) { self.deck = deck }

    private static let codes: [(GCKeyCode, GamepadKey)] = [
        (.keyW, .forward), (.upArrow, .forward), (.keyS, .back), (.downArrow, .back), (.keyA, .stepLeft), (.keyD, .stepRight),
        (.keyQ, .turnLeft), (.leftArrow, .turnLeft), (.keyE, .turnRight), (.rightArrow, .turnRight),
    ]
    func start() {
        guard link == nil else { return }
        pad = GamepadGate(); keys = GamepadGate()
        link = CADisplayLink(target: Beat { [weak self] in self?.read() }, selector: #selector(Beat.tick))
        link?.preferredFrameRateRange = .init(minimum: 20, maximum: 60, preferred: 30)
        link?.add(to: .main, forMode: .common)
    }
    func stop() {
        link?.invalidate(); link = nil
        AppModel.shared.drive?.release()
        deck.look(.zero)
    }

    private func read() {
        guard let drive = AppModel.shared.drive else { return }
        let front = UIApplication.shared.applicationState == .active, open = front && !isCovered
        if !open, drive.active { drive.release() }
        let gamepad = (GCController.current?.extendedGamepad ?? GCController.controllers().lazy.compactMap(\.extendedGamepad).first)
        let keyboard = GCKeyboard.coalesced?.keyboardInput
        if deck.hasGamepad != (gamepad != nil) { deck.hasGamepad = gamepad != nil }
        if stopButton(gamepad?.buttonB.isPressed == true), front { AppModel.shared.stopAll() }

        // The gamepad.
        let left = gamepad?.leftThumbstick, right = gamepad?.rightThumbstick
        let walk = stick.shape(right: Double(left?.xAxis.value ?? 0), up: Double(left?.yAxis.value ?? 0))
        let turn = deck.looking ? 0 : stick.shape(Double(right?.xAxis.value ?? 0))
        drive.set(pad.pass(.init(x: walk.up, y: -walk.right, turn: -turn), enabled: open && gamepad != nil), from: "gamepad")
        if deck.looking, open, let right {
            let look = stick.shape(right: Double(right.xAxis.value), up: Double(right.yAxis.value))
            if look != (0, 0) { deck.look(CGPoint(x: look.right, y: look.up)); wasLooking = true } else if wasLooking { deck.look(.zero); wasLooking = false }
        } else if wasLooking { deck.look(.zero); wasLooking = false }

        // The keyboard. Asking for the text cursor costs a little, so only while a key is down.
        let held = Set(Self.codes.filter { keyboard?.button(forKeyCode: $0.0)?.isPressed == true }.map(\.1))
        let space = keyboard?.button(forKeyCode: .spacebar)?.isPressed == true
        let typing = (space || !held.isEmpty) && UIResponder.isTyping
        if stopKey(space), front, !typing { AppModel.shared.stopAll() }
        drive.set(keys.pass(GamepadKey.input(held), enabled: open && hasFocus && !typing), from: "keys")
    }
    /// Beside another window on an iPad this one stays in front without the keyboard, and may never hear that a key was let go.
    private var hasFocus: Bool {
        UIApplication.shared.connectedScenes.contains { ($0 as? UIWindowScene)?.keyWindow?.traitCollection.activeAppearance == .active }
    }
    /// A sheet, an alert or a menu is over the screen.
    private var isCovered: Bool {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
        guard let top = windows.first?.rootViewController?.presentedViewController else { return false }
        return !top.isBeingDismissed
    }
    /// A display link holds its target; this keeps it from holding the hands.
    private final class Beat: NSObject {
        let run: @MainActor () -> Void
        init(_ run: @escaping @MainActor () -> Void) { self.run = run }
        @MainActor @objc func tick() { run() }
    }
}

extension UIResponder {
    private static weak var found: UIResponder?
    @objc private func quackReport() { UIResponder.found = self }
    /// A text field has the cursor.
    @MainActor static var isTyping: Bool {
        found = nil
        UIApplication.shared.sendAction(#selector(quackReport), to: nil, from: nil, for: nil)
        return found is UITextInput
    }
}
