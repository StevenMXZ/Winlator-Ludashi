package com.winlator.cmod;

import android.content.Context;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = ShortcutRenameCloneTest.GpuShadow.class)
public class ShortcutRenameCloneTest {
    @Implements(value = GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static String getRenderer(String driver, Context context) { return "Test GPU"; }
    }

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private Container makeContainer(int id) throws Exception {
        Container container = new Container(id);
        container.setRootDir(temporary.newFolder("container-" + id));
        assertTrue(container.getDesktopDir().isDirectory() || container.getDesktopDir().mkdirs());
        return container;
    }

    private File writeDesktop(Container container, String baseName, String execLine, String extraData) {
        File file = new File(container.getDesktopDir(), baseName + ".desktop");
        StringBuilder sb = new StringBuilder();
        sb.append("[Desktop Entry]\n");
        sb.append("Name=").append(baseName).append('\n');
        sb.append("Exec=").append(execLine).append('\n');
        sb.append("Type=Application\n");
        if (extraData != null && !extraData.isEmpty()) {
            sb.append("\n[Extra Data]\n").append(extraData);
        }
        assertTrue(FileUtils.writeString(file, sb.toString()));
        return file;
    }

    @Test public void renameUpdatesCompanionLinkAndExecWithSpacesAndBrackets() throws Exception {
        Container container = makeContainer(1);
        File lnk = new File(container.getDesktopDir(), "[re8].lnk");
        assertTrue(FileUtils.writeString(lnk, "fake-lnk"));
        File desktop = writeDesktop(
                container,
                "[re8]",
                "env WINEPREFIX=\"/prefix\" wine C:\\\\\\\\users\\\\\\\\xuser\\\\\\\\Desktop\\\\\\\\[re8].lnk",
                "box64Preset=PERFORMANCE\n"
        );

        Shortcut shortcut = new Shortcut(container, desktop);
        assertEquals("C:\\users\\xuser\\Desktop\\[re8].lnk", shortcut.path);

        File renamed = shortcut.renameTo("[resident evil 8]");
        assertNotNull(renamed);
        assertEquals("[resident evil 8].desktop", renamed.getName());
        assertFalse(desktop.exists());
        assertFalse(lnk.exists());
        assertTrue(new File(container.getDesktopDir(), "[resident evil 8].lnk").isFile());

        Shortcut reloaded = new Shortcut(container, renamed);
        assertEquals("[resident evil 8]", reloaded.name);
        assertEquals("C:\\users\\xuser\\Desktop\\[resident evil 8].lnk", reloaded.path);
        assertEquals("PERFORMANCE", reloaded.getExtra("box64Preset"));
        assertTrue(FileUtils.readString(renamed).contains("Name=[resident evil 8]\n"));

        // Renaming a second time must match escaped spaces and rewrite back cleanly.
        File renamedBack = reloaded.renameTo("re8");
        assertNotNull(renamedBack);
        assertTrue(new File(container.getDesktopDir(), "re8.lnk").isFile());
        Shortcut back = new Shortcut(container, renamedBack);
        assertEquals("re8", back.name);
        assertEquals("C:\\users\\xuser\\Desktop\\re8.lnk", back.path);
    }

    @Test public void renamePreservesQuotedLinkAndDirectExeShortcuts() throws Exception {
        Container container = makeContainer(1);
        File lnk = new File(container.getDesktopDir(), "re8.lnk");
        assertTrue(FileUtils.writeString(lnk, "fake-lnk"));
        File quoted = writeDesktop(
                container,
                "re8",
                "env WINEPREFIX=\"/prefix\" wine \"C:\\\\users\\\\xuser\\\\Desktop\\\\re8.lnk\"",
                ""
        );

        File renamed = new Shortcut(container, quoted).renameTo("resident evil 8");
        assertNotNull(renamed);
        String content = FileUtils.readString(renamed);
        assertTrue(content.contains("resident evil 8.lnk\""));
        assertFalse(content.contains("resident\\ evil"));

        File exeDesktop = writeDesktop(
                container,
                "DirectGame",
                "env WINEPREFIX=\"/prefix\" wine \"/sdcard/Games/re8.exe\"",
                ""
        );
        File exeRenamed = new Shortcut(container, exeDesktop).renameTo("Direct Game Renamed");
        assertNotNull(exeRenamed);
        Shortcut exeReloaded = new Shortcut(container, exeRenamed);
        assertEquals("Direct Game Renamed", exeReloaded.name);
        assertEquals("\"/sdcard/Games/re8.exe\"", exeReloaded.path);
    }

