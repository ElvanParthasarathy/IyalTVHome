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

/** Checks the Jai vector avatar matches the owner reference PNG optical alignment and fits inside its circular frame. */
public class ProfileAssetsTest {
    @Test
    public void jaiAvatarVectorMatchesReferenceAlignment() throws Exception {
        Path xmlPath = Paths.get("src/main/res/drawable/avatar_jai.xml");
        String xml = new String(Files.readAllBytes(xmlPath), StandardCharsets.UTF_8);

        assertTrue("Expected compact traced vector paths", xml.contains("<path "));
        assertTrue("Expected white logo fill", xml.contains("#FFFFFFFF"));

        Matcher sx = Pattern.compile("android:scaleX=\"([0-9.]+)\"").matcher(xml);
        Matcher sy = Pattern.compile("android:scaleY=\"([0-9.]+)\"").matcher(xml);
        Matcher px = Pattern.compile("android:pivotX=\"([0-9.]+)\"").matcher(xml);
        Matcher py = Pattern.compile("android:pivotY=\"([0-9.]+)\"").matcher(xml);
        Matcher tx = Pattern.compile("android:translateX=\"(-?[0-9.]+)\"").matcher(xml);
        Matcher ty = Pattern.compile("android:translateY=\"(-?[0-9.]+)\"").matcher(xml);

        assertTrue("scaleX missing", sx.find());
        assertTrue("scaleY missing", sy.find());
        assertTrue("pivotX missing", px.find());
        assertTrue("pivotY missing", py.find());
        assertTrue("translateX missing", tx.find());
        assertTrue("translateY missing", ty.find());

        float scaleX = Float.parseFloat(sx.group(1));
        float scaleY = Float.parseFloat(sy.group(1));
        float pivotX = Float.parseFloat(px.group(1));
        float pivotY = Float.parseFloat(py.group(1));
        float transX = Float.parseFloat(tx.group(1));
        float transY = Float.parseFloat(ty.group(1));

        assertEquals("Aspect ratio must stay 1:1", scaleX, scaleY, 0.0001f);
        assertEquals("Pivot X must be viewport center", 128f, pivotX, 0.0001f);
        assertEquals("Pivot Y must be viewport center", 128f, pivotY, 0.0001f);
        assertEquals("Scale must match JV2.1(ABL).png", 0.763f, scaleX, 0.001f);
        assertEquals("Optical X offset must match JV2.1(ABL).png", -0.54f, transX, 0.05f);
        assertEquals("Optical Y offset must match JV2.1(ABL).png", 8.03f, transY, 0.05f);

        // Verify furthest transformed corner (232, 177.278) fits cleanly inside the 128px circle radius.
        double cx = pivotX + (232.0 - pivotX) * scaleX + transX;
        double cy = pivotY + (177.278 - pivotY) * scaleY + transY;
        double cornerR = Math.hypot(cx - 128.0, cy - 128.0);
        assertTrue("Scaled logo corner radius " + cornerR + " should sit well inside 128px circle", cornerR <= 94.0);
        assertEquals(9, ProfileAvatar.JAI_CHARACTER);
    }
}
