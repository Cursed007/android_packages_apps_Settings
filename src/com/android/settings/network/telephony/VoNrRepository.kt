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
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class VoNrRepository(
    private val context: Context,
    private val nrRepository: NrRepository = NrRepository(context),
    private val radio: StandaloneRadioRepository = StandaloneRadioRepository(context),
) {
    private val carrierConfigRepository = CarrierConfigRepository(context)

    fun isVoNrAvailable(subId: Int): Boolean {
        if (!nrRepository.isNrAvailable(subId)) return false
        data class Config(val isVoNrEnabled: Boolean, val isVoNrSettingVisibility: Boolean)

        val carrierConfig =
            carrierConfigRepository.transformConfig(subId) {
                Config(
                    isVoNrEnabled = getBoolean(CarrierConfigManager.KEY_VONR_ENABLED_BOOL),
                    isVoNrSettingVisibility =
                    getBoolean(CarrierConfigManager.KEY_VONR_SETTING_VISIBILITY_BOOL),
                )
            }
        return carrierConfig.isVoNrEnabled && carrierConfig.isVoNrSettingVisibility
    }

    fun isVoNrEnabledFlow(subId: Int): Flow<StandaloneRadioRepository.Voice?> =
        context.subscriptionsChangedFlow()
            .map { radio.readVoice(subId) }
            .conflate()
            .flowOn(Dispatchers.IO)

    suspend fun setVoNrEnabled(subId: Int, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!SubscriptionManager.isUsableSubscriptionId(subId) || !isVoNrAvailable(subId) ||
            context.getSystemService(SubscriptionManager::class.java)?.isActiveSubscriptionId(subId) != true ||
            context.getSystemService(TelecomManager::class.java)?.isInCall != false ||
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0) {
            return@withContext false
        }
        if (radio.readVoice(subId)?.changeable != true) return@withContext false
        try {
            val result = context.telephonyManager(subId).setVoNrEnabled(enabled)
            result == TelephonyManager.ENABLE_VONR_SUCCESS && radio.readVoice(subId)?.enabled == enabled
        } catch (e: IllegalStateException) {
            Log.w(TAG, "VoNR radio unavailable for subscription $subId", e)
            false
        }
    }

    private companion object {
        private const val TAG = "VoNrRepository"
    }
}