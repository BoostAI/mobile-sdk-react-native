//
//  RNBoostAIFileUpload.swift
//  BoostAI React Native
//
//  File upload for `sendFiles`.
//
//  This mirrors `ChatBackend.uploadFilesToAPI` (+ `dataToFormData` / `stringToFormData`) from
//  BoostAI iOS SDK 1.3.5, because that function is internal and cannot be called from here. Kept
//  the same: the `inline_download=true` field, the multipart field name `files`, the file-name
//  escaping, the `expiry` query parameter, the `Content-Type`/`Content-Length` headers, the response
//  decoding into `[File]`, and certificate pinning when `ChatBackend.isCertificatePinningEnabled`.
//  Deliberate differences: an unreadable file fails the call (the SDK silently skips it), each part's
//  Content-Type is the caller's/UTType MIME type (the SDK uses its extension table), and a failed
//  upload names the HTTP status in its error message.
//

import Foundation
import CommonCrypto
import UniformTypeIdentifiers
import BoostAI

enum RNBoostAIFileUpload {

    /// A file to upload: display name, MIME type and contents.
    struct Part: Equatable {
        let fileName: String
        let mimeType: String
        let data: Data
    }

    /// A JS `FileToSend` entry after validation; the file has not been read yet.
    struct Input: Equatable {
        let url: URL
        let fileName: String
        let mimeType: String
    }

    struct InputError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    static let defaultMimeType = "application/octet-stream"

    // MARK: - Input

    /// Validate one JS entry `{uri, name?, type?}` (`filename` / `mimeType` are accepted too, like
    /// Android). Throws `InputError` for anything that is not a local file reference.
    static func input(from entry: Any, index: Int) throws -> Input {
        guard let dict = entry as? [String: Any] else {
            throw InputError(message: "File entry \(index) is not an object")
        }
        guard let uri = nonBlankString(dict["uri"]) else {
            throw InputError(message: "File entry \(index) is missing 'uri'")
        }
        guard let url = fileURL(from: uri) else {
            throw InputError(message: "File entry \(index): unsupported uri '\(uri)' (expected a file:// URI or an absolute path)")
        }
        let name = fileName(for: url, provided: nonBlankString(dict["name"]) ?? nonBlankString(dict["filename"]))
        let type = mimeType(forFileName: name, provided: nonBlankString(dict["type"]) ?? nonBlankString(dict["mimeType"]))
        return Input(url: url, fileName: name, mimeType: type)
    }

    /// `file://` URIs and absolute paths; anything else (http, content, relative paths) is rejected.
    static func fileURL(from uri: String) -> URL? {
        if uri.hasPrefix("/") {
            return URL(fileURLWithPath: uri)
        }
        guard let url = URL(string: uri), url.isFileURL, !url.path.isEmpty else { return nil }
        return url
    }

    /// The provided name, else the URI's last path component (percent-decoded), else `file`. Path
    /// separators are replaced (as on Android): the name is user-controlled and only a display name.
    static func fileName(for url: URL, provided: String?) -> String {
        let raw = provided ?? url.lastPathComponent
        let name = raw.isEmpty || raw == "/" ? "file" : raw
        return name.replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "\\", with: "_")
    }

    /// The provided type, else the type registered for the file extension, else octet-stream.
    static func mimeType(forFileName fileName: String, provided: String?) -> String {
        if let provided = provided { return provided }
        let ext = (fileName as NSString).pathExtension
        guard !ext.isEmpty, let type = UTType(filenameExtension: ext)?.preferredMIMEType else {
            return defaultMimeType
        }
        return type
    }

    private static func nonBlankString(_ value: Any?) -> String? {
        guard let string = value as? String,
              !string.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return string
    }

    // MARK: - Request (SDK 1.3.5 `uploadFilesToAPI`)

    /// `?expiry=<seconds>` replaces the endpoint's query, exactly as the SDK does.
    static func uploadURL(endpoint: URL, fileExpirationSeconds: Int?) -> URL {
        guard let seconds = fileExpirationSeconds else { return endpoint }
        var components = URLComponents(url: endpoint, resolvingAgainstBaseURL: false)
        components?.queryItems = [URLQueryItem(name: "expiry", value: "\(seconds)")]
        return components?.url ?? endpoint
    }

    static func request(endpoint: URL, fileExpirationSeconds: Int?, parts: [Part],
                        boundary: String = UUID().uuidString) -> URLRequest {
        let body = multipartBody(parts: parts, boundary: boundary)
        var request = URLRequest(url: uploadURL(endpoint: endpoint, fileExpirationSeconds: fileExpirationSeconds))
        request.httpMethod = "POST"
        request.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        request.addValue(String(body.count), forHTTPHeaderField: "Content-Length")
        request.httpBody = body
        return request
    }

    static func multipartBody(parts: [Part], boundary: String) -> Data {
        var body = fieldPart(name: "inline_download", value: "true", boundary: boundary)
        for part in parts {
            body.append(filePart(part, boundary: boundary))
        }
        body.append(Data("--\(boundary)--\r\n".utf8))
        return body
    }

    /// SDK `dataToFormData`.
    static func filePart(_ part: Part, boundary: String) -> Data {
        var data = Data("--\(boundary)\r\n".utf8)
        data.append(Data("Content-Disposition: form-data; name=\"files\"; filename=\"\(escapedFileName(part.fileName))\"\r\n".utf8))
        data.append(Data("Content-Type: \(part.mimeType)\r\n".utf8))
        data.append(Data("\r\n".utf8))
        data.append(part.data)
        data.append(Data("\r\n".utf8))
        return data
    }

    /// SDK `stringToFormData`.
    static func fieldPart(name: String, value: String, boundary: String) -> Data {
        var data = Data("--\(boundary)\r\n".utf8)
        data.append(Data("Content-Disposition: form-data; name=\"\(name)\"\r\n".utf8))
        data.append(Data("Content-Type: text/plain; charset=UTF-8\r\n".utf8))
        data.append(Data("\r\n".utf8))
        data.append(Data(value.utf8))
        data.append(Data("\r\n".utf8))
        return data
    }

    /// A quote or line break would end the header and corrupt the body; the SDK strips them.
    static func escapedFileName(_ fileName: String) -> String {
        return fileName
            .replacingOccurrences(of: "\"", with: "")
            .replacingOccurrences(of: "\r", with: "")
            .replacingOccurrences(of: "\n", with: "")
    }

    // MARK: - Response

    /// `{"files": [{"filename", "mimeType", "url"}]}` → `[File]`; entries missing a field are skipped.
    /// Nil when nothing usable came back (the SDK then fails with "No files found in response").
    static func uploadedFiles(from data: Data?) -> [File]? {
        guard let data = data,
              let wrapper = try? JSONSerialization.jsonObject(with: data, options: .allowFragments) as? [String: Any],
              let entries = wrapper["files"] as? [[String: Any]] else { return nil }
        let files = entries.compactMap { dict -> File? in
            guard let filename = dict["filename"] as? String,
                  let mimeType = dict["mimeType"] as? String,
                  let url = dict["url"] as? String else { return nil }
            return File(filename: filename, mimetype: mimeType, url: url)
        }
        return files.isEmpty ? nil : files
    }

    static func noFilesMessage(statusCode: Int?) -> String {
        guard let statusCode = statusCode, !(200...299).contains(statusCode) else {
            return "No files found in response"
        }
        return "No files found in response (HTTP \(statusCode))"
    }

    // MARK: - Transport

    /// Upload on a session configured like `ChatBackend`'s: `URLSession.shared`, or a pinning session
    /// when certificate pinning is enabled. `completion` runs on a URLSession queue.
    static func upload(_ request: URLRequest, pinning: Bool,
                       completion: @escaping (Data?, URLResponse?, Error?) -> Void) {
        let session = pinning
            ? URLSession(configuration: .default, delegate: RNBoostAIPinningDelegate(), delegateQueue: nil)
            : URLSession.shared
        session.dataTask(with: request, completionHandler: completion).resume()
        if session !== URLSession.shared {
            // Releases the delegate once the task is done.
            session.finishTasksAndInvalidate()
        }
    }
}

