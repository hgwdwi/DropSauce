package org.koitharu.kotatsu.lnreader

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.lnreader.js.JsException

@RunWith(AndroidJUnit4::class)
class LnRuntimePayloadInstrumentedTest {
    @Test fun validEmptyListAndValidItemsRemainSupported() {
        assertTrue(LnRuntimePayload.rows(JSONArray(), "searchNovels").isEmpty())
        val row = JSONObject().put("path", "/novel/1")
        assertEquals(listOf(row), LnRuntimePayload.rows(JSONArray().put(row), "searchNovels"))
        assertEquals("<p>Fixture</p>", LnRuntimePayload.chapter("<p>Fixture</p>"))
    }

    @Test fun malformedPayloadsAreNotEmptySuccesses() {
        val wrong = listOf(null, JSONObject(), JSONArray().put("bad"),
            JSONArray().put(JSONObject().put("path", "")),
            JSONArray().put(JSONObject().put("path", 123)))
        wrong.forEach { value ->
            assertTrue(runCatching { LnRuntimePayload.rows(value, "parsePage") }.exceptionOrNull() is JsException)
        }
        assertTrue(runCatching { LnRuntimePayload.details(null, "parseNovel") }.exceptionOrNull() is JsException)
        assertTrue(runCatching { LnRuntimePayload.chapter("  ") }.exceptionOrNull() is JsException)
    }
}
