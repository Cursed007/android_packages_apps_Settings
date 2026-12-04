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
import android.net.Uri
import android.os.Bundle
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class StandaloneRadioRepository(private val context: Context) {
    data class Voice(val enabled: Boolean, val changeable: Boolean, val n1Known: Boolean)
    data class Mode(val allowed: Boolean, val enabled: Boolean)

    fun isAvailable(subId: Int): Boolean {
        if (!SubscriptionManager.isUsableSubscriptionId(subId)) return false
        val manager = context.getSystemService(CarrierConfigManager::class.java) ?: return false
        val config = manager.getConfigForSubId(subId) ?: return false
        return CarrierConfigManager.isConfigForIdentifiedCarrier(config) &&
            config.getBoolean("carrier_sa_mode_available_bool", false) &&
            subId == SubscriptionManager.getDefaultDataSubscriptionId() &&
            config.getIntArray(CarrierConfigManager.KEY_CARRIER_NR_AVAILABILITIES_INT_ARRAY)
                ?.contains(CarrierConfigManager.CARRIER_NR_AVAILABILITY_SA) == true
    }

    private fun call(subId: Int, method: String, allowed: Boolean? = null): Bundle? {
        val args = Bundle().apply {
            putInt("subId", subId)
            if (allowed != null) putBoolean("allowed", allowed)
        }
        return try {
            context.contentResolver.call(URI, method, null, args)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Radio service unavailable", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Radio provider unavailable", e)
            null
        }
    }

    fun readVoice(subId: Int): Voice? = call(subId, "readVoNr")
        ?.takeIf { it.containsKey("enabled") && it.containsKey("changeable") }
        ?.let { Voice(it.getBoolean("enabled"), it.getBoolean("changeable"), it.getBoolean("n1Known")) }

    fun modeFlow(subId: Int) = context.subscriptionsChangedFlow().map {
        val result = call(subId, "readSa")
        if (result != null && result.containsKey("allowed") && result.containsKey("enabled"))
            Mode(result.getBoolean("allowed"), result.getBoolean("enabled")) else null
    }.flowOn(Dispatchers.IO)

    suspend fun setAllowed(subId: Int, allowed: Boolean): Boolean = withContext(Dispatchers.IO) {
        call(subId, "setSa", allowed)?.getBoolean("accepted") == true
    }

    private companion object {
        const val TAG = "StandaloneRadio"
        val URI: Uri = Uri.parse("content://com.android.phone.standalone_radio")
    }
}
