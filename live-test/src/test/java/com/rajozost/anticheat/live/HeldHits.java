package com.rajozost.anticheat.live;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What server-side hit validation ({@code mitigation.validate-hits}) did with the hits of the legit 1.8.9 bots, from the
 * console's {@code /ac info}: hits must have been held and judged, and none refused for its reach, its aim or a tick
 * that did not end. A hit made while a bad line hung may be refused as Backtrack, at most one in
 * {@value #PER_BACKTRACK}.
 */
final class HeldHits {

    /** Fewer judged hits say nothing about a rule that refuses one in hundreds. */
    static final int LEAST = 200;
    static final int PER_BACKTRACK = 100;
    private static final Pattern LINE = Pattern.compile("hit validation on: hits passed (\\d+), refused reach (\\d+),"
            + " hitbox (\\d+), backtrack (\\d+), .*no tick end (\\d+)");

    private HeldHits() {
    }

    /** Asks for every legit bot, adds one line to the report and returns what is wrong. */
    static List<String> problems(TestServer server, List<LiveHumansTest.Human> humans, StringBuilder report)
            throws IOException, InterruptedException {
        List<String> problems = new ArrayList<>();
        int passed = 0;
        int backtrack = 0;
        for (LiveHumansTest.Human x : humans) {
            if (!x.expected.isEmpty() || x.bot.disconnectReason != null) {
                continue;
            }
            int asked = server.lines();
            server.command("ac info " + x.name);
            server.waitFor(LINE, 20, asked);
            for (String line : server.output(asked)) {
                Matcher m = LINE.matcher(line);
                if (!m.find()) {
                    continue;
                }
                passed += Integer.parseInt(m.group(1));
                backtrack += Integer.parseInt(m.group(4));
                if (!(m.group(2) + m.group(3) + m.group(5)).equals("000")) {
                    problems.add(x.name + " (legit, " + x.behaviour + ", " + x.link.tag + ") lost hits: " + m.group());
                }
            }
        }
        report.append("Hits judged on the server: ").append(passed).append(" passed, ").append(backtrack)
                .append(" refused as Backtrack.\n\n");
        if (passed < LEAST) {
            problems.add("only " + passed + " hits were judged on the server (at least " + LEAST + "): are they held?");
        }
        if (backtrack * PER_BACKTRACK > passed) {
            problems.add(backtrack + " legit hits refused as Backtrack, " + passed + " passed");
        }
        return problems;
    }
}
