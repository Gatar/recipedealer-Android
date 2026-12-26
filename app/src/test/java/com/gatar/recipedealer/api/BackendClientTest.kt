package com.gatar.recipedealer.api

import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.ui.isMissingRoute
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Every backend call against a mock server: request shape and parsing of every response shape. */
class BackendClientTest {
    private lateinit var server: MockWebServer
    private val cid = "5408aea6-4419-484e-9194-fc7455bd4b00"
    private val rid = "7d1c2f0e-0b7a-4a51-9a6e-1c2d3e4f5a6b"
    private val lockId = "0c9f1e7a-3b2d-4c5e-8f9a-112233445566"

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() = server.shutdown()

    private fun client(token: String? = "secret") = BackendClient(server.url("/api").toString(), token)

    private fun respond(code: Int, body: String = "", vararg headers: Pair<String, String>) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body).apply { headers.forEach { addHeader(it.first, it.second) } })

    private fun RecordedRequest.assertCall(method: String, path: String) {
        assertEquals(method, this.method)
        assertEquals(path, this.path)
        assertEquals("Bearer secret", getHeader("Authorization"))
    }

    private val recipeJson = """{"title":"Gofry belgijskie","language":"pl","times":{"totalMinutes":30},
        "ingredientGroups":[{"items":["mąka","mleko"]}],"stepGroups":[{"name":"Ciasto","items":["Wymieszaj."]}],
        "notes":[],"images":["https://x/g.jpg"],"author":"Ania"}"""

    // --- household data export ---

    @Test fun exportHouseholdStreamsTheZipIntoTheFile() = runTest {
        val zip = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 1, 2, 3)
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/zip")
            .setBody(okio.Buffer().write(zip)))
        val out = java.io.ByteArrayOutputStream()
        assertTrue(client().exportHousehold(out) is ApiResult.Ok)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/household/export")
            assertTrue(getHeader("Accept")!!.contains("application/zip"))
        }
        assertTrue(zip.contentEquals(out.toByteArray()))
    }

    @Test fun exportHouseholdErrors() = runTest {
        respond(429, """{"error":"export_limit_reached","details":["…"],"nextExportAt":"2027-01-13T10:00:00Z"}""")
        val limited = client().exportHousehold(java.io.ByteArrayOutputStream())
        assertTrue(limited is ApiResult.Failed && limited.error == ApiErrors.EXPORT_LIMIT_REACHED)
        assertEquals("2027-01-13T10:00:00Z", limited.nextExportAt())

        respond(409, """{"error":"export_running","details":["…"]}""")
        val running = client().exportHousehold(java.io.ByteArrayOutputStream())
        assertTrue(running is ApiResult.Failed && running.error == ApiErrors.EXPORT_RUNNING)
        assertNull(running.nextExportAt())

        respond(404, "")
        val old = client().exportHousehold(java.io.ByteArrayOutputStream())
        assertTrue(old is ApiResult.Failed && old.code == 404 && old.error != ApiErrors.NOT_FOUND)
    }

    // --- photos ---

    @Test fun uploadPhotoSendsTheImagePartAndReturnsTheRef() = runTest {
        val sha = "ab".repeat(32)
        respond(201, """{"blob":"$sha","ref":"blob:$sha","width":1600,"height":1200,"sizeBytes":245678}""")
        val p = client().uploadPhoto(byteArrayOf(1, 2, 3)).valueOrNull()!!
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/blobs")
            assertTrue(getHeader("Content-Type")!!.startsWith("multipart/form-data"))
            val body = this.body.readUtf8()
            assertTrue(body.contains("name=\"image\"; filename=\"photo.jpg\""))
            assertTrue(body.contains("Content-Type: image/jpeg"))
        }
        assertEquals("blob:$sha", p.ref)
        assertEquals(1600, p.width)
    }

    @Test fun uploadPhotoAgainstAnOldBackendIsAMissingRoute() = runTest {
        respond(404, """{"error":"no_route"}""")
        val r = client().uploadPhoto(byteArrayOf(1))
        assertTrue(r is ApiResult.Failed && r.code == 404 && r.error != ApiErrors.NOT_FOUND)
    }

    @Test fun sendCrashReportPostsTheJsonWithOrWithoutAToken() = runTest {
        respond(202)
        assertTrue(client().sendCrashReport("""{"kind":"crash"}""") is ApiResult.Ok)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/diagnostics/crash-reports")
            assertEquals("""{"kind":"crash"}""", body.readUtf8())
        }
        respond(202)
        assertTrue(client(token = null).sendCrashReport("{}") is ApiResult.Ok)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun sendCrashReportErrors() = runTest {
        respond(429, """{"error":"too_many_requests","details":["too many"]}""")
        val limited = client().sendCrashReport("{}")
        assertTrue(limited is ApiResult.Failed && limited.code == 429)
        respond(413, """{"error":"crash_report_too_large","details":[]}""")
        assertTrue((client().sendCrashReport("{}") as ApiResult.Failed).error == "crash_report_too_large")
        respond(404, """{"error":"no_route"}""")
        val old = client().sendCrashReport("{}")
        assertTrue(old is ApiResult.Failed && old.code == 404 && old.error != ApiErrors.NOT_FOUND)
    }

    @Test fun sendFeedbackPostsTextOnlyAndLeavesOutEmptyFields() = runTest {
        respond(201, """{"feedbackId":"f1"}""")
        val r = client().sendFeedback(FeedbackRequest(text = "Brakuje sortowania", source = "text", origin = "menu"))
        assertEquals("f1", r.valueOrNull()!!.feedbackId)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/feedback")
            assertEquals("""{"text":"Brakuje sortowania","source":"text","origin":"menu"}""", body.readUtf8())
        }
        respond(403, """{"error":"feedback_disabled","details":[]}""")
        assertEquals("feedback_disabled", (client().sendFeedback(FeedbackRequest("a", "voice", 3.0)) as ApiResult.Failed).error)
        respond(429, """{"error":"feedback_limit_reached","details":[]}""")
        val limited = client().sendFeedback(FeedbackRequest("a", "text"))
        assertTrue(limited is ApiResult.Failed && limited.code == 429 && limited.error == "feedback_limit_reached")
        respond(404, """{"error":"no_route"}""")
        assertTrue(isMissingRoute(client().sendFeedback(FeedbackRequest("a", "text"))))
    }

    @Test fun transcribeSendsTheAudioPartAndReturnsTheText() = runTest {
        respond(200, """{"text":"Dwie szklanki mąki.","language":null,"audioSeconds":25.8}""")
        val t = client().transcribe(byteArrayOf(1, 2, 3), "audio/mp4").valueOrNull()!!
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/transcriptions")
            val body = this.body.readUtf8()
            assertTrue(body.contains("name=\"audio\"; filename=\"audio.m4a\""))
            assertTrue(body.contains("Content-Type: audio/mp4"))
        }
        assertEquals("Dwie szklanki mąki.", t.text)
        assertEquals(25.8, t.audioSeconds!!, 0.001)
    }

    @Test fun transcribeFailures() = runTest {
        respond(404, """{"error":"no_route"}""")
        val missing = client().transcribe(byteArrayOf(1), "audio/mp4")
        assertTrue(missing is ApiResult.Failed && missing.code == 404 && missing.error != ApiErrors.NOT_FOUND)
        respond(429, """{"error":"llm_budget_exceeded","details":["the household's monthly AI budget is used up"]}""")
        val budget = client().transcribe(byteArrayOf(1), "audio/mp4")
        assertTrue(budget is ApiResult.Failed && budget.error == "llm_budget_exceeded")
        respond(503, """{"error":"transcription_unavailable"}""")
        assertTrue(client().transcribe(byteArrayOf(1), "audio/mp4") is ApiResult.Retry)
    }

    // --- captures ---

    @Test fun captureViewNeedsDecisionFull() = runTest {
        respond(200, """{"captureId":"$cid","status":"needs_decision","reason":"TARGET_GONE","message":"Wybierz ponownie",
            "recipes":[],"candidates":[{"index":0,"title":"Gofry belgijskie","ingredientCount":10,"stepCount":7,
            "needsReview":true,"urls":["https://kwestiasmaku.com/przepis/gofry-belgijskie"],"resolution":"UPDATE",
            "targetRecipeId":"$rid"}],"receivedAt":"2026-10-22T19:21:04.795133Z","capturedAt":"2026-10-22T19:20:00Z",
            "sourceType":"WEB","sourceUrl":"https://kwestiasmaku.com/przepis/gofry-belgijskie","title":"Gofry belgijskie",
            "futureField":1}""")
        val v = client().capture(cid).valueOrNull()!!
        server.takeRequest().apply { assertCall("GET", "/api/v1/captures/$cid"); assertEquals("application/json", getHeader("Accept")) }
        assertEquals(CaptureStates.NEEDS_DECISION, v.status)
        assertEquals("TARGET_GONE", v.reason)
        assertEquals(ExtractedCandidate(0, "Gofry belgijskie", 10, 7, true,
            listOf("https://kwestiasmaku.com/przepis/gofry-belgijskie"), "UPDATE", rid), v.candidates.single())
        assertEquals("WEB", v.sourceType)
        assertEquals("2026-10-22T19:21:04.795133Z", v.receivedAt)
    }

    @Test fun captureViewMinimalAndDone() = runTest {
        respond(200, """{"captureId":"$cid","status":"accepted"}""")
        respond(200, """{"captureId":"$cid","status":"done","recipes":[{"recipeId":"$rid","title":"Gofry"}],"message":"1 przepis"}""")
        client().capture(cid).valueOrNull()!!.let {
            assertEquals(CaptureView(cid, "accepted"), it)
            assertTrue(it.candidates.isEmpty())
        }
        client().capture(cid).valueOrNull()!!.let {
            assertEquals(listOf(RecipeRef(rid, "Gofry")), it.recipes)
            assertEquals("1 przepis", it.message)
            assertNull(it.reason)
        }
    }

    @Test fun captureCandidateWithOptionalFieldsOmitted() = runTest {
        respond(200, """{"captureId":"$cid","status":"needs_decision","candidates":[{"index":2}]}""")
        assertEquals(ExtractedCandidate(2), client().capture(cid).valueOrNull()!!.candidates.single())
    }

    @Test fun captureNotFound() = runTest {
        respond(404, """{"error":"not_found"}""")
        assertEquals(ApiResult.Failed(404, ApiErrors.NOT_FOUND), client().capture(cid))
    }

    @Test fun inbox() = runTest {
        respond(200, """[{"captureId":"a","status":"needs_decision"},{"captureId":"b","status":"needs_attention",
            "reason":"PROCESSING_FAILED","message":"Nie udało się"}]""")
        respond(200, "[]")
        respond(400, """{"error":"invalid_request","details":["unknown status: foo"]}""")
        val list = client().captures().valueOrNull()!!
        assertEquals(listOf("a", "b"), list.map { it.captureId })
        assertEquals("PROCESSING_FAILED", list[1].reason)
        server.takeRequest().assertCall("GET", "/api/v1/captures?status=needs_decision%2Cneeds_attention")
        assertEquals(emptyList<CaptureView>(), client().captures(listOf("done")).valueOrNull())
        assertEquals("/api/v1/captures?status=done", server.takeRequest().path)
        assertEquals(ApiResult.Failed(400, ApiErrors.INVALID_REQUEST, listOf("unknown status: foo")),
            client().captures(listOf("foo")))
    }

    @Test fun resolveNew() = runTest {
        respond(200, """{"captureId":"$cid","status":"done","recipes":[{"recipeId":"$rid","title":"Gofry"}]}""")
        val r = client().resolve(cid, 0, Resolution.new())
        assertEquals(CaptureStates.DONE, r.valueOrNull()!!.status)
        server.takeRequest().apply {
            assertCall("PUT", "/api/v1/captures/$cid/extracted/0/resolution")
            assertTrue(getHeader("Content-Type")!!.startsWith("application/json"))
            assertEquals("""{"action":"NEW"}""", body.readUtf8())
        }
    }

    @Test fun resolveUpdateAndIdempotentRepeat() = runTest {
        val done = """{"captureId":"$cid","status":"done","recipes":[{"recipeId":"$rid","title":"Gofry"}]}"""
        respond(200, done); respond(200, done)
        repeat(2) { assertEquals(listOf(RecipeRef(rid, "Gofry")), client().resolve(cid, 1, Resolution.update(rid)).valueOrNull()!!.recipes) }
        repeat(2) {
            server.takeRequest().apply {
                assertCall("PUT", "/api/v1/captures/$cid/extracted/1/resolution")
                assertEquals("""{"action":"UPDATE","recipeId":"$rid"}""", body.readUtf8())
            }
        }
    }

    @Test fun resolveErrors() = runTest {
        respond(409, """{"error":"recipe_gone","details":["recipe $rid was deleted"]}""")
        respond(409, """{"error":"already_resolved","details":["candidate 0 was applied as NEW"]}""")
        respond(400, """{"error":"invalid_request","details":["UPDATE needs recipeId"]}""")
        respond(404, """{"error":"not_found"}""")
        assertEquals(ApiResult.Failed(409, ApiErrors.RECIPE_GONE, listOf("recipe $rid was deleted")), client().resolve(cid, 0, Resolution.update(rid)))
        assertEquals(ApiErrors.ALREADY_RESOLVED, (client().resolve(cid, 0, Resolution.update(rid)) as ApiResult.Failed).error)
        assertEquals(ApiErrors.INVALID_REQUEST, (client().resolve(cid, 0, Resolution(Resolution.UPDATE)) as ApiResult.Failed).error)
        assertEquals(ApiResult.Failed(404, ApiErrors.NOT_FOUND), client().resolve(cid, 9, Resolution.new()))
    }

    @Test fun forceLlmExtraction() = runTest {
        respond(202, """{"captureId":"$cid","status":"processing"}""")
        val r = client().forceLlmExtraction(cid) as ApiResult.Ok
        assertEquals(202, r.code)
        assertEquals(CaptureStates.PROCESSING, r.value.status)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/captures/$cid/llm-extraction")
            assertEquals(0L, bodySize)
        }
    }

    @Test fun forceLlmExtractionErrors() = runTest {
        respond(409, """{"error":"extraction_in_progress","details":["capture is being processed"]}""")
        respond(409, """{"error":"no_llm_input"}""")
        respond(503, """{"error":"llm_unavailable","details":["no Claude API key"]}""")
        respond(503, "")
        respond(404, "")
        assertEquals(ApiErrors.EXTRACTION_IN_PROGRESS, (client().forceLlmExtraction(cid) as ApiResult.Failed).error)
        assertEquals(ApiResult.Failed(409, ApiErrors.NO_LLM_INPUT), client().forceLlmExtraction(cid))
        // no API key on the server: an answer for the user, not a reason to retry
        assertEquals(ApiResult.Failed(503, ApiErrors.LLM_UNAVAILABLE, listOf("no Claude API key")), client().forceLlmExtraction(cid))
        assertEquals(ApiResult.Retry("HTTP 503"), client().forceLlmExtraction(cid))
        assertEquals(ApiResult.Failed(404, null), client().forceLlmExtraction(cid))
    }

    @Test fun extractionStats() = runTest {
        respond(200, """{"recipeId":"$rid",
            "totals":{"runs":3,"llmRuns":2,"inputTokens":2100,"cacheCreationInputTokens":0,"cacheReadInputTokens":1000,
                      "outputTokens":350,"costUsd":0.007135},
            "models":[{"model":"claude-haiku-5-5","runs":1,"inputTokens":100,"cacheCreationInputTokens":0,
                       "cacheReadInputTokens":0,"outputTokens":50,"costUsd":0.000035}],
            "runs":[{"runId":"r1","captureId":"$cid","startedAt":"2026-10-28T10:00:00Z","finishedAt":"2026-10-28T10:00:00Z",
                     "extractor":"passthrough","extractorVersion":"1","step":"heuristic","purpose":"pipeline","model":null,
                     "status":"rejected","applied":false,"validationErrors":["no_steps"],"errorType":null,"stopReason":null,
                     "inputTokens":0,"cacheCreationInputTokens":0,"cacheReadInputTokens":0,"outputTokens":0,
                     "latencyMs":null,"costUsd":0},
                    {"runId":"r2","step":"haiku","purpose":"forced","model":"claude-haiku-5-5","status":"succeeded",
                     "applied":true,"stopReason":"end_turn","inputTokens":100,"outputTokens":50,"latencyMs":2100,
                     "costUsd":null,"futureField":1}]}""")
        respond(404, """{"error":"not_found"}""")
        val s = client().extractionStats(rid).valueOrNull()!!
        server.takeRequest().assertCall("GET", "/api/v1/recipes/$rid/extraction-stats")
        assertEquals(StatsTotals(3, 2, 2100, 0, 1000, 350, 0.007135), s.totals)
        assertEquals("claude-haiku-5-5", s.models.single().model)
        assertEquals(listOf("r1", "r2"), s.runs.map { it.runId })
        s.runs[0].let {
            assertEquals(listOf("no_steps"), it.validationErrors)
            assertNull(it.model)
            assertNull(it.latencyMs)
        }
        s.runs[1].let {
            assertTrue(it.applied)
            assertEquals(2100L, it.latencyMs)
            assertNull(it.costUsd)
            assertNull(it.captureId)
        }
        assertEquals(ApiResult.Failed(404, ApiErrors.NOT_FOUND), client().extractionStats(rid))
    }

    @Test fun extractedRecipe() = runTest {
        respond(200, """{"index":0,"schemaVersion":1,"needsReview":true,
            "recipe":{"title":"Bigos","ingredientGroups":[{"items":["kapusta"]}],"x-unknown":1},
            "provenance":{"title":"llm"}}""")
        respond(404, """{"error":"not_found","details":["extracted recipe 3 of capture x not found"]}""")
        respond(404, "")
        val r = (client().extracted(cid, 0) as ApiResult.Ok).value
        assertEquals(true, r.needsReview)
        assertEquals("Bigos", RecipeJson.decode(r.recipe).title)
        assertEquals(mapOf("title" to "llm"), r.provenance)
        server.takeRequest().assertCall("GET", "/api/v1/captures/$cid/extracted/0")
        assertEquals(ApiErrors.NOT_FOUND, (client().extracted(cid, 3) as ApiResult.Failed).error)
        // an older server: no such route
        assertEquals(ApiResult.Failed(404, null), client().extracted(cid, 0))
    }

    @Test fun deleteCapture() = runTest {
        respond(204)
        respond(409, """{"error":"capture_applied","details":["delete the recipe instead"]}""")
        assertEquals(ApiResult.Ok(Unit, 204), client().deleteCapture(cid))
        server.takeRequest().assertCall("DELETE", "/api/v1/captures/$cid")
        assertEquals(ApiResult.Failed(409, ApiErrors.CAPTURE_APPLIED, listOf("delete the recipe instead")), client().deleteCapture(cid))
    }

    // --- recipes ---

    @Test fun candidates() = runTest {
        respond(200, """[{"recipeId":"$rid","title":"Gofry belgijskie","score":1.0,"matchReason":"URL",
            "sourceSummary":"kwestiasmaku.com","thumbnailBlob":"abc","updatedAt":"2026-10-22T19:21:04Z"},
            {"recipeId":"r2","title":"Gofry","score":0.52,"matchReason":"TITLE"}]""")
        respond(200, "[]")
        val list = client().recipeCandidates("Gofry belgijskie", "https://kwestiasmaku.com/przepis/gofry-belgijskie").valueOrNull()!!
        assertEquals(RecipeMatch(rid, "Gofry belgijskie", 1.0, "URL", "kwestiasmaku.com", "abc", "2026-10-22T19:21:04Z"), list[0])
        assertEquals(RecipeMatch("r2", "Gofry", 0.52, "TITLE"), list[1])
        server.takeRequest().apply {
            assertEquals("GET", method)
            assertEquals("/api/v1/recipes/candidates", requestUrl!!.encodedPath)
            assertEquals("Gofry belgijskie", requestUrl!!.queryParameter("title"))
            assertEquals("https://kwestiasmaku.com/przepis/gofry-belgijskie", requestUrl!!.queryParameter("url"))
        }
        client().recipeCandidates(null, " ")
        assertEquals("/api/v1/recipes/candidates", server.takeRequest().path)
    }

    @Test fun syncPageWithLiveRecipeAndTombstones() = runTest {
        respond(200, """{"items":[
            {"recipeId":"$rid","updatedAt":"2026-10-22T19:21:04.795133Z","deleted":false,"headRevisionId":"h1",
             "needsReview":true,"recipe":$recipeJson,"sourceSummary":"kwestiasmaku.com","thumbnailBlob":"abc"},
            {"recipeId":"r2","updatedAt":"2026-10-22T19:22:00Z","deleted":true},
            {"recipeId":"r3","updatedAt":"2026-10-22T19:23:00Z","deleted":false,"mergedInto":"$rid"}],
            "nextCursor":"MTc5","hasMore":true}""")
        val page = client().sync().valueOrNull()!!
        assertEquals("/api/v1/recipes", server.takeRequest().path)
        assertEquals("MTc5", page.nextCursor)
        assertTrue(page.hasMore)
        val (live, deleted, merged) = page.items
        assertFalse(live.removed)
        assertEquals("h1", live.headRevisionId)
        assertTrue(live.needsReview)
        assertEquals("Gofry belgijskie", RecipeJson.decode(live.recipe!!).title)
        assertTrue(deleted.removed)
        assertTrue(merged.removed)
        assertEquals(rid, merged.mergedInto)
    }

    @Test fun syncParamsAndEmptyFeed() = runTest {
        respond(200, """{"items":[],"hasMore":false}""")
        respond(200, """{"items":[],"nextCursor":"MTc5","hasMore":false}""")
        respond(400, """{"error":"invalid_request","details":["malformed cursor"]}""")
        assertNull(client().sync(limit = 500).valueOrNull()!!.nextCursor)
        assertEquals("/api/v1/recipes?limit=500", server.takeRequest().path)
        client().sync(updatedSince = "2026-10-22T19:21:04Z")
        assertEquals("2026-10-22T19:21:04Z", server.takeRequest().requestUrl!!.queryParameter("updatedSince"))
        assertEquals(ApiErrors.INVALID_REQUEST, (client().sync(cursor = "bad") as ApiResult.Failed).error)
        assertEquals("/api/v1/recipes?cursor=bad", server.takeRequest().path)
    }

    @Test fun recipeDetailWithEtagAndConditionalGet() = runTest {
        respond(200, """{"recipeId":"$rid","headRevisionId":"h1","origin":"MACHINE","needsReview":false,"recipe":$recipeJson,
            "sourceSummary":"kwestiasmaku.com","thumbnailBlob":"abc","urls":["https://kwestiasmaku.com/przepis/gofry"],
            "createdAt":"2026-10-20T10:00:00Z","updatedAt":"2026-10-22T19:21:04Z",
            "lock":{"lockedBy":"Ania (Pixel 9)","expiresAt":"2026-10-22T19:30:00Z"}}""", "ETag" to "\"h1\"")
        respond(304)
        val ok = client().recipe(rid) as ApiResult.Ok
        server.takeRequest().apply { assertCall("GET", "/api/v1/recipes/$rid"); assertNull(getHeader("If-None-Match")) }
        assertEquals("\"h1\"", ok.etag)
        assertEquals("h1", ok.value.headRevisionId)
        assertEquals(Origins.MACHINE, ok.value.origin)
        assertEquals(LockInfo("Ania (Pixel 9)", "2026-10-22T19:30:00Z"), ok.value.lock)
        assertEquals(listOf("https://kwestiasmaku.com/przepis/gofry"), ok.value.urls)
        assertEquals(listOf(Group("Ciasto", listOf("Wymieszaj."))), RecipeJson.decode(ok.value.recipe).stepGroups)

        assertEquals(ApiResult.NotModified, client().recipe(rid, etag = "\"h1\""))
        assertEquals("\"h1\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test fun recipeDetailMinimalAndGone() = runTest {
        respond(200, """{"recipeId":"$rid","headRevisionId":"h1","recipe":{}}""")
        respond(410, """{"error":"recipe_merged","details":["merged into r9"]}""")
        respond(410, """{"error":"recipe_deleted"}""")
        client().recipe(rid).valueOrNull()!!.let { assertNull(it.lock); assertNull(it.thumbnailBlob); assertEquals(Recipe(), RecipeJson.decode(it.recipe)) }
        assertEquals(ApiResult.Failed(410, ApiErrors.RECIPE_MERGED, listOf("merged into r9")), client().recipe(rid))
        assertEquals(ApiResult.Failed(410, ApiErrors.RECIPE_DELETED), client().recipe(rid))
    }

    @Test fun revisions() = runTest {
        respond(200, """[{"revisionId":"r-new","parentId":"h1","head":false,"origin":"MACHINE","needsReview":true,
            "runId":"run1","captureId":"$cid","contentHash":"c2","createdAt":"2026-10-22T19:25:00Z","recipe":$recipeJson},
            {"revisionId":"h1","head":true,"origin":"USER","userName":"Ania","createdAt":"2026-10-21T10:00:00Z","recipe":{"title":"G"}}]""")
        val list = client().revisions(rid).valueOrNull()!!
        server.takeRequest().assertCall("GET", "/api/v1/recipes/$rid/revisions")
        assertEquals(listOf("r-new", "h1"), list.map { it.revisionId })
        assertFalse(list[0].head)
        assertEquals(cid, list[0].captureId)
        assertNull(list[0].userName)
        assertTrue(list[1].head)
        assertEquals("Ania", list[1].userName)
        assertNull(list[1].parentId)
        assertEquals("G", RecipeJson.decode(list[1].recipe).title)
    }

    @Test fun search() = runTest {
        respond(200, """[{"recipeId":"$rid","title":"Gołąbki","score":0.83,"sourceSummary":"aniagotuje.pl","thumbnailBlob":"abc",
            "updatedAt":"2026-10-22T19:21:04Z"},{"recipeId":"r2","title":"Gofry"}]""")
        val hits = client().search("golabki").valueOrNull()!!
        server.takeRequest().assertCall("GET", "/api/v1/recipes/search?q=golabki")
        assertEquals(SearchHit(rid, "Gołąbki", 0.83, "aniagotuje.pl", "abc", "2026-10-22T19:21:04Z"), hits[0])
        assertEquals(SearchHit("r2", "Gofry"), hits[1])
    }

    @Test fun blob() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(byteArrayOf(1, 2, 3)))
            .addHeader("Content-Type", "image/jpeg").addHeader("ETag", "\"abc\""))
        respond(404, """{"error":"not_found"}""")
        assertEquals(listOf<Byte>(1, 2, 3), client().blob("abc").valueOrNull()!!.toList())
        server.takeRequest().assertCall("GET", "/api/v1/blobs/abc")
        assertEquals(ApiResult.Failed(404, ApiErrors.NOT_FOUND), client().blob("abc"))
    }

    // --- editing ---

    @Test fun lockAcquireAndLockedShape() = runTest {
        respond(201, """{"lockId":"$lockId","expiresAt":"2026-10-22T19:30:00Z"}""")
        respond(409, """{"error":"locked","lockedBy":"Ania (Pixel 9)","expiresAt":"2026-10-22T19:30:00Z"}""")
        respond(410, """{"error":"recipe_gone"}""")
        val ok = client().lock(rid) as ApiResult.Ok
        assertEquals(201, ok.code)
        assertEquals(EditLock(lockId, "2026-10-22T19:30:00Z"), ok.value)
        server.takeRequest().apply { assertCall("POST", "/api/v1/recipes/$rid/lock"); assertEquals(0L, bodySize) }
        assertEquals(ApiResult.Locked("Ania (Pixel 9)", "2026-10-22T19:30:00Z"), client().lock(rid))
        assertEquals(ApiResult.Failed(410, ApiErrors.RECIPE_GONE), client().lock(rid))
    }

    @Test fun heartbeatAndLostLock() = runTest {
        respond(200, """{"lockId":"$lockId","expiresAt":"2026-10-22T19:35:00Z"}""")
        respond(409, """{"error":"lock_expired"}""")
        assertEquals(EditLock(lockId, "2026-10-22T19:35:00Z"), client().renewLock(rid, lockId).valueOrNull())
        server.takeRequest().assertCall("PUT", "/api/v1/recipes/$rid/lock/$lockId")
        assertEquals(ApiResult.Failed(409, ApiErrors.LOCK_EXPIRED), client().renewLock(rid, lockId))
    }

    @Test fun releaseLock() = runTest {
        respond(204); respond(204)
        repeat(2) { assertEquals(ApiResult.Ok(Unit, 204), client().releaseLock(rid, lockId)) }
        server.takeRequest().assertCall("DELETE", "/api/v1/recipes/$rid/lock/$lockId")
    }

    @Test fun saveRevisionHeadersBodyAndResults() = runTest {
        val view = """{"recipeId":"$rid","headRevisionId":"h2","origin":"USER","recipe":$recipeJson}"""
        respond(201, view, "ETag" to "\"h2\"")
        respond(200, view, "ETag" to "\"h2\"")
        val original = ApiJson.parseToJsonElement(recipeJson).jsonObject
        val edited = RecipeJson.decode(original).copy(title = "Gofry", notes = listOf("Na gorąco"))
        val payload = RecipeJson.merge(original, edited)
        val created = client().saveRevision(rid, lockId, "\"h1\"", payload) as ApiResult.Ok
        assertEquals(201, created.code)
        assertEquals("\"h2\"", created.etag)
        assertEquals(Origins.USER, created.value.origin)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/recipes/$rid/revisions")
            assertEquals(lockId, getHeader("Lock-Id"))
            assertEquals("\"h1\"", getHeader("If-Match"))
            assertTrue(getHeader("Content-Type")!!.startsWith("application/json"))
            val sent = ApiJson.parseToJsonElement(body.readUtf8()).jsonObject
            assertEquals(JsonPrimitive("Gofry"), sent["title"])
            assertEquals(JsonPrimitive("Ania"), sent["author"])   // a key the app does not model survives the edit
            assertEquals("Na gorąco", RecipeJson.decode(sent).notes.single())
        }
        assertEquals(200, (client().saveRevision(rid, lockId, "\"h1\"", payload) as ApiResult.Ok).code)
    }

    @Test fun saveRevisionErrors() = runTest {
        respond(400, """{"error":"invalid_recipe","details":["$.ingredientGroups[0].items: expected array"]}""")
        respond(409, """{"error":"lock_required"}""")
        respond(409, """{"error":"locked","lockedBy":"Tomek (Pixel 8)","expiresAt":"2026-10-22T19:30:00Z"}""")
        respond(412, """{"error":"head_changed","details":["head is h3"]}""")
        respond(428, """{"error":"if_match_required"}""")
        respond(410, """{"error":"recipe_gone"}""")
        val body = RecipeJson.merge(ApiJson.parseToJsonElement("{}").jsonObject, Recipe(title = "X"))
        suspend fun save() = client().saveRevision(rid, lockId, "\"h1\"", body)
        assertEquals(ApiResult.Failed(400, ApiErrors.INVALID_RECIPE, listOf("$.ingredientGroups[0].items: expected array")), save())
        assertEquals(ApiResult.Failed(409, ApiErrors.LOCK_REQUIRED), save())
        assertEquals(ApiResult.Locked("Tomek (Pixel 8)", "2026-10-22T19:30:00Z"), save())
        assertEquals(ApiResult.Failed(412, ApiErrors.HEAD_CHANGED, listOf("head is h3")), save())
        assertEquals(ApiResult.Failed(428, ApiErrors.IF_MATCH_REQUIRED), save())
        assertEquals(ApiResult.Failed(410, ApiErrors.RECIPE_GONE), save())
    }

    @Test fun deleteRecipe() = runTest {
        respond(204); respond(204); respond(412, """{"error":"head_changed"}""")
        assertEquals(ApiResult.Ok(Unit, 204), client().deleteRecipe(rid, lockId, "\"h1\""))
        server.takeRequest().apply {
            assertCall("DELETE", "/api/v1/recipes/$rid")
            assertEquals(lockId, getHeader("Lock-Id"))
            assertEquals("\"h1\"", getHeader("If-Match"))
        }
        assertEquals(ApiResult.Ok(Unit, 204), client().deleteRecipe(rid, lockId))
        assertNull(server.takeRequest().getHeader("If-Match"))
        assertEquals(ApiResult.Failed(412, ApiErrors.HEAD_CHANGED), client().deleteRecipe(rid, lockId))
    }

    // --- logins and sessions ---

    private val me = """{"personId":"p1","personName":"Ania","deviceId":"d1","deviceName":"Pixel 9","deviceModel":"Pixel 9 Pro",
        "owner":true,"ownerConfirmedUntil":"2026-12-10T12:15:00Z","canClaimOwner":false,
        "household":{"householdId":"h1","name":"Dom","createdAt":"…","ownerPersonId":"p1","ownerName":"Ania",
        "ownerLogins":[{"loginId":"l1","kind":"google","role":"primary","email":"ania@gmail.com","verifiedAt":"…"},
                       {"loginId":"l2","kind":"email","role":"backup","email":"ania@wp.pl","verifiedAt":"…"}],
        "ownerTransfer":null,"plan":"free","premiumUntil":null,"premiumPaidBy":null,
        "limits":{"recipes":25,"aiTotal":10,"aiMonthly":null,"aiMissesPerDay":10,"devices":10},
        "usage":{"recipes":12,"aiTotal":4,"aiCarried":1,"aiThisMonth":2,"aiCredits":0,"aiMissesToday":1,"devices":3,
                 "aiByPerson":[{"personId":"p1","name":"Ania","aiThisMonth":2,"aiTotal":4}]}},
        "environmentSwitch":false}"""
    private val session = """{"token":"rd_new","me":$me}"""
    private val ticket = """{"ticket":"rt_1","email":"ania@wp.pl","expiresAt":"…",
        "household":{"householdId":"h1","name":"Dom","ownerPersonId":"p1","persons":[{"personId":"p1","name":"Ania"}],
        "devices":{"limit":10,"count":10,"replaceCandidate":{"deviceId":"d5","deviceName":"Stary","personId":"p1",
        "personName":"Ania","lastUsedAt":"2026-09-01T10:00:00Z"}}},"addressTaken":false}"""

    @Test fun clientConfigWithoutTokenAndAgainstAnOldBackend() = runTest {
        respond(200, """{"socialVideoMedia":false}""")
        assertEquals(ClientConfig(socialVideoMedia = false), client().clientConfig().valueOrNull())
        server.takeRequest().apply {
            assertEquals("GET", method)
            assertEquals("/api/v1/client-config", path)
            assertNull(getHeader("Authorization"))
        }
        respond(200, """{}""")
        assertEquals(ClientConfig(socialVideoMedia = true), client(token = null).clientConfig().valueOrNull())
        respond(404, """{"error":"no_route"}""")
        val old = client().clientConfig()
        assertTrue(old is ApiResult.Failed && old.code == 404 && old.error != ApiErrors.NOT_FOUND)
    }

    @Test fun emailLoginWithoutToken() = runTest {
        respond(202); respond(200, ticket)
        assertEquals(ApiResult.Ok(Unit, 202), client().startEmail(" ania@wp.pl ", CodePurposes.OWNER_CONFIRMATION))
        server.takeRequest().apply {
            assertEquals("POST", method)
            assertEquals("/api/v1/auth/email/start", path)
            assertNull(getHeader("Authorization"))
            assertEquals("""{"email":"ania@wp.pl","purpose":"owner_confirmation"}""", body.readUtf8())
        }
        val t = client().verifyEmail("ania@wp.pl", "123456").valueOrNull()!!
        server.takeRequest().apply {
            assertEquals("/api/v1/auth/email/verify", path)
            assertNull(getHeader("Authorization"))
            assertEquals("""{"email":"ania@wp.pl","code":"123456"}""", body.readUtf8())
        }
        assertEquals("rt_1", t.ticket)
        assertEquals(listOf(PersonRef("p1", "Ania")), t.household!!.persons)
        assertEquals("d5", t.household!!.devices.replaceCandidate!!.deviceId)
        assertFalse(t.addressTaken)
    }

    @Test fun googleNonceAndLogin() = runTest {
        respond(200, """{"nonce":"n1"}"""); respond(200, """{"ticket":"rt_2","household":null,"addressTaken":true}""")
        assertEquals("n1", client().googleNonce().valueOrNull()!!.nonce)
        server.takeRequest().apply { assertEquals("/api/v1/auth/google/nonce", path); assertNull(getHeader("Authorization")) }
        val t = client().googleLogin("id-token").valueOrNull()!!
        assertEquals("""{"idToken":"id-token"}""", server.takeRequest().body.readUtf8())
        assertNull(t.household)
        assertTrue(t.addressTaken)
    }

    @Test fun sessionAndPairingOmitEmptyFields() = runTest {
        respond(201, session); respond(200, """{"household":{"householdId":"h1","name":"Dom","ownerPersonId":"p1",
            "persons":[{"personId":"p1","name":"Ania"},{"personId":"p2","name":"Bartek"}],"devices":{"limit":10,"count":3}},
            "code":"ABCDEFGHJK"}"""); respond(201, session)
        val s = client(token = null).createSession(SessionRequest("rt_1", "Pixel 9", "Pixel 9 Pro", personName = "Ania", language = "pl")).valueOrNull()!!
        server.takeRequest().apply {
            assertEquals("/api/v1/auth/sessions", path)
            assertNull(getHeader("Authorization"))
            assertEquals("""{"ticket":"rt_1","deviceName":"Pixel 9","deviceModel":"Pixel 9 Pro","personName":"Ania","language":"pl"}""", body.readUtf8())
        }
        assertEquals("rd_new", s.token)
        assertEquals("h1", s.me.household.householdId)
        val preview = client(token = null).previewPairing("abcde-fghjk").valueOrNull()!!
        assertEquals("""{"code":"abcde-fghjk"}""", server.takeRequest().body.readUtf8())
        assertEquals(listOf("Ania", "Bartek"), preview.household.persons.map { it.name })
        assertNull(preview.household.devices.replaceCandidate)
        client(token = null).pair(PairRequest("ABCDEFGHJK", "Tablet", personId = "p2", replaceDeviceId = "d5"))
        server.takeRequest().apply {
            assertEquals("/api/v1/auth/pair", path)
            assertEquals("""{"code":"ABCDEFGHJK","deviceName":"Tablet","personId":"p2","replaceDeviceId":"d5"}""", body.readUtf8())
        }
    }

    @Test fun fullHouseholdOffersTheDeviceToReplace() = runTest {
        respond(409, """{"error":"device_limit_reached","details":["x"],"replaceCandidate":{"deviceId":"d5",
            "deviceName":"Stary","personId":"p1","personName":"Ania","lastUsedAt":"2026-09-01T10:00:00Z"}}""")
        val r = client(token = null).pair(PairRequest("ABCDEFGHJK", "Tablet", personName = "Ola"))
        assertEquals(ApiResult.Failed(409, ApiErrors.DEVICE_LIMIT_REACHED, listOf("x")), r)
        assertEquals(ReplaceCandidate("d5", "Stary", "p1", "Ania", "2026-09-01T10:00:00Z"), r.replaceCandidate())
        respond(409, """{"error":"household_limit_reached"}""")
        assertNull(client(token = null).pair(PairRequest("X", "T", personName = "O")).replaceCandidate())
    }

    @Test fun loginErrorsAreAnswersNotDeadTokens() = runTest {
        var rejected = 0
        val c = BackendClient(server.url("/api").toString(), "secret", onUnauthorized = { _, _ -> rejected++ })
        respond(403, """{"error":"invalid_code","details":["x"]}""")
        respond(429, """{"error":"too_many_requests"}""")
        respond(422, """{"error":"email_domain_invalid"}""")
        respond(503, """{"error":"email_login_disabled"}""")
        respond(503, """{"error":"google_disabled"}""")
        respond(403, """{"error":"owner_confirmation_required"}""")
        respond(403, """{"error":"invalid_pairing_code"}""")
        assertEquals(ApiResult.Failed(403, ApiErrors.INVALID_CODE, listOf("x")), c.verifyEmail("a@b.pl", "1"))
        assertEquals(ApiResult.Failed(429, ApiErrors.TOO_MANY_REQUESTS), c.startEmail("a@b.pl"))
        assertEquals(ApiResult.Failed(422, ApiErrors.EMAIL_DOMAIN_INVALID), c.startEmail("a@b.pl"))
        assertEquals(ApiResult.Failed(503, ApiErrors.EMAIL_LOGIN_DISABLED), c.startEmail("a@b.pl"))
        assertEquals(ApiResult.Failed(503, ApiErrors.GOOGLE_DISABLED), c.googleNonce())
        assertEquals(ApiResult.Failed(403, ApiErrors.OWNER_CONFIRMATION_REQUIRED), c.removePerson("p2"))
        assertEquals(ApiResult.Failed(403, ApiErrors.INVALID_PAIRING_CODE), c.previewPairing("x"))
        assertEquals(0, rejected)
    }

    @Test fun revokedDeviceSaysWhy() = runTest {
        val reasons = mutableListOf<String?>()
        val c = BackendClient(server.url("/api").toString(), "secret", onUnauthorized = { r, _ -> reasons += r })
        respond(401, """{"error":"device_revoked","reason":"person_removed","details":["x"]}""")
        respond(401, """{"error":"device_revoked","details":["x"]}""")
        respond(401, """{"error":"unauthorized"}""")
        assertEquals(ApiResult.Unauthorized(401, RevokeReasons.PERSON), c.me())
        assertEquals(ApiResult.Unauthorized(401, RevokeReasons.DEVICE), c.sync())
        assertEquals(ApiResult.Unauthorized(401), c.capture(cid))
        assertEquals(listOf(RevokeReasons.PERSON, RevokeReasons.DEVICE, null), reasons)
    }

    @Test fun pausedDeviceKeepsItsTokenAndKnowsTheRestoreDate() = runTest {
        val seen = mutableListOf<Pair<String?, String?>>()
        val c = BackendClient(server.url("/api").toString(), "secret", onUnauthorized = { r, u -> seen += r to u })
        respond(403, """{"error":"household_deleted","householdName":"Dom","restorableUntil":"2027-01-10T20:00:00Z","details":["x"]}""")
        assertEquals(ApiResult.Unauthorized(403, RevokeReasons.PAUSED, "2027-01-10T20:00:00Z"), c.me())
        assertEquals(listOf(RevokeReasons.PAUSED to "2027-01-10T20:00:00Z"), seen)
    }

    @Test fun ticketOfADeletedHouseholdAndItsRestore() = runTest {
        respond(200, """{"ticket":"t1","email":"a@example.org","household":null,
            "deletedHousehold":{"name":"Dom","restorableUntil":"2027-01-10T20:00:00Z","recipes":3}}""")
        val t = (BackendClient(server.url("/api").toString(), null).googleLogin("id") as ApiResult.Ok).value
        assertEquals(DeletedHousehold("Dom", "2027-01-10T20:00:00Z", 3), t.deletedHousehold)
        assertEquals(null, t.household)
        respond(200, """{"token":null,"me":$me}""")
        val c = BackendClient(server.url("/api").toString(), "secret")
        val r = c.restoreHousehold(HouseholdRestoreRequest("t1", freshStart = true, deviceName = "Pixel"))
        assertEquals(null, (r as ApiResult.Ok).value.token)
        server.takeRequest()
        val req = server.takeRequest()
        assertEquals("/api/v1/auth/household/restore", req.path)
        assertEquals("Bearer secret", req.getHeader("Authorization"))
        assertTrue(req.body.readUtf8().contains("\"freshStart\":true"))
        respond(204, "")
        assertEquals(ApiResult.Ok(Unit, 204), c.disconnectPaused())
        assertEquals("/api/v1/devices/disconnect", server.takeRequest().path)
    }

    @Test fun emailShape() {
        assertTrue(Emails.valid(" ania@example.org "))
        assertTrue(Emails.valid("a.b+c@dom.co.uk"))
        assertFalse(Emails.valid("ania"))
        assertFalse(Emails.valid("ania@example"))
        assertFalse(Emails.valid("a b@example.org"))
        assertFalse(Emails.valid("a@@example.org"))
        assertEquals("dom.co.uk", Emails.domain(" a.b@dom.co.uk "))
    }

    // --- households ---

    @Test fun meWithOwnerPlanAndUsage() = runTest {
        respond(200, me)
        val m = client().me().valueOrNull()!!
        server.takeRequest().assertCall("GET", "/api/v1/me")
        assertTrue(m.owner)
        assertFalse(m.transferToMe)
        val h = m.household
        assertEquals(listOf(LoginRoles.PRIMARY, LoginRoles.BACKUP), h.ownerLogins.map { it.role })
        assertEquals(LoginKinds.GOOGLE, h.ownerLogins[0].kind)
        assertEquals(PlanLimits(recipes = 25, aiTotal = 10, aiMonthly = null, aiMissesPerDay = 10, devices = 10), h.limits)
        assertEquals(1, h.usage!!.aiCarried)
        assertEquals(3, h.usage!!.devices)
        assertEquals(listOf(AiPersonUsage("p1", "Ania", 2, 4)), h.usage!!.aiByPerson)
        respond(200, me.replace("\"ownerTransfer\":null", """"ownerTransfer":{"fromPersonId":"p2","toPersonId":"p1","toName":"Ania","expiresAt":"…"}"""))
        assertTrue(client().me().valueOrNull()!!.transferToMe)
    }

    @Test fun personsAndDevices() = runTest {
        val persons = """[{"personId":"p1","name":"Ania","owner":true,"createdAt":"…",
            "devices":[{"deviceId":"d1","deviceName":"Pixel 9","deviceModel":"Pixel 9 Pro","createdAt":"…","lastUsedAt":"…","current":true}]},
            {"personId":"p2","name":"Bartek","owner":false,"createdAt":"…","devices":[]}]"""
        respond(200, persons); respond(200, persons); respond(200, persons); respond(204); respond(204); respond(200, me); respond(204); respond(204)
        val list = client().persons().valueOrNull()!!
        server.takeRequest().assertCall("GET", "/api/v1/household/persons")
        assertEquals(listOf("Ania", "Bartek"), list.map { it.name })
        assertTrue(list[0].devices.single().current)
        client().renamePerson("p2", "Bartek K.")
        server.takeRequest().apply {
            assertCall("PATCH", "/api/v1/household/persons/p2")
            assertEquals("""{"name":"Bartek K."}""", body.readUtf8())
        }
        client().renameDevice("d1", "Tablet")
        server.takeRequest().apply {
            assertCall("PATCH", "/api/v1/household/devices/d1")
            assertEquals("""{"name":"Tablet"}""", body.readUtf8())
        }
        assertEquals(ApiResult.Ok(Unit, 204), client().removePerson("p2"))
        server.takeRequest().assertCall("DELETE", "/api/v1/household/persons/p2")
        assertEquals(ApiResult.Ok(Unit, 204), client().revokeDevice("d1"))
        server.takeRequest().assertCall("DELETE", "/api/v1/household/devices/d1")
        client().updateDevice(DeviceChange(deviceName = "Kuchnia"))
        server.takeRequest().apply {
            assertCall("PATCH", "/api/v1/me/device")
            assertEquals("""{"deviceName":"Kuchnia"}""", body.readUtf8())
        }
        assertEquals(ApiResult.Ok(Unit, 204), client().disconnectDevice())
        server.takeRequest().assertCall("DELETE", "/api/v1/me/device")
        assertEquals(ApiResult.Ok(Unit, 204), client().leaveHousehold())
        server.takeRequest().assertCall("DELETE", "/api/v1/me/person")
    }

    @Test fun ownerActions() = runTest {
        val logins = """[{"loginId":"l3","kind":"email","role":"primary","email":"nowy@wp.pl"}]"""
        respond(201, """{"code":"ABCDE-FGHJK","url":"https://recipedealer.com/j#ABCDEFGHJK","expiresAt":"…"}""")
        respond(200, """{"confirmedUntil":"…"}""")
        respond(200, logins); respond(200, logins); respond(204)
        respond(200, """{"householdId":"h1","name":"Dom"}"""); respond(204)
        respond(200, me); respond(200, me)
        respond(200, """{"householdId":"h1","name":"Nowa nazwa"}"""); respond(204)
        assertEquals("https://recipedealer.com/j#ABCDEFGHJK", client().createPairingCode().valueOrNull()!!.url)
        server.takeRequest().assertCall("POST", "/api/v1/household/pairing-codes")
        client().confirmOwner("rt_1")
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/household/owner-confirmation")
            assertEquals("""{"ticket":"rt_1"}""", body.readUtf8())
        }
        assertEquals("nowy@wp.pl", client().addLogin("rt_2", LoginRoles.PRIMARY).valueOrNull()!!.single().email)
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/household/logins")
            assertEquals("""{"ticket":"rt_2","role":"primary"}""", body.readUtf8())
        }
        client().promoteLogin("l2")
        server.takeRequest().assertCall("POST", "/api/v1/household/logins/l2/promote")
        client().removeLogin("l2")
        server.takeRequest().assertCall("DELETE", "/api/v1/household/logins/l2")
        client().proposeTransfer("p2")
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/household/owner-transfer")
            assertEquals("""{"personId":"p2"}""", body.readUtf8())
        }
        client().cancelTransfer()
        server.takeRequest().assertCall("DELETE", "/api/v1/household/owner-transfer")
        client().acceptTransfer("rt_3")
        server.takeRequest().apply {
            assertCall("POST", "/api/v1/household/owner-transfer/accept")
            assertEquals("""{"ticket":"rt_3"}""", body.readUtf8())
        }
        client().claimOwner("rt_4")
        server.takeRequest().assertCall("POST", "/api/v1/household/claim-owner")
        assertEquals("Nowa nazwa", client().renameHousehold("Nowa nazwa").valueOrNull()!!.name)
        server.takeRequest().apply {
            assertCall("PATCH", "/api/v1/household")
            assertEquals("""{"name":"Nowa nazwa"}""", body.readUtf8())
        }
        assertEquals(ApiResult.Ok(Unit, 204), client().deleteHousehold())
        server.takeRequest().assertCall("DELETE", "/api/v1/household")
    }

    @Test fun householdErrorsAreAnswersNotDeadTokens() = runTest {
        var rejected = 0
        val c = BackendClient(server.url("/api").toString(), "secret", onUnauthorized = { _, _ -> rejected++ })
        respond(409, """{"error":"owner_cannot_leave","details":["x"]}""")
        respond(409, """{"error":"household_limit_reached"}""")
        respond(409, """{"error":"recipe_limit_reached"}""")
        respond(409, """{"error":"llm_budget_exceeded"}""")
        assertEquals(ApiResult.Failed(409, ApiErrors.OWNER_CANNOT_LEAVE, listOf("x")), c.leaveHousehold())
        assertEquals(ApiResult.Failed(409, ApiErrors.HOUSEHOLD_LIMIT_REACHED),
            c.createSession(SessionRequest("rt", "P", personName = "A")))
        assertEquals(ApiResult.Failed(409, ApiErrors.RECIPE_LIMIT_REACHED), c.resolve(cid, 0, Resolution.new()))
        assertEquals(ApiResult.Failed(409, ApiErrors.LLM_BUDGET_EXCEEDED), c.forceLlmExtraction(cid))
        assertEquals(0, rejected)
    }

    @Test fun pairingCodesFromScans() {
        assertEquals("ABCDEFGHJK", PairingCodes.fromScan("https://recipedealer.com/j#ABCDEFGHJK"))
        assertEquals("ABCDEFGHJK", PairingCodes.fromScan("https://stage.recipedealer.com/j/#abcde-fghjk"))
        assertEquals("ABCDEFGHJK", PairingCodes.fromScan(" ABCDE-FGHJK "))
        assertNull(PairingCodes.fromScan("https://example.org/x#ABCDEFGHJK"))
        assertNull(PairingCodes.fromScan("https://recipedealer.com/j"))
        assertNull(PairingCodes.fromScan("ABCDEFGH0K"))   // 0 is not in the alphabet
        assertNull(PairingCodes.fromScan("ABCDE"))
        assertNull(PairingCodes.fromScan(null))
        assertEquals("ABCDE-FGHJK", PairingCodes.display("abcdefghjk"))
    }

    // --- common ---

    @Test fun authRetryAndNetworkErrors() = runTest {
        respond(401); respond(403); respond(500); respond(429)
        assertEquals(ApiResult.Unauthorized(401), client().capture(cid))
        assertEquals(ApiResult.Unauthorized(403), client().sync())
        assertTrue(client().search("x") is ApiResult.Retry)
        assertTrue(client().captures() is ApiResult.Retry)
        server.shutdown()
        assertTrue(client().recipe(rid) is ApiResult.Retry)
    }

    @Test fun noTokenNoAuthorizationAndGarbageBody() = runTest {
        respond(200, "<html>proxy</html>")
        assertTrue(client(token = "").capture(cid) is ApiResult.Failed)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun mergeKeepsUnknownKeysAndDropsClearedOnes() {
        val original = ApiJson.parseToJsonElement("""{"title":"A","servings":{"text":"4"},"author":"Ania","extra":{"k":1}}""").jsonObject
        val merged = RecipeJson.merge(original, RecipeJson.decode(original).copy(servings = null, title = "B"))
        assertEquals(JsonPrimitive("B"), merged["title"])
        assertNull(merged["servings"])
        assertEquals(JsonPrimitive("Ania"), merged["author"])
        assertEquals(original["extra"], merged["extra"])
    }
}
