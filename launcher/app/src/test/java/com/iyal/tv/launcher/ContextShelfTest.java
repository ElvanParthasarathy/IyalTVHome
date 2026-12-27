package com.iyal.tv.launcher;

import org.junit.Test;
import static org.junit.Assert.*;

public class ContextShelfTest {
    private HomeContextRow.Shelf shelf(String owner, String title) {
        HomeContextRow.Shelf shelf = new HomeContextRow.Shelf();
        shelf.owner = owner;
        shelf.action(1, title, () -> {});
        return shelf;
    }

    @Test public void returningFromAppInfoKeepsTheExistingCards() {
        HomeContextRow.Shelf before = shelf("netflix", "App info");
        HomeContextRow.Shelf after = shelf("netflix", "App info");
        before.heading = "Opened just now";
        after.heading = "Opened one minute ago";
        assertTrue(after.hasSameCards(before));
    }

    @Test public void identicalActionPositionsInDifferentTabsDoNotReuseCards() {
        assertFalse(shelf("wifi", "Settings").hasSameCards(shelf("audio", "Settings")));
    }

    @Test public void changedActionsRebuildTheRow() {
        assertFalse(shelf("inputs", "HDMI 2").hasSameCards(shelf("inputs", "HDMI 1")));
        HomeContextRow.Shelf changed = shelf("netflix", "App info");
        changed.action(2, "Resume playback", () -> {});
        assertFalse(changed.hasSameCards(shelf("netflix", "App info")));
    }
}
