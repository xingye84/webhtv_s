package com.fongmi.android.tv;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class UpdaterInstallFileTest {

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    @Test
    public void preparesNewApkPathAndRemovesPreviousDownload() throws Exception {
        File directory = new File(files.getRoot(), "updates");
        File unrelated = files.newFile("pushed-url-123.apk");
        File first = Updater.prepareDownloadFile(directory);
        Files.write(first.toPath(), new byte[]{1, 2, 3});

        File second = Updater.prepareDownloadFile(directory);

        assertFalse(first.exists());
        assertNotEquals(first, second);
        assertEquals(directory, second.getParentFile());
        assertTrue(second.getName().endsWith(".apk"));
        assertTrue(unrelated.exists());
        assertArrayEquals(new byte[0], Files.readAllBytes(second.toPath()));
    }
}
