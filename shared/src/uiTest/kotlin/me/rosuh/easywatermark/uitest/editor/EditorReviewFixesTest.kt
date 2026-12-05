package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.editor.StageNudgeOrigin
import me.rosuh.easywatermark.ui.editor.tools.content.InspectorTextFieldState

/**
 * UI refresh 5-R, the pure parts: the inspector text field's acknowledgments against a host that
 * conflates (item 3), and where an arrow step starts before the overlay shows the last one (item 7).
 */
class EditorReviewFixesTest {
    private fun InspectorTextFieldState.type(text: String) = edit(TextFieldValue(text))

    @Test
    fun aReplacementWinsOverEditsTheHostNeverShowed() {
        val field = InspectorTextFieldState("A")
        field.type("AB")
        field.type("A")
        // The host conflated both away: it shows "A" all along, so nothing reaches the field.
        field.replace("AB")
        assertEquals("AB", field.field.text)
        field.hostChanged("AB")
        assertEquals("AB", field.field.text)
        // Any later change from elsewhere replaces the field again.
        field.hostChanged("From the stage")
        assertEquals("From the stage", field.field.text)
    }

    @Test
    fun anEchoSentBeforeTheReplacement_isNotNews() {
        val field = InspectorTextFieldState("A")
        field.type("AB")
        field.replace("")
        field.hostChanged("AB")
        assertEquals("", field.field.text, "the late echo of AB does not bring it back")
        field.hostChanged("")
        assertEquals("", field.field.text)
        field.hostChanged("Template")
        assertEquals("Template", field.field.text, "after the replacement showed, a change from elsewhere replaces")
    }

    @Test
    fun keysTypedAfterTheReplacement_areKept() {
        val field = InspectorTextFieldState("A")
        field.replace("T")
        field.type("T1")
        field.type("T12")
        // The host conflated the replacement away and shows the first key.
        field.hostChanged("T1")
        assertEquals("T12", field.field.text)
        field.hostChanged("T12")
        field.hostChanged("X")
        assertEquals("X", field.field.text)
    }

    @Test
    fun aReplacementTheHostAlreadyShows_waitsForNothing() {
        val field = InspectorTextFieldState("A")
        field.type("AB")
        field.replace("A")
        assertEquals("A", field.field.text)
        field.hostChanged("Q")
        assertEquals("Q", field.field.text)
    }

    @Test
    fun nudgesBuildOnTheirCommitsUntilTheOverlayShowsThem() {
        val origin = StageNudgeOrigin()
        val a = Offset(.40f, .40f)
        val b = Offset(.41f, .40f)
        val c = Offset(.42f, .40f)
        assertEquals(a, origin.start("p", a))
        origin.committed(a, b)
        assertEquals(b, origin.start("p", a), "the overlay still shows a: build on b")
        origin.committed(a, c)
        // The overlay shows b on its way to c: still c.
        assertEquals(c, origin.start("p", b))
        assertEquals(c, origin.start("p", c))
    }

    @Test
    fun aMoveFromElsewhereOrAnotherPhoto_startsAfresh() {
        val origin = StageNudgeOrigin()
        val a = Offset(.40f, .40f)
        origin.committed(origin.start("p", a), Offset(.41f, .40f))
        val dragged = Offset(.7f, .2f)
        assertEquals(dragged, origin.start("p", dragged), "a drag moved it")
        origin.committed(dragged, Offset(.71f, .2f))
        assertEquals(a, origin.start("q", a), "another photo")
    }
}
