import XCTest

// S4d-58 / C5.3-d — XCUITest proof of the iosApp render + export UI via the DEBUG fixture seam.
//
// Background: S4d-57 proved XCUITest can OPEN the out-of-process PHPicker but cannot address its grid
// photo cells on Xcode-27-beta / iOS-27 (collectionViews empty; scrollViews.images sees only the
// "Limited Access" banner). This suite bypasses ONLY that blocked picker-selection step using the
// `-uiTestFixtureImage` launch argument (ContentView, #if DEBUG), which feeds a deterministic in-memory
// PNG through the REAL WatermarkWorkflow → IosWatermarkRenderBridge render path — then asserts the
// watermarked preview + status and exercises Share / Save-to-Photos.
// UI refresh phase 4-Z: these tests drive the phone editor shell (tool tabs `editorTool-*`, panels
// `editorPanel-*`, the typing state with Done in the top bar, the template list and sticker library as
// expanded docks). Updated for the new tags without a device run.
final class PickerFlowUITests: XCTestCase {

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    private func attach(_ app: XCUIApplication, _ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    /// Fresh app process with fixture image; terminates any prior instance first for isolation.
    private func launchFixtureApp() -> XCUIApplication {
        let app = XCUIApplication()
        if app.state == .runningForeground || app.state == .runningBackground {
            app.terminate()
        }
        app.launchArguments = ["-uiTestFixtureImage", "1"]
        app.launch()
        return app
    }

    private func element(_ id: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[id].firstMatch
    }

    /// Select a tool tab of the phone dock and return its rest panel (`editorPanel-<tool>`).
    /// The dock composes one panel at a time, as a user sees it. Font and Color exist only in text
    /// mode (sticker mode hides them, ADR-0043-D5), and the watermark mode persists across launches,
    /// so opening either first puts Content back in text mode.
    @discardableResult
    private func openTool(_ tool: String, in app: XCUIApplication) -> XCUIElement {
        if tool == "font" || tool == "color" {
            ensureTextMode(in: app)
        }
        let tab = element("editorTool-\(tool)", in: app)
        XCTAssertTrue(tab.waitForExistence(timeout: 15), "Missing editor tool tab \(tool).")
        tapIfPossible(tab)
        let panel = element("editorPanel-\(tool)", in: app)
        XCTAssertTrue(panel.waitForExistence(timeout: 10), "Editor panel \(tool) did not compose.")
        return panel
    }

    /// Content → the Text segment (`editorPanel-content-mode-text`), selected. A previous test (or
    /// session) may have left the persisted watermark mode on Sticker.
    private func ensureTextMode(in app: XCUIApplication) {
        openTool("content", in: app)
        let text = element("editorPanel-content-mode-text", in: app)
        XCTAssertTrue(text.waitForExistence(timeout: 10), "Content's Text segment is missing.")
        if !isSelectedWithin(text) {
            tapIfPossible(text)
        }
        waitSelected(text, timeout: 10, "Content's Text segment did not become selected.")
    }

    /// Compose may put `selected` on the tagged node, on the tile / segment inside it, or — because
    /// Compose on iOS flattens a tagged wrapper and its clickable child into sibling accessibility
    /// elements — on a selected sibling that covers exactly the tagged node's frame.
    private func isSelectedWithin(_ element: XCUIElement) -> Bool {
        if element.isSelected { return true }
        if element.descendants(matching: .any).matching(NSPredicate(format: "isSelected == YES")).count > 0 {
            return true
        }
        guard element.exists else { return false }
        let frame = element.frame
        let app = XCUIApplication()
        let selected = app.descendants(matching: .any).matching(NSPredicate(format: "isSelected == YES"))
        for i in 0..<selected.count {
            let other = selected.element(boundBy: i).frame
            if abs(other.minX - frame.minX) <= 1, abs(other.minY - frame.minY) <= 1,
               abs(other.width - frame.width) <= 1, abs(other.height - frame.height) <= 1 {
                return true
            }
        }
        return false
    }

    private func waitSelected(_ element: XCUIElement, timeout: TimeInterval, _ message: String) {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && isSelectedWithin(element) { return }
            Thread.sleep(forTimeInterval: 0.3)
        }
        XCTAssertTrue(element.exists && isSelectedWithin(element), message)
    }

    /// The slider control of a tagged slider row. Compose on iOS exposes the tagged row and the
    /// control's node as siblings (not parent and child), and on iOS 27 the control (EwmSlider's track
    /// box: name, state description, progress range) arrives as an `Other` element with a label and a
    /// value ("Size", "14") rather than a `Slider`. So: a slider inside the row if there is one, else
    /// the labelled element with a value whose frame lies inside the row's frame.
    private func sliderElement(_ row: XCUIElement) -> XCUIElement? {
        let inner = row.descendants(matching: .slider).firstMatch
        if inner.exists { return inner }
        guard row.exists else { return nil }
        let rowFrame = row.frame.insetBy(dx: -1, dy: -1)
        let app = XCUIApplication()
        let sliders = app.sliders
        for i in 0..<sliders.count {
            let slider = sliders.element(boundBy: i)
            if rowFrame.contains(slider.frame) { return slider }
        }
        let valued = app.descendants(matching: .any).matching(NSPredicate(format: "label != '' AND value != nil"))
        for i in 0..<valued.count {
            let candidate = valued.element(boundBy: i)
            guard let value = candidate.value as? String, !value.isEmpty else { continue }
            let frame = candidate.frame
            if rowFrame.contains(frame), frame.width < rowFrame.width - 8 { return candidate }
        }
        return nil
    }

    /// What a panel slider reads (its state description, e.g. "14", "60%", "315°"): the value of the
    /// row's slider element, else the row's own value or label.
    private func sliderReading(_ row: XCUIElement) -> String {
        if let slider = sliderElement(row), let value = slider.value as? String, !value.isEmpty { return value }
        if let value = row.value as? String, !value.isEmpty { return value }
        return row.label
    }

    private func digits(_ text: String) -> Int? {
        Int(text.filter { $0.isNumber || $0 == "-" })
    }

