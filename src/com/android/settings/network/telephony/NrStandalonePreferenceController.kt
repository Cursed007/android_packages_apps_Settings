/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.network.telephony

import android.content.Context
import android.telephony.SubscriptionManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settings.R
import com.android.settings.spa.preference.ComposePreferenceController
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class NrStandalonePreferenceController(context: Context, key: String) :
        ComposePreferenceController(context, key) {
    private val repository = StandaloneRadioRepository(context)
    private val callState = CallStateRepository(context)
    private val airplaneMode = AirplaneModeRepository(context)
    private var subId by mutableIntStateOf(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

    fun init(subId: Int) { this.subId = subId }

    override fun getAvailabilityStatus() =
        if (repository.isAvailable(subId)) AVAILABLE else CONDITIONALLY_UNAVAILABLE

    @Composable override fun Content() {
        key(subId) {
            RadioPreference(
                title = stringResource(R.string.nr_standalone_title), subId = subId,
                state = { id -> repository.modeFlow(id).map { state -> state?.let {
                    RadioChoice(it.allowed, if (it.enabled) R.string.nr_standalone_enabled
                        else R.string.nr_standalone_disabled)
                } } }, update = repository::setAllowed, callState = callState, airplaneMode = airplaneMode,
            )
        }
    }
}

internal data class RadioChoice(val allowed: Boolean, val summary: Int, val changeable: Boolean = true)

@Composable
internal fun RadioPreference(
    title: String, subId: Int, state: (Int) -> Flow<RadioChoice?>,
    update: suspend (Int, Boolean) -> Boolean,
    callState: CallStateRepository, airplaneMode: AirplaneModeRepository,
) {
    val inCall by remember { callState.isInCallFlow() }.collectAsStateWithLifecycle(true)
    val airplane by remember { airplaneMode.airplaneModeChangedFlow() }.collectAsStateWithLifecycle(true)
    var revision by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf(false) }
    var rejected by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    key(revision, inCall, airplane) {
        val choice by remember { state(subId) }.collectAsStateWithLifecycle(null)
        val description = stringResource(choice?.summary ?: R.string.nr_radio_unavailable)
        val summary = if (rejected) stringResource(R.string.nr_radio_change_failed, description) else description
        SwitchPreference(object : SwitchPreferenceModel {
            override val title = title
            override val summary = { summary }
            override val checked = { choice?.allowed }
            override val changeable = { choice?.changeable == true && !pending && !inCall && !airplane }
            override val onCheckedChange: (Boolean) -> Unit = { allowed ->
                if (choice?.changeable == true && !pending && !inCall && !airplane) {
                    pending = true
                    scope.launch {
                        try { rejected = !update(subId, allowed) }
                        finally { revision++; pending = false }
                    }
                }
            }
        })
    }
}
