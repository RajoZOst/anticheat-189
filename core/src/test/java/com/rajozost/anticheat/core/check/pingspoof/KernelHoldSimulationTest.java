package com.rajozost.anticheat.core.check.pingspoof;

import com.rajozost.anticheat.core.PlayerContext;
import com.rajozost.anticheat.core.check.CheckConfig;
import com.rajozost.anticheat.core.check.CheckType;
import com.rajozost.anticheat.core.sim.NetworkSimulation;
import com.rajozost.anticheat.core.sim.SimSocket;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PingSpoofD on simulated lines, with the kernel's data. */
class KernelHoldSimulationTest {

    private static final int[] PINGS = {20, 70, 150, 250};

    private static NetworkSimulation.Config line(long seed, int ping, boolean v17) {
        NetworkSimulation.Config c = new NetworkSimulation.Config();
        c.seed = seed;
        c.v17 = v17;
        c.socket = new SimSocket();
        c.down.baseMs = c.up.baseMs = ping / 2.0;
        c.down.jitterMs = c.up.jitterMs = 20;
        return c;
    }

    private static long failures(NetworkSimulation.Config c) {
        PlayerContext player = new PlayerContext(new UUID(1, 2), "alfa");
        PingSpoofChecks checks = new PingSpoofChecks(CheckConfig::defaults, v -> { });
        player.addListeners(checks);
        new NetworkSimulation(c, player).run();
        return checks.failures(CheckType.PINGSPOOF_D);
    }

    @Test
    void legitClientsOnPoorLinesPass() {
        for (int ping : PINGS) {
            for (boolean v17 : new boolean[]{false, true}) {
                assertEquals(0, failures(line(1, ping, v17)), ping + " ms, 1.7: " + v17);
                NetworkSimulation.Config lossy = line(2, ping, v17);
                lossy.down.loss = lossy.up.loss = 0.04;
                lossy.fps = 25;
                assertEquals(0, failures(lossy), "loss, " + ping + " ms, 1.7: " + v17);
            }
        }
    }

    /** 1.7 gathers small packets in its socket, so at a high ping its ticks do not show its clock: nothing is judged. */
    @Test
    void heldTransactionsFail() {
        for (int ping : PINGS) {
            for (boolean v17 : ping > 100 ? new boolean[]{false} : new boolean[]{false, true}) {
                NetworkSimulation.Config c = line(3, ping, v17);
                c.cheat = NetworkSimulation.Cheat.BACKTRACK;
                c.cheatMs = 200;
                assertTrue(failures(c) > 0, ping + " ms, 1.7: " + v17);
            }
        }
    }
}
