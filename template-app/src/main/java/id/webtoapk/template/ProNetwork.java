package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kelompok network (8): penemuan NSD/mDNS, klien TCP, dan UDP. */
final class ProNetwork {
    private final ProBridge bridge;
    private final Activity act;

    private NsdManager.DiscoveryListener discoveryListener;
    private WifiManager.MulticastLock multicastLock;
    private final Map<String, Socket> tcpSockets = new HashMap<>();
    private final Map<String, OutputStream> tcpOutputs = new HashMap<>();
    private final Map<String, DatagramSocket> udpSockets = new HashMap<>();
    private final AtomicInteger connectionSeq = new AtomicInteger();

    ProNetwork(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    void destroy() {
        stopDiscoveryInternal();
        for (String id : new java.util.ArrayList<>(tcpSockets.keySet())) {
            closeTcp(id);
        }
        for (String id : new java.util.ArrayList<>(udpSockets.keySet())) {
            closeUdp(id);
        }
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "nsdDiscover": nsdDiscover(a, cb); return true;
            case "nsdStop":
                stopDiscoveryInternal();
                cb.ok(true);
                return true;
            case "tcpConnect": tcpConnect(a, cb); return true;
            case "tcpSend": tcpSend(a, cb); return true;
            case "tcpClose": {
                String id = a.s("id", 0, a.s("connectionId", null));
                if (id == null) {
                    for (String key : new java.util.ArrayList<>(tcpSockets.keySet())) {
                        closeTcp(key);
                    }
                } else {
                    closeTcp(id);
                }
                cb.ok(true);
                return true;
            }
            case "udpSend": udpSend(a, cb); return true;
            case "udpListen": udpListen(a, cb); return true;
            case "udpClose": {
                String id = a.s("id", 0, a.s("connectionId", null));
                if (id == null) {
                    for (String key : new java.util.ArrayList<>(udpSockets.keySet())) {
                        closeUdp(key);
                    }
                } else {
                    closeUdp(id);
                }
                cb.ok(true);
                return true;
            }
            default: return false;
        }
    }

