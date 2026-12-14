package com.kisisel.maruzkalma.ui.home

import com.kisisel.maruzkalma.domain.mascot.KokinaMood
import com.kisisel.maruzkalma.domain.mascot.KokinaMoodResolver
import com.kisisel.maruzkalma.domain.sync.SocialCacheState
import com.kisisel.maruzkalma.domain.sync.SocialJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HomeStartupRegressionTest {

    @Test
    fun homeViewModelDeclaresUiStateBeforeInitBlock() {
        val candidates = listOf(
            File("src/main/java/com/kisisel/maruzkalma/ui/home/HomeViewModel.kt"),
            File("app/src/main/java/com/kisisel/maruzkalma/ui/home/HomeViewModel.kt")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("HomeViewModel.kt bulunamadı.")
        val source = file.readText()
        val uiStateDeclIdx = source.indexOf("val uiState: StateFlow<HomeUiState>")
        val initIdx = source.indexOf("init {")
        assertTrue("uiState bildirimi bulunmalı", uiStateDeclIdx >= 0)
        assertTrue("init bloğu bulunmalı", initIdx >= 0)
        assertTrue(
            "uiState, Dispatchers.Main.immediate kullanan init bloğundan önce tanımlanmalı (aksi halde açılışta NPE oluşur)",
            uiStateDeclIdx < initIdx
        )
    }

    @Test
    fun cleanLaunchDefaultsProduceValidInitialStateAndMood() {
        val state = HomeUiState(currentDateKey = "2026-12-14")
        assertFalse(state.isSignedIn)
        assertTrue(state.acceptedFriends.isEmpty())
        assertTrue(state.sharedTasks.isEmpty())
        assertTrue(state.sharedRoutines.isEmpty())
        assertEquals(4, HomeTab.entries.size)

        val decodedEmpty = SocialJsonParser.decodeCache(null)
        assertEquals(SocialCacheState(), decodedEmpty)

        val mood = KokinaMoodResolver.resolve(
            hourOfDay = 14,
            dailyPoints = state.todayScore,
            dailyTarget = state.dailyScoreTarget,
            isOffDay = state.isOffDayMode
        )
        assertEquals(KokinaMood.CALM, mood)
    }
}
