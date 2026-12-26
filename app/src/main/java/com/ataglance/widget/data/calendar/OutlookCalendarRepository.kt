package com.ataglance.widget.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.ataglance.widget.domain.MeetingLinkExtractor
import com.ataglance.widget.model.CalendarEventItem
import com.ataglance.widget.model.WidgetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class OutlookCalendarRepository(private val context: Context) {

    suspend fun fetchNextEvent(
        settings: WidgetSettings,
        nowEpochMs: Long = System.currentTimeMillis()
    ): CalendarEventItem? = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@withContext null

        val windowEndMs = nowEpochMs + 24 * 60 * 60 * 1000L
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, nowEpochMs - 15 * 60 * 1000L)
        ContentUris.appendId(builder, windowEndMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME
        )

        val candidates = mutableListOf<CalendarEventItem>()
        runCatching {
            context.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val idxTitle = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val idxBegin = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val idxEnd = cursor.getColumnIndex(CalendarContract.Instances.END)
                val idxAllDay = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val idxLoc = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val idxDesc = cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                val idxAcctType = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_TYPE)
                val idxAcctName = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
                val idxCalName = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val isAllDay = idxAllDay >= 0 && cursor.getInt(idxAllDay) == 1
                    if (isAllDay) continue

                    val endMs = if (idxEnd >= 0) cursor.getLong(idxEnd) else 0L
                    if (endMs <= nowEpochMs) continue

                    val acctType = if (idxAcctType >= 0) cursor.getString(idxAcctType).orEmpty() else ""
                    val acctName = if (idxAcctName >= 0) cursor.getString(idxAcctName).orEmpty() else ""
                    val calName = if (idxCalName >= 0) cursor.getString(idxCalName).orEmpty() else ""

                    val isOutlookAccount = isOutlookCalendar(acctType, acctName, calName)
                    if (settings.outlookOnlyCalendarFilter && !isOutlookAccount) {
                        continue
                    }

                    val title = if (idxTitle >= 0) cursor.getString(idxTitle).orEmpty().trim() else ""
                    if (title.isBlank()) continue

                    val id = if (idxId >= 0) cursor.getLong(idxId).toString() else title
                    val beginMs = if (idxBegin >= 0) cursor.getLong(idxBegin) else 0L
                    val location = if (idxLoc >= 0) cursor.getString(idxLoc).orEmpty() else ""
                    val description = if (idxDesc >= 0) cursor.getString(idxDesc).orEmpty() else ""

                    candidates += CalendarEventItem(
                        id = id,
                        title = title,
                        startEpochMs = beginMs,
                        endEpochMs = endMs,
                        location = location,
                        joinUrl = MeetingLinkExtractor.extract(location, description),
                        source = if (isOutlookAccount) "Outlook" else calName.ifBlank { "Calendar" }
                    )
                }
            }
        }

        return@withContext candidates.firstOrNull()
    }

    private fun isOutlookCalendar(accountType: String, accountName: String, calendarName: String): Boolean {
        val combined = "$accountType $accountName $calendarName".lowercase()
        return combined.contains("outlook") ||
            combined.contains("exchange") ||
            combined.contains("microsoft") ||
            combined.contains("office365") ||
            combined.contains("hotmail") ||
            combined.contains("live.com")
    }
}
