package com.rajozost.anticheat.core.latency;

import com.rajozost.anticheat.core.ConnectionEvents;
import com.rajozost.anticheat.core.util.RecentTimes;
import com.rajozost.anticheat.core.util.Stamps;

/**
 * Which own transactions the player's machine has received, and since when that is known: its TCP stack acknowledges a
 * segment as it arrives, whatever the game does with it ({@link ConnectionEvents#socketSample}). A line that holds packets
 * holds them before that, so an answer that comes long after the acknowledgement was held behind it: in the game, or on
 * the way back, where TCP keeps every later packet behind it too.
 *
 * <p>Knows nothing without samples (older traces, not Linux, a proxy in front): every question is then answered with
 * "not known". One per connection, on its network thread. No allocation.
 */
public final class SocketAcks {

    /** Samples remembered: a power of two, over half a second of the densest sampling. */
    private static final int REMEMBERED = 32;

    /** When the samples that proved more than the one before were read, and the last transaction each covers. */
    private final RecentTimes reads = new RecentTimes(REMEMBERED);
    private final long[] sequences = new long[REMEMBERED];
    private long received;
    private int peer = ConnectionEvents.PEER_UNKNOWN;
    private long readNanos = Stamps.NEVER;
    private long inOrderSince = Long.MAX_VALUE;
    private long rttNanos = -1L;
    private boolean allAcknowledged;

    /** See {@link ConnectionEvents#socketSample}. */
    public void onSample(LatencyTracker latency, long readNanos, int peer, long writtenNanos, long inOrderSince,
                         int rttMicros, int queuedBytes) {
        this.peer = peer;
        this.readNanos = readNanos;
        this.inOrderSince = inOrderSince;
        rttNanos = rttMicros < 0 ? -1L : rttMicros * 1_000L;
        allAcknowledged = queuedBytes == 0;
        if (peer != ConnectionEvents.PEER_PLAYER || writtenNanos == Stamps.NEVER) {
            return;
        }
        long covered = latency.sequenceSentBy(writtenNanos);
        if (covered > received && covered > latency.ackedSequence()) {
            received = covered;
            sequences[reads.add(readNanos)] = covered;
        }
    }

    /**
     * The earliest time at which the player's machine is known to have received own transaction {@code sequence}, or
     * {@link Stamps#NEVER}. It had it earlier, by the acknowledgement's way back and up to one sample. O(samples since).
     */
    public long receivedNanos(long sequence) {
        long at = Stamps.NEVER;
        for (int k = 1; k <= reads.size() && sequences[reads.slot(k)] >= sequence; k++) {
            at = reads.get(k);
        }
        return at;
    }

    /**
     * True if the client's packets are known to have come in the order it wrote them from {@code from} to {@code to}: none
     * of them waited behind a lost one. False also when another connection of the server lost one meanwhile, or when no
     * sample was read since {@code to}.
     */
    public boolean inOrder(long from, long to) {
        return inOrderSince != Long.MAX_VALUE && inOrderSince - from <= 0L && readNanos - to >= 0L;
    }

    /** The samples are about the player's own machine. */
    public boolean ofPlayer() {
        return peer == ConnectionEvents.PEER_PLAYER;
    }

    /** When the last sample was read, nothing the server had written was left unacknowledged. */
    public boolean allAcknowledged() {
        return allAcknowledged;
    }

    /** When the last sample was read, or {@link Stamps#NEVER}. */
    public long readNanos() {
        return readNanos;
    }

    /** The last sample's upper bound of the kernel's round trip to the other end, or -1. */
    public long rttNanos() {
        return rttNanos;
    }
}
