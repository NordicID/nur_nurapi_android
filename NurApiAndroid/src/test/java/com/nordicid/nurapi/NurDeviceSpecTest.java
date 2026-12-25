package com.nordicid.nurapi;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class NurDeviceSpecTest {

    @Test
    public void parsesBleSpec() {
        NurDeviceSpec spec = new NurDeviceSpec("type=BLE;addr=AA:BB:CC:DD:EE:FF;name=EXA51;bonded=true;rssi=-60");

        assertEquals("BLE", spec.getType());
        assertEquals("AA:BB:CC:DD:EE:FF", spec.getAddress());
        assertEquals("EXA51", spec.getName());
        assertTrue(spec.getBondState());
        assertEquals(-60, spec.getRSSI());
    }

    @Test
    public void parsesTcpSpec() {
        NurDeviceSpec spec = new NurDeviceSpec("type=TCP;addr=192.168.1.10:4333;port=4333;name=AR85;transport=WLAN");

        assertEquals("TCP", spec.getType());
        assertEquals("192.168.1.10:4333", spec.getAddress());
        assertEquals(4333, spec.getPort());
        assertEquals("WLAN", spec.getPart("transport", "LAN"));
    }

    @Test
    public void missingPartsReturnDefaults() {
        NurDeviceSpec spec = new NurDeviceSpec("type=USB");

        assertEquals("Unknown", spec.getAddress());
        assertEquals("Unknown", spec.getName());
        assertEquals(-1, spec.getPort());
        assertEquals(0, spec.getRSSI());
        assertFalse(spec.getBondState());
        assertEquals("LAN", spec.getPart("transport", "LAN"));
    }

    @Test
    public void invalidNumbersReturnDefaults() {
        NurDeviceSpec spec = new NurDeviceSpec("rssi=strong;port=http");

        assertEquals(0, spec.getRSSI());
        assertEquals(-1, spec.getPort());
    }

    @Test
    public void emptySpecHasUnknownType() {
        NurDeviceSpec spec = new NurDeviceSpec("");

        assertEquals("Unknown", spec.getType());
        assertEquals("", spec.getSpec());
    }

    @Test
    public void valueMayContainEqualsSign() {
        NurDeviceSpec spec = new NurDeviceSpec("name=a=b");

        assertEquals("a=b", spec.getName());
    }

    @Test
    public void keyWithoutValueIsPresentButHasNoValue() throws Exception {
        NurDeviceSpec spec = new NurDeviceSpec("type=BLE;flag");

        assertTrue(spec.hasPart("flag"));
        assertEquals("def", spec.getPart("flag", "def"));
        assertThrows(Exception.class, () -> spec.getPart("flag"));
        assertThrows(Exception.class, () -> spec.getPart("missing"));
        assertEquals("BLE", spec.getPart("type"));
    }

    @Test
    public void getPartIntAndBoolean() throws Exception {
        NurDeviceSpec spec = new NurDeviceSpec("n=42;b=TRUE;x=yes");

        assertEquals(42, spec.getPartInt("n"));
        assertTrue(spec.getPartBoolean("b"));
        assertFalse(spec.getPartBoolean("x"));
        assertThrows(NumberFormatException.class, () -> spec.getPartInt("b"));
    }

    @Test
    public void getSpecReturnsOriginalStringUntilModified() {
        String original = "type=BLE;addr=AA";
        NurDeviceSpec spec = new NurDeviceSpec(original);

        assertEquals(original, spec.getSpec());
    }

    @Test
    public void setPartRegeneratesSpecKeepingOrder() {
        NurDeviceSpec spec = new NurDeviceSpec("type=BLE;addr=AA;flag");

        spec.setPart("addr", "BB");
        spec.setPart("name", "Reader");

        assertEquals("type=BLE;addr=BB;flag;name=Reader", spec.getSpec());
        assertEquals("BB", spec.getAddress());
    }

    @Test
    public void specSurvivesRoundTrip() {
        NurDeviceSpec spec = new NurDeviceSpec("type=TCP;addr=10.0.0.1:4333;port=4333");
        spec.setPart("name", "Gate 1");

        NurDeviceSpec restored = new NurDeviceSpec(spec.getSpec());

        assertEquals(spec, restored);
        assertEquals("Gate 1", restored.getName());
        assertEquals(4333, restored.getPort());
    }

    @Test
    public void parseReplacesPreviousContent() {
        NurDeviceSpec spec = new NurDeviceSpec("type=BLE;addr=AA");

        spec.parse("type=USB");

        assertEquals("USB", spec.getType());
        assertFalse(spec.hasPart("addr"));
    }

    @Test
    public void equalSpecsAreEqualWithSameHashCode() {
        NurDeviceSpec a = new NurDeviceSpec("type=BLE;addr=AA");
        NurDeviceSpec b = new NurDeviceSpec("type=BLE;addr=AA");

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, new NurDeviceSpec("type=BLE;addr=BB"));
        assertNotEquals(a, "type=BLE;addr=AA");
    }

    @Test
    public void specsEqualIgnoringCaseHaveSameHashCode() {
        NurDeviceSpec lower = new NurDeviceSpec("type=BLE;addr=aa:bb");
        NurDeviceSpec upper = new NurDeviceSpec("type=BLE;addr=AA:BB");

        assertEquals(lower, upper);
        assertEquals(lower.hashCode(), upper.hashCode());
    }

    @Test
    public void cleanValueKeepsHostileNameFromOverridingParts() {
        String hostileName = "EXA51;type=TCP;addr=10.0.0.66:4333";

        NurDeviceSpec spec = new NurDeviceSpec("type=BLE;addr=AA:BB;name=" + NurDeviceSpec.cleanValue(hostileName));

        assertEquals("BLE", spec.getType());
        assertEquals("AA:BB", spec.getAddress());
        assertEquals("EXA51_type=TCP_addr=10.0.0.66:4333", spec.getName());
    }

    @Test
    public void cleanValueLeavesNormalValuesAndNull() {
        assertEquals("EXA51 (A=1)", NurDeviceSpec.cleanValue("EXA51 (A=1)"));
        assertEquals(null, NurDeviceSpec.cleanValue(null));
    }
}
