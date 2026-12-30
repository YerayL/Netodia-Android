// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** Runs on the JVM, with the compiled app classes and android.jar on the classpath. */
public final class LyricsTest {
    private static int checks;

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    private static Lyrics decode(String text, String encoding) throws IOException {
        return Lyrics.readStream(new ByteArrayInputStream(text.getBytes(encoding)));
    }

    private static void reject(byte[] bytes) {
        try {
            Lyrics.readStream(new ByteArrayInputStream(bytes));
            throw new AssertionError("Unexpectedly accepted invalid data");
        } catch (IOException expected) {
            checks++;
        }
    }

    public static void main(String[] args) throws Exception {
        Lyrics timed = Lyrics.parse("\ufeff[00:10.2] [00:03,20] A\r\n[00:03:200] B\r\n"
                + "untimed\r\n[00:06]\r\n[00:07]\r\n[offset:+200]");
        equal(true, timed.timed());
        equal(2, timed.size());
        equal("A\nB", timed.line(0));
        equal("A", timed.line(1));
        equal(3000, timed.timeMs(0));
        equal(10000, timed.timeMs(1));
        equal(-1, timed.current(2999));
        equal(0, timed.current(3000));
        equal(0, timed.current(5799));
        equal(-1, timed.current(5800));
        equal(-1, timed.current(9999));
        equal(1, timed.current(10000));
        equal(0, timed.current(3400));
        equal(-1, timed.current(-1));
        Lyrics roundTrip = Lyrics.parse(timed.asLrc());
        equal("A\nB", roundTrip.line(0));
        equal(-1, roundTrip.current(6500));
        equal(10000, roundTrip.timeMs(1));
        Lyrics aligned = Lyrics.parseCloud("[00:01]A\n[00:03]B","[00:01.02]甲\n[00:03]乙","[00:03]b");
        equal(2, aligned.size());
        equal("A\n甲", aligned.line(0));
        equal("B\nb\n乙", aligned.line(1));
        equal("A", Lyrics.parseCloud("[00:01]A","[00:05]乙","").line(0));
        equal("A\n甲", Lyrics.parseCloud("A","甲",null).line(0));
        equal(0, Lyrics.parse("[offset:+1000]\n[00:00.5] C").timeMs(0));
        equal(4530956, Lyrics.parse("[OFFSET:-500]\n[75:30.4567] C").timeMs(0));
        equal("A B\nC^D", Lyrics.parse("[00:00]<00:00>A <00:01.1>B ^ C^D").line(0));
        equal("<3", Lyrics.parse("[00:00] <3").line(0));
        equal(0, Lyrics.parse("[00:01]\n[00:02]").size());
        equal(0, Lyrics.parse("\n[ti:test]\n[AR:abc]\n").size());
        Lyrics plain = Lyrics.parse("\n[Chorus]\n\n A\r\nB^\n\n");
        equal(false, plain.timed());
        equal(-1, plain.current(1000));
        equal(-1, plain.timeMs(0));
        equal(4, plain.size());
        equal("[Chorus]", plain.line(0));
        equal("", plain.line(1));
        equal("B^", plain.line(3));
        equal("[-1:30] X", Lyrics.parse("[-1:30] X").line(0));
        equal(Integer.MAX_VALUE, Lyrics.parse("[999999:00] X").timeMs(0));
        for (String encoding : new String[] {"UTF-8", "UTF-16", "GBK"}) {
            equal("样例", decode("[00:01]样例", encoding).line(0));
        }
        reject(new byte[512 * 1024 + 1]);
        reject(new byte[] {65, 0, 66});
        StringBuilder repeated = new StringBuilder();
        for (int i = 0; i < 5001; i++) repeated.append("[00:01] X\n");
        reject(repeated.toString().getBytes("UTF-8"));
        System.out.println("Lyrics: " + checks + " checks passed");
    }
}
