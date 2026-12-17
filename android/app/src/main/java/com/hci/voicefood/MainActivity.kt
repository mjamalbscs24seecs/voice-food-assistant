package com.hci.voicefood

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.hci.voicefood.ui.App
import com.hci.voicefood.ui.AppViewModel

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.onMicPressed() else vm.onMicPermissionDenied()
    }

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.any { it }) vm.refreshLocation() else vm.onLocationPermissionDenied()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Ask for the microphone permission only when the user first presses the mic.
        vm.needsMicPermission = {
            val missing = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            if (missing) micPermission.launch(Manifest.permission.RECORD_AUDIO)
            missing
        }
        // Location is used for "near me" searches and the delivery address.
        vm.needsLocationPermission = {
            val missing = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            if (missing) {
                locationPermission.launch(
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
                )
            }
            missing
        }
        if (savedInstanceState == null) vm.refreshLocation()
        setContent { App(vm) }
    }

    override fun onDestroy() {
        vm.needsMicPermission = null
        vm.needsLocationPermission = null
        super.onDestroy()
    }

    /** Counts every finger press for the usability study (only while a study task is running). */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) vm.onScreenTouch()
        return super.dispatchTouchEvent(ev)
    }
}
