import Foundation
import Security
import CryptoKit

struct OfflineGuardianContact: Codable {
    let id: String
    let name: String
    let phone: String
}

struct OfflineGuardianRecord: Codable {
    let userId: String
    let sessionFingerprint: String
    let savedAt: Date
    let contacts: [OfflineGuardianContact]
}

enum OfflineGuardianStoreError: Error {
    case invalidRecord
    case invalidSession
    case storageFailure(OSStatus)
}

enum OfflineGuardianStore {

    private static let service =
        "com.myogun.app.offline-guardians.v1"

    private static let account =
        "active-guardian-record"

    private static var query: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false
        ]
    }

    static func fingerprint(
        token: String
    ) -> String? {

        guard !token.isEmpty,
              token.utf8.count <= 8192 else {
            return nil
        }

        let digest = SHA256.hash(
            data: Data(token.utf8)
        )

        return Data(digest).base64EncodedString()
    }

    private static func valid(
        _ record: OfflineGuardianRecord
    ) -> Bool {

        guard !record.userId.isEmpty,
              record.userId.count <= 256,
              Data(base64Encoded: record.sessionFingerprint)?.count == 32,
              record.contacts.count <= 100,
              record.savedAt.timeIntervalSinceNow <= 60 else {
            return false
        }

        return record.contacts.allSatisfy { contact in
            !contact.id.isEmpty &&
            contact.id.count <= 256 &&
            !contact.name.isEmpty &&
            contact.name.count <= 256 &&
            contact.phone.range(
                of: "^\\+[1-9][0-9]{6,14}$",
                options: .regularExpression
            ) != nil
        }
    }

    static func save(
        _ record: OfflineGuardianRecord,
        currentFingerprint: String
    ) throws {

        guard record.sessionFingerprint ==
              currentFingerprint else {
            throw OfflineGuardianStoreError.invalidSession
        }

        guard valid(record) else {
            throw OfflineGuardianStoreError.invalidRecord
        }

        let data = try JSONEncoder().encode(record)

        guard data.count <= 131072 else {
            throw OfflineGuardianStoreError.invalidRecord
        }

        let attributes: [String: Any] = [
            kSecValueData as String: data
        ]

        let updateStatus = SecItemUpdate(
            query as CFDictionary,
            attributes as CFDictionary
        )

        if updateStatus == errSecSuccess {
            return
        }

        guard updateStatus == errSecItemNotFound else {
            throw OfflineGuardianStoreError.storageFailure(
                updateStatus
            )
        }

        var item = query

        item[kSecValueData as String] = data

        item[kSecAttrAccessible as String] =
            kSecAttrAccessibleWhenUnlockedThisDeviceOnly

        let status = SecItemAdd(
            item as CFDictionary,
            nil
        )

        guard status == errSecSuccess else {
            throw OfflineGuardianStoreError.storageFailure(
                status
            )
        }
    }

    static func load(
        currentFingerprint: String
    ) throws -> OfflineGuardianRecord? {

        var request = query

        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] =
            kSecMatchLimitOne

        var result: CFTypeRef?

        let status = SecItemCopyMatching(
            request as CFDictionary,
            &result
        )

        if status == errSecItemNotFound {
            return nil
        }

        guard status == errSecSuccess else {
            throw OfflineGuardianStoreError.storageFailure(
                status
            )
        }

        guard let data = result as? Data,
              data.count <= 131072 else {
            throw OfflineGuardianStoreError.invalidRecord
        }

        let record = try JSONDecoder().decode(
            OfflineGuardianRecord.self,
            from: data
        )

        guard valid(record) else {
            throw OfflineGuardianStoreError.invalidRecord
        }

        guard record.sessionFingerprint ==
              currentFingerprint else {
            return nil
        }

        return record
    }

    static func clear() throws {

        let status = SecItemDelete(
            query as CFDictionary
        )

        guard status == errSecSuccess ||
              status == errSecItemNotFound else {
            throw OfflineGuardianStoreError.storageFailure(
                status
            )
        }
    }
}
