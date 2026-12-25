package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;

import com.fongmi.android.tv.ui.custom.ProgressLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class VideoPlaybackBackFocusTest {

    private ActivityController<Activity> controller;
    private ProgressLayout page;
    private FrameLayout video;
    private View outside;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        page = new ProgressLayout(activity, null);
        video = new FrameLayout(activity);
        video.setFocusableInTouchMode(true);
        page.addView(video, new RelativeLayout.LayoutParams(200, 100));
        outside = new View(activity);
        outside.setFocusableInTouchMode(true);
        RelativeLayout.LayoutParams outsideParams = new RelativeLayout.LayoutParams(100, 50);
        outsideParams.topMargin = 120;
        page.addView(outside, outsideParams);
        activity.setContentView(page);
        assertTrue(outside.requestFocus());
        assertTrue(video.isShown());
    }

    @After
    public void tearDown() {
        controller.pause().stop().destroy();
    }

    @Test
    public void firstBackReturnsFocusAndSecondBackCanExit() {
        assertTrue(restoreFocus(outside));
        assertTrue(video.hasFocus());
        assertFalse(restoreFocus(video));
    }

    @Test
    public void focusAlreadyInsidePlayerCanExit() {
        View playerControl = new View(video.getContext());
        playerControl.setFocusableInTouchMode(true);
        video.addView(playerControl, new FrameLayout.LayoutParams(50, 50));
        assertTrue(playerControl.requestFocus());
        assertFalse(restoreFocus(playerControl));
    }

    @Test
    public void loadingEmptyAndErrorPagesCanExit() {
        for (ProgressLayout.State state : ProgressLayout.State.values()) {
            if (state == ProgressLayout.State.CONTENT) continue;
            ReflectionHelpers.setField(page, "mState", state);
            assertFalse(state.name(), restoreFocus(outside));
            assertTrue(outside.hasFocus());
        }
    }

    @Test
    public void missingFocusOrUnavailablePlayerCanExit() {
        assertFalse(restoreFocus(null));
        video.setFocusable(false);
        assertFalse(restoreFocus(outside));
        video.setFocusableInTouchMode(true);
        video.setVisibility(View.GONE);
        assertFalse(restoreFocus(outside));
        assertTrue(outside.hasFocus());
    }

    private boolean restoreFocus(View currentFocus) {
        return VideoActivity.restorePlaybackFocusOnBack(page, video, currentFocus);
    }
}
