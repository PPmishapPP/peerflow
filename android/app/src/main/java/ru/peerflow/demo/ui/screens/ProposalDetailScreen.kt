package ru.peerflow.demo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.peerflow.demo.data.model.MessageSort
import ru.peerflow.demo.data.model.ProposalStage
import ru.peerflow.demo.data.model.ProposalSummary
import ru.peerflow.demo.data.model.RelevanceMark
import ru.peerflow.demo.feature.discussion.DiscussionState
import ru.peerflow.demo.feature.discussion.DiscussionViewModel
import ru.peerflow.demo.feature.legitimacy.LegitimacyState
import ru.peerflow.demo.feature.legitimacy.LegitimacyViewModel
import ru.peerflow.demo.feature.proposal.ProposalDetailState
import ru.peerflow.demo.feature.proposal.ProposalDetailViewModel
import ru.peerflow.demo.ui.components.BudgetBadge
import ru.peerflow.demo.ui.components.CenteredBox
import ru.peerflow.demo.ui.components.DetailTopBar
import ru.peerflow.demo.ui.components.DiscussionSection
import ru.peerflow.demo.ui.components.LegitimacySection
import ru.peerflow.demo.ui.components.MessageBanner
import ru.peerflow.demo.ui.components.Pill

/**
 * Карточка предложения и голосование по нему (`BR-VOTE-4`, `BR-VOTE-9`–
 * `BR-VOTE-13`).
 *
 * Голоса, стадия и срок голосования приходят с сервера: итог считает он, а не
 * клиент, иначе правило «простое большинство» разъехалось бы между
 * платформами. Экран показывает, сколько голосов уже подано, сколько осталось
 * до конца голосования и почему решение ещё не принято.
 */
@Composable
fun ProposalDetailScreen(
    proposalId: String,
    onBack: () -> Unit,
    onOpenReport: (String) -> Unit = {},
    onOpenClosure: (String) -> Unit = {},
    viewModel: ProposalDetailViewModel = hiltViewModel(),
    discussionViewModel: DiscussionViewModel = hiltViewModel(),
    legitimacyViewModel: LegitimacyViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voting by viewModel.voting.collectAsStateWithLifecycle()
    val marking by viewModel.marking.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val discussion by discussionViewModel.state.collectAsStateWithLifecycle()
    val discussionSort by discussionViewModel.sort.collectAsStateWithLifecycle()
    val discussionSending by discussionViewModel.sending.collectAsStateWithLifecycle()

    val legitimacy by legitimacyViewModel.state.collectAsStateWithLifecycle()
    val legitimacySending by legitimacyViewModel.sending.collectAsStateWithLifecycle()
    val legitimacyMessage by legitimacyViewModel.message.collectAsStateWithLifecycle()

    // Обсуждение, карточка и легитимность — разные запросы, и все
    // перезапрашиваются при открытии: пока человек был в другом месте, могли
    // появиться сообщения и измениться поддержка.
    LaunchedEffect(proposalId) {
        viewModel.load(proposalId)
        discussionViewModel.load(proposalId)
        legitimacyViewModel.load(proposalId)
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            DetailTopBar(
                title = (state as? ProposalDetailState.Loaded)?.proposal?.title.orEmpty(),
                onBack = onBack,
            )

            when (val current = state) {
                ProposalDetailState.Loading -> CenteredBox { CircularProgressIndicator() }

                is ProposalDetailState.Failure -> CenteredBox {
                    Text(
                        "Не удалось открыть предложение",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        current.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = viewModel::refresh) { Text("Повторить") }
                }

                is ProposalDetailState.Loaded -> LoadedProposal(
                    proposal = current.proposal,
                    voting = voting,
                    marking = marking,
                    message = message,
                    onVote = viewModel::vote,
                    onMark = viewModel::mark,
                    onDismissMessage = viewModel::dismissMessage,
                    discussion = discussion,
                    discussionSort = discussionSort,
                    discussionSending = discussionSending,
                    onSelectSort = discussionViewModel::selectSort,
                    onPostMessage = discussionViewModel::post,
                    onReact = discussionViewModel::react,
                    onRetryDiscussion = discussionViewModel::refresh,
                    legitimacy = legitimacy,
                    legitimacySending = legitimacySending,
                    legitimacyMessage = legitimacyMessage,
                    onNominate = legitimacyViewModel::nominate,
                    onDelegate = legitimacyViewModel::delegate,
                    onRevokeLegitimacy = legitimacyViewModel::revoke,
                    onRetryLegitimacy = legitimacyViewModel::refresh,
                    onDismissLegitimacyMessage = legitimacyViewModel::dismissMessage,
                    onOpenReport = { onOpenReport(proposalId) },
                    onOpenClosure = { onOpenClosure(proposalId) },
                )
            }
        }
    }
}