/// Copy of the SDK 1.3.5 `URLSessionPinningDelegate` (internal). Pins the root CA of the chain by
/// the SDK's hash: SHA-256 over an RSA-2048 SPKI header followed by the certificate's DER bytes.
/// Keep the hashes in sync with the SDK.
final class RNBoostAIPinningDelegate: NSObject, URLSessionDelegate {

    private static let pinnedCertificateHashes: Set<String> = [
        "LlrVljiqk5ZEfsC1ItTymp603detugMezt9AqyPa52g=", // Amazon Root CA 1
        "yg/aNKQno55MIpzRK73vlrfViZVLtygkdUswD4TLor0=", // Amazon Root CA 2
        "Sog2HYnR5Obf0YaYfPgO3ijCbbB69xeSOkZa8NeT9Nc=", // Amazon Root CA 3
        "M2JnfiPkZTh9dazqcmEcucCmAk9QFLkF3S5UMfAnSFY=", // Amazon Root CA 4
        "h6QLZxZtXyDd/wmZh+HepUC71JOODXmiZ24xwZydOE8=", // Starfield Services Root Certificate Authority - G2
    ]

    private static let rsa2048Asn1Header: [UInt8] = [
        0x30, 0x82, 0x01, 0x22, 0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86, 0x48, 0x86,
        0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00, 0x03, 0x82, 0x01, 0x0f, 0x00,
    ]

    func urlSession(_ session: URLSession,
                    didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        // Only server trust is ours to answer (proxy auth, client certificates fall through).
        guard challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust else {
            completionHandler(.performDefaultHandling, nil)
            return
        }
        guard let serverTrust = challenge.protectionSpace.serverTrust else {
            completionHandler(.cancelAuthenticationChallenge, nil)
            return
        }

        SecTrustSetPolicies(serverTrust, SecPolicyCreateSSL(true, challenge.protectionSpace.host as CFString))
        if SecTrustEvaluateWithError(serverTrust, nil),
           let root = (SecTrustCopyCertificateChain(serverTrust) as? [SecCertificate])?.last,
           Self.pinnedCertificateHashes.contains(Self.hash(SecCertificateCopyData(root) as Data)) {
            completionHandler(.useCredential, URLCredential(trust: serverTrust))
            return
        }
        completionHandler(.cancelAuthenticationChallenge, nil)
    }

    static func hash(_ certificateData: Data) -> String {
        var keyWithHeader = Data(rsa2048Asn1Header)
        keyWithHeader.append(certificateData)
        var digest = [UInt8](repeating: 0, count: Int(CC_SHA256_DIGEST_LENGTH))
        keyWithHeader.withUnsafeBytes {
            _ = CC_SHA256($0.baseAddress, CC_LONG(keyWithHeader.count), &digest)
        }
        return Data(digest).base64EncodedString()
    }
}
