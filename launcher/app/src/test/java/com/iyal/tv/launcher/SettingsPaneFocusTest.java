package com.iyal.tv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SettingsPaneFocusTest {
    @Test
    public void nineTileSettingsGridConnectsAllDirectionsAndWraps() {
        int n = 9;
        int cols = HomeTheme.GRID_COLS;
        for (int i = 0; i < n; i++) {
            int[] nb = HomeSettingsPane.gridNeighbors(i, n, cols);
            assertTrue("up in bounds for " + i, nb[0] == -1 || (nb[0] >= 0 && nb[0] < n));
            assertTrue("down in bounds for " + i, nb[1] >= 0 && nb[1] < n);
            assertTrue("left in bounds for " + i, nb[2] >= 0 && nb[2] < n);
            assertTrue("right in bounds for " + i, nb[3] >= 0 && nb[3] < n);
        }
        // Top row returns to dock on UP; linear wrap between 0 and 8.
        assertArrayEquals(new int[]{-1, 5, 8, 1}, HomeSettingsPane.gridNeighbors(0, n, cols));
        assertArrayEquals(new int[]{-1, 8, 3, 5}, HomeSettingsPane.gridNeighbors(4, n, cols));
        // Second row moves straight back up to top row and stops at bottom.
        assertArrayEquals(new int[]{0, 5, 4, 6}, HomeSettingsPane.gridNeighbors(5, n, cols));
        assertArrayEquals(new int[]{3, 8, 7, 0}, HomeSettingsPane.gridNeighbors(8, n, cols));
    }

    @Test
    public void singleAndFullRowGridsStayInBounds() {
        assertArrayEquals(new int[]{-1, 0, 0, 0}, HomeSettingsPane.gridNeighbors(0, 1, 5));
        assertArrayEquals(new int[]{-1, 4, 3, 0}, HomeSettingsPane.gridNeighbors(4, 5, 5));
        assertArrayEquals(new int[]{-1, 9, 3, 5}, HomeSettingsPane.gridNeighbors(4, 10, 5));
    }

    @Test
    public void avatarSampleSizeUsesPowerOfTwoDownsampling() {
        assertEquals(8, Profiles.avatarSampleSize(1024, 1024, 128));
        assertEquals(8, Profiles.avatarSampleSize(2048, 2048, 208));
        assertEquals(1, Profiles.avatarSampleSize(150, 150, 208));
        assertEquals(1, Profiles.avatarSampleSize(0, 0, 208));
        assertEquals(1, Profiles.avatarSampleSize(-10, 500, 100));
        assertEquals(2, Profiles.avatarSampleSize(1200, 600, 208));
    }

    @Test
    public void specialSettingsFiltersOutStubActivities() {
        assertTrue(SpecialSettings.isUsableActivityName(
                "com.android.tv.settings.device.apps.specialaccess.SystemAlertActivity"));
        assertTrue(SpecialSettings.isUsableActivityName(
                "com.technicolor.tv.settings.device.sdrtohdr.SdrToHdrActivity"));
        assertEquals(false, SpecialSettings.isUsableActivityName(null));
        assertEquals(false, SpecialSettings.isUsableActivityName(""));
        assertEquals(false, SpecialSettings.isUsableActivityName("com.android.tv.settings.EmptyStubActivity"));
        assertEquals(false, SpecialSettings.isUsableActivityName("com.amazon.stub.CTSDummyActivity"));
        assertEquals(false, SpecialSettings.isUsableActivityName("com.google.android.tv.frameworkpackagestubs.Stubs$SettingsStub"));
    }
}
