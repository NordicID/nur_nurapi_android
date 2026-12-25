package com.nordicid.nurapi;

import no.nordicsemi.android.support.v18.scanner.BluetoothLeScannerCompat;
import no.nordicsemi.android.support.v18.scanner.ScanCallback;
import no.nordicsemi.android.support.v18.scanner.ScanRecord;
import no.nordicsemi.android.support.v18.scanner.ScanResult;
import no.nordicsemi.android.support.v18.scanner.ScanSettings;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Created by Mikko on 13.6.2017.
 */

public class BleScanner {

    public static final String TAG = "BleScanner";

    public interface BleScannerListener {
        void onBleDeviceFound(final BluetoothDevice device, final String name, final int rssi);
    }
    public interface BleScannerListenerEx {
        void onBleDeviceFound(final ScanResult scanResult);
    }

    private BluetoothAdapter mBluetoothAdapter;
    private BluetoothLeScannerCompat mScanner;
    private final Handler mHandler;

    private boolean mScanning = false;

    private Context mOwner;

    private final List<BleScannerListener> mListeners = new ArrayList<>();
    private final List<BleScannerListenerEx> mListenersEx = new ArrayList<>();

    private int listenerCount() {
        return (mListeners.size() + mListenersEx.size());
    }

    private BleScanner(Context context) {
        mOwner = context;
        mHandler = new Handler(Looper.getMainLooper());
        Log.i(TAG, "BleScanner() mOwner " + mOwner);
    }

    static BleScanner gInstance = null;

    /**
     * Initialize the scanner. The library calls this itself when needed, so apps no longer have to.
     * The application context is kept, so passing an Activity does not leak it.
     */
    static synchronized public void init(Context context) {
        if (context == null) {
            Log.e(TAG, "init() Context is NULL");
        } else if (context.getApplicationContext() != null) {
            context = context.getApplicationContext();
        }

        if (gInstance == null)
            gInstance = new BleScanner(context);
        else if (context != null)
            gInstance.mOwner = context;
    }

    /** Initialize from the given context only if nobody has done it yet. */
    static synchronized void ensureInit(Context context) {
        if (gInstance == null)
            init(context);
    }

    static public BleScanner getInstance() {
        return gInstance;
    }

    public void registerScanListener(BleScannerListener listener){
        if (!mListeners.contains(listener))
            mListeners.add(listener);

        scanDevices();
    }

    public void unregisterListener(BleScannerListener listener) {
        mListeners.remove(listener);
    }

    public void registerScanListenerEx(BleScannerListenerEx listener){
        if (!mListenersEx.contains(listener))
            mListenersEx.add(listener);

        scanDevices();
    }

    public void unregisterListenerEx(BleScannerListenerEx listener) {
        mListenersEx.remove(listener);
    }

    boolean isLocationServicesEnabled() {
        int locationMode = Settings.Secure.LOCATION_MODE_OFF;

        try {
            locationMode = Settings.Secure.getInt(mOwner.getContentResolver(), Settings.Secure.LOCATION_MODE);
            Log.d(TAG, "locationMode = " + locationMode);
        } catch (Settings.SettingNotFoundException e) {
            e.printStackTrace();
        }

        return (locationMode != Settings.Secure.LOCATION_MODE_OFF);
    }

    private static final int SCAN_PERIOD_MS = 20000;
    private static final int SCAN_RETRY_MS = 2000;

    private final Runnable mScanTimeout = this::onScanFinished;
    private final Runnable mRestartScan = this::onScanStarted;

    private void scheduleRestart(int delayMs) {
        mHandler.removeCallbacks(mRestartScan);
        if (listenerCount() > 0)
            mHandler.postDelayed(mRestartScan, delayMs);
    }

    private void onScanStarted() {
        Log.i(TAG,"onScanStarted() mScanning " + mScanning);

        if (mScanning)
            return;

        // Scanning resumes from mBtStateReceiver when Bluetooth turns back on.
        if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled())
        {
            Log.w(TAG, "BT not ON");
            return;
        }

