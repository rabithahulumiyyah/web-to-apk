package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Kelompok sensors (5) di sini; bluetooth (16), nfc_biometric (10),
 * contacts_calendar (9), dan network (8) di kelas pendamping.
 */
final class ProConnectivity {
    final ProBridge bridge;
    final Activity act;
    private final ProBluetooth bluetooth;
    private final ProNfcBiometric nfcBiometric;
    private final ProContactsCalendar contactsCalendar;
    private final ProNetwork network;

    private final Map<String, SensorEventListener> sensorListeners = new HashMap<>();
    private final Map<String, Long> sensorLastEmit = new HashMap<>();

    ProConnectivity(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
        this.bluetooth = new ProBluetooth(bridge);
        this.nfcBiometric = new ProNfcBiometric(bridge);
        this.contactsCalendar = new ProContactsCalendar(bridge);
        this.network = new ProNetwork(bridge);
    }

    void destroy() {
        stopAllSensorsInternal();
        bluetooth.destroy();
        nfcBiometric.destroy();
        network.destroy();
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "startSensor": startSensor(a, cb); return true;
            case "stopSensor": stopSensor(a, cb); return true;
            case "stopAllSensors":
                stopAllSensorsInternal();
                cb.ok(true);
                return true;
            case "irStatus": irStatus(cb); return true;
            case "irTransmit": irTransmit(a, cb); return true;
            default:
                if (bluetooth.handle(method, a, cb)) return true;
                if (nfcBiometric.handle(method, a, cb)) return true;
                if (contactsCalendar.handle(method, a, cb)) return true;
                return network.handle(method, a, cb);
        }
    }

    private static Integer sensorType(String name) {
        if (name == null) return null;
        switch (name.toLowerCase(Locale.US).replace('-', '_').replace(" ", "_")) {
            case "accelerometer": return Sensor.TYPE_ACCELEROMETER;
            case "gyroscope": case "gyro": return Sensor.TYPE_GYROSCOPE;
            case "magnetometer": case "magnetic_field": return Sensor.TYPE_MAGNETIC_FIELD;
            case "light": return Sensor.TYPE_LIGHT;
            case "proximity": return Sensor.TYPE_PROXIMITY;
            case "pressure": case "barometer": return Sensor.TYPE_PRESSURE;
            case "gravity": return Sensor.TYPE_GRAVITY;
            case "linear_acceleration": return Sensor.TYPE_LINEAR_ACCELERATION;
            case "rotation_vector": return Sensor.TYPE_ROTATION_VECTOR;
            case "orientation": return Sensor.TYPE_ORIENTATION;
            case "ambient_temperature": case "temperature":
                return Sensor.TYPE_AMBIENT_TEMPERATURE;
            case "relative_humidity": case "humidity":
                return Sensor.TYPE_RELATIVE_HUMIDITY;
            case "step_counter": return Sensor.TYPE_STEP_COUNTER;
            case "step_detector": return Sensor.TYPE_STEP_DETECTOR;
            case "heart_rate": return Sensor.TYPE_HEART_RATE;
            case "significant_motion": return Sensor.TYPE_SIGNIFICANT_MOTION;
            case "game_rotation_vector": return Sensor.TYPE_GAME_ROTATION_VECTOR;
            case "geomagnetic_rotation_vector":
                return Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR;
            case "pose_6dof": return Sensor.TYPE_POSE_6DOF;
            case "stationary_detect": return Sensor.TYPE_STATIONARY_DETECT;
            case "motion_detect": return Sensor.TYPE_MOTION_DETECT;
            case "heart_beat": return Sensor.TYPE_HEART_BEAT;
            case "low_latency_offbody_detect":
                return Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT;
            case "accelerometer_uncalibrated":
                return Sensor.TYPE_ACCELEROMETER_UNCALIBRATED;
            case "gyroscope_uncalibrated": return Sensor.TYPE_GYROSCOPE_UNCALIBRATED;
            case "hinge_angle": return Sensor.TYPE_HINGE_ANGLE;
            default:
                try {
                    return Integer.parseInt(name.trim());
                } catch (Exception e) {
                    return null;
                }
        }
    }

    private void startSensor(BridgeUtil.Args a, ProBridge.Cb cb) {
        String typeName = a.s("type", 0, a.s("name", null));
        Integer type = sensorType(typeName);
        if (type == null) {
            cb.err("invalid_arguments", "Jenis sensor tidak dikenal: " + typeName);
            return;
        }
        SensorManager sm = (SensorManager) act.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            cb.err("not_supported", "Sensor tidak tersedia.");
            return;
        }
        Sensor sensor = sm.getDefaultSensor(type);
        if (sensor == null) {
            cb.err("not_supported",
                    "Sensor " + typeName + " tidak ada di perangkat ini.");
            return;
        }
        Runnable begin = () -> {
            stopSensorInternal(typeName);
            long intervalMs = Math.max(0, a.l("intervalMs", 200));
            SensorEventListener listener = new SensorEventListener() {
                @Override public void onSensorChanged(SensorEvent event) {
                    long now = System.currentTimeMillis();
                    Long last = sensorLastEmit.get(typeName);
                    if (intervalMs > 0 && last != null && now - last < intervalMs) {
                        return;
                    }
                    sensorLastEmit.put(typeName, now);
                    JSONArray values = new JSONArray();
                    for (float v : event.values) values.put(Double.valueOf(v));
                    bridge.emit("sensor", BridgeUtil.json(
                            "type", typeName,
                            "typeCode", event.sensor.getType(),
                            "name", event.sensor.getName(),
                            "values", values,
                            "accuracy", event.accuracy,
                            "timestamp", now));
                }
                @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
            };
            int delay = intervalMs <= 20 ? SensorManager.SENSOR_DELAY_FASTEST
                    : intervalMs <= 60 ? SensorManager.SENSOR_DELAY_GAME
                    : intervalMs <= 200 ? SensorManager.SENSOR_DELAY_UI
                    : SensorManager.SENSOR_DELAY_NORMAL;
            boolean ok = sm.registerListener(listener, sensor, delay, bridge.main);
            if (!ok) {
                cb.err("sensor_failed", "Sensor gagal didaftarkan.");
                return;
            }
            sensorListeners.put(typeName, listener);
            cb.ok(BridgeUtil.json(
                    "started", true,
                    "type", typeName,
                    "name", sensor.getName(),
                    "vendor", sensor.getVendor(),
                    "maximumRange", (double) sensor.getMaximumRange(),
                    "resolution", (double) sensor.getResolution(),
                    "powerMa", (double) sensor.getPower()));
        };
        // Sensor tubuh & langkah butuh izin runtime khusus.
        if (type == Sensor.TYPE_HEART_RATE || type == Sensor.TYPE_HEART_BEAT) {
            bridge.ensurePermissions(
                    new String[]{Manifest.permission.BODY_SENSORS}, cb, begin);
        } else if ((type == Sensor.TYPE_STEP_COUNTER
                || type == Sensor.TYPE_STEP_DETECTOR)
                && Build.VERSION.SDK_INT >= 29) {
            bridge.ensurePermissions(
                    new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, cb, begin);
        } else {
            begin.run();
        }
    }

    private void stopSensorInternal(String typeName) {
        SensorEventListener listener = sensorListeners.remove(typeName);
        if (listener != null) {
            SensorManager sm = (SensorManager)
                    act.getSystemService(Context.SENSOR_SERVICE);
            if (sm != null) sm.unregisterListener(listener);
        }
        sensorLastEmit.remove(typeName);
    }

    private void stopSensor(BridgeUtil.Args a, ProBridge.Cb cb) {
        String typeName = a.s("type", 0, a.s("name", null));
        if (typeName == null) {
            stopAllSensorsInternal();
        } else {
            stopSensorInternal(typeName);
        }
        cb.ok(true);
    }

    private void stopAllSensorsInternal() {
        SensorManager sm = (SensorManager) act.getSystemService(Context.SENSOR_SERVICE);
        if (sm != null) {
            for (SensorEventListener listener : sensorListeners.values()) {
                sm.unregisterListener(listener);
            }
        }
        sensorListeners.clear();
        sensorLastEmit.clear();
    }

    private void irStatus(ProBridge.Cb cb) {
        ConsumerIrManager ir = (ConsumerIrManager)
                act.getSystemService(Context.CONSUMER_IR_SERVICE);
        if (ir == null || !ir.hasIrEmitter()) {
            cb.ok(BridgeUtil.json("hasIrEmitter", false));
            return;
        }
        JSONArray ranges = new JSONArray();
        try {
            ConsumerIrManager.CarrierFrequencyRange[] freqs =
                    ir.getCarrierFrequencies();
            if (freqs != null) {
                for (ConsumerIrManager.CarrierFrequencyRange r : freqs) {
                    ranges.put(BridgeUtil.json(
                            "min", r.getMinFrequency(), "max", r.getMaxFrequency()));
                }
            }
        } catch (Exception ignored) {}
        cb.ok(BridgeUtil.json("hasIrEmitter", true, "carrierFrequencies", ranges));
    }

    private void irTransmit(BridgeUtil.Args a, ProBridge.Cb cb) {
        ConsumerIrManager ir = (ConsumerIrManager)
                act.getSystemService(Context.CONSUMER_IR_SERVICE);
        if (ir == null || !ir.hasIrEmitter()) {
            cb.err("not_supported", "Perangkat tidak punya pemancar inframerah.");
            return;
        }
        int frequency = a.i("carrierFrequency", 0, a.i("frequency", 38000));
        JSONArray patternArr = a.arr("pattern", 1);
        if (patternArr == null || patternArr.length() == 0) {
            cb.err("invalid_arguments",
                    "pattern harus array durasi mikrodetik (nyala/mati bergantian).");
            return;
        }
        int[] pattern = new int[patternArr.length()];
        for (int i = 0; i < patternArr.length(); i++) {
            pattern[i] = Math.max(0, patternArr.optInt(i));
        }
        bridge.io.execute(() -> {
            try {
                ir.transmit(frequency, pattern);
                cb.ok(BridgeUtil.json("transmitted", true,
                        "carrierFrequency", frequency, "patternLength", pattern.length));
            } catch (Exception e) {
                cb.err("ir_failed", BridgeUtil.errMessage(e));
            }
        });
    }
}
