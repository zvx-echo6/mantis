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
    }

    @MainActor
    private func waitForStationaryRow(_ row: XCUIElement) -> Bool {
        var previous: CGRect?
        var stableSamples = 0
        for _ in 0..<12 {
            if row.exists && row.isHittable {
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
