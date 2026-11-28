package com.kbvision.android.kbone;

/** Minimal compile-time test: TvMouse must exist with the planned API. */
public class TvMouseTest {
    public static void main(String[] args) {
        float x = TvMouse.cursorX();
        float y = TvMouse.cursorY();
        if (x != 0f || y != 0f) throw new AssertionError("cursor should start at 0,0");
        TvMouse.moveCursor(40, 0);
        if (TvMouse.cursorX() != 40f) throw new AssertionError("DPAD_RIGHT must move 40px");
        TvMouse.moveCursor(0, 40);
        if (TvMouse.cursorY() != 40f) throw new AssertionError("DPAD_DOWN must move 40px");
        System.out.println("TvMouse API OK");
    }
}
