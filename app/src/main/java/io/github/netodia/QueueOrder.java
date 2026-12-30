// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import java.util.Random;

/** Navigation is independent of the canonical list shown in the queue editor. */
final class QueueOrder {
    static final int SEQUENTIAL = 0, REPEAT_ALL = 1, REPEAT_ONE = 2, SHUFFLE = 3;
    private final Random random = new Random();
    private int[] shuffled;
    private int cursor;

    void reset() {
        shuffled = null;
    }

    /** A preload must not consume the next shuffle slot. */
    int peek(int size, int index, int mode) {
        if (mode != SHUFFLE || size <= 0 || index < 0 || index >= size) {
            return next(size, index, mode, true);
        }
        step(size, index, 0);
        return shuffled[(cursor + 1) % size];
    }

    static int afterMove(int index, int from, int to) {
        if (index == from) return to;
        if (index > from && index <= to) return index - 1;
        if (index < from && index >= to) return index + 1;
        return index;
    }

    int next(int size, int index, int mode, boolean automatic) {
        if (size <= 0) return -1;
        if (index < 0 || index >= size) return 0;
        if (mode == SHUFFLE) return step(size, index, 1);
        if (automatic && mode == REPEAT_ONE) return index;
        if (index + 1 < size) return index + 1;
        return mode == SEQUENTIAL ? -1 : 0;
    }

    int previous(int size, int index, int mode) {
        if (size <= 0) return -1;
        if (index < 0 || index >= size) return mode == SEQUENTIAL ? 0 : size - 1;
        if (mode == SHUFFLE) return step(size, index, -1);
        if (index > 0) return index - 1;
        return mode == SEQUENTIAL ? 0 : size - 1;
    }

    private int step(int size, int index, int delta) {
        if (shuffled == null || shuffled.length != size || shuffled[cursor] != index) {
            // Anchor the current track and shuffle the rest. Keep this permutation so
            // "previous" retraces the actual path, including across a loop boundary.
            shuffled = new int[size];
            cursor = 0;
            for (int i = 0; i < size; i++) shuffled[i] = i;
            swap(0, index);
            for (int i = size - 1; i > 1; i--) swap(i, 1 + random.nextInt(i));
        }
        cursor = (cursor + size + delta) % size;
        return shuffled[cursor];
    }

    void insertNext(int size, int index, int mode) {
        reset();
        if (mode != SHUFFLE || index < 0 || index + 1 >= size) return;
        step(size, index, 0);
        for (int i = 1; i < size; i++) {
            if (shuffled[i] == index + 1) {
                swap(1, i);
                return;
            }
        }
    }

    private void swap(int a, int b) {
        int value = shuffled[a];
        shuffled[a] = shuffled[b];
        shuffled[b] = value;
    }
}
