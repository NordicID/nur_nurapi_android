package com.nordicid.nuraccessory;

import com.nordicid.nurapi.NurApiException;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static com.nordicid.nuraccessory.NurAccessoryConfig.*;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class NurAccessoryConfigTest {

    /** Builds a configuration reply in the current (50-byte) format, little-endian. */
    private static byte[] newFormatReply(int configValue, int flags, String name,
                                         int barcodeTimeout, int rfidTimeout, int maxTags) {
        ByteBuffer b = ByteBuffer.allocate(APP_CTX_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(APP_PERM_SIG).putInt(configValue).putInt(flags);
        byte[] nameField = Arrays.copyOf(name.getBytes(StandardCharsets.UTF_8), SZ_NAME_FIELD);
        b.put(nameField);
        b.putShort((short) barcodeTimeout).putShort((short) rfidTimeout).putShort((short) maxTags);
        return b.array();
    }

    /** Builds a configuration reply in the old (24-byte) format, little-endian. */
    private static byte[] oldFormatReply(int configValue, int flags,
                                         int barcodeTimeout, int rfidTimeout, int maxTags) {
        return ByteBuffer.allocate(APP_CTX_SIZE_OLD1).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(APP_PERM_SIG_OLD1).putInt(configValue).putInt(flags)
                .putInt(barcodeTimeout).putInt(rfidTimeout).putInt(maxTags)
                .array();
    }

    @Test
    public void deserializesNewFormat() throws Exception {
        byte[] reply = newFormatReply(DEV_FEATURE_IMAGER | CONFIG_FLAG_EXA51, APP_FL_HID_RFID,
                "EXA51 Reader", 5000, 3000, 100);

        NurAccessoryConfig cfg = NurAccessoryConfig.deserializeConfigurationReply(reply);

        assertEquals(APP_PERM_SIG, cfg.signature);
        assertEquals(DEV_FEATURE_IMAGER | CONFIG_FLAG_EXA51, cfg.configValue);
        assertEquals(APP_FL_HID_RFID, cfg.flags);
        assertEquals("EXA51 Reader", cfg.name);
        assertEquals(5000, cfg.hidBarcodeTimeout);
        assertEquals(3000, cfg.hidRFIDTimeout);
        assertEquals(100, cfg.hidRFIDMaxTags);
    }

    @Test
    public void deserializesUnsigned16BitTimeouts() throws Exception {
        byte[] reply = newFormatReply(0, 0, "x", 0xFFFF, 40000, 0);

        NurAccessoryConfig cfg = NurAccessoryConfig.deserializeConfigurationReply(reply);

        assertEquals(0xFFFF, cfg.hidBarcodeTimeout);
        assertEquals(40000, cfg.hidRFIDTimeout);
    }

    @Test
    public void deserializesOldFormat() throws Exception {
        byte[] reply = oldFormatReply(CONFIG_FLAG_EXA31, APP_FL_HID_BARCODE, 7000, 8000, 50);

        NurAccessoryConfig cfg = NurAccessoryConfig.deserializeConfigurationReply(reply);

        assertEquals(APP_PERM_SIG_OLD1, cfg.signature);
        assertEquals("NOT SUPPORTED", cfg.name);
        assertEquals(7000, cfg.hidBarcodeTimeout);
        assertEquals(8000, cfg.hidRFIDTimeout);
        assertEquals(50, cfg.hidRFIDMaxTags);
        assertTrue(cfg.getHidBarCode());
    }

    @Test
    public void oldFormatAcceptsPaddedReplyAndRejectsShortOne() throws Exception {
        byte[] reply = oldFormatReply(0, 0, 1, 2, 3);

        assertEquals(3, NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOf(reply, APP_CTX_SIZE)).hidRFIDMaxTags);
        assertThrows(NurApiException.class,
                () -> NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOf(reply, APP_CTX_SIZE_OLD1 - 1)));
    }

    @Test
    public void nameFillingWholeFieldIsKept() throws Exception {
        String name32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345";
        byte[] reply = newFormatReply(0, 0, name32, 0, 0, 0);

        assertEquals(name32, NurAccessoryConfig.deserializeConfigurationReply(reply).name);
    }

    @Test
    public void longNonAsciiNameIsTruncatedOnCharacterBoundary() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.name = "ääääääääääääääääääää"; // 20 chars, 40 bytes in UTF-8

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);
        NurAccessoryConfig back = NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOfRange(bytes, 1, bytes.length));

        assertEquals("äääääääääääääää", back.name); // 15 chars = 30 bytes, the 16th would need 32
    }

    @Test
    public void rejectsUnknownSignature() {
        byte[] reply = newFormatReply(0, 0, "x", 0, 0, 0);
        reply[0] ^= 0x01;

        assertThrows(NurApiException.class, () -> NurAccessoryConfig.deserializeConfigurationReply(reply));
    }

    @Test
    public void rejectsNullAndTruncatedReplies() {
        byte[] full = newFormatReply(0, 0, "x", 0, 0, 0);

        assertThrows(NurApiException.class, () -> NurAccessoryConfig.deserializeConfigurationReply(null));
        assertThrows(NurApiException.class, () -> NurAccessoryConfig.deserializeConfigurationReply(new byte[3]));
        assertThrows(NurApiException.class,
                () -> NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOf(full, APP_CTX_SIZE - 1)));
    }

    @Test
    public void serializesNewFormatWithSubCommandPrefix() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.configValue = 0x1234;
        cfg.flags = APP_FL_USE_PEERMGR;
        cfg.name = "Reader";
        cfg.hidBarcodeTimeout = 1000;
        cfg.hidRFIDTimeout = 2000;
        cfg.hidRFIDMaxTags = 30;

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);

        assertEquals(APP_CTX_SIZE + 1, bytes.length);
        assertEquals(ACC_EXT_SET_CFG, bytes[0]);
        byte[] expectedBody = newFormatReply(0x1234, APP_FL_USE_PEERMGR, "Reader", 1000, 2000, 30);
        assertArrayEquals(expectedBody, Arrays.copyOfRange(bytes, 1, bytes.length));
    }

    @Test
    public void serializedConfigurationRoundTrips() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.configValue = DEV_FEATURE_VIBRATOR;
        cfg.flags = APP_FL_HID_BARCODE | APP_FL_HID_RFID;
        cfg.name = "Warehouse 7";
        cfg.hidBarcodeTimeout = 4000;
        cfg.hidRFIDTimeout = 6000;
        cfg.hidRFIDMaxTags = 255;

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);
        NurAccessoryConfig back = NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOfRange(bytes, 1, bytes.length));

        assertEquals(cfg.signature, back.signature);
        assertEquals(cfg.configValue, back.configValue);
        assertEquals(cfg.flags, back.flags);
        assertEquals(cfg.name, back.name);
        assertEquals(cfg.hidBarcodeTimeout, back.hidBarcodeTimeout);
        assertEquals(cfg.hidRFIDTimeout, back.hidRFIDTimeout);
        assertEquals(cfg.hidRFIDMaxTags, back.hidRFIDMaxTags);
    }

    @Test
    public void oldFormatRoundTrips() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.deserializeConfigurationReply(oldFormatReply(1, 2, 3, 4, 5));

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);

        assertEquals(APP_CTX_SIZE_OLD1 + 1, bytes.length);
        assertArrayEquals(oldFormatReply(1, 2, 3, 4, 5), Arrays.copyOfRange(bytes, 1, bytes.length));
    }

    @Test
    public void serializeTruncatesLongNameAndKeepsTerminator() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.name = "0123456789012345678901234567890123456789";

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);
        NurAccessoryConfig back = NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOfRange(bytes, 1, bytes.length));

        assertEquals(MAX_NAME_LENGTH, back.name.length());
        assertEquals(cfg.name.substring(0, MAX_NAME_LENGTH), back.name);
    }

    @Test
    public void serializeRejectsInvalidSignature() {
        NurAccessoryConfig cfg = new NurAccessoryConfig(); // signature not set

        assertThrows(NurApiException.class, () -> NurAccessoryConfig.serializeConfiguration(cfg));
    }

    @Test
    public void nonAsciiNameRoundTrips() throws Exception {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.name = "Lukijä";

        byte[] bytes = NurAccessoryConfig.serializeConfiguration(cfg);
        NurAccessoryConfig back = NurAccessoryConfig.deserializeConfigurationReply(Arrays.copyOfRange(bytes, 1, bytes.length));

        assertEquals("Lukijä", back.name);
    }

    @Test
    public void queryCommandIsGetConfig() {
        assertArrayEquals(new byte[] { ACC_EXT_GET_CFG }, NurAccessoryConfig.getQueryCommand());
    }

    @Test
    public void flagSettersToggleOnlyTheirBit() {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();

        cfg.setHidBarcode(true);
        cfg.setHidRFID(true);
        cfg.setAllowPairingState(true);
        assertEquals(APP_FL_HID_BARCODE | APP_FL_HID_RFID | APP_FL_USE_PEERMGR, cfg.flags);

        cfg.setHidRFID(false);
        assertTrue(cfg.getHidBarCode());
        assertFalse(cfg.getHidRFID());
        assertTrue(cfg.getAllowPairingState());

        cfg.setHidBarcode(false);
        cfg.setAllowPairingState(false);
        assertEquals(0, cfg.flags);
    }

    private static NurAccessoryConfig withConfigValue(int value) {
        NurAccessoryConfig cfg = NurAccessoryConfig.allocEmpty();
        cfg.configValue = value;
        return cfg;
    }

    @Test
    public void detectsDeviceType() {
        assertEquals("EXA21", withConfigValue(0).getDeviceType());
        assertEquals("EXA31", withConfigValue(DEV_FEATURE_IMAGER | CONFIG_FLAG_EXA31).getDeviceType());
        assertEquals("EXA51", withConfigValue(DEV_FEATURE_IMAGER | CONFIG_FLAG_EXA51).getDeviceType());
        assertEquals("EXA81", withConfigValue(DEV_FEATURE_IMAGER).getDeviceType());
    }

    @Test
    public void detectsFeatures() {
        NurAccessoryConfig cfg = withConfigValue(DEV_FEATURE_IMAGER | DEV_FEATURE_WIRELESS_CHG | DEV_FEATURE_VIBRATOR);
        assertTrue(cfg.hasImagerScanner());
        assertTrue(cfg.hasWirelessCharging());
        assertTrue(cfg.hasVibrator());

        NurAccessoryConfig none = withConfigValue(0);
        assertFalse(none.hasImagerScanner());
        assertFalse(none.hasWirelessCharging());
        assertFalse(none.hasVibrator());
    }
}
