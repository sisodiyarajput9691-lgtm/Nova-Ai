package com.example.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale

data class ResolvedContact(
    val displayName: String,
    val phoneNumber: String,
    val label: String = "",
)

object ContactsHelper {

    fun searchContacts(context: Context, query: String): List<ResolvedContact> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        // Direct phone number input
        val digits = trimmed.filter { it.isDigit() || it == '+' }
        if (digits.length >= 6 && trimmed.none { it.isLetter() }) {
            return listOf(ResolvedContact(displayName = trimmed, phoneNumber = digits, label = "Number"))
        }

        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return emptyList()

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
        )

        val lowerQuery = trimmed.lowercase(Locale.ROOT)
        val exact = mutableListOf<ResolvedContact>()
        val partial = mutableListOf<ResolvedContact>()
        val seenNumbers = mutableSetOf<String>()

        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$trimmed%"),
                null,
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val rawNum = cursor.getString(numIdx)?.trim().orEmpty()
                    val clean = rawNum.filter { it.isDigit() || it == '+' }
                    if (name.isEmpty() || clean.isEmpty()) continue
                    val dedupeKey = clean.takeLast(10)
                    if (!seenNumbers.add(dedupeKey)) continue

                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        cursor.getInt(typeIdx),
                        cursor.getString(labelIdx),
                    )?.toString().orEmpty()

                    val contact = ResolvedContact(name, clean, typeLabel)
                    if (name.lowercase(Locale.ROOT) == lowerQuery) {
                        exact.add(contact)
                    } else {
                        partial.add(contact)
                    }
                }
            }
        }
        return if (exact.isNotEmpty()) exact else partial.take(6)
    }

    fun lookupDisplayNameByNumber(context: Context, number: String): String? {
        val clean = number.filter { it.isDigit() || it == '+' }
        if (clean.length < 4) return null
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        return runCatching {
            val uri = android.net.Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(clean),
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}
