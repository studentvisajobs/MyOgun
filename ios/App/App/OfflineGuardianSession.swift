import Foundation
import WebKit

enum OfflineGuardianSession {

    static let endpoint = URL(
        string: "https://www.myogun.com/api/guardian/offline-contacts"
    )!

    private static let cookieName = "myogun_user_id"

    struct Snapshot {
        let cookieHeader: String
        let fingerprint: String
    }

    static func current(
        cookieStore: WKHTTPCookieStore,
        completion: @escaping (Snapshot?) -> Void
    ) {

        cookieStore.getAllCookies { cookies in

            let now = Date()

            let matches = cookies.filter { cookie in

                guard cookie.name == cookieName,
                      cookie.isSecure else {
                    return false
                }

                let domain = cookie.domain.lowercased()

                guard domain == "www.myogun.com" ||
                      domain == ".myogun.com" ||
                      domain == "myogun.com" else {
                    return false
                }

                let requestPath = endpoint.path

                let pathMatches =
                    requestPath == cookie.path ||
                    requestPath.hasPrefix(
                        cookie.path.hasSuffix("/")
                            ? cookie.path
                            : cookie.path + "/"
                    )

                guard pathMatches else {
                    return false
                }

                if let expiry = cookie.expiresDate,
                   expiry <= now {
                    return false
                }

                return true
            }

            guard matches.count == 1,
                  let cookie = matches.first,
                  cookie.value.range(
                      of: "^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$",
                      options: .regularExpression
                  ) != nil,
                  let fingerprint =
                      OfflineGuardianStore.fingerprint(
                          token: cookie.value
                      ) else {

                DispatchQueue.main.async {
                    completion(nil)
                }

                return
            }

            let snapshot = Snapshot(
                cookieHeader: "\(cookieName)=\(cookie.value)",
                fingerprint: fingerprint
            )

            DispatchQueue.main.async {
                completion(snapshot)
            }
        }
    }

    static func matches(
        _ first: String?,
        _ second: String?
    ) -> Bool {

        guard let first = first,
              let second = second,
              let firstData = Data(base64Encoded: first),
              let secondData = Data(base64Encoded: second),
              firstData.count == 32,
              secondData.count == 32 else {
            return false
        }

        var difference: UInt8 = 0

        for (left, right) in zip(firstData, secondData) {
            difference |= left ^ right
        }

        return difference == 0
    }
}
