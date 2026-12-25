package com.nordicid.nuraccessory;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class NurAccessoryVersionInfoTest {

    @Test
    public void parsesApplicationDetailsAndBootloader() {
        NurAccessoryVersionInfo v = new NurAccessoryVersionInfo("2.1.5 EXA51 build 123;1.0.2");

        assertEquals("2.1.5", v.getApplicationVersion());
        assertEquals("2.1.5 EXA51 build 123", v.getFullApplicationVersion());
        assertEquals("1.0.2", v.getBootloaderVersion());
    }

    @Test
    public void missingBootloaderDefaultsToOne() {
        NurAccessoryVersionInfo v = new NurAccessoryVersionInfo("3.0.0");

        assertEquals("3.0.0", v.getApplicationVersion());
        assertEquals("3.0.0", v.getFullApplicationVersion());
        assertEquals("1", v.getBootloaderVersion());
    }

    @Test
    public void applicationVersionKeepsOnlyDigitsAndDots() {
        NurAccessoryVersionInfo v = new NurAccessoryVersionInfo("v4.2.1-beta details");

        assertEquals("4.2.1", v.getApplicationVersion());
    }

    @Test
    public void emptyStringGivesEmptyVersions() {
        NurAccessoryVersionInfo v = new NurAccessoryVersionInfo("");

        assertEquals("", v.getApplicationVersion());
        assertEquals("", v.getFullApplicationVersion());
        assertEquals("1", v.getBootloaderVersion());
    }
}
