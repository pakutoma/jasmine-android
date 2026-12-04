package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CandidateStripControllerTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun setMainSuggestionColumnReusesLayoutManagerForSameKeyAndSwitchesOnColumnChange() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val controller = CandidateStripController(
            context = context,
            assertMainThread = {},
        )
        controller.initializeAdapters(
            onMainListUpdated = {},
            onMainStartAnchoredContentCommitted = {},
        )
        binding.suggestionRecyclerView.adapter = controller.suggestionAdapter

        controller.setMainSuggestionColumn(binding, isPortrait = true, columnNum = "1")
        val firstLayoutManager = binding.suggestionRecyclerView.layoutManager
        assertTrue(firstLayoutManager is LinearLayoutManager)

        controller.setMainSuggestionColumn(binding, isPortrait = true, columnNum = "1")
        assertSame(firstLayoutManager, binding.suggestionRecyclerView.layoutManager)

        controller.setMainSuggestionColumn(binding, isPortrait = true, columnNum = "2")
        assertTrue(binding.suggestionRecyclerView.layoutManager is GridLayoutManager)
        assertEquals(1, binding.suggestionRecyclerView.itemDecorationCount)

        controller.setMainSuggestionColumn(binding, isPortrait = true, columnNum = "1")
        assertTrue(binding.suggestionRecyclerView.layoutManager is LinearLayoutManager)
        assertEquals(0, binding.suggestionRecyclerView.itemDecorationCount)

        controller.release()
    }

    @Test
    fun applyCandidateListExpansionChromeTogglesStripAndExpandedControls() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val controller = CandidateStripController(
            context = context,
            assertMainThread = {},
        )
        var overlayHiddenCount = 0

        controller.applyCandidateListExpansionChrome(
            mainView = binding,
            palette = JasmineThemePalettePolicy.DARK,
            expanded = true,
            collapsedIcon = false,
            arrowDropDownDrawable = null,
            arrowDropUpDrawable = null,
            onHideCollapseOverlay = { overlayHiddenCount += 1 },
        )
        assertFalse(binding.suggestionViewParent.isVisible)
        assertFalse(binding.suggestionRecyclerView.isVisible)
        assertFalse(binding.suggestionVisibility.isVisible)
        assertEquals(0, overlayHiddenCount)

        controller.applyCandidateListExpansionChrome(
            mainView = binding,
            palette = JasmineThemePalettePolicy.DARK,
            expanded = false,
            collapsedIcon = true,
            arrowDropDownDrawable = null,
            arrowDropUpDrawable = null,
            onHideCollapseOverlay = { overlayHiddenCount += 1 },
        )
        assertTrue(binding.suggestionViewParent.isVisible)
        assertTrue(binding.suggestionRecyclerView.isVisible)
        assertTrue(binding.suggestionVisibility.isVisible)
        assertEquals(1, overlayHiddenCount)

        controller.release()
    }

    @Test
    fun submitExpandedCandidateListFallsBackToCachedCandidates() {
        val context = themedContext()
        val controller = CandidateStripController(
            context = context,
            assertMainThread = {},
        )
        controller.initializeAdapters(
            onMainListUpdated = {},
            onMainStartAnchoredContentCommitted = {},
        )
        val candidate = Candidate(
            string = "漢字",
            type = 1.toByte(),
            length = 3.toUByte(),
            score = 0,
            yomi = "かんじ",
        )
        controller.currentFullCandidates = listOf(candidate)

        val submitted = controller.submitExpandedCandidateList(
            mainView = null,
            isPortrait = true,
            columnNum = "1",
        )
        assertTrue(submitted)
        assertEquals(listOf(candidate), controller.currentCandidates)
        controller.release()
    }
}
