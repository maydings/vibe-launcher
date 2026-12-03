package com.maydings.vibelauncher;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.junit.Assert.*;

/** The open apps as read from the TV's list of open tasks (RunningApps). */
public class RunningAppsTest {

    @Test
    public void theAppsWithAnOpenTaskButThisOne() {
        String stacks = "Stack id=0 bounds=[0,0][1920,1080] displayId=0 userId=0\n"
                + " configuration={1.0 ?mcc?mnc [en_US] ldltr sw540dp}\n"
                + "  taskId=5476: com.maydings.vibelauncher/com.maydings.vibelauncher.MainActivity bounds=[0,0][1920,1080]"
                + " userId=0 visible=true topActivity=ComponentInfo{com.maydings.vibelauncher/com.maydings.vibelauncher.MainActivity}\n"
                + "\n"
                + "Stack id=4 bounds=[0,0][1920,1080] displayId=0 userId=0\n"
                + "  taskId=5466: com.netflix.ninja/com.netflix.ninja.MainActivity bounds=[0,0][1920,1080] userId=0"
                + " visible=false topActivity=ComponentInfo{com.netflix.ninja/com.netflix.ninja.MainActivity}\n"
                + "RootTask id=3 bounds=[0,0][1920,1080] displayId=0 userId=0\n"
                + "  taskId=5465: com.android.vending/com.google.android.finsky.tvmainactivity.TvMainActivity visible=false\n";
        assertEquals(new HashSet<>(Arrays.asList("com.netflix.ninja", "com.android.vending")),
                RunningApps.parse(stacks, "com.maydings.vibelauncher"));
    }

    @Test
    public void noneWhereNothingIsListed() {
        assertTrue(RunningApps.parse(null, "a.b").isEmpty());
        assertTrue(RunningApps.parse("", "a.b").isEmpty());
        assertTrue(RunningApps.parse("Error: unknown command 'stack'", "a.b").isEmpty());
    }
}
