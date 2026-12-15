package com.example.personal_management_app.ui.screen.reminder

import android.content.Context
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.entities.ReminderRepeat
import com.example.personal_management_app.data.repositories.PanelUserMetaRepository
import com.example.personal_management_app.ui.components.note.DEFAULT_PANEL_NAME
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.extractPlainText
import com.example.personal_management_app.ui.components.note.flattenBlocks
import com.example.personal_management_app.ui.components.note.getNotePlainText
import com.example.personal_management_app.ui.components.note.loadNoteContent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderScheduler @Inject constructor(
    private val alarmManager: ReminderAlarmManager,
    private val panelUserMetaRepository: PanelUserMetaRepository,
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PANEL_DELIMITER = "::panel::"

        fun panelAlarmId(noteId: String, panelId: String): String = "$noteId$PANEL_DELIMITER$panelId"

        fun parsePanelAlarmId(alarmId: String): Pair<String, String>? {
            val idx = alarmId.indexOf(PANEL_DELIMITER)
            if (idx <= 0) return null
            val noteId = alarmId.substring(0, idx)
            val panelId = alarmId.substring(idx + PANEL_DELIMITER.length)
            return if (noteId.isNotBlank() && panelId.isNotBlank()) noteId to panelId else null
        }
    }

    fun sync(notes: List<NoteEntity>) {
        notes.forEach(::apply)
    }

    fun apply(note: NoteEntity) {
        val reminder = note.reminder
        if (reminder == null || note.archivedAt != null || note.deletedAt != null) {
            alarmManager.cancelAlarm(context, note.id)
        } else {
            val trigger = nextTrigger(reminder)
            if (trigger == null) {
                alarmManager.cancelAlarm(context, note.id)
            } else {
                val plainDescription = getNotePlainText(note.content).ifBlank {
                    "Bạn có một lời nhắc ghi chú"
                }
                alarmManager.schedule(
                    context,
                    note.id,
                    note.title.ifBlank { "Nhắc nhở" },
                    plainDescription,
                    trigger
                )
            }
        }
        syncPanelRemindersForNote(note)
    }

    fun syncPanelRemindersForNote(note: NoteEntity) {
        val metas = panelUserMetaRepository.getByNote(note.id)
        if (metas.isEmpty()) return
        val panelsById = loadNoteContent(note.content)
            .flattenBlocks()
            .filterIsInstance<NoteBlock.ModelBox>()
            .associateBy { it.id }

        for (meta in metas) {
            val panel = panelsById[meta.panelId]
            val reminder = meta.reminder
            if (panel == null || reminder == null || note.archivedAt != null || note.deletedAt != null) {
                cancelPanelReminder(note.id, meta.panelId)
            } else {
                applyPanelReminder(
                    noteId = note.id,
                    noteTitle = note.title,
                    panel = panel,
                    reminder = reminder
                )
            }
        }
    }

    fun applyPanelReminder(
        noteId: String,
        noteTitle: String,
        panel: NoteBlock.ModelBox,
        reminder: NoteReminder?
    ) {
        val alarmId = panelAlarmId(noteId, panel.id)
        if (reminder == null) {
            alarmManager.cancelAlarm(context, alarmId)
            return
        }
        val trigger = nextTrigger(reminder) ?: run {
            alarmManager.cancelAlarm(context, alarmId)
            return
        }
        val panelName = panel.name.ifBlank { DEFAULT_PANEL_NAME }
        val title = if (noteTitle.isNotBlank()) "$panelName — $noteTitle" else panelName
        val description = panel.extractPlainText().ifBlank { "Bạn có một lời nhắc bảng" }
        alarmManager.schedule(context, alarmId, title, description, trigger)
    }

    fun cancelPanelReminder(noteId: String, panelId: String) {
        alarmManager.cancelAlarm(context, panelAlarmId(noteId, panelId))
    }

    fun cancel(noteId: String) {
        alarmManager.cancelAlarm(context, noteId)
    }

    fun nextAfterFired(reminder: NoteReminder): Long? {
        if (reminder.repeat == ReminderRepeat.Once) return null
        return advance(reminder.atMillis, reminder.repeat, System.currentTimeMillis())
    }

    private fun nextTrigger(reminder: NoteReminder): Long? {
        val now = System.currentTimeMillis()
        if (reminder.atMillis > now) return reminder.atMillis
        if (reminder.repeat == ReminderRepeat.Once) return null
        return advance(reminder.atMillis, reminder.repeat, now)
    }

    private fun advance(atMillis: Long, repeat: ReminderRepeat, now: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = atMillis }
        do {
            when (repeat) {
                ReminderRepeat.Daily -> calendar.add(Calendar.DAY_OF_YEAR, 1)
                ReminderRepeat.Weekly -> calendar.add(Calendar.WEEK_OF_YEAR, 1)
                ReminderRepeat.Monthly -> calendar.add(Calendar.MONTH, 1)
                ReminderRepeat.Once -> return calendar.timeInMillis
            }
        } while (calendar.timeInMillis <= now)
        return calendar.timeInMillis
    }
}
