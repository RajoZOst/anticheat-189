package com.rajozost.anticheat.spigot;

import com.rajozost.anticheat.core.latency.LatencyTracker;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Runs on Netty 4.0.23, the version the 1.8.8 server bundles. */
class SentBytesTest {

    private final LatencyTracker latency = new LatencyTracker();
    private short transactions;

    private static EmbeddedChannel channel() {
        return new EmbeddedChannel(new ChannelHandler[]{new ChannelInboundHandlerAdapter()});
    }

    private static ByteBuf bytes(int length) {
        return Unpooled.wrappedBuffer(new byte[length]);
    }

    /** The bridge counts an own transaction before its bytes get here. */
    private void transaction(Channel ch, int length) {
        latency.onTransactionSent(--transactions, -transactions * 50_000_000L);
        ch.write(bytes(length));
    }

    @Test
    void aTransactionIsInOnceAllThatCameBeforeTheNextOneIs() {
        EmbeddedChannel ch = channel();
        transaction(ch, 7);
        SentBytes sent = SentBytes.add(ch, latency);
        assertNotNull(sent);
        assertEquals(-1L, sent.written());
        ch.writeAndFlush(bytes(20));
        assertEquals(20L, sent.written());

        transaction(ch, 7);
        ch.write(bytes(100));
        assertEquals(20L, sent.written(), "not flushed: Netty still has them");
        ch.flush();
        assertEquals(127L, sent.written());
        assertEquals(1L, sent.sequenceWithin(127L), "the second one may not be over");
        // Two in one packet.
        latency.onTransactionSent(--transactions, 0L);
        transaction(ch, 14);
        ch.write(bytes(6));
        transaction(ch, 7);
        ch.flush();
        assertEquals(154L, sent.written());
        assertEquals(-1L, sent.sequenceWithin(19L));
        assertEquals(1L, sent.sequenceWithin(20L));
        assertEquals(1L, sent.sequenceWithin(126L));
        assertEquals(2L, sent.sequenceWithin(127L));
        assertEquals(2L, sent.sequenceWithin(146L));
        assertEquals(4L, sent.sequenceWithin(147L));
        assertEquals(4L, sent.sequenceWithin(Long.MAX_VALUE));
        ch.finish();
    }

    @Test
    void onlyTheNewestTransactionsAreRemembered() {
        EmbeddedChannel ch = channel();
        SentBytes sent = SentBytes.add(ch, latency);
        for (int i = 1; i <= 401; i++) {
            transaction(ch, 10);
        }
        ch.flush();
        assertEquals(400L, sent.sequenceWithin(4_005L));
        assertEquals(200L, sent.sequenceWithin(2_009L));
        assertEquals(-1L, sent.sequenceWithin(1_000L));
        ch.finish();
    }

    @Test
    void whatPassesIsNotTouchedAndWhatItCannotMeasureCountsAsNothing() {
        EmbeddedChannel ch = channel();
        SentBytes sent = SentBytes.add(ch, latency);
        assertNull(SentBytes.add(ch, latency), "one counter per pipeline");
        ByteBuf packet = bytes(30);
        packet.readByte();
        ch.writeAndFlush("not bytes");
        ch.writeAndFlush(packet);
        assertEquals("not bytes", ch.readOutbound());
        assertSame(packet, ch.readOutbound());
        assertEquals(1, packet.readerIndex());
        assertEquals(1, packet.refCnt());
        assertEquals(29L, sent.written());

        // A handler between it and the socket may change the bytes.
        ch.pipeline().addFirst("other", new ChannelOutboundHandlerAdapter());
        ch.writeAndFlush(bytes(50));
        assertEquals(29L, sent.written());

        SentBytes.remove(ch);
        assertFalse(ch.pipeline().names().contains(SentBytes.NAME));
        ch.finish();
        assertNull(SentBytes.add(ch, latency), "closed");
    }

    @Test
    void readsTheSendQueueOfATableRow() {
        assertEquals(0L, TcpQueueProbe.unacknowledged("00000000:00000000"));
        assertEquals(31L, TcpQueueProbe.unacknowledged("0000001F:00000A00"));
        assertEquals(0xFFFF_FFFFL, TcpQueueProbe.unacknowledged("FFFFFFFF:00000000"));
    }

