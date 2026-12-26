package com.rajozost.anticheat.core.check.pingspoof;

import com.rajozost.anticheat.core.PlayerContext;
import com.rajozost.anticheat.core.check.CheckSettings;
import com.rajozost.anticheat.core.check.SubCheck;
import com.rajozost.anticheat.core.util.RecentFlags;
import com.rajozost.anticheat.core.util.Stamps;

/** PingSpoofD: answers that come long after the client's kernel acknowledged their transactions. */
public final class KernelHold {

    /** Of the last {@value #WINDOW} seconds, {@value #NEED} must be held ones. */
    private static final int WINDOW = 10;
    private static final int NEED = 6;

    private final SubCheck rule;
    /** Arrival of the last flying packet. */
    private long lastTick = Long.MIN_VALUE;
    /** The second in progress: answers judged, held ones and the longest hold. */
    private long second = Long.MIN_VALUE;
    private int answers;
    private int held;
    private long longest;
    private final RecentFlags heldSeconds = new RecentFlags(WINDOW);
    private long judged;
    private long maxHold = Long.MIN_VALUE;
    /** Answers not judged because the client sent no tick between the proof and the answer. */
    long frozenSkipped;

    KernelHold(SubCheck rule) {
        this.rule = rule;
    }

    void onTick(long nanos) {
        lastTick = nanos;
    }

    void onAnswer(PlayerContext player, long sequence, long nanos) {
        if (second != nanos / PingSpoofChecks.SECOND) {
            second = nanos / PingSpoofChecks.SECOND;
            secondEnds(player);
        }
        long proof = player.socket().receivedNanos(sequence);
        if (proof == Stamps.NEVER || player.latency().hasOverflowed()) {
            return;
        }
        if (lastTick == Long.MIN_VALUE || lastTick - proof <= 0) {
            // No tick between the proof and the answer: the whole uplink was silent, not only the answers. A game
            // that froze (a hitch, a GC pause, tabbed out at a few frames per second) handles what it received at the
            // start of its next frame, before that frame's ticks; an outbound hold is BlinkB-F's and FakeLagA's.
            frozenSkipped++;
            return;
        }
        // Minus the server's own standstill: the answer may have waited unread on the server.
        long hold = nanos - proof - player.latency().serverPausedNanos(proof, nanos);
        judged++;
        maxHold = Math.max(maxHold, hold);
        answers++;
        if (hold > (long) (rule.settings().margin * 1e6)) {
            held++;
            longest = Math.max(longest, hold);
        }
    }

    private void secondEnds(PlayerContext player) {
        if (answers >= 2) {
            boolean heldSecond = held * 2 >= answers;
            heldSeconds.add(heldSecond);
            CheckSettings s = rule.settings();
            if (!heldSecond) {
                rule.pass(s);
            } else if (s.enabled && heldSeconds.count() >= NEED) {
                rule.failWeighted(player, 1.0D, longest / 1e6, String.format("held %d of %d transactions over %.0f ms "
                                + "after the client's machine had acknowledged them (up to %.0f ms), in %d of the last "
                                + "%d seconds", held, answers, s.margin, longest / 1e6, heldSeconds.count(),
                        heldSeconds.size()));
            }
        }
        answers = 0;
        held = 0;
        longest = 0L;
    }

    /** Transactions with a kernel proof. */
    public long judged() {
        return judged;
    }

    /** The longest hold seen, or Long.MIN_VALUE. */
    public long maxHoldNanos() {
        return maxHold;
    }
}
