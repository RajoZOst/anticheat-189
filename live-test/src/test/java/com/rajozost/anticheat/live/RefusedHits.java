package com.rajozost.anticheat.live;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The hits the plugin kept from the server, from {@code /ac info <name>}: none of a legit bot, some of a reach cheat that
 * keeps hitting after it was confirmed.
 */
final class RefusedHits {
    /** Every attack dropped as it arrived. */
    private static final Pattern DROPPED = Pattern.compile("impossible hits cancelled (\\d+)");
    private static final Pattern WALL = Pattern.compile(", wall (\\d+), aimed through a wall (\\d+)");
    /** The last of the three lines. */
    private static final Pattern LAST = Pattern.compile("hits cancelled after a confirmed combat check");

    private RefusedHits() {
    }

    /** While the bots are still online. */
    static List<String> problems(TestServer server, List<LiveHumansTest.Human> humans)
            throws IOException, InterruptedException {
        List<String> problems = new ArrayList<>();
        for (LiveHumansTest.Human x : humans) {
            if (x.bot.disconnectReason != null || x.bot.attacksSent == 0) {
                continue;
            }
            int from = server.lines();
            server.command("ac info " + x.name);
            server.waitFor(LAST, 20, from);
            String info = String.join("\n", server.output(from));
            int refused = sum(DROPPED, info) + sum(WALL, info);
            System.out.println("REFUSED " + x.name + " " + refused + " of " + x.bot.attacksSent + " attacks");
            if (x.expected.isEmpty() && refused > 0) {
                problems.add(x.name + " (legit) lost " + refused + " of " + x.bot.attacksSent + " hits");
            } else if (x.behaviour.equals("cheat-reach") && refused == 0) {
                problems.add(x.name + " (reach) kept all of its " + x.bot.attacksSent + " hits");
            }
        }
        return problems;
    }

    private static int sum(Pattern counts, String info) {
        Matcher m = counts.matcher(info);
        int sum = 0;
        if (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                sum += Integer.parseInt(m.group(g));
            }
        }
        return sum;
    }
}
