package com.monolith.feature.explorer.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ThinkingStepType {
    THOUGHT,
    TOOL_CALL,
}

data class ThinkingStep(
    val type: ThinkingStepType,
    val text: String = "",
    val toolName: String = "",
    val toolArguments: String = "",
    val toolResultPreview: String = "",
)

data class AiChatSession(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val previousInteractionId: String?,
    val messages: List<AiChatMessage>,
)

object AiChatHistoryStore {

    private const val FILE_NAME = "ai_chat_history.json"
    private const val MAX_SESSIONS = 50

    private fun historyFile(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun loadSessions(context: Context): List<AiChatSession> {
        val file = historyFile(context)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        return parseSessionsJson(raw)
    }

    @Synchronized
    fun saveSession(context: Context, session: AiChatSession) {
        val existing = loadSessions(context).filterNot { it.id == session.id }
        val updated = (listOf(session) + existing)
            .sortedByDescending { it.updatedAtMs }
            .take(MAX_SESSIONS)
        runCatching {
            historyFile(context).writeText(serializeSessions(updated), Charsets.UTF_8)
        }
    }

    @Synchronized
    fun deleteSession(context: Context, sessionId: String) {
        val remaining = loadSessions(context).filterNot { it.id == sessionId }
        runCatching {
            historyFile(context).writeText(serializeSessions(remaining), Charsets.UTF_8)
        }
    }

    @Synchronized
    fun clearAll(context: Context) {
        runCatching {
            val file = historyFile(context)
            if (file.exists()) file.delete()
        }
    }

    fun serializeSessions(sessions: List<AiChatSession>): String {
        val arr = JSONArray()
        sessions.forEach { session ->
            val msgArr = JSONArray()
            session.messages.forEach { msg ->
                val stepsArr = JSONArray()
                msg.thinkingSteps.forEach { step ->
                    stepsArr.put(
                        JSONObject().apply {
                            put("type", step.type.name)
                            put("text", step.text)
                            put("toolName", step.toolName)
                            put("toolArguments", step.toolArguments)
                            put("toolResultPreview", step.toolResultPreview)
                        },
                    )
                }
                val attArr = JSONArray()
                msg.attachments.forEach { att ->
                    attArr.put(
                        JSONObject().apply {
                            put("id", att.id)
                            put("fileName", att.fileName)
                            put("mimeType", att.mimeType)
                            put("kind", att.kind.name)
                            put("localPath", att.localPath)
                            put("sizeBytes", att.sizeBytes)
                        },
                    )
                }
                val mediaArr = JSONArray()
                msg.generatedMedia.forEach { media ->
                    mediaArr.put(
                        JSONObject().apply {
                            put("id", media.id)
                            put("mimeType", media.mimeType)
                            put("localPath", media.localPath)
                            put("fileName", media.fileName)
                        },
                    )
                }
                msgArr.put(
                    JSONObject().apply {
                        put("id", msg.id)
                        put("role", msg.role.name)
                        put("text", msg.text)
                        put("modelLabel", msg.modelLabel.orEmpty())
                        put("thinkingLabel", msg.thinkingLabel.orEmpty())
                        put("thinkingSteps", stepsArr)
                        put("attachments", attArr)
                        put("generatedMedia", mediaArr)
                    },
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", session.id)
                    put("title", session.title)
                    put("updatedAtMs", session.updatedAtMs)
                    put("previousInteractionId", session.previousInteractionId.orEmpty())
                    put("messages", msgArr)
                },
            )
        }
        return arr.toString()
    }

    fun parseSessionsJson(raw: String): List<AiChatSession> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val title = obj.optString("title").ifBlank { "Chat" }
                    val updatedAtMs = obj.optLong("updatedAtMs", 0L)
                    val prevId = obj.optString("previousInteractionId").takeIf { it.isNotBlank() }
                    val msgArr = obj.optJSONArray("messages") ?: JSONArray()
                    val msgs = buildList {
                        for (m in 0 until msgArr.length()) {
                            val mObj = msgArr.optJSONObject(m) ?: continue
                            val role = runCatching { ChatRole.valueOf(mObj.optString("role")) }
                                .getOrDefault(ChatRole.ASSISTANT)
                            val stepsArr = mObj.optJSONArray("thinkingSteps") ?: JSONArray()
                            val steps = buildList {
                                for (s in 0 until stepsArr.length()) {
                                    val sObj = stepsArr.optJSONObject(s) ?: continue
                                    val stepType = runCatching {
                                        ThinkingStepType.valueOf(sObj.optString("type"))
                                    }.getOrDefault(ThinkingStepType.THOUGHT)
                                    add(
                                        ThinkingStep(
                                            type = stepType,
                                            text = sObj.optString("text"),
                                            toolName = sObj.optString("toolName"),
                                            toolArguments = sObj.optString("toolArguments"),
                                            toolResultPreview = sObj.optString("toolResultPreview"),
                                        ),
                                    )
                                }
                            }
                            val attArr = mObj.optJSONArray("attachments") ?: JSONArray()
                            val atts = buildList {
                                for (a in 0 until attArr.length()) {
                                    val aObj = attArr.optJSONObject(a) ?: continue
                                    val kind = runCatching {
                                        AiAttachmentKind.valueOf(aObj.optString("kind"))
                                    }.getOrDefault(AiAttachmentKind.DOCUMENT)
                                    add(
                                        AiAttachment(
                                            id = aObj.optString("id"),
                                            fileName = aObj.optString("fileName"),
                                            mimeType = aObj.optString("mimeType"),
                                            kind = kind,
                                            localPath = aObj.optString("localPath"),
                                            sizeBytes = aObj.optLong("sizeBytes", 0L),
                                        ),
                                    )
                                }
                            }
                            val mediaArr = mObj.optJSONArray("generatedMedia") ?: JSONArray()
                            val medias = buildList {
                                for (g in 0 until mediaArr.length()) {
                                    val gObj = mediaArr.optJSONObject(g) ?: continue
                                    add(
                                        AiGeneratedMedia(
                                            id = gObj.optString("id"),
                                            mimeType = gObj.optString("mimeType"),
                                            localPath = gObj.optString("localPath"),
                                            fileName = gObj.optString("fileName"),
                                        ),
                                    )
                                }
                            }
                            add(
                                AiChatMessage(
                                    id = mObj.optLong("id", m.toLong() + 1L),
                                    role = role,
                                    text = mObj.optString("text"),
                                    attachments = atts,
                                    generatedMedia = medias,
                                    thinkingSteps = steps,
                                    modelLabel = mObj.optString("modelLabel").takeIf { it.isNotBlank() },
                                    thinkingLabel = mObj.optString("thinkingLabel").takeIf { it.isNotBlank() },
                                ),
                            )
                        }
                    }
                    add(
                        AiChatSession(
                            id = id,
                            title = title,
                            updatedAtMs = updatedAtMs,
                            previousInteractionId = prevId,
                            messages = msgs,
                        ),
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }
}
