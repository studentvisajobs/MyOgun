import Foundation
import CoreLocation

final class OfflineLocationService: NSObject, CLLocationManagerDelegate {

    enum LocationError: Error {
        case permissionDenied
        case locationUnavailable
        case timedOut
        case cancelled
    }

    private let manager = CLLocationManager()

    private var completion:
        ((Result<CLLocation, Error>) -> Void)?

    private var timeout: DispatchWorkItem?

    override init() {
        super.init()

        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
    }

    func requestLocation(
        completion: @escaping (Result<CLLocation, Error>) -> Void
    ) {
        precondition(Thread.isMainThread)

        cancel()

        self.completion = completion

        let task = DispatchWorkItem { [weak self] in
            self?.finish(.failure(LocationError.timedOut))
        }

        timeout = task

        DispatchQueue.main.asyncAfter(
            deadline: .now() + 20,
            execute: task
        )

        switch manager.authorizationStatus {
        case .notDetermined:
            manager.requestWhenInUseAuthorization()

        case .authorizedWhenInUse, .authorizedAlways:
            manager.startUpdatingLocation()

        case .restricted, .denied:
            finish(.failure(LocationError.permissionDenied))

        @unknown default:
            finish(.failure(LocationError.locationUnavailable))
        }
    }

    func locationManagerDidChangeAuthorization(
        _ manager: CLLocationManager
    ) {
        guard completion != nil else { return }

        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            manager.startUpdatingLocation()

        case .restricted, .denied:
            finish(.failure(LocationError.permissionDenied))

        default:
            break
        }
    }

    func locationManager(
        _ manager: CLLocationManager,
        didUpdateLocations locations: [CLLocation]
    ) {
        guard completion != nil else { return }

        guard let location = locations.last else { return }

        let age = Date().timeIntervalSince(location.timestamp)

        guard CLLocationCoordinate2DIsValid(location.coordinate),
              location.horizontalAccuracy.isFinite,
              location.horizontalAccuracy >= 0,
              age >= -5,
              age <= 30 else {
            return
        }

        finish(.success(location))
    }

    func locationManager(
        _ manager: CLLocationManager,
        didFailWithError error: Error
    ) {
        if let locationError = error as? CLError,
           locationError.code == .locationUnknown {
            return
        }

        finish(.failure(error))
    }

    func cancel() {
        precondition(Thread.isMainThread)
        finish(.failure(LocationError.cancelled))
    }

    private func finish(
        _ result: Result<CLLocation, Error>
    ) {
        timeout?.cancel()
        timeout = nil

        manager.stopUpdatingLocation()

        let callback = completion
        completion = nil

        callback?(result)
    }
}
