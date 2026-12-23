package com.tufhan.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.text.Transliterator
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.Toast

object WhatsAppHelper {

    private val command = Regex(
        "^(.*?)\\s+(?:ko|को)\\s+(?:(?:whatsapp|व्हाट्सएप|व्हाट्सऐप)\\s+(?:par|पर)\\s+)?" +
        "(?:message|msg|मैसेज|मेसेज)\\s*(?:(?:send|karo|bhejo|करो|भेजो)\\s*)*(?:(?:ki|कि)\\s+)?(.+)$",
        RegexOption.IGNORE_CASE
    )

    private fun key(name: String): String {
        var s = name.trim()
        if (Build.VERSION.SDK_INT >= 29) {
            s = Transliterator.getInstance("Devanagari-Latin; Latin-ASCII").transliterate(s)
        }
        return s.lowercase().split(Regex("\\s+"))
            .joinToString(" ") { it.replace("aa", "a").removeSuffix("a") }
    }

    private fun toast(activity: Activity, text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    fun handle(activity: Activity, spoken: String): Boolean {
        val match = command.find(spoken.trim()) ?: return false

        if (activity.checkSelfPermission(Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            activity.requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1002)
            toast(activity, "Contacts allow karke dobara boliye")
            return true
        }

        val wanted = key(match.groupValues[1])
        val numbers = mutableSetOf<String>()

        activity.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (key(c.getString(0) ?: "") != wanted) continue
                var n = (c.getString(1) ?: "").filter { it in '0'..'9' }
                n = when {
                    n.startsWith("00") -> n.drop(2)
                    n.length == 10 && n.startsWith("05") -> "971" + n.drop(1)
                    n.startsWith("0") -> "91" + n.drop(1)
                    n.length == 10 -> "91" + n
                    else -> n
                }
                numbers.add(n)
            }
        }

        if (numbers.size != 1) {
            toast(activity, "Is naam ka ek saaf number nahi mila: ${match.groupValues[1]}")
            return true
        }

        val link = "https://wa.me/${numbers.first()}?text=" + Uri.encode(match.groupValues[2])
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage("com.whatsapp")
            )
        } catch (_: Exception) {
            toast(activity, "WhatsApp nahi khula")
        }
        return true
    }
}
