package ru.pult.pc.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.Optional;

/** Сведения о сервере и актуальные адреса (docs/protocol.md, разделы 4.1, 4.2, 6). */
public final class ServerInfo {

    public static final String APP_VERSION = "1.0.0";

    private ServerInfo() {
    }

    /** Адрес ПК в локальной сети: первый не-loopback IPv4 активного интерфейса. */
    public static Optional<String> localIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return Optional.of(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Блок addresses для ответов pair и auth. host — домашний IPv4,
     * tailscaleHost — DNS-имя в tailnet (или null, если Tailscale не в сети).
     */
    public static ObjectNode addresses(ObjectMapper mapper, int port, TailscaleInfo tailscale) {
        ObjectNode node = mapper.createObjectNode();
        localIpv4().ifPresentOrElse(ip -> node.put("host", ip), () -> node.putNull("host"));
        tailscale.dnsName().ifPresentOrElse(name -> node.put("tailscaleHost", name),
                () -> node.putNull("tailscaleHost"));
        node.put("port", port);
        return node;
    }
}
