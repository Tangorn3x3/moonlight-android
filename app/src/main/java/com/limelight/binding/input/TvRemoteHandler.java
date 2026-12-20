package com.limelight.binding.input;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;

import java.util.HashSet;
import java.util.Set;

/**
 * Controls the host with a TV remote, which only has a D-pad and a few other buttons.
 * Play/Pause switches between moving the mouse and controlling a media player with the keyboard.
 * Holding it opens the quick menu. Back sends Escape, and holding it disconnects.
 * In mouse mode, OK clicks, holding it clicks the right button, and OK with an arrow drags.
 * Pressing an arrow twice in mouse mode moves the cursor across a third of the screen.
 *
 * All methods must be called on the main thread.
 */
public class TvRemoteHandler {
    public enum Mode {
        MOUSE,
        PLAYER
    }

    public interface Listener {
        void onTvRemoteModeChanged(Mode mode);
        void onTvRemoteMenuRequested();
        void onTvRemoteDisconnectRequested();
    }

    // These keys have different actions for short and long presses
    private static final Set<Integer> LONG_PRESS_KEYS = Set.of(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE
    );
    private static final Set<Integer> CONTROL_KEYS = Set.of(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN
    );
    private static final Set<Integer> SCROLL_KEYS = Set.of(
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN
    );

    private static final int LONG_PRESS_MS = 800;
    private static final int KEY_PRESS_MS = 50;

    private static final int MOVE_INTERVAL_MS = 16;
    private static final double MS_PER_SECOND = 1000;
    private static final double FULL_PERCENTAGE = 100;

    // A short press moves the cursor by a small step, so it's possible to hit small targets.
    // Holding the button starts a slow movement and then accelerates it.
    private static final int HOLD_DELAY_MS = 200;
    private static final int ACCELERATION_DELAY_MS = 500;
    private static final int ACCELERATION_DURATION_MS = 1200;

    // A jump is split into several moves, because the host may accelerate a single long move
    private static final int DOUBLE_PRESS_MS = 250;
    private static final int JUMP_MOVES = 10;
    private static final double JUMP_SCREEN_PART = 1 / 3.0;

    // All distances are relative to the stream width, so they look the same at any resolution
    private static final double STEP_DISTANCE = 1 / 320.0;
    private static final double MIN_SPEED_PER_SECOND = 0.12;
    private static final double MAX_SPEED_PER_SECOND = 1.0;

    // One click of a mouse wheel is 120
    private static final int SCROLL_STEP = 120;
    private static final int SCROLL_SPEED_PER_SECOND = 1500;

    private final NvConnection conn;
    private final KeyboardTranslator keyboardTranslator;
    private final int streamWidth;
    private final int streamHeight;
    private final double speedMultiplier;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable moveRunnable = this::moveWhileHeld;
    private final Runnable jumpRunnable = this::continueJump;
    private final Runnable scrollRunnable = this::scrollWhileHeld;
    private final Runnable longPressRunnable = this::onLongPress;
    private final Runnable rightClickRunnable = this::onLongClick;

    private final Set<Integer> heldKeys = new HashSet<>();
    private Mode mode = Mode.MOUSE;
    private int pendingLongPressKey = KeyEvent.KEYCODE_UNKNOWN;

    // OK is held, but it isn't clear yet if it's a click, a right-click or a drag
    private boolean clickPending;
    private boolean dragging;

    private long moveStartTime;
    private long lastMoveTime;
    private double remainderX;
    private double remainderY;

    private int lastArrowKey = KeyEvent.KEYCODE_UNKNOWN;
    private long lastArrowPressTime;
    private int jumpDirectionX;
    private int jumpDirectionY;
    private int remainingJumpMoves;

    public TvRemoteHandler(NvConnection conn, KeyboardTranslator keyboardTranslator, int streamWidth,
                           int streamHeight, int speedPercentage, Listener listener) {
        this.conn = conn;
        this.keyboardTranslator = keyboardTranslator;
        this.streamWidth = streamWidth;
        this.streamHeight = streamHeight;
        this.speedMultiplier = speedPercentage / FULL_PERCENTAGE;
        this.listener = listener;
    }

    public Mode getMode() {
        return mode;
    }

    public boolean handleKeyDown(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (!isHandledKey(keyCode)) {
            return false;
        }

        // In player mode, the host repeats held keys by itself
        if (event.getRepeatCount() > 0 || !heldKeys.add(keyCode)) {
            return true;
        }

        if (LONG_PRESS_KEYS.contains(keyCode)) {
            pendingLongPressKey = keyCode;
            handler.removeCallbacks(longPressRunnable);
            handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
        }
        else if (mode == Mode.PLAYER) {
            sendPlayerKey(keyCode, KeyboardPacket.KEY_DOWN);
        }
        else {
            pressMouseKey(keyCode);
        }
        return true;
    }

