package com.maydings.vibelauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Remote buttons given something to do (Settings > General > Remote buttons): a press and a hold of a button
 * each open an app, switch to a TV input or do an action, whatever app is in front. HomeKeyService sees the keys
 * and asks here what one does; the buttons are kept with the settings, one to a line: its key, what a press does
 * and what a hold does, with tabs between.
 *
 * A key is "k" and Android's key code, or for a button Android has no code for, "s" and the number the remote
 * itself sends (its scan code). What it does is "" (nothing), "app:" and a package, "input:" and a TV input's
 * id, or "do:" and one of ACTIONS.
 */
final class RemoteButtons {

    static final String APP = "app:", INPUT = "input:", DO = "do:";
    static final String HOME = "home", SETTINGS = "settings", TV_SETTINGS = "tvsettings", INPUTS = "inputs",
            SCREENSAVER = "screensaver", MUTE = "mute", SLEEP = "sleep", POWER = "power";
    /** Every action, in the order they're listed. */
    static final String[] ACTIONS = {HOME, SETTINGS, TV_SETTINGS, INPUTS, SCREENSAVER, MUTE, SLEEP, POWER};

    /** What Home is asked to do as it opens (MainActivity): INPUTS, SCREENSAVER or SETTINGS. */
    static final String EXTRA = "com.maydings.vibelauncher.REMOTE_DO";

    private static final Pattern KEY = Pattern.compile("[ks][0-9]{1,6}");

    /**
     * Settings is asking which button (Add a button): the next one pressed goes here instead of doing what it's
     * set to. Null otherwise.
     */
    static volatile Consumer<KeyEvent> learner;

    /** One button: its key, and what a press and a hold of it do ("" for nothing). */
    static final class Button {
        final String key;
        String press = "", hold = "";

        Button(String key) {
            this.key = key;
        }
    }

    private RemoteButtons() {
    }

    /** The key a button is kept under: by Android's code where it has one, else by the remote's own number. */
    static String key(int keyCode, int scanCode) {
        if (keyCode > 0) return "k" + keyCode;
        return scanCode > 0 ? "s" + scanCode : null;
    }

