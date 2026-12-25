package com.bugbd.pdfocr

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.navigation.Navigation
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** The home screen has to open; nothing else in the app can be reached without it. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @Test fun homeScreenOpens() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertEquals(Lifecycle.State.RESUMED, it.state)
            it.recreate()
            assertEquals(Lifecycle.State.RESUMED, it.state)
        }
    }

    /** Tabs, Scan history, Back and a back swipe let go halfway, in many orders. A crash ends the whole run. */
    @Test fun tabsAndScanHistoryWorkInAnyOrder() {
        val tabs = listOf(R.id.homeFragment, R.id.documentsFragment, R.id.toolsFragment, R.id.settingsFragment)
        for (seed in 1..6) {
            val random = Random(seed)
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                var here = 0
                fun at(action: (MainActivity) -> Unit) = screen.onActivity(action)
                repeat(45) {
                    val step = random.nextInt(8)
                    val wait = listOf(0L, 40L, 200L)[random.nextInt(3)]
                    if (screen.state == Lifecycle.State.DESTROYED) throw AssertionError("The app closed by itself")
                    at { activity ->
                        here = Navigation.findNavController(activity, R.id.homeFragmentContainer).currentDestination!!.id
                        Log.i("TabTest", "$seed step $step wait $wait from ${activity.resources.getResourceEntryName(here)}" +
                            " shown ${activity.supportFragmentManager.fragments.flatMap { it.childFragmentManager.fragments }.map { it.javaClass.simpleName }}" +
                            " back ${activity.onBackPressedDispatcher.hasEnabledCallbacks()}")
                    }
                    when {
                        // On Tools mostly the history is opened, elsewhere mostly Tools.
                        here == R.id.toolsFragment && step < 5 -> at(::tapScanHistory)
                        step < 4 -> at { it.findViewById<View>(tabs[step]).performClick() }
                        step == 4 -> at { it.findViewById<View>(R.id.toolsFragment).performClick() }
                        here == R.id.homeFragment -> Unit
                        step == 5 -> at { it.onBackPressedDispatcher.onBackPressed() }
                        else -> swipeBack(letGo = step == 6)
                    }
                    SystemClock.sleep(wait)
                }
                assertEquals(Lifecycle.State.RESUMED, screen.state)
            }
        }
    }

    /** A real finger from the left edge; let go means it returns to the edge, so nothing should happen. */
    private fun swipeBack(letGo: Boolean) {
        val start = SystemClock.uptimeMillis()
        val y = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.heightPixels * 0.55f
        fun touch(action: Int, x: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
            event.recycle()
            SystemClock.sleep(12)
        }
        touch(MotionEvent.ACTION_DOWN, 1f)
        for (x in listOf(30f, 80f, 150f, 230f, 300f)) touch(MotionEvent.ACTION_MOVE, x)
        if (letGo) for (x in listOf(200f, 100f, 30f, 2f)) touch(MotionEvent.ACTION_MOVE, x)
        touch(MotionEvent.ACTION_UP, if (letGo) 2f else 300f)
    }

    @Test fun backSwipeStillGoesBack() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            fun here(): Int? {
                SystemClock.sleep(700)
                var id: Int? = null
                screen.onActivity { id = Navigation.findNavController(it, R.id.homeFragmentContainer).currentDestination?.id }
                return id
            }
            SystemClock.sleep(700)
            screen.onActivity { it.openTab(R.id.toolsFragment) }
            assertEquals(R.id.toolsFragment, here())
            swipeBack(letGo = true)
            assertEquals(R.id.toolsFragment, here())
            swipeBack(letGo = false)
            assertEquals(R.id.homeFragment, here())
        }
    }

    /** The real button: it may do more than open the screen. */
    private fun tapScanHistory(activity: MainActivity) {
        val found = ArrayList<View>()
        activity.findViewById<View>(R.id.groups)
            ?.findViewsWithText(found, activity.getString(R.string.scans_data), View.FIND_VIEWS_WITH_TEXT)
        var view = found.firstOrNull() ?: return
        while (!view.isClickable) view = view.parent as? View ?: return
        view.performClick()
    }

    @Test fun leavingScanHistoryByATabWorks() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            fun tab(id: Int) {
                screen.onActivity { it.findViewById<View>(id).performClick() }
                SystemClock.sleep(500)
            }
            fun here(): Int? {
                var id: Int? = null
                screen.onActivity { id = Navigation.findNavController(it, R.id.homeFragmentContainer).currentDestination?.id }
                return id
            }
            repeat(2) {
                tab(R.id.toolsFragment)
                screen.onActivity(::tapScanHistory)
                SystemClock.sleep(500)
                assertEquals(R.id.scansDataFragment, here())
                tab(R.id.homeFragment)
                assertEquals(R.id.homeFragment, here())
                // Coming back shows the history again; tapping Tools once more leaves it.
                tab(R.id.toolsFragment)
                assertEquals(R.id.scansDataFragment, here())
                screen.onActivity {
                    assertEquals(
                        R.id.toolsFragment,
                        it.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottomNavigation).selectedItemId
                    )
                }
                tab(R.id.toolsFragment)
                assertEquals(R.id.toolsFragment, here())
            }
        }
    }
}
