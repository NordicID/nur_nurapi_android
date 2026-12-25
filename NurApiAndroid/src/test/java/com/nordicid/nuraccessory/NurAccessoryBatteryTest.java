package com.nordicid.nuraccessory;

import com.nordicid.nurapi.NurApiException;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class NurAccessoryBatteryTest {

    /** Battery reply: flags (u16), percentage (u8), voltage, current, capacity (s16), little-endian. */
    private static byte[] reply(int flags, int percentage, int voltage, int current, int capacity) {
        return ByteBuffer.allocate(NurAccessoryBattery.SZ_BATTERY_REPLY).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) flags)
                .put((byte) percentage)
                .putShort((short) voltage)
                .putShort((short) current)
                .putShort((short) capacity)
                .array();
    }

    @Test
    public void deserializesChargingBattery() throws Exception {
        NurAccessoryBattery b = NurAccessoryBattery.deserializeBatteryReply(reply(1, 85, 3950, 500, 1500));

        assertTrue(b.charging);
        assertEquals(85, b.percentage);
        assertEquals(3950, b.voltage);
        assertEquals(500, b.current);
        assertEquals(1500, b.capacity);
    }

    @Test
    public void currentIsSigned() throws Exception {
        NurAccessoryBattery b = NurAccessoryBattery.deserializeBatteryReply(reply(0, 40, 3700, -120, 1500));

        assertFalse(b.charging);
        assertEquals(-120, b.current);
        assertEquals("-120mA", b.getCurrentString());
    }

    @Test
    public void unknownPercentageIsMarkedInvalid() throws Exception {
        NurAccessoryBattery b = NurAccessoryBattery.deserializeBatteryReply(reply(0, 0xFF, 3700, 0, 1500));

        assertEquals(NurAccessoryExtension.INTVALUE_NOT_VALID, b.percentage);
        assertEquals("N/A", b.getPercentageString());
    }

    @Test
    public void onlyLowestFlagBitMeansCharging() throws Exception {
        assertFalse(NurAccessoryBattery.deserializeBatteryReply(reply(0xFFFE, 50, 3800, 0, 0)).charging);
        assertTrue(NurAccessoryBattery.deserializeBatteryReply(reply(0x0101, 50, 3800, 0, 0)).charging);
    }

    @Test
    public void extraTrailingBytesAreIgnored() throws Exception {
        byte[] longer = new byte[NurAccessoryBattery.SZ_BATTERY_REPLY + 4];
        System.arraycopy(reply(1, 60, 3800, 10, 2000), 0, longer, 0, NurAccessoryBattery.SZ_BATTERY_REPLY);

        NurAccessoryBattery b = NurAccessoryBattery.deserializeBatteryReply(longer);

        assertEquals(60, b.percentage);
        assertEquals(2000, b.capacity);
    }

    @Test
    public void rejectsNullAndShortReplies() {
        assertThrows(NurApiException.class, () -> NurAccessoryBattery.deserializeBatteryReply(null));
        assertThrows(NurApiException.class,
                () -> NurAccessoryBattery.deserializeBatteryReply(new byte[NurAccessoryBattery.SZ_BATTERY_REPLY - 1]));
    }

    @Test
    public void formatsValidValues() throws Exception {
        NurAccessoryBattery b = NurAccessoryBattery.deserializeBatteryReply(reply(0, 100, 4100, 0, 3000));

        assertEquals("100%", b.getPercentageString());
        assertEquals("4100mV", b.getVoltageString());
        assertEquals("3000mAh", b.getCapacityString());
    }

    @Test
    public void formatsInvalidValuesAsNotAvailable() {
        NurAccessoryBattery b = new NurAccessoryBattery();

        assertEquals("N/A", b.getPercentageString());
        assertEquals("N/A", b.getVoltageString());
        assertEquals("N/A", b.getCapacityString());

        b.percentage = 101;
        assertEquals("N/A", b.getPercentageString());
    }

    @Test
    public void queryCommandIsGetBatteryInfo() {
        assertArrayEquals(new byte[] { NurAccessoryBattery.ACC_EXT_GET_BATT_INFO }, NurAccessoryBattery.getQueryCommand());
    }
}
