// SPDX-License-Identifier: GPL-3.0-or-later
import XCTest

final class NavigationTests: XCTestCase {
    @MainActor
    func testSharedShellWithDemoRadio() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        // Validate the normal entry point on a clean simulator before requesting mock data.
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 45))
        let welcome = NSPredicate(format: "label CONTAINS[c] %@", "Get started")
        XCTAssertTrue(app.descendants(matching: .any).matching(welcome).firstMatch.waitForExistence(timeout: 30))
        let title = NSPredicate(format: "label ==[c] %@", "MANTIS")
        XCTAssertTrue(app.descendants(matching: .any).matching(title).firstMatch.waitForExistence(timeout: 10))
        capture("MANTIS-Welcome", app)
        finishOnboardingAndConnect(app)
        app.terminate()

        app.launchArguments += ["-MANTISDemo"]
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 45))

        // Use the app's Compose accessibility tree. These are radio data, not static navigation labels.
        let peers = NSPredicate(
            format: "label CONTAINS[c] %@ OR label CONTAINS[c] %@ OR label CONTAINS[c] %@",
            "Ridge Top", "Trailhead", "Summit Solar"
        )
        let nodes = app.descendants(matching: .any).matching(peers).firstMatch
        XCTAssertTrue(nodes.waitForExistence(timeout: 60), "No nodes from the simulated radio")
        capture("MANTIS-Nodes", app)

        tap("Messages", in: app)
        let conversation = NSPredicate(
            format: "label CONTAINS[c] %@ OR label CONTAINS[c] %@ OR label CONTAINS[c] %@",
            "Kayak Dan", "Can you see me on the map yet?", "Lunch at the lookout"
        )
        XCTAssertTrue(app.descendants(matching: .any).matching(conversation).firstMatch.waitForExistence(timeout: 30))
        capture("MANTIS-Messages", app)

        tap("Mesh Map", in: app)
        // Require a control supplied by the MapLibre view, beyond the permanent bottom tab.
        let mapTools = NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "Map Filter", "Site Planner")
        XCTAssertTrue(app.descendants(matching: .any).matching(mapTools).firstMatch.waitForExistence(timeout: 30))
        // The toolbar appears before MapLibre frames the mesh and loads its first tiles.
        // Check that the map stays open while it renders, even if the tile host is offline.
        XCTAssertFalse(app.wait(for: .notRunning, timeout: 8), "MANTIS exited while drawing the map")
        XCTAssertEqual(app.state, .runningForeground)
        capture("MANTIS-Map", app)

        tap("Settings", in: app)
        let search = NSPredicate(format: "label CONTAINS[c] %@ OR placeholderValue == %@", "Search settings", "Search settings")
        XCTAssertTrue(app.descendants(matching: .any).matching(search).firstMatch.waitForExistence(timeout: 20))
        capture("MANTIS-Settings", app)

        tap("Nodes", in: app)
        XCTAssertTrue(nodes.waitForExistence(timeout: 20))
        XCTAssertEqual(app.state, .runningForeground)

        tap("Settings", in: app)
        XCTAssertTrue(app.descendants(matching: .any).matching(search).firstMatch.waitForExistence(timeout: 20))
        let about = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "About")).firstMatch
        // The Info section is below the radio settings. Scroll the real settings list to reach it.
        for _ in 0..<8 {
            if about.exists && about.isHittable { break }
            app.swipeUp()
        }
        // A Compose list can still be coasting after XCTest reports the button as hittable.
        XCTAssertTrue(waitForStationaryRow(about), "Cannot reach a stationary Settings → About button")
        about.tap()
        let expansion = NSPredicate(format: "label CONTAINS %@", "Meshtastic Android Now Tolerates iOS, Somehow")
        let found = app.descendants(matching: .any).matching(expansion).firstMatch.waitForExistence(timeout: 20)
        // Retain the screen we actually reached if the accessibility assertion fails.
        if app.state == .runningForeground { capture("MANTIS-About", app) }
        XCTAssertTrue(found, "Missing the MANTIS expansion after opening Settings → About")

        checkMessageKeyboard(app)

        // Return to the simulated radio without depending on the previous conversation's back stack.
        app.terminate()
        app.launch()
        XCTAssertTrue(nodes.waitForExistence(timeout: 45))
        checkSettingsKeyboard(app)

        app.terminate()
        app.launch()
        XCTAssertTrue(nodes.waitForExistence(timeout: 45))
        checkDirectMessages(app)
    }

    @MainActor
    private func checkUndoAlert(_ app: XCUIApplication, channel: XCUIElement) {
        let undo = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Undo")).firstMatch
        // Swiping right mutes a conversation. Only a newly muted conversation offers Undo.
        channel.swipeRight()
        XCTAssertTrue(undo.waitForExistence(timeout: 8), "Missing Undo after muting the demo channel")
        undo.tap()
        XCTAssertTrue(undo.waitForNonExistence(timeout: 3), "Undo left the alert visible")

        XCTAssertTrue(waitForStationaryRow(channel))
        channel.swipeRight()
        XCTAssertTrue(undo.waitForExistence(timeout: 8), "Undo did not restore the demo channel")
        // Tap the body, away from the trailing action. A long snackbar would outlast this deadline.
        let action = undo.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        action.withOffset(CGVector(dx: -120, dy: 0)).tap()
        XCTAssertTrue(undo.waitForNonExistence(timeout: 3), "Tapping the alert body did not dismiss it")
    }

    @MainActor
    private func checkMessageKeyboard(_ app: XCUIApplication) {
        tap("Messages", in: app)
        let elements = app.descendants(matching: .any)
        let channel = elements.matching(NSPredicate(format: "label CONTAINS %@", "Lunch at the lookout")).firstMatch
        XCTAssertTrue(channel.waitForExistence(timeout: 15))
        XCTAssertTrue(waitForStationaryRow(channel))
        checkUndoAlert(app, channel: channel)
        XCTAssertTrue(waitForStationaryRow(channel))
        channel.tap()

        let keyboard = app.keyboards.firstMatch
        let send = elements.matching(NSPredicate(format: "label == %@", "Send")).firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 15), "Missing the demo conversation composer")
        let back = elements.matching(NSPredicate(format: "label == %@", "Navigate Back")).firstMatch
        XCTAssertTrue(waitForStationaryRow(back))
        let toolbarY = back.frame.midY
        // The edit area is immediately left of the trailing Send icon, even when the placeholder disappears.
        @MainActor
        func focusDraft() {
            let field = send.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            field.withOffset(CGVector(dx: -100, dy: 0)).tap()
            XCTAssertTrue(keyboard.waitForExistence(timeout: 8))
        }
        let bold = elements.matching(NSPredicate(format: "label == %@", "Bold")).firstMatch
        @MainActor
        func checkShortDraft(_ count: Int) {
            XCTAssertTrue(waitForStationaryRow(send, requireHittable: false))
            XCTAssertTrue(keyboard.exists)
            XCTAssertTrue(back.isHittable)
            XCTAssertEqual(back.frame.midY, toolbarY, accuracy: 2, "The keyboard pushed the toolbar away")
            XCTAssertFalse(bold.exists, "Formatting appeared before the third character")
            // Send is centered in the 56-point, single-line Material field. Check the bottom border,
            // not just the caret, which can still be visible when iOS covers the lower part of the field.
            XCTAssertLessThanOrEqual(send.frame.midY + 28, keyboard.frame.minY + 1,
                                     "The keyboard covers the composer at \(count) characters")
        }
        focusDraft()
        checkShortDraft(0)
        capture("MANTIS-EmptyDraft", app)
        app.typeText("M")
        checkShortDraft(1)
        app.typeText("a")
        checkShortDraft(2)
        app.typeText("n")
        XCTAssertTrue(bold.waitForExistence(timeout: 8))
        XCTAssertTrue(waitForStationaryRow(send))
        XCTAssertLessThanOrEqual(bold.frame.maxY, keyboard.frame.minY + 1, "Formatting is behind the keyboard")
        XCTAssertTrue(back.isHittable)
        XCTAssertEqual(back.frame.midY, toolbarY, accuracy: 2)
        capture("MANTIS-FormattedDraft", app)
        app.typeText("tis")
        focusDraft()
        XCTAssertTrue(bold.exists, "A tap inside the draft cleared focus")

        // Incoming demo bubbles leave a gutter on the right. Tap the list without opening a message.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.31)).tap()
        XCTAssertTrue(bold.waitForNonExistence(timeout: 6), "The draft kept focus")
        XCTAssertTrue(keyboard.waitForNonExistence(timeout: 6), "The chat keyboard stayed open")
        XCTAssertTrue(waitForStationaryRow(send))
        focusDraft()
        XCTAssertTrue(bold.waitForExistence(timeout: 6), "The draft was lost on dismissal")
        XCTAssertTrue(waitForStationaryRow(send))
        send.tap()
        let sent = NSPredicate(format: "label CONTAINS[c] %@ AND label CONTAINS[c] %@", "Message from", "Mantis")
        XCTAssertTrue(elements.matching(sent).firstMatch.waitForExistence(timeout: 10), "The demo send was lost")
    }

    @MainActor
    private func checkDirectMessages(_ app: XCUIApplication) {
        tap("Messages", in: app)
        let elements = app.descendants(matching: .any)
        let peer = elements.matching(NSPredicate(
            format: "label CONTAINS[c] %@ OR label CONTAINS[c] %@", "Can you see me on the map", "Kayak Dan"
        )).firstMatch
        XCTAssertTrue(peer.waitForExistence(timeout: 20), "Missing the demo direct conversation")
        XCTAssertTrue(waitForStationaryRow(peer))
        peer.tap()

        let send = elements.matching(NSPredicate(format: "label == %@", "Send")).firstMatch
        let back = elements.matching(NSPredicate(format: "label == %@", "Navigate Back")).firstMatch
        let bold = elements.matching(NSPredicate(format: "label == %@", "Bold")).firstMatch
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 15))
        XCTAssertTrue(waitForStationaryRow(back))
        let toolbarY = back.frame.midY
        let messages = ["River", "Forest"]
        @MainActor
        func bubble(_ text: String) -> XCUIElement {
            let label = NSPredicate(format: "label CONTAINS[c] %@ AND label CONTAINS[c] %@", "Message from", text)
            return elements.matching(label).firstMatch
        }
        for text in messages {
            XCTAssertTrue(waitForStationaryRow(send, requireHittable: false))
            if !keyboard.exists {
                let field = send.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                field.withOffset(CGVector(dx: -100, dy: 0)).tap()
            }
            XCTAssertTrue(keyboard.waitForExistence(timeout: 8))
            app.typeText(text)
            XCTAssertTrue(bold.waitForExistence(timeout: 8))
            XCTAssertTrue(waitForStationaryRow(send))
            XCTAssertTrue(back.isHittable)
            XCTAssertEqual(back.frame.midY, toolbarY, accuracy: 2, "Typing a DM moved the top bar")
            XCTAssertLessThanOrEqual(bold.frame.maxY, keyboard.frame.minY + 1)
            send.tap()
            XCTAssertTrue(bold.waitForNonExistence(timeout: 8), "A queued DM did not clear the field")
            XCTAssertTrue(bubble(text).waitForExistence(timeout: 10), "Missing DM: \(text)")
        }
        // Check both after the second save and list refresh, while still in the same conversation.
        for text in messages {
            XCTAssertTrue(waitForStationaryRow(bubble(text)), "Lost DM: \(text)")
        }
        XCTAssertNotEqual(bubble(messages[0]).frame, bubble(messages[1]).frame, "Expected two separate DM bubbles")
        capture("MANTIS-DirectMessages", app)
    }

    @MainActor
    private func checkSettingsKeyboard(_ app: XCUIApplication) {
        tap("Settings", in: app)
        let elements = app.descendants(matching: .any)
        let search = elements.matching(NSPredicate(
            format: "label CONTAINS[c] %@ OR placeholderValue == %@", "Search settings", "Search settings"
        )).firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 15))
        XCTAssertTrue(waitForStationaryRow(search))
        search.tap()
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 8))
        app.typeText("xyzxyzxyz")
        let empty = elements.matching(NSPredicate(format: "label == %@", "No settings match that")).firstMatch
        XCTAssertTrue(empty.waitForExistence(timeout: 10))
        empty.tap()
        XCTAssertTrue(keyboard.waitForNonExistence(timeout: 6), "The expanded search keyboard stayed open")
        XCTAssertTrue(empty.exists, "Tapping the results dismissed search or cleared the query")
        let back = elements.matching(NSPredicate(format: "label == %@", "Navigate Back")).firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 8))
        back.tap()

        let user = elements.matching(NSPredicate(format: "label == %@", "User")).firstMatch
        XCTAssertTrue(user.waitForExistence(timeout: 12))
        XCTAssertTrue(waitForStationaryRow(user))
        user.tap()
        // Compose exposes a populated field's text as its value. The label can be a separate child.
        let field = "identifier == %@ OR value == %@ OR label == %@"
        let name = elements.matching(NSPredicate(format: field, "user_long_name", "Base Camp", "Long Name")).firstMatch
        let shortName = elements.matching(NSPredicate(format: field, "user_short_name", "BASE", "Short Name")).firstMatch
        XCTAssertTrue(name.waitForExistence(timeout: 12))
        XCTAssertTrue(waitForStationaryRow(name))
        name.tap()
        XCTAssertTrue(keyboard.waitForExistence(timeout: 8))
        XCTAssertTrue(waitForStationaryRow(shortName))
        shortName.tap()
        // The demo's short name is BASE. This counter is visible only in the focused field.
        let counter = elements.matching(NSPredicate(format: "label == %@", "4/4")).firstMatch
        XCTAssertTrue(counter.waitForExistence(timeout: 6), "Focus did not move to Short Name")
        XCTAssertTrue(keyboard.exists)
        let heading = elements.matching(NSPredicate(format: "label == %@", "User Config")).firstMatch
        XCTAssertTrue(heading.waitForExistence(timeout: 8))
        heading.tap()
        XCTAssertTrue(counter.waitForNonExistence(timeout: 6), "The name field kept focus")
        XCTAssertTrue(keyboard.waitForNonExistence(timeout: 6), "The settings keyboard stayed open")
    }

    @MainActor
    private func waitForStationaryRow(_ row: XCUIElement, requireHittable: Bool = true) -> Bool {
        var previous: CGRect?
        var stableSamples = 0
        for _ in 0..<12 {
            if row.exists && (!requireHittable || row.isHittable) {
                let current = row.frame.integral
                stableSamples = !current.isEmpty && current == previous ? stableSamples + 1 : 0
                if stableSamples >= 2 { return true }
                previous = current
            } else {
                previous = nil
                stableSamples = 0
            }
            RunLoop.current.run(until: Date(timeIntervalSinceNow: 0.3))
        }
        return false
    }

    @MainActor
    private func finishOnboardingAndConnect(_ app: XCUIApplication) {
        // A fresh install opens Connect. Starting with the showcase bypasses this first-run route.
        let elements = app.descendants(matching: .any)
        let start = elements.matching(NSPredicate(format: "label CONTAINS[c] %@", "Get started")).firstMatch
        start.tap()
        let skip = elements.matching(NSPredicate(format: "label ==[c] %@", "Skip")).firstMatch
        let connection = elements.matching(NSPredicate(format: "label == %@", "Connection")).firstMatch
        // Bluetooth, location and notification permissions are optional. Skip any pages the device offers.
        for _ in 0..<4 {
            if connection.waitForExistence(timeout: 2) { break }
            guard skip.waitForExistence(timeout: 5) else { break }
            skip.tap()
        }
        XCTAssertTrue(connection.waitForExistence(timeout: 30), "Onboarding did not reach Connect")
        XCTAssertFalse(elements.matching(NSPredicate(format: "label == %@", "USB")).firstMatch.exists)
        capture("MANTIS-Connect", app)

        // Debug exposes the same demo row that the five-tap Version gesture unlocks in Release.
        let demo = elements.matching(NSPredicate(format: "label CONTAINS[c] %@", "Demo Mode"))
        // The demo row is the last device, below a section heading with the same title.
        for _ in 0..<4 {
            app.swipeUp()
            let visible = demo.allElementsBoundByIndex.filter { $0.isHittable }
            if visible.count >= 2 { break }
        }
        guard let row = demo.allElementsBoundByIndex.filter({ $0.isHittable }).max(by: { $0.frame.midY < $1.frame.midY })
        else { return XCTFail("Demo Mode is missing from Connect") }
        row.tap()
        tap("Nodes", in: app)
        let peer = NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "Riverside Base", "Trail Runner")
        XCTAssertTrue(elements.matching(peer).firstMatch.waitForExistence(timeout: 45), "Demo Mode produced no peers")
        capture("MANTIS-Demo", app)
    }

    @MainActor
    private func tap(_ label: String, in app: XCUIApplication) {
        let navLabel = NSPredicate(format: "label BEGINSWITH[c] %@", label)
        let matches = app.descendants(matching: .any).matching(navLabel)
        XCTAssertTrue(matches.firstMatch.waitForExistence(timeout: 15), "Missing navigation item " + label)
        // A tab can have an unread count and the same name as a header. Pick the bottom bar.
        let tab = matches.allElementsBoundByIndex.filter { $0.isHittable }.max { $0.frame.midY < $1.frame.midY }
        guard let tab else { return XCTFail("Cannot tap " + label) }
        tab.tap()
    }

    @MainActor
    private func capture(_ name: String, _ app: XCUIApplication) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
