package org.shadowgrove.passporta.data.scanner

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * Sends a folder of files through the real [PassScanner] and records what it recognized.
 *
 * Not a regular test: it only runs when a folder is passed and serves to compare changes to the
 * scanner against a set of files with known content.
 *
 * `adb shell am instrument -w -e class org.shadowgrove.passporta.data.scanner.ScanBenchmark
 * -e corpus /data/local/tmp/corpus org.shadowgrove.passporta.test/androidx.test.runner.AndroidJUnitRunner`
 *
 * The result is written to `files/benchmark.jsonl` of the app, one line per file.
 */
@RunWith(AndroidJUnit4::class)
class ScanBenchmark {

    @Test
    fun scanCorpus() = runBlocking {
        val corpus = InstrumentationRegistry.getArguments().getString("corpus")
        assumeTrue("no corpus given", corpus != null)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val files = File(corpus!!).listFiles().orEmpty().filter { it.extension != "json" }.sortedBy { it.name }
        check(files.isNotEmpty()) { "no readable files in $corpus" }

        val scanner = PassScanner(PageRenderer(context))
        val output = File(context.filesDir, "benchmark.jsonl")
        output.writeText("")
        files.forEach { file ->
            var result = ScannedPass()
            val millis = measureTimeMillis { result = scanner.scan(Uri.fromFile(file)) }
            output.appendText(result.toJson(file.name, millis).toString() + "\n")
        }
    }

    private fun ScannedPass.toJson(file: String, millis: Long) = JSONObject()
        .put("file", file)
        .put("millis", millis)
        .put("unreadable", sourceUnreadable)
        .put("title", title)
        .put("owner", ownerName)
        .put("identifier", identifier)
        .put("lines", JSONArray(textLines))
        .put("fields", JSONArray(fields.map { JSONObject().put("label", it.label).put("value", it.value) }))
        .put("barcodes", JSONArray(barcodes.map { JSONObject().put("data", it.data).put("type", it.type.name) }))
}