    // ---- NSD ----
    private void nsdDiscover(BridgeUtil.Args a, ProBridge.Cb cb) {
        String serviceType = a.s("serviceType", 0, a.s("type", "_http._tcp"));
        Runnable begin = () -> {
            NsdManager nsd = (NsdManager) act.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) {
                cb.err("not_supported", "NSD tidak tersedia.");
                return;
            }
            stopDiscoveryInternal();
            // Multicast lock agar paket mDNS tidak disaring Wi-Fi.
            try {
                WifiManager wifi = (WifiManager) act.getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wifi != null) {
                    multicastLock = wifi.createMulticastLock("vexnesia-nsd");
                    multicastLock.setReferenceCounted(false);
                    multicastLock.acquire();
                }
            } catch (Exception ignored) {}
            discoveryListener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String type) {
                    bridge.emit("nsd", BridgeUtil.json(
                            "state", "started", "serviceType", type));
                }
                @Override public void onDiscoveryStopped(String type) {
                    bridge.emit("nsd", BridgeUtil.json(
                            "state", "stopped", "serviceType", type));
                }
                @Override public void onServiceFound(NsdServiceInfo info) {
                    resolveService(nsd, info, a.b("resolve", true));
                }
                @Override public void onServiceLost(NsdServiceInfo info) {
                    bridge.emit("nsd", BridgeUtil.json(
                            "state", "lost",
                            "name", info.getServiceName(),
                            "serviceType", info.getServiceType()));
                }
                @Override public void onStartDiscoveryFailed(String type, int code) {
                    bridge.emit("nsd", BridgeUtil.json(
                            "state", "error", "serviceType", type,
                            "errorCode", code));
                }
                @Override public void onStopDiscoveryFailed(String type, int code) {}
            };
            try {
                nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD,
                        discoveryListener);
            } catch (Exception e) {
                stopDiscoveryInternal();
                cb.err("nsd_failed", BridgeUtil.errMessage(e));
                return;
            }
            long duration = a.l("durationMs", 0);
            if (duration > 0) {
                bridge.main.postDelayed(this::stopDiscoveryInternal,
                        Math.min(duration, 120000));
            }
            cb.ok(BridgeUtil.json("discovering", true, "serviceType", serviceType));
        };
        if (Build.VERSION.SDK_INT >= 33) {
            bridge.ensurePermissions(
                    new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}, cb, begin);
        } else {
            begin.run();
        }
    }

    private void resolveService(NsdManager nsd, NsdServiceInfo info, boolean resolve) {
        JSONObject base = BridgeUtil.json(
                "state", "found",
                "name", info.getServiceName(),
                "serviceType", info.getServiceType());
        if (!resolve) {
            bridge.emit("nsd", base);
            return;
        }
        try {
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo failed, int code) {
                    BridgeUtil.put(base, "resolveError", code);
                    bridge.emit("nsd", base);
                }
                @Override public void onServiceResolved(NsdServiceInfo resolved) {
                    JSONObject o = BridgeUtil.json(
                            "state", "resolved",
                            "name", resolved.getServiceName(),
                            "serviceType", resolved.getServiceType(),
                            "host", resolved.getHost() == null ? null
                                    : resolved.getHost().getHostAddress(),
                            "port", resolved.getPort());
                    if (Build.VERSION.SDK_INT >= 21
                            && resolved.getAttributes() != null) {
                        JSONObject attrs = new JSONObject();
                        for (Map.Entry<String, byte[]> entry
                                : resolved.getAttributes().entrySet()) {
                            BridgeUtil.put(attrs, entry.getKey(),
                                    entry.getValue() == null ? null
                                            : BridgeUtil.utf8(entry.getValue()));
                        }
                        BridgeUtil.put(o, "attributes", attrs);
                    }
                    bridge.emit("nsd", o);
                }
            });
        } catch (Exception e) {
            BridgeUtil.put(base, "resolveError", BridgeUtil.errMessage(e));
            bridge.emit("nsd", base);
        }
    }

    private void stopDiscoveryInternal() {
        if (discoveryListener != null) {
            NsdManager nsd = (NsdManager) act.getSystemService(Context.NSD_SERVICE);
            if (nsd != null) {
                try { nsd.stopServiceDiscovery(discoveryListener); }
                catch (Exception ignored) {}
            }
            discoveryListener = null;
        }
        if (multicastLock != null) {
            try {
                if (multicastLock.isHeld()) multicastLock.release();
            } catch (Exception ignored) {}
            multicastLock = null;
        }
    }

    // ---- TCP ----
    private byte[] payloadBytes(BridgeUtil.Args a) {
        String hex = a.s("valueHex", a.s("hex", null));
        if (hex != null) return BridgeUtil.unhex(hex);
        String base64 = a.s("valueBase64", a.s("base64", null));
        if (base64 != null) return BridgeUtil.unb64(base64);
        JSONArray arr = a.arr("value", -1);
        if (arr != null) {
            byte[] out = new byte[arr.length()];
            for (int i = 0; i < arr.length(); i++) out[i] = (byte) arr.optInt(i);
            return out;
        }
        return BridgeUtil.utf8(a.s("text", a.s("data", a.s("value", ""))));
    }

    private void tcpConnect(BridgeUtil.Args a, ProBridge.Cb cb) {
        String host = a.s("host", 0, a.s("address", null));
        int port = a.i("port", 1, -1);
        if (host == null || port < 1 || port > 65535) {
            cb.err("invalid_arguments", "host dan port TCP wajib valid.");
            return;
        }
        String id = a.s("id", a.s("connectionId",
                "tcp-" + connectionSeq.incrementAndGet()));
        int timeout = (int) Math.max(1000, Math.min(60000, a.l("timeoutMs", 10000)));
        bridge.io.execute(() -> {
            closeTcp(id);
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(host, port), timeout);
                socket.setTcpNoDelay(true);
                tcpSockets.put(id, socket);
                tcpOutputs.put(id, socket.getOutputStream());
                bridge.emit("tcp", BridgeUtil.json(
                        "state", "connected", "id", id, "host", host, "port", port));
                cb.ok(BridgeUtil.json("connected", true, "id", id,
                        "host", host, "port", port,
                        "localPort", socket.getLocalPort()));
                InputStream input = socket.getInputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    byte[] chunk = new byte[read];
                    System.arraycopy(buffer, 0, chunk, 0, read);
                    bridge.emit("tcpData", BridgeUtil.json(
                            "id", id,
                            "valueHex", BridgeUtil.hex(chunk),
                            "valueBase64", BridgeUtil.b64(chunk),
                            "valueText", BridgeUtil.utf8(chunk)));
                }
            } catch (Exception e) {
                if (!tcpSockets.containsKey(id)) {
                    cb.err("connect_failed", BridgeUtil.errMessage(e));
                }
            } finally {
                boolean wasConnected = tcpSockets.remove(id) != null;
                tcpOutputs.remove(id);
                try { socket.close(); } catch (Exception ignored) {}
                if (wasConnected) {
                    bridge.emit("tcp", BridgeUtil.json(
                            "state", "closed", "id", id));
                }
            }
        });
    }

    private void tcpSend(BridgeUtil.Args a, ProBridge.Cb cb) {
        String id = a.s("id", a.s("connectionId", null));
        OutputStream out = id == null ? null : tcpOutputs.get(id);
        if (out == null && tcpOutputs.size() == 1) {
            out = tcpOutputs.values().iterator().next();
            id = tcpOutputs.keySet().iterator().next();
        }
        if (out == null) {
            cb.err("not_connected", "Koneksi TCP belum ada. Panggil tcpConnect dulu.");
            return;
        }
        byte[] data = payloadBytes(a);
        final OutputStream target = out;
        final String connectionId = id;
        bridge.io.execute(() -> {
            try {
                target.write(data);
                target.flush();
                cb.ok(BridgeUtil.json("sent", true, "id", connectionId,
                        "bytes", data.length));
            } catch (Exception e) {
                cb.err("send_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    private void closeTcp(String id) {
        Socket socket = tcpSockets.remove(id);
        tcpOutputs.remove(id);
        if (socket != null) {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    // ---- UDP ----
    private void udpSend(BridgeUtil.Args a, ProBridge.Cb cb) {
        String host = a.s("host", 0, a.s("address", null));
        int port = a.i("port", 1, -1);
        if (host == null || port < 1 || port > 65535) {
            cb.err("invalid_arguments", "host dan port UDP wajib valid.");
            return;
        }
        byte[] data = payloadBytes(a);
        String id = a.s("id", a.s("connectionId", null));
        bridge.io.execute(() -> {
            DatagramSocket socket = id == null ? null : udpSockets.get(id);
            boolean temporary = socket == null;
            try {
                if (temporary) {
                    socket = new DatagramSocket();
                    socket.setBroadcast(true);
                }
                InetAddress address = InetAddress.getByName(host);
                socket.send(new DatagramPacket(data, data.length, address, port));
                cb.ok(BridgeUtil.json("sent", true, "host", host, "port", port,
                        "bytes", data.length, "id", id));
            } catch (Exception e) {
                cb.err("send_failed", BridgeUtil.errMessage(e));
            } finally {
                if (temporary && socket != null) socket.close();
            }
        });
    }

    private void udpListen(BridgeUtil.Args a, ProBridge.Cb cb) {
        int port = a.i("port", 0, -1);
        if (port < 0 || port > 65535) {
            cb.err("invalid_arguments", "port UDP wajib valid (0 = acak).");
            return;
        }
        String id = a.s("id", a.s("connectionId",
                "udp-" + connectionSeq.incrementAndGet()));
        bridge.io.execute(() -> {
            closeUdp(id);
            DatagramSocket socket = null;
            try {
                socket = new DatagramSocket(null);
                socket.setReuseAddress(true);
                socket.setBroadcast(true);
                socket.bind(new InetSocketAddress(port));
                udpSockets.put(id, socket);
                int localPort = socket.getLocalPort();
                bridge.emit("udp", BridgeUtil.json(
                        "state", "listening", "id", id, "port", localPort));
                cb.ok(BridgeUtil.json("listening", true, "id", id,
                        "port", localPort));
                byte[] buffer = new byte[65535];
                while (!socket.isClosed()) {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    byte[] chunk = new byte[packet.getLength()];
                    System.arraycopy(packet.getData(), packet.getOffset(),
                            chunk, 0, chunk.length);
                    bridge.emit("udpData", BridgeUtil.json(
                            "id", id,
                            "host", packet.getAddress() == null ? null
                                    : packet.getAddress().getHostAddress(),
                            "port", packet.getPort(),
                            "valueHex", BridgeUtil.hex(chunk),
                            "valueBase64", BridgeUtil.b64(chunk),
                            "valueText", BridgeUtil.utf8(chunk)));
                }
            } catch (Exception e) {
                if (!udpSockets.containsKey(id)) {
                    cb.err("listen_failed", BridgeUtil.errMessage(e));
                }
            } finally {
                boolean wasListening = udpSockets.remove(id) != null;
                if (socket != null) socket.close();
                if (wasListening) {
                    bridge.emit("udp", BridgeUtil.json(
                            "state", "closed", "id", id));
                }
            }
        });
    }

    private void closeUdp(String id) {
        DatagramSocket socket = udpSockets.remove(id);
        if (socket != null) socket.close();
    }
}
