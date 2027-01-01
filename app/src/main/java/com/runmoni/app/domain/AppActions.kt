package com.runmoni.app.domain

interface AppActions {
    fun prepareHomeConditions() {}
    fun refreshWeather() {}
    fun locateExplore() {}
    fun setDiscoveryVisible(visible: Boolean) {}
    fun setDiscoveryBounds(bounds: RouteMapBounds) {}
    fun refreshRunners() {}
    fun checkNickname(name: String) {}
    fun confirmLocationScope(runId: String, adultConfirmed: Boolean, requestNonce: Long, once: Boolean) =
        confirmPublicLocation(runId, adultConfirmed, requestNonce)
    fun confirmPublicLocation(runId: String, adultConfirmed: Boolean, requestNonce: Long) {}
    fun dismissSharingConsent(requestNonce: Long) {}
    fun startEntryGoogleSignIn() {}
    fun continueAsGuest() {}
    fun openRunNotificationSettings() {}
    fun addRunWidget() {}
    fun consumeRunNavigation(token: Long) {}
    fun planIndoor(goal: RunGoal?, interval: RunIntervalPlan?, open: Boolean = true) {}
    suspend fun indoor(command: IndoorCommand): Boolean = false
    fun planTurn(plan: TurnPlan?) {}
    suspend fun turnRoute(id: String): RunRecord? = null
    fun startRun()
    fun pauseRun()
    fun resumeRun()
    fun finishRun()
    fun finishRun(expectedRunId: String) { finishRun() }
    fun recoverRun()
    fun retryRunPersistence() {}
    fun openLocationSettings()
    fun openAppPermissionSettings()
    fun dismissError()
    fun setAutoPause(enabled: Boolean)
    fun setVoiceGuidance(enabled: Boolean)
    fun setLapPaceGuidance(enabled: Boolean) {}
    fun setLapVibration(enabled: Boolean) {}
    fun prepareParty(goal: RunGoal, partyId: String? = null) {}
    fun restorePreParty() {}
    fun setRunGoal(goal: RunGoal?) {}
    fun planOutdoor(plan: OutdoorTraining?) {}
    fun setRunInterval(interval: RunIntervalPlan?) {}
    fun saveRunTraining(preset: RunTrainingPreset) {}
    fun loadRunTraining(preset: RunTrainingPreset) {}
    fun removeRunTraining(preset: RunTrainingPreset) {}
    suspend fun prepareTrainingAgain(record: RunRecord, isCurrent: () -> Boolean): Boolean = false
    fun setPublicLocation(enabled: Boolean)
    fun saveUnifiedProfile(name: String, expectedUid: String) { updateProfile(name) }
    fun saveUnifiedProfile(name: String, expectedUid: String, expectedBackend: CommunityBackend) { saveUnifiedProfile(name, expectedUid) }
    fun connectUnifiedProfile(name: String, expectedUid: String, expectedBackend: CommunityBackend) { connectCommunity(name) }
    fun updateProfile(name: String)
    fun setAvatarGender(gender: AvatarGender) {}
    fun setRunningKitColor(region: RunningKitRegion, color: Int) {}
    fun equipItem(slot: String, variant: Int)
    fun equipOutfit(costume: Int, headwear: Int, eyewear: Int) {
        equipItem("costume", costume)
        equipItem("headwear", headwear)
        equipItem("eyewear", eyewear)
    }
    fun buyItem(slot: String, variant: Int)
    fun deleteRun(id: String)
    suspend fun saveRunReflection(id: String, reflection: RunReflection?): Boolean = false
    fun exportRun(id: String)
    fun exportProtectedRun(id: String, radius: Int, expected: List<List<TrackPoint>>) {}
    fun canShareRun(record: RunRecord): Boolean = false
    fun canShareRunVideo(record: RunRecord, avatar: AvatarStyle): Boolean = canShareRun(record)
    fun configureServer(url: String)
    fun signIn(inviteCode: String, name: String)
    fun connectCommunity(name: String)
    fun signOut()
    fun signInGoogle()
    fun linkCommunityGoogle() {}
    fun restoreCommunityGoogle() {}
    fun signOutGoogle()
    fun checkRoomConnection() {}
    fun checkGoogleSession() {}
    fun setPhoneCheck(check: PhoneCheck, confirmed: Boolean) {}
    fun shareDeviceChecks() {}
    fun useFirebaseCommunity() {}
    fun loadCrewMembers(id: String) {}
    fun loadCrewParties(id: String) {}
    fun backupCloudRun(runId: String, expectedUid: String)
    fun refreshCloudSummaries(expectedUid: String)
    fun deleteCloudSummary(runId: String, expectedUid: String)
    fun refreshCommunity()
    fun createCrew(input: NewCrew)
    fun joinCrew(id: String)
    fun leaveCrew(id: String)
    fun setCrewDj(crewId: String, memberId: String, enabled: Boolean)
    fun createParty(input: NewParty)
    fun joinParty(id: String)
    fun leaveParty(id: String)
    fun cancelParty(id: String)
    fun deleteParty(id: String) { cancelParty(id) }
    fun openChat(roomId: String, title: String)
    fun closeChat()
    suspend fun sendMessage(roomId: String, account: String, backend: CommunityBackend, body: String, notice: Boolean): Boolean
    fun connectVoice(roomId: String)
    fun disconnectVoice()
    fun setMicrophone(enabled: Boolean)
    fun setVoiceVolume(value: Float)
    fun setMusicVolume(value: Float)
    fun selectMusicFile()
    fun shareExternalMusic(packageName: String)
    fun stopMusic()
}
