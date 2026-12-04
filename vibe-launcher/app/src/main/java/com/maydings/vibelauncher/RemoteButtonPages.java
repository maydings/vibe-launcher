package com.maydings.vibelauncher;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import com.maydings.vibelauncher.RemoteButtons.Button;
import com.maydings.vibelauncher.SettingsScreen.Page;
import com.maydings.vibelauncher.SettingsScreen.Row;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Settings > General > Remote buttons: the buttons set up (RemoteButtons), each with what a press and a hold of
 * it do, and Add a button, which asks for the button to be pressed. A change is kept as it's made.
 */
final class RemoteButtonPages {

    private final SettingsScreen screen;

    RemoteButtonPages(SettingsScreen screen) {
        this.screen = screen;
    }

    /** The service that does them (on or off), the buttons set up, and Add a button. */
    Page buttons() {
        Page page = screen.new Page(screen.ctx.getString(R.string.remote_buttons));
        page.footnote = R.string.remote_buttons_short;
        // Made again on coming back to it: a button may have been added, changed or removed meanwhile.
        page.rebuild = () -> fill(page);
        fill(page);
        return page;
    }

    /** The button whose page was last opened: where focus goes when the list is made again. */
    private String lastKey;

    private void fill(Page page) {
        page.list.removeAllViews();
        page.rows.clear();
        page.stops.clear();
        page.opened = null;
        // First, what does them: off, they do nothing. Turned on here, after its window saying what it sees, and
        // off again here.
        String needs = screen.ctx.getString(R.string.remote_needs_service, screen.ctx.getString(R.string.remote_service));
        Row[] service = {null};
        service[0] = page.add(screen.ctx.getString(R.string.remote_service),
                () -> screen.ctx.getString(DefaultHome.homeButtonOn(screen.ctx) ? R.string.on : R.string.off), () -> {
                    if (screen.host == null) return;
                    if (!DefaultHome.homeButtonOn(screen.ctx)) {
                        HomeButtonLink.offer(screen.host, needs, service[0]::refresh);
                        return;
                    }
                    Runnable off = HomeButtonLink.turnOff;
                    if (off != null) off.run();
                    else HomeButtonLink.openSettings(screen.host);
                    screen.handler.postDelayed(service[0]::refresh, 300);   // Android notes it a moment later
                });
        service[0].aboutText = needs;
        serviceRow = service[0];
        for (Button button : RemoteButtons.list(screen.ctx)) {
            Row[] row = {null};
            row[0] = page.add(RemoteButtons.name(screen.ctx, button.key), () -> summary(button), () -> {
                lastKey = button.key;
                screen.open(button(button), row[0]);
            });
            row[0].view.findViewById(R.id.chevron).setVisibility(View.VISIBLE);
            if (button.key.equals(lastKey)) page.opened = row[0];
        }
        Row[] add = {null};
        add[0] = page.add(R.string.remote_add, null, () -> learn(add[0]));
        if (page.opened == null && lastKey != null) page.opened = add[0];   // the one added or opened is gone
    }

    /** The service's row on the list, if it's been opened. */
    private Row serviceRow;

    /** On or off as the service is now: again when Settings is back from Accessibility. */
    void showService() {
        if (serviceRow != null) serviceRow.refresh();
    }

    /** What the button does, on its row: its press, then its hold. */
    private CharSequence summary(Button button) {
        String hold = button.hold.isEmpty() ? "" : screen.ctx.getString(R.string.remote_on_hold) + ": "
                + RemoteButtons.label(screen.ctx, button.hold);
        if (button.press.isEmpty()) return hold;
        return RemoteButtons.label(screen.ctx, button.press) + (hold.isEmpty() ? "" : " · " + hold);
    }

