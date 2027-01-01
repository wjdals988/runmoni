package com.runmoni.app.ui

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CommunityRoomsTest : RunmoniDesignTestBase() {
    private val crew = Crew("open-crew", "한강 저녁 러닝", "퇴근 후 함께 달려요", "서울", "6:00/km", 3, isOpen = true)
    private val party = Party("open-party", crew.id, "주말 원격 5K", PartyKind.REMOTE,
        System.currentTimeMillis() + 3600000, distanceKm = 5.0, capacity = 10, participantCount = 2)

    @Test fun gatheringShowsLocationScopeBeforeChatAndClosesPreparationAtDeadline() {
        val start = 1_800_000_000_000L
        val now = mutableLongStateOf(start - PARTY_MEETING_WINDOW - 60_000L)
        val local = party.copy(kind = PartyKind.LOCAL, title = "한강 저녁 5K", joined = true,
            startsAtMillis = start, meetingLabel = "공원 2번 입구")
        val state = mutableStateOf(AppState(signedIn = true, crews = listOf(crew.copy(joined = true)),
            parties = listOf(local), sharingPreferenceEnabled = true, singleRunSharing = true))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent {
            CompositionLocalProvider(LocalPartyWallClock provides { now.longValue }) {
                ViewportBox(Viewport(390)) { RunmoniTheme { PartyDialog(state.value, local, actions) {} } }
            }
        }
        val copy = compose.onNodeWithTag("party_copy_meeting")
        copy.assertDoesNotExist()
        compose.runOnIdle { now.longValue = start - PARTY_MEETING_WINDOW }
        copy.assertIsEnabled()
        val prepare = compose.onNodeWithTag("party_prepare")
        val chat = compose.onNodeWithTag("open_party_chat")
        assertTrue(prepare.getUnclippedBoundsInRoot().top < chat.getUnclippedBoundsInRoot().top)
        val scope = compose.onNodeWithTag("party_location_scope")
        scope.performScrollTo().assertTextEquals("지금 공유 전 → 출발 후 이번만")
        compose.onNodeWithTag("party_location_settings").performScrollTo().performClick()
        scope.assertTextEquals("지금 공유 전 → 출발 후 공유 안 함")
        compose.runOnIdle {
            assertEquals(listOf(false), actions.locationChanges)
            now.longValue = start + PARTY_MEETING_WINDOW
        }
        copy.assertDoesNotExist()
        prepare.assertDoesNotExist()
        chat.assertExists()
    }

    @Test fun joinedRunnerCanPrepareUpcomingPartyInCalendar() {
        val now = mutableLongStateOf(1_800_000_000_000L)
        val local = party.copy(kind = PartyKind.LOCAL, title = "한강 저녁 5K", joined = true,
            startsAtMillis = now.longValue + 3_600_000L, meetingLabel = "공원 2번 입구")
        val state = mutableStateOf(AppState(signedIn = true, crews = listOf(crew.copy(joined = true)),
            parties = listOf(local)))
        val intents = mutableListOf<Intent>()
        var available = true
        val context = object : ContextWrapper(compose.activity) {
            override fun startActivity(intent: Intent) {
                if (!available) throw ActivityNotFoundException()
                intents += intent
            }
        }
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides context, LocalPartyWallClock provides { now.longValue }) {
                ViewportBox(Viewport(390)) { RunmoniTheme { PartyDialog(state.value, local, actions) {} } }
            }
        }
        val button = compose.onNodeWithTag("party_calendar").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        capture("crew-party-calendar-390")
        button.performClick()
        compose.runOnIdle {
            val draft = intents.single()
            assertEquals(Intent.ACTION_INSERT, draft.action)
            assertEquals(CalendarContract.Events.CONTENT_URI, draft.data)
            assertEquals(local.title, draft.getStringExtra(CalendarContract.Events.TITLE))
            assertEquals(local.startsAtMillis, draft.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0L))
            assertEquals(local.meetingLabel, draft.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
            assertFalse(draft.hasExtra(CalendarContract.EXTRA_EVENT_END_TIME))
            state.value = state.value.copy(parties = listOf(local.copy(kind = PartyKind.REMOTE)))
        }
        button.performClick()
        compose.runOnIdle { assertFalse(intents.last().hasExtra(CalendarContract.Events.EVENT_LOCATION)); available = false }
        button.performClick()
        compose.onNodeWithText("캘린더 앱을 열 수 없어요", substring = true).performScrollTo().assertIsDisplayed()
        val stale = requireNotNull(button.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            available = true
            now.longValue = local.startsAtMillis
            stale()
            assertEquals(2, intents.size)
        }
        button.assertDoesNotExist()
        compose.runOnIdle {
            now.longValue -= 60_000L
            state.value = state.value.copy(parties = listOf(local.copy(cancelled = true)))
        }
        button.assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(parties = listOf(local.copy(joined = false))) }
        button.assertDoesNotExist()
    }

    @Test fun browseSearchAndEnterCrewWithoutInviteCode() {
        val state = mutableStateOf(AppState(serverConnected = true, communityBackend = CommunityBackend.FIREBASE, crews = listOf(crew), parties = listOf(party)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithText(crew.name).performScrollTo().assertIsDisplayed()
        capture("rooms-list-360-100")
        compose.onNodeWithTag("rooms_search").performScrollTo().performTextInput("부산")
        compose.onNodeWithText("검색한 크루가 없어요").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("rooms_search").performScrollTo().performTextClearance()
        compose.onNodeWithTag("crew_${crew.id}").performScrollTo().performClick()
        val intro = compose.onNodeWithTag("crew_intro").assertTextEquals(crew.description).fetchSemanticsNode()
        val join = compose.onNodeWithTag("join_crew_${crew.id}").fetchSemanticsNode()
        val schedule = compose.onNodeWithTag("crew_detail_0").fetchSemanticsNode()
        assertTrue(intro.positionInRoot.y < join.positionInRoot.y && join.positionInRoot.y < schedule.positionInRoot.y)
        compose.onNodeWithTag("crew_next_party").assertDoesNotExist()
        compose.onNodeWithTag("join_crew_${crew.id}").performScrollTo().performClick()
        compose.onNodeWithTag("invite_code").assertDoesNotExist()
        compose.onNodeWithTag("profile_name").performTextClearance()
        compose.onNodeWithTag("profile_name").performTextInput("방문 러너")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithTag("confirm_sign_in").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("" to "방문 러너", actions.login); state.value = state.value.copy(signedIn = true, communityGuest = true) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(listOf(crew.id), actions.joinedCrews); state.value = state.value.copy(crews = listOf(crew.copy(joined = true))) }
        compose.onNodeWithTag("create_party_${crew.id}").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("crew_detail_1").performScrollTo().performClick()
        compose.onNodeWithText("크루 공지 · 채팅").performScrollTo().assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("rooms_search").performScrollTo().assertIsDisplayed()
    }

    @Test fun joinedCrewPutsUpcomingPartyAndJoinActionBeforeTheRestOfTheSchedule() {
        val now = System.currentTimeMillis()
        val past = party.copy(id = "past", startsAtMillis = now - 60_000)
        val cancelled = party.copy(id = "cancelled", startsAtMillis = now + 60_000, cancelled = true)
        val later = party.copy(id = "later", startsAtMillis = party.startsAtMillis + 60_000)
        val state = mutableStateOf(AppState(signedIn = true, serverConnected = true,
            crews = listOf(crew.copy(joined = true)), parties = listOf(later, past, cancelled, party)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithTag("crew_${crew.id}").performScrollTo().performClick()
        compose.onNodeWithTag("crew_intro").assertDoesNotExist()
        compose.onNodeWithTag("party_${past.id}").assertDoesNotExist()
        compose.onNodeWithTag("crew_past_parties").performScrollTo().performClick()
        compose.onNodeWithTag("party_${past.id}").assertExists()
        compose.onNodeWithTag("party_${cancelled.id}").assertDoesNotExist()
        val nextParty = compose.onNodeWithTag("crew_next_party")
        val createParty = compose.onNodeWithTag("create_party_${crew.id}")
        nextParty.performScrollTo()
        assertTrue(nextParty.fetchSemanticsNode().positionInRoot.y < createParty.fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithTag("join_next_party_${party.id}").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(party.id), actions.joinedParties)
            state.value = state.value.copy(parties = listOf(later, past, cancelled, party.copy(joined = true)))
        }
        compose.onNodeWithTag("join_next_party_${party.id}").assertDoesNotExist()
        compose.onNodeWithTag("party_${party.id}").performScrollTo().performClick()
        compose.onNodeWithTag("open_party_chat").performScrollTo().assertIsDisplayed()
    }

    @Test fun lateMembershipSetsTheInitialDirectoryWithoutChangingAnExplicitTabChoice() {
        val state = mutableStateOf(AppState(serverConnected = true, busy = true))
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value, RunmoniUiTest.FakeActions(state)) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithTag("crews_section_1").assertIsSelected()
        compose.runOnIdle { state.value = state.value.copy(busy = false, crews = listOf(crew.copy(joined = true))) }
        compose.onNodeWithTag("crews_section_0").assertIsSelected()
        compose.onNodeWithTag("crews_section_1").performClick().assertIsSelected()
        compose.runOnIdle { state.value = state.value.copy(crews = listOf(crew.copy(joined = true, memberCount = 4))) }
        compose.onNodeWithTag("crews_section_1").assertIsSelected()
    }

    @Test fun sameDayJoinedPartyRemainsReachableThroughTheStartAndMovesToPastAtLocalMidnight() {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.of(2026, 11, 27)
        val start = day.atTime(18, 0, 17).atZone(zone).toInstant().toEpochMilli()
        val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = mutableLongStateOf(start - 1_000)
        val attended = party.copy(startsAtMillis = start, joined = true, kind = PartyKind.LOCAL, meetingLabel = "한강공원 2번 입구")
        val cancelled = attended.copy(id = "cancelled-today", cancelled = true)
        val nonMemberParty = attended.copy(id = "unjoined-today", joined = false, startsAtMillis = start - 600_000)
        val state = mutableStateOf(AppState(signedIn = true, communityUid = "runner", serverConnected = true,
            crews = listOf(crew.copy(joined = true)), parties = listOf(attended, cancelled, nonMemberParty)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent {
            CompositionLocalProvider(LocalPartyWallClock provides { now.longValue }) {
                ViewportBox(Viewport()) { RunmoniTheme { CommunityRoomsScreen(state.value, actions, initialCrewId = crew.id) } }
            }
        }
        val sameDayGroup = hasTestTag("crew_today_joined_parties")
        val attendedTag = "party_${attended.id}"
        compose.onNode(sameDayGroup).assertDoesNotExist()
        compose.onNodeWithTag("crew_next_party").assertExists()

        compose.runOnIdle { now.longValue = start }
        val row = compose.onNode(hasTestTag(attendedTag) and hasAnyAncestor(sameDayGroup)).performScrollTo().assertIsDisplayed()
        row.assertHeightIsAtLeast(48.dp).assertTextContains(attended.meetingLabel)
        compose.onNodeWithTag("crew_next_party").assertDoesNotExist()
        compose.onNodeWithTag("party_${cancelled.id}").assertDoesNotExist()
        compose.onNodeWithTag("party_${nonMemberParty.id}").assertDoesNotExist()
        row.performClick()
        compose.onNodeWithText(attended.meetingLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("open_party_chat").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { now.longValue = midnight }
        compose.onNodeWithTag("party_detail").assertIsDisplayed()
        compose.onNodeWithTag("back_party").performClick()
        compose.onNode(sameDayGroup).assertDoesNotExist()
        compose.onNodeWithTag(attendedTag).assertDoesNotExist()
        compose.onNodeWithTag("crew_past_parties").performScrollTo().performClick()
        compose.onNodeWithTag(attendedTag).performScrollTo().assertIsDisplayed()
    }

    @Test fun openPartyRegistrationClosesAtTheExactScheduledTimeAndRejectsAStaleTap() {
        val startsAt = 1_800_000_000_137L
        val now = mutableLongStateOf(startsAt - 5_000)
        val upcoming = party.copy(startsAtMillis = startsAt)
        val state = mutableStateOf(AppState(signedIn = true, communityUid = "runner", serverConnected = true,
            crews = listOf(crew.copy(joined = true)), parties = listOf(upcoming)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent {
            CompositionLocalProvider(LocalPartyWallClock provides { now.longValue }) {
                ViewportBox(Viewport()) { RunmoniTheme { PartyDialog(state.value, upcoming, actions) {} } }
            }
        }
        val join = compose.onNodeWithTag("join_party_${upcoming.id}").performScrollTo().assertIsEnabled()
        val staleTap = requireNotNull(join.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            now.longValue = startsAt
            staleTap()
            assertTrue(actions.joinedParties.isEmpty())
        }
        join.assertIsNotEnabled()
        compose.onNodeWithTag("party_registration_closed").assertTextEquals("참가 신청 시간이 지났어요.")

        compose.runOnIdle { state.value = state.value.copy(parties = listOf(upcoming.copy(startsAtMillis = startsAt + 60_000))) }
        compose.onNodeWithTag("party_registration_closed").assertDoesNotExist()
        join.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(upcoming.id), actions.joinedParties) }
    }

    @Test fun connectingAProfileAfterThePartyDeadlineDoesNotSubmitThePendingRegistration() {
        val startsAt = 1_800_000_000_137L
        val now = mutableLongStateOf(startsAt - 5_000)
        val upcoming = party.copy(startsAtMillis = startsAt)
        val state = mutableStateOf(AppState(serverConnected = true, communityBackend = CommunityBackend.FIREBASE,
            crews = listOf(crew), parties = listOf(upcoming)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent {
            CompositionLocalProvider(LocalPartyWallClock provides { now.longValue }) {
                ViewportBox(Viewport()) { RunmoniTheme {
                    CommunityRoomsScreen(state.value, actions, initialCrewId = crew.id, initialPartyId = upcoming.id)
                } }
            }
        }
        val join = compose.onNodeWithTag("join_party_${upcoming.id}").performScrollTo().assertIsEnabled()
        join.performClick()
        compose.onNodeWithTag("profile_name").assertExists()
        compose.runOnIdle {
            now.longValue = startsAt
            state.value = state.value.copy(signedIn = true, communityUid = "runner")
        }
        compose.onNodeWithTag("party_detail").assertIsDisplayed()
        join.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertTrue(actions.joinedCrews.isEmpty()); assertTrue(actions.joinedParties.isEmpty()) }
    }

    @Test fun failedCrewCreationKeepsDraftAndSuccessOpensCreatedCrew() {
        val state = mutableStateOf(AppState(signedIn = true, serverConnected = true))
        var submitted: NewCrew? = null
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun createCrew(input: NewCrew) { submitted = input; state.value = state.value.copy(busy = true) }
        }
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithTag("create_crew").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_create_crew").assertIsNotEnabled()
        compose.onNodeWithTag("crew_name").performTextInput("새로운 러닝 크루")
        compose.onNodeWithTag("crew_description").performTextInput("함께 달리는 공개 모임")
        compose.onNodeWithTag("confirm_create_crew").performClick().assertIsNotEnabled()
        compose.runOnIdle { assertEquals("새로운 러닝 크루", submitted?.name); state.value = state.value.copy(busy = false, error = "테스트 연결 실패") }
        compose.onNodeWithText("확인").performClick()
        compose.onNodeWithTag("crew_name").assertTextContains("새로운 러닝 크루")
        compose.onNodeWithTag("confirm_create_crew").assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(crews = listOf(crew.copy(id = "created", name = submitted!!.name, joined = true, isOwner = true)), lastCreatedCrewId = "created") }
        compose.onNodeWithTag("confirm_create_crew").assertDoesNotExist()
        compose.onNodeWithText("크루장으로 활동 중").assertExists()
        compose.onNodeWithTag("create_party_created").assertIsEnabled()
    }

    @Test fun partyIsCreatedInsideCrewAndJoinedPartyOffersChat() {
        val state = mutableStateOf(AppState(signedIn = true, serverConnected = true, communityBackend = CommunityBackend.FIREBASE,
            crews = listOf(crew.copy(joined = true))))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithTag("create_party").assertDoesNotExist()
        compose.onNodeWithTag("crew_${crew.id}").performScrollTo().performClick()
        compose.onNodeWithTag("create_party_${crew.id}").performScrollTo().performClick()
        compose.onNodeWithTag("party_title").performTextInput("퇴근 후 원격 러닝")
        compose.onNodeWithTag("party_remote").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_create_party").performClick()
        compose.runOnIdle {
            assertEquals(crew.id, actions.createdParties.single().crewId)
            assertEquals(PartyKind.REMOTE, actions.createdParties.single().kind)
            state.value = state.value.copy(parties = listOf(party.copy(joined = true, isOrganizer = true)), lastCreatedPartyId = party.id)
        }
        compose.onNodeWithTag("confirm_create_party").assertDoesNotExist()
        compose.onNodeWithTag("open_party_chat").performScrollTo().assertIsDisplayed()
        capture("rooms-party-dialog-360-100")
    }

    @Test fun crewListDetailsAndCreationStayUsableAt320WithDoubleText() {
        val state = mutableStateOf(AppState(signedIn = true, serverConnected = true, communityBackend = CommunityBackend.FIREBASE,
            crews = listOf(crew.copy(joined = true))))
        compose.setContent { ViewportBox(Viewport(320, 2f)) { RunmoniApp(state.value, RunmoniUiTest.FakeActions(state)) } }
        compose.onNodeWithTag("nav_crew").performClick()
        compose.onNodeWithTag("create_crew").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("create_party").assertDoesNotExist()
        noTextOverflow("rooms list 320 / 2")
        capture("rooms-list-320-200")
        compose.onNodeWithTag("crew_${crew.id}").performScrollTo().performClick()
        compose.onNodeWithTag("create_party_${crew.id}").performScrollTo().assertIsEnabled().assertHeightIsAtLeast(48.dp)
        noTextOverflow("crew room 320 / 2")
        capture("rooms-crew-detail-320-200")
        compose.onNodeWithTag("back_to_rooms").performClick()
        compose.onNodeWithTag("create_crew").performScrollTo().performClick()
        compose.onNodeWithTag("crew_pace").performScrollTo().assertIsDisplayed()
        noTextOverflow("crew creation 320 / 2")
        capture("rooms-create-crew-320-200")
    }
}
