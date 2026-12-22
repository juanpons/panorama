package panorama.app

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Where connections reach the phone: `http://<address>:<port>/mcp` for each address of the phone
 * a connection may reach, the Wi-Fi's first, then a VPN's such as Tailscale's, then any other; never
 * the loopback, nor the mobile network's, which no connection at home reaches.
 */
object Addresses {
    /** The phone's addresses, in the order [ordered] gives; empty when it has none. */
    fun found(): List<String> {
        val pairs = ArrayList<Pair<String, String>>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()
        for (nic in interfaces) {
            if (runCatching { !nic.isUp || nic.isLoopback }.getOrDefault(true)) continue
            for (address in nic.inetAddresses.toList()) {
                if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                    pairs.add(nic.name to address.hostAddress.orEmpty())
                }
            }
        }
        return ordered(pairs)
    }

    /** `(interface, address)` pairs as the addresses to show, best first. */
    fun ordered(found: List<Pair<String, String>>): List<String> =
        found
            .filter { (name, address) -> address.isNotEmpty() && !name.startsWith("rmnet") && !name.startsWith("ccmni") && !name.startsWith("dummy") }
            .sortedBy { (name, _) ->
                when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("tun") || name.startsWith("tailscale") -> 1
                    else -> 2
                }
            }
            .map { it.second }
            .distinct()

    /** The endpoint at an address and a port, as a connection is given it. */
    fun endpoint(address: String, port: Int) = "http://$address:$port/mcp"
}
