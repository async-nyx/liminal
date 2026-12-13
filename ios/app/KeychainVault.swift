import Foundation
import Security
import LiminalKit

/// Liminal hardening (Phase 3.1, F-07): the app's secrets (the connected server's password, token and
/// headers, the AI key, the PIN hashes) live in the Keychain, not in the JSON files under Application
/// Support. Installed into the Kotlin side (`Secrets.vault`) before the Store opens its files.
///
/// Items are generic passwords of one service, accessible after the first unlock since the device
/// started, on this device only: never synced to iCloud Keychain, never restored from a backup onto
/// another device. Nothing secret is logged.
final class KeychainVault: NSObject, SecretVault {
    private let service = "app.liminal.secrets"

    private func base(_ key: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecAttrSynchronizable as String: kCFBooleanFalse as Any,
        ]
    }

    func read(key: String) -> String? {
        var query = base(key)
        query[kSecReturnData as String] = kCFBooleanTrue
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func write(key: String, value: String?) -> Bool {
        guard let value, !value.isEmpty else {
            let status = SecItemDelete(base(key) as CFDictionary)
            return status == errSecSuccess || status == errSecItemNotFound
        }
        let data = Data(value.utf8)
        let attrs: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(base(key) as CFDictionary, attrs as CFDictionary)
        if status == errSecSuccess { return true }
        guard status == errSecItemNotFound else { return false }
        var add = base(key)
        add.merge(attrs) { _, new in new }
        return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
    }
}