    /**
     * Whether a button may be given something else to do: not the ones the TV can't be used without (the arrows,
     * OK, Back, Home and power).
     */
    static boolean mappable(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_WAKEUP:
            case KeyEvent.KEYCODE_SLEEP:
                return false;
            default:
                return true;
        }
    }

    /** The buttons as kept: lines that aren't one (or do nothing) are left out, and of a key twice the last stays. */
    static List<Button> parse(String saved) {
        List<Button> buttons = new ArrayList<>();
        if (saved == null) return buttons;
        for (String line : saved.split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length != 3 || !KEY.matcher(parts[0]).matches()) continue;
            if (!target(parts[1]) || !target(parts[2]) || (parts[1].isEmpty() && parts[2].isEmpty())) continue;
            Button button = new Button(parts[0]);
            button.press = parts[1];
            button.hold = parts[2];
            for (int i = buttons.size() - 1; i >= 0; i--) {
                if (buttons.get(i).key.equals(button.key)) buttons.remove(i);
            }
            buttons.add(button);
        }
        return buttons;
    }

    /** As kept: those that do nothing are left out. */
    static String format(List<Button> buttons) {
        StringBuilder out = new StringBuilder();
        for (Button b : buttons) {
            if (b.press.isEmpty() && b.hold.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(b.key).append('\t').append(b.press).append('\t').append(b.hold);
        }
        return out.toString();
    }

    /** Whether this says what a button does: nothing, or one of the three kinds, with nothing that ends a line. */
    static boolean target(String target) {
        if (target.isEmpty()) return true;
        if (target.indexOf('\t') >= 0 || target.indexOf('\n') >= 0) return false;
        if (target.startsWith(APP)) return target.length() > APP.length();
        if (target.startsWith(INPUT)) return target.length() > INPUT.length();
        if (!target.startsWith(DO)) return false;
        for (String action : ACTIONS) if (target.equals(DO + action)) return true;
        return false;
    }

    /** What was last read from the settings, and the buttons it gave: read once for the keys that come by. */
    private static String readFrom;
    private static List<Button> read = new ArrayList<>();

    static synchronized List<Button> list(Context context) {
        String saved = new VibeSettings(context).remoteButtons();
        if (!saved.equals(readFrom)) {
            read = parse(saved);
            readFrom = saved;
        }
        return new ArrayList<>(read);
    }

    static void save(Context context, List<Button> buttons) {
        new VibeSettings(context).setRemoteButtons(format(buttons));
    }

    /** The button kept under this key, or null. */
    static Button find(Context context, String key) {
        for (Button b : list(context)) if (b.key.equals(key)) return b;
        return null;
    }

    /**
     * A button's name: Android's for its key ("Prog Red", "Media Play Pause"), or where it has none, numbered
     * (the string takes the number).
     */
    static String name(Context context, String key) {
        int number;
        try {
            number = Integer.parseInt(key.substring(1));
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            return key;
        }
        String android = key.startsWith("k") ? KeyEvent.keyCodeToString(number) : null;
        String name = android == null ? null : pretty(android);
        return name != null ? name : context.getString(R.string.remote_button_n, number);
    }

    /** "KEYCODE_PROG_RED" as "Prog Red"; null for what isn't a key's name (a bare number). */
    static String pretty(String android) {
        if (!android.startsWith("KEYCODE_") || android.length() == "KEYCODE_".length()) return null;
        StringBuilder out = new StringBuilder();
        for (String word : android.substring("KEYCODE_".length()).split("_")) {
            if (word.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return out.toString();
    }

    /** The actions this TV can do: Sleep only from Android 9, where the service may ask for it. */
    static List<String> actions() {
        List<String> actions = new ArrayList<>();
        for (String action : ACTIONS) {
            if (action.equals(SLEEP) && Build.VERSION.SDK_INT < 28) continue;
            actions.add(action);
        }
        return actions;
    }

    static int actionName(String action) {
        switch (action) {
            case HOME: return R.string.app_name;
            case SETTINGS: return R.string.vibe_settings;
            case TV_SETTINGS: return R.string.android_settings;
            case INPUTS: return R.string.remote_input_list;
            case SCREENSAVER: return R.string.back_screensaver;
            case MUTE: return R.string.remote_mute;
            case SLEEP: return R.string.remote_sleep;
            default: return R.string.remote_power_menu;
        }
    }

    /** What a press or a hold does, in words: the app's or the input's name (what names it, where it's gone). */
    static CharSequence label(Context context, String target) {
        if (target.isEmpty()) return context.getString(R.string.off);
        if (target.startsWith(APP)) {
            String pkg = target.substring(APP.length());
            PackageManager pm = context.getPackageManager();
            try {
                return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            } catch (PackageManager.NameNotFoundException e) {
                return pkg;
            }
        }
        if (target.startsWith(INPUT)) {
            String id = target.substring(INPUT.length());
            TvInputManager tim = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
            TvInputInfo info = tim == null ? null : tim.getTvInputInfo(id);
            return info == null ? id : inputName(context, info);
        }
        return context.getString(actionName(target.substring(DO.length())));
    }

    /** An input's name, with the one given to it in the TV's settings after it. */
    static String inputName(Context context, TvInputInfo info) {
        CharSequence l = info.loadLabel(context);
        String label = l == null ? info.getId() : l.toString();
        CharSequence custom = info.loadCustomLabel(context);
        if (custom != null && custom.length() > 0 && !custom.toString().equals(label)) label = label + " · " + custom;
        return label;
    }

    /** The address a TV input is switched to by. */
    static Intent inputIntent(String id) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(
                TvContract.buildChannelUriForPassthroughInput(id), "vnd.android.cursor.item/channel");
    }

    /**
     * An input opened in the TV's own TV app: other apps can claim the same address (an IPTV player, a file
     * manager), and with two or more Android shows a chooser instead of the input (upstream, on WhaleOS). False
     * where there's no TV app, or it doesn't answer.
     */
    static boolean openInTvApp(Context context, Intent view) {
        String tvApp = context.getString(R.string.live_tv_package).trim();
        if (tvApp.isEmpty()) return false;
        try {
            context.startActivity(new Intent(view).setPackage(tvApp).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** Does what a button is set to, from the service that saw it pressed. Nothing where it can't be done. */
    static void run(AccessibilityService service, String target) {
        if (target.startsWith(APP)) {
            String pkg = target.substring(APP.length());
            PackageManager pm = service.getPackageManager();
            Intent app = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (app == null) app = pm.getLaunchIntentForPackage(pkg);
            if (app != null) start(service, app);
        } else if (target.startsWith(INPUT)) {
            Intent view = inputIntent(target.substring(INPUT.length()));
            if (!openInTvApp(service, view)) start(service, view);
        } else if (target.startsWith(DO)) {
            act(service, target.substring(DO.length()));
        }
    }

    private static void act(AccessibilityService service, String action) {
        switch (action) {
            case HOME:
                start(service, home(service));
                break;
            case SETTINGS:
            case INPUTS:
            case SCREENSAVER:
                start(service, home(service).putExtra(EXTRA, action));   // Home's own: it opens, then does it
                break;
            case TV_SETTINGS:
                start(service, SystemSettings.intent(service));
                break;
            case MUTE:
                AudioManager audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE,
                            AudioManager.FLAG_SHOW_UI);
                }
                break;
            case SLEEP:
                if (Build.VERSION.SDK_INT >= 28) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                break;
            case POWER:
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG);
                break;
            default:
        }
    }

    private static Intent home(Context context) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(context.getPackageName())
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    private static void start(Context context, Intent intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // The app or the input has gone, or the TV won't have it opened: the button does nothing.
        }
    }
}
