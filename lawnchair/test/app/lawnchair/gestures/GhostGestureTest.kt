package app.lawnchair.gestures

import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.gestures.config.ghostGestureOptions
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GhostGestureTest {
    @Test
    fun actionsRoundTripAndStayPrivateToLauncherGestures() {
        assertEquals(4, ghostGestureOptions.size)
        for (option in ghostGestureOptions) {
            val config = option.obj
            val encoded = Json.encodeToString(GestureHandlerConfig.serializer(), config)
            val restored = Json.decodeFromString(GestureHandlerConfig.serializer(), encoded)
            assertEquals(config, restored)
            assertFalse(restored.isExternallyInvokable())
        }
    }
}
