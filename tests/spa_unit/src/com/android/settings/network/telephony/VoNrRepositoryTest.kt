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
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.CarrierConfigManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.spa.testutils.firstWithTimeoutOrNull
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@RunWith(AndroidJUnit4::class)
class VoNrRepositoryTest {

    private val mockTelephonyManager =
        mock<TelephonyManager> { on { createForSubscriptionId(SUB_ID) } doReturn mock }

    private val subs = mock<SubscriptionManager> { on { isActiveSubscriptionId(SUB_ID) } doReturn true }
    private val telecom = mock<TelecomManager>()
    private val radio = mock<StandaloneRadioRepository> {
        on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(true, true, true)
    }

    private val context: Context =
        spy(ApplicationProvider.getApplicationContext()) {
            on { getSystemService(TelephonyManager::class.java) } doReturn mockTelephonyManager
            on { getSystemService(SubscriptionManager::class.java) } doReturn subs
            on { getSystemService(TelecomManager::class.java) } doReturn telecom
        }

    private val mockNrRepository = mock<NrRepository> { on { isNrAvailable(SUB_ID) } doReturn true }

    private val repository = VoNrRepository(context, mockNrRepository, radio)

    @Before
    fun setUp() {
        CarrierConfigRepository.resetForTest()
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_ENABLED_BOOL,
            value = true,
        )
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_SETTING_VISIBILITY_BOOL,
            value = true,
        )
    }

    @Test
    fun isVoNrAvailable_visibleDisable_returnFalse() {
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_SETTING_VISIBILITY_BOOL,
            value = false,
        )

        val available = repository.isVoNrAvailable(SUB_ID)

        assertThat(available).isFalse()
    }

    @Test
    fun isVoNrAvailable_voNrDisabled_returnFalse() {
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_ENABLED_BOOL,
            value = false,
        )

        val available = repository.isVoNrAvailable(SUB_ID)

        assertThat(available).isFalse()
    }

    @Test
    fun isVoNrAvailable_allEnabled_returnTrue() {
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_ENABLED_BOOL,
            value = true,
        )
        CarrierConfigRepository.setBooleanForTest(
            subId = SUB_ID,
            key = CarrierConfigManager.KEY_VONR_SETTING_VISIBILITY_BOOL,
            value = true,
        )

        val available = repository.isVoNrAvailable(SUB_ID)

        assertThat(available).isTrue()
    }

    @Test
    fun isVoNrAvailable_noNr_returnFalse() {
        mockNrRepository.stub { on { isNrAvailable(SUB_ID) } doReturn false }

        val available = repository.isVoNrAvailable(SUB_ID)

        assertThat(available).isFalse()
    }

    @Test
    fun isVoNrEnabledFlow_voNrDisabled() = runBlocking {
        radio.stub { on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(false, true, true) }

        val isVoNrEnabled = repository.isVoNrEnabledFlow(SUB_ID).firstWithTimeoutOrNull()

        assertThat(isVoNrEnabled?.enabled).isFalse()
    }

    @Test
    fun isVoNrEnabledFlow_voNrEnabled() = runBlocking {
        radio.stub { on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(true, true, true) }

        val isVoNrEnabled = repository.isVoNrEnabledFlow(SUB_ID).firstWithTimeoutOrNull()

        assertThat(isVoNrEnabled?.enabled).isTrue()
    }

    @Test
    fun isVoNrEnabledFlow_noPhoneProcess_noCrash() = runBlocking {
        radio.stub { on { readVoice(SUB_ID) } doReturn null }

        val isVoNrEnabled = repository.isVoNrEnabledFlow(SUB_ID).firstWithTimeoutOrNull()

        assertThat(isVoNrEnabled).isNull()
    }

    @Test
    fun setVoNrEnabled(): Unit = runBlocking {
        repository.setVoNrEnabled(SUB_ID, true)

        verify(mockTelephonyManager).setVoNrEnabled(true)
    }

    @Test
    fun setVoNrEnabled_noPhoneProcess_noCrash(): Unit = runBlocking {
        mockTelephonyManager.stub {
            on {
                setVoNrEnabled(any())
            } doThrow IllegalStateException("no Phone")
        }

        repository.setVoNrEnabled(SUB_ID, true)

        verify(mockTelephonyManager).setVoNrEnabled(true)
    }

    @Test
    fun acknowledgedWriteNeedsMatchingModemState() = runBlocking {
        mockTelephonyManager.stub { on { setVoNrEnabled(true) } doReturn TelephonyManager.ENABLE_VONR_SUCCESS }
        radio.stub { on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(false, true, true) }
        assertThat(repository.setVoNrEnabled(SUB_ID, true)).isFalse()
        radio.stub { on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(true, true, true) }
        assertThat(repository.setVoNrEnabled(SUB_ID, true)).isTrue()
    }

    @Test
    fun removedSimAndRevokedCarrierPolicyDoNotWrite() = runBlocking {
        subs.stub { on { isActiveSubscriptionId(SUB_ID) } doReturn false }
        assertThat(repository.setVoNrEnabled(SUB_ID, true)).isFalse()
        subs.stub { on { isActiveSubscriptionId(SUB_ID) } doReturn true }
        CarrierConfigRepository.setBooleanForTest(SUB_ID, CarrierConfigManager.KEY_VONR_ENABLED_BOOL, false)
        assertThat(repository.setVoNrEnabled(SUB_ID, true)).isFalse()
        verify(mockTelephonyManager, never()).setVoNrEnabled(any())
    }

    @Test
    fun disabledStandaloneChoiceBlocksVoNrWrite() = runBlocking {
        radio.stub { on { readVoice(SUB_ID) } doReturn StandaloneRadioRepository.Voice(true, false, true) }
        assertThat(repository.setVoNrEnabled(SUB_ID, false)).isFalse()
        verify(mockTelephonyManager, never()).setVoNrEnabled(any())
    }

    private companion object {
        const val SUB_ID = 1
    }
}