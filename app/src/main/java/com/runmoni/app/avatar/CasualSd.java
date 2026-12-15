package com.runmoni.app.avatar;

/** Display artwork for the 256 x 384 runner cells. Coordinates follow the near eye
 * of each individual pose. Equipment is composited before this pass. */
public final class CasualSd {
    private CasualSd() {}
    private static final int W = 256, H = 384;
    private static final String[] NEAR = {
        "..kkkkkk..", ".kkdddkkk.", "kkdddddkkk", "kwwdddddkk", "kwwddddddk",
        "kddddddrdk", "kdddrrrwrk", "skdrrrrrrk", ".skkrrrkk.", "..sskkks.."
    };
    private static final String[] FAR = {
        ".kkkk.", "kkddkk", "kwdddk", "kwdddk", "kddddk", "kdrrwk", "kdrrrk", ".krrk.", ".skks."
    };
    private static final String[] CHEEK = {".bbbbbb.", "bpbpbpbb", "bpbbpbbb", ".bbbbbb."};
    private static final String[] SMILE = {"m.....m", ".m...m.", "..mmm.."};
    private static final String[] GLEAM = {"...ll....", "..lwl..l.", ".lll..l.."};
    private static int color(char c) {
        switch (c) {
            case 'k': return 0xff331d3b;
            case 'd': return 0xff522844;
            case 'r': return 0xff9a485d;
            case 'w': return 0xfffff7ee;
            case 's': return 0xffffddbc;
            case 'm': return 0xff852d4b;
            case 'b': return 0xffff9590;
            case 'p': return 0xfff36676;
            case 'l': return 0xffb59bd8;
            default: return 0;
        }
    }

    private static void stamp(int[] cell, String[] sprite, int x, int y, int unit) {
        for (int row = 0; row < sprite.length; row++) {
            String line = sprite[row];
            for (int col = 0; col < line.length(); col++) {
                int ink = color(line.charAt(col));
                if (ink == 0) continue;
                for (int dy = 0; dy < unit; dy++) {
                    int i = (y + row * unit + dy) * W + x + col * unit;
                    for (int j = i; j < i + unit; j++) {
                        if ((cell[j] >>> 24) >= 192) cell[j] = ink;
                    }
                }
            }
        }
    }

    static int[] draw(int[] equipped, int[] base, int eyeX, int eyeY, boolean ponytail, boolean eyes,
                      boolean cheeks, boolean bareHair) {
        int[] cell = base == null ? equipped : equipped.clone();
        int top = ponytail ? 12 : 0;
        for (int y = top; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                int pixel = cell[i];
                int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
                if ((pixel >>> 24) < 96) { cell[i] = 0; continue; }
                if (r < 22 && g < 24 && b < 56) cell[i] = 0xff38233e;
                else if (r > 170 && g > 65 && g < 211 && r - g > 38 && b < 124) {
                    cell[i] = 0xff000000 | (Math.min(255, r + 9) << 16) | (g << 8) | (b + 39);
                } else if (bareHair && y < eyeY - 22 && r < 135 && g < 110 && b < 130) {
                    cell[i] = 0xff000000 | ((r + 22) << 16) | ((g + 7) << 8) | (b + 32);
                }
            }
        }
        if (bareHair) {
            stamp(cell, GLEAM, eyeX - 42, eyeY - 66, 2);
            stamp(cell, GLEAM, eyeX - 13, eyeY - 74, 2);
        }
        if (eyes) {
            stamp(cell, NEAR, eyeX - 10, eyeY - 17, 3);
            stamp(cell, FAR, eyeX + (ponytail ? 36 : 41), eyeY - 16, 3);
        }
        if (cheeks) {
            // Retire the old one-pixel smile under the new stepped curve.
            for (int y = eyeY + 15; y <= eyeY + 26; y++) {
                for (int x = eyeX + 14; x <= eyeX + 40; x++) {
                    int i = y * W + x;
                    if ((cell[i] >>> 24) >= 192 && ((cell[i] >> 8) & 255) < 112) cell[i] = 0xffffb88b;
                }
            }
            stamp(cell, CHEEK, eyeX - 18, eyeY + 11, 2);
            stamp(cell, CHEEK, eyeX + (ponytail ? 40 : 44), eyeY + 10, 1);
            stamp(cell, SMILE, eyeX + (ponytail ? 16 : 20), eyeY + 16, 3);
        }
        // Restore equipped pixels, including cosmetics that cross a new cheek or fringe.
        if (base != null) {
            for (int i = 0; i < cell.length; i++) {
                if (base[i] != equipped[i]) cell[i] = equipped[i];
            }
        }
        return composeCell(cell, eyeY, ponytail, top);
    }

    // Use integer sampling so that even the first, cold frame has the same
    // source columns on Android 10 as later frames. Keep the original footfall.
    private static int[] composeCell(int[] cell, int eyeY, boolean ponytail, int top) {
        int[] out = new int[W * H];
        int collar = eyeY + 36;
        int pivot = ponytail ? 140 : 146;
        int seam = eyeY + (ponytail ? 73 : 68);
        int margin = ponytail ? 0 : 18;
        int headPercent = ponytail ? 98 : 87;
        int bodyHeight = H - seam;
        for (int y = top; y < H; y++) {
            int sy = y < seam
                ? collar - ((seam - y) * 89 + 49) / 100
                : collar + ((y - seam) * (H - collar) + bodyHeight / 2) / bodyHeight;
            if (sy < top || sy >= H) continue;
            // Ease the change in width over 40 source rows at the collar.
            int blend = Math.max(0, Math.min(40, sy - collar + 12));
            int stride = headPercent * (40 - blend) + 113 * blend;
            int column = (pivot * 4000 + 2000) + (margin - pivot) * stride;
            for (int x = 0; x < W; x++, column += stride) {
                if (column >= 0 && column < W * 4000) out[y * W + x] = cell[sy * W + column / 4000];
            }
        }
        return out;
    }
}
