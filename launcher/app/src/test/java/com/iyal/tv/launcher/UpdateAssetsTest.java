package com.iyal.tv.launcher;

import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateAssetsTest {
    @Test public void restrictUpdatesToTheInstalledLauncherVariant() {
        assertTrue(AppUpdateChecker.matchesBuild("iyal-fire-v54s.apk", false));
        assertTrue(AppUpdateChecker.matchesBuild("Iyal-Google-v54s.apk", true));
        assertFalse(AppUpdateChecker.matchesBuild("iyal-fire-v54s.apk", true));
        assertFalse(AppUpdateChecker.matchesBuild("iyal-google-v54s.apk", false));
        assertFalse(AppUpdateChecker.matchesBuild("MunnilTV-v2.9.0.apk", false));
        assertFalse(AppUpdateChecker.matchesBuild("iyal-google-fire.apk", true));
        assertFalse(AppUpdateChecker.matchesBuild("iyal-fire.apk.sha256", false));
    }
}
