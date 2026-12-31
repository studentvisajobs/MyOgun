import UIKit
import Capacitor
import WebKit

final class MyOgunBridgeViewController:
    CAPBridgeViewController {

    private let networkMonitor =
        OfflineNetworkMonitor()

    private weak var emergencyController:
        OfflineEmergencyViewController?

    private var recoveryInProgress = false
    private var applicationActive = false

    override func capacitorDidLoad() {

        super.capacitorDidLoad()

        bridge?.registerPluginInstance(
            OfflineGuardianPlugin()
        )
    }

    override func viewDidLoad() {

        super.viewDidLoad()

        networkMonitor.onStateChanged = {
            [weak self] state in

            guard let self = self,
                  self.applicationActive else {
                return
            }

            switch state {

            case .noInternet, .serverUnavailable:

                self.openOfflineEmergency()

            case .checking, .online:

                break
            }
        }

        NotificationCenter.default.addObserver(
            self,
            selector: #selector(applicationDidBecomeActive),
            name: UIApplication.didBecomeActiveNotification,
            object: nil
        )

        NotificationCenter.default.addObserver(
            self,
            selector: #selector(applicationDidEnterBackground),
            name: UIApplication.didEnterBackgroundNotification,
            object: nil
        )
    }

    override func viewDidAppear(_ animated: Bool) {

        super.viewDidAppear(animated)

        if UIApplication.shared.applicationState == .active {

            applicationDidBecomeActive()
        }
    }

    @objc private func applicationDidBecomeActive() {

        applicationActive = true

        networkMonitor.start()

        evaluateNetworkState()
    }

    @objc private func applicationDidEnterBackground() {

        applicationActive = false

        networkMonitor.stop()
    }

    private func evaluateNetworkState() {

        switch networkMonitor.state {

        case .noInternet, .serverUnavailable:

            openOfflineEmergency()

        case .checking, .online:

            break
        }
    }

    private func openOfflineEmergency() {

        guard applicationActive,
              emergencyController == nil,
              presentedViewController == nil,
              viewIfLoaded?.window != nil,
              let webView = bridge?.webView else {
            return
        }

        let controller = OfflineEmergencyViewController(
            cookieStore: webView.configuration
                .websiteDataStore.httpCookieStore,
            onReturnOnline: { [weak self] in

                self?.verifyOnlineRecovery()
            }
        )

        emergencyController = controller

        present(controller, animated: true)
    }

    private func verifyOnlineRecovery() {

        guard !recoveryInProgress,
              let controller = emergencyController else {
            return
        }

        recoveryInProgress = true

        networkMonitor.verifyOnline {
            [weak self, weak controller] healthy in

            guard let self = self else { return }

            self.recoveryInProgress = false

            guard let controller = controller,
                  self.emergencyController === controller,
                  self.applicationActive else {
                return
            }

            guard healthy else {

                let alert = UIAlertController(
                    title: "Still Offline",
                    message:
                        "MyOgun cannot currently reach its " +
                        "server. Offline emergency tools " +
                        "remain available.",
                    preferredStyle: .alert
                )

                alert.addAction(
                    UIAlertAction(
                        title: "OK",
                        style: .default
                    )
                )

                if controller.presentedViewController == nil {

                    controller.present(
                        alert,
                        animated: true
                    )
                }

                return
            }

            guard controller.presentedViewController == nil
            else {
                return
            }

            controller.dismiss(animated: true) {

                self.emergencyController = nil

                guard let url = URL(
                    string: "https://www.myogun.com"
                ) else {
                    return
                }

                self.bridge?.webView?.load(
                    URLRequest(url: url)
                )

                self.evaluateNetworkState()
            }
        }
    }

    deinit {

        NotificationCenter.default.removeObserver(self)
    }
}