    @Test public void renameRefusesCollisionAndUpdatesStoreManagedDisplayName() throws Exception {
        Container container = makeContainer(1);
        File a = writeDesktop(container, "GameA", "wine a.exe", "");
        File b = writeDesktop(container, "GameB", "wine b.exe", "");
        assertNull(new Shortcut(container, a).renameTo("GameB"));
        assertTrue(a.isFile());
        assertTrue(b.isFile());

        File gog = writeDesktop(container, "GOG-42", "wine gog.exe", "gogGameId=42\n");
        File storeRenamed = new Shortcut(container, gog).renameTo("Custom Title");
        assertEquals(gog, storeRenamed);
        assertTrue(gog.isFile());
        assertEquals("Custom Title", new Shortcut(container, gog).name);
    }

    @Test public void cloneToSameContainerAllocatesUniqueNameCopiesLinkDropsUuidAndKeepsIcon() throws Exception {
        Container container = makeContainer(1);
        File lnk = new File(container.getDesktopDir(), "re8.lnk");
        assertTrue(FileUtils.writeString(lnk, "lnk-payload"));
        File iconsDir = container.getIconsDir(64);
        assertTrue(iconsDir.isDirectory() || iconsDir.mkdirs());
        File icon = new File(iconsDir, "re8.png");
        assertTrue(FileUtils.writeString(icon, "icon-bytes"));
        File desktop = writeDesktop(
                container,
                "re8",
                "env WINEPREFIX=\"/prefix\" wine C:\\\\\\\\users\\\\\\\\xuser\\\\\\\\Desktop\\\\\\\\re8.lnk",
                "uuid=1111-2222\nbox64Preset=STABILITY\n"
        );
        // Add Icon= entry so Shortcut binds iconFile.
        String text = FileUtils.readString(desktop).replace("Type=Application\n", "Type=Application\nIcon=re8\n");
        assertTrue(FileUtils.writeString(desktop, text));

        Shortcut original = new Shortcut(container, desktop);
        assertEquals(icon, original.iconFile);
        assertTrue(original.cloneToContainer(container));
        assertTrue(original.cloneToContainer(container));

        File copy1 = new File(container.getDesktopDir(), "re8 (1).desktop");
        File copy2 = new File(container.getDesktopDir(), "re8 (2).desktop");
        File lnk1 = new File(container.getDesktopDir(), "re8 (1).lnk");
        File lnk2 = new File(container.getDesktopDir(), "re8 (2).lnk");
        assertTrue(desktop.isFile());
        assertTrue(copy1.isFile());
        assertTrue(copy2.isFile());
        assertTrue(lnk1.isFile());
        assertTrue(lnk2.isFile());
        assertEquals("lnk-payload", FileUtils.readString(lnk1));
        // Same-container clone must not copy the icon file over itself and truncate it.
        assertEquals("icon-bytes", FileUtils.readString(icon));

        Shortcut cloned1 = new Shortcut(container, copy1);
        assertEquals("re8 (1)", cloned1.name);
        assertEquals("C:\\users\\xuser\\Desktop\\re8 (1).lnk", cloned1.path);
        assertEquals("STABILITY", cloned1.getExtra("box64Preset"));
        assertEquals("", cloned1.getExtra("uuid"));
        assertTrue(FileUtils.readString(copy1).contains("container_id:1\n"));
        assertEquals("1111-2222", new Shortcut(container, desktop).getExtra("uuid"));
    }

    @Test public void cloneToOtherContainerKeepsNameFirstThenDeduplicates() throws Exception {
        Container c1 = makeContainer(1);
        Container c2 = makeContainer(2);
        File lnk = new File(c1.getDesktopDir(), "re8.lnk");
        assertTrue(FileUtils.writeString(lnk, "lnk-payload"));
        File desktop = writeDesktop(
                c1,
                "re8",
                "env WINEPREFIX=\"/prefix\" wine C:\\\\\\\\users\\\\\\\\xuser\\\\\\\\Desktop\\\\\\\\re8.lnk",
                "uuid=aaa\n"
        );

        Shortcut original = new Shortcut(c1, desktop);
        assertTrue(original.cloneToContainer(c2));
        File first = new File(c2.getDesktopDir(), "re8.desktop");
        File firstLnk = new File(c2.getDesktopDir(), "re8.lnk");
        assertTrue(first.isFile());
        assertTrue(firstLnk.isFile());
        assertTrue(FileUtils.readString(first).contains("container_id:2\n"));
        assertEquals("C:\\users\\xuser\\Desktop\\re8.lnk", new Shortcut(c2, first).path);

        assertTrue(original.cloneToContainer(c2));
        File second = new File(c2.getDesktopDir(), "re8 (1).desktop");
        assertTrue(second.isFile());
        assertEquals("C:\\users\\xuser\\Desktop\\re8 (1).lnk", new Shortcut(c2, second).path);
    }
}
