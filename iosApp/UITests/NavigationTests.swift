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

        tap("Settings", in: app)
        let search = NSPredicate(format: "label CONTAINS[c] %@ OR placeholderValue == %@", "Search settings", "Search settings")
        XCTAssertTrue(app.descendants(matching: .any).matching(search).firstMatch.waitForExistence(timeout: 20))
        capture("MANTIS-Settings", app)

        tap("Nodes", in: app)
        XCTAssertTrue(nodes.waitForExistence(timeout: 20))
        XCTAssertEqual(app.state, .runningForeground)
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
