package com.zeitlinfamily.openclawlauncher.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFilterScrollTest {
    @Test fun onlyHorizontalRemainderStopsAtTheFilterStrip() = runBlocking {
        val source = NestedScrollSource.UserInput
        for (x in listOf(-42f, 0f, 42f)) {
            val drag = Offset(x, 9f)
            val fling = Velocity(x, 90f)
            assertEquals(Offset.Zero, HomeFilterScroll.onPreScroll(drag, source))
            assertEquals(Velocity.Zero, HomeFilterScroll.onPreFling(fling))
            assertEquals(Offset(x, 0f), HomeFilterScroll.onPostScroll(Offset.Zero, drag, source))
            assertEquals(Velocity(x, 0f), HomeFilterScroll.onPostFling(Velocity.Zero, fling))
        }
    }
}
