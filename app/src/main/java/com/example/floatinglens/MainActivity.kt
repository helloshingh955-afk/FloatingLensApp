package com.example.floatinglens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.widget.Toast

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (isAccessibilityEnabled()) {
            // Agar button close kar diya tha, toh wapas dikha dega
            sendBroadcast(Intent("com.example.floatinglens.SHOW_BUTTON").setPackage(packageName))
            finish()
        } else {
            Toast.makeText(
                this,
                "Downloaded apps me jaakar 'Floating Lens' ko ON karein",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            finish()
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = "$packageName/${LensAccessibilityService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }
}
