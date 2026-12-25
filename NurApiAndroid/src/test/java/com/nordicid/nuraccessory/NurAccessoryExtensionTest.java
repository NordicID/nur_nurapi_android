package com.nordicid.nuraccessory;

import com.nordicid.nurapi.NurApi;
import com.nordicid.nurapi.NurApiErrors;
import com.nordicid.nurapi.NurApiException;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class NurAccessoryExtensionTest {

    /** NurApi that records accessory commands instead of sending them to a reader. */
    static class FakeApi extends NurApi {
        int lastCommand = -1;
        byte[] lastPayload;
        byte[] reply = new byte[0];
        Exception failure;

        @Override
        public byte[] customCmd(int cmd, byte[] payload) throws Exception {
            lastCommand = cmd;
            lastPayload = payload;
            if (failure != null)
                throw failure;
            return reply;
        }
    }

    private FakeApi api;
    private NurAccessoryExtension ext;

    @Before
    public void setUp() {
        api = new FakeApi();
        ext = new NurAccessoryExtension(api);
    }

    // --- splitByChar ---

    @Test
    public void splitByCharTrimsAndDropsEmptyFields() {
        assertArrayEquals(new String[] { "a", "b", "c" }, NurAccessoryExtension.splitByChar(" a; b ;;c ", ';'));
    }

    @Test
    public void splitByCharCanKeepEmptyFields() {
        assertArrayEquals(new String[] { "a", "b", "", "c" },
                NurAccessoryExtension.splitByChar(" a; b ;;c ", ';', false));
    }

    @Test
    public void splitByCharTreatsRegexCharactersLiterally() {
        assertArrayEquals(new String[] { "1", "2", "3" }, NurAccessoryExtension.splitByChar("1.2.3", '.'));
        assertArrayEquals(new String[] { "a", "b" }, NurAccessoryExtension.splitByChar("a|b", '|'));
    }

    @Test
    public void splitByCharWithLetterSeparator() {
        assertArrayEquals(new String[] { "1", "2" }, NurAccessoryExtension.splitByChar("1d2", 'd'));
    }

    // --- makeIntegerVersion ---

    @Test
    public void makeIntegerVersionPacksThreeBytes() {
        assertEquals(0x010203, ext.makeIntegerVersion("1.2.3"));
        assertEquals(0xFFFFFF, ext.makeIntegerVersion("255.255.255"));
        assertEquals(0x020A00, ext.makeIntegerVersion(" 2 . 10 . 0 "));
    }

    @Test
    public void makeIntegerVersionOrdersVersions() {
        assertTrue(ext.makeIntegerVersion("2.0.0") > ext.makeIntegerVersion("1.255.255"));
        assertTrue(ext.makeIntegerVersion("1.10.0") > ext.makeIntegerVersion("1.9.9"));
    }

    @Test
    public void makeIntegerVersionRejectsInvalidInput() {
        int invalid = NurAccessoryExtension.INTVALUE_NOT_VALID;
        assertEquals(invalid, ext.makeIntegerVersion(null));
        assertEquals(invalid, ext.makeIntegerVersion(""));
        assertEquals(invalid, ext.makeIntegerVersion("1.2"));
        assertEquals(invalid, ext.makeIntegerVersion("1.2.3.4"));
        assertEquals(invalid, ext.makeIntegerVersion("1.2.256"));
        assertEquals(invalid, ext.makeIntegerVersion("1.-2.3"));
        assertEquals(invalid, ext.makeIntegerVersion("a.b.c"));
    }

    // --- interpretEventData (barcode events) ---

    private static byte[] barcodeEvent(byte[] text) {
        byte[] data = new byte[text.length + 1];
        data[0] = 1; // barcode event id
        System.arraycopy(text, 0, data, 1, text.length);
        return data;
    }

    @Test
    public void decodesBarcode() {
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        assertTrue(ext.interpretEventData(NurApiErrors.NUR_SUCCESS,
                barcodeEvent("6416047003014".getBytes(StandardCharsets.US_ASCII)), result));

        assertEquals(NurApiErrors.NUR_SUCCESS, result.status);
        assertEquals("6416047003014", result.strBarcode);
    }

    @Test
    public void decodesBarcodeWithConfiguredCharset() {
        Charset sjis = Charset.forName("Shift_JIS");
        ext.setBarcodeDecodingScheme("Shift_JIS");
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, barcodeEvent("日本".getBytes(sjis)), result);

        assertEquals("日本", result.strBarcode);
        assertEquals("Shift_JIS", ext.getBarcodeDecodingScheme());
    }

    @Test
    public void unknownCharsetFallsBackToUtf8() {
        ext.setBarcodeDecodingScheme("no-such-charset");
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, barcodeEvent("Ä1".getBytes(StandardCharsets.UTF_8)), result);

        assertEquals("Ä1", result.strBarcode);
    }

    @Test
    public void errorStatusGivesEmptyBarcode() {
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();
        result.strBarcode = "old";

        assertTrue(ext.interpretEventData(NurApiErrors.NOT_READY, barcodeEvent(new byte[] { 'X' }), result));

        assertEquals(NurApiErrors.NOT_READY, result.status);
        assertEquals("", result.strBarcode);
        assertTrue(ext.isNotSupportedError(result.status));
    }

    @Test
    public void nonBarcodeEventGivesEmptyBarcode() {
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, new byte[] { 2, 'X' }, result);
        assertEquals("", result.strBarcode);

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, null, result);
        assertEquals("", result.strBarcode);
    }

    @Test
    public void emptyBarcodeIsAllowed() {
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, new byte[] { 1 }, result);

        assertEquals("", result.strBarcode);
    }

    @Test
    public void zeroLengthEventDataDoesNotThrow() {
        AccessoryBarcodeResult result = new AccessoryBarcodeResult();

        ext.interpretEventData(NurApiErrors.NUR_SUCCESS, new byte[0], result);

        assertEquals("", result.strBarcode);
    }

    // --- command encoding and reply parsing through customCmd ---

    @Test
    public void beepEncodesDurationLittleEndian() throws Exception {
        ext.beepAsync(0x0302);

        assertEquals(NurAccessoryExtension.NUR_CMD_ACC_EXT, api.lastCommand);
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_BEEP_ASYNC, 0x02, 0x03 }, api.lastPayload);
    }

    @Test
    public void readBarcodeEncodesTimeout() throws Exception {
        ext.readBarcodeAsync(5000);

        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_READ_BARCODE_ASYNC, (byte) 0x88, 0x13 }, api.lastPayload);
    }

    @Test
    public void vibrateEncodesCountAndLength() throws Exception {
        ext.vibrate(300, 2);
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_VIBRATE, 2, 0x2C, 0x01 }, api.lastPayload);

        ext.vibrate(100);
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_VIBRATE, 1, 100, 0 }, api.lastPayload);
    }

    @Test
    public void imagerPowerAndAimCommands() throws Exception {
        ext.imagerPower(true);
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_IMAGER, NurAccessoryExtension.ACC_EXT_IMAGER_POWER, 1 }, api.lastPayload);

        ext.imagerAIM(false);
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_IMAGER, NurAccessoryExtension.ACC_EXT_IMAGER_AIM, 0 }, api.lastPayload);
    }

    @Test
    public void imagerCmdConvertsOpticonMenuLabel() throws Exception {
        api.reply = new byte[] { 0x06 };

        byte[] reply = ext.imagerCmd("@MENU_OPTO@ZZ@BCD@ZZ@OTHER", NurAccessoryExtension.IMAGER_TYPE_OPTICON);

        assertArrayEquals(new byte[] { 0x06 }, reply);
        assertArrayEquals(new byte[] {
                NurAccessoryExtension.ACC_EXT_IMAGER, NurAccessoryExtension.ACC_EXT_IMAGER_CMD,
                6, 0x1B, '[', 'B', 'C', 'D', 0x0D }, api.lastPayload);
    }

    @Test
    public void imagerCmdConvertsSeveralCommands() throws Exception {
        ext.imagerCmd("@MENU_OPTO@ZZ@U2@BCD@ZZ@OTHER", NurAccessoryExtension.IMAGER_TYPE_OPTICON);

        assertArrayEquals(new byte[] {
                NurAccessoryExtension.ACC_EXT_IMAGER, NurAccessoryExtension.ACC_EXT_IMAGER_CMD,
                8, 0x1B, 'U', '2', '[', 'B', 'C', 'D', 0x0D }, api.lastPayload);
    }

    @Test
    public void imagerCmdWithoutMenuLabelReturnsNull() throws Exception {
        assertNull(ext.imagerCmd("NOT_A_MENU_LABEL", NurAccessoryExtension.IMAGER_TYPE_OPTICON));
        assertEquals(-1, api.lastCommand);
    }

    @Test
    public void imagerCmdRejectsUnknownImagerType() {
        assertThrows(NurApiException.class, () -> ext.imagerCmd("@MENU_OPTO@ZZ@BCD@ZZ@OTHER", 99));
    }

    @Test
    public void imagerCmdWithShortTrailingField() throws Exception {
        ext.imagerCmd("@MENU_OPTO@ZZ@BCD@ZZ", NurAccessoryExtension.IMAGER_TYPE_OPTICON);
        assertArrayEquals(new byte[] {
                NurAccessoryExtension.ACC_EXT_IMAGER, NurAccessoryExtension.ACC_EXT_IMAGER_CMD,
                6, 0x1B, '[', 'B', 'C', 'D', 0x0D }, api.lastPayload);

        ext.imagerCmd("@MENU_OPTO@ZZ@BCD@ZZ@", NurAccessoryExtension.IMAGER_TYPE_OPTICON);
        assertEquals(9, api.lastPayload.length);
    }

    @Test
    public void imagerCmdWithShortOrEmptyStringReturnsNull() throws Exception {
        assertNull(ext.imagerCmd("@MENU", NurAccessoryExtension.IMAGER_TYPE_OPTICON));
        assertNull(ext.imagerCmd("", NurAccessoryExtension.IMAGER_TYPE_OPTICON));
        assertEquals(-1, api.lastCommand);
    }

    @Test
    public void nullApiIsAllowedUntilACommandIsSent() {
        NurAccessoryExtension detached = new NurAccessoryExtension(null);
        detached.unregisterBarcodeResultListener();

        assertThrows(NurApiException.class, () -> detached.getFwVersion());
        assertThrows(NurApiException.class, () -> detached.cancelBarcodeAsync());
    }

    @Test
    public void shortRepliesThrowInsteadOfCrashing() {
        api.reply = new byte[0];

        assertThrows(NurApiException.class, () -> ext.isWirelessChargingOn());
        assertThrows(NurApiException.class, () -> ext.getBattVoltage());
    }

    @Test
    public void batteryStateFromVoltage() throws Exception {
        api.reply = new byte[] { (byte) 0x3C, 0x0F }; // 3900 mV
        assertEquals("Moderate", ext.getBattState());
        assertEquals(NurAccessoryBattery.ACC_EXT_GET_BATT, api.lastPayload[0]);

        api.reply = new byte[] { (byte) 0x3D, 0x0F }; // 3901 mV
        assertEquals("Good", ext.getBattState());

        api.reply = new byte[] { (byte) 0x74, 0x0E }; // 3700 mV
        assertEquals("Low", ext.getBattState());

        api.reply = new byte[] { (byte) 0xAC, 0x0D }; // 3500 mV
        assertEquals("Critical", ext.getBattState());
    }

    @Test
    public void getFwVersionParsesReply() throws Exception {
        api.reply = "5.1.3 EXA51;2.0.0".getBytes(StandardCharsets.UTF_8);

        NurAccessoryVersionInfo v = ext.getFwVersion();

        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_GET_FWVERSION }, api.lastPayload);
        assertEquals("5.1.3", v.getApplicationVersion());
        assertEquals("2.0.0", v.getBootloaderVersion());
        assertTrue(ext.isSupported());
    }

    @Test
    public void isSupportedIsFalseWhenCommandFails() {
        api.failure = new NurApiException("no reply", NurApiErrors.NOT_READY);

        assertFalse(ext.isSupported());
    }

    @Test
    public void getHwHealthSplitsKeyValuePairs() throws Exception {
        api.reply = "IMAGER=OK;NUR=FAIL".getBytes(StandardCharsets.US_ASCII);

        String[][] health = ext.getHwHealth();

        assertEquals(2, health.length);
        assertArrayEquals(new String[] { "IMAGER", "OK" }, health[0]);
        assertArrayEquals(new String[] { "NUR", "FAIL" }, health[1]);
    }

    @Test
    public void getHwHealthWithEmptyReplyThrows() {
        assertThrows(NurApiException.class, () -> ext.getHwHealth());
    }

    @Test
    public void wirelessChargingStatus() throws Exception {
        api.reply = new byte[] { 1 };
        assertTrue(ext.isWirelessChargingOn());
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_ON, ext.setWirelessChargingOn(true));
        assertArrayEquals(new byte[] { NurAccessoryExtension.ACC_EXT_WIRELESS_CHARGE, 1 }, api.lastPayload);

        api.reply = new byte[] { 0 };
        assertFalse(ext.isWirelessChargingOn());
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_OFF, ext.setWirelessChargingOn(false));

        api.reply = new byte[0];
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_FAIL, ext.setWirelessChargingOn(true));
    }

    @Test
    public void wirelessChargingErrorsMapToStatusCodes() {
        api.failure = new NurApiException("refused", NurApiErrors.NOT_READY);
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_REFUSED, ext.setWirelessChargingOn(true));

        api.failure = new NurApiException("hw", NurApiErrors.HW_MISMATCH);
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_NOT_SUPPORTED, ext.setWirelessChargingOn(true));

        api.failure = new RuntimeException("io");
        assertEquals(NurAccessoryExtension.WIRELESS_CHARGING_FAIL, ext.setWirelessChargingOn(true));
    }

    @Test
    public void getConfigAndBatteryInfoUseTheirQueryCommands() throws Exception {
        api.reply = new byte[] { 1, 0, 50, (byte) 0x6C, 0x0E, 0, 0, (byte) 0xDC, 0x05 };
        NurAccessoryBattery batt = ext.getBatteryInfo();
        assertArrayEquals(NurAccessoryBattery.getQueryCommand(), api.lastPayload);
        assertEquals(50, batt.percentage);
        assertEquals(3692, batt.voltage);
        assertEquals(1500, batt.capacity);

        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.name = "R";
        byte[] serialized = NurAccessoryConfig.serializeConfiguration(cfg);
        api.reply = java.util.Arrays.copyOfRange(serialized, 1, serialized.length);
        assertEquals("R", ext.getConfig().name);
        assertArrayEquals(NurAccessoryConfig.getQueryCommand(), api.lastPayload);

        ext.setConfig(cfg);
        assertArrayEquals(serialized, api.lastPayload);
    }
}
