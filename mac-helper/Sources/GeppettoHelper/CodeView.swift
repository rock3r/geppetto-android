// SPDX-License-Identifier: Apache-2.0
import AppKit

/// What the pairing window shows: the code as a picture to scan, and as digits to type.
final class CodeView: NSStackView {
    static let pictureSize: CGFloat = 220
    private let picture = NSImageView()
    private let digits = NSTextField(labelWithString: "")
    private let orType = NSTextField(labelWithString: "Or type this when Geppetto asks for it:")

    init(target: AnyObject, stop: Selector) {
        super.init(frame: .zero)
        let title = NSTextField(wrappingLabelWithString: "On your phone, open Geppetto, choose Add a Mac, and then Scan a code.")
        title.alignment = .center
        title.preferredMaxLayoutWidth = 300
        picture.imageScaling = .scaleProportionallyUpOrDown
        picture.setAccessibilityLabel("A code to scan with Geppetto on your phone")
        NSLayoutConstraint.activate([
            title.widthAnchor.constraint(equalToConstant: 300),
            widthAnchor.constraint(equalToConstant: 348),
            picture.widthAnchor.constraint(equalToConstant: Self.pictureSize),
            picture.heightAnchor.constraint(equalToConstant: Self.pictureSize),
        ])
        digits.font = .monospacedDigitSystemFont(ofSize: 40, weight: .semibold)
        digits.alignment = .center
        for view in [title, picture, orType, digits, NSButton(title: "Stop Pairing", target: target, action: stop)] { addArrangedSubview(view) }
        orientation = .vertical
        spacing = 10
        edgeInsets = NSEdgeInsets(top: 16, left: 24, bottom: 16, right: 24)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    func show(code: String, picture image: CGImage?) {
        digits.stringValue = code
        picture.image = image.map { NSImage(cgImage: $0, size: NSSize(width: Self.pictureSize, height: Self.pictureSize)) }
        picture.isHidden = image == nil
    }
}