    private void pressMouseKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            pressOk();
        }
        else if (SCROLL_KEYS.contains(keyCode)) {
            startScrolling();
        }
        else {
            if (clickPending) {
                startDragging();
            }
            pressArrow(keyCode);
        }
    }

    private void pressArrow(int keyCode) {
        if (isDoublePress(keyCode)) {
            startJump();
        }
        else {
            startMoving();
        }
    }

    private void pressOk() {
        if (getDirectionX() != 0 || getDirectionY() != 0) {
            startDragging();
        }
        else {
            clickPending = true;
            handler.postDelayed(rightClickRunnable, LONG_PRESS_MS);
        }
    }

    private void startDragging() {
        cancelClick();
        dragging = true;
        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
    }

    private void releaseOk() {
        if (dragging) {
            dragging = false;
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
        }
        else if (clickPending) {
            cancelClick();
            click(MouseButtonPacket.BUTTON_LEFT);
        }
    }

    private void onLongClick() {
        clickPending = false;
        click(MouseButtonPacket.BUTTON_RIGHT);
    }

    private void click(byte mouseButton) {
        conn.sendMouseButtonDown(mouseButton);
        handler.postDelayed(() -> conn.sendMouseButtonUp(mouseButton), KEY_PRESS_MS);
    }

    private void cancelClick() {
        clickPending = false;
        handler.removeCallbacks(rightClickRunnable);
    }

    private boolean isDoublePress(int keyCode) {
        long now = SystemClock.uptimeMillis();
        boolean doublePress = keyCode == lastArrowKey && now - lastArrowPressTime <= DOUBLE_PRESS_MS && heldKeys.size() == 1;

        // The next press after a jump starts over
        lastArrowKey = doublePress ? KeyEvent.KEYCODE_UNKNOWN : keyCode;
        lastArrowPressTime = now;
        return doublePress;
    }

    public boolean handleKeyUp(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (!isHandledKey(keyCode)) {
            return false;
        }

        if (heldKeys.remove(keyCode)) {
            release(keyCode);
        }
        return true;
    }

    /**
     * Releases everything that's held on the host. This must be called if we may miss key up events.
     */
    public void releaseAll() {
        handler.removeCallbacks(moveRunnable);
        handler.removeCallbacks(jumpRunnable);
        handler.removeCallbacks(scrollRunnable);
        cancelLongPress();
        cancelClick();

        Set<Integer> keys = new HashSet<>(heldKeys);
        heldKeys.clear();
        keys.forEach(this::release);
    }

    private void release(int keyCode) {
        if (LONG_PRESS_KEYS.contains(keyCode)) {
            if (pendingLongPressKey == keyCode) {
                cancelLongPress();
                onShortPress(keyCode);
            }
            return;
        }

        if (mode == Mode.PLAYER) {
            sendPlayerKey(keyCode, KeyboardPacket.KEY_UP);
        }
        else if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            releaseOk();
        }
    }

    private void onShortPress(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            sendKey(KeyEvent.KEYCODE_ESCAPE, KeyboardPacket.KEY_DOWN);
            handler.postDelayed(() -> sendKey(KeyEvent.KEYCODE_ESCAPE, KeyboardPacket.KEY_UP), KEY_PRESS_MS);
        }
        else {
            switchMode();
        }
    }

    private void onLongPress() {
        int keyCode = pendingLongPressKey;
        pendingLongPressKey = KeyEvent.KEYCODE_UNKNOWN;

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            listener.onTvRemoteDisconnectRequested();
        }
        else {
            listener.onTvRemoteMenuRequested();
        }
    }

    private void cancelLongPress() {
        pendingLongPressKey = KeyEvent.KEYCODE_UNKNOWN;
        handler.removeCallbacks(longPressRunnable);
    }

    private void switchMode() {
        releaseAll();
        mode = mode == Mode.MOUSE ? Mode.PLAYER : Mode.MOUSE;
        listener.onTvRemoteModeChanged(mode);
    }

    private void sendPlayerKey(int keyCode, byte direction) {
        int hostKeyCode = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ? KeyEvent.KEYCODE_SPACE : keyCode;
        sendKey(hostKeyCode, direction);
    }

    private void sendKey(int keyCode, byte direction) {
        conn.sendKeyboardInput(keyboardTranslator.translate(keyCode, -1), direction, (byte) 0, (byte) 0);
    }

    private void startScrolling() {
        conn.sendMouseHighResScroll((short) (getScrollDirection() * SCROLL_STEP));
        handler.removeCallbacks(scrollRunnable);
        handler.postDelayed(scrollRunnable, HOLD_DELAY_MS);
    }

    private void scrollWhileHeld() {
        if (getScrollDirection() == 0) {
            return;
        }

        conn.sendMouseHighResScroll((short) (getScrollDirection() * SCROLL_SPEED_PER_SECOND * MOVE_INTERVAL_MS / MS_PER_SECOND));
        handler.postDelayed(scrollRunnable, MOVE_INTERVAL_MS);
    }

    private int getScrollDirection() {
        return getHeld(KeyEvent.KEYCODE_CHANNEL_UP) - getHeld(KeyEvent.KEYCODE_CHANNEL_DOWN);
    }

    private void startJump() {
        handler.removeCallbacks(moveRunnable);
        handler.removeCallbacks(jumpRunnable);
        remainderX = 0;
        remainderY = 0;

        // The button may be released before the jump ends
        jumpDirectionX = getDirectionX();
        jumpDirectionY = getDirectionY();
        remainingJumpMoves = JUMP_MOVES;
        continueJump();
    }

    private void continueJump() {
        moveBy(jumpDirectionX * JUMP_SCREEN_PART * streamWidth / JUMP_MOVES,
                jumpDirectionY * JUMP_SCREEN_PART * streamHeight / JUMP_MOVES);

        remainingJumpMoves--;
        if (remainingJumpMoves > 0) {
            handler.postDelayed(jumpRunnable, MOVE_INTERVAL_MS);
        }
        else {
            scheduleMoveWhileHeld();
        }
    }

    private void startMoving() {
        handler.removeCallbacks(moveRunnable);
        handler.removeCallbacks(jumpRunnable);
        remainderX = 0;
        remainderY = 0;
        move(STEP_DISTANCE);
        scheduleMoveWhileHeld();
    }

    private void scheduleMoveWhileHeld() {
        moveStartTime = SystemClock.uptimeMillis() + HOLD_DELAY_MS;
        lastMoveTime = moveStartTime;
        handler.postDelayed(moveRunnable, HOLD_DELAY_MS);
    }

    private void moveWhileHeld() {
        if (getDirectionX() == 0 && getDirectionY() == 0) {
            return;
        }

        long now = SystemClock.uptimeMillis();
        move(getSpeedPerSecond(now - moveStartTime) * (now - lastMoveTime) / MS_PER_SECOND);
        lastMoveTime = now;
        handler.postDelayed(moveRunnable, MOVE_INTERVAL_MS);
    }

    private double getSpeedPerSecond(long heldMs) {
        double progress = (double) (heldMs - ACCELERATION_DELAY_MS) / ACCELERATION_DURATION_MS;
        progress = Math.max(0, Math.min(1, progress));
        return (MIN_SPEED_PER_SECOND + (MAX_SPEED_PER_SECOND - MIN_SPEED_PER_SECOND) * progress * progress) * speedMultiplier;
    }

    private void move(double distance) {
        moveBy(getDirectionX() * distance * streamWidth, getDirectionY() * distance * streamWidth);
    }

    private void moveBy(double distanceX, double distanceY) {
        // Keep the fractions for the next time, otherwise slow movement would be uneven
        remainderX += distanceX;
        remainderY += distanceY;

        short deltaX = (short) remainderX;
        short deltaY = (short) remainderY;
        remainderX -= deltaX;
        remainderY -= deltaY;

        if (deltaX != 0 || deltaY != 0) {
            conn.sendMouseMove(deltaX, deltaY);
        }
    }

    private int getDirectionX() {
        return getHeld(KeyEvent.KEYCODE_DPAD_RIGHT) - getHeld(KeyEvent.KEYCODE_DPAD_LEFT);
    }

    private int getDirectionY() {
        return getHeld(KeyEvent.KEYCODE_DPAD_DOWN) - getHeld(KeyEvent.KEYCODE_DPAD_UP);
    }

    private int getHeld(int keyCode) {
        return heldKeys.contains(keyCode) ? 1 : 0;
    }

    private boolean isHandledKey(int keyCode) {
        return LONG_PRESS_KEYS.contains(keyCode) || CONTROL_KEYS.contains(keyCode) ||
                (mode == Mode.MOUSE && SCROLL_KEYS.contains(keyCode));
    }
}
