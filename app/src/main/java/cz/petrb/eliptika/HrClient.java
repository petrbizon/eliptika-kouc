package cz.petrb.eliptika;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Klient standardní BLE služby Heart Rate (0x180D).
 * Funguje s hrudními pásy i s hodinkami, které tep vysílají jako standardní snímač.
 * Oprávnění BLUETOOTH_SCAN/CONNECT musí být udělena dřív, než se zavolá scan/connect.
 */
@SuppressLint("MissingPermission")
public class HrClient {

    public static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    public static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    public static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public interface Listener {
        void onHeartRate(int bpm);

        void onStatus(String text, boolean streaming);
    }

    public static class Found {
        public final String address;
        public final String name;
        public boolean hasHr;
        public int rssi;

        Found(String address, String name, boolean hasHr, int rssi) {
            this.address = address;
            this.name = name;
            this.hasHr = hasHr;
            this.rssi = rssi;
        }
    }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private BluetoothGatt gatt;
    private String address;
    private String deviceName;
    private boolean wantConnected = false;

    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;

    private final Runnable reconnect = this::doConnect;

    public HrClient(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    public boolean isBluetoothOn() {
        BluetoothAdapter a = adapter();
        return a != null && a.isEnabled();
    }

    public boolean isWanted() {
        return wantConnected;
    }

    /**
     * Hledá BLE zařízení po dobu ms. Vrací pojmenovaná zařízení; ta, která v reklamě
     * hlásí službu tepu, jsou na začátku seznamu. Hodinky ji v reklamě často neuvádějí,
     * proto se nefiltruje – ověří se až po připojení.
     */
    public void scan(long ms, Consumer<List<Found>> done) {
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) {
            done.accept(new ArrayList<>());
            return;
        }
        stopScan();
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) {
            done.accept(new ArrayList<>());
            return;
        }
        final Map<String, Found> found = new LinkedHashMap<>();
        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                ScanRecord rec = r.getScanRecord();
                String name = rec != null ? rec.getDeviceName() : null;
                if (name == null) name = d.getName();
                boolean hr = rec != null && rec.getServiceUuids() != null
                        && rec.getServiceUuids().contains(new ParcelUuid(HR_SERVICE));
                if (name == null && !hr) return;
                Found f = found.get(d.getAddress());
                if (f == null) {
                    found.put(d.getAddress(), new Found(d.getAddress(),
                            name != null ? name : d.getAddress(), hr, r.getRssi()));
                } else {
                    f.hasHr |= hr;
                    f.rssi = r.getRssi();
                }
            }
        };
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        scanner.startScan(null, settings, scanCallback);
        main.postDelayed(() -> {
            stopScan();
            List<Found> list = new ArrayList<>(found.values());
            list.sort((x, y) -> x.hasHr != y.hasHr ? (x.hasHr ? -1 : 1) : Integer.compare(y.rssi, x.rssi));
            done.accept(list);
        }, ms);
    }

    private void stopScan() {
        if (scanner != null && scanCallback != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception ignored) {
            }
        }
        scanCallback = null;
    }

    public void connect(String address, String name) {
        this.address = address;
        this.deviceName = name;
        wantConnected = true;
        main.removeCallbacks(reconnect);
        doConnect();
    }

    public void disconnect() {
        wantConnected = false;
        main.removeCallbacks(reconnect);
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
    }

    private void doConnect() {
        if (!wantConnected || address == null) return;
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) {
            status("Bluetooth je vypnutý", false);
            scheduleReconnect();
            return;
        }
        if (gatt != null) {
            gatt.close();
            gatt = null;
        }
        status("Připojuji " + deviceName + "…", false);
        BluetoothDevice d = a.getRemoteDevice(address);
        gatt = d.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE);
    }

    private void scheduleReconnect() {
        main.removeCallbacks(reconnect);
        if (wantConnected) main.postDelayed(reconnect, 3000);
    }

    private void status(String text, boolean streaming) {
        main.post(() -> listener.onStatus(text, streaming));
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                status("Připojeno, hledám službu tepu…", false);
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                g.close();
                if (g == gatt) gatt = null;
                status(wantConnected ? "Spojení ztraceno, zkouším znovu…" : "Odpojeno", false);
                scheduleReconnect();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService s = g.getService(HR_SERVICE);
            BluetoothGattCharacteristic c = s == null ? null : s.getCharacteristic(HR_MEASUREMENT);
            if (c == null) {
                wantConnected = false;
                status(deviceName + " nevysílá standardní tep (služba 0x180D chybí)", false);
                g.disconnect();
                return;
            }
            g.setCharacteristicNotification(c, true);
            BluetoothGattDescriptor d = c.getDescriptor(CCCD);
            if (d != null) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            }
            status("Tep: " + deviceName, true);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (!HR_MEASUREMENT.equals(c.getUuid())) return;
            int bpm = parse(value);
            if (bpm > 0) main.post(() -> listener.onHeartRate(bpm));
        }
    };

    /** Heart Rate Measurement: bit 0 příznaků určuje, jestli je hodnota uint8 nebo uint16. */
    static int parse(byte[] v) {
        if (v == null || v.length < 2) return 0;
        int flags = v[0] & 0xff;
        if ((flags & 0x01) != 0) {
            if (v.length < 3) return 0;
            return (v[1] & 0xff) | ((v[2] & 0xff) << 8);
        }
        return v[1] & 0xff;
    }
}
