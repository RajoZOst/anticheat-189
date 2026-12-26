package com.rajozost.anticheat.core.latency;

import com.rajozost.anticheat.core.ConnectionEvents;
import com.rajozost.anticheat.core.util.MinWindow;

/**
 * The player's own part of the round trip when a proxy that ends its TCP connection stands in front of this server
 * (TCPShield, HAProxy, BungeeCord): the floor less the way to the proxy, which the kernel's round trip of the socket to it
 * bounds ({@link ConnectionEvents#socketSample}). A packet lost between the player and the proxy is sent again by one of
 * the two, so it costs a round trip of this leg, not of the whole line.
 *
 * <p>Without a proxy the leg is the whole floor. One per connection, on its network thread. O(1), no allocation.
 */
public final class ProxyLeg {

    private static final long WINDOW_NANOS = 60_000_000_000L;
    /**
     * The bound lies up to this far above the round trip: 10 ms of the kernel's column, 4 ms of its clock, and what an
     * acknowledgement that waits for a packet to go with adds on average.
     */
    static final long SLACK_NANOS = 24_000_000L;

    private final MinWindow bound = new MinWindow(WINDOW_NANOS);
    private boolean proxy;
    private boolean known;
    private long readNanos;

    /** See {@link ConnectionEvents#socketSample}. */
    public void onSample(long readNanos, int peer, int rttMicros) {
        proxy = peer == ConnectionEvents.PEER_PROXY;
        if (proxy && rttMicros > 0) {
            this.readNanos = readNanos;
            bound.add(readNanos, rttMicros * 1_000L);
            known = true;
        }
    }

    /** The other end of the player's socket is a proxy's. */
    public boolean behindProxy() {
        return proxy;
    }

    /** The shortest round trip of the player's own leg when the whole one is {@code floor}; negative if that is. */
    public long leastNanos(long floor) {
        if (!proxy || floor < 0L) {
            return floor;
        }
        return known ? Math.max(0L, floor - bound.min(readNanos)) : 0L;
    }

    /** The longest one. */
    public long mostNanos(long floor) {
        if (!proxy || !known || floor < 0L) {
            return floor;
        }
        return Math.max(0L, floor - Math.max(0L, bound.min(readNanos) - SLACK_NANOS));
    }
}
