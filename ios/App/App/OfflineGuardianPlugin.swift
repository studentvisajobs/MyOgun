import Foundation
import Capacitor
import WebKit

private final class GuardianRequestDelegate:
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

@objc(OfflineGuardianPlugin)
public class OfflineGuardianPlugin:
    CAPPlugin, CAPBridgedPlugin {

    public let identifier = "OfflineGuardianPlugin"
    public let jsName = "OfflineGuardian"

    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(
            name: "saveContacts",
            returnType: CAPPluginReturnPromise
        ),
        CAPPluginMethod(
            name: "getStatus",
            returnType: CAPPluginReturnPromise
        ),
        CAPPluginMethod(
            name: "clearContacts",
            returnType: CAPPluginReturnPromise
        )
    ]

    private struct GuardianResponse: Decodable {
        let success: Bool
        let userId: String
        let savedAt: String
        let contacts: [OfflineGuardianContact]
    }

    private var generation: UInt64 = 0

    private var activeTask: URLSessionDataTask?

    private var activeCall: CAPPluginCall?

    private let requestDelegate =
        GuardianRequestDelegate()

    private lazy var session: URLSession = {

        let config = URLSessionConfiguration.ephemeral

        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCache = nil

        config.requestCachePolicy =
            .reloadIgnoringLocalCacheData

        config.timeoutIntervalForRequest = 10
        config.timeoutIntervalForResource = 15

        return URLSession(
            configuration: config,
            delegate: requestDelegate,
            delegateQueue: nil
        )
    }()

    private var cookieStore: WKHTTPCookieStore? {
        bridge?.webView?
            .configuration
            .websiteDataStore
            .httpCookieStore
    }

    private func invalidateRequest() {

        generation &+= 1

        activeTask?.cancel()
        activeTask = nil

        activeCall?.reject(
            "Guardian synchronisation cancelled."
        )

        activeCall = nil
    }

    private func finish(
        _ call: CAPPluginCall,
        error: String? = nil,
        count: Int = 0
    ) {

        activeTask = nil
        activeCall = nil

        if let error = error {
            call.reject(error)
        } else {
            call.resolve([
                "success": true,
                "count": count
            ])
        }
    }

    @objc public func saveContacts(
        _ call: CAPPluginCall
    ) {

        DispatchQueue.main.async {

            guard let store = self.cookieStore else {
                call.reject("Session unavailable.")
                return
            }

            self.invalidateRequest()

            let requestGeneration = self.generation

            self.activeCall = call

            OfflineGuardianSession.current(
                cookieStore: store
            ) { snapshot in

                guard requestGeneration ==
                      self.generation else {
                    return
                }

                guard let snapshot = snapshot else {

                    do {
                        try OfflineGuardianStore.clear()
                    } catch {
                        self.finish(
                            call,
                            error: "Guardian cleanup failed."
                        )
                        return
                    }

                    self.finish(
                        call,
                        error: "Login required."
                    )

                    return
                }

                var request = URLRequest(
                    url: OfflineGuardianSession.endpoint
                )

                request.httpMethod = "GET"

                request.setValue(
                    snapshot.cookieHeader,
                    forHTTPHeaderField: "Cookie"
                )

                request.setValue(
                    "application/json",
                    forHTTPHeaderField: "Accept"
                )

                self.activeTask = self.session.dataTask(
                    with: request
                ) { data, response, error in

                    DispatchQueue.main.async {

                        guard requestGeneration ==
                              self.generation else {
                            return
                        }

                        guard error == nil,
                              let http =
                                response as? HTTPURLResponse else {

                            self.finish(
                                call,
                                error: "Guardian service unavailable."
                            )

                            return
                        }

                        OfflineGuardianSession.current(
                            cookieStore: store
                        ) { current in

                            guard requestGeneration ==
                                  self.generation else {
                                return
                            }

                            guard OfflineGuardianSession.matches(
                                snapshot.fingerprint,
                                current?.fingerprint
                            ) else {

                                self.finish(
                                    call,
                                    error: "Session changed."
                                )

                                return
                            }

                            if http.statusCode == 401 ||
                               http.statusCode == 403 {

                                do {
                                    try OfflineGuardianStore.clear()
                                } catch {
                                    self.finish(
                                        call,
                                        error: "Guardian cleanup failed."
                                    )
                                    return
                                }

                                self.finish(
                                    call,
                                    error: "Session expired."
                                )

                                return
                            }

                            guard http.statusCode == 200,
                                  http.url ==
                                    OfflineGuardianSession.endpoint,
                                  http.mimeType == "application/json",
                                  let data = data,
                                  data.count <= 262144 else {

                                self.finish(
                                    call,
                                    error: "Invalid guardian response."
                                )

                                return
                            }

                            do {

                                let result = try JSONDecoder()
                                    .decode(
                                        GuardianResponse.self,
                                        from: data
                                    )

                                guard result.success,
                                      result.contacts.count <= 100 else {

                                    self.finish(
                                        call,
                                        error: "Invalid guardian contacts."
                                    )

                                    return
                                }

                                let formatter =
                                    ISO8601DateFormatter()

                                formatter.formatOptions = [
                                    .withInternetDateTime,
                                    .withFractionalSeconds
                                ]

                                guard let savedAt =
                                    formatter.date(
                                        from: result.savedAt
                                    ) else {

                                    self.finish(
                                        call,
                                        error: "Invalid guardian timestamp."
                                    )

                                    return
                                }

                                let record = OfflineGuardianRecord(
                                    userId: result.userId,
                                    sessionFingerprint:
                                        snapshot.fingerprint,
                                    savedAt: savedAt,
                                    contacts: result.contacts
                                )

                                try OfflineGuardianStore.save(
                                    record,
                                    currentFingerprint:
                                        snapshot.fingerprint
                                )

                                self.finish(
                                    call,
                                    count: result.contacts.count
                                )

                            } catch {

                                self.finish(
                                    call,
                                    error: "Secure guardian storage failed."
                                )
                            }
                        }
                    }
                }

                self.activeTask?.resume()
            }
        }
    }

    @objc public func getStatus(
        _ call: CAPPluginCall
    ) {

        DispatchQueue.main.async {

            guard let userId = call.getString("userId"),
                  !userId.isEmpty,
                  let store = self.cookieStore else {

                call.resolve(["configured": false])
                return
            }

            let requestGeneration = self.generation

            OfflineGuardianSession.current(
                cookieStore: store
            ) { snapshot in

                guard requestGeneration ==
                      self.generation,
                      let snapshot = snapshot else {

                    call.resolve(["configured": false])
                    return
                }

                do {

                    guard let record =
                        try OfflineGuardianStore.load(
                            currentFingerprint:
                                snapshot.fingerprint
                        ),
                        record.userId == userId else {

                        call.resolve(["configured": false])
                        return
                    }

                    call.resolve([
                        "configured": !record.contacts.isEmpty,
                        "count": record.contacts.count,
                        "savedAt":
                            record.savedAt.timeIntervalSince1970 * 1000
                    ])

                } catch {
                    call.reject(
                        "Secure guardian status unavailable."
                    )
                }
            }
        }
    }

    @objc public func clearContacts(
        _ call: CAPPluginCall
    ) {

        DispatchQueue.main.async {

            self.invalidateRequest()

            do {

                try OfflineGuardianStore.clear()

                call.resolve(["success": true])

            } catch {

                call.reject(
                    "Secure guardian cleanup failed."
                )
            }
        }
    }
}
