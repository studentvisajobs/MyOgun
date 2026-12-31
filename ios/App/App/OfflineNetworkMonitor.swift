import Foundation
import Network

private final class HealthRequestDelegate:
    NSObject, URLSessionTaskDelegate {

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }
}

final class OfflineNetworkMonitor {

    enum State: Equatable {
        case checking
        case online
        case noInternet
        case serverUnavailable
    }

    private struct HealthResponse: Decodable {
        let service: String
        let status: String
    }

    private static let healthURL = URL(
        string: "https://www.myogun.com/api/health"
    )!

    private let queue = DispatchQueue(
        label: "com.myogun.network-monitor"
    )

    private var monitor: NWPathMonitor?
    private var timer: Timer?
    private var activeTask: URLSessionDataTask?

    private var generation: UInt64 = 0
    private var consecutiveFailures = 0
    private var networkAvailable = false
    private var pathKnown = false
    private var running = false

    private let requestDelegate =
        HealthRequestDelegate()

    private lazy var session: URLSession = {

        let configuration =
            URLSessionConfiguration.ephemeral

        configuration.timeoutIntervalForRequest = 5
        configuration.timeoutIntervalForResource = 12
        configuration.httpShouldSetCookies = false
        configuration.httpCookieStorage = nil
        configuration.urlCache = nil

        configuration.requestCachePolicy =
            .reloadIgnoringLocalCacheData

        return URLSession(
            configuration: configuration,
            delegate: requestDelegate,
            delegateQueue: nil
        )
    }()

    private(set) var state: State = .checking

    var onStateChanged: ((State) -> Void)?

    private var recoveryCompletion:
        ((Bool) -> Void)?

    func start() {

        precondition(Thread.isMainThread)

        guard !running else { return }

        running = true
        generation &+= 1

        consecutiveFailures = 0
        networkAvailable = false
        pathKnown = false

        publish(.checking)

        let currentGeneration = generation

        let pathMonitor = NWPathMonitor()

        monitor = pathMonitor

        pathMonitor.pathUpdateHandler = {
            [weak self] path in

            DispatchQueue.main.async {

                guard let self = self,
                      self.running,
                      currentGeneration ==
                        self.generation else {
                    return
                }

                self.handlePath(
                    available: path.status == .satisfied
                )
            }
        }

        pathMonitor.start(queue: queue)
    }

    func stop() {

        precondition(Thread.isMainThread)

        running = false
        generation &+= 1

        monitor?.cancel()
        monitor = nil

        timer?.invalidate()
        timer = nil

        activeTask?.cancel()
        activeTask = nil

        networkAvailable = false
        pathKnown = false

        completeRecovery(false)
    }

    private func handlePath(available: Bool) {

        let changed =
            !pathKnown || networkAvailable != available

        pathKnown = true
        networkAvailable = available

        guard changed else { return }

        timer?.invalidate()
        timer = nil

        activeTask?.cancel()
        activeTask = nil

        consecutiveFailures = 0

        guard available else {

            publish(.noInternet)
            completeRecovery(false)

            return
        }

        publish(.checking)

        checkServer()
    }

    private func publish(_ newState: State) {

        guard state != newState else { return }

        state = newState

        onStateChanged?(newState)
    }

    private func scheduleCheck(after seconds: TimeInterval) {

        timer?.invalidate()

        guard running, networkAvailable else {
            return
        }

        timer = Timer.scheduledTimer(
            withTimeInterval: seconds,
            repeats: false
        ) { [weak self] _ in

            self?.checkServer()
        }
    }

    private func checkServer() {

        guard running,
              networkAvailable,
              activeTask == nil else {
            return
        }

        timer?.invalidate()
        timer = nil

        let currentGeneration = generation

        var request = URLRequest(
            url: Self.healthURL
        )

        request.httpMethod = "GET"

        request.setValue(
            "application/json",
            forHTTPHeaderField: "Accept"
        )

        let requestID = UUID()

        activeRequestID = requestID

        let task = session.dataTask(
            with: request
        ) { [weak self] data, response, error in

            var healthy = false

            if error == nil,
               let http = response as? HTTPURLResponse,
               http.statusCode == 200,
               http.url == Self.healthURL,
               http.mimeType == "application/json",
               let data = data,
               data.count <= 4096,
               let result = try? JSONDecoder().decode(
                   HealthResponse.self,
                   from: data
               ) {

                healthy =
                    result.service == "myogun" &&
                    result.status == "healthy"
            }

            let verifiedHealthy = healthy

            DispatchQueue.main.async {

                guard let self = self,
                      self.running,
                      self.networkAvailable,
                      currentGeneration == self.generation,
                      self.activeRequestID == requestID else {
                    return
                }

                self.activeTask = nil
                self.activeRequestID = nil

                if verifiedHealthy {

                    self.consecutiveFailures = 0

                    self.publish(.online)

                    self.completeRecovery(true)

                    self.scheduleCheck(after: 30)

                } else {

                    self.consecutiveFailures += 1

                    if self.consecutiveFailures >= 2 {

                        self.publish(.serverUnavailable)

                        self.scheduleCheck(after: 30)

                    } else {

                        self.scheduleCheck(after: 5)
                    }

                    self.completeRecovery(false)
                }
            }
        }

        activeTask = task

        task.resume()
    }

    private var activeRequestID: UUID?

    func verifyOnline(
        completion: @escaping (Bool) -> Void
    ) {

        precondition(Thread.isMainThread)

        guard running,
              pathKnown,
              networkAvailable,
              recoveryCompletion == nil else {

            completion(false)

            return
        }

        recoveryCompletion = completion

        timer?.invalidate()
        timer = nil

        activeRequestID = nil

        activeTask?.cancel()
        activeTask = nil

        checkServer()
    }

    private func completeRecovery(_ success: Bool) {

        let completion = recoveryCompletion

        recoveryCompletion = nil

        completion?(success)
    }

    deinit {

        monitor?.cancel()
        timer?.invalidate()
        activeTask?.cancel()
        session.invalidateAndCancel()
    }
}
