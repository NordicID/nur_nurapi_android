package com.nordicid.nurapi;

import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Read-side behaviour of the BLE transport: data hand-over between the GATT callback and NurApi's reader thread. */
public class NurApiBLETransportTest {

    private NurApiBLETransport transport;

    @Before
    public void setUp() throws Exception {
        transport = new NurApiBLETransport();
        transport.setService(new UartService());
        transport.connect();
    }

    private CompletableFuture<Integer> readAsync(byte[] buffer) {
        return CompletableFuture.supplyAsync(() -> transport.readData(buffer));
    }

    @Test
    public void returnsBufferedDataImmediately() {
        transport.writeRxBuffer(new byte[] { 1, 2, 3 });
        byte[] buffer = new byte[16];

        assertEquals(3, transport.readData(buffer));
        assertArrayEquals(new byte[] { 1, 2, 3 }, java.util.Arrays.copyOf(buffer, 3));
    }

    @Test
    public void readIsLimitedToBufferSize() {
        transport.writeRxBuffer(new byte[] { 1, 2, 3, 4, 5 });
        byte[] small = new byte[2];

        assertEquals(2, transport.readData(small));
        assertEquals(2, transport.readData(small));
        assertEquals(1, transport.readData(small));
    }

    @Test(timeout = 5000)
    public void blockedReaderWakesUpWhenDataArrives() throws Exception {
        byte[] buffer = new byte[16];
        CompletableFuture<Integer> read = readAsync(buffer);
        Thread.sleep(100);
        assertFalse("reader should wait for data", read.isDone());

        transport.writeRxBuffer(new byte[] { 42 });

        assertEquals(1, (int) read.get(2, TimeUnit.SECONDS));
        assertEquals(42, buffer[0]);
    }

    @Test(timeout = 5000)
    public void disconnectWakesBlockedReader() throws Exception {
        CompletableFuture<Integer> read = readAsync(new byte[16]);
        Thread.sleep(100);

        transport.disconnect();

        assertEquals(-1, (int) read.get(2, TimeUnit.SECONDS));
    }

    @Test(timeout = 5000)
    public void clearingServiceWakesBlockedReader() throws Exception {
        CompletableFuture<Integer> read = readAsync(new byte[16]);
        Thread.sleep(100);

        transport.setService(null);

        assertEquals(-1, (int) read.get(2, TimeUnit.SECONDS));
    }

    @Test
    public void readAfterDisconnectReturnsMinusOne() {
        transport.disconnect();

        assertEquals(-1, transport.readData(new byte[16]));
    }

    /**
     * A single reply racing with the reader going to sleep, like a command response with nothing after it.
     * With the old check-then-wait code the notify could fall between the check and wait(), and the reader
     * slept until the next packet, which in this case never comes.
     */
    @Test(timeout = 10000)
    public void replyArrivingWhileReaderChecksBufferIsNotMissed() throws Exception {
        // Widen the gap between "buffer is empty" and wait() so the reply always lands inside it.
        transport.mRxBuf = new RingBuffer(1024) {
            @Override
            public boolean isEmpty() {
                boolean empty = super.isEmpty();
                if (empty) {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                }
                return empty;
            }
        };
        byte[] buffer = new byte[16];
        Thread reader = new Thread(() -> transport.readData(buffer));
        reader.setDaemon(true);
        reader.start();
        Thread.sleep(100); // reader is now inside isEmpty()

        transport.writeRxBuffer(new byte[] { 7 });

        reader.join(3000);
        assertFalse("reader missed the reply and is still waiting", reader.isAlive());
        assertEquals(7, buffer[0]);
    }

    @Test(timeout = 20000)
    public void noBytesAreLostUnderConcurrentWrites() throws Exception {
        final int total = 20000;
        CompletableFuture<Integer> consumer = CompletableFuture.supplyAsync(() -> {
            byte[] buffer = new byte[64];
            int received = 0;
            while (received < total) {
                int n = transport.readData(buffer);
                if (n < 0)
                    break;
                received += n;
            }
            return received;
        });

        for (int i = 0; i < total; i++)
            transport.writeRxBuffer(new byte[] { (byte) i });

        assertEquals(total, (int) consumer.get(15, TimeUnit.SECONDS));
    }
}