@Composable
private fun LoadedProposal(
    proposal: ProposalSummary,
    voting: Boolean,
    marking: Boolean,
    message: String?,
    onVote: (Boolean) -> Unit,
    onMark: (RelevanceMark) -> Unit,
    onDismissMessage: () -> Unit,
    discussion: DiscussionState,
    discussionSort: MessageSort,
    discussionSending: Boolean,
    onSelectSort: (MessageSort) -> Unit,
    onPostMessage: (String, String?) -> Unit,
    onReact: (String, RelevanceMark) -> Unit,
    onRetryDiscussion: () -> Unit,
    legitimacy: LegitimacyState,
    legitimacySending: Boolean,
    legitimacyMessage: String?,
    onNominate: (Long) -> Unit,
    onDelegate: (String) -> Unit,
    onRevokeLegitimacy: () -> Unit,
    onRetryLegitimacy: () -> Unit,
    onDismissLegitimacyMessage: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenClosure: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeaderCard(proposal = proposal, marking = marking, onMark = onMark)
        DecisionCard(
            proposal = proposal,
            voting = voting,
            onVote = onVote,
        )
        message?.let { text ->
            MessageBanner(text = text, onDismiss = onDismissMessage)
        }
        DiscussionSection(
            state = discussion,
            sort = discussionSort,
            sending = discussionSending,
            onSelectSort = onSelectSort,
            onPost = onPostMessage,
            onReact = onReact,
            onRetry = onRetryDiscussion,
        )
        LegitimacySection(
            state = legitimacy,
            sending = legitimacySending,
            message = legitimacyMessage,
            ceiling = proposal.budget,
            onNominate = onNominate,
            onDelegate = onDelegate,
            onRevoke = onRevokeLegitimacy,
            onRetry = onRetryLegitimacy,
            onDismissMessage = onDismissLegitimacyMessage,
        )
        if (proposal.stage == ProposalStage.IN_WORK || proposal.stage == ProposalStage.CLOSED) {
            WorkSection(
                stage = proposal.stage,
                onOpenReport = onOpenReport,
                onOpenClosure = onOpenClosure,
            )
        }
    }
}

/**
 * Задача в работе: отчёт лидера и закрытие (`BR-LIFE-7`, `BR-LIFE-8`).
 *
 * Две кнопки, а не встроенные блоки: отчёт — это файлы и журнал трат, а
 * закрытие — голосование сообщества. Держать их внутри карточки значило бы
 * прокручивать обсуждение к бюджету, чтобы увидеть, кто чем распоряжается.
 */
@Composable
private fun WorkSection(
    stage: ProposalStage,
    onOpenReport: () -> Unit,
    onOpenClosure: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (stage == ProposalStage.CLOSED) {
                Color(0xFFF5F5F4)
            } else {
                Color(0xFFF0FDFA)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                if (stage == ProposalStage.CLOSED) "Задача закрыта" else "Задача в работе",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (stage == ProposalStage.CLOSED) {
                    "Сообщество признало работу выполненной. Отчёт и траты остались в истории."
                } else {
                    "Лидер отчитывается и распоряжается бюджетом. Закрыть задачу решает сообщество."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenReport, modifier = Modifier.fillMaxWidth()) {
                Text("Отчёт лидера и бюджет")
            }
            if (stage == ProposalStage.IN_WORK) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenClosure, modifier = Modifier.fillMaxWidth()) {
                    Text("Выполнено ли задание?")
                }
            }
        }
    }
}

