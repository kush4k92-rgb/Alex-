package com.example.core.sessions

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local session history store persisted cleanly in SharedPreferences as JSON.
 * Ready to swap for Room or cloud sync in V2.0 without modifying UI code.
 */
class SessionRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _sessions = MutableStateFlow(loadSessions())
    val sessions: StateFlow<List<SessionRecord>> = _sessions.asStateFlow()

    fun saveSession(record: SessionRecord) {
        val updated = (listOf(record) + _sessions.value.filterNot { it.id == record.id })
            .take(MAX_SESSIONS)
        _sessions.value = updated
        persist(updated)
    }

    fun deleteSession(sessionId: String) {
        val updated = _sessions.value.filterNot { it.id == sessionId }
        _sessions.value = updated
        persist(updated)
    }

    private fun loadSessions(): List<SessionRecord> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val msgArray = obj.optJSONArray("messages") ?: JSONArray()
                    val msgs = buildList {
                        for (j in 0 until msgArray.length()) {
                            val m = msgArray.optJSONObject(j) ?: continue
                            add(
                                SessionMessage(
                                    role = m.optString("role", "user"),
                                    text = m.optString("text", ""),
                                    attachmentName = m.optString("attachmentName").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                    add(
                        SessionRecord(
                            id = obj.optString("id"),
                            title = obj.optString("title", "Voice Session"),
                            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                            durationSeconds = obj.optLong("durationSeconds", 0L),
                            voiceName = obj.optString("voiceName", "Marcus"),
                            personaTitle = obj.optString("personaTitle", "Senior Advisor"),
                            messages = msgs
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(list: List<SessionRecord>) {
        val array = JSONArray()
        list.forEach { rec ->
            val msgArray = JSONArray()
            rec.messages.forEach { m ->
                val obj = JSONObject()
                    .put("role", m.role)
                    .put("text", m.text)
                if (!m.attachmentName.isNullOrBlank()) {
                    obj.put("attachmentName", m.attachmentName)
                }
                msgArray.put(obj)
            }
            array.put(
                JSONObject()
                    .put("id", rec.id)
                    .put("title", rec.title)
                    .put("timestampMs", rec.timestampMs)
                    .put("durationSeconds", rec.durationSeconds)
                    .put("voiceName", rec.voiceName)
                    .put("personaTitle", rec.personaTitle)
                    .put("messages", msgArray)
            )
        }
        prefs.edit().putString(KEY_SESSIONS, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vesper_sessions_v1"
        private const val KEY_SESSIONS = "records"
        private const val MAX_SESSIONS = 30
    }
}
