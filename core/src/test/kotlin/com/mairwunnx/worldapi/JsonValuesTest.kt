package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.expansion.v2.Place
import com.mairwunnx.worldapi.extensions.JsonValues
import kotlinx.serialization.json.JsonNull
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals

@JvmRecord data class Camp(val name: String, val place: Place)

/** Not a record: WorldAPI only has its `toString()`. */
data class Note(val text: String, val places: List<Place>)

class JsonValuesTest {
    private val place = Place("world", 1.0, 64.0, 2.0)

    @Test
    fun `places show for those who see coordinates`() {
        assertEquals("""{"world":"world","x":1.0,"y":64.0,"z":2.0}""", JsonValues.of(place).toString())
        assertEquals("""{"name":"cave","place":{"world":"world","x":1.0,"y":64.0,"z":2.0}}""", JsonValues.of(Camp("cave", place)).toString())
        assertEquals("\"cave\"", JsonValues.of(Optional.of("cave")).toString())
    }

    @Test
    fun `places are gone at every level for visitors`() {
        assertEquals(JsonNull, JsonValues.of(place, places = false))
        assertEquals("""{"name":"cave"}""", JsonValues.of(Camp("cave", place), places = false).toString())
        assertEquals(JsonNull, JsonValues.of(Optional.of(place), places = false))
        assertEquals("""{"at":null}""", JsonValues.of(mapOf("at" to Optional.of(place)), places = false).toString())
        assertEquals("[]", JsonValues.of(listOf(place), places = false).toString())
        assertEquals("{}", JsonValues.of(mapOf(place to "home"), places = false).toString())
        assertEquals(JsonNull, JsonValues.of(Note("camp", listOf(place)), places = false))
        assertEquals("[[null]]", JsonValues.of(listOf(listOf(Optional.of(place))), places = false).toString())
    }

    @Test
    fun `plain objects without places still read as text, and an empty optional as null`() {
        assertEquals("\"Note(text=camp, places=[])\"", JsonValues.of(Note("camp", emptyList()), places = false).toString())
        assertEquals(JsonNull, JsonValues.of(Optional.empty<String>()))
    }
}
