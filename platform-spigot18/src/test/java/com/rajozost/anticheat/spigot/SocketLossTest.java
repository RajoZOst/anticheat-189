package com.rajozost.anticheat.spigot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocketLossTest {

    @TempDir
    Path dir;

    private String file(String count) throws IOException {
        Path file = dir.resolve("netstat");
        Files.write(file, ("TcpExt: SyncookiesSent TCPOFOQueue TCPOFODrop\nTcpExt: 7 " + count + " 9\n"
                + "IpExt: InNoRoutes InOctets\nIpExt: 0 123456\n").getBytes(StandardCharsets.US_ASCII));
        return file.toString();
    }

    @Test
    void theOrderHoldsSinceTheCountLastRose() throws IOException {
        try (SocketLoss loss = new SocketLoss(file("41"))) {
            assertEquals(Long.MAX_VALUE, loss.inOrderSince());
            long before = System.nanoTime();
            loss.read();
            long since = loss.inOrderSince();
            assertTrue(since - before >= 0);
            loss.read();
            assertEquals(since, loss.inOrderSince());
            file("1042");
            long rise = System.nanoTime();
            loss.read();
            assertTrue(loss.inOrderSince() - rise >= 0);
        }
    }

    @Test
    void aKernelThatDoesNotCountIsNoted() throws IOException {
        Path other = dir.resolve("other");
        Files.write(other, "TcpExt: SyncookiesSent\nTcpExt: 0\n".getBytes(StandardCharsets.US_ASCII));
        assertThrows(IOException.class, () -> new SocketLoss(other.toString()));
        assertThrows(IOException.class, () -> new SocketLoss(dir.resolve("none").toString()));
    }
}
