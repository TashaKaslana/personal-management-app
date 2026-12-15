package com.example.personal_management_app.ui.screen.reminder

import android.content.Context
import com.example.personal_management_app.data.entities.NoteEntity
import com.example.personal_management_app.data.entities.NoteReminder
import com.example.personal_management_app.data.entities.ReminderRepeat
import com.example.personal_management_app.ui.components.note.NoteBlock
import com.example.personal_management_app.ui.components.note.flattenBlocks
import com.example.personal_management_app.ui.components.note.getNotePlainText
import com.example.personal_management_app.ui.components.note.loadNoteContent
import com.example.personal_management_app.ui.components.note.saveNoteContent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderScheduler @Inject constructor(
    private val alarmManager: ReminderAlarmManager,
    @ApplicationContext private val context: Context
) {
    // Lưu lại các panelId đã từng đặt lịch theo từng noteId để tự hủy khi panel bị xóa
    private val scheduledPanelIdsByNote = ConcurrentHashMap<String, Set<String>>()

    fun sync(notes: List<NoteEntity>) {
        notes.forEach(::apply)
    }

    fun apply(note: NoteEntity) {
        val isInactive = note.archivedAt != null || note.deletedAt != null

        // 1. Xử lý nhắc nhở của Note chính
        val reminder = note.reminder
        if (reminder == null || isInactive) {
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

        // 2. Xử lý nhắc nhở riêng của từng Panel bên trong Note
        val panels = loadNoteContent(note.content)
            .flattenBlocks()
            .filterIsInstance<NoteBlock.ModelBox>()

        val previousPanelIds = scheduledPanelIdsByNote[note.id].orEmpty()
        val currentPanelIds = panels.map { it.id }.toSet()

        // Hủy các panel đã bị xóa khỏi ghi chú
        (previousPanelIds - currentPanelIds).forEach { removedPanelId ->
            alarmManager.cancelAlarm(context, panelAlarmId(note.id, removedPanelId))
        }

        val activePanelIds = mutableSetOf<String>()
        for (panel in panels) {
            val panelReminder = panel.reminder
            if (panelReminder == null || isInactive) {
                alarmManager.cancelAlarm(context, panelAlarmId(note.id, panel.id))
            } else {
                val trigger = nextTrigger(panelReminder)
                if (trigger == null) {
                    alarmManager.cancelAlarm(context, panelAlarmId(note.id, panel.id))
                } else {
                    activePanelIds.add(panel.id)
                    val title = panel.title.ifBlank {
                        note.title.ifBlank { "Nhắc nhở Panel" }
                    }
                    val body = getNotePlainText(saveNoteContent(panel.blocks)).ifBlank {
                        "Nhắc nhở từ panel trong ghi chú \"${note.title.ifBlank { "Untitled" }}\""
                    }
                    alarmManager.schedule(
                        context,
                        panelAlarmId(note.id, panel.id),
                        title,
                        body,
                        trigger
                    )
                }
            }
        }

        if (activePanelIds.isEmpty()) {
            scheduledPanelIdsByNote.remove(note.id)
        } else {
            scheduledPanelIdsByNote[note.id] = activePanelIds
        }
    }

    fun schedulePanelNow(
        noteId: String,
        noteTitle: String,
        panel: NoteBlock.ModelBox,
        reminder: NoteReminder
    ) {
        val trigger = nextTrigger(reminder) ?: return
        val title = panel.title.ifBlank {
            noteTitle.ifBlank { "Nhắc nhở Panel" }
        }
        val body = getNotePlainText(saveNoteContent(panel.blocks)).ifBlank {
            "Nhắc nhở từ panel trong ghi chú \"${noteTitle.ifBlank { "Untitled" }}\""
        }
        alarmManager.schedule(
            context,
            panelAlarmId(noteId, panel.id),
            title,
            body,
            trigger
        )
        scheduledPanelIdsByNote.compute(noteId) { _, existing ->
            (existing ?: emptySet()) + panel.id
        }
    }

    fun cancelPanel(noteId: String, panelId: String) {
        alarmManager.cancelAlarm(context, panelAlarmId(noteId, panelId))
        scheduledPanelIdsByNote.computeIfPresent(noteId) { _, existing ->
            (existing - panelId).takeIf { it.isNotEmpty() }
        }
    }

    fun cancel(noteId: String) {
        alarmManager.cancelAlarm(context, noteId)
        scheduledPanelIdsByNote.remove(noteId)?.forEach { panelId ->
            alarmManager.cancelAlarm(context, panelAlarmId(noteId, panelId))
        }
    }

    fun nextAfterFired(reminder: NoteReminder): Long? {
        if (reminder.repeat == ReminderRepeat.Once) return null
        return advance(reminder.atMillis, reminder.repeat, System.currentTimeMillis())
    }

    private fun panelAlarmId(noteId: String, panelId: String): String =
        "$noteId::panel::$panelId"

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