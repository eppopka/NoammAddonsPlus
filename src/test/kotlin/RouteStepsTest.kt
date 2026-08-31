import com.github.noamm9.features.impl.eppopkaextras.waypoints.RouteSteps
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Route titles in real packs mix a step number with a note, and a block used
 * twice lists every step it serves. These pin down what counts as a step.
 */
class RouteStepsTest {
    @Test
    fun `plain number`() {
        assertEquals(listOf(1), RouteSteps.parse("1"))
    }

    @Test
    fun `number followed by a note`() {
        assertEquals(listOf(1), RouteSteps.parse("1 item"))
        assertEquals(listOf(3), RouteSteps.parse("3 go down"))
    }

    @Test
    fun `a waypoint used on several steps`() {
        assertEquals(listOf(2, 4), RouteSteps.parse("2 / 4"))
        assertEquals(listOf(2, 4), RouteSteps.parse("2/4"))
        assertEquals(listOf(1, 5, 9), RouteSteps.parse("1, 5, 9 lever"))
    }

    @Test
    fun `numbers inside the note are not steps`() {
        // Otherwise "1 item x2" would quietly join step 2 as well.
        assertEquals(listOf(1), RouteSteps.parse("1 item x2"))
        assertEquals(listOf(2, 4), RouteSteps.parse("2/4 hit 3 times"))
    }

    @Test
    fun `titles without a leading number take no part`() {
        assertEquals(emptyList(), RouteSteps.parse("lever"))
        assertEquals(emptyList(), RouteSteps.parse("go left then 2"))
        assertEquals(emptyList(), RouteSteps.parse(null))
        assertEquals(emptyList(), RouteSteps.parse("   "))
    }

    @Test
    fun `duplicates collapse and order is normalised`() {
        assertEquals(listOf(3, 7), RouteSteps.parse("7 / 3 / 7"))
    }
}
