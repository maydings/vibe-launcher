package com.maydings.vibelauncher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * The Home button, for a TV whose stock launcher stays on: installed without adb (a
 * release APK with Downloader or a file manager) there's no turning it off, and Android TV has no setting for the Home
 * app, so Home keeps opening the stock one. The
 * user turns this on under Settings > Accessibility, and then:
 * - Home is kept from the stock launcher: a press opens Vibe Launcher, a hold the TV's Settings (Google TV's
 *   own long-press panel needs a system permission);
 * - a stock home screen that comes up anyway (Back out of an app) is covered with Vibe Launcher;
 * - with Home at power-on (Settings), Home comes up after the screen turns on, unless a key was pressed first;
 * - Settings > General > Restart… opens the TV's power menu when ADB can't be reached, and Settings >
 *   Advanced > Default launcher turns it off (HomeButtonLink); it's offered there only when no ADB answers.
 *
 * It also does what the remote's buttons are set to in Settings > General > Remote buttons (RemoteButtons),
 * whatever app is in front: for that it's turned on where Vibe Launcher is Home as well.
 *
 * It hears only from the stock launchers, and only that one of their screens came up; it reads nothing on
 * screen. It sees every key and passes on all but Home and the buttons set up. While a game controller is connected it stops
 * looking at keys (with key filtering on, games stop seeing the controller's buttons as its own; upstream,
 * Steam Link with an Xbox controller): Home then reaches the stock launcher, which gets covered.
 */
public final class HomeKeyService extends AccessibilityService implements InputManager.InputDeviceListener {

    /** "package/activity" for every stock HOME activity, turned off ones included: firmware can turn them back on. */
    private final Set<String> stockHome = new HashSet<>();
    /** This Home press is kept from the system: its down went nowhere, so its up mustn't either. */
    private boolean homeKept;
    private InputManager input;
    /** Waits for the user to unlock when Android binds this service at boot; null otherwise. */
    private BroadcastReceiver unlockReceiver;
    private BroadcastReceiver screenOnReceiver;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** When the last key came by (uptime), for Home at power-on. */
    private long lastKeyAt;