    /// Tap the slider's track near both ends and return the reading after the second change, proving
    /// a real Compose pointer write each time. The taps go to the slider node itself (the row also
    /// holds the label and value columns); a tap is a release within the touch slop, which the armed
    /// snap (ADR-0043 A10) lands on the tapped value or a key position within 4 dp of it.
    private func moveSlider(_ tag: String, in app: XCUIApplication) -> String {
        let row = element(tag, in: app)
        XCTAssertTrue(row.waitForExistence(timeout: 10), "Slider \(tag) did not appear.")
        let slider = sliderElement(row)
        XCTAssertNotNil(slider,"Slider \(tag) exposes no slider element inside its row.")
        guard let track = slider else { return "" }
        let initial = sliderReading(row)
        XCTAssertNotNil(digits(initial), "Slider \(tag) did not expose a numeric reading: \(initial)")
        let low = track.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5))
        let high = track.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
        high.tap()
        if waitForReadingChange(row, from: initial, timeout: 15) {
            let first = sliderReading(row)
            low.tap()
            XCTAssertTrue(waitForReadingChange(row, from: first, timeout: 15), "Slider \(tag) did not commit the opposite position.")
        } else {
            low.tap()
            XCTAssertTrue(waitForReadingChange(row, from: initial, timeout: 15), "Slider \(tag) did not commit either position.")
            let first = sliderReading(row)
            high.tap()
            XCTAssertTrue(waitForReadingChange(row, from: first, timeout: 15), "Slider \(tag) did not commit the opposite position.")
        }
        let reading = sliderReading(row)
        XCTAssertNotNil(digits(reading), "Slider \(tag) did not expose a numeric reading: \(reading)")
        return reading
    }

    @discardableResult
    private func waitForReadingChange(_ row: XCUIElement, from previous: String, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if sliderReading(row) != previous { return true }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return sliderReading(row) != previous
    }

    /// Relaunch through the app entry and expect the slider in [tool] to read [reading] (persisted).
    private func assertSliderPersists(_ tag: String, tool: String, reading: String, in app: XCUIApplication, shot: String) {
        app.terminate()
        app.launch()
        openTool(tool, in: app)
        let row = element(tag, in: app)
        XCTAssertTrue(row.waitForExistence(timeout: 20), "Slider \(tag) missing after relaunch.")
        let deadline = Date().addingTimeInterval(20)
        while Date() < deadline, sliderReading(row) != reading { Thread.sleep(forTimeInterval: 0.3) }
        XCTAssertEqual(reading, sliderReading(row), "Slider \(tag) did not persist through a relaunch.")
        let preview = element("sharedComposeWatermarkPreview", in: app)
        XCTAssertTrue(preview.waitForExistence(timeout: 15), "Fixture render did not remain visible after \(tag).")
        attach(app, shot)
    }


    /// The real proof: fixture image → shared render → the editor's export Sheet → Photos/Share edges.
    /// C2: the export panel is shared; write/share remain platform (E09/E10).
    func testFixtureRenderPreviewAndExport() {
        let app = XCUIApplication()
        app.launchArguments += ["-uiTestFixtureImage", "1"]
        app.launch()
        attach(app, "01-launched-with-fixture")

        // Render runs on launch via the fixture seam; wait for the real shared CMP preview host.
        let preview = app.descendants(matching: .any)["sharedComposeWatermarkPreview"].firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 30),
                      "Shared CMP watermark preview never appeared — fixture render did not reach the host.")
        attach(app, "02-watermarked-preview")

        // Open the editor's export Sheet (the same shared panel on every platform).
        let saveButton = app.descendants(matching: .any)["sharedComposeSaveButton"].firstMatch
        XCTAssertTrue(saveButton.waitForExistence(timeout: 15),
                      "Editor Save top-bar button (sharedComposeSaveButton) never appeared.")
        saveButton.tap()

        let exportPrimary = app.descendants(matching: .any)["sharedComposeExportPrimary"].firstMatch
        XCTAssertTrue(exportPrimary.waitForExistence(timeout: 10),
                      "Export primary CTA (sharedComposeExportPrimary) never appeared.")
        attach(app, "02b-export-sheet")

        // First primary = Export → platform Save-to-Photos edge (async).
        exportPrimary.tap()

        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for label in ["Allow Access to All Photos", "Allow Full Access", "Allow", "OK", "允许", "好"] {
            let b = springboard.buttons[label].firstMatch
            if b.waitForExistence(timeout: 4) { b.tap(); break }
        }
        // Primary flips to Share (en) / 分享 (zh) after export orchestration marks finished.
        let shareReady = expectation(
            for: NSPredicate(format: "label CONTAINS[c] %@ OR label CONTAINS[c] %@", "Share", "分享"),
            evaluatedWith: exportPrimary,
            handler: nil,
        )
        wait(for: [shareReady], timeout: 20)
        attach(app, "03-after-save")
        let saveFailed = app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'Save failed'")).firstMatch
        XCTAssertFalse(saveFailed.exists, "Save-to-Photos reported 'Save failed': \(saveFailed.label)")

        // Second primary = Share → system share sheet (E09 mechanism).
        // Export completion recomposes the CTA. Resolve the new node instead of tapping the stale
        // pre-export XCUIElement snapshot.
        let sharePrimary = app.descendants(matching: .any)["sharedComposeExportPrimary"].firstMatch
        XCTAssertTrue(sharePrimary.waitForExistence(timeout: 5), "Export primary CTA gone before Share.")
        tapIfPossible(sharePrimary)
        let shareSheet = app.otherElements["ActivityListView"].firstMatch
        let copyAction = app.buttons["Copy"].firstMatch
        let shareSheetAppeared = shareSheet.waitForExistence(timeout: 10) || copyAction.waitForExistence(timeout: 5)
        attach(app, "04-share-sheet")
        XCTAssertTrue(shareSheetAppeared,
                      "System share sheet did not appear after tapping Share (no ActivityListView / Copy action).")
    }

    func testStoreCaptureHooksRequireOptIn() {
        let app = XCUIApplication()
        app.launchArguments = ["-storeCaptureHooks"]
        app.launch()
        XCTAssertTrue(app.buttons["store-seed-editor"].waitForExistence(timeout: 15))
        app.terminate()
        app.launchArguments = []
        app.launch()
        XCTAssertTrue(app.buttons["launchPickImageButton"].waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["store-seed-editor"].exists)
    }

    /// About from Launch: back must return to Launch (not Editor). Version must not be literal "iOS".
    func testAboutFromLaunchBacksToLaunch() {
        let app = XCUIApplication()
        if app.state == .runningForeground || app.state == .runningBackground {
            app.terminate()
        }
        app.launchArguments = []
        app.launch()

        let launch = app.descendants(matching: .any)["sharedComposeLaunchScreen"].firstMatch
        XCTAssertTrue(launch.waitForExistence(timeout: 20), "Launch screen never appeared.")
        XCTAssertFalse(app.buttons["store-seed-editor"].exists,
                       "Store capture hooks must not intercept normal simulator touches.")
        let aboutBtn = app.descendants(matching: .any)["launchAboutButton"].firstMatch
        XCTAssertTrue(aboutBtn.waitForExistence(timeout: 10), "Launch About control missing.")
        aboutBtn.tap()

        // Version row trailing should show product version 3.2.1 (not "iOS").
        let versionLabel = app.staticTexts.matching(NSPredicate(format: "label == %@", "3.2.1")).firstMatch
        XCTAssertTrue(versionLabel.waitForExistence(timeout: 15),
                      "About version 3.2.1 not visible (got wrong/missing version).")
        attach(app, "about-from-launch")

        let back = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@ OR identifier CONTAINS[c] %@", "Back", "back")).firstMatch
        if back.waitForExistence(timeout: 5) {
            back.tap()
        } else {
            // Fallback: top-leading hit.
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.08)).tap()
        }
        XCTAssertTrue(launch.waitForExistence(timeout: 10),
                      "Back from About did not restore Launch (likely wrong Editor route).")
        XCTAssertFalse(app.descendants(matching: .any)["sharedComposeEditorScreen"].firstMatch.exists,
                       "About back incorrectly showed Editor.")
        attach(app, "about-back-to-launch")
    }


    /// Regression: switching the phone dock's tool tabs must not crash (the old tab indicator's measure
    /// path once crashed on iOS when switching back to the first tab).
    func testEditorBottomTabsDoNotCrash() {
        let app = launchFixtureApp()
        let preview = element("sharedComposeWatermarkPreview", in: app)
        XCTAssertTrue(preview.waitForExistence(timeout: 30), "Editor never appeared with fixture.")
        for tool in ["font", "color", "adjust", "tile", "content", "adjust", "content"] {
            openTool(tool, in: app)
            XCTAssertTrue(app.wait(for: .runningForeground, timeout: 2))
        }
        XCTAssertEqual(app.state, .runningForeground, "App crashed after tool switches.")
        XCTAssertTrue(preview.exists, "Preview host gone after tool switches — process likely crashed.")
        attach(app, "tab-switch-ok")
    }

    /// Tile mode is the Tile tool's segmented row; the write goes through WatermarkWorkflow and
    /// survives a relaunch.
    func testSharedComposeTileModeChanges() {
        let app = launchFixtureApp()
        openTool("tile", in: app)
        XCTAssertTrue(element("editorControl-TileMode", in: app).waitForExistence(timeout: 10))
        let repeatMode = element("editorPanel-tile-mode-repeat", in: app)
        XCTAssertTrue(repeatMode.waitForExistence(timeout: 10), "Repeat tile-mode segment was not reachable.")
        tapIfPossible(repeatMode)
        waitSelected(repeatMode, timeout: 15, "Repeat did not become selected.")

        let single = element("editorPanel-tile-mode-single", in: app)
        tapIfPossible(single)
        waitSelected(single, timeout: 15, "Single did not become selected.")

        app.terminate()
        app.launch()
        openTool("tile", in: app)
        waitSelected(element("editorPanel-tile-mode-single", in: app), timeout: 20, "Single did not persist through a relaunch.")
        XCTAssertTrue(element("sharedComposeWatermarkPreview", in: app).waitForExistence(timeout: 15),
                      "Fixture render did not remain visible after tile change.")
        attach(app, "05-shared-compose-tile-single")
    }

    /// Every tool of the phone dock opens its panel with its controls (the old Style carousel split
    /// into Font, Color, Adjust and Tile; ADR-0043-D3).
    func testSharedComposeStyleCatalogNavigation() {
        let app = launchFixtureApp()
        // Text mode: Content's text controls and the Font / Color tabs exist only there.
        ensureTextMode(in: app)
        let controls: [(String, [String])] = [
            ("content", ["editorPanel-content-mode", "watermarkTextContent", "watermarkTextTemplateIcon"]),
            ("font", ["editorFontEntryRow", "editorPaintStyle", "editorPanel-font-weight"]),
            ("color", ["editorPanel-color-picker", "colorSwatch-custom", "editorPanel-color-hex"]),
            ("adjust", ["editorPanel-adjust-size", "editorPanel-adjust-opacity", "editorPanel-adjust-angle"]),
            ("tile", ["editorControl-TileMode", "editorPanel-tile-horizontal", "editorPanel-tile-vertical"]),
        ]
        for (tool, ids) in controls {
            openTool(tool, in: app)
            for id in ids {
                XCTAssertTrue(element(id, in: app).waitForExistence(timeout: 10), "\(tool): \(id) was not composed.")
            }
        }
        XCTAssertTrue(element("sharedComposeWatermarkPreview", in: app).waitForExistence(timeout: 15),
                      "Fixture preview disappeared during tool navigation.")
        attach(app, "06-shared-compose-tool-catalog")
    }

    /// The weights are the Font tool's glyph segments (ADR-0046-D7); Bold persists through a relaunch.
    func testSharedComposeTextTypefaceChanges() {
        let app = launchFixtureApp()
        openTool("font", in: app)
        let bold = element("editorPanel-font-weight-bold", in: app)
        let normal = element("editorPanel-font-weight-normal", in: app)
        XCTAssertTrue(bold.waitForExistence(timeout: 10), "Bold segment was not reachable.")
        tapIfPossible(bold)
        waitSelected(bold, timeout: 15, "Bold did not become selected.")
        tapIfPossible(normal)
        waitSelected(normal, timeout: 15, "Normal did not become selected.")
        tapIfPossible(bold)
        waitSelected(bold, timeout: 15, "Bold did not become selected again.")

        app.terminate()
        app.launch()
        openTool("font", in: app)
        waitSelected(element("editorPanel-font-weight-bold", in: app), timeout: 20, "Bold did not persist through a relaunch.")
        XCTAssertTrue(element("sharedComposeWatermarkPreview", in: app).waitForExistence(timeout: 15),
                      "Fixture render did not remain visible after the weight change.")
        attach(app, "07-shared-compose-typeface-bold")
    }

    /// Size is the Adjust tool's first slider: real track taps, persisted through a relaunch.
    func testSharedComposeTextSizeChanges() {
        let app = launchFixtureApp()
        ensureTextMode(in: app)
        openTool("adjust", in: app)
        let reading = moveSlider("editorPanel-adjust-size", in: app)
        assertSliderPersists("editorPanel-adjust-size", tool: "adjust", reading: reading, in: app, shot: "08-shared-compose-text-size")
    }

    /// The angle is the Adjust tool's ruler slider.
    func testSharedComposeWatermarkDegreeChanges() {
        let app = launchFixtureApp()
        openTool("adjust", in: app)
        let reading = moveSlider("editorPanel-adjust-angle", in: app)
        assertSliderPersists("editorPanel-adjust-angle", tool: "adjust", reading: reading, in: app, shot: "09-shared-compose-rotation")
    }

    /// Testmap `editor-preview-gestures` on iOS: two-finger gestures on the selected watermark go
    /// through the iOS host (its gesture cell raster and config writes) into the editor's state. A
    /// tap selects a Repeat tile, a pinch-out grows it and a twist turns it; the Adjust panel's Size
    /// and Angle must then read the new values. Maestro has no two-finger gesture, hence XCUITest.
    func testPreviewPinchAndTwistChangeWatermarkSizeAndAngle() {
        let app = launchFixtureApp()
        XCTAssertTrue(element("sharedComposeWatermarkPreview", in: app).waitForExistence(timeout: 30),
                      "Editor never appeared with fixture.")
        ensureTextMode(in: app)
        openTool("tile", in: app)
        let repeatMode = element("editorPanel-tile-mode-repeat", in: app)
        XCTAssertTrue(repeatMode.waitForExistence(timeout: 10), "Repeat tile-mode segment was not reachable.")
        if !isSelectedWithin(repeatMode) { tapIfPossible(repeatMode) }
        waitSelected(repeatMode, timeout: 15, "Repeat did not become selected.")
        // A mid-range size leaves room to grow, whatever an earlier run left persisted.
        openTool("adjust", in: app)
        let sizeBefore = number(moveSlider("editorPanel-adjust-size", in: app))
        let angleBefore = number(sliderReading(element("editorPanel-adjust-angle", in: app)))
        XCTAssertNotNil(sizeBefore, "Size did not read as a number.")
        XCTAssertNotNil(angleBefore, "Angle did not read as a number.")

        let target = selectWatermarkTile(in: app)
        XCTAssertNotNil(target, "No tap on the preview selected a watermark tile.")
        guard let target, let sizeBefore, let angleBefore else { return }
        attach(app, "preview-gesture-selected")
        target.pinch(withScale: 2.0, velocity: 1.0)
        Thread.sleep(forTimeInterval: 1.5)  // the size commit lands before the next gesture starts
        target.rotate(CGFloat.pi / 6, withVelocity: CGFloat.pi / 2)
        Thread.sleep(forTimeInterval: 1.5)
        attach(app, "preview-gesture-after")

        openTool("adjust", in: app)
        let sizeRow = element("editorPanel-adjust-size", in: app)
        let angleRow = element("editorPanel-adjust-angle", in: app)
        let deadline = Date().addingTimeInterval(15)
        var sizeAfter = number(sliderReading(sizeRow)) ?? sizeBefore
        var angleAfter = number(sliderReading(angleRow)) ?? angleBefore
        while Date() < deadline, !(sizeAfter > sizeBefore * 1.4 && angleBetween(angleAfter, angleBefore) > 10) {
            Thread.sleep(forTimeInterval: 0.3)
            sizeAfter = number(sliderReading(sizeRow)) ?? sizeAfter
            angleAfter = number(sliderReading(angleRow)) ?? angleAfter
        }
        print("preview gestures: size \(sizeBefore) -> \(sizeAfter), angle \(angleBefore) -> \(angleAfter)")
        XCTAssertGreaterThan(sizeAfter, sizeBefore * 1.4, "Pinch-out did not grow the watermark: \(sizeBefore) -> \(sizeAfter)")
        XCTAssertGreaterThan(angleBetween(angleAfter, angleBefore), 10,
                             "Two-finger twist did not turn the watermark: \(angleBefore) -> \(angleAfter)")
    }

    /// Taps a grid over the preview, each tap well after the last (never a double tap), until a tile
    /// is selected; returns the selected-state surface (`previewWatermarkTarget`).
    private func selectWatermarkTile(in app: XCUIApplication) -> XCUIElement? {
        let surface = element("previewViewTarget", in: app)
        guard surface.waitForExistence(timeout: 20) else { return nil }
        let selected = element("previewWatermarkTarget", in: app)
        for row in 1...7 {
            for col in 1...7 {
                surface.coordinate(withNormalizedOffset: CGVector(dx: Double(col) / 8, dy: Double(row) / 8)).tap()
                if selected.waitForExistence(timeout: 1.2) { return selected }
            }
        }
        return nil
    }

    /// The first decimal number in a reading ("61", "30.5", "315°").
    private func number(_ text: String) -> Double? {
        guard let range = text.range(of: #"-?\d+(\.\d+)?"#, options: .regularExpression) else { return nil }
        return Double(text[range])
    }

    /// Smallest angle between two headings, in degrees (0...180).
    private func angleBetween(_ a: Double, _ b: Double) -> Double {
        let d = abs((a - b).truncatingRemainder(dividingBy: 360))
        return min(d, 360 - d)
    }

    /// Opacity is stored as a byte and shown as a percent, so the relaunch reading is the percent the
    /// stored byte rounds back to.
    func testSharedComposeWatermarkAlphaChanges() {
        let app = launchFixtureApp()
        openTool("adjust", in: app)
        let reading = moveSlider("editorPanel-adjust-opacity", in: app)
        let percent = digits(reading)
        XCTAssertNotNil(percent, "Opacity reading did not contain an integer percent.")
        let byte = Int(Float(percent!) / 100.0 * 255.0)
        let persisted = String(Int((Float(byte) / 255.0 * 100.0).rounded()))
        let expected = reading.replacingOccurrences(of: String(percent!), with: persisted)
        assertSliderPersists("editorPanel-adjust-opacity", tool: "adjust", reading: expected, in: app, shot: "10-shared-compose-opacity")
    }

    /// The gaps are the Tile tool's sliders (enabled in Single too).
    func testSharedComposeWatermarkHorizontalGapChanges() {
        let app = launchFixtureApp()
        openTool("tile", in: app)
        let reading = moveSlider("editorPanel-tile-horizontal", in: app)
        assertSliderPersists("editorPanel-tile-horizontal", tool: "tile", reading: reading, in: app, shot: "11-shared-compose-horizontal-gap")
    }

    func testSharedComposeWatermarkVerticalGapChanges() {
        let app = launchFixtureApp()
        openTool("tile", in: app)
        let reading = moveSlider("editorPanel-tile-vertical", in: app)
        assertSliderPersists("editorPanel-tile-vertical", tool: "tile", reading: reading, in: app, shot: "12-shared-compose-vertical-gap")
    }

    /// The Color tool's preset swatches keep the old `colorSwatch-<ARGB>` tags; a preset persists.
    func testSharedComposeTextColorChanges() {
        let app = launchFixtureApp()
        openTool("color", in: app)
        let redSwatch = element("colorSwatch-FFFF3535", in: app)
        let whiteSwatch = element("colorSwatch-FFFFFFFF", in: app)
        XCTAssertTrue(redSwatch.waitForExistence(timeout: 10), "Red palette swatch was not reachable.")
        XCTAssertTrue(whiteSwatch.waitForExistence(timeout: 10), "White palette swatch was not reachable.")

        // Always leave the current value: red unless already red, otherwise white.
        let selectedTag = isSelectedWithin(redSwatch) ? "colorSwatch-FFFFFFFF" : "colorSwatch-FFFF3535"
        let selectedSwatch = selectedTag.hasSuffix("FFFFFFFF") ? whiteSwatch : redSwatch
        tapIfPossible(selectedSwatch)
        waitSelected(selectedSwatch, timeout: 15, "\(selectedTag) did not become selected.")

        app.terminate()
        app.launch()
        openTool("color", in: app)
        waitSelected(element(selectedTag, in: app), timeout: 20, "\(selectedTag) did not persist through a relaunch.")
        XCTAssertTrue(element("sharedComposeWatermarkPreview", in: app).waitForExistence(timeout: 15),
                      "Fixture render did not remain visible after text-color change.")
        attach(app, "13-shared-compose-text-color")
    }

    /// S4d-340: the production shared CMP launch shell delegates only the system picker presentation.
    /// Grid-cell selection remains the S4d-57 beta-toolchain block.
    func testPhotosPickerOpens() {
        let app = XCUIApplication()
        app.launch()
        let launch = app.descendants(matching: .any)["sharedComposeLaunchScreen"].firstMatch
        XCTAssertTrue(launch.waitForExistence(timeout: 20), "Shared launch screen did not appear")
        attach(app, "09-shared-compose-launch-screen")
        launch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        // The picker is exposed to XCUITest as a scrollView (S4d-57). Assert only that it opens.
        let pickerScroll = app.scrollViews.firstMatch
        XCTAssertTrue(pickerScroll.waitForExistence(timeout: 12),
                      "PhotosPicker did not open from the shared launch screen.")
        attach(app, "10-shared-compose-launch-picker-opened")
        // NOTE: grid-cell SELECTION is NOT asserted — unaddressable on this beta toolchain (S4d-57);
        // the render/export path is proven via the fixture seam in testFixtureRenderPreviewAndExport.
    }

    /// Editor add-more → PHPicker Cancel must keep the session (empty results is Cancel, not wipe).
    func testEditorAddMoreCancelKeepsSession() {
        let app = launchFixtureApp()
        let preview = app.descendants(matching: .any)["sharedComposeWatermarkPreview"].firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 30), "Editor never appeared with fixture.")
        attach(app, "40-editor-before-add-more")

        let addMore = app.descendants(matching: .any)["sharedComposeAddMoreButton"].firstMatch
        XCTAssertTrue(addMore.waitForExistence(timeout: 10), "Add-more control missing.")
        tapIfPossible(addMore)

        // Before the picker (ADR-0029): the first pick of a process asks once for Library Read while
        // the status is not determined (system alert; decline it, the privacy-preserving answer), and a
        // Limited / Denied status shows the faster-preview dialog, whose Continue goes on to the picker.
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let cancel = app.buttons.matching(
            NSPredicate(format: "label == %@ OR label == %@", "Cancel", "取消")
        ).firstMatch
        let continuePick = app.descendants(matching: .any)["iosLibraryReadUpsellContinue"].firstMatch
        let deadline = Date().addingTimeInterval(25)
        while Date() < deadline, !cancel.exists {
            let decline = [springboard, app]
                .map { $0.buttons.matching(NSPredicate(format: "label IN %@", ["Don’t Allow", "Don't Allow", "不允许"])).firstMatch }
                .first { $0.exists }
            if let decline = decline {
                attach(app, "41a-library-read-system-prompt")
                decline.tap()
            } else if continuePick.exists {
                attach(app, "41b-library-read-upsell")
                tapIfPossible(continuePick)
            }
            Thread.sleep(forTimeInterval: 0.5)
        }
        attach(app, "41-add-more-picker")
        XCTAssertTrue(cancel.waitForExistence(timeout: 8), "PHPicker Cancel control missing.")
        tapIfPossible(cancel)

        XCTAssertTrue(preview.waitForExistence(timeout: 12),
                      "Editor preview vanished after add-more Cancel — session was wiped.")
        XCTAssertFalse(app.descendants(matching: .any)["sharedComposeLaunchScreen"].firstMatch.exists,
                       "Add-more Cancel navigated back to Launch.")
        attach(app, "42-editor-after-add-more-cancel")
    }

    /// Sticker mode is Content's second segment; its Import tile (the old
    /// `sharedComposeIconWatermarkOption` tag) presents the out-of-process PhotosPicker. Grid-cell
    /// selection remains the S4d-57 beta-toolchain block.
    func testSharedComposeIconPickerOpens() {
        let app = launchFixtureApp()
        _ = openStickerRow(in: app)
        let importTile = element("stickerAdd", in: app)
        XCTAssertTrue(element("sharedComposeIconWatermarkOption", in: app).waitForExistence(timeout: 10),
                      "The sticker row's import tile did not appear.")
        importTile.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        let pickerScroll = app.scrollViews.firstMatch
        XCTAssertTrue(pickerScroll.waitForExistence(timeout: 12),
                      "PhotosPicker did not open from the sticker import tile.")
        attach(app, "14-shared-compose-icon-picker-opened")
    }

    /// S4d-323: normal debug launches must not show the CMP host witnesses. They are test-only
    /// runtime/link proof, enabled only by the `-sharedComposeWitnesses` launch argument.
    func testSharedComposeWitnessesHiddenByDefault() {
        let app = XCUIApplication()
        app.launch()
        let launch = app.descendants(matching: .any)["sharedComposeLaunchScreen"].firstMatch
        XCTAssertTrue(launch.waitForExistence(timeout: 20), "Shared launch screen did not appear")

        for id in [
            "sharedComposeLaunchShellWitness",
            "sharedComposeGalleryShellWitness",
            "sharedComposeAboutShellWitness",
        ] {
            XCTAssertFalse(app.descendants(matching: .any)[id].firstMatch.exists,
                           "\(id) should be hidden unless -sharedComposeWitnesses is present.")
        }
        attach(app, "29-shared-compose-witnesses-hidden-default")
    }

    /// S4d-320: proves the DEBUG-only iOS shared CMP launch-shell witness is embedded in the SwiftUI
    /// surface. This is a host/link/runtime proof only; it does not replace the SwiftUI picker/export UI.
    func testSharedComposeLaunchWitnessVisible() {
        let app = XCUIApplication()
        app.launchArguments += ["-sharedComposeWitnesses", "1", "-sharedComposeWitness", "launch"]
        app.launch()
        let witness = app.descendants(matching: .any)["sharedComposeLaunchShellWitness"].firstMatch
        XCTAssertTrue(scrollUntilHittable(witness, in: app, timeout: 12),
                      "sharedComposeLaunchShellWitness was not reachable in the iOS bring-up surface.")
        attach(app, "30-shared-compose-launch-witness")
    }

    /// S4d-321: proves the DEBUG-only iOS shared CMP gallery-shell witness is embedded in the SwiftUI
    /// surface. This is a host/link/runtime proof only; it does not replace the system PhotosPicker.
    func testSharedComposeGalleryWitnessVisible() {
        let app = XCUIApplication()
        app.launchArguments += ["-sharedComposeWitnesses", "1", "-sharedComposeWitness", "gallery"]
        app.launch()
        let witness = app.descendants(matching: .any)["sharedComposeGalleryShellWitness"].firstMatch
        XCTAssertTrue(scrollUntilHittable(witness, in: app, timeout: 12),
                      "sharedComposeGalleryShellWitness was not reachable in the iOS bring-up surface.")
        attach(app, "31-shared-compose-gallery-witness")
    }

    /// S4d-322: proves the DEBUG-only iOS shared CMP About-shell witness is embedded in the SwiftUI
    /// surface. This is a host/link/runtime proof only; it does not replace production navigation.
    func testSharedComposeAboutWitnessVisible() {
        let app = XCUIApplication()
        app.launchArguments += ["-sharedComposeWitnesses", "1", "-sharedComposeWitness", "about"]
        app.launch()
        let witness = app.descendants(matching: .any)["sharedComposeAboutShellWitness"].firstMatch
        XCTAssertTrue(scrollUntilHittable(witness, in: app, timeout: 12),
                      "sharedComposeAboutShellWitness was not reachable in the iOS bring-up surface.")
        attach(app, "32-shared-compose-about-witness")
    }

    /// S4d-378: production shared `TextContentOption` — open sheet, focus/type, confirm, observe

    /// The text row opens the typing state; Done in the top bar writes the text through the workflow
    /// and the row shows it (ADR-0043-D7).
    func testSharedComposeTextContentChanges() {
        let app = launchFixtureApp()
        attach(app, "30-launched-text-content")

        let preview = element("sharedComposeWatermarkPreview", in: app)
        XCTAssertTrue(preview.waitForExistence(timeout: 30),
                      "Shared CMP watermark preview never appeared — fixture render required for re-render proof.")

        // Exact single-line marker (no embedded newlines). Product multi-line remains allowed;
        // the helper clears the field fully so we can assert the exact production text.
        let marker = "S4d378-" + String(UUID().uuidString.prefix(8))
        applyWatermarkTextViaSharedCompose(marker, in: app)
        attach(app, "31-after-text-done")
        XCTAssertTrue(preview.exists,
                      "Watermarked preview disappeared after the typing Done (workflow re-render failed).")
        attach(app, "32-text-content-confirmed")
    }

    /// Templates Save / Apply / Delete through the template list dock: + types the template and Done
    /// saves it, a row asks before it replaces the text and the list stays open, delete confirms.
    func testTemplatesSaveApplyDelete() {
        let app = launchFixtureApp()
        attach(app, "20-launched-templates")

        // Unique marker unlikely to collide with any seeded default template.
        let marker = "S4d234-" + String(UUID().uuidString.prefix(8))

        // 1. Start from a different live watermark so Apply has an observable production effect.
        applyWatermarkTextViaSharedCompose("otherValue", in: app)

        // 2. Save marker through the real list → + → typing → Done flow.
        _ = openTemplateListViaSharedCompose(in: app)
        let addButton = element("templateAddButton", in: app)
        XCTAssertTrue(addButton.waitForExistence(timeout: 10), "Template Add action did not appear.")
        tapIfPossible(addButton)

        let templateEditField = element("templateEditField", in: app)
        let done = element("editorTypingDone", in: app)
        XCTAssertTrue(templateEditField.waitForExistence(timeout: 10), "Template typing field did not appear.")
        XCTAssertTrue(done.waitForExistence(timeout: 10), "Typing Done did not appear.")
        XCTAssertEqual(templateEditField.value as? String, "otherValue",
                       "New template must start with the current production watermark text.")
        clearAndTypeExact(in: templateEditField, app: app, text: marker)
        tapIfPossible(done)
        attach(app, "21-after-save-current")

        // The row's production testTag includes its persisted Room id; its apply area is named by the text.
        let row = templateRow(named: marker, in: app, timeout: 15)
        XCTAssertNotNil(row, "Saved template row containing marker \(marker) never appeared.")
        guard let rowElement = row else { return }
        let rowId = rowElement.identifier
        let templateId = String(rowId.dropFirst("templateRow-".count))
        XCTAssertFalse(templateId.isEmpty, "Empty template id parsed from row identifier \(rowId)")
        let deleteId = "templateDeleteButton-\(templateId)"

        // 3. Apply the saved marker over the different live value, then confirm the dialog.
        let applyArea = rowElement.descendants(matching: .any).matching(NSPredicate(format: "label == %@", marker)).firstMatch
        tapIfPossible(applyArea.exists ? applyArea : (labelledElement(marker, within: rowElement, in: app) ?? rowElement))
        let use = app.buttons.matching(NSPredicate(format: "label == %@", "Use")).firstMatch
        XCTAssertTrue(use.waitForExistence(timeout: 10), "The use-template confirmation did not appear.")
        tapIfPossible(use)
        // The list stays open after a use (ADR-0043-D10); close it to read the Content panel's text row.
        XCTAssertTrue(element("editorPanel-templates", in: app).waitForExistence(timeout: 5),
                      "The template list must stay open after a use.")
        XCTAssertTrue(waitForWatermarkText(marker, in: app, timeout: 15),
                      "Confirming the saved template must restore exact text \(marker).")
        attach(app, "22-after-apply-template")

        // 4. Reopen the list, delete via the exact per-id action, then confirm.
        _ = openTemplateListViaSharedCompose(in: app)
        let deleteBtn = element(deleteId, in: app)
        XCTAssertTrue(deleteBtn.waitForExistence(timeout: 10),
                      "Delete button \(deleteId) not found for saved template (marker \(marker), rowId \(rowId)).")
        tapIfPossible(deleteBtn)
        let deleteConfirm = app.buttons.matching(NSPredicate(format: "label == %@", "Delete")).firstMatch
        XCTAssertTrue(deleteConfirm.waitForExistence(timeout: 10), "Template Delete confirmation did not appear.")
        tapIfPossible(deleteConfirm)
        attach(app, "23-after-delete")

        let goneRow = element(rowId, in: app)
        let removed = expectation(for: NSPredicate(format: "exists == NO"), evaluatedWith: goneRow, handler: nil)
        wait(for: [removed], timeout: 10)
        XCTAssertFalse(goneRow.exists,
                      "Saved template row \(rowId) was not removed by Delete (still present after tap).")
    }

    // MARK: - Phone editor text helpers

    /// Content panel → template-list button → the expanded template dock.
    private func openTemplateListViaSharedCompose(in app: XCUIApplication) -> XCUIElement {
        ensureTextMode(in: app)
        let templateIcon = element("watermarkTextTemplateIcon", in: app)
        XCTAssertTrue(templateIcon.waitForExistence(timeout: 10), "Template-list button did not appear in the Content panel.")
        tapIfPossible(templateIcon)
        let list = element("editorPanel-templates", in: app)
        XCTAssertTrue(list.waitForExistence(timeout: 10), "Template list dock did not open.")
        return list
    }

    /// The template row (`templateRow-<id>`) whose name is [name]: the name sits on the row, on its
    /// apply area inside it, or (Compose on iOS flattens the tagged row and its apply button into
    /// sibling elements) on an element inside the row's frame.
    private func templateRow(named name: String, in app: XCUIApplication, timeout: TimeInterval) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        let named = NSPredicate(format: "label == %@", name)
        while Date() < deadline {
            let rows = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "templateRow-"))
            for i in 0..<rows.count {
                let row = rows.element(boundBy: i)
                if row.label == name || row.descendants(matching: .any).matching(named).count > 0
                    || labelledElement(name, within: row, in: app) != nil {
                    return row
                }
            }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return nil
    }

    /// An element labelled exactly one of [names] whose frame lies inside [container]'s frame
    /// (a flattened sibling of the tagged container rather than its descendant).
    private func labelledElement(_ names: String..., within container: XCUIElement, in app: XCUIApplication) -> XCUIElement? {
        guard container.exists else { return nil }
        let bounds = container.frame.insetBy(dx: -1, dy: -1)
        let matches = app.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", names))
        for i in 0..<matches.count {
            let candidate = matches.element(boundBy: i)
            if bounds.contains(candidate.frame) { return candidate }
        }
        return nil
    }

    /// Whether the Content panel's text row shows exactly [text]: the row is one button named
    /// "Watermark text, <text>" (`editorPanel-content-text`), drawn over the `watermarkTextContent` box.
    private func textRowShows(_ text: String, in app: XCUIApplication) -> Bool {
        let row = element("watermarkTextContent", in: app)
        guard row.exists else { return false }
        let names = ["Watermark text, \(text)", text]
        if names.contains(row.label) { return true }
        if row.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", names)).count > 0 {
            return true
        }
        return labelledElement(names[0], names[1], within: row, in: app) != nil
    }

    @discardableResult
    private func waitForWatermarkText(_ text: String, in app: XCUIApplication, timeout: TimeInterval) -> Bool {
        // An open list dock hides the Content panel: close it first.
        let close = element("editorDockLibraryClose", in: app)
        if close.exists {
            tapIfPossible(close)
        }
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if textRowShows(text, in: app) { return true }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return textRowShows(text, in: app)
    }

    /// Content text row → typing state → replace the text exactly → Done in the top bar.
    /// Does not trim product multi-line capability: the field may be multi-line, but this helper
    /// fully clears prior content and types `text` without inserting Return/newlines.
    private func applyWatermarkTextViaSharedCompose(_ text: String, in app: XCUIApplication) {
        XCTAssertFalse(text.contains("\n"), "Test helper must not inject multi-line watermark text.")
        ensureTextMode(in: app)
        let host = element("watermarkTextContent", in: app)
        XCTAssertTrue(host.waitForExistence(timeout: 10), "Content panel text row did not appear.")
        tapIfPossible(host)

        let field = element("watermarkTextEditField", in: app)
        XCTAssertTrue(field.waitForExistence(timeout: 8), "Typing field never appeared after tapping the text row.")
        clearAndTypeExact(in: field, app: app, text: text)

        // Done lives in the typing top bar, above the keyboard: never tap Return (inserts a newline).
        let done = element("editorTypingDone", in: app)
        XCTAssertTrue(done.waitForExistence(timeout: 8), "editorTypingDone missing in the typing top bar.")
        tapIfPossible(done)

        XCTAssertTrue(host.waitForExistence(timeout: 15), "Content text row not reachable after Done.")
        XCTAssertTrue(waitForWatermarkText(text, in: app, timeout: 15),
                      "Text row must show exact production string \(text); label=\(host.label)")
    }


    /// Tap an a11y node; if XCUITest reports not-hittable at the edge of the options viewport,
    /// use the element's own mid-point coordinate (still the real swatch/segment node).
    private func tapIfPossible(_ element: XCUIElement) {
        if element.isHittable {
            element.tap()
        } else {
            element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
    }

    /// Clear `field` completely and type `text` with no inserted Return/newlines.
    /// Uses Select All when the edit menu is available; otherwise deletes the full `value` string.
    private func clearAndTypeExact(in field: XCUIElement, app: XCUIApplication, text: String) {
        field.tap()
        // Prefer Select All so multi-line drafts (including trailing newlines) are replaced exactly.
        field.press(forDuration: 0.9)
        let selectAll = app.menuItems["Select All"].firstMatch
        if selectAll.waitForExistence(timeout: 2), selectAll.isHittable {
            selectAll.tap()
            field.typeText(text)
            return
        }
        // Menu unavailable: delete every character of the current value (no +N cushion → no leftover \n).
        if let current = field.value as? String, !current.isEmpty {
            field.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)).tap()
            for _ in 0..<current.count {
                field.typeText(XCUIKeyboardKey.delete.rawValue)
            }
            // Second pass if placeholder/value still non-empty after first wipe.
            if let still = field.value as? String, !still.isEmpty, still != text {
                for _ in 0..<still.count {
                    field.typeText(XCUIKeyboardKey.delete.rawValue)
                }
            }
        }
        field.typeText(text)
    }

    @discardableResult
    private func wait(forLabel element: XCUIElement, toEqual expected: String, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.label == expected { return true }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return element.label == expected
    }

    @discardableResult
    private func wait(forLabel element: XCUIElement, toContain expected: String, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.label.contains(expected) { return true }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return element.label.contains(expected)
    }

    /// Scroll until [element] is on-screen enough to coordinate-tap.
    ///
    /// S4d-383 single-host CMP:
    /// - `sharedCompose*` controls scroll via Compose `sharedComposeEditorOptions` (never the
    ///   Templates-only SwiftUI ScrollView — swiping that strip cannot reveal CMP tags).
    /// - Templates / witnesses use the templates strip ScrollView or app-level swipes.
    /// - Nested Compose nodes often stay `isHittable == false`; a non-empty on-screen frame is enough.
    @discardableResult
    private func scrollUntilHittable(_ element: XCUIElement, in app: XCUIApplication, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        let options = app.descendants(matching: .any)["sharedComposeEditorOptions"].firstMatch
        let templatesScroll = app.descendants(matching: .any)["templatesSection"].firstMatch
        let templateList = app.descendants(matching: .any)["templateListSheet"].firstMatch
        while Date() < deadline {
            if elementIsOnScreen(element, in: app) {
                return true
            }
            let id = element.identifier
            let dir: ScrollDir = {
                let top: CGFloat
                if id.hasPrefix("templateRow-") || id.hasPrefix("templateDeleteButton-") {
                    let add = app.descendants(matching: .any)["templateAddButton"].firstMatch
                    top = add.exists ? add.frame.maxY : app.frame.minY + 8
                } else {
                    top = app.frame.minY + 8
                }
                if element.exists && element.frame.maxY < top { return .down }
                return .up
            }()
            if id.hasPrefix("sharedCompose") {
                swipeComposeOptions(options: options, app: app, direction: dir)
            } else if id.hasPrefix("templateRow-") || id.hasPrefix("templateDeleteButton-") {
                if templateList.exists {
                    if dir == .up { templateList.swipeUp() } else { templateList.swipeDown() }
                }
            } else if id.hasPrefix("saveTemplate") || id.hasPrefix("deleteTemplate")
                        || id == "templatesSection" {
                swipeTemplates(templatesScroll: templatesScroll, app: app, direction: dir)
            } else if id.contains("Witness") {
                // Witnesses sit below the fill-height host; app swipe moves the root VStack if needed.
                if dir == .up { app.swipeUp() } else { app.swipeDown() }
            } else {
                // Default: try options, then app.
                if options.exists, options.frame.height > 20 {
                    swipeComposeOptions(options: options, app: app, direction: dir)
                } else {
                    if dir == .up { app.swipeUp() } else { app.swipeDown() }
                }
            }
        }
        return elementIsOnScreen(element, in: app)
    }

    private enum ScrollDir { case up, down }

    private func elementIsOnScreen(_ element: XCUIElement, in app: XCUIApplication) -> Bool {
        guard element.exists else { return false }
        let frame = element.frame
        // Reject empty/clipped stubs; allow short StaticText segment labels (~14–22pt).
        guard frame.width > 6, frame.height > 6 else { return false }
        let visible = app.frame.insetBy(dx: 0, dy: 4)
        // For CMP editor options only: keep midpoints above the Templates strip so swatches/segments
        // are not considered reachable when covered by the strip. Do NOT apply this to Templates /
        // witnesses themselves (they live in or below that strip by design).
        var usable = visible
        let id = element.identifier
        if id.hasPrefix("templateRow-") || id.hasPrefix("templateDeleteButton-") {
            let sheet = app.descendants(matching: .any)["templateListSheet"].firstMatch
            let add = app.descendants(matching: .any)["templateAddButton"].firstMatch
            guard sheet.exists, add.exists else { return false }
            let body = visible.intersection(sheet.frame)
            let center = CGPoint(x: frame.midX, y: frame.midY)
            // Compose can expose an off-screen LazyColumn row with a frame over the sheet title.
            // Only a row centered below the title and inside the actual sheet can be tapped.
            return !body.isNull && center.y > add.frame.maxY
                && body.insetBy(dx: 4, dy: 4).contains(center)
        }
        let isEditorOption =
            id.hasPrefix("sharedCompose")
            || id.hasPrefix("Text color #")
            || id == "Fill" || id == "Stroke"
            || id == "Normal" || id == "Bold" || id == "Italic" || id == "BoldItalic"
            || id == "Repeat" || id == "Single"
        if isEditorOption {
            let templates = app.descendants(matching: .any)["templatesSection"].firstMatch
            if templates.exists, templates.frame.height > 10 {
                let topOfTemplates = templates.frame.minY
                if topOfTemplates > usable.minY + 40 {
                    usable = CGRect(
                        x: usable.minX,
                        y: usable.minY,
                        width: usable.width,
                        height: max(40, topOfTemplates - usable.minY - 4),
                    )
                }
            }
        }
        let intersection = frame.intersection(usable)
        guard !intersection.isNull, intersection.width > 4, intersection.height > 4 else { return false }
        if frame.height >= 36, frame.width >= 80 {
            // Large host/slider wrappers: nearly full height so track taps (dy≈0.25) hit the slider.
            return intersection.height >= frame.height * 0.9 && intersection.width >= frame.width * 0.55
        }
        if isEditorOption {
            return usable.contains(CGPoint(x: frame.midX, y: frame.midY))
        }
        return true
    }

    private func swipeTemplates(templatesScroll: XCUIElement, app: XCUIApplication, direction: ScrollDir) {
        if templatesScroll.exists, templatesScroll.frame.height > 20 {
            if direction == .up { templatesScroll.swipeUp() } else { templatesScroll.swipeDown() }
            return
        }
        if direction == .up { app.swipeUp() } else { app.swipeDown() }
    }

    private func swipeComposeOptions(
        options: XCUIElement,
        app: XCUIApplication,
        direction: ScrollDir
    ) {
        if options.exists, options.frame.height > 20 {
            let startY: CGFloat = direction == .up ? 0.88 : 0.15
            let endY: CGFloat = direction == .up ? 0.18 : 0.88
            let start = options.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: startY))
            let end = options.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: endY))
            start.press(forDuration: 0.05, thenDragTo: end)
            return
        }
        // Options not exposed yet — nudge the lower half of the screen (options live under preview).
        let startY: CGFloat = direction == .up ? 0.78 : 0.45
        let endY: CGFloat = direction == .up ? 0.40 : 0.78
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: startY))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: endY))
        start.press(forDuration: 0.05, thenDragTo: end)
    }

    /// Poll the wrapper accessibility label, which changes only after the Swift workflow persists a slider value.
    @discardableResult
    private func waitForLabelChange(_ element: XCUIElement, from previousLabel: String, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.label != previousLabel { return true }
            Thread.sleep(forTimeInterval: 0.3)
        }
        return element.label != previousLabel
    }

    /// Content → Sticker: the one-line sticker row (`stickerInlineRail` kept on it).
    private func openStickerRow(in app: XCUIApplication) -> XCUIElement {
        openTool("content", in: app)
        let sticker = element("editorPanel-content-mode-sticker", in: app)
        XCTAssertTrue(sticker.waitForExistence(timeout: 10), "Content's Sticker segment is missing.")
        tapIfPossible(sticker)
        let row = element("stickerInlineRail", in: app)
        XCTAssertTrue(row.waitForExistence(timeout: 8), "Sticker row did not appear.")
        return row
    }

    /// The sticker row: None, Import, stickers, All pinned last (EditorPhoneSticker).
    func testStickerSheetOpensFromIcon() {
        let app = launchFixtureApp()
        let preview = element("sharedComposeWatermarkPreview", in: app)
        XCTAssertTrue(preview.waitForExistence(timeout: 30), "Fixture preview never appeared.")
        let row = openStickerRow(in: app)
        let none = element("stickerClear", in: app)
        XCTAssertTrue(none.waitForExistence(timeout: 5), "None sticker tile never appeared.")
        XCTAssertTrue(element("stickerAdd", in: app).waitForExistence(timeout: 5), "Import sticker tile never appeared.")
        XCTAssertTrue(element("stickerBuiltIn_tape_do_not_copy", in: app).waitForExistence(timeout: 5),
                      "The first built-in sticker tile never appeared.")
        let all = element("stickerExpand", in: app)
        XCTAssertTrue(all.waitForExistence(timeout: 5), "All sticker tile never appeared.")
        XCTAssertGreaterThan(all.frame.minX, none.frame.minX, "All tile must sit at the trailing end of the row.")
        XCTAssertLessThanOrEqual(all.frame.maxX, row.frame.maxX + 1, "All tile must stay inside the row's trailing edge.")
        attach(app, "sticker-rail")
    }

    /// Built-ins apply live from the row; the always-present None tile takes the selection back.
    func testSeededStickerApplyThenDelete() {
        let app = launchFixtureApp()
        let preview = element("sharedComposeWatermarkPreview", in: app)
        XCTAssertTrue(preview.waitForExistence(timeout: 30), "Fixture preview never appeared.")
        let row = openStickerRow(in: app)

        let noneTile = element("stickerClear", in: app)
        XCTAssertTrue(noneTile.waitForExistence(timeout: 8), "None tile must always be present.")

        let first = element("stickerBuiltIn_tape_do_not_copy", in: app)
        XCTAssertTrue(first.waitForExistence(timeout: 8), "First built-in tile never appeared.")
        tapIfPossible(first)
        XCTAssertTrue(row.exists, "The sticker row should stay during 1-tap switching.")
        waitSelected(first, timeout: 15, "The tapped built-in did not become the applied sticker.")
        XCTAssertFalse(isSelectedWithin(noneTile), "None must not stay selected while a sticker is applied.")
        attach(app, "sticker-applied")

        // A tap never reorders the row: the second built-in is still where it was.
        let second = element("stickerBuiltIn_receipt_sample", in: app)
        XCTAssertTrue(second.waitForExistence(timeout: 5), "Second built-in tile never appeared.")
        tapIfPossible(second)
        waitSelected(second, timeout: 15, "The second built-in did not become the applied sticker.")

        // None clears the sticker and takes the selection — the tile itself never disappears.
        tapIfPossible(noneTile)
        waitSelected(noneTile, timeout: 15, "None did not take the selection back.")
        XCTAssertTrue(noneTile.exists, "None tile must stay in the row after clearing.")
        attach(app, "sticker-cleared")
    }

}
