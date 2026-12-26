package com.iyal.tv.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BannerShapeTest {
    @Test
    public void artworkDetectionPreservesEvenOneDifferentPixel() {
        assertTrue(AppAdapter.uniformRow(new int[]{0xFF246890, 0xFF246890}));
        assertFalse(AppAdapter.uniformRow(new int[]{0xFF246890, 0xFF246890, 0xFF246891}));
        assertFalse(AppAdapter.uniformRow(new int[]{0xFF246890, 0x00246890}));
    }

    @Test
    public void mxTvAliasesArePackageSpecific() {
        assertTrue(AppAdapter.isMxTv("com.amazon.minitv.android.app"));
        assertTrue(AppAdapter.isMxTv("com.mxtech.videoplayer.television"));
        assertFalse(AppAdapter.isMxTv("com.mxtech.videoplayer.ad"));
        assertFalse(AppAdapter.isMxTv(null));
    }

    @Test
    public void wideBannersAreKept() {
        assertTrue(AppAdapter.isBannerShaped(320, 180));
        assertTrue(AppAdapter.isBannerShaped(1920, 1080));
    }

    @Test
    public void squareAndTallPicturesAreNotBanners() {
        assertFalse(AppAdapter.isBannerShaped(64, 64));
        assertFalse(AppAdapter.isBannerShaped(256, 256));
        assertFalse(AppAdapter.isBannerShaped(100, 160));
    }

    @Test
    public void drawablesWithoutAnIntrinsicSizeStillFillTheTile() {
        assertTrue(AppAdapter.isBannerShaped(-1, -1));
        assertTrue(AppAdapter.isBannerShaped(0, 0));
    }
}