    /**
     * A real connection whose client reads nothing at first: what the socket was given less its send queue is what has
     * come to the client's machine, and so are the transactions in it.
     */
    @Test
    void theKernelTellsWhichTransactionsTheOtherMachineHas() throws Exception {
        assumeTrue(Files.isReadable(Paths.get("/proc/net/tcp")));
        int size = 4_000;
        int ticks = 30;
        EventLoopGroup loop = new NioEventLoopGroup(1);
        try (Socket client = new Socket()) {
            BlockingQueue<Channel> accepted = new LinkedBlockingQueue<>();
            Channel server = new ServerBootstrap().group(loop).channel(NioServerSocketChannel.class)
                    .childOption(ChannelOption.SO_SNDBUF, 1 << 20)
                    .childHandler(new ChannelInitializer<Channel>() {
                        @Override
                        protected void initChannel(Channel ch) {
                            accepted.add(ch);
                        }
                    }).bind(InetAddress.getLoopbackAddress(), 0).sync().channel();
            client.setReceiveBufferSize(16_384);
            client.connect(server.localAddress());
            Channel ch = accepted.poll(10, TimeUnit.SECONDS);
            assertNotNull(ch);
            SentBytes sent = ch.eventLoop().submit(() -> SentBytes.add(ch, latency)).get();
            for (int i = 0; i < ticks; i++) {
                ch.eventLoop().submit(() -> {
                    transaction(ch, 7);
                    ch.writeAndFlush(bytes(size - 7));
                }).get();
            }
            assertEquals((long) ticks * size, sent.written());

            String[] keys = TcpQueueProbe.keys((InetSocketAddress) client.getLocalSocketAddress());
            long came = settled(sent, keys, client);
            assertTrue(came > size && came < (ticks - 1L) * size, "the client's machine took " + came + " bytes");
            assertEquals(came, client.getInputStream().available());
            assertEquals(came / size, ch.eventLoop().submit(() -> sent.sequenceWithin(came)).get().longValue());

            // More than the socket takes: Netty keeps the rest until the client reads, and the next flush tells.
            int more = 4 << 20;
            ch.eventLoop().submit(() -> ch.writeAndFlush(bytes(more))).get();
            assertEquals((long) ticks * size, sent.written());
            byte[] some = new byte[1 << 16];
            for (int left = ticks * size + more; left > 0; ) {
                left -= client.getInputStream().read(some);
            }
            ch.eventLoop().submit(() -> ch.writeAndFlush(bytes(1))).get();
            assertEquals(ticks * size + more + 1L, sent.written());
            assertEquals(sent.written(), settled(sent, keys, client));
            assertEquals(ticks - 1L, ch.eventLoop().submit(() -> sent.sequenceWithin(sent.written())).get().longValue());
        } finally {
            loop.shutdownGracefully(0, 1, TimeUnit.SECONDS);
        }
    }

    /** The acknowledged bytes once they are the same for a while (a client's kernel may wait 40 ms with an answer). */
    private static long settled(SentBytes sent, String[] keys, Socket client) throws Exception {
        long last = -1L;
        for (int same = 0, tries = 0; same < 3; tries++) {
            assertTrue(tries < 100, "never settled");
            Thread.sleep(50L);
            long now = sent.written() - queued(keys);
            same = now == last ? same + 1 : 0;
            last = now;
        }
        return last;
    }

    private static long queued(String[] keys) throws IOException {
        for (Path table : new Path[]{Paths.get("/proc/net/tcp"), Paths.get("/proc/net/tcp6")}) {
            List<String> rows = Files.isReadable(table) ? Files.readAllLines(table) : Arrays.asList();
            for (String row : rows) {
                String[] columns = row.trim().split("\\s+");
                if (Arrays.asList(keys).contains(columns[2])) {
                    return TcpQueueProbe.unacknowledged(columns[4]);
                }
            }
        }
        throw new AssertionError("no row for " + Arrays.toString(keys));
    }
}
