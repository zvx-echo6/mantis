// SPDX-License-Identifier: GPL-3.0-or-later
// Fail closed if the team cannot see exactly one MANTIS record or the build number is in use.
import CryptoKit
import Foundation

enum CheckError: Error { case configuration, response, record, version }

let bundleID = "com.echo6.mantis"
let api = "https://api.appstoreconnect.apple.com"
let variables = ProcessInfo.processInfo.environment

func base64URL(_ data: Data) -> String {
    data.base64EncodedString()
        .replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_")
        .replacingOccurrences(of: "=", with: "")
}

func token() throws -> String {
    guard let encoded = variables["ASC_KEY_P8_B64"],
          let data = Data(base64Encoded: encoded, options: .ignoreUnknownCharacters),
          let pem = String(data: data, encoding: .utf8),
          let keyID = variables["ASC_KEY_ID"], !keyID.isEmpty,
          let issuer = variables["ASC_ISSUER_ID"], UUID(uuidString: issuer) != nil
    else { throw CheckError.configuration }
    let key = try P256.Signing.PrivateKey(pemRepresentation: pem)
    let now = Int(Date().timeIntervalSince1970)
    let header = try JSONSerialization.data(withJSONObject: ["alg": "ES256", "typ": "JWT", "kid": keyID])
    let payload = try JSONSerialization.data(withJSONObject: [
        "iss": issuer, "iat": now, "exp": now + 300, "aud": "appstoreconnect-v1"
    ] as [String: Any])
    let message = base64URL(header) + "." + base64URL(payload)
    let signature = try key.signature(for: Data(message.utf8))
    return message + "." + base64URL(signature.rawRepresentation)
}

struct Page: Decodable {
    struct Record: Decodable {
        struct Attributes: Decodable { let bundleId: String?; let version: String? }
        let id: String
        let attributes: Attributes
    }
    struct Links: Decodable { let next: String? }
    let data: [Record]
    let links: Links
}

final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URL,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

func page(_ address: String, path: String) async throws -> Page {
    guard let url = URL(string: address), url.scheme == "https", url.host == "api.appstoreconnect.apple.com",
          url.port == nil, url.user == nil, url.password == nil, url.path == path else {
        throw CheckError.response
    }
    var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
    request.setValue("Bearer " + (try token()), forHTTPHeaderField: "Authorization")
    let session = URLSession(configuration: .ephemeral)
    defer { session.invalidateAndCancel() }
    let (data, response) = try await session.data(for: request, delegate: NoRedirect())
    guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw CheckError.response }
    return try JSONDecoder().decode(Page.self, from: data)
}

func preflight() async throws {
    guard let proposed = Int(variables["BUILD_NUMBER"] ?? ""), (1...9999).contains(proposed)
    else { throw CheckError.configuration }
    let apps = try await page(api + "/v1/apps?filter%5BbundleId%5D=" + bundleID, path: "/v1/apps")
    guard apps.links.next == nil, apps.data.count == 1, let app = apps.data.first,
          app.attributes.bundleId == bundleID, UInt64(app.id) != nil else { throw CheckError.record }
    var next: String? = api + "/v1/builds?filter%5Bapp%5D=" + app.id + "&fields%5Bbuilds%5D=version&limit=200"
    var visited = Set<String>()
    while let address = next {
        guard visited.insert(address).inserted else { throw CheckError.response }
        let builds = try await page(address, path: "/v1/builds")
        for build in builds.data {
            guard let version = build.attributes.version,
                  let prefix = version.split(separator: ".").first,
                  let current = Int(prefix), current < proposed else { throw CheckError.version }
        }
        next = builds.links.next
    }
}

do {
    try await preflight()
    print("Confirmed the MANTIS app record and a new build number.")
} catch CheckError.version {
    print("::error::Use a higher integer build number than all previous MANTIS builds.")
    exit(1)
} catch {
    print("::error::Check the MANTIS App Store Connect record, team API credentials and app access.")
    exit(1)
}