@Composable
private fun HeaderCard(
    proposal: ProposalSummary,
    marking: Boolean,
    onMark: (RelevanceMark) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(text = proposal.stage.label, color = stageColor(proposal.stage))
                Spacer(Modifier.weight(1f))
                // BR-BUDGET-2, BR-LIFE-6: потолок утверждает сообщество, а
                // цена лидера — то, за что он работает. Показываем цену, если
                // она есть: именно ею ограничены траты.
                BudgetBadge(proposal.taskBudget ?: proposal.budget)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                proposal.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(proposal.description, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Внёс ${proposal.authorName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                )
                Spacer(Modifier.weight(1f))
                // BR-RANK-6: участники — справка о задаче, а не метрика
                // порядка. Порядок задают метки «по делу».
                Pill(
                    text = "👥 ${proposal.participants}",
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(10.dp))
            ProposalMarkRow(
                proposal = proposal,
                marking = marking,
                onMark = onMark,
            )
        }
    }
}

/**
 * Метки «по делу» на карточке предложения (`BR-REL-1`, `BR-RANK-6`).
 *
 * Своё предложение оценивать нельзя: кнопки недоступны сразу, по флагу
 * `canMark` с сервера, а не после отказа. Если меток ещё нет и окно ожидания
 * открыто, подпись объясняет, почему предложение стоит сверху списка
 * (`BR-REL-3`).
 */
@Composable
private fun ProposalMarkRow(
    proposal: ProposalSummary,
    marking: Boolean,
    onMark: (RelevanceMark) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarkChip(
            label = "▲ по делу",
            count = proposal.up,
            active = proposal.myMark == RelevanceMark.UP,
            color = Color(0xFF15803D),
            enabled = !marking && proposal.canMark,
            onClick = { onMark(RelevanceMark.UP) },
        )
        MarkChip(
            label = "▼ не по делу",
            count = proposal.down,
            active = proposal.myMark == RelevanceMark.DOWN,
            color = Color(0xFFB91C1C),
            enabled = !marking && proposal.canMark,
            onClick = { onMark(RelevanceMark.DOWN) },
        )
        if (proposal.waitingForReview) {
            Text(
                "ждёт оценки",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
        if (!proposal.canMark) {
            Text(
                "своё не оценивают",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun MarkChip(
    label: String,
    count: Long,
    active: Boolean,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .background(
                color = color.copy(alpha = if (active) 0.22f else 0.08f),
                shape = RoundedCornerShape(50),
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
        Text(
            count.toString(),
            color = color,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun DecisionCard(
    proposal: ProposalSummary,
    voting: Boolean,
    onVote: (Boolean) -> Unit,
) {
    val total = (proposal.votesFor + proposal.votesAgainst).coerceAtLeast(1)
    val canVote = proposal.canVote

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Решение: делаем или нет?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { proposal.votesFor.toFloat() / total },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color(0xFFE5E7EB),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "За ${proposal.votesFor} · Против ${proposal.votesAgainst}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                proposal.votingStatus,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )

            if (canVote) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onVote(true) },
                        enabled = !voting,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (proposal.myVote?.inFavor == true) {
                                Color(0xFF15803D)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                    ) {
                        Text(if (proposal.myVote?.inFavor == true) "✓ За" else "За")
                    }
                    Button(
                        onClick = { onVote(false) },
                        enabled = !voting,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (proposal.myVote?.inFavor == false) {
                                Color(0xFFB91C1C)
                            } else {
                                Color(0xFF94A3B8)
                            },
                        ),
                    ) {
                        Text(if (proposal.myVote?.inFavor == false) "✓ Против" else "Против")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (proposal.myVote != null) {
                        "Свой голос можно поменять, пока голосование не закрыто."
                    } else {
                        "Голос один на человека. Пока голосование открыто, его можно поменять."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = Color(0xFFF1F5F9),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when (proposal.stage) {
                            ProposalStage.IN_WORK -> "Решение принято: делаем."
                            ProposalStage.REJECTED -> "Решение принято: не делаем."
                            ProposalStage.CLOSED -> "Задача закрыта."
                            ProposalStage.DISCUSSION -> "Голосование закрыто."
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

private fun stageColor(stage: ProposalStage): Color = when (stage) {
    ProposalStage.IN_WORK -> Color(0xFF0F766E)
    ProposalStage.DISCUSSION -> Color(0xFF4F46E5)
    ProposalStage.CLOSED -> Color(0xFF57534E)
    ProposalStage.REJECTED -> Color(0xFFB91C1C)
}
