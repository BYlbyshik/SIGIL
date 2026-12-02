package dev.sigil.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.json.JSONObject
import org.junit.AfterClass

@RunWith(AndroidJUnit4::class)
class StudioUiTest {
    companion object {
        @JvmStatic @AfterClass fun removeVerificationEntries() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val repository = (context.applicationContext as SigilApplication).repository
            repository.list().filter { it.info.author == "@pixel11" &&
                (it.info.message == "Проверено на Pixel 11" || Regex("Pixel 11 · \\d{13}").matches(it.info.message))
            }.forEach { repository.delete(it.id) }
        }
    }
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun hideKeyboard() {
        compose.runOnIdle { WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).hide(WindowInsetsCompat.Type.ime()) }
        Thread.sleep(450); compose.waitForIdle()
    }
    private fun snapshot(name: String) {
        val directory = File(compose.activity.getExternalFilesDir(null), "verification").apply { mkdirs() }
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(directory, "$name.png"))
        compose.runOnIdle {
            val vm = ViewModelProvider(compose.activity)[SigilViewModel::class.java]
            File(directory, "$name.json").writeText(JSONObject().put("tab", vm.tab).put("working", vm.working).put("error", vm.error?.name).put("unlocked", vm.unlocked != null).put("passwordLength", vm.unlockPassword.length).toString())
        }
    }
    @Test fun createOpenRejectWrongPasswordAndDecrypt() {
        compose.onNodeWithTag("author-input").performScrollTo().performTextInput("@pixel11")
        val publicText = "Pixel 11 · ${System.currentTimeMillis()}"
        compose.onNodeWithTag("public-input").performScrollTo().performTextInput(publicText)
        compose.onNodeWithTag("secret-input").performScrollTo().performTextInput("Скрытый смысл восстановлен")
        compose.onNodeWithTag("password-input").performScrollTo().performTextInput("pixel11-test-password")
        hideKeyboard()
        compose.waitUntil(20000) { runCatching { compose.onNodeWithTag("create-save").assertIsEnabled(); true }.getOrDefault(false) }
        compose.onNodeWithTag("create-save").performScrollTo().performClick()
        Thread.sleep(650); snapshot("ui-after-save")
        compose.waitUntil(10000) { ViewModelProvider(compose.activity)[SigilViewModel::class.java].let { it.selectedId != null && it.working == null } }
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithText(publicText).performScrollTo().performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("password-input").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("password-input").performScrollTo().performTextInput("wrong-password")
        hideKeyboard()
        compose.waitUntil(10000) { ViewModelProvider(compose.activity)[SigilViewModel::class.java].working == null }
        compose.runOnIdle { assertEquals("wrong-password", ViewModelProvider(compose.activity)[SigilViewModel::class.java].unlockPassword) }
        compose.onNodeWithTag("decrypt-button").performScrollTo().performClick()
        Thread.sleep(600); snapshot("ui-wrong-password")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Не удалось завершить").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Понятно").performClick()
        compose.onNodeWithTag("password-input").performScrollTo().performTextClearance()
        compose.onNodeWithTag("password-input").performTextInput("pixel11-test-password")
        hideKeyboard()
        compose.onNodeWithTag("decrypt-button").performScrollTo().performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("Скрытый смысл восстановлен").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Скрытый смысл восстановлен").performScrollTo().assertIsDisplayed()
        val directory = File(compose.activity.getExternalFilesDir(null), "verification").apply { mkdirs() }
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(directory, "ui-unlocked.png"))
        compose.onNodeWithTag("nav-0").performClick()
        compose.waitForIdle()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(directory, "ui-create.png"))
        compose.onNodeWithTag("nav-4").performClick(); compose.onNodeWithText("Интерфейс").assertExists()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(directory, "ui-settings.png"))
        compose.onNodeWithTag("nav-1").performClick()
        compose.waitForIdle()
        compose.waitUntil(15000) { ViewModelProvider(compose.activity)[SigilViewModel::class.java].let { it.scannerStats.milliseconds > 0 || it.error != null } }
        compose.runOnIdle { assertNull(ViewModelProvider(compose.activity)[SigilViewModel::class.java].error) }
        Thread.sleep(500)
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(File(directory, "ui-camera.png"))
    }
}
