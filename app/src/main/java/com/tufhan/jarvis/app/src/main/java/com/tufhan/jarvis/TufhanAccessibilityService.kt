package com.tufhan.jarvis

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class TufhanAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen changes observe karega.
        // Bina confirmation koi message send nahi karega.
    }

    override fun onInterrupt() {
    }
}
