// SPDX-License-Identifier: GPL-3.0-or-later
import AVFoundation
import KotlinModules
import UIKit
import Vision
import VisionKit

// DataScanner is Swift-only. Return the payload to the same import and confirmation UI as Android.
final class CameraScanner: NSObject, @preconcurrency QrPresenter, DataScannerViewControllerDelegate {
    private weak var window: UIWindow?
    private weak var scanner: DataScannerViewController?

    init(window: UIWindow) {
        self.window = window
        super.init()
    }

    func scan() {
        Task { @MainActor in
            guard await AVCaptureDevice.requestAccess(for: .video),
                  DataScannerViewController.isAvailable,
                  let presenter = window?.rootViewController, presenter.presentedViewController == nil
            else {
                MainKt.finishScan(result: nil)
                return
            }
            let camera = DataScannerViewController(
                recognizedDataTypes: [.barcode(symbologies: [.qr])],
                qualityLevel: .balanced, recognizesMultipleItems: false, isHighlightingEnabled: true
            )
            camera.delegate = self
            camera.navigationItem.leftBarButtonItem = UIBarButtonItem(
                barButtonSystemItem: .cancel, target: self, action: #selector(cancelScan)
            )
            let navigation = UINavigationController(rootViewController: camera)
            navigation.modalPresentationStyle = .fullScreen
            scanner = camera
            presenter.present(navigation, animated: true) {
                do {
                    try camera.startScanning()
                } catch {
                    self.cancelScan()
                }
            }
        }
    }

    func dataScanner(
        _ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem],
        allItems: [RecognizedItem]
    ) {
        for item in addedItems {
            if case let .barcode(code) = item, let text = code.payloadStringValue {
                finish(text)
                return
            }
        }
    }

    func dataScanner(
        _ dataScanner: DataScannerViewController,
        becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable
    ) {
        cancelScan()
    }

    @objc private func cancelScan() {
        finish(nil)
    }

    private func finish(_ result: String?) {
        guard let camera = scanner else { return }
        scanner = nil
        camera.stopScanning()
        camera.navigationController?.dismiss(animated: true) {
            MainKt.finishScan(result: result)
        }
    }
}
