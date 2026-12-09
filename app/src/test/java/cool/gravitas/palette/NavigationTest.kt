package cool.gravitas.palette

import cool.gravitas.navigation.NavigationHistory
import org.junit.Assert.*
import org.junit.Test

class NavigationTest {
    @Test fun editorAndDetailRestoreDestinationsWithoutActions() {
        val library = Destination("library")
        val editor = Destination("editor", "draft-1")
        val detail = Destination("detail", "sticker-1")
        val history = NavigationHistory(library)
        history.visit(editor); history.visit(detail)
        assertEquals(editor, history.back()); assertEquals(library, history.back())
        assertEquals(editor, history.forward()); assertEquals(detail, history.forward())
        assertNull(history.forward())
    }
    @Test fun newDestinationClearsForwardAndResetClearsPrivateHistory() {
        val history = NavigationHistory(Destination("library"))
        history.visit(Destination("editor", "discarded")); history.back()
        history.visit(Destination("setup")); assertNull(history.forward())
        history.reset(Destination("library")); assertFalse(history.canBack); assertFalse(history.canForward)
    }
    @Test fun historyIsBoundedAndDoesNotRecordRepeatedDestination() {
        val history = NavigationHistory(0, 3)
        for (i in 1..10) history.visit(i)
        history.visit(10)
        assertEquals(9, history.back()); assertEquals(8, history.back()); assertEquals(7, history.back()); assertNull(history.back())
    }
}
