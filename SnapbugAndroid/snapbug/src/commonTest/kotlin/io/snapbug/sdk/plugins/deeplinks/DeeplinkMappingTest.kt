package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Characterization tests for the deeplinks -> remote JSON mapping (protocol shape
 * consumed by SnapbugDesktop). Verifies nested wrapping, parameter mapping and the
 * encodeDefaults=false behaviour for nullable label/description.
 */
class DeeplinkMappingTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun toDeeplinksJsonWrapsListUnderDeeplinksKey() {
        val out = toDeeplinksJson(
            listOf(
                DeeplinkModel(
                    link = "app://home",
                    label = "Home",
                    description = "Opens home",
                    parameters = listOf(
                        DeeplinkModel.Parameter(paramName = "id", autoComplete = listOf("1", "2")),
                    ),
                ),
            ),
        )

        val obj = json.parseToJsonElement(out) as JsonObject
        val deeplinks = obj["deeplinks"]!!.jsonArray
        assertEquals(1, deeplinks.size)
        val dl = deeplinks.single() as JsonObject
        assertEquals("app://home", dl["link"]!!.jsonPrimitive.content)
        assertEquals("Home", dl["label"]!!.jsonPrimitive.content)
        assertEquals("Opens home", dl["description"]!!.jsonPrimitive.content)

        val params = dl["parameters"]!!.jsonArray
        val param = params.single() as JsonObject
        assertEquals("id", param["paramName"]!!.jsonPrimitive.content)
        assertEquals(listOf("1", "2"), param["autoComplete"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun nullLabelAndDescriptionAreOmitted() {
        val out = toDeeplinksJson(
            listOf(
                DeeplinkModel(link = "app://x", parameters = emptyList()),
            ),
        )
        val dl = (json.parseToJsonElement(out) as JsonObject)["deeplinks"]!!.jsonArray.single() as JsonObject
        // label/description default to null and SnapbugEncoder has encodeDefaults=false
        assertFalse(dl.containsKey("label"))
        assertFalse(dl.containsKey("description"))
        assertEquals("app://x", dl["link"]!!.jsonPrimitive.content)
        assertTrue(dl["parameters"]!!.jsonArray.isEmpty())
    }

    @Test
    fun emptyDeeplinkListProducesEmptyArray() {
        val obj = json.parseToJsonElement(toDeeplinksJson(emptyList())) as JsonObject
        assertTrue(obj["deeplinks"]!!.jsonArray.isEmpty())
    }
}
