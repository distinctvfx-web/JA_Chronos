package com.routineplanner.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The auto-categoriser is rule-ORDER sensitive: a keyword added to one rule can
 * silently steal titles from another. Every case here is a bug we actually
 * shipped (or nearly did), so this suite is the regression net for keyword edits.
 */
class AutoCategorizeTest {

    private fun generic(title: String): String? =
        AutoCategorize.suggestLabel(title, AutoCategorize.Mode.GENERIC)

    private fun grocery(title: String): String? =
        AutoCategorize.suggestLabel(title, AutoCategorize.Mode.GROCERIES)

    // ── Word-boundary matcher (plural-tolerant, not substring) ──

    @Test
    fun `containsWord matches whole words and plurals, not substrings`() {
        assertEquals(true, AutoCategorize.containsWord(" go to the gym ", "gym"))
        assertEquals(true, AutoCategorize.containsWord(" buy weights ", "weight"))
        // "cardio" must not match inside "cardiologist"
        assertEquals(false, AutoCategorize.containsWord(" see the cardiologist ", "cardio"))
    }

    // ── Regressions: bare keywords that stole unrelated titles ──

    @Test
    fun `set up cameras is not strength`() {
        // "set" used to be a Strength keyword and caught anything "set up ...".
        assertNull(generic("Set up cameras"))
        assertNull(generic("Set the table"))
        assertNull(generic("Set up new phone"))
    }

    @Test
    fun `press release is not strength`() {
        assertNull(generic("Press release"))
    }

    @Test
    fun `unambiguous strength phrases still work`() {
        assertEquals("Strength", generic("Bench press"))
        assertEquals("Strength", generic("Shoulder press"))
        assertEquals("Strength", generic("Do 3 sets of squats"))
        assertEquals("Strength", generic("Gym"))
        assertEquals("Strength", generic("Leg day"))
        assertEquals("Strength", generic("Deadlift"))
    }

    @Test
    fun `laundry cycle beats cardio cycle`() {
        // Chores rule is ordered BEFORE Cardio so "cycle washing" isn't a bike ride.
        assertEquals("Chores", generic("Cycle washing"))
        assertEquals("Chores", generic("Washing cycle"))
        assertEquals("Chores", generic("Put the washing machine on"))
        // …but an actual cycle is still Cardio.
        assertEquals("Cardio", generic("Cycle to work"))
        assertEquals("Cardio", generic("Cycling"))
    }

    @Test
    fun `spin class is cardio but spin cycle is chores`() {
        assertEquals("Cardio", generic("Spin class"))
        assertEquals("Chores", generic("Spin cycle"))
    }

    @Test
    fun `personal care lands in Personal`() {
        assertEquals("Personal", generic("Coffee"))
        assertEquals("Personal", generic("Shower"))
        assertEquals("Personal", generic("Trim beard"))
        assertEquals("Personal", generic("Brush teeth"))
    }

    @Test
    fun `coffee with someone is Social, not Personal`() {
        // Multi-word Social rule must be checked before the bare "coffee" keyword.
        assertEquals("Social", generic("Coffee with Sam"))
    }

    @Test
    fun `NZ stores are Errands, not Finance`() {
        // "Pak n Save" contains "save" — the Finance rule used to win.
        assertEquals("Errands", generic("Pak n save"))
        assertEquals("Errands", generic("New World"))
        assertEquals("Errands", generic("Bunnings"))
    }

    // ── Groceries mode ──

    @Test
    fun `grocery staples map to their aisle`() {
        assertEquals("Fresh Produce", grocery("Bananas"))
        assertEquals("Chiller", grocery("Milk"))
        assertEquals("Bakery", grocery("Tip top bread"))
    }

    @Test
    fun `grocery override rules beat the broad rules`() {
        // "Frozen peas" must be Frozen, not Fresh Produce.
        assertEquals("Frozen", grocery("Frozen peas"))
        // Powders are pantry items, not Fresh Produce.
        assertEquals("Dried & Oils", grocery("Garlic powder"))
    }

    @Test
    fun `grocery ranks are ordered by aisle`() {
        // Rank drives the in-list section order; Produce should precede Frozen.
        val produce = AutoCategorize.groceryRank("Fresh Produce")
        val frozen = AutoCategorize.groceryRank("Frozen")
        assertEquals(true, produce < frozen)
    }

    @Test
    fun `unknown labels rank last`() {
        // groceryRank is the aisle INDEX; anything unrecognised sorts to the end.
        assertEquals(999, AutoCategorize.groceryRank("Not an aisle"))
        listOf("Fresh Produce", "Frozen", "Bakery", "Chiller").forEach {
            assertEquals(true, AutoCategorize.groceryRank(it) < 999)
        }
    }

    @Test
    fun `NONE mode never categorises`() {
        assertNull(AutoCategorize.suggestLabel("Gym", AutoCategorize.Mode.NONE))
    }
}
