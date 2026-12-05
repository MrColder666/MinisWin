package com.openminis.app

import android.app.Activity

/**
 * Stand-in for the Android launcher activity.
 *
 * Upstream reaches it by name from two places that only need a `Class` to point an
 * `Intent` at (`com.openminis.app.MainActivity::class.java`): the OAuth redirect
 * return and the network hub's "bring the app back to the front" intent. On Windows
 * there is one window and no launcher, so the class carries no behaviour — but it
 * has to exist, with a no-argument constructor, for those call sites to compile.
 */
class MainActivity : Activity()
