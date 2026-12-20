package com.limelight.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import com.limelight.R;

/**
 * Asks for text to type on the host. TVs don't show their on-screen keyboard over the stream itself,
 * because it isn't a text field.
 */
public class TextInputDialog {
    public interface Listener {
        void onTextEntered(String text, boolean pressEnter);
    }

    private TextInputDialog() {
    }

    public static void show(Activity activity, Listener listener) {
        EditText textField = new EditText(activity);
        textField.setSingleLine();
        textField.setImeOptions(EditorInfo.IME_ACTION_GO);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.title_text_input)
                .setView(textField)
                .setPositiveButton(R.string.text_input_enter,
                        (clickedDialog, button) -> listener.onTextEntered(textField.getText().toString(), true))
                .setNeutralButton(R.string.text_input_type,
                        (clickedDialog, button) -> listener.onTextEntered(textField.getText().toString(), false))
                .create();

        textField.setOnEditorActionListener((field, actionId, event) -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });

        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        textField.requestFocus();
    }
}
