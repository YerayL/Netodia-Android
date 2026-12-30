// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.ArrayList;

/** Runs without an Android runtime, media files, account, or network. */
public final class AudioLogicTest {
    private static int checks;
    private static void equal(double expected, double value) {
        if (!(Math.abs(expected - value) < 0.0001))
            throw new AssertionError("Expected " + expected + " but got " + value);
        checks++;
    }

    public static void main(String[] args) {
        equal(1, AudioLogic.gain(Float.NaN, 1, 6));
        equal(1, AudioLogic.gain(Float.POSITIVE_INFINITY, 0, -6));
        equal(1, AudioLogic.gain(0, 1, 0));
        equal(0.5, AudioLogic.gain(-6.0206f, Float.NaN, 0));
        equal(2, AudioLogic.gain(6.0206f, 0.2f, 0));
        equal(1.25, AudioLogic.gain(8, 0.8f, 0)); // Peak guard
        equal(0.5, AudioLogic.gain(0, 2, 0));
        equal(1, AudioLogic.gain(-6, Float.NaN, 6));
        equal(2000, AudioLogic.overlap(2, 60000, 60000));
        equal(750, AudioLogic.overlap(8, 60000, 1500));
        equal(250, AudioLogic.overlap(5, 500, 10000));
        equal(0, AudioLogic.overlap(0, 500, 10000));
        equal(0, AudioLogic.incoming(-1));
        equal(1, AudioLogic.incoming(2));
        for (int i = 0; i <= 100; i++) {
            float in = AudioLogic.incoming(i / 100f);
            float out = AudioLogic.incoming(1 - i / 100f);
            equal(1, in * in + out * out);
        }

        for (float speed : new float[]{0.5f,1,1.25f,2}) {
            AudioLogic.Clock clock = new AudioLogic.Clock();
            clock.start(0, 0, speed);
            clock.sample(1000, (int)(1000 * speed));
            equal(1000, clock.played);
            clock.sample(1100, 99999); // Discontinuous seek
            equal(1000, clock.played);
            clock.sample(3000, 99999); // Stalled
            equal(1000, clock.played);
            clock.pause();
            clock.sample(17000, 42000);
            equal(1000, clock.played);
            clock.start(25000, 42000, speed);
            clock.sample(31000, 42000 + (int)(speed * 500));
            equal(1500, clock.played); // Only 500 ms actually decoded
            clock.sample(31500, 42000 + (int)(speed * 1000));
            equal(2000, clock.played);
        }

        QueueOrder order = new QueueOrder();
        for (int size=1; size<=25; size++) {
            for (int from=0; from<size; from++) {
                for (int to=0; to<size; to++) {
                    ArrayList<Integer> list = new ArrayList<>();
                    for (int i=0; i<size; i++) list.add(i);
                    list.add(to,list.remove(from));
                    for (int current=0; current<size; current++)
                        equal(current, list.get(QueueOrder.afterMove(current,from,to)));
                }
                for (int mode=0; mode<4; mode++) {
                    order.reset();
                    int peek = order.peek(size,from,mode);
                    equal(peek, order.peek(size,from,mode));
                    equal(peek, order.next(size,from,mode,true));
                }
            }
        }
        System.out.println("AudioLogic: " + checks + " checks passed");
    }
}
