package com.limelight.ui;

public interface GameGestures {
    void toggleKeyboard();

    /**
     * @param mouseModeActive whether this gamepad moves the mouse now
     * @param toggleMouseMode switches this gamepad between the mouse and the usual mode
     */
    void openGamepadMenu(short controllerNumber, boolean mouseModeActive, Runnable toggleMouseMode);
}
