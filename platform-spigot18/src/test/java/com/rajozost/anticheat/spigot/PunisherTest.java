package com.rajozost.anticheat.spigot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.rajozost.anticheat.core.check.CheckType;
import com.rajozost.anticheat.core.version.Protocols;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class PunisherTest {

    private static final int[] NEWER = {Protocols.V1_9, Protocols.V1_12, Protocols.V1_21_2, Protocols.V26_4};

    @Test
    void newerClientsAreStoppedUnlessTheOwnerTurnsItOff() {
        for (int protocol : NEWER) {
            assertTrue(Punisher.stops(protocol, true));
            assertFalse(Punisher.stops(protocol, false));
        }
        assertTrue(Punisher.stops(Protocols.V1_8, false), "the switch is about newer clients only");
    }

    @Test
    void theShippedConfigStopsNewerClientsAndBansNobody() {
        YamlConfiguration shipped = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Punisher.class.getResourceAsStream("/config.yml"), StandardCharsets.UTF_8));
        assertTrue(shipped.getBoolean("mitigation.newer-clients"));
        assertFalse(shipped.getBoolean("punishment.auto-ban"));
        assertFalse(shipped.contains("mitigation.setback-newer-clients"));
    }

    /** The rules a 1.9+ client is judged by through version branches never add up to an auto-ban. */
    @Test
    void onlyTheOldRulesBanNewerClients() {
        for (CheckType type : CheckType.values()) {
            assertTrue(Punisher.mayBan(Protocols.V1_8, type));
            boolean old = type.family().equals("Reach") || type.family().equals("Hitbox")
                    || type.family().equals("Misplace") || type.family().equals("Client")
                    || type.family().equals("Crasher");
            for (int protocol : NEWER) {
                assertEquals(old, Punisher.mayBan(protocol, type), type.id());
            }
        }
    }
}
