package com.oppzippy.openscq30.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.oppzippy.openscq30.android.IntentFactory
import com.oppzippy.openscq30.features.soundcoredevice.service.DeviceService
import com.oppzippy.openscq30.test.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Rule
import org.junit.Test

class OpenSCQ30RootViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun clearingViewModelUnbindsWithoutStoppingHeadsetService() {
        val application = mockk<Application>(relaxed = true)
        val serviceIntent = mockk<Intent>(relaxed = true)
        val intentFactory = mockk<IntentFactory>()
        every { intentFactory(application, DeviceService::class.java) } returns serviceIntent
        every { application.bindService(serviceIntent, any(), 0) } returns true

        val store = ViewModelStore()
        val factory = viewModelFactory {
            initializer {
                OpenSCQ30RootViewModel(
                    session = mockk(),
                    application = application,
                    intentFactory = intentFactory,
                    quickPresetSlotDao = mockk(),
                    featuredSettingSlotDao = mockk(),
                    legacyEqualizerProfileDao = mockk(),
                    version2BreakingChangesMessage = mockk(),
                )
            }
        }
        val viewModel = ViewModelProvider.create(store, factory)[OpenSCQ30RootViewModel::class]
        viewModel.selectDevice("00:00:00:00:00:00")
        store.clear()

        verify(exactly = 1) { application.unbindService(any()) }
        verify(exactly = 0) { application.stopService(any()) }
    }
}
