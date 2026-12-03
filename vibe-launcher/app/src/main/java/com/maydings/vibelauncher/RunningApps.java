package com.maydings.vibelauncher;

import android.content.Context;
import android.os.Handler;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The apps that are open: opened and not closed since, whether in front or behind. Android tells no app that, so
 * the TV is asked through ADB (its list of open tasks) each time Home comes to the front; where ADB doesn't
 * answer, none are known. Their tiles show a green dot (AppAdapter), and their menu has Close (TileMenus).
 */
final class RunningApps {

    private RunningApps() {
    }

    /** The open apps' packages, as last answered; never this launcher. Replaced whole, on the main thread. */
    static volatile Set<String> open = Collections.emptySet();

    private static volatile boolean asking;

    /** One open task in "am stack list": "taskId=5466: com.netflix.ninja/com.netflix.ninja.MainActivity ...". */
    private static final Pattern TASK = Pattern.compile("taskId=\\d+: ([\\w.]+)/");

    /** The packages with an open task in what "am stack list" printed, but for self. */
    static Set<String> parse(String stacks, String self) {
        Set<String> found = new HashSet<>();
        if (stacks == null) return found;
        Matcher m = TASK.matcher(stacks);
        while (m.find()) if (!m.group(1).equals(self)) found.add(m.group(1));
        return found;
    }

    /**
     * Asks the TV again, off the main thread, never showing its question; changed runs on the main thread if the
     * answer differs from the last. With the dots turned off, or ADB never having worked, there are none.
     */
    static void refresh(Context context, Handler handler, Runnable changed) {
        Context app = context.getApplicationContext();
        if (!new VibeSettings(app).runningApps() || !Adb.everWorked(app)) {
            set(Collections.emptySet(), changed);
            return;
        }
        if (asking) return;
        asking = true;
        new Thread(() -> {
            Adb.use(app);
            Adb.Result r = Adb.shell("am stack list", false);
            asking = false;
            Set<String> now = r.status == Adb.OK ? parse(r.output, app.getPackageName()) : Collections.<String>emptySet();
            handler.post(() -> set(now, changed));
        }).start();
    }

    private static void set(Set<String> now, Runnable changed) {
        if (now.equals(open)) return;
        open = now;
        changed.run();
    }

    /** Closes the app (its tasks and all it has running), then asks the TV again. */
    static void close(Context context, String pkg, Handler handler, Runnable changed) {
        if (pkg == null || !pkg.matches("[\\w.]+")) return;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            TvControl.shellQuietly(app, "am force-stop " + pkg);
            handler.post(() -> refresh(app, handler, changed));
        }).start();
    }
}
