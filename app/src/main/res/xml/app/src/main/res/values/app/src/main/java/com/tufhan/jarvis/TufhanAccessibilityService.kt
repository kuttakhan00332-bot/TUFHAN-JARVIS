package com.tufhan.jarvis

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TufhanAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen changes ko observe karega.
        // Koi message apne aap send nahi karega.
    }

    override fun onInterrupt() {
        // Service interrupt hone par.
    }
}
