package com.fongmi.android.tv.setting;

import android.app.Application;

import com.github.catvod.Init;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DanmakuSettingTest {

    @Before
    public void setUp() {
        Init.set(RuntimeEnvironment.getApplication());
    }

    @Test
    public void reEnablingLoadRestoresDisplayAfterManualHide() {
        DanmakuSetting.putLoad(true);
        DanmakuSetting.putShow(false);
        assertTrue(DanmakuSetting.isLoad());
        assertFalse(DanmakuSetting.isShow());

        DanmakuSetting.putLoad(false);
        assertFalse(DanmakuSetting.isLoad());
        assertFalse(DanmakuSetting.isShow());

        DanmakuSetting.putLoad(true);
        assertTrue(DanmakuSetting.isLoad());
        assertTrue(DanmakuSetting.isShow());
    }

    @Test
    public void disablingLoadPreservesDisplayPreference() {
        DanmakuSetting.putShow(true);
        DanmakuSetting.putLoad(false);

        assertFalse(DanmakuSetting.isLoad());
        assertTrue(DanmakuSetting.isShow());
    }
}
