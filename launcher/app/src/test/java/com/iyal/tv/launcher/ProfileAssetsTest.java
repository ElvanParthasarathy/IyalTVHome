package com.iyal.tv.launcher;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Checks the Jai vector avatar stays compact, uniformly scaled, and padded inside its circular frame. */
public class ProfileAssetsTest {
    @Test
    public void jaiAvatarVectorIsCompactAndBalanced() throws Exception {
        Path xmlPath = Paths.get("src/main/res/drawable/avatar_jai.xml");
        String xml = new String(Files.readAllBytes(xmlPath), StandardCharsets.UTF_8);

        assertTrue("Expected compact traced vector paths", xml.contains("<path "));
        assertTrue("Expected white logo fill", xml.contains("#FFFFFFFF"));

        Matcher sx = Pattern.compile("android:scaleX=\"([0-9.]+)\"").matcher(xml);
        Matcher sy = Pattern.compile("android:scaleY=\"([0-9.]+)\"").matcher(xml);
        Matcher px = Pattern.compile("android:pivotX=\"([0-9.]+)\"").matcher(xml);
        Matcher py = Pattern.compile("android:pivotY=\"([0-9.]+)\"").matcher(xml);

        assertTrue("scaleX missing", sx.find());
        assertTrue("scaleY missing", sy.find());
        assertTrue("pivotX missing", px.find());
        assertTrue("pivotY missing", py.find());

        float scaleX = Float.parseFloat(sx.group(1));
        float scaleY = Float.parseFloat(sy.group(1));
        float pivotX = Float.parseFloat(px.group(1));
        float pivotY = Float.parseFloat(py.group(1));

        assertEquals("Aspect ratio must stay 1:1", scaleX, scaleY, 0.0001f);
        assertEquals("Pivot X must be viewport center", 128f, pivotX, 0.0001f);
        assertEquals("Pivot Y must be viewport center", 128f, pivotY, 0.0001f);
        assertTrue("Scale must leave balanced circular padding (<= 0.72)", scaleX <= 0.72f && scaleX >= 0.50f);

        // Furthest traced corner (24.0, 78.722) from (128, 128) is ~115.1; verify scaled radius fits with generous margin.
        double cornerR = Math.hypot(24.0 - 128.0, 78.722 - 128.0) * scaleX;
        assertTrue("Scaled logo corner radius " + cornerR + " should sit well inside 128px circle", cornerR <= 86.0);
        assertEquals(9, ProfileAvatar.JAI_CHARACTER);
    }
}
