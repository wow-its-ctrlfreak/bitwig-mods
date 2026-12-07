package me.ctrlfreak.bitwig.painter;

final class PaletteCursor {
    private int last = -1;
    private int backwardJumps;

    int next(int size) {
        return Math.floorMod(last + 1, size);
    }

    int move(int size, int direction, boolean jump, int step) {
        if (direction < 0 && jump) {
            if (++backwardJumps == 3) {
                reset();
                return 0;
            }
        } else {
            backwardJumps = 0;
        }
        // Before the first paint, forward starts at the first colour and backward wraps from it.
        int origin = last < 0 && direction < 0 ? 0 : last;
        last = Math.floorMod(origin + direction * (jump ? step : 1), size);
        return last;
    }

    void reset() {
        last = -1;
        backwardJumps = 0;
    }

    void selectNext(int index, int size) {
        last = Math.floorMod(index - 1, size);
        backwardJumps = 0;
    }
}
