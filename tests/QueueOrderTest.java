// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import static io.github.netodia.QueueOrder.*;

/** Standalone JVM test. The queue navigation code has no Android dependencies. */
public final class QueueOrderTest {
    private static int checks;

    private static void equal(int expected, int actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    public static void main(String[] args) {
        QueueOrder q = new QueueOrder();
        for (int mode : new int[] {SEQUENTIAL, REPEAT_ALL, REPEAT_ONE, SHUFFLE}) {
            equal(-1, q.next(0, -1, mode, true));
            equal(-1, q.previous(0, -1, mode));
            equal(0, q.next(1, -1, mode, true));
            equal(mode == SEQUENTIAL ? -1 : 0, q.next(1, 0, mode, true));
            equal(0, q.previous(1, 0, mode));
        }
        equal(7, q.next(8, 6, SEQUENTIAL, false));
        equal(-1, q.next(8, 7, SEQUENTIAL, false));
        equal(-1, q.next(8, 7, SEQUENTIAL, true));
        equal(0, q.previous(8, 0, SEQUENTIAL));
        equal(7, q.previous(8, 0, REPEAT_ALL));
        equal(0, q.next(8, 7, REPEAT_ALL, true));
        equal(7, q.next(8, 7, REPEAT_ONE, true));
        equal(0, q.next(8, 7, REPEAT_ONE, false));
        equal(4, q.next(8, 3, REPEAT_ONE, false));

        // Every item appears exactly once in a full cycle. Verify the backwards
        // path as well, without relying on any specific random seed.
        for (int size = 2; size <= 75; size++) {
            for (int start = 0; start < size; start++) {
                q.reset();
                int current = start;
                boolean[] seen = new boolean[size];
                for (int i = 0; i < size; i++) {
                    if (seen[current]) throw new AssertionError("Repeated shuffle entry");
                    seen[current] = true;
                    int next = q.next(size, current, SHUFFLE, false);
                    equal(current, q.previous(size, next, SHUFFLE));
                    equal(next, q.next(size, current, SHUFFLE, true));
                    current = next;
                }
                equal(start, current);
                q.insertNext(size + 1, start, SHUFFLE);
                equal(start + 1, q.next(size + 1, start, SHUFFLE, true));
            }
        }
        System.out.println("QueueOrder: " + checks + " checks passed");
    }
}