        if (mScanner == null)
            mScanner = BluetoothLeScannerCompat.getScanner();

        ScanSettings settings = new ScanSettings.Builder()
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .setReportDelay(0).build();

        // A new callback for every scan: if stopping an earlier scan failed (e.g. Bluetooth was
        // turned off), the scanner library still holds the old callback and would reject it.
        SessionScanCallback callback = new SessionScanCallback();
        try {
            mScanner.startScan(null, settings, callback);
        } catch (Exception e) {
            Log.e(TAG, "startScan failed: " + e);
            scheduleRestart(SCAN_RETRY_MS);
            return;
        }

        mScanCallback = callback;
        mScanning = true;

        // Stops scanning after a pre-defined scan period.
        mHandler.removeCallbacks(mScanTimeout);
        mHandler.postDelayed(mScanTimeout, SCAN_PERIOD_MS);
    }

    private void stopCurrentScan() {
        SessionScanCallback callback = mScanCallback;
        mScanCallback = null;
        mScanning = false;
        if (callback != null && mScanner != null) {
            try {
                mScanner.stopScan(callback);
            } catch (Exception e) {
                Log.e(TAG, "stopScan failed: " + e.getMessage());
            }
        }
    }

    private boolean mBtStateReceiverRegistered = false;

    /** Restart scanning when Bluetooth comes back on, so readers waiting to reconnect are found again. */
    private final BroadcastReceiver mBtStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            Log.i(TAG, "Bluetooth state " + state + "; listeners " + listenerCount());
            if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                mHandler.removeCallbacks(mScanTimeout);
                mHandler.removeCallbacks(mRestartScan);
                stopCurrentScan();
            } else if (state == BluetoothAdapter.STATE_ON) {
                scheduleRestart(1000);
            }
        }
    };

    private void registerBtStateReceiver() {
        if (mBtStateReceiverRegistered || mOwner == null)
            return;
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            mOwner.registerReceiver(mBtStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else
            mOwner.registerReceiver(mBtStateReceiver, filter);
        mBtStateReceiverRegistered = true;
    }

    static public Set<BluetoothDevice> getPairedDevices() throws SecurityException {
        BluetoothManager bluetoothManager = (BluetoothManager)getInstance().mOwner.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bluetoothManager == null) {
            return new HashSet<>();
        }
        BluetoothAdapter adapter = bluetoothManager.getAdapter();
        if (adapter == null) {
            return new HashSet<>();
        }
        return adapter.getBondedDevices();
    }

    static public boolean isBleDevice(BluetoothDevice device) throws SecurityException {
        // Log.w(TAG, "NOT BLE device; " + device.getAddress() + "; " + device.getType());
        return device.getType() == BluetoothDevice.DEVICE_TYPE_LE || device.getType() == BluetoothDevice.DEVICE_TYPE_UNKNOWN;
    }

    private void onDeviceFound(final ScanResult result) {

        BluetoothDevice device = result.getDevice();
        ScanRecord record = result.getScanRecord();
        String name = (record != null) ? record.getDeviceName() : null;
        int rssi = result.getRssi();

        // Log.i(TAG, "onDeviceFound() " + device.getAddress() + "; name " + name + "; rssi " + rssi);

        if (listenerCount() == 0) {
            //Log.i(TAG, "onDeviceFound() No listeners");
            return;
        }

        if (name == null || !isBleDevice(device)) {
            return;
        }

        // Log.i(TAG, "onDeviceFound() " + device.getAddress() + "; name " + name + "; rssi " + rssi);

        List<BleScannerListener> listeners = new ArrayList<>(mListeners);
        for (BleScannerListener l : listeners) {
            l.onBleDeviceFound(device, name, rssi);
        }

        List<BleScannerListenerEx> listenersEx = new ArrayList<>(mListenersEx);
        for (BleScannerListenerEx lex : listenersEx) {
            lex.onBleDeviceFound(result);
        }
    }

    private void onScanFinished() {
        Log.i(TAG, "onScanFinished() mScanning " + mScanning + "; mListeners " + mListeners.size());

        stopCurrentScan();

        if (listenerCount() > 0) {
            Log.i(TAG, "onScanFinished() restart scan");
            scheduleRestart(500);
        }
    }

    private void showToast(final int strRes)
    {
        new Handler(mOwner.getMainLooper()).post(() -> Toast.makeText(mOwner, strRes, Toast.LENGTH_SHORT).show());
    }

    private void scanDevices() {

        Log.i(TAG, "scanDevices() mOwner " + mOwner);

        // Use this check to determine whether BLE is supported on the device.  Then you can
        // selectively disable BLE-related features.
        if (mOwner.getPackageManager() != null && !mOwner.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            Log.e(TAG, "BT not supported; missing feature: " + PackageManager.FEATURE_BLUETOOTH_LE);
            // showToast(R.string.ble_not_supported);
            return;
        }

        // Initializes a Bluetooth adapter.  For API level 18 and above, get a reference to
        // BluetoothAdapter through BluetoothManager.
        BluetoothManager bluetoothManager =
                (BluetoothManager) mOwner.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bluetoothManager == null) {
            Log.w(TAG, "BT not supported; BT service not available");
            showToast(R.string.ble_not_supported);
            return;
        }

        if (mBluetoothAdapter == null) {
            mBluetoothAdapter = bluetoothManager.getAdapter();
        }
        // Checks if Bluetooth is supported on the device.
        if (mBluetoothAdapter == null) {
            Log.w(TAG, "BT not supported; BT adapter not available");
            // showToast(R.string.ble_not_supported);
            return;
        }

        registerBtStateReceiver();

        // If requesting only BT devices, check for BT on
        if (!mBluetoothAdapter.isEnabled())
        {
            Log.w(TAG, "BT not ON");
            showToast(R.string.text_bt_not_on);
            return;
        }

        Configuration config = mOwner.getResources().getConfiguration();
        boolean isWatch = (config.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_WATCH;
        if (!isWatch) {
            // Location ON is required for android M or newer (location not required for watch..
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !isLocationServicesEnabled()) {
                Log.w(TAG, "Location not ON; BT search not available");
                showToast(R.string.text_location_not_on);
                // return; // Do not return, it might still work.. some xiaomi miui8 phones for example
            }
        }

        if (mScanner == null)
            mScanner = BluetoothLeScannerCompat.getScanner();

        onScanStarted();
    }

    /** Callback of the scan in progress; results from any older callback are ignored. */
    private SessionScanCallback mScanCallback = null;

    private class SessionScanCallback extends ScanCallback {
        private boolean isCurrent() {
            return mScanning && this == mScanCallback;
        }

        @Override
        public void onScanResult(final int callbackType, final ScanResult result) {
            if (!isCurrent()) {
                Log.d(TAG, "onScanResult() Got event while NOT scanning");
                return;
            }
            onDeviceFound(result);
        }

        @Override
        public void onBatchScanResults(final List<ScanResult> results) {
            Log.i(TAG, "onBatchScanResults() Found " + results.size() + " BLE devices");
            if (!isCurrent()) {
                Log.d(TAG, "onBatchScanResults() Got event while NOT scanning");
                return;
            }

            for (final ScanResult result : results)
            {
                onDeviceFound(result);
                if (!isCurrent()) {
                    break;
                }
            }
        }

        @Override
        public void onScanFailed(final int errorCode) {
            Log.e(TAG, "onScanFailed " + errorCode);
            if (this == mScanCallback) {
                // The scan never really started; try again shortly.
                mHandler.removeCallbacks(mScanTimeout);
                mScanCallback = null;
                mScanning = false;
                scheduleRestart(SCAN_RETRY_MS);
            }
        }
    }

}
