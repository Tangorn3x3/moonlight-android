package com.limelight.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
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

    private AlertDialog dialog;
    private ListView mainColumn;
    private ListView submenuColumn;

    public QuickMenu(Activity activity, List<Item> items) {
        this.activity = activity;
        this.items = items;
    }

    public void show() {
        View menuView = activity.getLayoutInflater().inflate(R.layout.quick_menu, null);
        mainColumn = menuView.findViewById(R.id.quickMenuMain);
        submenuColumn = menuView.findViewById(R.id.quickMenuSubmenu);

        fillColumn(mainColumn, items);
        mainColumn.setOnKeyListener((column, keyCode, event) -> handleMainKey(keyCode, event));
        submenuColumn.setOnKeyListener((column, keyCode, event) -> handleSubmenuKey(keyCode, event));

        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.title_quick_menu)
                .setView(menuView)
                .show();

        // Stay at the side, so the menu doesn't move when a submenu opens
        Window dialogWindow = dialog.getWindow();
        dialogWindow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        dialogWindow.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void fillColumn(ListView column, List<Item> columnItems) {
        List<String> titles = new ArrayList<>();
        for (Item columnItem : columnItems) {
            String title = activity.getString(columnItem.title);
            titles.add(columnItem.submenu.isEmpty() ? title : activity.getString(R.string.quick_menu_submenu_title, title));
        }

        column.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, titles));
        column.setOnItemClickListener((parent, row, position, id) -> select(columnItems.get(position)));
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
        submenuColumn.setVisibility(View.VISIBLE);
        submenuColumn.requestFocus();
        submenuColumn.setSelection(0);
    }

    private void closeSubmenu() {
        submenuColumn.setVisibility(View.GONE);
        mainColumn.requestFocus();
    }

    private boolean handleMainKey(int keyCode, KeyEvent event) {
        int position = mainColumn.getSelectedItemPosition();
        if (keyCode != KeyEvent.KEYCODE_DPAD_RIGHT || event.getAction() != KeyEvent.ACTION_DOWN ||
                position < 0 || items.get(position).submenu.isEmpty()) {
            return false;
        }

        openSubmenu(items.get(position));
        return true;
    }

    private boolean handleSubmenuKey(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_BACK) {
            return false;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            closeSubmenu();
        }
        return true;
    }
}
