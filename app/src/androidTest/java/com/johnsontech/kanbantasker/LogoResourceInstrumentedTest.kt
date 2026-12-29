package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import com.johnsontech.kanbantasker.core.notifications.R as NotificationsR

class LogoResourceInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun splashLogoRendersInsideThePlatformMaskWithoutClipping() {
        val drawable = requireNotNull(context.getDrawable(R.drawable.ic_splash_logo))
        assertTrue(drawable is InsetDrawable)

        val platformPreview = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        drawable.bounds = Rect(-40, -40, 200, 200)
        drawable.draw(Canvas(platformPreview))

        val bounds = visibleBounds(platformPreview)
        assertTrue(bounds.left >= 10)
        assertTrue(bounds.top >= 10)
        assertTrue(bounds.right <= platformPreview.width - 10)
        assertTrue(bounds.bottom <= platformPreview.height - 10)
        assertTrue(maxVisibleRadius(platformPreview) <= 69f)
    }

    @Test
    fun adaptiveLauncherKeepsTheCompleteLogoInsideTheUniversalSafeCircle() {
        listOf(R.drawable.ic_launcher_foreground, R.drawable.ic_launcher_monochrome).forEach { resource ->
            val bitmap = render(resource, 432)
            val bounds = visibleBounds(bitmap)
            assertTrue("Brand must remain inside the 66dp safe circle", maxVisibleRadius(bitmap) <= 132f)
            assertTrue("Do not double-inset the artwork", bounds.height() >= 200)
            assertTrue("Preserve all three brand columns", bounds.width() >= 188)
        }
    }

    @Test
    fun notificationMarkUsesTheAvailableAreaAndKeepsNegativeSpace() {
        val bitmap = render(NotificationsR.drawable.ic_stat_kanban_tasker, 240)
        val bounds = visibleBounds(bitmap)
        assertTrue(bounds.height() in 200..220)
        assertTrue(bounds.width() in 190..210)
        assertTrue(bounds.left >= 10 && bounds.top >= 10)
        assertTrue(bounds.right <= 230 && bounds.bottom <= 230)
        // The card gap and the managed mark's letter cutout share this transparent point.
        assertTrue(Color.alpha(bitmap.getPixel(67, 135)) == 0)
    }

    private fun render(
        resource: Int,
        size: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        requireNotNull(context.getDrawable(resource)).apply {
            bounds = Rect(0, 0, size, size)
            draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun visibleBounds(bitmap: Bitmap): Rect {
        var left = bitmap.width
        var top = bitmap.height
        var right = -1
        var bottom = -1
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) == 0) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = maxOf(bottom, y)
            }
        }
        return Rect(left, top, right + 1, bottom + 1)
    }

    private fun maxVisibleRadius(bitmap: Bitmap): Float {
        val centerX = (bitmap.width - 1) / 2f
        val centerY = (bitmap.height - 1) / 2f
        var maximum = 0f
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) == 0) continue
                maximum = maxOf(maximum, hypot(x - centerX, y - centerY))
            }
        }
        return maximum
    }
}
