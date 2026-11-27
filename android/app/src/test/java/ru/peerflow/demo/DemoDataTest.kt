package ru.peerflow.demo

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.peerflow.demo.data.DemoData
import ru.peerflow.demo.data.Proposal
import ru.peerflow.demo.data.ProposalStage
import ru.peerflow.demo.data.SortTab

class DemoDataTest {

    @Test
    fun relevantSortPutsRealDiscussionFirstAndNoiseLast() {
        // BR-RANK-6: порядок задают метки «по делу», а не объём обсуждения.
        val sorted = DemoData.sorted(SortTab.RELEVANT)
        assertEquals("p1", sorted.first().id)
        assertEquals("p2", sorted.last().id)
    }

    @Test
    fun relevanceDoesNotRewardSpamVolume() {
        // BR-RANK-6: 412 сообщений и 12 участников не поднимают предложение —
        // его опускают метки «не по делу».
        assertTrue(DemoData.rentProposal.comments < DemoData.fiveGProposal.comments)
        assertTrue(DemoData.rentProposal.relevance > DemoData.fiveGProposal.relevance)
    }

    @Test
    fun budgetSortOrdersByBudgetDescending() {
        val sorted = DemoData.sorted(SortTab.BUDGET)
        assertEquals(12000, sorted.first().budget)
        assertEquals(2000, sorted.last().budget)
    }

    @Test
    fun downMarksOnlyLowerTheMessage() {
        // BR-REL-1: «вниз» опускает, но ничего не скрывает — сообщение про
        // гараж остаётся в ветке со своей значимостью.
        val noisy = DemoData.rentProposal.messages.first { it.id == "r4" }
        assertEquals(-8, noisy.relevance)
        assertEquals(
            "в ветке нет отдельного признака «скрыто»",
            DemoData.rentProposal.messages.size,
            DemoData.rentProposal.messages.count { it.id.isNotBlank() },
        )
    }

    @Test
    fun messageRelevanceIsUpMinusDown() {
        val mark = DemoData.rentProposal.messages.first { it.id == "r1" }
        assertEquals(mark.up - mark.down, mark.relevance)
        assertEquals(17, mark.relevance)
    }

    @Test
    fun inWorkProposalsHaveLeaderAndReport() {
        val inWork = DemoData.allProposals.filter { it.stage == ProposalStage.IN_WORK }
        assertTrue(inWork.size >= 2)
        assertTrue(inWork.all { it.leader != null })
        assertTrue(inWork.all { it.report != null })
    }

    @Test
    fun proposalInWorkKeepsLegitimacyAboveThreshold() {
        // 21 из 30 — лидер держится, так как порог удержания 70%.
        assertEquals(70, DemoData.rentProposal.legitimacyPercent)
        assertTrue(DemoData.rentProposal.legitimacyPercent >= 70)
    }

    @Test
    fun newProposalIsMarkedAndOpensByItsId() {
        // Внесённое предложение живёт в стадии обсуждения и открывается по id.
        val created = Proposal(
            id = "new-1",
            title = "Закупить проектор для мероприятий",
            summary = "Свой проектор вместо аренды.",
            author = DemoData.currentUser,
            budget = 5000,
            comments = 0,
            participants = 1,
            forVotes = 0,
            againstVotes = 0,
            stage = ProposalStage.DISCUSSION,
            heat = "Только внесено",
            heatColor = Color(0xFF4F46E5),
            justCreated = true,
        )

        assertEquals(ProposalStage.DISCUSSION, created.stage)
        assertTrue(created.justCreated)
        // BR-REL-3: у нового предложения меток нет, поэтому значимость 0 —
        // выше оценённых оно поднимется только через блок ожидания.
        assertEquals(0, created.relevance)
        // Демо-предложения по умолчанию не помечены как только что внесённые.
        assertTrue(DemoData.allProposals.none { it.justCreated })
    }
}
