package com.rajozost.anticheat.spigot;

import com.rajozost.anticheat.core.latency.LatencyTracker;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;

/**
 * BlinkG: which of the own transactions have reached the client's machine. The kernel tells how many of the bytes given
 * to the socket the other end has not acknowledged ({@link TcpQueueProbe}); this handler counts those bytes, and where in
 * them each transaction ended. First in the pipeline of a directly connected player, so it sees what the socket gets. It
 * passes everything on unchanged: O(1) per write and flush, no allocation.
 *
 * <p>Every doubt makes the count of acknowledged bytes too low, never too high: a transaction ends where the next one
 * shows, bytes count as given to the socket once none wait in Netty, and a message of unknown size counts as nothing.
 */
final class SentBytes extends ChannelOutboundHandlerAdapter {

    static final String NAME = "cryon-sent";
    /** Transactions remembered: over 4 s of three a tick. Power of two. */
    private static final int MARKS = 256;

    private final LatencyTracker latency;
    /** Bytes that came through here, and by transaction how many had when a later one showed (ring). */
    private long passed;
    private final long[] ends = new long[MARKS];
    /** The newest transaction seen, and the oldest whose end is not known yet; before {@link #first} none is. */
    private long newest;
    private long open;
    private final long first;
    /** {@link #passed} when Netty last had nothing left to give to the socket, or -1. */
    private volatile long written = -1L;

    SentBytes(LatencyTracker latency) {
        this.latency = latency;
        first = latency.sentSequence();
        newest = first;
        open = first;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        // The bridge has counted a transaction before its bytes come here.
        long sent = latency.sentSequence();
        if (sent != newest) {
            mark(sent);
        }
        if (msg instanceof ByteBuf) {
            passed += ((ByteBuf) msg).readableBytes();
        }
        ctx.write(msg, promise);
    }

    /** A transaction shows ({@code sent}): what has passed holds all that showed before. */
    private void mark(long sent) {
        for (long s = Math.max(open, newest - MARKS + 1); s <= newest; s++) {
            ends[(int) s & MARKS - 1] = passed;
        }
        open = newest + 1L;
        newest = sent;
    }

    @Override
    public void flush(ChannelHandlerContext ctx) throws Exception {
        ctx.flush();
        ChannelOutboundBuffer waiting = ctx.channel().unsafe().outboundBuffer();
        // Behind another handler the socket may get other bytes than these.
        if (waiting != null && waiting.totalPendingWriteBytes() == 0L && ctx.pipeline().firstContext() == ctx) {
            written = passed;
        }
    }

    /** Any thread: the bytes the socket has been given (later perhaps more), or -1 if that is not known yet. */
    long written() {
        return written;
    }

    /**
     * Event loop: the newest transaction that ended within the first {@code bytes} ({@link #written} minus what the
     * kernel then had unacknowledged), or -1.
     */
    long sequenceWithin(long bytes) {
        for (long s = open - 1L; s >= first && s >= open - MARKS; s--) {
            if (ends[(int) s & MARKS - 1] <= bytes) {
                return s;
            }
        }
        return -1L;
    }

    /** Event loop: a counter in front of everything else in the pipeline, or null if the connection has closed. */
    static SentBytes add(Channel channel, LatencyTracker latency) {
        ChannelPipeline pipeline = channel.pipeline();
        if (!channel.isOpen() || pipeline.get(NAME) != null) {
            return null;
        }
        SentBytes counter = new SentBytes(latency);
        try {
            pipeline.addFirst(NAME, counter);
        } catch (RuntimeException e) {
            return null; // closed between the check and the add
        }
        return counter;
    }

    /** Event loop: takes it out again (the plugin disables). */
    static void remove(Channel channel) {
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(NAME) != null) {
            try {
                pipeline.remove(NAME);
            } catch (RuntimeException ignored) {
                // Already gone with the connection.
            }
        }
    }
}
