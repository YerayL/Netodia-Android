// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

public final class QrLayoutTest {
    private static void check(int width, int height, float density, int requestedPx) {
        int actual = QrLogin.preferredEdgePx(width, height, density);
        if (actual != requestedPx) throw new AssertionError("QR size " + actual + " vs " + requestedPx);
    }
    public static void main(String[] args) {
        check(432, 828, 2.5f, 600); // DE106, 1080 px at 400 dpi
        check(320, 407, 1f, 181);
        check(320, 480, 1.5f, 333);
        check(360, 720, 3f, 720);
        check(411, 880, 2.625f, 630);
        check(400, 700, 4f, 960);
        check(828, 360, 2.5f, 335);
        check(640, 320, 2f, 256);
        System.out.println("QR size: 8 density and orientation cases passed");
    }
}
