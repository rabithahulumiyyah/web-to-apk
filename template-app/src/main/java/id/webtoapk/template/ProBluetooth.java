package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.ParcelUuid;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kelompok bluetooth (16): BLE GATT + Bluetooth klasik RFCOMM. */
final class ProBluetooth {
    private static final UUID CCCD =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final UUID SPP =
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");

    private final ProBridge bridge;
    private final Activity act;

    private ScanCallback scanCallback;
    private final Map<String, BluetoothGatt> gatts = new HashMap<>();
    private final Map<String, ProBridge.Cb> pendingConnect = new HashMap<>();
    private final Map<String, ProBridge.Cb> pendingDiscover = new HashMap<>();
    private final Map<String, ProBridge.Cb> pendingRead = new HashMap<>();
    private final Map<String, ProBridge.Cb> pendingWrite = new HashMap<>();
    private final Map<String, ProBridge.Cb> pendingMtu = new HashMap<>();
    private final Map<String, BluetoothSocket> classicSockets = new HashMap<>();
    private final Map<String, OutputStream> classicOutputs = new HashMap<>();

    ProBluetooth(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    void destroy() {
        stopScanInternal();
        for (BluetoothGatt gatt : new ArrayList<>(gatts.values())) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
        }
        gatts.clear();
        for (String address : new ArrayList<>(classicSockets.keySet())) {
            closeClassic(address);
        }
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "bluetoothState": bluetoothState(cb); return true;
            case "requestEnableBluetooth": requestEnable(a, cb); return true;
            case "bleStartScan": bleStartScan(a, cb); return true;
            case "bleStopScan":
                stopScanInternal();
                cb.ok(true);
                return true;
            case "bleConnect": bleConnect(a, cb); return true;
            case "bleDisconnect": bleDisconnect(a, cb); return true;
            case "bleDiscover": bleDiscover(a, cb); return true;
            case "bleRead": bleRead(a, cb); return true;
            case "bleWrite": bleWrite(a, cb); return true;
            case "bleSubscribe": bleSubscribe(a, cb, true); return true;
            case "bleUnsubscribe": bleSubscribe(a, cb, false); return true;
            case "bleRequestMtu": bleRequestMtu(a, cb); return true;
            case "btBondedDevices": btBondedDevices(cb); return true;
            case "btConnect": btConnect(a, cb); return true;
            case "btWrite": btWrite(a, cb); return true;
            case "btDisconnect": {
                String address = a.s("address", 0, null);
                if (address == null) {
                    for (String addr : new ArrayList<>(classicSockets.keySet())) {
                        closeClassic(addr);
                    }
                } else {
                    closeClassic(address);
                }
                cb.ok(true);
                return true;
            }
            default: return false;
        }
    }

    private BluetoothAdapter adapter() {
        BluetoothManager bm = (BluetoothManager)
                act.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    private String[] connectPermissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_CONNECT}
                : new String[0];
    }

    private String[] scanPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT};
        }
        // Android 11 ke bawah: hasil pindai BLE butuh izin lokasi.
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private JSONObject deviceJson(BluetoothDevice device) {
        String name = null;
        int bond = BluetoothDevice.BOND_NONE;
        int type = BluetoothDevice.DEVICE_TYPE_UNKNOWN;
        try { name = device.getName(); } catch (SecurityException ignored) {}
        try { bond = device.getBondState(); } catch (SecurityException ignored) {}
        try { type = device.getType(); } catch (SecurityException ignored) {}
        return BridgeUtil.json(
                "address", device.getAddress(),
                "name", name,
                "bondState", bond == BluetoothDevice.BOND_BONDED ? "bonded"
                        : bond == BluetoothDevice.BOND_BONDING ? "bonding" : "none",
                "type", type == BluetoothDevice.DEVICE_TYPE_LE ? "le"
                        : type == BluetoothDevice.DEVICE_TYPE_CLASSIC ? "classic"
                        : type == BluetoothDevice.DEVICE_TYPE_DUAL ? "dual" : "unknown");
    }

    private void bluetoothState(ProBridge.Cb cb) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            cb.ok(BridgeUtil.json("supported", false, "enabled", false,
                    "state", "unsupported"));
            return;
        }
        String state;
        switch (adapter.getState()) {
            case BluetoothAdapter.STATE_ON: state = "on"; break;
            case BluetoothAdapter.STATE_OFF: state = "off"; break;
            case BluetoothAdapter.STATE_TURNING_ON: state = "turning_on"; break;
            case BluetoothAdapter.STATE_TURNING_OFF: state = "turning_off"; break;
            default: state = "unknown"; break;
        }
        String name = null;
        String address = null;
        try { name = adapter.getName(); } catch (SecurityException ignored) {}
        try { address = adapter.getAddress(); } catch (SecurityException ignored) {}
        cb.ok(BridgeUtil.json(
                "supported", true,
                "enabled", adapter.isEnabled(),
                "state", state,
                "name", name,
                "address", address,
                "bleSupported", act.getPackageManager().hasSystemFeature(
                        android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE)));
    }

    private void requestEnable(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            cb.err("not_supported", "Bluetooth tidak tersedia.");
            return;
        }
        if (adapter.isEnabled()) {
            cb.ok(BridgeUtil.json("enabled", true, "alreadyEnabled", true));
            return;
        }
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            bridge.startForResult(intent, (resultCode, data) -> {
                BluetoothAdapter current = adapter();
                boolean enabled = current != null && current.isEnabled();
                if (enabled || resultCode == Activity.RESULT_OK) {
                    cb.ok(BridgeUtil.json("enabled", true));
                } else {
                    cb.err("cancelled", "Pengguna menolak menyalakan Bluetooth.");
                }
            });
        });
    }

    private void bleStartScan(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            cb.err("not_supported", "Bluetooth tidak tersedia.");
            return;
        }
        if (!adapter.isEnabled()) {
            cb.err("bluetooth_off", "Bluetooth mati. Nyalakan dulu.");
            return;
        }
        bridge.ensurePermissions(scanPermissions(), cb, () -> {
            BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                cb.err("not_supported", "Pemindai BLE tidak tersedia.");
                return;
            }
            stopScanInternal();
            List<ScanFilter> filters = null;
            JSONArray services = a.arr("serviceUuids", -1);
            String serviceUuid = a.s("serviceUuid", null);
            if (services != null || serviceUuid != null) {
                filters = new ArrayList<>();
                if (serviceUuid != null) {
                    filters.add(new ScanFilter.Builder()
                            .setServiceUuid(ParcelUuid.fromString(serviceUuid)).build());
                }
                if (services != null) {
                    for (int i = 0; i < services.length(); i++) {
                        filters.add(new ScanFilter.Builder().setServiceUuid(
                                ParcelUuid.fromString(services.optString(i))).build());
                    }
                }
            }
            scanCallback = new ScanCallback() {
                @Override public void onScanResult(int callbackType, ScanResult result) {
                    JSONObject o = deviceJson(result.getDevice());
                    BridgeUtil.put(o, "rssi", result.getRssi());
                    if (result.getScanRecord() != null) {
                        List<ParcelUuid> uuids =
                                result.getScanRecord().getServiceUuids();
                        if (uuids != null) {
                            JSONArray arr = new JSONArray();
                            for (ParcelUuid u : uuids) arr.put(u.toString());
                            BridgeUtil.put(o, "serviceUuids", arr);
                        }
                        byte[] raw = result.getScanRecord().getBytes();
                        if (raw != null) {
                            BridgeUtil.put(o, "advertisementHex", BridgeUtil.hex(raw));
                        }
                    }
                    bridge.emit("bleScanResult", o);
                }
                @Override public void onScanFailed(int errorCode) {
                    bridge.emit("bleScanResult", BridgeUtil.json(
                            "error", "scan_failed", "errorCode", errorCode));
                }
            };
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build();
            try {
                scanner.startScan(filters, settings, scanCallback);
            } catch (SecurityException e) {
                cb.err("permission_denied", BridgeUtil.errMessage(e));
                return;
            }
            long duration = a.l("durationMs", 0);
            if (duration > 0) {
                bridge.main.postDelayed(this::stopScanInternal,
                        Math.min(duration, 120000));
            }
            cb.ok(BridgeUtil.json("scanning", true));
        });
    }

    private void stopScanInternal() {
        if (scanCallback == null) return;
        try {
            BluetoothAdapter adapter = adapter();
            if (adapter != null && adapter.getBluetoothLeScanner() != null) {
                adapter.getBluetoothLeScanner().stopScan(scanCallback);
            }
        } catch (Exception ignored) {}
        scanCallback = null;
    }

    private BluetoothDevice remoteDevice(String address, ProBridge.Cb cb) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            cb.err("not_supported", "Bluetooth tidak tersedia.");
            return null;
        }
        if (address == null || !BluetoothAdapter.checkBluetoothAddress(
                address.toUpperCase())) {
            cb.err("invalid_arguments", "Alamat Bluetooth tidak valid: " + address);
            return null;
        }
        return adapter.getRemoteDevice(address.toUpperCase());
    }

    private void bleConnect(BridgeUtil.Args a, ProBridge.Cb cb) {
        String address = a.s("address", 0, null);
        BluetoothDevice device = remoteDevice(address, cb);
        if (device == null) return;
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            String key = device.getAddress();
            if (gatts.containsKey(key)) {
                cb.ok(BridgeUtil.json("connected", true, "address", key,
                        "alreadyConnected", true));
                return;
            }
            pendingConnect.put(key, cb);
            BluetoothGatt gatt;
            if (Build.VERSION.SDK_INT >= 23) {
                gatt = device.connectGatt(act, a.b("autoConnect", false),
                        gattCallback, BluetoothDevice.TRANSPORT_LE);
            } else {
                gatt = device.connectGatt(act, a.b("autoConnect", false), gattCallback);
            }
            if (gatt == null) {
                pendingConnect.remove(key);
                cb.err("connect_failed", "Koneksi BLE gagal dimulai.");
                return;
            }
            gatts.put(key, gatt);
            bridge.main.postDelayed(() -> {
                ProBridge.Cb pending = pendingConnect.remove(key);
                if (pending != null) {
                    pending.err("connect_timeout", "Koneksi BLE kehabisan waktu.");
                }
            }, Math.max(3000, Math.min(60000, a.l("timeoutMs", 20000))));
        });
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt gatt, int status,
                                                      int newState) {
            String address = gatt.getDevice().getAddress();
            boolean connected = newState == BluetoothProfile.STATE_CONNECTED;
            bridge.emit("bleConnectionState", BridgeUtil.json(
                    "address", address,
                    "connected", connected,
                    "status", status,
                    "state", connected ? "connected"
                            : newState == BluetoothProfile.STATE_DISCONNECTED
                                    ? "disconnected" : String.valueOf(newState)));
            ProBridge.Cb pending = pendingConnect.remove(address);
            if (pending != null) {
                if (connected && status == BluetoothGatt.GATT_SUCCESS) {
                    pending.ok(BridgeUtil.json("connected", true, "address", address));
                } else {
                    pending.err("connect_failed",
                            "Koneksi BLE gagal, status " + status);
                }
            }
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                gatts.remove(address);
                try { gatt.close(); } catch (Exception ignored) {}
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            String address = gatt.getDevice().getAddress();
            ProBridge.Cb pending = pendingDiscover.remove(address);
            if (pending == null) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                pending.err("discover_failed",
                        "Penemuan layanan BLE gagal, status " + status);
                return;
            }
            pending.ok(servicesJson(gatt));
        }

        @Override public void onCharacteristicRead(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, int status) {
            handleRead(gatt, characteristic,
                    Build.VERSION.SDK_INT >= 33 ? null : characteristic.getValue(),
                    status);
        }

        // Android 13+: nilai datang sebagai parameter.
        @Override public void onCharacteristicRead(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, byte[] value, int status) {
            handleRead(gatt, characteristic, value, status);
        }

        private void handleRead(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, byte[] value, int status) {
            String key = gatt.getDevice().getAddress() + "|"
                    + characteristic.getUuid();
            ProBridge.Cb pending = pendingRead.remove(key);
            if (pending == null) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                pending.err("read_failed", "Baca karakteristik gagal, status " + status);
                return;
            }
            byte[] data = value == null ? new byte[0] : value;
            pending.ok(valueJson(gatt.getDevice().getAddress(),
                    characteristic, data));
        }

        @Override public void onCharacteristicWrite(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, int status) {
            String key = gatt.getDevice().getAddress() + "|"
                    + characteristic.getUuid();
            ProBridge.Cb pending = pendingWrite.remove(key);
            if (pending == null) return;
            if (status == BluetoothGatt.GATT_SUCCESS) {
                pending.ok(BridgeUtil.json("written", true,
                        "address", gatt.getDevice().getAddress(),
                        "characteristicUuid", characteristic.getUuid().toString()));
            } else {
                pending.err("write_failed",
                        "Tulis karakteristik gagal, status " + status);
            }
        }

        @Override public void onCharacteristicChanged(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic) {
            emitNotification(gatt, characteristic,
                    Build.VERSION.SDK_INT >= 33 ? null : characteristic.getValue());
        }

        @Override public void onCharacteristicChanged(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, byte[] value) {
            emitNotification(gatt, characteristic, value);
        }

        private void emitNotification(BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic, byte[] value) {
            byte[] data = value == null ? new byte[0] : value;
            bridge.emit("bleNotification", valueJson(
                    gatt.getDevice().getAddress(), characteristic, data));
        }

        @Override public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            ProBridge.Cb pending = pendingMtu.remove(gatt.getDevice().getAddress());
            if (pending == null) return;
            if (status == BluetoothGatt.GATT_SUCCESS) {
                pending.ok(BridgeUtil.json("mtu", mtu,
                        "address", gatt.getDevice().getAddress()));
            } else {
                pending.err("mtu_failed", "Permintaan MTU gagal, status " + status);
            }
        }
    };

    private JSONObject valueJson(String address,
                                 BluetoothGattCharacteristic characteristic,
                                 byte[] data) {
        return BridgeUtil.json(
                "address", address,
                "serviceUuid", characteristic.getService() == null ? null
                        : characteristic.getService().getUuid().toString(),
                "characteristicUuid", characteristic.getUuid().toString(),
                "valueHex", BridgeUtil.hex(data),
                "valueBase64", BridgeUtil.b64(data),
                "valueText", BridgeUtil.utf8(data));
    }

    private JSONObject servicesJson(BluetoothGatt gatt) {
        JSONArray services = new JSONArray();
        for (BluetoothGattService service : gatt.getServices()) {
            JSONArray characteristics = new JSONArray();
            for (BluetoothGattCharacteristic c : service.getCharacteristics()) {
                int props = c.getProperties();
                characteristics.put(BridgeUtil.json(
                        "uuid", c.getUuid().toString(),
                        "properties", props,
                        "read", (props & BluetoothGattCharacteristic.PROPERTY_READ) != 0,
                        "write", (props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0,
                        "writeNoResponse", (props
                                & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0,
                        "notify", (props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0,
                        "indicate", (props
                                & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0));
            }
            services.put(BridgeUtil.json(
                    "uuid", service.getUuid().toString(),
                    "characteristics", characteristics));
        }
        return BridgeUtil.json(
                "address", gatt.getDevice().getAddress(),
                "services", services);
    }

    private BluetoothGatt requireGatt(BridgeUtil.Args a, ProBridge.Cb cb) {
        String address = a.s("address", 0, null);
        BluetoothGatt gatt = address == null ? null
                : gatts.get(address.toUpperCase());
        if (gatt == null && gatts.size() == 1) {
            gatt = gatts.values().iterator().next();
        }
        if (gatt == null) {
            cb.err("not_connected",
                    "Perangkat BLE belum terhubung. Panggil bleConnect dulu.");
        }
        return gatt;
    }

    private BluetoothGattCharacteristic findCharacteristic(BluetoothGatt gatt,
            BridgeUtil.Args a, ProBridge.Cb cb) {
        String serviceUuid = a.s("serviceUuid", null);
        String characteristicUuid = a.s("characteristicUuid",
                a.s("characteristic", null));
        if (characteristicUuid == null) {
            cb.err("invalid_arguments", "characteristicUuid wajib diisi.");
            return null;
        }
        UUID charUuid;
        try {
            charUuid = UUID.fromString(characteristicUuid);
        } catch (Exception e) {
            cb.err("invalid_arguments", "characteristicUuid tidak valid.");
            return null;
        }
        if (serviceUuid != null) {
            BluetoothGattService service;
            try {
                service = gatt.getService(UUID.fromString(serviceUuid));
            } catch (Exception e) {
                cb.err("invalid_arguments", "serviceUuid tidak valid.");
                return null;
            }
            if (service == null) {
                cb.err("service_not_found",
                        "Layanan tidak ditemukan. Panggil bleDiscover dulu.");
                return null;
            }
            BluetoothGattCharacteristic c = service.getCharacteristic(charUuid);
            if (c == null) {
                cb.err("characteristic_not_found", "Karakteristik tidak ditemukan.");
            }
            return c;
        }
        for (BluetoothGattService service : gatt.getServices()) {
            BluetoothGattCharacteristic c = service.getCharacteristic(charUuid);
            if (c != null) return c;
        }
        cb.err("characteristic_not_found",
                "Karakteristik tidak ditemukan. Panggil bleDiscover dulu.");
        return null;
    }

    private void bleDisconnect(BridgeUtil.Args a, ProBridge.Cb cb) {
        String address = a.s("address", 0, null);
        List<BluetoothGatt> targets = new ArrayList<>();
        if (address == null) {
            targets.addAll(gatts.values());
            gatts.clear();
        } else {
            BluetoothGatt gatt = gatts.remove(address.toUpperCase());
            if (gatt != null) targets.add(gatt);
        }
        for (BluetoothGatt gatt : targets) {
            try { gatt.disconnect(); } catch (Exception ignored) {}
            try { gatt.close(); } catch (Exception ignored) {}
        }
        cb.ok(true);
    }

    private void bleDiscover(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothGatt gatt = requireGatt(a, cb);
        if (gatt == null) return;
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            pendingDiscover.put(gatt.getDevice().getAddress(), cb);
            if (!gatt.discoverServices()) {
                pendingDiscover.remove(gatt.getDevice().getAddress());
                cb.err("discover_failed", "Penemuan layanan BLE gagal dimulai.");
            }
        });
    }

    private void bleRead(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothGatt gatt = requireGatt(a, cb);
        if (gatt == null) return;
        BluetoothGattCharacteristic characteristic = findCharacteristic(gatt, a, cb);
        if (characteristic == null) return;
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            String key = gatt.getDevice().getAddress() + "|"
                    + characteristic.getUuid();
            pendingRead.put(key, cb);
            if (!gatt.readCharacteristic(characteristic)) {
                pendingRead.remove(key);
                cb.err("read_failed", "Baca karakteristik gagal dimulai.");
            }
        });
    }

    private byte[] writeBytes(BridgeUtil.Args a) {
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
        String text = a.s("valueText", a.s("text", a.s("value", "")));
        return BridgeUtil.utf8(text);
    }

    private void bleWrite(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothGatt gatt = requireGatt(a, cb);
        if (gatt == null) return;
        BluetoothGattCharacteristic characteristic = findCharacteristic(gatt, a, cb);
        if (characteristic == null) return;
        byte[] data = writeBytes(a);
        boolean noResponse = a.b("withoutResponse", false)
                || (characteristic.getProperties()
                        & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0;
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            String key = gatt.getDevice().getAddress() + "|"
                    + characteristic.getUuid();
            if (noResponse) {
                boolean ok;
                if (Build.VERSION.SDK_INT >= 33) {
                    ok = gatt.writeCharacteristic(characteristic, data,
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                            == BluetoothStatusCodesSuccess();
                } else {
                    characteristic.setWriteType(
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                    characteristic.setValue(data);
                    ok = gatt.writeCharacteristic(characteristic);
                }
                if (ok) {
                    cb.ok(BridgeUtil.json("written", true, "bytes", data.length,
                            "withoutResponse", true));
                } else {
                    cb.err("write_failed", "Tulis karakteristik gagal.");
                }
                return;
            }
            pendingWrite.put(key, cb);
            boolean started;
            if (Build.VERSION.SDK_INT >= 33) {
                started = gatt.writeCharacteristic(characteristic, data,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                        == BluetoothStatusCodesSuccess();
            } else {
                characteristic.setWriteType(
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                characteristic.setValue(data);
                started = gatt.writeCharacteristic(characteristic);
            }
            if (!started) {
                pendingWrite.remove(key);
                cb.err("write_failed", "Tulis karakteristik gagal dimulai.");
            }
        });
    }

    // BluetoothStatusCodes.SUCCESS == 0 (API 33); konstanta agar kode lama
    // tetap terkompilasi tanpa referensi kelas API 33 di jalur lama.
    private static int BluetoothStatusCodesSuccess() {
        return 0;
    }

    private void bleSubscribe(BridgeUtil.Args a, ProBridge.Cb cb, boolean subscribe) {
        BluetoothGatt gatt = requireGatt(a, cb);
        if (gatt == null) return;
        BluetoothGattCharacteristic characteristic = findCharacteristic(gatt, a, cb);
        if (characteristic == null) return;
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            boolean ok = gatt.setCharacteristicNotification(characteristic, subscribe);
            BluetoothGattDescriptor descriptor = characteristic.getDescriptor(CCCD);
            if (descriptor != null) {
                byte[] value;
                if (!subscribe) {
                    value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
                } else if ((characteristic.getProperties()
                        & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        && (characteristic.getProperties()
                                & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0) {
                    value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                } else {
                    value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    gatt.writeDescriptor(descriptor, value);
                } else {
                    descriptor.setValue(value);
                    gatt.writeDescriptor(descriptor);
                }
            }
            if (ok) {
                cb.ok(BridgeUtil.json("subscribed", subscribe,
                        "characteristicUuid", characteristic.getUuid().toString()));
            } else {
                cb.err("subscribe_failed",
                        "Langganan notifikasi karakteristik gagal.");
            }
        });
    }

    private void bleRequestMtu(BridgeUtil.Args a, ProBridge.Cb cb) {
        BluetoothGatt gatt = requireGatt(a, cb);
        if (gatt == null) return;
        int mtu = Math.max(23, Math.min(517, a.i("mtu", 0, 247)));
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            pendingMtu.put(gatt.getDevice().getAddress(), cb);
            if (!gatt.requestMtu(mtu)) {
                pendingMtu.remove(gatt.getDevice().getAddress());
                cb.err("mtu_failed", "Permintaan MTU gagal dimulai.");
            }
        });
    }

    // ---- Bluetooth klasik ----
    private void btBondedDevices(ProBridge.Cb cb) {
        BluetoothAdapter adapter = adapter();
        if (adapter == null) {
            cb.err("not_supported", "Bluetooth tidak tersedia.");
            return;
        }
        bridge.ensurePermissions(connectPermissions(), cb, () -> {
            JSONArray arr = new JSONArray();
            try {
                Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                if (bonded != null) {
                    for (BluetoothDevice device : bonded) arr.put(deviceJson(device));
                }
            } catch (SecurityException e) {
                cb.err("permission_denied", BridgeUtil.errMessage(e));
                return;
            }
            cb.ok(arr);
        });
    }

    private void btConnect(BridgeUtil.Args a, ProBridge.Cb cb) {
        String address = a.s("address", 0, null);
        BluetoothDevice device = remoteDevice(address, cb);
        if (device == null) return;
        String uuidText = a.s("uuid", null);
        UUID uuid;
        try {
            uuid = uuidText == null ? SPP : UUID.fromString(uuidText);
        } catch (Exception e) {
            cb.err("invalid_arguments", "uuid layanan tidak valid.");
            return;
        }
        bridge.ensurePermissions(connectPermissions(), cb, () -> bridge.io.execute(() -> {
            String key = device.getAddress();
            closeClassic(key);
            BluetoothSocket socket = null;
            try {
                BluetoothAdapter adapter = adapter();
                if (adapter != null) adapter.cancelDiscovery();
                socket = device.createRfcommSocketToServiceRecord(uuid);
                socket.connect();
                classicSockets.put(key, socket);
                classicOutputs.put(key, socket.getOutputStream());
                InputStream input = socket.getInputStream();
                bridge.emit("btConnectionState", BridgeUtil.json(
                        "address", key, "connected", true));
                cb.ok(BridgeUtil.json("connected", true, "address", key));
                byte[] buffer = new byte[4096];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    byte[] chunk = new byte[read];
                    System.arraycopy(buffer, 0, chunk, 0, read);
                    bridge.emit("btData", BridgeUtil.json(
                            "address", key,
                            "valueHex", BridgeUtil.hex(chunk),
                            "valueBase64", BridgeUtil.b64(chunk),
                            "valueText", BridgeUtil.utf8(chunk)));
                }
            } catch (Exception e) {
                if (!classicSockets.containsKey(key)) {
                    cb.err("connect_failed", BridgeUtil.errMessage(e));
                }
            } finally {
                boolean wasConnected = classicSockets.remove(key) != null;
                classicOutputs.remove(key);
                try { if (socket != null) socket.close(); } catch (Exception ignored) {}
                if (wasConnected) {
                    bridge.emit("btConnectionState", BridgeUtil.json(
                            "address", key, "connected", false));
                }
            }
        }));
    }

    private void btWrite(BridgeUtil.Args a, ProBridge.Cb cb) {
        String address = a.s("address", 0, null);
        OutputStream out = address == null ? null
                : classicOutputs.get(address.toUpperCase());
        if (out == null && classicOutputs.size() == 1) {
            out = classicOutputs.values().iterator().next();
        }
        if (out == null) {
            cb.err("not_connected",
                    "Perangkat Bluetooth klasik belum terhubung. Panggil btConnect dulu.");
            return;
        }
        byte[] data = writeBytes(a);
        final OutputStream target = out;
        bridge.io.execute(() -> {
            try {
                target.write(data);
                target.flush();
                cb.ok(BridgeUtil.json("written", true, "bytes", data.length));
            } catch (Exception e) {
                cb.err("write_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    private void closeClassic(String address) {
        BluetoothSocket socket = classicSockets.remove(address.toUpperCase());
        classicOutputs.remove(address.toUpperCase());
        if (socket != null) {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }
}