    private Runnable pendingPowerOn;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        cleanup();   // in case Android reconnects without calling onDestroy()
        Set<String> packages = findStockHome();
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            // Screens from the stock launchers only; with none on this TV, none at all.
            if (packages.isEmpty()) {
                info.eventTypes = 0;
            } else {
                info.packageNames = packages.toArray(new String[0]);
            }
            setServiceInfo(info);
        }
        input = getSystemService(InputManager.class);
        if (input != null) {
            input.registerInputDeviceListener(this, null);
            updateKeyFilter();
        }
        HomeButtonLink.powerMenu = () -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
        HomeButtonLink.turnOff = this::disableSelf;
        // Home at power-on: from here while it's bound (PowerOnHome stands down), so a key pressed in the
        // app the TV woke up on keeps it there.
        screenOnReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                // Still locked after starting up (this service runs before the unlock): the settings can't be
                // read yet, and Home can't open.
                UserManager um = getSystemService(UserManager.class);
                if (um != null && !um.isUserUnlocked()) return;
                if (!new VibeSettings(context).powerOnHome()) return;
                long on = SystemClock.uptimeMillis();
                if (pendingPowerOn != null) handler.removeCallbacks(pendingPowerOn);
                pendingPowerOn = () -> {
                    PowerManager pm = getSystemService(PowerManager.class);
                    if (lastKeyAt < on && (pm == null || pm.isInteractive())) open(PowerOnHome.intent(HomeKeyService.this));
                };
                handler.postDelayed(pendingPowerOn, PowerOnHome.DELAY_MS);
            }
        };
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOnReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON), RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenOnReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));
        }
        // Direct-boot aware: Android 11 skips a service that isn't while the user is still locked at boot, and
        // some firmware (TCL, upstream) then turns it off for good. Home itself can only open after the unlock.
        UserManager users = getSystemService(UserManager.class);
        if (users == null || users.isUserUnlocked()) {
            probe();
            return;
        }
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                stopWaitingForUnlock();
                probe();
            }
        };
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED), RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
        }
        if (users.isUserUnlocked()) {   // it may have happened between the check and the registration
            stopWaitingForUnlock();
            probe();
        }
    }

    /** Fills stockHome and returns the stock launchers' packages. */
    private Set<String> findStockHome() {
        stockHome.clear();
        Set<String> packages = new HashSet<>();
        for (String category : STOCK_HOME_CATEGORIES) {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                ActivityInfo a = ri.activityInfo;
                // Not this launcher, Android's chooser, or the "Starting…" screen Android shows before the unlock.
                if (a == null || a.packageName.equals(getPackageName()) || a.packageName.equals("android")
                        || a.name.endsWith("FallbackHome")) continue;
                packages.add(a.packageName);
                stockHome.add(a.packageName + "/" + a.name);
                // An alias comes up under the activity it points to.
                if (a.targetActivity != null) stockHome.add(a.packageName + "/" + a.targetActivity);
            }
        }
        String boot = bootHome(systemProperty("persist.service.homepage.pkg"),
                systemProperty("persist.service.homepage.cls"), packages);
        if (boot != null) stockHome.add(boot);
        return packages;
    }

    /**
     * The categories a TV's own launcher may be listed under: Android's, and the two Coocaa OS uses instead
     * (upstream), where a look under Android's alone found none and the stock launcher was never covered.
     */
    static final String[] STOCK_HOME_CATEGORIES = {Intent.CATEGORY_HOME,
            "android.intent.category.HOME.CC", "android.intent.category.HOME.CC_MAIN"};

    /**
     * The screen the firmware names as shown at start (Coocaa: persist.service.homepage.pkg and .cls), as
     * "package/class", when its package is one of the stock launchers'; else null. It may be listed under no
     * home category at all, and its class needn't be under its package.
     */
    static String bootHome(String pkg, String cls, Set<String> stockPackages) {
        if (pkg == null || cls == null || pkg.isEmpty() || cls.isEmpty() || !stockPackages.contains(pkg)) return null;
        return pkg + "/" + cls;
    }

    /** A system property; "" where there's none or the firmware won't have it read. */
    @android.annotation.SuppressLint("PrivateApi")   // hidden, and the only place the firmware says it
    private static String systemProperty(String key) {
        try {
            Object value = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
            return value == null ? "" : value.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName(), cls = event.getClassName();
        if (pkg != null && cls != null && stockHome.contains(pkg + "/" + cls)) open(homeIntent());
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (!isPowerKey(event.getKeyCode())) lastKeyAt = SystemClock.uptimeMillis();   // the one that woke it doesn't count
        // Every other key goes on as usual, but for a button set up in Settings > General > Remote buttons.
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return remoteButton(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            // Decide once on initial key-down (avoids Binder IPC per key repeat and mid-press state flips).
            if (event.getRepeatCount() == 0) {
                UserManager um = getSystemService(UserManager.class);
                PowerManager power = getSystemService(PowerManager.class);
                homeKept = (um == null || um.isUserUnlocked())
                        && !DefaultHome.isHome(this)
                        && (power == null || power.isInteractive());
            }
            return homeKept;
        }
        if (!homeKept) return false;
        homeKept = false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            // A hold, by how long it was down: the TV's Settings. Else Vibe Launcher.
            boolean held = event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout();
            open(held ? SystemSettings.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) : homeIntent());
        }
        return true;
    }

    /** The set-up button that's down now (RemoteButtons), or null. */
    private RemoteButtons.Button held;
    /** Does its hold once it has been down long enough; null when it has none, or that's done or called off. */
    private Runnable holdSoon;
    /** This press has done something already (at once, with no hold to wait for, or its hold): its up does nothing. */
    private boolean heldDone;
    /** The user has unlocked since the TV started: only then can the buttons set up be read. */
    private boolean unlocked;

    /**
     * A button set up in Settings > General > Remote buttons: kept from the app in front, and what it's set to
     * done instead. With only a press set, at once; with a hold as well, the hold as soon as it has been down
     * that long, else the press as it comes up. While Settings asks which button (Add a button), the press goes
     * there. Any other key: false, and it goes on as usual.
     */
    private boolean remoteButton(KeyEvent event) {
        int code = event.getKeyCode();
        String key = RemoteButtons.mappable(code) ? RemoteButtons.key(code, event.getScanCode()) : null;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) return held != null && held.key.equals(key);
            letGo();
            if (key == null) return false;
            java.util.function.Consumer<KeyEvent> learner = RemoteButtons.learner;
            if (!unlocked) {   // asked until it's so, then no more: it stays so until the TV restarts
                UserManager um = getSystemService(UserManager.class);
                unlocked = um == null || um.isUserUnlocked();
                if (!unlocked) return false;   // the settings can't be read yet
            }
            RemoteButtons.Button button = learner != null ? new RemoteButtons.Button(key) : RemoteButtons.find(this, key);
            if (button == null) return false;
            held = button;
            heldDone = true;
            if (learner != null) {
                learner.accept(event);
            } else if (button.hold.isEmpty()) {
                RemoteButtons.run(this, button.press);
            } else {
                heldDone = false;
                holdSoon = () -> {
                    holdSoon = null;
                    heldDone = true;
                    RemoteButtons.run(this, button.hold);
                };
                handler.postDelayed(holdSoon, ViewConfiguration.getLongPressTimeout());
            }
            return true;
        }
        if (held == null || !held.key.equals(key)) return false;
        RemoteButtons.Button button = held;
        boolean done = heldDone;
        letGo();
        if (!done && !event.isCanceled()) RemoteButtons.run(this, button.press);
        return true;
    }

    /** No set-up button is down any more: its hold, if still to come, is called off. */
    private void letGo() {
        if (holdSoon != null) handler.removeCallbacks(holdSoon);
        holdSoon = null;
        held = null;
    }

    private static boolean isPowerKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_POWER || keyCode == KeyEvent.KEYCODE_TV_POWER
                || keyCode == KeyEvent.KEYCODE_WAKEUP || keyCode == KeyEvent.KEYCODE_SLEEP;
    }

    /**
     * The stock home may already be on screen when Android binds this service (at boot, after an update of
     * Vibe Launcher), so no event for it comes. ProbeActivity opens and closes at once: whatever was in front
     * comes back and says so, and onAccessibilityEvent covers it only if it's the stock home.
     */
    private void probe() {
        if (stockHome.isEmpty()) return;
        open(new Intent(this, ProbeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(getPackageName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // Not before the unlock: the stock home stays this once.
        }
    }

    /**
     * Looks at keys only while no game controller is connected. A controller has all the SOURCE_GAMEPAD and
     * SOURCE_JOYSTICK bits; either alone isn't one (upstream, on a TCL: its voice remote reports a joystick,
     * its virtual search keyboard a gamepad).
     */
    private void updateKeyFilter() {
        boolean gamepad = false;
        for (int id : input.getInputDeviceIds()) {
            InputDevice d = input.getInputDevice(id);
            if (d == null || d.isVirtual()) continue;
            int s = d.getSources();
            if ((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    && (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
                gamepad = true;
                break;
            }
        }
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        boolean filtering = (info.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0;
        if (filtering != gamepad) return;   // already right
        info.flags ^= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(info);
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        updateKeyFilter();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        updateKeyFilter();
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        updateKeyFilter();
    }

    private void stopWaitingForUnlock() {
        if (unlockReceiver == null) return;
        try {
            unregisterReceiver(unlockReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        unlockReceiver = null;
    }

    private void cleanup() {
        HomeButtonLink.powerMenu = null;
        HomeButtonLink.turnOff = null;
        handler.removeCallbacksAndMessages(null);
        pendingPowerOn = null;
        holdSoon = null;
        held = null;
        if (screenOnReceiver != null) {
            try {
                unregisterReceiver(screenOnReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            screenOnReceiver = null;
        }
        stopWaitingForUnlock();
        if (input != null) {
            input.unregisterInputDeviceListener(this);
            input = null;
        }
        homeKept = false;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
    }
}
