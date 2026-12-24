package com.example.a3ddemoproject.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.auth.AuthSession
import com.example.a3ddemoproject.community.CommunityResult
import com.example.a3ddemoproject.community.Poll
import com.example.a3ddemoproject.community.PollLogic
import com.example.a3ddemoproject.community.PollResultRow
import com.example.a3ddemoproject.community.SupabaseCommunityClient
import kotlinx.coroutines.launch

/**
 * Community Polls screen: lets signed-in users vote on upcoming wallpaper packs,
 * view percentage results, and change their vote until a poll closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PollsScreen(
    session: AuthSession?,
    communityClient: SupabaseCommunityClient,
    onSessionRefreshed: (AuthSession) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    var polls by remember { mutableStateOf<List<Poll>>(emptyList()) }
    var myVotes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resultsByPoll by remember { mutableStateOf<Map<String, List<PollResultRow>>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busyPollIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    suspend fun loadPolls(showRefreshIndicator: Boolean) {
        val activeSession = session ?: return
        if (showRefreshIndicator) isRefreshing = true else isLoading = true
        errorMessage = null

        val pollsRes = communityClient.fetchActivePolls(activeSession, onSessionRefreshed)
        val votesRes = communityClient.fetchMyPollVotes(activeSession, onSessionRefreshed)

        when {
            pollsRes is CommunityResult.Success -> {
                val loadedPolls = pollsRes.value
                val loadedVotes = (votesRes as? CommunityResult.Success)?.value ?: myVotes
                polls = loadedPolls
                myVotes = loadedVotes

                val nowMs = System.currentTimeMillis()
                val updatedResults = resultsByPoll.toMutableMap()
                for (poll in loadedPolls) {
                    val shouldLoadResults = loadedVotes.containsKey(poll.id) || PollLogic.isClosed(poll, nowMs)
                    if (shouldLoadResults) {
                        val r = communityClient.fetchPollResults(activeSession, poll.id, onSessionRefreshed)
                        if (r is CommunityResult.Success) {
                            updatedResults[poll.id] = r.value
                        }
                    }
                }
                resultsByPoll = updatedResults

                if (votesRes !is CommunityResult.Success) {
                    errorMessage = when (votesRes) {
                        is CommunityResult.Unauthorized -> votesRes.message
                        is CommunityResult.Error -> votesRes.message
                        is CommunityResult.Success -> null
                    }
                }
            }
            pollsRes is CommunityResult.Unauthorized -> errorMessage = pollsRes.message
            pollsRes is CommunityResult.Error -> errorMessage = pollsRes.message
        }

        isLoading = false
        isRefreshing = false
    }

    LaunchedEffect(session?.userId) {
        polls = emptyList()
        myVotes = emptyMap()
        resultsByPoll = emptyMap()
        errorMessage = null
        if (session != null) {
            loadPolls(showRefreshIndicator = false)
        }
    }

    fun voteOnPoll(poll: Poll, optionId: String, onFinished: (Boolean) -> Unit) {
        val activeSession = session ?: run {
            errorMessage = "Sign in to continue."
            onFinished(false)
            return
        }
        if (poll.id in busyPollIds) {
            onFinished(false)
            return
        }

        val prevVote = myVotes[poll.id]
        val prevResults = resultsByPoll[poll.id]
        val optimisticResults = PollLogic.applyOptimisticVote(
            poll = poll,
            currentResults = prevResults,
            previousOptionId = prevVote,
            newOptionId = optionId,
        )

        // Optimistic UI update
        myVotes = myVotes + (poll.id to optionId)
        resultsByPoll = resultsByPoll + (poll.id to optimisticResults)
        busyPollIds = busyPollIds + poll.id
        errorMessage = null

        scope.launch {
            val res = communityClient.castVote(
                session = activeSession,
                pollId = poll.id,
                optionId = optionId,
                onSessionRefreshed = onSessionRefreshed,
            )
            if (res is CommunityResult.Success) {
                val fresh = communityClient.fetchPollResults(activeSession, poll.id, onSessionRefreshed)
                if (fresh is CommunityResult.Success) {
                    resultsByPoll = resultsByPoll + (poll.id to fresh.value)
                }
                busyPollIds = busyPollIds - poll.id
                onFinished(true)
            } else {
                // Roll back optimistic state on failure
                myVotes = if (prevVote == null) myVotes - poll.id else myVotes + (poll.id to prevVote)
                resultsByPoll = if (prevResults == null) {
                    resultsByPoll - poll.id
                } else {
                    resultsByPoll + (poll.id to prevResults)
                }
                errorMessage = when (res) {
                    is CommunityResult.Unauthorized -> res.message
                    is CommunityResult.Error -> res.message
                    is CommunityResult.Success -> null
                }
                busyPollIds = busyPollIds - poll.id
                onFinished(false)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onClick = onBack)
            Column(modifier = Modifier.padding(start = 4.dp)) {
                Text(
                    text = "Community Polls",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Vote on upcoming 3D wallpaper packs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (session == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Sign in to continue.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { scope.launch { loadPolls(showRefreshIndicator = true) } },
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { scope.launch { loadPolls(showRefreshIndicator = true) } },
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                when {
                    isLoading && polls.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    polls.isEmpty() -> {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "No active polls right now.",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Pull down to check again later.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    else -> {
                        val nowMs = System.currentTimeMillis()
                        polls.forEach { poll ->
                            PollCard(
                                poll = poll,
                                isClosed = PollLogic.isClosed(poll, nowMs),
                                votedOptionId = myVotes[poll.id],
                                results = resultsByPoll[poll.id],
                                isBusy = poll.id in busyPollIds,
                                onVote = { optionId, onDone -> voteOnPoll(poll, optionId, onDone) },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PollCard(
    poll: Poll,
    isClosed: Boolean,
    votedOptionId: String?,
    results: List<PollResultRow>?,
    isBusy: Boolean,
    onVote: (optionId: String, onFinished: (Boolean) -> Unit) -> Unit,
) {
    var editingVote by remember(poll.id, isClosed) { mutableStateOf(false) }
    var selectedOptionId by remember(poll.id, votedOptionId, editingVote) {
        mutableStateOf(votedOptionId)
    }

    val showResults = isClosed || (votedOptionId != null && !editingVote)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = poll.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (isClosed) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "Closed",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (!poll.description.isNullOrBlank()) {
                Text(
                    text = poll.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (showResults) {
                val rows = if (!results.isNullOrEmpty()) {
                    results
                } else {
                    poll.options.map { PollResultRow(it.id, it.label, 0L) }
                }
                val totalVotes = rows.sumOf { it.votes }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
                        val isUserChoice = row.optionId == votedOptionId
                        val pct = PollLogic.percentage(row.votes, totalVotes)
                        val fraction = PollLogic.fraction(row.votes, totalVotes)

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (isUserChoice) "${row.label} (Your vote)" else row.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isUserChoice) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isUserChoice) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isUserChoice) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            LinearProgressIndicator(
                                progress = { fraction },
                                color = if (isUserChoice) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                },
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "$totalVotes vote${if (totalVotes == 1L) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!isClosed && votedOptionId != null) {
                            TextButton(
                                enabled = !isBusy,
                                onClick = {
                                    selectedOptionId = votedOptionId
                                    editingVote = true
                                },
                            ) {
                                Text("Change vote")
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    poll.options.forEach { option ->
                        val isSelected = selectedOptionId == option.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isBusy) { selectedOptionId = option.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { if (!isBusy) selectedOptionId = option.id },
                                enabled = !isBusy,
                            )
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (editingVote) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = { editingVote = false },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                        ) {
                            Text("Cancel")
                        }
                    }
                    Button(
                        enabled = !isBusy && selectedOptionId != null,
                        onClick = {
                            val optionId = selectedOptionId ?: return@Button
                            onVote(optionId) { ok ->
                                if (ok) editingVote = false
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(if (editingVote) "Update vote" else "Vote")
                        }
                    }
                }
            }
        }
    }
}
