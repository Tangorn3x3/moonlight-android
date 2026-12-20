package com.limelight.ui;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Adapter;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;

import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

/**
 * A menu shown over the stream. Submenus open to the side, so it works well with a D-pad.
 */
public class QuickMenu {
    public static class Item {
        private final int title;
        private final Runnable action;
        private final List<Item> submenu;

        private Item(int title, Runnable action, List<Item> submenu) {
            this.title = title;
            this.action = action;
            this.submenu = submenu;
        }

        public static Item action(int title, Runnable action) {
            return new Item(title, action, List.of());
        }

        public static Item submenu(int title, List<Item> submenu) {
            return new Item(title, null, submenu);
        }
    }

    private final Activity activity;
    private final List<Item> items;

    private Dialog dialog;
    private View menuView;
    private ListView mainColumn;
    private ListView submenuColumn;

    public QuickMenu(Activity activity, List<Item> items) {
        this.activity = activity;
        this.items = items;
    }

    public void show() {
        menuView = activity.getLayoutInflater().inflate(R.layout.quick_menu, null);
        mainColumn = menuView.findViewById(R.id.quickMenuMain);
        submenuColumn = menuView.findViewById(R.id.quickMenuSubmenu);

        fillColumn(mainColumn, items);
        mainColumn.setOnKeyListener((column, keyCode, event) -> handleMainKey(keyCode, event));
        submenuColumn.setOnKeyListener((column, keyCode, event) -> handleSubmenuKey(keyCode, event));

        dialog = new Dialog(activity, R.style.QuickMenuTheme);
        dialog.setContentView(menuView);

        // Stay at the side, so the menu doesn't move when a submenu opens
        Window dialogWindow = dialog.getWindow();
        dialogWindow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        WindowManager.LayoutParams attributes = dialogWindow.getAttributes();
        attributes.x = activity.getResources().getDimensionPixelSize(R.dimen.quick_menu_margin);
        dialogWindow.setAttributes(attributes);

        fitWindow();
        dialog.show();
    }

    // Android limits the width of dialogs that wrap their content, which would cut off the submenu
    private void fitWindow() {
        menuView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        dialog.getWindow().setLayout(menuView.getMeasuredWidth(), menuView.getMeasuredHeight());
    }

    private void fillColumn(ListView column, List<Item> columnItems) {
        List<String> titles = new ArrayList<>();
        for (Item columnItem : columnItems) {
            String title = activity.getString(columnItem.title);
            titles.add(columnItem.submenu.isEmpty() ? title : activity.getString(R.string.quick_menu_submenu_title, title));
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, R.layout.quick_menu_item, titles);
        column.setAdapter(adapter);
        fitColumn(column, adapter);
        column.setOnItemClickListener((parent, row, position, id) -> select(columnItems.get(position)));
    }

    // A list can't wrap its content by itself, because it doesn't measure all rows
    private void fitColumn(ListView column, Adapter adapter) {
        int width = 0;
        int height = column.getPaddingTop() + column.getPaddingBottom();
        for (int i = 0; i < adapter.getCount(); i++) {
            View row = adapter.getView(i, null, column);
            row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            width = Math.max(width, row.getMeasuredWidth());
            height += row.getMeasuredHeight();
        }

        column.getLayoutParams().width = width;
        column.getLayoutParams().height = height;
    }

    private void select(Item selectedItem) {
        if (!selectedItem.submenu.isEmpty()) {
            openSubmenu(selectedItem);
            return;
        }

        dialog.dismiss();
        selectedItem.action.run();
    }

    private void openSubmenu(Item parentItem) {
        fillColumn(submenuColumn, parentItem.submenu);
        alignSubmenu(mainColumn.getChildAt(items.indexOf(parentItem)));
        submenuColumn.setVisibility(View.VISIBLE);
        fitWindow();
        submenuColumn.requestFocus();
        submenuColumn.setSelection(0);
    }

    // Put the submenu next to its parent item, but not below the end of the menu
    private void alignSubmenu(View parentRow) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) submenuColumn.getLayoutParams();
        int parentTop = parentRow.getTop() - mainColumn.getPaddingTop();
        params.topMargin = Math.max(0, Math.min(parentTop, mainColumn.getHeight() - params.height));
        submenuColumn.setLayoutParams(params);
    }

    private void closeSubmenu() {
        submenuColumn.setVisibility(View.GONE);
        fitWindow();
        mainColumn.requestFocus();
    }

    /**
     * Moves from the first item to the last one and back. A held button stops at the end of the menu,
     * so it's easy to reach.
     */
    private static boolean wrapSelection(ListView column, int keyCode, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) {
            return false;
        }

        int position = column.getSelectedItemPosition();
        int lastPosition = column.getCount() - 1;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && position == 0) {
            column.setSelection(lastPosition);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && position == lastPosition) {
            column.setSelection(0);
            return true;
        }
        return false;
    }

    private boolean handleMainKey(int keyCode, KeyEvent event) {
        if (wrapSelection(mainColumn, keyCode, event)) {
            return true;
        }

        int position = mainColumn.getSelectedItemPosition();
        if (keyCode != KeyEvent.KEYCODE_DPAD_RIGHT || event.getAction() != KeyEvent.ACTION_DOWN ||
                position < 0 || items.get(position).submenu.isEmpty()) {
            return false;
        }

        openSubmenu(items.get(position));
        return true;
    }

    private boolean handleSubmenuKey(int keyCode, KeyEvent event) {
        if (wrapSelection(submenuColumn, keyCode, event)) {
            return true;
        }

        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_BACK) {
            return false;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            closeSubmenu();
        }
        return true;
    }
}
