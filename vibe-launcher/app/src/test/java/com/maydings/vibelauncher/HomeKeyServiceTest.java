package com.maydings.vibelauncher;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.*;

/** The stock launcher's screens as the Remote service finds them (HomeKeyService). */
public class HomeKeyServiceTest {

    @Test
    public void theScreenShownAtStartOnlyWhenItIsAStockLaunchers() {
        Set<String> stock = Collections.singleton("com.tianci.movieplatform");
        assertEquals("com.tianci.movieplatform/com.coocaa.homepage.vast.HomePageActivity",
                HomeKeyService.bootHome("com.tianci.movieplatform", "com.coocaa.homepage.vast.HomePageActivity", stock));
        assertNull(HomeKeyService.bootHome("com.other.app", "com.other.app.Main", stock));
        assertNull(HomeKeyService.bootHome("", "", stock));
        assertNull(HomeKeyService.bootHome(null, null, stock));
        assertNull(HomeKeyService.bootHome("com.tianci.movieplatform", "", stock));
    }
}
