## NurApiAndroid
Android support library for Nordic ID RFID readers. It adds the Android-specific parts on top of
[NurApi](https://github.com/NordicID/nur_nurapi_java), the Java API for NUR module based readers:

- **Transports** for connecting a reader over Bluetooth LE, USB or TCP/IP, with automatic reconnect
- **Device discovery** (BLE scan, USB, Ethernet and mDNS) and a ready-made device selection dialog
- **Accessory extension** for reader features outside RFID: barcode imager, battery, beep, vibration, configuration

Requires Android 5.0 (API 21) or newer.

### Documentation
- [NurApi API reference](https://nordicid.github.io/nur_nurapi_java/)
- [Tutorial of creating Android project and samples](https://github.com/NordicID/nur_sample_android)
- [Nordic ID RFID Demo repository](https://github.com/NordicID/nur_tools_rfiddemo_android)

### Adding the library to your app

**1. Get the AAR.** Download `NurApiAndroid.aar` from [Releases](https://github.com/NordicID/nur_nurapi_android/releases)
(also available in [prebuilt/](prebuilt)) and copy it to your app module, for example `app/libs/`.

**2. Add the Nordic ID Maven repository** to `settings.gradle` (or to `allprojects.repositories` in the top-level `build.gradle`):

```groovy
repositories {
    google()
    mavenCentral()
    maven {
        url 'https://raw.githubusercontent.com/NordicID/nur_sdk/master/java/maven'
        content { includeGroup 'com.nordicid' }
    }
}
```

**3. Add the dependencies** to your app module's `build.gradle`:

```groovy
dependencies {
    implementation files('libs/NurApiAndroid.aar')
    implementation 'com.nordicid:nurapi:1.13.0'
    implementation 'no.nordicsemi.android.support.v18:scanner:1.6.0'
}
```

NurApiAndroid does not bundle NurApi; your app provides it. This release is built against NurApi 1.13.0.
A local AAR file does not bring its own dependencies, so the BLE scanner library must be added too.

**4. Declare the device dialog and the BLE service** in your app's `AndroidManifest.xml`, inside `<application>`.
They are not merged automatically from the library:

```xml
<activity
    android:name="com.nordicid.nurapi.NurDeviceListActivity"
    android:exported="false"
    android:theme="@android:style/Theme.Dialog" />

<service
    android:name="com.nordicid.nurapi.UartService"
    android:exported="false" />
```

**5. Request runtime permissions** before scanning or connecting. The library declares the permissions in its
manifest, but your app must request them from the user:

| Android version | Permissions to request |
|---|---|
| 12 (API 31) and newer | `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` |
| 11 (API 30) and older | `ACCESS_FINE_LOCATION` (needed for BLE scanning) |

Calls that need a missing Bluetooth permission throw `SecurityException`.

### Connecting to a reader

Show the device dialog, then create a transport for the device the user picked:

```java
NurApi api = new NurApi();
NurApiAutoConnectTransport transport;

void selectReader() {
    // Lists BLE, USB and Ethernet readers. Other overloads choose device types, scan time and dialog colour.
    NurDeviceListActivity.startDeviceRequest(this, api);
}

@Override
protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode != NurDeviceListActivity.REQUEST_SELECT_DEVICE) return;

    // Note: compare with NurDeviceListActivity.RESULT_OK (1), not Activity.RESULT_OK (-1)
    if (resultCode != NurDeviceListActivity.RESULT_OK || data == null) return;

    try {
        NurDeviceSpec spec = new NurDeviceSpec(data.getStringExtra(NurDeviceListActivity.SPECSTR));
        if (transport != null) transport.dispose();
        transport = NurDeviceSpec.createAutoConnectTransport(this, api, spec);
        transport.setAddress(spec.getAddress()); // starts connecting; reconnects automatically
    } catch (Exception e) {
        // Unknown device type or connection setup failed
    }
}

@Override
protected void onDestroy() {
    super.onDestroy();
    if (transport != null) transport.dispose(); // closes the connection
}
```

Use `api.setListener(...)` to receive connection and tag events. To reconnect to the same reader on the next start
without showing the dialog, save `spec.getSpec()` and restore it with `new NurDeviceSpec(savedString)`.

Lifecycle notes:
- Call `transport.onResume()` from your activity's `onResume()`.
- `transport.onStop()` disconnects the reader. Call it only if the connection should close when your app goes to the background.
- `dispose()` and `onDestroy()` both close the connection.
- Calling `BleScanner.init()` is optional; the library initializes the BLE scanner when it needs it.
  Versions up to 2.3.0 need `BleScanner.init(context)` before any BLE scan or connection, and close
  BLE and USB connections only with `dispose()`.

To scan without the built-in dialog, use `NurDeviceScanner` with a `NurDeviceScannerListener`.

### Accessory features

`com.nordicid.nuraccessory.NurAccessoryExtension` gives access to the reader's other hardware:

```java
NurAccessoryExtension acc = new NurAccessoryExtension(api);
acc.registerBarcodeResultListener(result -> {
    if (result.status == NurApiErrors.NUR_SUCCESS) Log.i("Barcode", result.strBarcode);
});
acc.readBarcodeAsync(5000);              // scan a barcode, timeout 5 s
NurAccessoryBattery batt = acc.getBatteryInfo();
acc.beepAsync(100);
```

### Building the library

Requirements:
- JDK 17
- Android SDK with platform 34. Set `ANDROID_HOME`, or `sdk.dir` in `local.properties`.

```
./gradlew assembleRelease
```

The AAR is written to `NurApiAndroid/build/outputs/aar/` and copied to `prebuilt/NurApiAndroid.aar`.
NurApi is downloaded from the Nordic ID Maven repository; its version is set in `NurApiAndroid/build.gradle`.
Pushing a `v*` tag builds the AAR in GitHub Actions and attaches it to a GitHub release.

### License
All source files in this repository are provided under terms specified in [LICENSE](LICENSE) file.
