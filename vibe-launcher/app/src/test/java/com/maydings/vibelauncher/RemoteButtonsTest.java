package com.maydings.vibelauncher;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** The remote's buttons as they're kept, keyed and named (RemoteButtons). */
public class RemoteButtonsTest {

    @Test
    public void keptAndReadBack() {
        List<RemoteButtons.Button> buttons = new ArrayList<>();
        RemoteButtons.Button red = new RemoteButtons.Button("k183");
        red.press = "app:com.google.android.youtube.tv";
        red.hold = "do:sleep";
        RemoteButtons.Button unknown = new RemoteButtons.Button("s490");
        unknown.hold = "input:com.sony.dtv.tvinput.external/.ExternalTvInputService/HW4";
        buttons.add(red);
        buttons.add(unknown);

        List<RemoteButtons.Button> read = RemoteButtons.parse(RemoteButtons.format(buttons));
        assertEquals(2, read.size());
        assertEquals("k183", read.get(0).key);
        assertEquals("app:com.google.android.youtube.tv", read.get(0).press);
        assertEquals("do:sleep", read.get(0).hold);
        assertEquals("s490", read.get(1).key);
        assertEquals("", read.get(1).press);
        assertEquals("input:com.sony.dtv.tvinput.external/.ExternalTvInputService/HW4", read.get(1).hold);
    }

    @Test
    public void oneThatDoesNothingIsNotKept() {
        List<RemoteButtons.Button> buttons = new ArrayList<>();
        buttons.add(new RemoteButtons.Button("k183"));
        assertEquals("", RemoteButtons.format(buttons));
        assertTrue(RemoteButtons.parse("k183\t\t").isEmpty());
    }

    @Test
    public void whatIsNotAButtonIsLeftOut() {
        assertTrue(RemoteButtons.parse(null).isEmpty());
        assertTrue(RemoteButtons.parse("").isEmpty());
        // No key, a key that isn't one, too few parts, and what a button can't be set to (a restored backup's).
        String saved = "\tapp:a.b\t\n"
                + "x12\tapp:a.b\t\n"
                + "k12\tapp:a.b\n"
                + "k13\tshell:reboot\t\n"
                + "k14\tdo:format\t\n"
                + "k15\tapp:\t\n"
                + "k16\tdo:mute\t";
        List<RemoteButtons.Button> read = RemoteButtons.parse(saved);
        assertEquals(1, read.size());
        assertEquals("k16", read.get(0).key);
    }

    @Test
    public void theLastOfAKeyTwiceStays() {
        List<RemoteButtons.Button> read = RemoteButtons.parse("k16\tdo:mute\t\nk16\tdo:sleep\t");
        assertEquals(1, read.size());
        assertEquals("do:sleep", read.get(0).press);
    }

    @Test
    public void everyActionIsOneAButtonCanBeSetTo() {
        for (String action : RemoteButtons.ACTIONS) assertTrue(action, RemoteButtons.target(RemoteButtons.DO + action));
        assertTrue(RemoteButtons.target(""));
        assertFalse(RemoteButtons.target("do:"));
        assertFalse(RemoteButtons.target("app:a.b\tdo:mute"));
    }

    @Test
    public void keyedByAndroidsCodeElseTheRemotesOwn() {
        assertEquals("k183", RemoteButtons.key(KeyEvent.KEYCODE_PROG_RED, 398));
        assertEquals("s490", RemoteButtons.key(KeyEvent.KEYCODE_UNKNOWN, 490));
        assertNull(RemoteButtons.key(KeyEvent.KEYCODE_UNKNOWN, 0));
    }

    @Test
    public void theButtonsTheTvNeedsStayAsTheyAre() {
        for (int code : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_TV_POWER}) {
            assertFalse(String.valueOf(code), RemoteButtons.mappable(code));
        }
        assertTrue(RemoteButtons.mappable(KeyEvent.KEYCODE_PROG_RED));
        assertTrue(RemoteButtons.mappable(KeyEvent.KEYCODE_UNKNOWN));   // one Android has no code for
    }

    @Test
    public void namedAsAndroidNamesTheKey() {
        assertEquals("Prog Red", RemoteButtons.pretty("KEYCODE_PROG_RED"));
        assertEquals("Media Play Pause", RemoteButtons.pretty("KEYCODE_MEDIA_PLAY_PAUSE"));
        assertEquals("Button 3", RemoteButtons.pretty("KEYCODE_BUTTON_3"));
        assertNull(RemoteButtons.pretty("1234"));   // a code Android has no name for
        assertNull(RemoteButtons.pretty("KEYCODE_"));
    }
}
