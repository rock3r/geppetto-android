// SPDX-License-Identifier: Apache-2.0
// The addresses that reach this Mac, so that a phone paired at home finds it from another network.
import Darwin
import Foundation

public enum NetworkAddresses {
    public struct Address: Hashable {
        public let address: String
        /// Through a VPN such as Tailscale, so it can work from other networks.
        public let vpn: Bool

        public init(address: String, vpn: Bool) {
            self.address = address
            self.vpn = vpn
        }
    }

    /// More than a Mac needs. It keeps the answer small if some program makes many interfaces.
    static let limit = 16

    /// The answer to `addresses.list`, the VPN ones first.
    public static func json() -> JSON {
        ["addresses": list().map { ["address": $0.address, "vpn": $0.vpn] as JSON }]
    }

    static func list() -> [Address] {
        var first: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&first) == 0 else { return [] }
        defer { freeifaddrs(first) }
        var found = [Address]()
        var next = first
        while let current = next {
            next = current.pointee.ifa_next
            guard Int32(current.pointee.ifa_flags) & IFF_UP != 0, let socketAddress = current.pointee.ifa_addr else { continue }
            let family = Int32(socketAddress.pointee.sa_family)
            guard family == AF_INET || family == AF_INET6 else { continue }
            var text = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(socketAddress, socklen_t(socketAddress.pointee.sa_len), &text, socklen_t(text.count), nil, 0, NI_NUMERICHOST) == 0 else { continue }
            guard let address = usable(interface: String(cString: current.pointee.ifa_name), address: String(cString: text)) else { continue }
            if !found.contains(address) { found.append(address) }
        }
        return Array((found.filter(\.vpn) + found.filter { !$0.vpn }).prefix(limit))
    }

    /// The address as a phone can use it, or `nil` if it only works on this Mac or this link.
    static func usable(interface: String, address: String) -> Address? {
        let vpn = ["utun", "ipsec", "ppp", "tun", "wg"].contains { interface.hasPrefix($0) }
        // Other interfaces belong to virtual machines, AirDrop and the like.
        guard vpn || interface == "bridge0" || ["en", "bond", "vlan"].contains(where: { interface.hasPrefix($0) }) else { return nil }
        if address.contains(":") {
            // On the local network a Mac has many IPv6 addresses, and they change. A VPN's stays.
            guard vpn, !address.lowercased().hasPrefix("fe80") else { return nil }
        } else {
            guard !address.hasPrefix("169.254."), !address.hasPrefix("127.") else { return nil }
        }
        return Address(address: address, vpn: vpn)
    }
}