    /**
     * Asks for the button: the next one pressed that may be set up opens its page (the one it has, if it's set up
     * already). From the service where it's on, which sees buttons no app does; else from the window itself.
     * The arrows, OK and Back work as ever, so Cancel can be reached.
     */
    private void learn(Row from) {
        Activity host = screen.host;
        if (host == null) return;
        View panel = host.getLayoutInflater().inflate(R.layout.dialog_update,
                host.findViewById(android.R.id.content), false);
        ((TextView) panel.findViewById(R.id.updateTitle)).setText(R.string.remote_press_it);
        String notes = host.getString(R.string.remote_buttons_short) + "\n\n" + host.getString(R.string.remote_tv_keeps);
        ((TextView) panel.findViewById(R.id.notes)).setText(notes);
        panel.findViewById(R.id.install).setVisibility(View.GONE);
        TextView cancel = panel.findViewById(R.id.cancelUpdate);
        Highlight.pill(cancel, Highlight.SETTINGS);
        Dialog dialog = new Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar);
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout((int) (560 * host.getResources().getDisplayMetrics().density),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        Consumer<KeyEvent> pressed = event -> {
            String key = RemoteButtons.key(event.getKeyCode(), event.getScanCode());
            if (key == null || !dialog.isShowing()) return;
            dialog.dismiss();
            if (screen.host != host) return;   // Settings has closed meanwhile
            Button known = RemoteButtons.find(screen.ctx, key);
            lastKey = key;
            screen.open(button(known != null ? known : new Button(key)), from);
        };
        dialog.setOnKeyListener((d, code, event) -> {
            if (!RemoteButtons.mappable(code)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) pressed.accept(event);
            return true;
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(d -> {
            RemoteButtons.learner = null;
            asking = null;
        });
        RemoteButtons.learner = pressed;
        asking = dialog;
        dialog.show();
        cancel.requestFocus();
    }

    /** The window asking for a button, while it's up. */
    private Dialog asking;

    /** Settings is left: the window asking for a button goes, and with it the service's wait for one. */
    void stopAsking() {
        if (asking != null) asking.dismiss();
    }

    /** One button: what a press does, what a hold does, and Remove. */
    private Page button(Button button) {
        Page page = screen.new Page(RemoteButtons.name(screen.ctx, button.key));
        page.footnote = R.string.remote_buttons_short;
        page.link(R.string.remote_on_press, () -> RemoteButtons.label(screen.ctx, button.press), () -> target(button, false));
        page.link(R.string.remote_on_hold, () -> RemoteButtons.label(screen.ctx, button.hold), () -> target(button, true));
        page.add(R.string.remove, null, () -> {
            button.press = "";
            button.hold = "";
            keep(button);
            screen.back();
        });
        return page;
    }

    private static String of(Button button, boolean hold) {
        return hold ? button.hold : button.press;
    }

    /** The button with this for its press or its hold, kept at once. */
    private void set(Button button, boolean hold, String target) {
        if (hold) button.hold = target;
        else button.press = target;
        keep(button);
    }

    /** Kept in its place among the others, or after them when it's new; one that does nothing isn't kept. */
    private void keep(Button button) {
        List<Button> all = RemoteButtons.list(screen.ctx);
        int at = all.size();
        for (int i = 0; i < all.size(); i++) if (all.get(i).key.equals(button.key)) at = i;
        if (at < all.size()) all.set(at, button);
        else all.add(button);
        RemoteButtons.save(screen.ctx, all);
    }

    /** What a press (or a hold) does: nothing, an app, a TV input, or one of the actions. The one chosen is ticked. */
    private Page target(Button button, boolean hold) {
        Page page = screen.new Page(screen.ctx.getString(hold ? R.string.remote_on_hold : R.string.remote_on_press));
        Row off = pick(page, screen.ctx.getString(R.string.off), button, hold, "");
        if (of(button, hold).isEmpty()) page.opened = off;
        Row app = page.link(R.string.remote_app, () -> of(button, hold).startsWith(RemoteButtons.APP)
                ? RemoteButtons.label(screen.ctx, of(button, hold)) : "", () -> apps(button, hold));
        if (of(button, hold).startsWith(RemoteButtons.APP)) page.opened = app;
        if (!inputs().isEmpty()) {
            Row input = page.link(R.string.inputs, () -> of(button, hold).startsWith(RemoteButtons.INPUT)
                    ? RemoteButtons.label(screen.ctx, of(button, hold)) : "", () -> inputs(button, hold));
            if (of(button, hold).startsWith(RemoteButtons.INPUT)) page.opened = input;
        }
        for (String action : RemoteButtons.actions()) {
            String target = RemoteButtons.DO + action;
            Row row = pick(page, screen.ctx.getString(RemoteButtons.actionName(action)), button, hold, target);
            if (target.equals(of(button, hold))) page.opened = row;
        }
        return page;
    }

    /** A row that sets the press (or the hold) to this, ticked while it's the one: the list stays, Back goes back. */
    private Row pick(Page page, CharSequence label, Button button, boolean hold, String target) {
        return page.add(label, () -> target.equals(of(button, hold)) ? "✓" : "", () -> {
            set(button, hold, target);
            page.refresh();
        });
    }

    /** The apps that can be opened, by name: those with a tile on a TV, then any others with one on a phone. */
    private Page apps(Button button, boolean hold) {
        Page page = screen.new Page(screen.ctx.getString(R.string.remote_app));
        PackageManager pm = screen.ctx.getPackageManager();
        Set<String> seen = new HashSet<>();
        List<String[]> apps = new ArrayList<>();   // {package, name}
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(screen.ctx.getPackageName()) || !seen.add(pkg)) continue;
                apps.add(new String[]{pkg, String.valueOf(ri.activityInfo.applicationInfo.loadLabel(pm))});
            }
        }
        Collator byName = Collator.getInstance();
        byName.setStrength(Collator.PRIMARY);
        Collections.sort(apps, (a, b) -> byName.compare(a[1], b[1]));
        for (String[] app : apps) {
            String target = RemoteButtons.APP + app[0];
            Row row = pick(page, app[1], button, hold, target);
            row.aboutText = app[0];
            if (target.equals(of(button, hold))) page.opened = row;
        }
        return page;
    }

    /**
     * The TV's inputs as the Inputs menu lists them: those that pass a picture through and aren't hidden in the
     * TV's settings, a device found behind a port (over HDMI-CEC) named after its port. {id, name}, HDMI first.
     */
    private List<String[]> inputs() {
        List<String[]> found = new ArrayList<>();
        TvInputManager tim = (TvInputManager) screen.ctx.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return found;
        List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
        Collections.sort(inputs, (a, b) -> {
            boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
            if (ha != hb) return ha ? -1 : 1;
            return a.getId().compareTo(b.getId());
        });
        for (TvInputInfo info : inputs) {
            if (info == null || !info.isPassthroughInput() || info.isHidden(screen.ctx)) continue;
            String name = RemoteButtons.inputName(screen.ctx, info);
            TvInputInfo port = info.getParentId() == null ? null : tim.getTvInputInfo(info.getParentId());
            if (port != null) name = RemoteButtons.inputName(screen.ctx, port) + " · " + name;
            found.add(new String[]{info.getId(), name});
        }
        return found;
    }

    private Page inputs(Button button, boolean hold) {
        Page page = screen.new Page(screen.ctx.getString(R.string.inputs));
        for (String[] input : inputs()) {
            String target = RemoteButtons.INPUT + input[0];
            Row row = pick(page, input[1], button, hold, target);
            if (target.equals(of(button, hold))) page.opened = row;
        }
        return page;
    }
}
