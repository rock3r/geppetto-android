// SPDX-License-Identifier: Apache-2.0
// The picture that adds this Mac to Geppetto: a QR code with what the phone would have to be told by hand.
import CoreImage
import CoreImage.CIFilterBuiltins

public enum MacCode {
    /// Fewer than `NetworkAddresses.limit`, because each one makes the picture finer and harder to scan.
    static let maxAddresses = 6

    /// Who this Mac is, where it is, and the pairing code that shows next to the picture anyway. Never a password.
    public static func text(info: HelperInfo, helperID: String, pairingCode: String) -> String? {
        text(info: info, helperID: helperID, pairingCode: pairingCode, addresses: NetworkAddresses.list())
    }

    static func text(info: HelperInfo, helperID: String, pairingCode: String, addresses: [NetworkAddresses.Address]) -> String? {
        // Room for both kinds: the ones at home, and the ones that work from elsewhere.
        let vpn = addresses.filter(\.vpn).prefix(maxAddresses / 2)
        let local = addresses.filter { !$0.vpn }.prefix(maxAddresses - vpn.count)
        let code: JSON = [
            "geppetto": 1, "name": info.computerName, "user": info.userName, "model": info.model, "id": helperID, "code": pairingCode,
            "addresses": (Array(local) + Array(vpn)).map { ["address": $0.address, "vpn": $0.vpn] as JSON },
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: code, options: [.sortedKeys, .withoutEscapingSlashes]) else { return nil }
        return String(decoding: data, as: UTF8.self)
    }

    /// The QR code, `size` pixels wide at least, with the white border that scanners need.
    public static func image(_ text: String, size: CGFloat) -> CGImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "L"
        guard let code = filter.outputImage else { return nil }
        let border: CGFloat = 4
        let whole = code.extent.insetBy(dx: -border, dy: -border)
        // Whole steps keep the squares sharp.
        let scale = max(1, (size / whole.width).rounded(.up))
        let picture = code.composited(over: CIImage(color: .white).cropped(to: whole)).transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        return CIContext().createCGImage(picture, from: picture.extent)
    }
}
