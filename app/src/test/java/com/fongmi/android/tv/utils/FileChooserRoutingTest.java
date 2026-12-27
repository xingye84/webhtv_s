package com.fongmi.android.tv.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.activity.result.ActivityResultRegistry;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.app.ActivityOptionsCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.ui.activity.FileActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class FileChooserRoutingTest {

    @Test
    public void siteImportChoosesPickerForFlavorWhenDocumentActivityIsAvailable() {
        App app = new App();
        ReflectionHelpers.setField(app, "mBase", RuntimeEnvironment.getApplication());
        PackageManager packageManager = app.getPackageManager();
        Intent documentIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        ResolveInfo documentActivity = new ResolveInfo();
        documentActivity.activityInfo = new ActivityInfo();
        documentActivity.activityInfo.packageName = "com.android.documentsui";
        documentActivity.activityInfo.name = "com.android.documentsui.PickerActivity";
        ShadowPackageManager shadowPackageManager = Shadow.extract(packageManager);
        shadowPackageManager.addResolveInfoForIntent(documentIntent, documentActivity);
        assertFalse(packageManager.queryIntentActivities(documentIntent, PackageManager.MATCH_DEFAULT_ONLY).isEmpty());

        Intent[] launched = new Intent[1];
        ActivityResultRegistry registry = new ActivityResultRegistry() {
            @Override
            public <I, O> void onLaunch(int requestCode, ActivityResultContract<I, O> contract, I input,
                                        ActivityOptionsCompat options) {
                launched[0] = contract.createIntent(app, input);
            }
        };
        FileChooser.from(registry.register("site-import", new ActivityResultContracts.StartActivityForResult(), result -> {}))
                .showDocument("*/*", new String[]{"*/*"}, true);

        if ("leanback".equals(BuildConfig.FLAVOR_mode)) {
            assertEquals(new ComponentName(app, FileActivity.class), launched[0].getComponent());
        } else {
            assertEquals(Intent.ACTION_CHOOSER, launched[0].getAction());
            Intent selected = launched[0].getParcelableExtra(Intent.EXTRA_INTENT);
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, selected.getAction());
            assertTrue(selected.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        }
    }
}
