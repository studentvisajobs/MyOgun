import UIKit
import WebKit
import CoreLocation
import MessageUI

final class OfflineEmergencyViewController:
    UIViewController,
    MFMessageComposeViewControllerDelegate {

    private let cookieStore: WKHTTPCookieStore
    private let onReturnOnline: () -> Void

    private let locationService = OfflineLocationService()

    private var currentLocation: CLLocation?
    private var guardianRecord: OfflineGuardianRecord?
    private var generation: UInt64 = 0

    private let statusLabel = UILabel()
    private let locationLabel = UILabel()
    private let guardianLabel = UILabel()
    private let sosButton = UIButton(type: .system)
    private let refreshButton = UIButton(type: .system)
    private let onlineButton = UIButton(type: .system)

    init(
        cookieStore: WKHTTPCookieStore,
        onReturnOnline: @escaping () -> Void
    ) {
        self.cookieStore = cookieStore
        self.onReturnOnline = onReturnOnline

        super.init(nibName: nil, bundle: nil)

        modalPresentationStyle = .fullScreen
        isModalInPresentation = true
    }

    required init?(coder: NSCoder) {
        fatalError("Use designated initializer.")
    }

    override func viewDidLoad() {
        super.viewDidLoad()

        view.backgroundColor = .systemBackground

        let titleLabel = UILabel()
        titleLabel.text = "MyOgun"
        titleLabel.font = .systemFont(
            ofSize: 38,
            weight: .bold
        )
        titleLabel.textColor = .systemGreen
        titleLabel.textAlignment = .center

        let subtitle = UILabel()
        subtitle.text = "OFFLINE EMERGENCY MODE"
        subtitle.font = .systemFont(
            ofSize: 17,
            weight: .semibold
        )
        subtitle.textAlignment = .center
        subtitle.numberOfLines = 0

        configureLabel(statusLabel)
        configureLabel(locationLabel)
        configureLabel(guardianLabel)

        statusLabel.text =
            "Emergency tools available without internet."

        locationLabel.text = "GPS: Acquiring location..."

        guardianLabel.text = "Checking saved guardians..."

        configureButton(
            sosButton,
            title: "EMERGENCY SOS",
            color: .systemRed
        )

        configureButton(
            refreshButton,
            title: "Refresh GPS Location",
            color: .systemBlue
        )

        configureButton(
            onlineButton,
            title: "Return Online",
            color: .systemGreen
        )

        sosButton.isEnabled = false

        sosButton.addTarget(
            self,
            action: #selector(activateSOS),
            for: .touchUpInside
        )

        refreshButton.addTarget(
            self,
            action: #selector(refreshLocation),
            for: .touchUpInside
        )

        onlineButton.addTarget(
            self,
            action: #selector(returnOnline),
            for: .touchUpInside
        )

        let disclaimer = UILabel()

        configureLabel(disclaimer)

        disclaimer.font = .preferredFont(
            forTextStyle: .footnote
        )

        disclaimer.text =
            "SMS requires mobile messaging service. " +
            "Internet is not required, but delivery " +
            "cannot be guaranteed. No alert is sent " +
            "until you confirm it in Messages."

        let stack = UIStackView(arrangedSubviews: [
            titleLabel,
            subtitle,
            statusLabel,
            locationLabel,
            guardianLabel,
            sosButton,
            refreshButton,
            onlineButton,
            disclaimer
        ])

        stack.axis = .vertical
        stack.spacing = 22
        stack.alignment = .fill

        let scroll = UIScrollView()

        scroll.translatesAutoresizingMaskIntoConstraints = false
        stack.translatesAutoresizingMaskIntoConstraints = false

        view.addSubview(scroll)
        scroll.addSubview(stack)

        NSLayoutConstraint.activate([
            scroll.topAnchor.constraint(
                equalTo: view.safeAreaLayoutGuide.topAnchor
            ),
            scroll.bottomAnchor.constraint(
                equalTo: view.safeAreaLayoutGuide.bottomAnchor
            ),
            scroll.leadingAnchor.constraint(
                equalTo: view.leadingAnchor
            ),
            scroll.trailingAnchor.constraint(
                equalTo: view.trailingAnchor
            ),
            stack.topAnchor.constraint(
                equalTo: scroll.contentLayoutGuide.topAnchor,
                constant: 32
            ),
            stack.bottomAnchor.constraint(
                equalTo: scroll.contentLayoutGuide.bottomAnchor,
                constant: -32
            ),
            stack.leadingAnchor.constraint(
                equalTo: scroll.contentLayoutGuide.leadingAnchor,
                constant: 24
            ),
            stack.trailingAnchor.constraint(
                equalTo: scroll.contentLayoutGuide.trailingAnchor,
                constant: -24
            ),
            stack.widthAnchor.constraint(
                equalTo: scroll.frameLayoutGuide.widthAnchor,
                constant: -48
            )
        ])
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)

        loadGuardians()
        refreshLocation()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)

        generation &+= 1
        locationService.cancel()

        guardianRecord = nil
        currentLocation = nil
        sosButton.isEnabled = false
    }

    private func configureLabel(_ label: UILabel) {
        label.numberOfLines = 0
        label.textAlignment = .center
        label.font = .preferredFont(forTextStyle: .body)
        label.adjustsFontForContentSizeCategory = true
    }

    private func configureButton(
        _ button: UIButton,
        title: String,
        color: UIColor
    ) {
        var configuration = UIButton.Configuration.filled()

        configuration.title = title
        configuration.baseBackgroundColor = color
        configuration.baseForegroundColor = .white
        configuration.cornerStyle = .large

        configuration.contentInsets =
            NSDirectionalEdgeInsets(
                top: 20,
                leading: 16,
                bottom: 20,
                trailing: 16
            )

        button.configuration = configuration

        button.heightAnchor.constraint(
            greaterThanOrEqualToConstant: 58
        ).isActive = true
    }

    private func loadGuardians() {

        guardianRecord = nil
        sosButton.isEnabled = false

        let requestGeneration = generation

        OfflineGuardianSession.current(
            cookieStore: cookieStore
        ) { [weak self] snapshot in

            guard let self = self,
                  requestGeneration == self.generation else {
                return
            }

            guard let snapshot = snapshot else {
                self.guardianLabel.text =
                    "No authenticated offline session."
                return
            }

            do {
                guard let record =
                    try OfflineGuardianStore.load(
                        currentFingerprint: snapshot.fingerprint
                    ),
                    !record.contacts.isEmpty else {

                    self.guardianLabel.text =
                        "No saved guardians. Connect online " +
                        "and synchronise your Guardian Circle."

                    return
                }

                self.guardianRecord = record

                let count = record.contacts.count

                self.guardianLabel.text =
                    "\(count) saved guardian(s) available."

                if Date().timeIntervalSince(record.savedAt)
                    >= 86400 {

                    self.guardianLabel.text =
                        "\(count) saved guardian(s). " +
                        "Contacts were last updated over " +
                        "24 hours ago."
                }

                self.sosButton.isEnabled = true

            } catch {

                self.guardianLabel.text =
                    "Secure guardian storage unavailable."
            }
        }
    }

    @objc private func refreshLocation() {

        locationService.cancel()

        currentLocation = nil

        locationLabel.text =
            "GPS: Acquiring location..."

        let requestGeneration = generation

        locationService.requestLocation {
            [weak self] result in

            guard let self = self,
                  requestGeneration == self.generation else {
                return
            }

            switch result {

            case .success(let location):

                self.currentLocation = location

                let accuracy = Int(
                    min(location.horizontalAccuracy, 1000000)
                )

                self.locationLabel.text =
                    "GPS: Location available\n" +
                    "Accuracy: approximately \(accuracy)m"

            case .failure:

                self.currentLocation = nil

                self.locationLabel.text =
                    "GPS: Location unavailable. " +
                    "You can still send an emergency SMS."
            }
        }
    }

    @objc private func activateSOS() {

        guard MFMessageComposeViewController.canSendText()
        else {
            showNotice(
                title: "SMS unavailable",
                message: "This device cannot currently send SMS."
            )
            return
        }

        guard let record = guardianRecord,
              !record.contacts.isEmpty else {

            showNotice(
                title: "No saved guardians",
                message: "Synchronise your guardians online first."
            )

            return
        }

        let picker = UIAlertController(
            title: "Choose a guardian",
            message: "Select who should receive your emergency SMS.",
            preferredStyle: .actionSheet
        )

        for guardian in record.contacts {

            picker.addAction(
                UIAlertAction(
                    title: guardian.name,
                    style: .default
                ) { [weak self] _ in

                    self?.prepareMessage(
                        guardian: guardian,
                        expectedFingerprint:
                            record.sessionFingerprint
                    )
                }
            )
        }

        picker.addAction(
            UIAlertAction(
                title: "Cancel",
                style: .cancel
            )
        )

        picker.popoverPresentationController?.sourceView =
            sosButton

        picker.popoverPresentationController?.sourceRect =
            sosButton.bounds

        present(picker, animated: true)
    }

    private func prepareMessage(
        guardian: OfflineGuardianContact,
        expectedFingerprint: String
    ) {

        let requestGeneration = generation

        OfflineGuardianSession.current(
            cookieStore: cookieStore
        ) { [weak self] snapshot in

            guard let self = self,
                  requestGeneration == self.generation else {
                return
            }

            guard let snapshot = snapshot,
                  OfflineGuardianSession.matches(
                    expectedFingerprint,
                    snapshot.fingerprint
                  ) else {

                self.loadGuardians()

                self.showNotice(
                    title: "Session changed",
                    message: "No emergency SMS was sent."
                )

                return
            }

            do {

                guard let record =
                    try OfflineGuardianStore.load(
                        currentFingerprint: snapshot.fingerprint
                    ),
                    record.contacts.contains(where: {
                        $0.id == guardian.id &&
                        $0.phone == guardian.phone
                    }) else {

                    self.loadGuardians()

                    self.showNotice(
                        title: "Guardian unavailable",
                        message: "No emergency SMS was sent."
                    )

                    return
                }

                self.openMessageComposer(
                    phone: guardian.phone
                )

            } catch {

                self.showNotice(
                    title: "Guardian unavailable",
                    message: "Secure contacts could not be accessed."
                )
            }
        }
    }

    private func openMessageComposer(phone: String) {

        guard MFMessageComposeViewController.canSendText(),
              presentedViewController == nil else {
            return
        }

        var message =
            "MYOGUN EMERGENCY SOS\n" +
            "I need urgent assistance. " +
            "Please contact me immediately."

        if let location = currentLocation,
           CLLocationCoordinate2DIsValid(location.coordinate),
           location.horizontalAccuracy.isFinite,
           location.horizontalAccuracy >= 0,
           Date().timeIntervalSince(location.timestamp) >= -5,
           Date().timeIntervalSince(location.timestamp) <= 300 {

            let latitude = location.coordinate.latitude
            let longitude = location.coordinate.longitude

            let formatter = ISO8601DateFormatter()

            message +=
                "\nLocation: \(latitude), \(longitude)" +
                "\nRecorded: \(formatter.string(from: location.timestamp))" +
                "\nAccuracy: \(location.horizontalAccuracy)m" +
                "\nhttps://maps.google.com/?q=\(latitude),\(longitude)"

            if Date().timeIntervalSince(location.timestamp) > 30 {
                message += "\nWarning: Location may be outdated."
            }

        } else {

            message += "\nGPS location unavailable."
        }

        let composer = MFMessageComposeViewController()

        composer.messageComposeDelegate = self
        composer.recipients = [phone]
        composer.body = message

        present(composer, animated: true)
    }

    func messageComposeViewController(
        _ controller: MFMessageComposeViewController,
        didFinishWith result: MessageComposeResult
    ) {

        controller.dismiss(animated: true) {
            [weak self] in

            guard let self = self else { return }

            switch result {

            case .sent:

                self.statusLabel.text =
                    "SMS submitted. Guardian delivery not confirmed."

            case .cancelled:

                self.statusLabel.text =
                    "SMS cancelled. No alert submitted."

            case .failed:

                self.statusLabel.text =
                    "SMS failed. Please try again."

            @unknown default:

                self.statusLabel.text =
                    "SMS transmission status unknown."
            }
        }
    }

    private func showNotice(
        title: String,
        message: String
    ) {

        guard presentedViewController == nil else {
            return
        }

        let alert = UIAlertController(
            title: title,
            message: message,
            preferredStyle: .alert
        )

        alert.addAction(
            UIAlertAction(
                title: "OK",
                style: .default
            )
        )

        present(alert, animated: true)
    }

    @objc private func returnOnline() {
        onReturnOnline()
    }
}
